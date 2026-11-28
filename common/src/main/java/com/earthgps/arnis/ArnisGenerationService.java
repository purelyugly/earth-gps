package com.earthgps.arnis;

import com.earthgps.EarthGpsContext;
import com.earthgps.config.GeoZone;
import com.earthgps.i18n.ModMessages;
import com.earthgps.net.ArnisPayloads;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import com.earthgps.game.MatchLobby;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.util.ServerMc;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class ArnisGenerationService implements AutoCloseable {
    public record ActiveSummary(String workerName, String requesterName, String description) {}

    private final EarthGpsContext ctx;
    private final HostGenConfig hostConfig;
    private final AnvilChunkImporter chunkImporter;
    private final EdgePromptTracker edgeTracker;
    private final ArnisBossBar bossBar;
    private final RemoteWorkerRegistry workerRegistry;
    private final LocalHostRunner localRunner;
    private final RemoteJobReceiver remoteReceiver;
    private final CoopGenerationCoordinator coop;
    private volatile String cachedHostVersion = null;

    public ArnisGenerationService(EarthGpsContext ctx, HostGenConfig hostConfig, AnvilChunkImporter chunkImporter) {
        this.ctx = ctx;
        this.hostConfig = hostConfig;
        this.chunkImporter = chunkImporter;
        this.bossBar = new ArnisBossBar(ctx.messages());
        this.workerRegistry = new RemoteWorkerRegistry();
        this.localRunner = new LocalHostRunner(ctx, hostConfig, chunkImporter, bossBar);
        this.remoteReceiver = new RemoteJobReceiver(ctx, hostConfig, chunkImporter, bossBar, this::handleCoopHostFallback);
        this.coop = new CoopGenerationCoordinator(ctx, hostConfig, workerRegistry, localRunner, remoteReceiver);
        this.edgeTracker = new EdgePromptTracker(ctx.worldConfig(), hostConfig, ctx.messages());
    }

    public boolean isBusy() {
        return localRunner.isBusy() || remoteReceiver.hasAnyActive() || chunkImporter.isImporting();
    }

    public boolean hasAnyWorkerAvailable() {
        return hostConfig.isAvailable() || !workerRegistry.listRemoteWorkers().isEmpty();
    }

    public int generateSoloArea(ServerPlayer player, double lat, double lon) {
        return generateSoloArea(player, lat, lon, hostConfig.defaultTileSize(), java.util.Set.of());
    }

    public int generateSoloArea(ServerPlayer player, double lat, double lon, int sizeBlocks, java.util.Set<Integer> reservedIds) {
        return generateSoloArea(player, lat, lon, sizeBlocks, reservedIds, false);
    }

    public int generateSoloArea(ServerPlayer player, double lat, double lon, int sizeBlocks,
                                java.util.Set<Integer> reservedIds, boolean forceWinter) {
        return generateSoloArea(player, lat, lon, sizeBlocks, reservedIds, forceWinter, false);
    }

    public int generateSoloArea(ServerPlayer player, double lat, double lon, int sizeBlocks,
                                java.util.Set<Integer> reservedIds, boolean forceWinter, boolean postApocalyptic) {
        MinecraftServer server = ServerMc.serverOf(player);
        if (!MatchLobby.contains(player.level()) || !ServerMc.isSingleplayerOwner(server, player)
                || !hostConfig.isAvailable() || isBusy()) return -1;
        int id = ctx.worldConfig().allocateLowestUnusedZoneId(ctx.worldConfig().getWorldInfo(server), reservedIds);
        if (id >= 29 * 29) return -1;
        int offsetX = id % 29 * GeoZone.ZONE_STRIDE_BLOCKS;
        int offsetZ = id / 29 * GeoZone.ZONE_STRIDE_BLOCKS;
        int size = sizeBlocks > 0 ? sizeBlocks : hostConfig.defaultTileSize();
        ArnisGenSettings soloSettings = new ArnisGenSettings(
                false, forceWinter, ArnisGenSettings.RoadDetail.MAX, ArnisGenSettings.Signage.FULL, postApocalyptic);
        ArnisJobSpec spec = new ArnisJobSpec(player.getUUID(), ServerMc.playerName(player),
                ctx.messages().langOf(player), "EarthGPS", null, id, "Solo " + id,
                offsetX, offsetZ, WorldTileGrid.bboxAroundPoint(lat, lon, size),
                hostConfig.timeoutSeconds(), null, null, null, false, null, null, false, null, soloSettings);
        return localRunner.runOrQueueSpec(server, spec) ? id : -1;
    }

    public boolean cancelActiveForSolo(MinecraftServer server) {
        return localRunner.cancelActive(server);
    }

    public boolean expandSoloArea(ServerPlayer player, GeoZone existingZone,
                                  WorldTileGrid.TileRect nextLocalRect, boolean forceWinter) {
        return expandSoloArea(player, existingZone, nextLocalRect, forceWinter, false);
    }

    public boolean expandSoloArea(ServerPlayer player, GeoZone existingZone,
                                  WorldTileGrid.TileRect nextLocalRect, boolean forceWinter, boolean postApocalyptic) {
        if (player == null || existingZone == null || nextLocalRect == null) return false;
        MinecraftServer server = ServerMc.serverOf(player);
        if (!MatchLobby.contains(player.level()) || !ServerMc.isSingleplayerOwner(server, player)
                || !hostConfig.isAvailable() || isBusy()) return false;
        WorldTileGrid.GeoBBox bbox = WorldTileGrid.toGeoBBox(nextLocalRect, existingZone.projection());
        ArnisGenSettings soloSettings = new ArnisGenSettings(
                false, forceWinter, ArnisGenSettings.RoadDetail.MAX, ArnisGenSettings.Signage.FULL, postApocalyptic);
        ArnisJobSpec spec = new ArnisJobSpec(player.getUUID(), ServerMc.playerName(player),
                ctx.messages().langOf(player), "Solo Expand", existingZone, existingZone.id(), existingZone.name(),
                existingZone.offsetX(), existingZone.offsetZ(), bbox, hostConfig.timeoutSeconds(),
                null, null, null, false, nextLocalRect, null, false, null, soloSettings);
        return localRunner.runOrQueueSpec(server, spec);
    }

    public int availableWorkerCount(MinecraftServer server) {
        int count = hostConfig.isAvailable() ? 1 : 0;
        for (RemoteWorkerRegistry.WorkerInfo info : workerRegistry.listRemoteWorkers()) {
            if (server == null) {
                count++;
                continue;
            }
            ServerPlayer online = server.getPlayerList().getPlayer(info.playerId());
            if (online != null && !online.hasDisconnected() && !ServerMc.isSingleplayerOwner(server, online)) {
                count++;
            }
        }
        return count;
    }

    public List<RemoteWorkerRegistry.WorkerInfo> remoteWorkers() {
        return workerRegistry.listRemoteWorkers();
    }

    public List<ActiveSummary> activeSummaries() {
        List<ActiveSummary> list = new ArrayList<>();
        ActiveSummary local = localRunner.activeSummary();
        if (local != null) list.add(local);
        for (RemoteJobReceiver.RemoteSummary rs : remoteReceiver.activeSummaries()) {
            list.add(new ActiveSummary(rs.workerName(), rs.requesterName(), rs.description()));
        }
        return list;
    }

    public List<ArnisJobQueue.Request> queuedSnapshot() {
        return localRunner.queuedSnapshot();
    }

    public void onPlayerLogin(ServerPlayer player) {
        bossBar.attachPlayerToAll(player);
        MinecraftServer server = ServerMc.serverOf(player);
        if (server != null && !ServerMc.isSingleplayerOwner(server, player)) {
            EarthGpsServices.network().sendToPlayerIfSupported(player, new ArnisPayloads.WorkerProbe());
        }
    }

    public void onWorkerHello(ServerPlayer player, boolean available, String version) {
        MinecraftServer server = ServerMc.serverOf(player);
        if (ServerMc.isSingleplayerOwner(server, player)) return;
        workerRegistry.register(player.getUUID(), ServerMc.playerName(player), available, version);
        if (available && hostConfig.isAvailable() && version != null && !version.isBlank()) {
            localRunner.submitAsync(() -> checkVersionMismatch(player, version));
        }
    }

    public void onRemoteProgress(ServerPlayer player, ArnisPayloads.RemoteJobProgress payload) {
        remoteReceiver.onProgress(ServerMc.serverOf(player), player, payload);
    }

    public void onRemoteChunk(ServerPlayer player, ArnisPayloads.RemoteJobChunk payload) {
        remoteReceiver.onChunk(ServerMc.serverOf(player), player, payload);
    }

    public void onRemoteError(ServerPlayer player, ArnisPayloads.RemoteJobError payload) {
        remoteReceiver.onError(ServerMc.serverOf(player), player, payload);
    }

    public int submitPreview(CommandSourceStack source, ArnisJobQueue.AreaRequest request) {
        ServerPlayer player = requireOverworldPlayer(source);
        if (player == null || !player.getUUID().equals(request.requesterId())) return 0;
        if (!requireAnyWorker(source, ctx.messages().langOf(player))) return 0;
        return routeNewRequest(source, player, request);
    }

    public int generateAndTeleport(CommandSourceStack source, double lat, double lon, String label) {
        return generateAndTeleport(source, lat, lon, label, 1);
    }

    public int generateAndTeleport(CommandSourceStack source, double lat, double lon, String label, int gridSpan) {
        ServerPlayer player = requireOverworldPlayer(source);
        if (player == null) return 0;
        String lang = ctx.messages().langOf(player);
        if (!requireAnyWorker(source, lang)) return 0;

        int span = Math.clamp(gridSpan > 0 ? gridSpan : 1, 1, 9);
        int size = hostConfig.defaultTileSize() * span;
        String cleanLabel = (label != null && !label.isBlank())
                ? label.trim()
                : String.format(Locale.US, "%.4f, %.4f", lat, lon);
        ArnisJobQueue.Request req = new ArnisJobQueue.TpGenRequest(
                player.getUUID(), ServerMc.playerName(player), lang, lat, lon, cleanLabel, span,
                cleanLabel + " (" + size + "x" + size + ")");
        return routeNewRequest(source, player, req);
    }

    public int handleWorkerChoiceLocal(CommandSourceStack source, String choiceId) {
        ServerPlayer player = ctx.commandGuard().requirePlayer(source);
        if (player == null) return 0;
        RemoteWorkerRegistry.PendingChoice choice = workerRegistry.consumeChoice(choiceId, player.getUUID());
        if (choice == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    ctx.messages().text(ctx.messages().langOf(player), "earthgps.arnis.worker.expired", ChatFormatting.RED));
            return 0;
        }
        return runOnPreferredSelf(source, player, choice.request());
    }

    public int handleWorkerOffer(CommandSourceStack source, String choiceId, String targetName) {
        ServerPlayer player = ctx.commandGuard().requirePlayer(source);
        if (player == null) return 0;
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(player);

        RemoteWorkerRegistry.PendingChoice choice = workerRegistry.consumeChoice(choiceId, player.getUUID());
        if (choice == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.text(lang, "earthgps.arnis.worker.expired", ChatFormatting.RED));
            return 0;
        }

        RemoteWorkerRegistry.WorkerCandidate matched = null;
        for (RemoteWorkerRegistry.WorkerCandidate c : workerRegistry.otherAvailableWorkers(source.getServer(), player, hostConfig.isAvailable())) {
            if (c.displayName().equalsIgnoreCase(targetName)) {
                matched = c;
                break;
            }
        }
        if (matched == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.styled(lang, "earthgps.arnis.worker.unavailable", ChatFormatting.RED, ChatFormatting.WHITE, targetName));
            return 0;
        }
        ServerPlayer targetPlayer = workerRegistry.resolveTargetPlayer(source.getServer(), matched.workerId());
        if (targetPlayer == null || targetPlayer.hasDisconnected()) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.styled(lang, "earthgps.arnis.worker.unavailable", ChatFormatting.RED, ChatFormatting.WHITE, targetName));
            return 0;
        }

        String resolvedTargetName = matched.displayName();
        RemoteWorkerRegistry.PendingOffer offer = workerRegistry.createOffer(choice, matched.workerId(), resolvedTargetName);
        ServerNotifier.notifyOrChatSuccess(source, Kind.INFO, "arnis",
                msg.styled(lang, "earthgps.arnis.worker.offer_sent",
                        ChatFormatting.YELLOW, ChatFormatting.WHITE, resolvedTargetName, WorkerOfferUi.requestLabel(msg, lang, choice.request())), false);
        WorkerOfferUi.sendOfferToTarget(msg, targetPlayer, offer);
        return 1;
    }

    public int handleWorkerAccept(CommandSourceStack source, String offerId) {
        ServerPlayer acceptor = ctx.commandGuard().requirePlayer(source);
        if (acceptor == null) return 0;
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(acceptor);

        boolean isHost = ServerMc.isSingleplayerOwner(source.getServer(), acceptor);
        RemoteWorkerRegistry.PendingOffer offer = workerRegistry.consumeOffer(offerId, acceptor.getUUID(), isHost);
        if (offer == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.text(lang, "earthgps.arnis.worker.expired", ChatFormatting.RED));
            return 0;
        }
        if (RemoteWorkerRegistry.HOST_WORKER_ID.equals(offer.targetWorkerId())) {
            return localRunner.runOrQueue(source, offer.request());
        }
        return startOnRemotePlayer(source, source.getServer(), acceptor, offer.request());
    }

    public int handleWorkerDecline(CommandSourceStack source, String offerId) {
        ServerPlayer acceptor = ctx.commandGuard().requirePlayer(source);
        if (acceptor == null) return 0;
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(acceptor);

        boolean isHost = ServerMc.isSingleplayerOwner(source.getServer(), acceptor);
        RemoteWorkerRegistry.PendingOffer offer = workerRegistry.consumeOffer(offerId, acceptor.getUUID(), isHost);
        if (offer == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.text(lang, "earthgps.arnis.worker.expired", ChatFormatting.RED));
            return 0;
        }

        ServerNotifier.notifyOrChatSuccess(source, Kind.INFO, "arnis",
                msg.text(lang, "earthgps.arnis.worker.declined_self", ChatFormatting.GRAY), false);
        ServerPlayer requester = source.getServer().getPlayerList().getPlayer(offer.requesterId());
        if (requester != null && !requester.hasDisconnected()) {
            RemoteWorkerRegistry.PendingChoice fallback = canRunOnOwnPc(source.getServer(), requester)
                    ? workerRegistry.createChoice(requester.getUUID(), ServerMc.playerName(requester), offer.request())
                    : null;
            WorkerOfferUi.sendDeclinedWithFallback(msg, requester, ServerMc.playerName(acceptor), fallback);
        }
        return 1;
    }

    public int handleWorkerCoop(CommandSourceStack source, String choiceId) {
        ServerPlayer player = ctx.commandGuard().requirePlayer(source);
        if (player == null) return 0;
        RemoteWorkerRegistry.PendingChoice choice = workerRegistry.consumeChoice(choiceId, player.getUUID());
        if (choice == null || !(choice.request() instanceof ArnisJobQueue.AreaRequest area)) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    ctx.messages().text(ctx.messages().langOf(player), "earthgps.arnis.worker.expired", ChatFormatting.RED));
            return 0;
        }
        return coop.startCoopSession(source, player, area);
    }

    public int handleWorkerCoopAccept(CommandSourceStack source, String sessionId) {
        return coop.handleAccept(source, sessionId);
    }

    public int handleWorkerCoopDecline(CommandSourceStack source, String sessionId) {
        return coop.handleDecline(source, sessionId);
    }

    public int handleWorkerCoopStart(CommandSourceStack source, String sessionId) {
        return coop.handleStartNow(source, sessionId);
    }

    public int cancelActiveJob(CommandSourceStack source) {
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(source);
        MinecraftServer server = source.getServer();

        if (source.getEntity() instanceof ServerPlayer player) {
            int removed = localRunner.cancelQueuedForPlayer(player.getUUID());
            boolean remoteCancelled = remoteReceiver.cancelForPlayer(server, player.getUUID());
            boolean localCancelled = remoteCancelled && localRunner.isActiveRequester(player.getUUID())
                    && localRunner.cancelActive(server);
            if (removed > 0) {
                ServerNotifier.notifyOrChatSuccess(source, Kind.INFO, "arnis",
                        msg.styled(lang, "earthgps.arnis.queue.cancelled",
                                ChatFormatting.YELLOW, ChatFormatting.WHITE, String.valueOf(removed)), false);
                return 1;
            }
            if (remoteCancelled || localCancelled) {
                return 1;
            }
        }
        if (localRunner.cancelActive(server)) {
            return 1;
        }
        ServerNotifier.notifyOrChatFailure(source, Kind.WARNING, "arnis",
                msg.text(lang, "earthgps.arnis.nothing_running", ChatFormatting.RED));
        return 0;
    }

    public void onServerTick(MinecraftServer server) {
        chunkImporter.onServerTick(server);
        if (!MatchLobby.contains(server.overworld())) {
            edgeTracker.tick(server, isBusy(), hasAnyWorkerAvailable());
        }
        bossBar.tick(server);
    }

    public void onPlayerLogout(ServerPlayer player) {
        UUID id = player.getUUID();
        edgeTracker.clearPlayer(id);
        bossBar.removePlayer(player);
        coop.onPlayerLogout(player);
        workerRegistry.unregister(id);
        MinecraftServer server = ServerMc.serverOf(player);
        if (server != null) {
            remoteReceiver.onWorkerDisconnected(server, id);
        }
    }

    public void onServerStopping() {
        coop.clearAll();
        workerRegistry.clearAll();
        remoteReceiver.clearAll();
        localRunner.stopAll();
        bossBar.clearOnServer();
        chunkImporter.clearAll();
        edgeTracker.clearAll();
    }

    @Override
    public void close() {
        onServerStopping();
        remoteReceiver.close();
        localRunner.close();
        chunkImporter.close();
    }

    private int routeNewRequest(CommandSourceStack source, ServerPlayer player, ArnisJobQueue.Request req) {
        MinecraftServer server = source.getServer();
        List<RemoteWorkerRegistry.WorkerCandidate> others = workerRegistry.otherAvailableWorkers(server, player, hostConfig.isAvailable());
        if (!others.isEmpty()) {
            RemoteWorkerRegistry.PendingChoice choice = workerRegistry.createChoice(
                    player.getUUID(), ServerMc.playerName(player), req);
            int coopCount = coop.idleCoopCapacity(server, player, req);
            WorkerOfferUi.sendWorkerChoice(ctx.messages(), source, req.lang(), choice, canRunOnOwnPc(server, player), others, coopCount);
            return 1;
        }
        return runOnPreferredSelf(source, player, req);
    }

    private void handleCoopHostFallback(MinecraftServer server, ArnisJobSpec failedSpec, String failedWorkerName) {
        if (!hostConfig.isAvailable()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.hasDisconnected()) {
                ServerNotifier.notifyOrChatPlayer(player, Kind.WARNING, "arnis",
                        ctx.messages().styled(ctx.messages().langOf(player),
                                "earthgps.arnis.coop.fallback_host", ChatFormatting.YELLOW, ChatFormatting.WHITE, failedWorkerName));
            }
        }
        ArnisJobSpec hostSpec = failedSpec.withCoopOptions(localRunner.hostLabel(server), false);
        localRunner.runOrQueueSpec(server, hostSpec);
    }

    private int runOnPreferredSelf(CommandSourceStack source, ServerPlayer player, ArnisJobQueue.Request req) {
        MinecraftServer server = source.getServer();
        if (!ServerMc.isSingleplayerOwner(server, player) && workerRegistry.hasRemoteWorker(player.getUUID())) {
            return startOnRemotePlayer(source, server, player, req);
        }
        return localRunner.runOrQueue(source, req);
    }

    private int startOnRemotePlayer(CommandSourceStack source, MinecraftServer server, ServerPlayer workerPlayer, ArnisJobQueue.Request req) {
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(source);
        if (remoteReceiver.isWorkerBusy(workerPlayer.getUUID())) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.styled(lang, "earthgps.arnis.worker.busy",
                            ChatFormatting.RED, ChatFormatting.WHITE, ServerMc.playerName(workerPlayer)));
            return 0;
        }
        Path worldDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        ArnisJobSpec spec = ArnisJobSpec.fromRequest(req, ctx.worldConfig(), ctx.worldConfig().getWorldInfo(server), worldDir, hostConfig);
        if (spec == null) {
            ServerNotifier.notifyOrChatSuccess(source, Kind.WARNING, "arnis",
                    msg.text(req.lang(), "earthgps.arnis.already_generated", ChatFormatting.YELLOW), false);
            return 1;
        }
        if (!remoteReceiver.dispatchJob(server, workerPlayer, spec)) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.styled(lang, "earthgps.arnis.worker.busy",
                            ChatFormatting.RED, ChatFormatting.WHITE, ServerMc.playerName(workerPlayer)));
            return 0;
        }
        return 1;
    }

    private void checkVersionMismatch(ServerPlayer player, String clientVersion) {
        if (cachedHostVersion == null) {
            cachedHostVersion = ArnisProcessRunner.detectVersion(hostConfig.resolveExecutable());
        }
        String hostVer = cachedHostVersion;
        if (hostVer != null && !hostVer.isBlank() && !hostVer.equalsIgnoreCase(clientVersion)) {
            MinecraftServer server = ServerMc.serverOf(player);
            if (server == null) return;
            server.execute(() -> {
                if (!player.hasDisconnected()) {
                    ServerNotifier.notifyOrChatPlayer(player, Kind.WARNING, "arnis",
                            ctx.messages().styled(ctx.messages().langOf(player),
                                    "earthgps.arnis.worker.version_mismatch", ChatFormatting.YELLOW, ChatFormatting.WHITE, clientVersion, hostVer));
                }
            });
        }
    }

    private boolean canRunOnOwnPc(MinecraftServer server, ServerPlayer player) {
        if (ServerMc.isSingleplayerOwner(server, player)) return hostConfig.isAvailable();
        return workerRegistry.hasRemoteWorker(player.getUUID());
    }

    private boolean requireAnyWorker(CommandSourceStack source, String lang) {
        if (hasAnyWorkerAvailable()) return true;
        if (source.getEntity() instanceof ServerPlayer player) {
            if (EarthGpsServices.network().canSendToPlayer(player, ArnisPayloads.WorkerProbe.TYPE)) {
                ServerNotifier.notifyOrChatFailure(source, Kind.WARNING, "arnis",
                        ctx.messages().text(lang, "earthgps.arnis.setup.none_available", ChatFormatting.GRAY));
            } else {
                ServerNotifier.notifyOrChatFailure(source, Kind.WARNING, "arnis",
                        ctx.messages().text(lang, "earthgps.arnis.setup.ask_host", ChatFormatting.GRAY));
            }
            return false;
        }
        ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                ctx.messages().styled(lang, "earthgps.arnis.not_configured",
                        ChatFormatting.RED, ChatFormatting.YELLOW, hostConfig.defaultArnisDir().toString()));
        return false;
    }

    private ServerPlayer requireOverworldPlayer(CommandSourceStack source) {
        ServerPlayer player = ctx.commandGuard().requirePlayer(source);
        if (player == null) return null;
        if (player.level().dimension() != Level.OVERWORLD) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "cmd",
                    ctx.messages().text(ctx.messages().langOf(player), "earthgps.command.overworld_only", ChatFormatting.RED));
            return null;
        }
        return player;
    }
}
