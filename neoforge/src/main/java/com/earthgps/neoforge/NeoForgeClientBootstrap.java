package com.earthgps.neoforge;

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
import com.earthgps.neoforge.mixin.ClientInputAccessor;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.Commands;
import net.minecraft.util.TriState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec2;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.function.Consumer;

public final class NeoForgeClientBootstrap {
    private NeoForgeClientBootstrap() {}

    public static void register(IEventBus modEventBus, EarthGpsContext ctx) {
        ClientUiConfig.load();
        ClientArnisSetup.init(ctx);

        modEventBus.addListener((RegisterKeyMappingsEvent event) -> {
            for (KeyMapping mapping : ClientKeybinds.allKeyMappings()) {
                event.register(mapping);
            }
        });

        modEventBus.addListener((RegisterGuiLayersEvent event) -> {
            event.registerAboveAll(ClientNavigationHud.LAYER_ID, ClientNavigationHud::renderHud);
            event.registerAboveAll(ClientGenerationHud.LAYER_ID, ClientGenerationHud::renderHud);
            event.registerAboveAll(ClientToastHud.LAYER_ID, ClientToastHud::renderHud);
            event.registerAboveAll(ClientRoundHud.LAYER_ID, ClientRoundHud::renderHud);
            event.registerAboveAll(ClientInspectOverlay.LAYER_ID, ClientInspectOverlay::renderHud);
            event.registerAboveAll(ClientRulerHud.LAYER_ID, ClientRulerHud::renderHud);
        });

        NeoForge.EVENT_BUS.addListener((RegisterClientCommandsEvent event) ->
                event.getDispatcher().register(Commands.literal("earthgps")
                        .then(Commands.literal("arnis")
                                .executes(c -> ClientArnisSetup.showSetupCommand())
                                .then(Commands.literal("setup").executes(c -> ClientArnisSetup.showSetupCommand()))
                                .then(Commands.literal("folder").executes(c -> ClientArnisSetup.openFolderCommand()))
                                .then(Commands.literal("check").executes(c -> ClientArnisSetup.recheckCommand())))));

        NeoForge.EVENT_BUS.addListener((ScreenEvent.Closing event) -> UiCursor.reset());

        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            ClientKeybinds.onClientTick();
            MpClientState.onClientTick();
            ClientInspectOverlay.onClientTick();
            SoloArenaBorderRenderer.onClientTick();
        });

        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> MpClientState.onConnect());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            MpClientState.onDisconnect();
            ClientInspectOverlay.onDisconnect();
            ClientRulerRenderer.onDisconnect();
            ClientToastHud.clear();
        });

        NeoForge.EVENT_BUS.addListener((MovementInputUpdateEvent event) -> {
            Consumer<Vec2> setMoveVector = vec -> ((ClientInputAccessor) event.getInput()).earthgps$setMoveVector(vec);
            ClientRoundHud.onMovementInput(event.getInput(), setMoveVector);
            if (event.getEntity() instanceof LocalPlayer lp) {
                SoloArenaBorderRenderer.onMovementInput(lp, event.getInput(), setMoveVector);
            }
        });

        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (InputEvent.MouseButton.Pre event) -> {
            if (ClientInspectOverlay.onMouseButton(event.getButton(), event.getAction())) {
                event.setCanceled(true);
            }
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (InputEvent.MouseScrollingEvent event) -> {
            if (ClientInspectOverlay.onMouseScroll(event.getScrollDeltaX(), event.getScrollDeltaY())) {
                event.setCanceled(true);
            }
        });

        NeoForge.EVENT_BUS.addListener((RenderPlayerEvent.Pre<?> event) -> {
            var level = Minecraft.getInstance().level;
            if (level == null) return;
            Entity entity = level.getEntity(event.getRenderState().id);
            if (entity instanceof Player p && MpClientState.shouldHideOtherPlayer(p)) {
                event.setCanceled(true);
            }
        });
        NeoForge.EVENT_BUS.addListener((RenderNameTagEvent.CanRender event) -> {
            if (event.getEntity() instanceof Player p && MpClientState.shouldHideOtherPlayer(p)) {
                event.setCanRender(TriState.FALSE);
            }
        });

        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.RightClickBlock event) -> {
            if (event.getLevel().isClientSide()
                    && event.getHand() == InteractionHand.MAIN_HAND
                    && MatchLobby.isActiveLobbyTable(event.getLevel(), event.getPos())) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
                ClientLobbyRenderer.openFromLobbyTable();
            }
        });

        NeoForge.EVENT_BUS.addListener((SubmitCustomGeometryEvent event) -> {
            var pose = event.getPoseStack();
            var collector = event.getSubmitNodeCollector();
            var cam = event.getLevelRenderState().cameraRenderState.pos;
            ClientRouteRenderer.renderLevel(pose, collector, cam);
            ClientRulerRenderer.renderLevel(pose, collector, cam);
            SoloArenaBorderRenderer.renderLevel(pose, collector, cam);
            ClientLobbyRenderer.renderLevel(pose, collector, cam);
        });
    }
}
