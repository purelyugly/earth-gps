package com.earthgps.net;

import com.earthgps.EarthGpsContext;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.platform.NetworkBridge;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

/**
 * Loader-agnostic registration of every EarthGPS CustomPacketPayload type and serverbound handler.
 * Clientbound receivers live in {@link com.earthgps.client.EarthGpsClientNetworking} so dedicated servers
 * never load client UI classes.
 */
public final class EarthGpsNetworking {
    private EarthGpsNetworking() {}

    public static boolean canSendToast(ServerPlayer player) {
        return player != null && EarthGpsServices.network().canSendToPlayer(player, ToastNotifyPayload.TYPE);
    }

    public static void sendToastNotify(ServerPlayer player, ToastNotifyPayload payload) {
        EarthGpsServices.network().sendToPlayerIfSupported(player, payload);
    }

    public static void registerPayloads(NetworkBridge.PayloadRegistrar reg, EarthGpsContext ctx) {
        // Clientbound payload types (handlers registered on client side only)
        reg.registerClientboundType(AreaPreviewPayload.TYPE, AreaPreviewPayload.CODEC);
        reg.registerClientboundType(HubStatePayload.TYPE, HubStatePayload.CODEC);
        reg.registerClientboundType(SearchResultsPayload.TYPE, SearchResultsPayload.CODEC);
        reg.registerClientboundType(HudSyncPayload.TYPE, HudSyncPayload.CODEC);
        reg.registerClientboundType(GenerationHudPayload.TYPE, GenerationHudPayload.CODEC);
        reg.registerClientboundType(InspectResultPayload.TYPE, InspectResultPayload.CODEC);
        reg.registerClientboundType(WorkerPromptPayload.TYPE, WorkerPromptPayload.CODEC);
        reg.registerClientboundType(ArnisPayloads.WorkerProbe.TYPE, ArnisPayloads.WorkerProbe.CODEC);
        reg.registerClientboundType(ArnisPayloads.StartRemoteJob.TYPE, ArnisPayloads.StartRemoteJob.CODEC);
        reg.registerClientboundType(ArnisPayloads.CancelRemoteJob.TYPE, ArnisPayloads.CancelRemoteJob.CODEC);
        reg.registerClientboundType(SoloRoundPayloads.State.TYPE, SoloRoundPayloads.State.CODEC);
        reg.registerClientboundType(SoloRoundPayloads.Clock.TYPE, SoloRoundPayloads.Clock.CODEC);
        reg.registerClientboundType(SoloRoundPayloads.ArenaBorder.TYPE, SoloRoundPayloads.ArenaBorder.CODEC);
        reg.registerClientboundType(MpPayloads.RosterSync.TYPE, MpPayloads.RosterSync.CODEC);
        reg.registerClientboundType(MpPayloads.MpRoundSync.TYPE, MpPayloads.MpRoundSync.CODEC);
        reg.registerClientboundType(WorldModePayloads.Sync.TYPE, WorldModePayloads.Sync.CODEC);
        reg.registerClientboundType(ArnisPayloads.EdgePrompt.TYPE, ArnisPayloads.EdgePrompt.CODEC);
        reg.registerClientboundType(AtmosphereSyncPayload.TYPE, AtmosphereSyncPayload.CODEC);
        reg.registerClientboundType(SoloShopPayloads.Sync.TYPE, SoloShopPayloads.Sync.CODEC);
        reg.registerClientboundType(ToastNotifyPayload.TYPE, ToastNotifyPayload.CODEC);

        // Serverbound payloads + handlers (always executed on the server thread by the loader bridge)
        reg.registerServerbound(AreaScreenActionPayload.TYPE, AreaScreenActionPayload.CODEC,
                (payload, player) -> ctx.areaPreviews().handleScreenAction(player, payload));
        reg.registerServerbound(HubActionPayload.TYPE, HubActionPayload.CODEC,
                (payload, player) -> ctx.hubService().handleAction(player, payload));
        reg.registerServerbound(InspectRequestPayload.TYPE, InspectRequestPayload.CODEC,
                (payload, player) -> ctx.inspectService().handleRequest(player, payload));
        reg.registerServerbound(WorkerPromptActionPayload.TYPE, WorkerPromptActionPayload.CODEC,
                (payload, player) -> handleWorkerPromptAction(ctx, player, payload));
        reg.registerServerbound(ArnisPayloads.WorkerHello.TYPE, ArnisPayloads.WorkerHello.CODEC,
                (payload, player) -> ctx.arnisService().onWorkerHello(player, payload.available(), payload.version()));
        reg.registerServerbound(ArnisPayloads.RemoteJobProgress.TYPE, ArnisPayloads.RemoteJobProgress.CODEC,
                (payload, player) -> ctx.arnisService().onRemoteProgress(player, payload));
        reg.registerServerbound(ArnisPayloads.RemoteJobChunk.TYPE, ArnisPayloads.RemoteJobChunk.CODEC,
                (payload, player) -> ctx.arnisService().onRemoteChunk(player, payload));
        reg.registerServerbound(ArnisPayloads.RemoteJobError.TYPE, ArnisPayloads.RemoteJobError.CODEC,
                (payload, player) -> ctx.arnisService().onRemoteError(player, payload));
        reg.registerServerbound(SoloRoundPayloads.Input.TYPE, SoloRoundPayloads.Input.CODEC,
                (payload, player) -> ctx.soloRound().handle(player, payload));
        reg.registerServerbound(MpPayloads.ProfileUpload.TYPE, MpPayloads.ProfileUpload.CODEC,
                (payload, player) -> ctx.soloRound().handleProfileUpload(player, payload.summary()));
        reg.registerServerbound(MpPayloads.LobbyAction.TYPE, MpPayloads.LobbyAction.CODEC,
                (payload, player) -> ctx.soloRound().handleLobbyAction(player, payload));
        reg.registerServerbound(WorldModePayloads.Select.TYPE, WorldModePayloads.Select.CODEC,
                (payload, player) -> ctx.handleWorldModeSelect(player, payload.mode()));
        reg.registerServerbound(SoloShopPayloads.Buy.TYPE, SoloShopPayloads.Buy.CODEC,
                (payload, player) -> ctx.soloRound().handleShopBuy(player, payload.item()));
    }

    private static void handleWorkerPromptAction(EarthGpsContext ctx, ServerPlayer player, WorkerPromptActionPayload p) {
        if (player.hasDisconnected() || !player.isAlive()) return;
        CommandSourceStack source = player.createCommandSourceStack();
        switch (p.action()) {
            case "local" -> ctx.arnisService().handleWorkerChoiceLocal(source, p.id());
            case "offer" -> ctx.arnisService().handleWorkerOffer(source, p.id(), p.target());
            case "coop" -> ctx.arnisService().handleWorkerCoop(source, p.id());
            case "accept" -> ctx.arnisService().handleWorkerAccept(source, p.id());
            case "decline" -> ctx.arnisService().handleWorkerDecline(source, p.id());
            case "coop_accept" -> ctx.arnisService().handleWorkerCoopAccept(source, p.id());
            case "coop_decline" -> ctx.arnisService().handleWorkerCoopDecline(source, p.id());
            default -> {}
        }
    }
}
