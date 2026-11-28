package com.earthgps.arnis;

import com.earthgps.EarthGpsContext;
import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.config.ZoneManifestStore;
import com.earthgps.i18n.ModMessages;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import com.earthgps.util.ServerMc;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class CoopGenerationCoordinator {
    private final EarthGpsContext ctx;
    private final HostGenConfig hostConfig;
    private final RemoteWorkerRegistry workerRegistry;
    private final LocalHostRunner localRunner;
    private final RemoteJobReceiver remoteReceiver;
    private final CoopSessionRegistry sessions = new CoopSessionRegistry();

    CoopGenerationCoordinator(
            EarthGpsContext ctx,
            HostGenConfig hostConfig,
            RemoteWorkerRegistry workerRegistry,
            LocalHostRunner localRunner,
            RemoteJobReceiver remoteReceiver
    ) {
        this.ctx = ctx;
        this.hostConfig = hostConfig;
        this.workerRegistry = workerRegistry;
        this.localRunner = localRunner;
        this.remoteReceiver = remoteReceiver;
    }

    int idleCoopCapacity(MinecraftServer server, ServerPlayer requester, ArnisJobQueue.Request req) {
        if (!(req instanceof ArnisJobQueue.AreaRequest area) || area.gridSpan() < 3) return 0;
        if (!hasExistingZoneManifest(server, area)) return 0;
        int self = selfIdleParticipant(server, requester) != null ? 1 : 0;
        int others = idleOtherParticipants(server, requester).size();
        return (others > 0 && self + others >= 2) ? (self + others) : 0;
    }

    int startCoopSession(CommandSourceStack source, ServerPlayer requester, ArnisJobQueue.AreaRequest area) {
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(requester);
        MinecraftServer server = source.getServer();

        if (area.gridSpan() < 3 || !hasExistingZoneManifest(server, area)) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.text(lang, "earthgps.arnis.coop.unavailable", ChatFormatting.RED));
            return 0;
        }
        CoopSessionRegistry.Participant self = selfIdleParticipant(server, requester);
        List<CoopSessionRegistry.Participant> invitees = idleOtherParticipants(server, requester);
        if (invitees.isEmpty() || (self == null ? 0 : 1) + invitees.size() < 2) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.text(lang, area.gridSpan() >= 9
                            ? "earthgps.arnis.coop.huge_requires_two"
                            : "earthgps.arnis.coop.unavailable", ChatFormatting.RED));
            return 0;
        }

        CoopSessionRegistry.CoopSession session = sessions.create(
                requester.getUUID(), ServerMc.playerName(requester), area, self, invitees, System.currentTimeMillis());
        if (session == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.text(lang, "earthgps.arnis.coop.unavailable", ChatFormatting.RED));
            return 0;
        }

        int sent = 0;
        for (CoopSessionRegistry.Participant invitee : session.pending()) {
            ServerPlayer target = workerRegistry.resolveTargetPlayer(server, invitee.workerId());
            if (target != null && !target.hasDisconnected()) {
                WorkerOfferUi.sendCoopInvite(msg, target, session);
                sent++;
            }
        }
        if (sent == 0) {
            sessions.removePlayer(requester.getUUID(), ServerMc.isSingleplayerOwner(server, requester));
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.text(lang, "earthgps.arnis.coop.unavailable", ChatFormatting.RED));
            return 0;
        }

        String sentCount = String.valueOf(sent);
        ServerNotifier.notifyOrChatSuccess(source, Kind.INFO, "arnis",
                msg.styled(lang, "earthgps.arnis.coop.sent",
                        ChatFormatting.YELLOW, ChatFormatting.WHITE, sentCount, WorkerOfferUi.requestLabel(msg, lang, area)), false);
        return 1;
    }

    int handleAccept(CommandSourceStack source, String sessionId) {
        ServerPlayer responder = ctx.commandGuard().requirePlayer(source);
        if (responder == null) return 0;
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(responder);
        MinecraftServer server = source.getServer();
        boolean isHost = ServerMc.isSingleplayerOwner(server, responder);

        CoopSessionRegistry.ResponseResult res = sessions.accept(sessionId, responder.getUUID(), isHost, System.currentTimeMillis());
        if (res.outcome() == CoopSessionRegistry.ResponseOutcome.IGNORED) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.text(lang, "earthgps.arnis.worker.expired", ChatFormatting.RED));
            return 0;
        }

        CoopSessionRegistry.CoopSession session = res.session();
        if (res.outcome() == CoopSessionRegistry.ResponseOutcome.READY_TO_START) {
            return launchSplit(server, session);
        }
        if (res.outcome() == CoopSessionRegistry.ResponseOutcome.JOINED_WAIT) {
            ServerNotifier.notifyOrChatSuccess(source, Kind.SUCCESS, "arnis",
                    msg.text(lang, "earthgps.arnis.coop.joined_self", ChatFormatting.GRAY), false);
            ServerPlayer requester = server.getPlayerList().getPlayer(session.requesterId());
            if (requester != null && !requester.hasDisconnected()) {
                WorkerOfferUi.sendCoopJoined(msg, requester, res.responderName(), session);
            }
            return 1;
        }
        ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                msg.text(lang, "earthgps.arnis.coop.not_enough", ChatFormatting.RED));
        return 0;
    }

    int handleDecline(CommandSourceStack source, String sessionId) {
        ServerPlayer responder = ctx.commandGuard().requirePlayer(source);
        if (responder == null) return 0;
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(responder);
        MinecraftServer server = source.getServer();
        boolean isHost = ServerMc.isSingleplayerOwner(server, responder);

        CoopSessionRegistry.ResponseResult res = sessions.decline(sessionId, responder.getUUID(), isHost, System.currentTimeMillis());
        if (res.outcome() == CoopSessionRegistry.ResponseOutcome.IGNORED) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.text(lang, "earthgps.arnis.worker.expired", ChatFormatting.RED));
            return 0;
        }

        ServerNotifier.notifyOrChatSuccess(source, Kind.INFO, "arnis",
                msg.text(lang, "earthgps.arnis.worker.declined_self", ChatFormatting.GRAY), false);
        CoopSessionRegistry.CoopSession session = res.session();
        if (res.outcome() == CoopSessionRegistry.ResponseOutcome.READY_TO_START) {
            return launchSplit(server, session);
        }
        if (res.outcome() == CoopSessionRegistry.ResponseOutcome.CANCELLED_NOT_ENOUGH) {
            ServerPlayer requester = server.getPlayerList().getPlayer(session.requesterId());
            if (requester != null && !requester.hasDisconnected()) {
                RemoteWorkerRegistry.PendingChoice fallback = selfIdleParticipant(server, requester) != null
                        ? workerRegistry.createChoice(requester.getUUID(), ServerMc.playerName(requester), session.request())
                        : null;
                WorkerOfferUi.sendDeclinedWithFallback(msg, requester, res.responderName(), fallback);
            }
        }
        return 1;
    }

    int handleStartNow(CommandSourceStack source, String sessionId) {
        ServerPlayer requester = ctx.commandGuard().requirePlayer(source);
        if (requester == null) return 0;
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(requester);

        CoopSessionRegistry.CoopSession session = sessions.consumeForStart(sessionId, requester.getUUID(), System.currentTimeMillis());
        if (session == null) {
            ServerNotifier.notifyOrChatFailure(source, Kind.ERROR, "arnis",
                    msg.text(lang, "earthgps.arnis.worker.expired", ChatFormatting.RED));
            return 0;
        }
        return launchSplit(source.getServer(), session);
    }

    void onPlayerLogout(ServerPlayer player) {
        boolean isHost = ServerMc.isSingleplayerOwner(ServerMc.serverOf(player), player);
        sessions.removePlayer(player.getUUID(), isHost);
    }

    void clearAll() {
        sessions.clear();
    }

    private int launchSplit(MinecraftServer server, CoopSessionRegistry.CoopSession session) {
        ModMessages msg = ctx.messages();
        ArnisJobQueue.AreaRequest area = session.request();
        ServerPlayer requester = server.getPlayerList().getPlayer(session.requesterId());

        List<CoopSessionRegistry.Participant> ready = new ArrayList<>();
        for (CoopSessionRegistry.Participant p : session.accepted()) {
            if (isParticipantIdleOnline(server, p)) {
                ready.add(p);
            }
        }
        if (ready.size() < 2) {
            if (requester != null && !requester.hasDisconnected()) {
                ServerNotifier.notifyOrChatPlayer(requester, Kind.ERROR, "arnis",
                        msg.text(msg.langOf(requester), "earthgps.arnis.coop.not_enough", ChatFormatting.RED));
            }
            return 0;
        }

        WorldGeoConfig.WorldInfo info = ctx.worldConfig().getWorldInfo(server);
        if (info == null) return 0;
        GeoZone zone = info.zoneForBlock(area.x(), area.z());
        int tileSize = hostConfig.defaultTileSize();
        WorldTileGrid.TileRect totalRect = WorldTileGrid.areaOnGrid(
                area.x() - zone.offsetX(), area.z() - zone.offsetZ(), tileSize, area.gridSpan(),
                zone.gridOriginX(tileSize), zone.gridOriginZ(tileSize));

        List<WorldTileGrid.TileRect> pieces = AreaSplitter.split(
                totalRect, ready.size(), area.forceRegenerate(), zone.localBounds());
        if (pieces.isEmpty()) {
            if (requester != null && !requester.hasDisconnected()) {
                ServerNotifier.notifyOrChatPlayer(requester, Kind.WARNING, "arnis",
                        msg.text(area.lang(), "earthgps.arnis.already_generated", ChatFormatting.YELLOW));
            }
            return 1;
        }

        Path worldDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        int baseMapId = ZoneManifestStore.readMapId(ZoneManifestStore.manifestPathForZone(worldDir, zone.id()));
        int launched = 0;
        for (int i = 0; i < pieces.size(); i++) {
            CoopSessionRegistry.Participant p = ready.get(i);
            WorldTileGrid.TileRect piece = pieces.get(i);
            ArnisJobSpec spec = ArnisJobSpec.buildZoneRectSpec(
                    area.requesterId(), area.requesterName(), area.lang(),
                    zone, piece, area.forceRegenerate(),
                    p.displayName(), !p.isHost(), worldDir, hostConfig);
            if (spec == null) continue;
            spec = spec.withMapIdOverride(baseMapId + i * 50_000);

            if (p.isHost()) {
                if (localRunner.runOrQueueSpec(server, spec)) launched++;
            } else {
                ServerPlayer workerPlayer = server.getPlayerList().getPlayer(p.workerId());
                if (workerPlayer != null && !workerPlayer.hasDisconnected()
                        && remoteReceiver.dispatchJob(server, workerPlayer, spec)) {
                    launched++;
                } else if (hostConfig.isAvailable()) {
                    ArnisJobSpec hostSpec = spec.withCoopOptions(localRunner.hostLabel(server), false);
                    if (localRunner.runOrQueueSpec(server, hostSpec)) launched++;
                }
            }
        }
        return launched > 0 ? 1 : 0;
    }

    private CoopSessionRegistry.Participant selfIdleParticipant(MinecraftServer server, ServerPlayer requester) {
        boolean isHost = ServerMc.isSingleplayerOwner(server, requester);
        if (isHost) {
            return (hostConfig.isAvailable() && !localRunner.isBusy())
                    ? new CoopSessionRegistry.Participant(RemoteWorkerRegistry.HOST_WORKER_ID, ServerMc.playerName(requester), true)
                    : null;
        }
        UUID id = requester.getUUID();
        return (workerRegistry.hasRemoteWorker(id) && !remoteReceiver.isWorkerBusy(id))
                ? new CoopSessionRegistry.Participant(id, ServerMc.playerName(requester), false)
                : null;
    }

    private List<CoopSessionRegistry.Participant> idleOtherParticipants(MinecraftServer server, ServerPlayer requester) {
        List<CoopSessionRegistry.Participant> list = new ArrayList<>();
        for (RemoteWorkerRegistry.WorkerCandidate c : workerRegistry.otherAvailableWorkers(server, requester, hostConfig.isAvailable())) {
            boolean busy = c.isHost() ? localRunner.isBusy() : remoteReceiver.isWorkerBusy(c.workerId());
            if (!busy) {
                list.add(new CoopSessionRegistry.Participant(c.workerId(), c.displayName(), c.isHost()));
            }
        }
        return list;
    }

    private boolean isParticipantIdleOnline(MinecraftServer server, CoopSessionRegistry.Participant p) {
        if (p.isHost()) {
            return hostConfig.isAvailable() && !localRunner.isBusy();
        }
        ServerPlayer sp = server.getPlayerList().getPlayer(p.workerId());
        return sp != null && !sp.hasDisconnected()
                && workerRegistry.hasRemoteWorker(p.workerId())
                && !remoteReceiver.isWorkerBusy(p.workerId());
    }

    private boolean hasExistingZoneManifest(MinecraftServer server, ArnisJobQueue.AreaRequest area) {
        WorldGeoConfig.WorldInfo info = ctx.worldConfig().getWorldInfo(server);
        if (info == null) return false;
        GeoZone zone = info.zoneForBlock(area.x(), area.z());
        Path worldDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        return Files.isRegularFile(ZoneManifestStore.manifestPathForZone(worldDir, zone.id()));
    }
}
