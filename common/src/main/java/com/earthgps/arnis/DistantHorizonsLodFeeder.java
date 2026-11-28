package com.earthgps.arnis;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.ticks.ProtoChunkTicks;
import com.earthgps.platform.EarthGpsServices;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.DataInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Quietly feeds newly imported chunks into Distant Horizons' runtime API on a background
 * thread, grouped by L2/L1/L0 tiles radially from the active player with wave-based
 * propagation pauses so DH builds higher LOD levels cleanly.
 */
final class DistantHorizonsLodFeeder implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(DistantHorizonsLodFeeder.class);
    private static final String DH_MOD_ID = "distanthorizons";
    private static final int MAX_DH_QUEUE_WATERMARK = 64;
    private static final int SECTIONS_PER_WAVE = 16;
    private static final int FALLBACK_BATCH_SIZE = 8;
    private static final EnumSet<Heightmap.Types> DH_HEIGHTMAPS = EnumSet.of(
            Heightmap.Types.WORLD_SURFACE,
            Heightmap.Types.OCEAN_FLOOR,
            Heightmap.Types.MOTION_BLOCKING,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES
    );

    private record FeedBatch(
            ServerLevel level,
            AnvilChunkImporter.RegionPlan plan,
            Runnable onDone,
            long epoch,
            int anchorCx,
            int anchorCz
    ) {}

    private final boolean dhLoaded;
    private final BlockingQueue<FeedBatch> queue = new LinkedBlockingQueue<>();
    private final AtomicLong epoch = new AtomicLong(0L);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private volatile Thread workerThread;
    private volatile DhBridge bridge;
    private volatile boolean bridgeAttempted = false;

    DistantHorizonsLodFeeder() {
        this.dhLoaded = isDhLoadedSafe();
    }

    boolean isEnabled() {
        return dhLoaded && !closed.get();
    }

    /**
     * Reads staged .mca files directly on a background thread (zero Minecraft IOWorker
     * contention) and invokes {@code onDone} once finished or cancelled so staging can be deleted.
     */
    boolean enqueueStagedPlan(ServerLevel level, AnvilChunkImporter.RegionPlan plan, Runnable onDone) {
        if (!dhLoaded || closed.get() || level == null || plan == null || plan.slices().isEmpty()) {
            return false;
        }
        ChunkPos anchor = computeAnchorChunk(level, plan);
        ensureWorkerStarted();
        queue.offer(new FeedBatch(level, plan, onDone, epoch.get(), anchor.x(), anchor.z()));
        return true;
    }

    void clear() {
        epoch.incrementAndGet();
        FeedBatch drained;
        while ((drained = queue.poll()) != null) {
            runQuietly(drained.onDone());
        }
    }

    private static void runQuietly(Runnable r) {
        if (r == null) return;
        try {
            r.run();
        } catch (Throwable ignored) {}
    }

    @Override
    public void close() {
        closed.set(true);
        clear();
        Thread t = workerThread;
        if (t != null) {
            t.interrupt();
        }
    }

    private synchronized void ensureWorkerStarted() {
        if (workerThread != null || closed.get()) return;
        Thread t = new Thread(this::runLoop, "earthgps-dh-lod-feeder");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        workerThread = t;
        t.start();
    }

    private static ChunkPos computeAnchorChunk(ServerLevel level, AnvilChunkImporter.RegionPlan plan) {
        int chunkOffsetX = Math.floorDiv(plan.offsetX(), 16);
        int chunkOffsetZ = Math.floorDiv(plan.offsetZ(), 16);
        int minCx = Integer.MAX_VALUE;
        int maxCx = Integer.MIN_VALUE;
        int minCz = Integer.MAX_VALUE;
        int maxCz = Integer.MIN_VALUE;
        for (AnvilChunkImporter.RegionSlice slice : plan.slices()) {
            for (ChunkPos localPos : slice.localChunks()) {
                int wcx = localPos.x() + chunkOffsetX;
                int wcz = localPos.z() + chunkOffsetZ;
                if (wcx < minCx) minCx = wcx;
                if (wcx > maxCx) maxCx = wcx;
                if (wcz < minCz) minCz = wcz;
                if (wcz > maxCz) maxCz = wcz;
            }
        }
        if (minCx == Integer.MAX_VALUE) {
            return new ChunkPos(chunkOffsetX, chunkOffsetZ);
        }
        int midCx = (int) (((long) minCx + maxCx) / 2L);
        int midCz = (int) (((long) minCz + maxCz) / 2L);

        ChunkPos bestPlayerChunk = null;
        long bestBoxDistSq = Long.MAX_VALUE;
        long bestMidDistSq = Long.MAX_VALUE;
        for (ServerPlayer player : level.players()) {
            ChunkPos pc = player.chunkPosition();
            int dxBox = pc.x() < minCx ? minCx - pc.x() : (pc.x() > maxCx ? pc.x() - maxCx : 0);
            int dzBox = pc.z() < minCz ? minCz - pc.z() : (pc.z() > maxCz ? pc.z() - maxCz : 0);
            if (Math.max(dxBox, dzBox) <= 128) {
                long boxDistSq = LodSectionOrderer.distSq(dxBox, dzBox, 0, 0);
                long midDistSq = LodSectionOrderer.distSq(pc.x(), pc.z(), midCx, midCz);
                if (boxDistSq < bestBoxDistSq || (boxDistSq == bestBoxDistSq && midDistSq < bestMidDistSq)) {
                    bestBoxDistSq = boxDistSq;
                    bestMidDistSq = midDistSq;
                    bestPlayerChunk = pc;
                }
            }
        }
        return bestPlayerChunk != null ? bestPlayerChunk : new ChunkPos(midCx, midCz);
    }

    private static List<List<ChunkPos>> groupAndOrderChunksByL0Section(
            List<ChunkPos> localChunks,
            int chunkOffsetX,
            int chunkOffsetZ,
            int anchorCx,
            int anchorCz
    ) {
        if (localChunks == null || localChunks.isEmpty()) {
            return List.of();
        }
        List<LodSectionOrderer.ChunkCoord> coords = new ArrayList<>(localChunks.size());
        for (ChunkPos p : localChunks) {
            coords.add(new LodSectionOrderer.ChunkCoord(p.x(), p.z()));
        }
        List<List<LodSectionOrderer.ChunkCoord>> ordered =
                LodSectionOrderer.groupAndOrderByL0Section(coords, chunkOffsetX, chunkOffsetZ, anchorCx, anchorCz);
        List<List<ChunkPos>> result = new ArrayList<>(ordered.size());
        for (List<LodSectionOrderer.ChunkCoord> group : ordered) {
            List<ChunkPos> chunkGroup = new ArrayList<>(group.size());
            for (LodSectionOrderer.ChunkCoord coord : group) {
                chunkGroup.add(new ChunkPos(coord.x(), coord.z()));
            }
            result.add(chunkGroup);
        }
        return result;
    }

    private static long sliceDistSqToAnchor(
            AnvilChunkImporter.RegionSlice slice,
            int chunkOffsetX,
            int chunkOffsetZ,
            int anchorCx,
            int anchorCz
    ) {
        List<ChunkPos> chunks = slice.localChunks();
        if (chunks == null || chunks.isEmpty()) return Long.MAX_VALUE;
        int minCx = Integer.MAX_VALUE;
        int maxCx = Integer.MIN_VALUE;
        int minCz = Integer.MAX_VALUE;
        int maxCz = Integer.MIN_VALUE;
        for (ChunkPos p : chunks) {
            int wcx = p.x() + chunkOffsetX;
            int wcz = p.z() + chunkOffsetZ;
            if (wcx < minCx) minCx = wcx;
            if (wcx > maxCx) maxCx = wcx;
            if (wcz < minCz) minCz = wcz;
            if (wcz > maxCz) maxCz = wcz;
        }
        int midCx = (int) (((long) minCx + maxCx) / 2L);
        int midCz = (int) (((long) minCz + maxCz) / 2L);
        return LodSectionOrderer.distSq(midCx, midCz, anchorCx, anchorCz);
    }

    private void runLoop() {
        while (!closed.get() && !Thread.currentThread().isInterrupted()) {
            try {
                FeedBatch batch = queue.poll(500, TimeUnit.MILLISECONDS);
                if (batch == null) continue;
                try {
                    if (batch.epoch() == epoch.get()) {
                        processBatch(batch);
                    }
                } finally {
                    runQuietly(batch.onDone());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                LOGGER.debug("DH LOD feeder iteration error: {}", e.getMessage());
            }
        }
    }

    private void processBatch(FeedBatch batch) throws InterruptedException {
        DhBridge dh = resolveBridge();
        if (dh == null) return;

        ServerLevel level = batch.level();
        Object dhLevelWrapper = dh.findServerLevelWrapper(level);
        if (dhLevelWrapper == null) return;

        AnvilChunkImporter.RegionPlan plan = batch.plan();
        if (plan.regionDir() == null || !Files.isDirectory(plan.regionDir())) return;

        PalettedContainerFactory containerFactory = PalettedContainerFactory.create(level.registryAccess());

        int chunkOffsetX = Math.floorDiv(plan.offsetX(), 16);
        int chunkOffsetZ = Math.floorDiv(plan.offsetZ(), 16);
        RegionStorageInfo readInfo = new RegionStorageInfo("earthgps_dh_feed", Level.OVERWORLD, "region");

        List<AnvilChunkImporter.RegionSlice> orderedSlices = new ArrayList<>(plan.slices());
        orderedSlices.sort(Comparator.comparingLong(slice ->
                sliceDistSqToAnchor(slice, chunkOffsetX, chunkOffsetZ, batch.anchorCx(), batch.anchorCz())));

        int fed = 0;
        int sectionsFed = 0;
        int sectionsFedInWave = 0;
        int skippedEmpty = 0;
        int sinceFallbackSleep = 0;
        for (AnvilChunkImporter.RegionSlice slice : orderedSlices) {
            if (isCancelled(batch.epoch(), level)) {
                return;
            }
            if (!Files.isRegularFile(slice.mcaFile())) continue;
            List<List<ChunkPos>> l0Groups = groupAndOrderChunksByL0Section(
                    slice.localChunks(), chunkOffsetX, chunkOffsetZ, batch.anchorCx(), batch.anchorCz());
            try (RegionFile rf = new RegionFile(readInfo, slice.mcaFile(), plan.regionDir(), false)) {
                for (List<ChunkPos> l0Group : l0Groups) {
                    boolean fedInSection = false;
                    for (ChunkPos localPos : l0Group) {
                        if (isCancelled(batch.epoch(), level)) {
                            return;
                        }
                        if (!waitForDhQueueRoom(dh, dhLevelWrapper, batch.epoch(), level)) {
                            return;
                        }
                        try (DataInputStream in = rf.getChunkDataInputStream(localPos)) {
                            if (in == null) continue;
                            CompoundTag tag = NbtIo.read(in);
                            if (tag == null) continue;
                            ChunkInjectionHelper.shiftChunkNbt(tag, chunkOffsetX, chunkOffsetZ, plan.offsetX(), plan.offsetZ());
                            ChunkPos worldPos = new ChunkPos(localPos.x() + chunkOffsetX, localPos.z() + chunkOffsetZ);
                            ProtoChunk proto = decodeProtoChunk(level, worldPos, tag, containerFactory);
                            if (proto == null) {
                                skippedEmpty++;
                                continue;
                            }
                            if (dh.overwriteChunkAsync(dhLevelWrapper, proto, level)) {
                                fed++;
                                fedInSection = true;
                            }
                        } catch (Exception e) {
                            LOGGER.debug("DH LOD feeder skipped chunk {}: {}", localPos, e.getMessage());
                        }

                        if (!dh.supportsQueueInspection() && ++sinceFallbackSleep >= FALLBACK_BATCH_SIZE) {
                            sinceFallbackSleep = 0;
                            Thread.sleep(50L);
                        }
                    }

                    if (fedInSection) {
                        sectionsFed++;
                        sectionsFedInWave++;
                        if (sectionsFedInWave >= SECTIONS_PER_WAVE) {
                            sectionsFedInWave = 0;
                            if (!waitForPropagationWindow(dh, dhLevelWrapper, batch.epoch(), level)) {
                                return;
                            }
                        }
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                LOGGER.debug("DH LOD feeder failed reading {}: {}", slice.mcaFile().getFileName(), e.getMessage());
            }
        }
        if (sectionsFedInWave > 0) {
            waitForPropagationWindow(dh, dhLevelWrapper, batch.epoch(), level);
        }
        if (fed > 0 || skippedEmpty > 0) {
            LOGGER.info("Queued {} chunk(s) across {} L0 section(s) for background Distant Horizons LOD update (skipped {} empty)",
                    fed, sectionsFed, skippedEmpty);
        }
    }

    private boolean isCancelled(long batchEpoch, ServerLevel level) {
        return closed.get() || batchEpoch != epoch.get() || !level.getServer().isRunning();
    }

    private boolean waitForDhQueueRoom(
            DhBridge dh,
            Object dhLevelWrapper,
            long batchEpoch,
            ServerLevel level
    ) throws InterruptedException {
        if (!dh.supportsQueueInspection()) {
            return true;
        }
        while (!isCancelled(batchEpoch, level)) {
            int queued = dh.getQueuedCount(dhLevelWrapper);
            int max = dh.getMaxQueueSize(dhLevelWrapper);
            int limit = max > 0 ? Math.min(MAX_DH_QUEUE_WATERMARK, Math.max(32, max / 4)) : MAX_DH_QUEUE_WATERMARK;
            if (queued < limit) {
                return true;
            }
            Thread.sleep(60L);
        }
        return false;
    }

    private boolean waitForPropagationWindow(
            DhBridge dh,
            Object dhLevelWrapper,
            long batchEpoch,
            ServerLevel level
    ) throws InterruptedException {
        // 1. Drain chunk queue and LOD builder.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (!isCancelled(batchEpoch, level)) {
            if (dh.getQueuedCount(dhLevelWrapper) == 0 && dh.getLodBuilderPendingCount() == 0) {
                break;
            }
            if (System.nanoTime() >= deadline) {
                break;
            }
            Thread.sleep(50L);
        }
        if (isCancelled(batchEpoch, level)) return false;

        // 2. Wait for DH's 1000ms DelayedDataSourceSaveCache flush window.
        if (!sleepInterruptibly(1200L, 100L, batchEpoch, level)) return false;

        // 3. Drain flushed L0 save tasks from the LOD builder pool.
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        while (!isCancelled(batchEpoch, level)) {
            if (dh.getLodBuilderPendingCount() == 0 || System.nanoTime() >= deadline) {
                break;
            }
            Thread.sleep(60L);
        }
        if (isCancelled(batchEpoch, level)) return false;

        // 4. Give FullDataUpdatePropagatorV2 (250ms loop) time to enqueue parent updates.
        if (!sleepInterruptibly(350L, 100L, batchEpoch, level)) return false;

        // 5. Wait for Update Propagator & Render Loader (capped so fast flight doesn't stall forever).
        deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(4500L);
        while (!isCancelled(batchEpoch, level)) {
            if ((dh.getLodBuilderPendingCount() == 0
                    && dh.getUpdatePropagatorPendingCount() == 0
                    && dh.getRenderLoaderPendingCount() == 0)
                    || System.nanoTime() >= deadline) {
                break;
            }
            Thread.sleep(80L);
        }
        return !isCancelled(batchEpoch, level);
    }

    private boolean sleepInterruptibly(long totalMs, long stepMs, long batchEpoch, ServerLevel level)
            throws InterruptedException {
        long remaining = totalMs;
        while (remaining > 0) {
            if (isCancelled(batchEpoch, level)) return false;
            long slice = Math.min(stepMs, remaining);
            Thread.sleep(slice);
            remaining -= slice;
        }
        return !isCancelled(batchEpoch, level);
    }

    private static ProtoChunk decodeProtoChunk(
            ServerLevel level,
            ChunkPos pos,
            CompoundTag nbt,
            PalettedContainerFactory containerFactory
    ) {
        CompoundTag upgraded = level.getChunkSource().chunkMap.upgradeChunkTag(nbt, -1);
        SerializableChunkData parsed = SerializableChunkData.parse(level, containerFactory, upgraded);
        if (parsed == null) return null;

        int sectionCount = level.getSectionsCount();
        LevelChunkSection[] sections = new LevelChunkSection[sectionCount];
        boolean hasAnyBlocks = false;

        for (SerializableChunkData.SectionData secData : parsed.sectionData()) {
            LevelChunkSection sec = secData.chunkSection();
            if (sec == null) continue;
            int idx = level.getSectionIndexFromSectionY(secData.y());
            if (idx < 0 || idx >= sectionCount) continue;
            sections[idx] = sec;
            if (!sec.hasOnlyAir()) {
                hasAnyBlocks = true;
            }
        }
        if (!hasAnyBlocks) {
            return null;
        }

        for (int i = 0; i < sectionCount; i++) {
            if (sections[i] == null) {
                sections[i] = new LevelChunkSection(containerFactory);
            }
        }

        ProtoChunk proto = new ProtoChunk(
                pos, UpgradeData.EMPTY, sections,
                new ProtoChunkTicks<>(), new ProtoChunkTicks<>(),
                level, containerFactory, null
        );
        proto.setPersistedStatus(ChunkStatus.FULL);
        Heightmap.primeHeightmaps(proto, DH_HEIGHTMAPS);
        proto.setLightCorrect(true);
        return proto;
    }

    private DhBridge resolveBridge() {
        if (bridge != null) return bridge;
        if (bridgeAttempted) return null;
        synchronized (this) {
            if (bridge != null) return bridge;
            if (bridgeAttempted) return null;
            bridgeAttempted = true;
            bridge = DhBridge.tryCreate();
            return bridge;
        }
    }

    private static boolean isDhLoadedSafe() {
        try {
            return EarthGpsServices.platform().isModLoaded(DH_MOD_ID);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static final class DhBridge {
        private final Field terrainRepoField;
        private final Field worldProxyField;
        private final Method getAllLoadedLevelWrappers;
        private final Method getWrappedMcObject;
        private final Method overwriteChunkDataAsync;
        private final Field resultSuccessField;

        private final Object worldChunkUpdateManager;
        private final Method getByLevelWrapper;
        private final Method getQueuedCount;
        private final Field maxSizeField;

        private final Method getChunkToLodBuilderExecutor;
        private final Method getUpdatePropagatorExecutor;
        private final Method getRenderLoadingExecutor;
        private final Method executorGetQueueSize;
        private final Method executorGetRunningTaskCount;

        private DhBridge(
                Field terrainRepoField,
                Field worldProxyField,
                Method getAllLoadedLevelWrappers,
                Method getWrappedMcObject,
                Method overwriteChunkDataAsync,
                Field resultSuccessField,
                Object worldChunkUpdateManager,
                Method getByLevelWrapper,
                Method getQueuedCount,
                Field maxSizeField,
                Method getChunkToLodBuilderExecutor,
                Method getUpdatePropagatorExecutor,
                Method getRenderLoadingExecutor,
                Method executorGetQueueSize,
                Method executorGetRunningTaskCount
        ) {
            this.terrainRepoField = terrainRepoField;
            this.worldProxyField = worldProxyField;
            this.getAllLoadedLevelWrappers = getAllLoadedLevelWrappers;
            this.getWrappedMcObject = getWrappedMcObject;
            this.overwriteChunkDataAsync = overwriteChunkDataAsync;
            this.resultSuccessField = resultSuccessField;
            this.worldChunkUpdateManager = worldChunkUpdateManager;
            this.getByLevelWrapper = getByLevelWrapper;
            this.getQueuedCount = getQueuedCount;
            this.maxSizeField = maxSizeField;
            this.getChunkToLodBuilderExecutor = getChunkToLodBuilderExecutor;
            this.getUpdatePropagatorExecutor = getUpdatePropagatorExecutor;
            this.getRenderLoadingExecutor = getRenderLoadingExecutor;
            this.executorGetQueueSize = executorGetQueueSize;
            this.executorGetRunningTaskCount = executorGetRunningTaskCount;
        }

        static DhBridge tryCreate() {
            try {
                Class<?> delayedCls = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed");
                Field terrainRepoField = delayedCls.getField("terrainRepo");
                Field worldProxyField = delayedCls.getField("worldProxy");

                Class<?> worldProxyCls = Class.forName("com.seibel.distanthorizons.api.interfaces.world.IDhApiWorldProxy");
                Class<?> levelWrapperCls = Class.forName("com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper");
                Class<?> terrainRepoCls = Class.forName("com.seibel.distanthorizons.api.interfaces.data.IDhApiTerrainDataRepo");
                Class<?> resultCls = Class.forName("com.seibel.distanthorizons.api.objects.DhApiResult");

                Method getAllLoadedLevelWrappers = worldProxyCls.getMethod("getAllLoadedLevelWrappers");
                Method getWrappedMcObject = levelWrapperCls.getMethod("getWrappedMcObject");
                Method overwriteChunkDataAsync = terrainRepoCls.getMethod("overwriteChunkDataAsync", levelWrapperCls, Object[].class);
                Field resultSuccessField = resultCls.getField("success");

                Object worldChunkUpdateManager = null;
                Method getByLevelWrapper = null;
                Method getQueuedCount = null;
                Field maxSizeField = null;
                try {
                    Class<?> sharedApiCls = Class.forName("com.seibel.distanthorizons.core.api.internal.SharedApi");
                    Class<?> internalLevelCls = Class.forName("com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper");
                    Class<?> queueMgrCls = Class.forName("com.seibel.distanthorizons.core.api.internal.chunkUpdating.ChunkUpdateQueueManager");
                    worldChunkUpdateManager = sharedApiCls.getField("WORLD_CHUNK_UPDATE_MANAGER").get(null);
                    getByLevelWrapper = worldChunkUpdateManager.getClass().getMethod("getByLevelWrapper", internalLevelCls);
                    getQueuedCount = queueMgrCls.getMethod("getQueuedCount");
                    maxSizeField = queueMgrCls.getField("maxSize");
                } catch (Throwable ignored) {
                    worldChunkUpdateManager = null;
                }

                Method getChunkToLodBuilderExecutor = null;
                Method getUpdatePropagatorExecutor = null;
                Method getRenderLoadingExecutor = null;
                Method executorGetQueueSize = null;
                Method executorGetRunningTaskCount = null;
                try {
                    Class<?> threadPoolUtilCls = Class.forName("com.seibel.distanthorizons.core.util.threading.ThreadPoolUtil");
                    Class<?> executorCls = Class.forName("com.seibel.distanthorizons.core.util.threading.PriorityTaskPicker$Executor");
                    getChunkToLodBuilderExecutor = threadPoolUtilCls.getMethod("getChunkToLodBuilderExecutor");
                    getUpdatePropagatorExecutor = threadPoolUtilCls.getMethod("getUpdatePropagatorExecutor");
                    getRenderLoadingExecutor = threadPoolUtilCls.getMethod("getRenderLoadingExecutor");
                    executorGetQueueSize = executorCls.getMethod("getQueueSize");
                    executorGetRunningTaskCount = executorCls.getMethod("getRunningTaskCount");
                } catch (Throwable ignored) {
                    getChunkToLodBuilderExecutor = null;
                    getUpdatePropagatorExecutor = null;
                    getRenderLoadingExecutor = null;
                    executorGetQueueSize = null;
                    executorGetRunningTaskCount = null;
                }

                return new DhBridge(
                        terrainRepoField, worldProxyField,
                        getAllLoadedLevelWrappers, getWrappedMcObject, overwriteChunkDataAsync, resultSuccessField,
                        worldChunkUpdateManager, getByLevelWrapper, getQueuedCount, maxSizeField,
                        getChunkToLodBuilderExecutor, getUpdatePropagatorExecutor, getRenderLoadingExecutor,
                        executorGetQueueSize, executorGetRunningTaskCount
                );
            } catch (Throwable t) {
                LOGGER.warn("Distant Horizons detected, but runtime API bridge failed to initialize: {}", t.getMessage());
                return null;
            }
        }

        boolean supportsQueueInspection() {
            return worldChunkUpdateManager != null && getByLevelWrapper != null && getQueuedCount != null;
        }

        boolean supportsThreadPoolInspection() {
            return executorGetQueueSize != null && executorGetRunningTaskCount != null;
        }

        Object findServerLevelWrapper(ServerLevel level) {
            try {
                Object proxy = worldProxyField.get(null);
                if (proxy == null) return null;
                Object iterable = getAllLoadedLevelWrappers.invoke(proxy);
                if (!(iterable instanceof Iterable<?> wrappers)) return null;
                for (Object wrapper : wrappers) {
                    if (wrapper != null && getWrappedMcObject.invoke(wrapper) == level) {
                        return wrapper;
                    }
                }
            } catch (Throwable ignored) {}
            return null;
        }

        int getQueuedCount(Object dhLevelWrapper) {
            if (!supportsQueueInspection()) return 0;
            try {
                Object mgr = getByLevelWrapper.invoke(worldChunkUpdateManager, dhLevelWrapper);
                if (mgr == null) return 0;
                return (Integer) getQueuedCount.invoke(mgr);
            } catch (Throwable ignored) {
                return 0;
            }
        }

        int getMaxQueueSize(Object dhLevelWrapper) {
            if (!supportsQueueInspection() || maxSizeField == null) return 0;
            try {
                Object mgr = getByLevelWrapper.invoke(worldChunkUpdateManager, dhLevelWrapper);
                if (mgr == null) return 0;
                return maxSizeField.getInt(mgr);
            } catch (Throwable ignored) {
                return 0;
            }
        }

        int getLodBuilderPendingCount() {
            return getPendingCount(getChunkToLodBuilderExecutor);
        }

        int getUpdatePropagatorPendingCount() {
            return getPendingCount(getUpdatePropagatorExecutor);
        }

        int getRenderLoaderPendingCount() {
            return getPendingCount(getRenderLoadingExecutor);
        }

        private int getPendingCount(Method executorGetter) {
            if (!supportsThreadPoolInspection() || executorGetter == null) return 0;
            try {
                Object executor = executorGetter.invoke(null);
                if (executor == null) return 0;
                int queued = (Integer) executorGetQueueSize.invoke(executor);
                int running = (Integer) executorGetRunningTaskCount.invoke(executor);
                return Math.max(0, queued) + Math.max(0, running);
            } catch (Throwable ignored) {
                return 0;
            }
        }

        boolean overwriteChunkAsync(Object dhLevelWrapper, ProtoChunk proto, ServerLevel level) {
            try {
                Object repo = terrainRepoField.get(null);
                if (repo == null) return false;
                Object res = overwriteChunkDataAsync.invoke(repo, dhLevelWrapper, new Object[]{proto, level});
                if (res != null) {
                    return resultSuccessField.getBoolean(res);
                }
            } catch (Throwable ignored) {}
            return false;
        }
    }
}
