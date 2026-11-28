package com.earthgps.client;

import com.earthgps.EarthGpsContext;
import com.earthgps.client.ui.AreaSelectionScreen;
import com.earthgps.client.ui.ClientGenerationHud;
import com.earthgps.client.ui.ClientRoundHud;
import com.earthgps.client.ui.ClientToastHud;
import com.earthgps.client.ui.EarthGpsHubScreen;
import com.earthgps.client.ui.SoloArenaBorderRenderer;
import com.earthgps.client.ui.SoloRoundScreen;
import com.earthgps.client.ui.WorkerChoiceScreen;
import com.earthgps.client.ui.WorldModeSelectScreen;
import com.earthgps.net.AreaPreviewPayload;
import com.earthgps.net.ArnisPayloads;
import com.earthgps.net.AtmosphereSyncPayload;
import com.earthgps.net.GenerationHudPayload;
import com.earthgps.net.HubStatePayload;
import com.earthgps.net.HudSyncPayload;
import com.earthgps.net.InspectResultPayload;
import com.earthgps.net.MpPayloads;
import com.earthgps.net.SearchResultsPayload;
import com.earthgps.net.SoloRoundPayloads;
import com.earthgps.net.SoloShopPayloads;
import com.earthgps.net.ToastNotifyPayload;
import com.earthgps.net.WorkerPromptPayload;
import com.earthgps.net.WorldModePayloads;
import com.earthgps.platform.NetworkBridge;

/**
 * Client-only payload receiver bindings (never loaded on dedicated servers).
 */
public final class EarthGpsClientNetworking {
    private EarthGpsClientNetworking() {}

    public static void registerReceivers(NetworkBridge.ClientReceiverRegistrar reg, EarthGpsContext ctx) {
        reg.registerClientboundHandler(AreaPreviewPayload.TYPE, AreaSelectionScreen::receive);
        reg.registerClientboundHandler(HubStatePayload.TYPE, EarthGpsHubScreen::receive);
        reg.registerClientboundHandler(SearchResultsPayload.TYPE, EarthGpsHubScreen::receiveSearchResults);
        reg.registerClientboundHandler(HudSyncPayload.TYPE, ClientHudState::receive);
        reg.registerClientboundHandler(GenerationHudPayload.TYPE, ClientGenerationState::receive);
        reg.registerClientboundHandler(InspectResultPayload.TYPE, ClientInspectState::receive);
        reg.registerClientboundHandler(WorkerPromptPayload.TYPE, WorkerChoiceScreen::receive);
        reg.registerClientboundHandler(ArnisPayloads.WorkerProbe.TYPE, payload -> ctx.clientWorker().onProbe());
        reg.registerClientboundHandler(ArnisPayloads.StartRemoteJob.TYPE, payload -> ctx.clientWorker().onStartJob(payload));
        reg.registerClientboundHandler(ArnisPayloads.CancelRemoteJob.TYPE, payload -> ctx.clientWorker().onCancelJob(payload.jobId()));
        reg.registerClientboundHandler(SoloRoundPayloads.State.TYPE, SoloRoundScreen::receive);
        reg.registerClientboundHandler(SoloRoundPayloads.Clock.TYPE,
                payload -> ClientRoundHud.receive(payload.seconds(), payload.totalSeconds(), payload.slowed()));
        reg.registerClientboundHandler(SoloRoundPayloads.ArenaBorder.TYPE, SoloArenaBorderRenderer::receive);
        reg.registerClientboundHandler(MpPayloads.RosterSync.TYPE, MpClientState::receiveRoster);
        reg.registerClientboundHandler(MpPayloads.MpRoundSync.TYPE, MpClientState::receiveRoundSync);
        reg.registerClientboundHandler(WorldModePayloads.Sync.TYPE, WorldModeSelectScreen::receiveSync);
        reg.registerClientboundHandler(ArnisPayloads.EdgePrompt.TYPE, payload -> ClientGenerationHud.showEdgePrompt());
        reg.registerClientboundHandler(AtmosphereSyncPayload.TYPE, ClientAtmosphere::receive);
        reg.registerClientboundHandler(SoloShopPayloads.Sync.TYPE, ClientShopState::receive);
        reg.registerClientboundHandler(ToastNotifyPayload.TYPE, ClientToastHud::push);
    }
}
