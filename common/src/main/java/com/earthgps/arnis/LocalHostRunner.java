package com.earthgps.arnis;

import com.earthgps.EarthGpsContext;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.config.ZoneManifestStore;
import com.earthgps.i18n.ModMessages;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import com.earthgps.util.ServerMc;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

final class LocalHostRunner implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(LocalHostRunner.class);

    private static final class ActiveLocalJob {
        final UUID jobId = UUID.randomUUID();
        final ArnisJobSpec spec;
        final String hostLabel;
        final AtomicReference<Process> process = new AtomicReference<>();
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        volatile Path stagingRoot;
        volatile double lastPercent = 0.0;

        ActiveLocalJob(ArnisJobSpec spec, String hostLabel) {
            this.spec = spec;
            this.hostLabel = hostLabel;
        }
    }

    private final EarthGpsContext ctx;
    private final HostGenConfig hostConfig;
    private final AnvilChunkImporter chunkImporter;
    private final ArnisBossBar bossBar;
    private final ArnisJobQueue jobQueue;
    private final ExecutorService worker;
    private final AtomicReference<ActiveLocalJob> activeJob = new AtomicReference<>();

    LocalHostRunner(EarthGpsContext ctx, HostGenConfig hostConfig, AnvilChunkImporter chunkImporter, ArnisBossBar bossBar) {
        this.ctx = ctx;
        this.hostConfig = hostConfig;
        this.chunkImporter = chunkImporter;
        this.bossBar = bossBar;
        this.jobQueue = new ArnisJobQueue();
        this.worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "earthgps-arnis-worker");
            t.setDaemon(true);
            return t;
        });
    }

    boolean isBusy() {
        return activeJob.get() != null;
    }

    String hostLabel(MinecraftServer server) {
        return resolveHostName(server);
    }

    boolean isActiveRequester(UUID playerId) {
        ActiveLocalJob local = activeJob.get();
        return local != null && local.spec.requesterId().equals(playerId);
    }

    boolean runOrQueueSpec(MinecraftServer server, ArnisJobSpec spec) {
        Path exe = hostConfig.resolveExecutable();
        if (exe == null || spec == null) return false;
        if (activeJob.get() == null && launch(server, exe, spec)) {
            return true;
        }
        ArnisJobQueue.RectRequest fallbackReq = spec.toFallbackRequest(spec.displayLabel());
        if (fallbackReq == null) return false;
        jobQueue.enqueue(fallbackReq, true);
        server.execute(() -> drainQueueIfIdle(server));
        return true;
    }

    ArnisGenerationService.ActiveSummary activeSummary() {
        ActiveLocalJob local = activeJob.get();
        return local != null ? new ArnisGenerationService.ActiveSummary(local.hostLabel, local.spec.requesterName(), local.spec.description()) : null;
    }

    List<ArnisJobQueue.Request> queuedSnapshot() {
        return jobQueue.snapshot();
    }

    int cancelQueuedForPlayer(UUID playerId) {
        return jobQueue.cancelForPlayer(playerId);
    }

    void submitAsync(Runnable task) {
        worker.submit(task);
    }

    int runOrQueue(CommandSourceStack source, ArnisJobQueue.Request req) {
        ModMessages msg = ctx.messages();
        Path exe = hostConfig.resolveExecutable();
        if (exe == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.styled(req.lang(), "earthgps.arnis.not_configured",
                            ChatFormatting.RED, ChatFormatting.YELLOW, hostConfig.defaultArnisDir().toString()));
            return 0;
        }

        MinecraftServer server = source.getServer();
        Path worldDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        if (activeJob.get() == null) {
            ArnisJobSpec spec = ArnisJobSpec.fromRequest(req, ctx.worldConfig(), ctx.worldConfig().getWorldInfo(server), worldDir, hostConfig);
            if (spec == null) {
                ServerNotifier.notifyOrChatSuccess(source, Kind.WARNING, "arnis",
                        msg.text(req.lang(), "earthgps.arnis.already_generated", ChatFormatting.YELLOW), false);
                return 1;
            }
            if (launch(server, exe, spec)) return 1;
        }

        ArnisJobQueue.EnqueueResult res = jobQueue.enqueue(req);
        if (res.status() == ArnisJobQueue.EnqueueStatus.QUEUE_FULL) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.text(req.lang(), "earthgps.arnis.queue.full", ChatFormatting.RED));
            return 0;
        }
        if (res.status() == ArnisJobQueue.EnqueueStatus.PLAYER_LIMIT) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.styled(req.lang(), "earthgps.arnis.queue.player_limit",
                            ChatFormatting.RED, ChatFormatting.WHITE, String.valueOf(ArnisJobQueue.MAX_PER_PLAYER)));
            return 0;
        }

        MutableComponent line = msg.styled(req.lang(), "earthgps.arnis.queue.added",
                        ChatFormatting.YELLOW, ChatFormatting.WHITE, String.valueOf(res.position()), WorkerOfferUi.requestLabel(msg, req.lang(), req))
                .append(Component.literal(" "))
                .append(msg.text(req.lang(), "earthgps.arnis.queue.btn_cancel", ChatFormatting.RED)
                        .withStyle(s -> s.withUnderlined(true)
                                .withClickEvent(new ClickEvent.RunCommand("/gpsadmin arnis cancel"))
                                .withHoverEvent(new HoverEvent.ShowText(
                                        msg.text(req.lang(), "earthgps.arnis.queue.btn_cancel_hover", ChatFormatting.RED)))));
        ServerNotifier.notifyOrChatSuccess(source, Kind.INFO, "arnis",
                msg.styled(req.lang(), "earthgps.arnis.queue.added",
                        ChatFormatting.YELLOW, ChatFormatting.WHITE, String.valueOf(res.position()), WorkerOfferUi.requestLabel(msg, req.lang(), req))
                        .getString(), "", 3600, () -> line, false);
        return 1;
    }

    boolean cancelActive(MinecraftServer server) {
        ActiveLocalJob job = activeJob.get();
        if (job == null) return false;
        job.cancelled.set(true);
        Process p = job.process.get();
        if (p != null) p.destroyForcibly();
        bossBar.finish(server, job.jobId, ArnisBossBar.Outcome.CANCELLED, chunkImporter.resultForJob(job.jobId), null);
        if (chunkImporter.cancelJob(job.jobId)) {
            activeJob.compareAndSet(job, null);
            Path staging = job.stagingRoot;
            worker.submit(() -> ArnisProcessRunner.deleteQuietly(staging));
        }
        server.execute(() -> drainQueueIfIdle(server));
        return true;
    }

    void stopAll() {
        jobQueue.clear();
        ActiveLocalJob job = activeJob.getAndSet(null);
        if (job != null) {
            job.cancelled.set(true);
            Process p = job.process.get();
            if (p != null) p.destroyForcibly();
            ArnisProcessRunner.deleteQuietly(job.stagingRoot);
        }
    }

    @Override
    public void close() {
        stopAll();
        worker.shutdownNow();
    }

    private boolean launch(MinecraftServer server, Path exe, ArnisJobSpec spec) {
        ActiveLocalJob job = new ActiveLocalJob(spec, resolveHostName(server));
        if (!activeJob.compareAndSet(null, job)) return false;

        Path liveWorldDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        ArnisGenSettings settings = spec.settingsOverride() != null
                ? spec.settingsOverride()
                : ArnisGenSettings.load(liveWorldDir);

        WorldTileGrid.TileRect worldRect = spec.localRect() != null
                ? spec.localRect().offsetBy(spec.offsetX(), spec.offsetZ())
                : null;
        bossBar.start(server, job.jobId, spec.requesterName(), job.hostLabel, spec.displayLabel(), worldRect);

        worker.submit(() -> executeWorker(server, liveWorldDir, exe, settings, job));
        return true;
    }

    private void drainQueueIfIdle(MinecraftServer server) {
        if (activeJob.get() != null) return;
        Path exe = hostConfig.resolveExecutable();
        if (exe == null) return;
        Path worldDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();

        while (activeJob.get() == null) {
            ArnisJobQueue.Request next = jobQueue.pollNext();
            if (next == null) return;
            ArnisJobSpec spec = ArnisJobSpec.fromRequest(next, ctx.worldConfig(), ctx.worldConfig().getWorldInfo(server), worldDir, hostConfig);
            if (spec == null) {
                ServerPlayer p = server.getPlayerList().getPlayer(next.requesterId());
                if (p != null && !p.hasDisconnected()) {
                    ServerNotifier.notifyOrChatPlayer(p, Kind.WARNING, "arnis",
                            ctx.messages().text(next.lang(), "earthgps.arnis.already_generated", ChatFormatting.YELLOW));
                }
                continue;
            }
            if (launch(server, exe, spec)) return;
        }
    }

    private void executeWorker(
            MinecraftServer server, Path liveWorldDir, Path exe, ArnisGenSettings settings, ActiveLocalJob job
    ) {
        ArnisJobSpec spec = job.spec;
        Path stagingRoot = null;
        try {
            stagingRoot = Files.createTempDirectory("earthgps-arnis-");
            job.stagingRoot = stagingRoot;
            String stagingName = "stage_z" + spec.targetZoneId();
            Path stagingWorld = ArnisProcessRunner.prepareStagingWorld(
                    liveWorldDir, spec.existingZone(), stagingName, stagingRoot, spec.mapIdOverride());

            bossBar.update(server, job.jobId, GenerationProgress.Stage.GENERATING, null);
            ArnisProcessRunner.RunResult result = ArnisProcessRunner.runArnis(
                    exe, stagingRoot, stagingName, spec.bbox(), settings,
                    spec.timeoutSeconds(), job.process, job.cancelled,
                    ev -> handleProgress(server, job, ev));

            if (result.cancelled()) {
                activeJob.compareAndSet(job, null);
                bossBar.finish(server, job.jobId, ArnisBossBar.Outcome.CANCELLED, null, null);
                ArnisProcessRunner.deleteQuietly(stagingRoot);
                server.execute(() -> drainQueueIfIdle(server));
                return;
            }
            if (!result.isSuccess()) {
                String reason = result.timedOut()
                        ? ("timeout (" + spec.timeoutSeconds() + "s)")
                        : (result.errorMessage() != null && !result.errorMessage().isBlank()
                            ? result.errorMessage() : ("exit code " + result.exitCode()));
                LOGGER.warn("Arnis generation failed: {}", reason);
                failJob(server, job, stagingRoot, reason);
                return;
            }
            LOGGER.info("Arnis process finished in {}s ({} chunks)",
                    String.format(java.util.Locale.US, "%.1f", result.wallSeconds()), result.chunks());

            Path stagedManifest = stagingWorld.resolve(WorldGeoConfig.ARNIS_MANIFEST_FILE);
            WorldGeoConfig.BlockBounds newArea = Files.isRegularFile(stagedManifest)
                    ? ZoneManifestStore.extractLatestAreaBounds(stagedManifest)
                    : null;

            bossBar.update(server, job.jobId, GenerationProgress.Stage.PACKING, null);
            AnvilChunkImporter.RegionPlan rawPlan = AnvilChunkImporter.scanStagedRegions(
                    ArnisProcessRunner.resolveRegionDir(stagingWorld), newArea, spec.offsetX(), spec.offsetZ());

            AnvilChunkImporter.RegionPlan plan = !spec.regenerate() && spec.existingZone() != null
                    ? AnvilChunkImporter.excludeExisting(rawPlan, spec.existingZone().localBounds()) : rawPlan;
            if (rawPlan.totalChunks() > 0 && plan.totalChunks() == 0) {
                Path unusedStaging = stagingRoot;
                server.execute(() -> {
                    bossBar.finish(server, job.jobId, ArnisBossBar.Outcome.NO_CHANGES, null, null);
                    activeJob.compareAndSet(job, null);
                    worker.submit(() -> ArnisProcessRunner.deleteQuietly(unusedStaging));
                    teleportAfterNoChanges(server, spec);
                    drainQueueIfIdle(server);
                });
                return;
            }
            if (plan.totalChunks() == 0) {
                failJob(server, job, stagingRoot, "no chunks produced");
                return;
            }

            Path finalStagingRoot = stagingRoot;
            server.execute(() -> {
                if (job.cancelled.get() || activeJob.get() != job) {
                    activeJob.compareAndSet(job, null);
                    worker.submit(() -> ArnisProcessRunner.deleteQuietly(finalStagingRoot));
                    drainQueueIfIdle(server);
                    return;
                }
                AnvilChunkImporter.RegionPlan latestPlan = AnvilChunkImporter.excludeExisting(plan,
                        spec.protectedBounds(ctx.worldConfig().getWorldInfo(server)));
                if (latestPlan.totalChunks() == 0) {
                    bossBar.finish(server, job.jobId, ArnisBossBar.Outcome.NO_CHANGES, null, null);
                    activeJob.compareAndSet(job, null);
                    worker.submit(() -> ArnisProcessRunner.deleteQuietly(finalStagingRoot));
                    teleportAfterNoChanges(server, spec);
                    drainQueueIfIdle(server);
                    return;
                }
                bossBar.update(server, job.jobId, GenerationProgress.Stage.WAITING, null);
                chunkImporter.enqueue(
                    job.jobId,
                    latestPlan,
                    progress -> bossBar.update(server, job.jobId,
                            progress.syncing() ? GenerationProgress.Stage.SYNCING : GenerationProgress.Stage.APPLYING,
                            progress.syncing() ? null : progress.percent()),
                    imported -> finishImport(server, job, stagingWorld, stagedManifest, latestPlan, finalStagingRoot, imported),
                    () -> {
                        bossBar.finish(server, job.jobId, ArnisBossBar.Outcome.CANCELLED, null, null);
                        activeJob.compareAndSet(job, null);
                        worker.submit(() -> ArnisProcessRunner.deleteQuietly(finalStagingRoot));
                        drainQueueIfIdle(server);
                    }
                );
            });
        } catch (Exception e) {
            LOGGER.error("Arnis generation error", e);
            failJob(server, job, stagingRoot, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        }
    }

    private void finishImport(
            MinecraftServer server, ActiveLocalJob job, Path stagingWorld, Path stagedManifest,
            AnvilChunkImporter.RegionPlan importedPlan, Path stagingRoot, AnvilChunkImporter.ImportResult imported
    ) {
        ArnisJobSpec spec = job.spec;
        boolean complete = imported.complete() && Files.isRegularFile(stagedManifest);
        boolean handedToDh = false;
        try {
            if (complete) {
                var overworld = server.overworld();
                var mapRemap = StagedEntitiesAndMapsImporter.importMaps(overworld, stagingWorld.resolve("data"));
                StagedEntitiesAndMapsImporter.importPreparedEntities(
                        overworld, importedPlan, imported.entityChunks(), importedPlan.offsetX(), importedPlan.offsetZ(),
                        mapRemap, true);

                if (spec.existingZone() != null) {
                    ctx.worldConfig().mergeExistingZone(server, spec.existingZone(), stagedManifest);
                } else if (spec.targetZoneId() == 0) {
                    ctx.worldConfig().mergeRootZone(server, stagedManifest);
                } else {
                    ctx.worldConfig().registerNewZone(
                            server, spec.targetZoneId(), spec.newZoneName(), spec.offsetX(), spec.offsetZ(), stagedManifest);
                }
                handedToDh = chunkImporter.feedDistantHorizonsAsync(
                        overworld, importedPlan, () -> ArnisProcessRunner.deleteQuietly(stagingRoot));
            }
        } catch (Exception e) {
            complete = false;
            LOGGER.error("Failed to update zone manifest after import", e);
        } finally {
            // Outcome is published after manifest updates have completed.
            activeJob.compareAndSet(job, null);
            if (!handedToDh) {
                worker.submit(() -> ArnisProcessRunner.deleteQuietly(stagingRoot));
            }
        }

        bossBar.finish(server, job.jobId, complete ? ArnisBossBar.Outcome.COMPLETE : imported.complete() ? ArnisBossBar.Outcome.MAPPING_FAILED : ArnisBossBar.Outcome.INCOMPLETE,
                imported, null);
        ServerPlayer player = server.getPlayerList().getPlayer(spec.requesterId());
        if (complete && player != null && !player.hasDisconnected()) {
            if (!com.earthgps.game.MatchLobby.contains(server.overworld())) {
                ServerMc.playPlayerSound(player, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.8f, 1.2f);
            }
            if (spec.tpLat() != null && spec.tpLon() != null) {
                ctx.teleportHandler().handleCoordsTeleportSilent(player.createCommandSourceStack(), spec.tpLat(), spec.tpLon(), spec.tpLabel());
            }
        }
        drainQueueIfIdle(server);
    }

    private void teleportAfterNoChanges(MinecraftServer server, ArnisJobSpec spec) {
        if (spec.tpLat() == null || spec.tpLon() == null) return;
        ServerPlayer player = server.getPlayerList().getPlayer(spec.requesterId());
        if (player != null && !player.hasDisconnected()) {
            ctx.teleportHandler().handleCoordsTeleportSilent(
                    player.createCommandSourceStack(), spec.tpLat(), spec.tpLon(), spec.tpLabel());
        }
    }

    private void failJob(MinecraftServer server, ActiveLocalJob job, Path stagingRoot, String reason) {
        LOGGER.warn("Arnis job {} failed: {}", job.jobId, reason);
        activeJob.compareAndSet(job, null);
        bossBar.finish(server, job.jobId, ArnisBossBar.Outcome.FAILED, chunkImporter.resultForJob(job.jobId), reason);
        ArnisProcessRunner.deleteQuietly(stagingRoot);
        server.execute(() -> {
            drainQueueIfIdle(server);
        });
    }

    private void handleProgress(MinecraftServer server, ActiveLocalJob job, ArnisProgressParser.Event ev) {
        if (ev instanceof ArnisProgressParser.Phase phase && phase.progress() != null) {
            job.lastPercent = phase.progress();
        } else if (ev instanceof ArnisProgressParser.Progress prog) {
            job.lastPercent = prog.progress();
        } else {
            return;
        }
        int pct = Math.clamp((int) Math.round(job.lastPercent), 0, 100);
        if (Double.isFinite(job.lastPercent)) {
            bossBar.update(server, job.jobId, GenerationProgress.Stage.GENERATING, pct);
        }
    }

    private static String resolveHostName(MinecraftServer server) {
        if (server != null) {
            for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                if (ServerMc.isSingleplayerOwner(server, sp)) return ServerMc.playerName(sp);
            }
        }
        return "Host";
    }

}
