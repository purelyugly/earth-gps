package com.earthgps.fabric;

import com.earthgps.EarthGpsContext;
import com.earthgps.client.ClientArnisSetup;
import com.earthgps.client.ClientKeybinds;
import com.earthgps.client.MpClientState;
import com.earthgps.client.ui.ClientGenerationHud;
import com.earthgps.client.ui.ClientInspectOverlay;
import com.earthgps.client.ui.ClientLobbyRenderer;
import com.earthgps.client.ui.ClientNavigationHud;
import com.earthgps.client.ui.ClientRoundHud;
import com.earthgps.client.ui.ClientRouteRenderer;
import com.earthgps.client.ui.ClientRulerHud;
import com.earthgps.client.ui.ClientRulerRenderer;
import com.earthgps.client.ui.ClientToastHud;
import com.earthgps.client.ui.ClientUiConfig;
import com.earthgps.client.ui.SoloArenaBorderRenderer;
import com.earthgps.client.ui.UiCursor;
import com.earthgps.game.MatchLobby;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

public final class EarthGpsFabricClientMod implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EarthGpsContext ctx = EarthGpsFabricMod.context();
        ClientUiConfig.load();
        ClientArnisSetup.init(ctx);
        FabricNetworkBridge.registerClient(ctx);

        for (KeyMapping mapping : ClientKeybinds.allKeyMappings()) {
            KeyMappingHelper.registerKeyMapping(mapping);
        }

        HudElementRegistry.addLast(ClientNavigationHud.LAYER_ID, ClientNavigationHud::renderHud);
        HudElementRegistry.addLast(ClientGenerationHud.LAYER_ID, ClientGenerationHud::renderHud);
        HudElementRegistry.addLast(ClientToastHud.LAYER_ID, ClientToastHud::renderHud);
        HudElementRegistry.addLast(ClientRoundHud.LAYER_ID, ClientRoundHud::renderHud);
        HudElementRegistry.addLast(ClientInspectOverlay.LAYER_ID, ClientInspectOverlay::renderHud);
        HudElementRegistry.addLast(ClientRulerHud.LAYER_ID, ClientRulerHud::renderHud);

        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            var pose = context.poseStack();
            var collector = context.submitNodeCollector();
            var cam = context.levelState().cameraRenderState.pos;
            ClientRouteRenderer.renderLevel(pose, collector, cam);
            ClientRulerRenderer.renderLevel(pose, collector, cam);
            SoloArenaBorderRenderer.renderLevel(pose, collector, cam);
            ClientLobbyRenderer.renderLevel(pose, collector, cam);
        });

        UseBlockCallback.EVENT.register((player, level, hand, hitResult) -> {
            if (level.isClientSide()
                    && hand == InteractionHand.MAIN_HAND
                    && MatchLobby.isActiveLobbyTable(level, hitResult.getBlockPos())) {
                ClientLobbyRenderer.openFromLobbyTable();
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommands.literal("earthgps")
                        .then(ClientCommands.literal("arnis")
                                .executes(c -> ClientArnisSetup.showSetupCommand())
                                .then(ClientCommands.literal("setup").executes(c -> ClientArnisSetup.showSetupCommand()))
                                .then(ClientCommands.literal("folder").executes(c -> ClientArnisSetup.openFolderCommand()))
                                .then(ClientCommands.literal("check").executes(c -> ClientArnisSetup.recheckCommand())))));

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) ->
                ScreenEvents.remove(screen).register(removed -> UiCursor.reset()));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            ClientKeybinds.onClientTick();
            MpClientState.onClientTick();
            ClientInspectOverlay.onClientTick();
            SoloArenaBorderRenderer.onClientTick();
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> MpClientState.onConnect());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            MpClientState.onDisconnect();
            ClientInspectOverlay.onDisconnect();
            ClientRulerRenderer.onDisconnect();
            ClientToastHud.clear();
        });
    }
}
