package com.earthgps.arnis;

import com.earthgps.config.WorldGeoConfig;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AnvilChunkImporter implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(AnvilChunkImporter.class);
    private static final Pattern REGION_FILE_PATTERN = Pattern.compile("^r\\.(-?\\d+)\\.(-?\\d+)\\.mca$");

    private static final long TICK_BUDGET_NANOS = 18_000_000L;
    private static final int MAX_UNLOADED_PER_TICK = 384;
    private static final int MAX_LOADED_PER_TICK = 64;
    private static final int MAX_PROMOTED_PER_TICK = 16;
    private static final int MAX_IN_FLIGHT_PROMOTIONS = 32;
    private static final int MAX_PREFETCH_QUEUE = 512;
    private static final int MAX_IN_FLIGHT_SYNC = 1536;
    private static final int PREFETCH_THREADS = Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 2, 6);

    public record StagedEntityChunk(int localCx, int localCz, List<CompoundTag> entities) {}

    public record RegionPlan(
            Path stagingWorldDir,
            Path regionDir,
            List<RegionSlice> slices,
            int totalChunks,
            int offsetX,
            int offsetZ
    ) {
        public RegionPlan(Path regionDir, List<RegionSlice> slices, int totalChunks, int offsetX, int offsetZ) {
            this(regionDir != null ? regionDir.getParent() : null, regionDir, slices, totalChunks, offsetX, offsetZ);
        }
    }

    public record ImportResult(int applied, int total, int syncFailures, List<StagedEntityChunk> entityChunks) {
        public ImportResult(int applied, int total, int syncFailures) {
            this(applied, total, syncFailures, List.of());
        }

        public boolean complete() {
            return applied == total && syncFailures == 0;
        }
    }

    public record ImportProgress(int percent, boolean syncing) {}

    public record RegionSlice(Path mcaFile, List<ChunkPos> localChunks) {}

    private record PreparedChunk(ChunkPos worldPos, CompoundTag tag) {}

    private record PendingPromotion(ActiveImport job, ChunkPos worldPos, CompoundTag tag) {}

    private record WorldChunkBounds(int minCx, int maxCx, int minCz, int maxCz) {
        boolean overlaps(WorldChunkBounds other) {
            if (other == null) return false;
            return this.minCx <= other.maxCx && this.maxCx >= other.minCx
                    && this.minCz <= other.maxCz && this.maxCz >= other.minCz;
        }
    }

    /** Expansion must preserve existing builds where a centered area overlaps the map. */
    static RegionPlan excludeExisting(RegionPlan plan, List<WorldGeoConfig.BlockBounds> protectedBounds) {
        List<RegionSlice> slices = new ArrayList<>();
        int total = 0;
        for (RegionSlice slice : plan.slices()) {
            List<ChunkPos> chunks = slice.localChunks().stream()
                    .filter(pos -> !WorldTileGrid.isChunkProtected(pos.x(), pos.z(), protectedBounds)).toList();
            if (!chunks.isEmpty()) slices.add(new RegionSlice(slice.mcaFile(), chunks));
            total += chunks.size();
        }
        return new RegionPlan(plan.stagingWorldDir(), plan.regionDir(), List.copyOf(slices), total, plan.offsetX(), plan.offsetZ());
    }

    private static final class ActiveImport {
        final UUID jobId;
        final RegionPlan plan;
        final WorldChunkBounds worldBounds;
        final RegionStorageInfo importInfo = new RegionStorageInfo("earthgps_import", Level.OVERWORLD, "region");
        final BlockingQueue<PreparedChunk> prefetched = new LinkedBlockingQueue<>(MAX_PREFETCH_QUEUE);
        final ArrayDeque<PreparedChunk> deferred = new ArrayDeque<>();
        final ConcurrentLinkedQueue<StagedEntityChunk> entityChunks = new ConcurrentLinkedQueue<>();
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final AtomicBoolean prefetchDone = new AtomicBoolean(false);
        final AtomicInteger skippedOrFailedRead = new AtomicInteger(0);
        final Consumer<ImportProgress> onProgress;
        final Consumer<ImportResult> onComplete;
        final Runnable onCancel;
        final long startedAtNs = System.nanoTime();

        int imported = 0;
        int loadedApplied = 0;
        int promotedApplied = 0;
        int unloadedApplied = 0;
        int pendingPromotions = 0;
        int pendingSync = 0;
        int syncFailures = 0;
        int lastReportedPct = -1;
        boolean lastReportedSyncing = false;

        ActiveImport(UUID jobId, RegionPlan plan, Consumer<ImportProgress> onProgress,
                     Consumer<ImportResult> onComplete, Runnable onCancel) {
            this.jobId = jobId;
            this.plan = plan;
            this.worldBounds = computeWorldBounds(plan);
            this.onProgress = onProgress;
            this.onComplete = onComplete;
            this.onCancel = onCancel;
        }

        void cancel() {
            cancelled.set(true);
            prefetched.clear();
            deferred.clear();
        }
    }

    private final ExecutorService prefetchPool;
    private final DistantHorizonsLodFeeder dhLodFeeder = new DistantHorizonsLodFeeder();
    private final List<ActiveImport> activeImports = new ArrayList<>();
    private final Queue<ActiveImport> pendingImports = new ArrayDeque<>();
    private int roundRobinCursor = 0;

    public AnvilChunkImporter() {
        AtomicInteger idx = new AtomicInteger(1);
        this.prefetchPool = Executors.newFixedThreadPool(PREFETCH_THREADS, r -> {
            Thread t = new Thread(r, "earthgps-chunk-prefetch-" + idx.getAndIncrement());
            t.setDaemon(true);
            return t;
        });
    }

    public synchronized ImportResult resultForJob(UUID jobId) {
        for (ActiveImport job : activeImports) {
            if (job.jobId.equals(jobId)) return result(job);
        }
        for (ActiveImport job : pendingImports) {
            if (job.jobId.equals(jobId)) return result(job);
        }
        return null;
    }

    private static ImportResult result(ActiveImport job) {
        return new ImportResult(job.imported, job.plan.totalChunks(), job.syncFailures, List.copyOf(job.entityChunks));
    }

    public static RegionPlan scanStagedRegions(
            Path regionDir,
            WorldGeoConfig.BlockBounds localFilter,
            int offsetX,
            int offsetZ
    ) throws IOException {
        Path stagingWorldDir = regionDir != null ? regionDir.getParent() : null;
        if (regionDir == null || !Files.isDirectory(regionDir)) {
            return new RegionPlan(stagingWorldDir, regionDir, List.of(), 0, offsetX, offsetZ);
        }
        int minCx = localFilter != null ? Math.floorDiv(localFilter.minX(), 16) : Integer.MIN_VALUE;
        int maxCx = localFilter != null ? Math.floorDiv(localFilter.maxX(), 16) : Integer.MAX_VALUE;
        int minCz = localFilter != null ? Math.floorDiv(localFilter.minZ(), 16) : Integer.MIN_VALUE;
        int maxCz = localFilter != null ? Math.floorDiv(localFilter.maxZ(), 16) : Integer.MAX_VALUE;

        RegionStorageInfo storageInfo = new RegionStorageInfo("earthgps_staging", Level.OVERWORLD, "region");
        List<RegionSlice> slices = new ArrayList<>();
        int totalChunks = 0;

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(regionDir, "r.*.*.mca")) {
            for (Path mcaFile : stream) {
                Matcher m = REGION_FILE_PATTERN.matcher(mcaFile.getFileName().toString());
                if (!m.matches()) continue;
                int rx = Integer.parseInt(m.group(1));
                int rz = Integer.parseInt(m.group(2));

                int rMinCx = rx << 5;
                int rMaxCx = rMinCx + 31;
                int rMinCz = rz << 5;
                int rMaxCz = rMinCz + 31;
                if (rMaxCx < minCx || rMinCx > maxCx || rMaxCz < minCz || rMinCz > maxCz) {
                    continue;
                }

                int startCx = Math.max(rMinCx, minCx);
                int endCx = Math.min(rMaxCx, maxCx);
                int startCz = Math.max(rMinCz, minCz);
                int endCz = Math.min(rMaxCz, maxCz);

                List<ChunkPos> present = new ArrayList<>();
                try (RegionFile regionFile = new RegionFile(storageInfo, mcaFile, regionDir, false)) {
                    for (int cx = startCx; cx <= endCx; cx++) {
                        for (int cz = startCz; cz <= endCz; cz++) {
                            ChunkPos localPos = new ChunkPos(cx, cz);
                            if (regionFile.hasChunk(localPos)) {
                                present.add(localPos);
                            }
                        }
                    }
                }
                if (!present.isEmpty()) {
                    slices.add(new RegionSlice(mcaFile, List.copyOf(present)));
                    totalChunks += present.size();
                }
            }
        }
        return new RegionPlan(stagingWorldDir, regionDir, List.copyOf(slices), totalChunks, offsetX, offsetZ);
    }

    public synchronized void enqueue(
            UUID jobId,
            RegionPlan plan,
            Consumer<ImportProgress> onProgress,
            Consumer<ImportResult> onComplete,
            Runnable onCancel
    ) {
        ActiveImport item = new ActiveImport(jobId, plan, onProgress, onComplete, onCancel);
        if (!overlapsActive(item)) {
            startImport(item);
        } else {
            pendingImports.add(item);
        }
    }

    public boolean feedDistantHorizonsAsync(ServerLevel level, RegionPlan plan, Runnable onStagingDone) {
        return dhLodFeeder.enqueueStagedPlan(level, plan, onStagingDone);
    }

    public synchronized boolean isImporting() {
        return !activeImports.isEmpty() || !pendingImports.isEmpty();
    }

    public synchronized boolean cancelJob(UUID jobId) {
        if (jobId == null) return false;
        for (int i = 0; i < activeImports.size(); i++) {
            ActiveImport cur = activeImports.get(i);
            if (jobId.equals(cur.jobId)) {
                activeImports.remove(i);
                cur.cancel();
                promoteNonOverlappingPending();
                if (cur.onCancel != null) cur.onCancel.run();
                return true;
            }
        }
        var it = pendingImports.iterator();
        while (it.hasNext()) {
            ActiveImport item = it.next();
            if (jobId.equals(item.jobId)) {
                it.remove();
                item.cancel();
                if (item.onCancel != null) item.onCancel.run();
                return true;
            }
        }
        return false;
    }

    public synchronized void clearAll() {
        for (ActiveImport job : activeImports) {
            job.cancel();
        }
        activeImports.clear();
        for (ActiveImport pending : pendingImports) {
            pending.cancel();
        }
        pendingImports.clear();
        dhLodFeeder.clear();
    }

    @Override
    public void close() {
        clearAll();
        dhLodFeeder.close();
        prefetchPool.shutdownNow();
    }

    public void onServerTick(MinecraftServer server) {
        List<ActiveImport> snapshot;
        synchronized (this) {
            if (activeImports.isEmpty()) return;
            snapshot = new ArrayList<>(activeImports);
        }

        ServerLevel level = server.overworld();
        if (level == null) {
            clearAll();
            return;
        }

        int totalInFlight = 0;
        for (ActiveImport job : snapshot) {
            totalInFlight += job.pendingSync;
        }

        long deadlineNs = System.nanoTime() + TICK_BUDGET_NANOS;
        int unloadedCount = 0;
        int loadedCount = 0;
        int promotedCount = 0;
        int activeCount = snapshot.size();
        List<PendingPromotion> promotionsThisTick = null;

        while (System.nanoTime() < deadlineNs
                && unloadedCount < MAX_UNLOADED_PER_TICK
                && loadedCount < MAX_LOADED_PER_TICK
                && totalInFlight < MAX_IN_FLIGHT_SYNC) {
            boolean anyProgressed = false;
            for (int step = 0; step < activeCount; step++) {
                ActiveImport job = snapshot.get((roundRobinCursor + step) % activeCount);
                if (job.cancelled.get()) continue;

                PreparedChunk next = job.deferred.pollFirst();
                boolean fromDeferred = next != null;
                if (next == null) {
                    next = job.prefetched.poll();
                }
                if (next == null) continue;

                try {
                    ChunkPos worldPos = next.worldPos();
                    var loadedDst = ChunkInjectionHelper.getLoadedChunk(level, worldPos);
                    if (loadedDst != null) {
                        anyProgressed = true;
                        CompletableFuture<Void> sync = ChunkInjectionHelper.injectChunk(
                                level, job.importInfo, loadedDst, next.tag());
                        loadedCount++;
                        job.loadedApplied++;
                        attachSyncCallback(server, job, worldPos, sync, false);
                        totalInFlight++;
                        job.imported++;
                    } else if (ChunkInjectionHelper.isTrackedInMemory(level, worldPos)) {
                        if (job.pendingPromotions >= MAX_IN_FLIGHT_PROMOTIONS
                                || promotedCount >= MAX_PROMOTED_PER_TICK) {
                            job.deferred.addLast(next);
                            if (fromDeferred) {
                                // This job's head item is waiting on promotion capacity; move to next job.
                                continue;
                            }
                            continue;
                        }
                        anyProgressed = true;
                        ChunkInjectionHelper.stagePromotionTicket(level, worldPos, next.tag());
                        if (promotionsThisTick == null) {
                            promotionsThisTick = new ArrayList<>();
                        }
                        promotionsThisTick.add(new PendingPromotion(job, worldPos, next.tag()));
                        promotedCount++;
                        job.promotedApplied++;
                        job.pendingPromotions++;
                        job.pendingSync++;
                        totalInFlight++;
                        job.imported++;
                    } else {
                        anyProgressed = true;
                        CompletableFuture<Void> sync = ChunkInjectionHelper.writeUnloadedChunk(
                                level, worldPos, next.tag());
                        unloadedCount++;
                        job.unloadedApplied++;
                        attachSyncCallback(server, job, worldPos, sync, false);
                        totalInFlight++;
                        job.imported++;
                    }
                } catch (Exception e) {
                    job.syncFailures++;
                    LOGGER.warn("Failed applying chunk {}: {}", next.worldPos(), e.getMessage());
                }

                if (System.nanoTime() >= deadlineNs
                        || unloadedCount >= MAX_UNLOADED_PER_TICK
                        || loadedCount >= MAX_LOADED_PER_TICK
                        || totalInFlight >= MAX_IN_FLIGHT_SYNC) {
                    roundRobinCursor = (roundRobinCursor + step + 1) % activeCount;
                    break;
                }
            }
            if (!anyProgressed) {
                break;
            }
        }

        if (promotionsThisTick != null) {
            for (PendingPromotion p : promotionsThisTick) {
                try {
                    CompletableFuture<Void> sync = ChunkInjectionHelper.completePromotionAndInject(
                            level, p.job().importInfo, p.worldPos(), p.tag());
                    attachSyncCallback(server, p.job(), p.worldPos(), sync, true);
                } catch (Exception e) {
                    p.job().pendingPromotions--;
                    p.job().pendingSync--;
                    p.job().syncFailures++;
                    LOGGER.warn("Failed promoting chunk {}: {}", p.worldPos(), e.getMessage());
                }
            }
        }

        List<ActiveImport> finished = null;
        for (ActiveImport job : snapshot) {
            if (job.cancelled.get()) continue;

            boolean queueDrained = job.prefetchDone.get() && job.prefetched.isEmpty() && job.deferred.isEmpty();
            if (job.onProgress != null && job.plan.totalChunks() > 0) {
                int done = job.imported + job.skippedOrFailedRead.get();
                int pct = Math.min(100, (int) Math.round((done * 100.0) / job.plan.totalChunks()));
                boolean syncing = queueDrained && job.pendingSync > 0;
                if (pct != job.lastReportedPct || syncing != job.lastReportedSyncing) {
                    job.lastReportedPct = pct;
                    job.lastReportedSyncing = syncing;
                    job.onProgress.accept(new ImportProgress(pct, syncing));
                }
            }

            if (queueDrained && job.pendingSync == 0) {
                if (finished == null) finished = new ArrayList<>(2);
                finished.add(job);
            }
        }

        if (finished != null) {
            synchronized (this) {
                activeImports.removeAll(finished);
                promoteNonOverlappingPending();
            }
            for (ActiveImport doneJob : finished) {
                long elapsedMs = (System.nanoTime() - doneJob.startedAtNs) / 1_000_000L;
                LOGGER.info("Imported {} chunk(s) ({} loaded, {} promoted, {} unloaded, {} sync failures) in {}ms",
                        doneJob.imported, doneJob.loadedApplied, doneJob.promotedApplied,
                        doneJob.unloadedApplied, doneJob.syncFailures, elapsedMs);
                if (doneJob.onComplete != null && !doneJob.cancelled.get()) {
                    doneJob.onComplete.accept(result(doneJob));
                }
            }
        }
    }

    private static void attachSyncCallback(
            MinecraftServer server, ActiveImport job, ChunkPos worldPos, CompletableFuture<Void> sync, boolean isPromotion
    ) {
        if (!isPromotion) {
            job.pendingSync++;
        }
        sync.whenComplete((unused, error) -> server.execute(() -> {
            if (isPromotion) {
                job.pendingPromotions--;
            }
            job.pendingSync--;
            if (error != null) {
                job.syncFailures++;
                LOGGER.warn("Failed to apply chunk {}: {}", worldPos, error.getMessage());
            }
        }));
    }

    private void startImport(ActiveImport job) {
        activeImports.add(job);
        List<RegionSlice> slices = job.plan.slices();
        if (slices.isEmpty()) {
            job.prefetchDone.set(true);
            return;
        }

        int chunkOffsetX = Math.floorDiv(job.plan.offsetX(), 16);
        int chunkOffsetZ = Math.floorDiv(job.plan.offsetZ(), 16);
        int blockOffsetX = job.plan.offsetX();
        int blockOffsetZ = job.plan.offsetZ();

        List<CompletableFuture<Void>> tasks = new ArrayList<>(slices.size() + 1);
        for (RegionSlice slice : slices) {
            tasks.add(CompletableFuture.runAsync(
                    () -> prefetchSlice(job, slice, chunkOffsetX, chunkOffsetZ, blockOffsetX, blockOffsetZ),
                    prefetchPool));
        }

        Path separateEntitiesDir = job.plan.stagingWorldDir() != null
                ? job.plan.stagingWorldDir().resolve("entities")
                : null;
        if (separateEntitiesDir != null && Files.isDirectory(separateEntitiesDir)) {
            tasks.add(CompletableFuture.runAsync(
                    () -> prefetchSeparateEntities(job, separateEntitiesDir),
                    prefetchPool));
        }

        CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new))
                .whenComplete((v, err) -> job.prefetchDone.set(true));
    }

    private static void prefetchSlice(
            ActiveImport job,
            RegionSlice slice,
            int chunkOffsetX,
            int chunkOffsetZ,
            int blockOffsetX,
            int blockOffsetZ
    ) {
        if (job.cancelled.get()) return;
        RegionStorageInfo readInfo = new RegionStorageInfo("earthgps_staging", Level.OVERWORLD, "region");
        try (RegionFile rf = new RegionFile(readInfo, slice.mcaFile(), job.plan.regionDir(), false)) {
            for (ChunkPos localPos : slice.localChunks()) {
                if (job.cancelled.get()) return;
                try (DataInputStream in = rf.getChunkDataInputStream(localPos)) {
                    if (in == null) {
                        job.skippedOrFailedRead.incrementAndGet();
                        continue;
                    }
                    CompoundTag tag = NbtIo.read(in);
                    if (tag == null) {
                        job.skippedOrFailedRead.incrementAndGet();
                        continue;
                    }
                    List<CompoundTag> entities = StagedEntitiesAndMapsImporter.extractAndDetachEntities(tag);
                    if (!entities.isEmpty()) {
                        job.entityChunks.add(new StagedEntityChunk(localPos.x(), localPos.z(), entities));
                    }
                    ChunkInjectionHelper.shiftChunkNbt(tag, chunkOffsetX, chunkOffsetZ, blockOffsetX, blockOffsetZ);
                    ChunkPos worldPos = new ChunkPos(localPos.x() + chunkOffsetX, localPos.z() + chunkOffsetZ);
                    putInterruptibly(job, new PreparedChunk(worldPos, tag));
                } catch (Exception e) {
                    job.skippedOrFailedRead.incrementAndGet();
                    job.syncFailures++;
                    LOGGER.warn("Failed prefetching chunk {}: {}", localPos, e.getMessage());
                }
            }
        } catch (IOException e) {
            job.skippedOrFailedRead.addAndGet(slice.localChunks().size());
            job.syncFailures += slice.localChunks().size();
            LOGGER.warn("Failed opening staged region {}: {}", slice.mcaFile(), e.getMessage());
        }
    }

    private static void prefetchSeparateEntities(ActiveImport job, Path entitiesDir) {
        RegionStorageInfo info = new RegionStorageInfo("earthgps_staging_entities", Level.OVERWORLD, "entities");
        for (RegionSlice slice : job.plan.slices()) {
            if (job.cancelled.get()) return;
            Path mca = entitiesDir.resolve(slice.mcaFile().getFileName());
            if (!Files.isRegularFile(mca)) continue;
            try (RegionFile rf = new RegionFile(info, mca, entitiesDir, false)) {
                for (ChunkPos localPos : slice.localChunks()) {
                    if (job.cancelled.get()) return;
                    if (!rf.hasChunk(localPos)) continue;
                    try (DataInputStream in = rf.getChunkDataInputStream(localPos)) {
                        if (in == null) continue;
                        CompoundTag tag = NbtIo.read(in);
                        if (tag == null) continue;
                        List<CompoundTag> entities = StagedEntitiesAndMapsImporter.extractAndDetachEntities(tag);
                        if (!entities.isEmpty()) {
                            job.entityChunks.add(new StagedEntityChunk(localPos.x(), localPos.z(), entities));
                        }
                    } catch (Exception e) {
                        LOGGER.warn("Failed prefetching entities chunk {}: {}", localPos, e.getMessage());
                    }
                }
            } catch (IOException e) {
                LOGGER.warn("Failed opening staged entities region {}: {}", mca.getFileName(), e.getMessage());
            }
        }
    }

    private static void putInterruptibly(ActiveImport job, PreparedChunk item) throws InterruptedException {
        while (!job.cancelled.get()) {
            if (job.prefetched.offer(item, 50, TimeUnit.MILLISECONDS)) {
                return;
            }
        }
    }

    private boolean overlapsActive(ActiveImport candidate) {
        if (candidate.worldBounds == null) return false;
        for (ActiveImport active : activeImports) {
            if (candidate.worldBounds.overlaps(active.worldBounds)) {
                return true;
            }
        }
        return false;
    }

    private void promoteNonOverlappingPending() {
        if (pendingImports.isEmpty()) return;
        var it = pendingImports.iterator();
        while (it.hasNext()) {
            ActiveImport next = it.next();
            if (!overlapsActive(next)) {
                it.remove();
                startImport(next);
            }
        }
    }

    private static WorldChunkBounds computeWorldBounds(RegionPlan plan) {
        if (plan == null || plan.slices().isEmpty()) return null;
        int chunkOffsetX = Math.floorDiv(plan.offsetX(), 16);
        int chunkOffsetZ = Math.floorDiv(plan.offsetZ(), 16);
        int minCx = Integer.MAX_VALUE, maxCx = Integer.MIN_VALUE;
        int minCz = Integer.MAX_VALUE, maxCz = Integer.MIN_VALUE;
        for (RegionSlice slice : plan.slices()) {
            for (ChunkPos p : slice.localChunks()) {
                int wx = p.x() + chunkOffsetX;
                int wz = p.z() + chunkOffsetZ;
                if (wx < minCx) minCx = wx;
                if (wx > maxCx) maxCx = wx;
                if (wz < minCz) minCz = wz;
                if (wz > maxCz) maxCz = wz;
            }
        }
        return minCx <= maxCx ? new WorldChunkBounds(minCx, maxCx, minCz, maxCz) : null;
    }
}
