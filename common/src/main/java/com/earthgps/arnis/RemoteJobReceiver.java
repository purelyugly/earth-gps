package com.earthgps.arnis;

import com.earthgps.EarthGpsContext;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.config.ZoneManifestStore;
import com.earthgps.net.ArnisPayloads;
import net.minecraft.ChatFormatting;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.storage.LevelResource;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.util.ServerMc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class RemoteJobReceiver implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(RemoteJobReceiver.class);
    private static final long MAX_UPLOAD_BYTES = 512L * 1024L * 1024L;

    @FunctionalInterface
    interface HostFallbackHandler {
        void onFallback(MinecraftServer server, ArnisJobSpec failedSpec, String failedWorkerName);
    }

    record RemoteSummary(UUID jobId, String workerName, String requesterName, String description) {}

    private static final class ActiveRemoteJob {
        final UUID jobId;
        final UUID workerId;
        final String workerName;
        final ArnisJobSpec spec;
        volatile Path zipFile;
        volatile Path unpackedDir;
        OutputStream zipOut;
        int nextSeq = 0;
        long receivedBytes = 0L;
        boolean transferComplete;

        ActiveRemoteJob(UUID jobId, UUID workerId, String workerName, ArnisJobSpec spec) {
            this.jobId = jobId;
            this.workerId = workerId;
            this.workerName = workerName;
            this.spec = spec;
        }

        synchronized void closeStream() {
            if (zipOut != null) {
                try { zipOut.close(); } catch (Exception ignored) {}
                zipOut = null;
            }
        }
    }

    private final EarthGpsContext ctx;
    private final HostGenConfig hostConfig;
    private final AnvilChunkImporter chunkImporter;
    private final ArnisBossBar bossBar;
    private final HostFallbackHandler fallbackHandler;
    private final ExecutorService ioPool;
    private final Map<UUID, ActiveRemoteJob> jobsById = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> workerToJob = new ConcurrentHashMap<>();

    RemoteJobReceiver(
            EarthGpsContext ctx,
            HostGenConfig hostConfig,
            AnvilChunkImporter chunkImporter,
            ArnisBossBar bossBar,
            HostFallbackHandler fallbackHandler
    ) {
        this.ctx = ctx;
        this.hostConfig = hostConfig;
        this.chunkImporter = chunkImporter;
        this.bossBar = bossBar;
        this.fallbackHandler = fallbackHandler;
        this.ioPool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "earthgps-remote-io");
            t.setDaemon(true);
            return t;
        });
    }

    boolean isWorkerBusy(UUID workerId) {
        return workerToJob.containsKey(workerId);
    }

    boolean hasAnyActive() {
        return !jobsById.isEmpty();
    }

    List<RemoteSummary> activeSummaries() {
        List<RemoteSummary> list = new ArrayList<>();
        for (ActiveRemoteJob job : jobsById.values()) {
            list.add(new RemoteSummary(job.jobId, job.workerName, job.spec.requesterName(), job.spec.description()));
        }
        return list;
    }

    boolean dispatchJob(MinecraftServer server, ServerPlayer workerPlayer, ArnisJobSpec spec) {
        UUID workerId = workerPlayer.getUUID();
        UUID jobId = UUID.randomUUID();
        if (workerToJob.putIfAbsent(workerId, jobId) != null) {
            return false;
        }

        String workerName = ServerMc.playerName(workerPlayer);
        ActiveRemoteJob job = new ActiveRemoteJob(jobId, workerId, workerName, spec);
        jobsById.put(jobId, job);

        WorldTileGrid.TileRect worldRect = spec.localRect() != null
                ? spec.localRect().offsetBy(spec.offsetX(), spec.offsetZ())
                : null;
        bossBar.start(server, jobId, spec.requesterName(), workerName, spec.displayLabel(), worldRect);

        Path liveWorldDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        ArnisGenSettings settings = ArnisGenSettings.load(liveWorldDir);
        int uploadLimit = hostConfig.uploadLimitKBps();

        ioPool.submit(() -> {
            try {
                byte[] stagingZip = StagingZipCodec.packStagingInputs(liveWorldDir, spec.existingZone(), spec.mapIdOverride());
                server.execute(() -> {
                    if (!jobsById.containsKey(jobId)) return;
                    ServerPlayer onlineWorker = server.getPlayerList().getPlayer(workerId);
                    if (onlineWorker == null || onlineWorker.hasDisconnected()) {
                        abortJob(server, job, "worker disconnected");
                        return;
                    }
                    bossBar.update(server, job.jobId, GenerationProgress.Stage.GENERATING, null);
                    EarthGpsServices.network().sendToPlayer(onlineWorker, new ArnisPayloads.StartRemoteJob(
                            jobId, spec.bbox().toArnisArg(), settings, spec.timeoutSeconds(), uploadLimit, stagingZip));
                });
            } catch (Exception e) {
                LOGGER.error("Failed to pack staging inputs for remote job {}", jobId, e);
                server.execute(() -> abortJob(server, job, e.getMessage() != null ? e.getMessage() : "pack error"));
            }
        });
        return true;
    }

    void onProgress(MinecraftServer server, ServerPlayer sender, ArnisPayloads.RemoteJobProgress payload) {
        ActiveRemoteJob job = jobsById.get(payload.jobId());
        if (job == null || !job.workerId.equals(sender.getUUID())) return;

        int pct = Math.clamp(payload.percent(), 0, 100);
        GenerationProgress.Stage stage = "uploading".equals(payload.phase()) ? GenerationProgress.Stage.TRANSFERRING
                : "packing".equals(payload.phase()) ? GenerationProgress.Stage.PACKING : GenerationProgress.Stage.GENERATING;
        bossBar.update(server, job.jobId, stage, stage == GenerationProgress.Stage.PACKING ? null : pct);
    }

    void onChunk(MinecraftServer server, ServerPlayer sender, ArnisPayloads.RemoteJobChunk payload) {
        ActiveRemoteJob job = jobsById.get(payload.jobId());
        if (job == null || !job.workerId.equals(sender.getUUID())) return;

        try {
            synchronized (job) {
                if (payload.seq() != job.nextSeq || payload.totalChunks() <= 0 || payload.seq() >= payload.totalChunks()) {
                    abortJob(server, job, "out-of-order upload chunk");
                    return;
                }
                if (job.zipOut == null) {
                    job.zipFile = Files.createTempFile("earthgps-rx-", ".zip");
                    job.zipOut = new BufferedOutputStream(Files.newOutputStream(job.zipFile), 65536);
                }
                byte[] data = payload.data();
                job.receivedBytes += data.length;
                if (job.receivedBytes > MAX_UPLOAD_BYTES) {
                    abortJob(server, job, "upload size limit exceeded");
                    return;
                }
                job.zipOut.write(data);
                job.nextSeq++;

                if (job.nextSeq == payload.totalChunks()) {
                    job.closeStream();
                    job.transferComplete = true;
                    startUnpackAndImport(server, job);
                }
            }
        } catch (Exception e) {
            LOGGER.error("Failed receiving chunk for remote job {}", job.jobId, e);
            abortJob(server, job, "receive error");
        }
    }

    void onError(MinecraftServer server, ServerPlayer sender, ArnisPayloads.RemoteJobError payload) {
        ActiveRemoteJob job = jobsById.get(payload.jobId());
        if (job == null || !job.workerId.equals(sender.getUUID())) return;
        abortJob(server, job, payload.message());
    }

    boolean cancelForPlayer(MinecraftServer server, UUID playerId) {
        List<ActiveRemoteJob> targets = new ArrayList<>();
        for (ActiveRemoteJob job : jobsById.values()) {
            if (job.spec.requesterId().equals(playerId) || job.workerId.equals(playerId)) {
                targets.add(job);
            }
        }
        if (targets.isEmpty()) return false;

        for (ActiveRemoteJob target : targets) {
            if (!cleanupJob(server, target)) continue;
            ServerPlayer worker = server.getPlayerList().getPlayer(target.workerId);
            if (worker != null && !worker.hasDisconnected()) {
                EarthGpsServices.network().sendToPlayer(worker, new ArnisPayloads.CancelRemoteJob(target.jobId));
            }
            bossBar.finish(server, target.jobId, ArnisBossBar.Outcome.CANCELLED, chunkImporter.resultForJob(target.jobId), null);
            chunkImporter.cancelJob(target.jobId);
        }
        return true;
    }

    void onWorkerDisconnected(MinecraftServer server, UUID workerId) {
        UUID jobId = workerToJob.get(workerId);
        if (jobId == null) return;
        ActiveRemoteJob job = jobsById.get(jobId);
        if (job != null && !job.transferComplete) {
            abortJob(server, job, "worker disconnected");
        }
    }

    void clearAll() {
        for (ActiveRemoteJob job : jobsById.values()) {
            job.closeStream();
            deleteTempFiles(job);
        }
        jobsById.clear();
        workerToJob.clear();
    }

    @Override
    public void close() {
        clearAll();
        ioPool.shutdownNow();
    }

    private void startUnpackAndImport(MinecraftServer server, ActiveRemoteJob job) {
        bossBar.update(server, job.jobId, GenerationProgress.Stage.TRANSFERRING, 100);

        ioPool.submit(() -> {
            try {
                if (!jobsById.containsKey(job.jobId)) return;
                Path unpackDir = Files.createTempDirectory("earthgps-rx-stage-");
                job.unpackedDir = unpackDir;
                StagingZipCodec.unpackFile(job.zipFile, unpackDir);
                if (!jobsById.containsKey(job.jobId)) {
                    ArnisProcessRunner.deleteQuietly(unpackDir);
                    return;
                }

                Path stagedManifest = unpackDir.resolve(WorldGeoConfig.ARNIS_MANIFEST_FILE);
                WorldGeoConfig.BlockBounds newArea = Files.isRegularFile(stagedManifest)
                        ? ZoneManifestStore.extractLatestAreaBounds(stagedManifest)
                        : null;

                AnvilChunkImporter.RegionPlan rawPlan = AnvilChunkImporter.scanStagedRegions(
                        ArnisProcessRunner.resolveRegionDir(unpackDir), newArea, job.spec.offsetX(), job.spec.offsetZ());

                AnvilChunkImporter.RegionPlan plan = !job.spec.regenerate() && job.spec.existingZone() != null
                        ? AnvilChunkImporter.excludeExisting(rawPlan, job.spec.existingZone().localBounds()) : rawPlan;
                if (rawPlan.totalChunks() > 0 && plan.totalChunks() == 0) {
                    server.execute(() -> {
                        bossBar.finish(server, job.jobId, ArnisBossBar.Outcome.NO_CHANGES, null, null);
                        teleportAfterNoChanges(server, job.spec);
                        cleanupJob(server, job);
                    });
                    return;
                }
                if (plan.totalChunks() == 0) {
                    server.execute(() -> abortJob(server, job, "no chunks received"));
                    return;
                }

                server.execute(() -> {
                    if (!jobsById.containsKey(job.jobId)) return;
                    AnvilChunkImporter.RegionPlan latestPlan = AnvilChunkImporter.excludeExisting(plan,
                            job.spec.protectedBounds(ctx.worldConfig().getWorldInfo(server)));
                    if (latestPlan.totalChunks() == 0) {
                        bossBar.finish(server, job.jobId, ArnisBossBar.Outcome.NO_CHANGES, null, null);
                        teleportAfterNoChanges(server, job.spec);
                        cleanupJob(server, job);
                        return;
                    }
                    bossBar.update(server, job.jobId, GenerationProgress.Stage.WAITING, null);
                    chunkImporter.enqueue(
                            job.jobId,
                            latestPlan,
                            progress -> bossBar.update(server, job.jobId,
                                    progress.syncing() ? GenerationProgress.Stage.SYNCING : GenerationProgress.Stage.APPLYING,
                                    progress.syncing() ? null : progress.percent()),
                            imported -> finishImport(server, job, unpackDir, stagedManifest, latestPlan, imported),
                            () -> cleanupJob(server, job)
                    );
                });
            } catch (Exception e) {
                LOGGER.error("Failed unpacking remote job {}", job.jobId, e);
                server.execute(() -> abortJob(server, job, e.getMessage() != null ? e.getMessage() : "unpack error"));
            }
        });
    }

    private void finishImport(
            MinecraftServer server, ActiveRemoteJob job, Path unpackDir, Path stagedManifest,
            AnvilChunkImporter.RegionPlan importedPlan, AnvilChunkImporter.ImportResult imported
    ) {
        ArnisJobSpec spec = job.spec;
        boolean complete = imported.complete() && Files.isRegularFile(stagedManifest);
        boolean handedToDh = false;
        try {
            if (complete) {
                var overworld = server.overworld();
                var mapRemap = StagedEntitiesAndMapsImporter.importMaps(overworld, unpackDir.resolve("data"));
                StagedEntitiesAndMapsImporter.importPreparedEntities(
                        overworld, imported.entityChunks(), importedPlan.offsetX(), importedPlan.offsetZ(),
                        mapRemap, spec.regenerate());

                if (spec.existingZone() != null) {
                    ctx.worldConfig().mergeExistingZone(server, spec.existingZone(), stagedManifest);
                } else if (spec.targetZoneId() == 0) {
                    ctx.worldConfig().mergeRootZone(server, stagedManifest);
                } else {
                    ctx.worldConfig().registerNewZone(
                            server, spec.targetZoneId(), spec.newZoneName(), spec.offsetX(), spec.offsetZ(), stagedManifest);
                }
                handedToDh = chunkImporter.feedDistantHorizonsAsync(
                        overworld, importedPlan, () -> ArnisProcessRunner.deleteQuietly(unpackDir));
            }
        } catch (Exception e) {
            complete = false;
            LOGGER.error("Failed updating manifest for remote job {}", job.jobId, e);
        } finally {
            cleanupJob(server, job, !handedToDh);
        }

        bossBar.finish(server, job.jobId, complete ? ArnisBossBar.Outcome.COMPLETE : imported.complete() ? ArnisBossBar.Outcome.MAPPING_FAILED : ArnisBossBar.Outcome.INCOMPLETE, imported, null);
        ServerPlayer requester = server.getPlayerList().getPlayer(spec.requesterId());
        if (complete && requester != null && !requester.hasDisconnected()) {
            if (!com.earthgps.game.MatchLobby.contains(server.overworld())) {
                ServerMc.playPlayerSound(requester, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.8f, 1.2f);
            }
            if (spec.tpLat() != null && spec.tpLon() != null) {
                ctx.teleportHandler().handleCoordsTeleportSilent(requester.createCommandSourceStack(), spec.tpLat(), spec.tpLon(), spec.tpLabel());
            }
        }
    }

    private void teleportAfterNoChanges(MinecraftServer server, ArnisJobSpec spec) {
        if (spec.tpLat() == null || spec.tpLon() == null) return;
        ServerPlayer requester = server.getPlayerList().getPlayer(spec.requesterId());
        if (requester != null && !requester.hasDisconnected()) {
            ctx.teleportHandler().handleCoordsTeleportSilent(
                    requester.createCommandSourceStack(), spec.tpLat(), spec.tpLon(), spec.tpLabel());
        }
    }

    private void abortJob(MinecraftServer server, ActiveRemoteJob job, String reason) {
        if (!cleanupJob(server, job)) return;
        LOGGER.warn("Remote generation {} failed: {}", job.jobId, reason);
        bossBar.finish(server, job.jobId, ArnisBossBar.Outcome.FAILED, chunkImporter.resultForJob(job.jobId), reason);
        chunkImporter.cancelJob(job.jobId);
        if (job.spec.fallbackToHost() && fallbackHandler != null) {
            server.execute(() -> fallbackHandler.onFallback(server, job.spec, job.workerName));
        }
    }

    private boolean cleanupJob(MinecraftServer server, ActiveRemoteJob job) {
        return cleanupJob(server, job, true);
    }

    private boolean cleanupJob(MinecraftServer server, ActiveRemoteJob job, boolean deleteUnpacked) {
        if (!jobsById.remove(job.jobId, job)) return false;
        workerToJob.remove(job.workerId, job.jobId);
        job.closeStream();
        Path unpack = deleteUnpacked ? job.unpackedDir : null;
        Path zip = job.zipFile;
        ioPool.submit(() -> {
            ArnisProcessRunner.deleteQuietly(unpack);
            if (zip != null) {
                try { Files.deleteIfExists(zip); } catch (Exception ignored) {}
            }
        });
        return true;
    }

    private static void deleteTempFiles(ActiveRemoteJob job) {
        ArnisProcessRunner.deleteQuietly(job.unpackedDir);
        if (job.zipFile != null) {
            try { Files.deleteIfExists(job.zipFile); } catch (Exception ignored) {}
        }
    }

}
