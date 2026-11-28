package com.earthgps.client;

import com.earthgps.client.ui.ClientGenerationHud;
import com.earthgps.client.ui.ClientInspectOverlay;
import com.earthgps.client.ui.ClientRulerRenderer;
import com.earthgps.client.ui.GeoTabScreen;
import com.earthgps.client.ui.SoloRoundScreen;
import com.earthgps.client.ui.WorldModeSelectScreen;
import com.earthgps.game.MatchLobby;
import com.earthgps.net.HubActionPayload;
import com.earthgps.net.InspectRequestPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import com.earthgps.platform.EarthGpsServices;

import java.util.List;

public final class ClientKeybinds {
    public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath("earthgps", "general"));

    private static final KeyMapping OPEN_HUB = new KeyMapping(
            "key.earthgps.open_hub",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_G,
            CATEGORY
    );

    private static final KeyMapping OPEN_SHOP = new KeyMapping(
            "key.earthgps.open_shop",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_B,
            CATEGORY
    );

    private static final KeyMapping INSPECT = new KeyMapping(
            "key.earthgps.inspect",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_I,
            CATEGORY
    );

    private static final KeyMapping RULER = new KeyMapping(
            "key.earthgps.ruler",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_K,
            CATEGORY
    );

    private static boolean enterWasDown = false;
    private static boolean altWasDown = false;
    private static Level displayedLobby;

    private ClientKeybinds() {}

    public static Component openHubKeyLabel() {
        return formatKeyLabel(OPEN_HUB);
    }

    public static Component openShopKeyLabel() {
        return formatKeyLabel(OPEN_SHOP);
    }

    public static boolean isOpenHubKey(KeyEvent event) {
        return OPEN_HUB.matches(event);
    }

    public static boolean isOpenShopKey(KeyEvent event) {
        return OPEN_SHOP.matches(event);
    }

    private static Component formatKeyLabel(KeyMapping mapping) {
        String binding = mapping.saveString();
        if (binding.matches("key\\.keyboard\\.[a-z]")) {
            return Component.literal(String.valueOf(Character.toUpperCase(binding.charAt(binding.length() - 1))));
        }
        return mapping.getTranslatedKeyMessage();
    }

    public static List<KeyMapping> allKeyMappings() {
        return List.of(OPEN_HUB, OPEN_SHOP, INSPECT, RULER);
    }

    public static void markLobbyDisplayed(Level level) {
        displayedLobby = level;
    }

    public static void onClientTick() {
        Minecraft mc = Minecraft.getInstance();
        SoloRoundScreen.updateLevel(mc.level);
        ClientAtmosphere.updateLevel(mc.level);
        ClientShopState.updateLevel(mc.level);
        if (mc.level == null) {
            MatchLobby.clearClientMode();
        }
        if (displayedLobby != mc.level) displayedLobby = null;
        WorldModeSelectScreen.openPending(mc);
        if (mc.player == null || mc.gui.screen() != null) return;
        if (mc.level != null && MatchLobby.isUndecided(mc.level)) {
            while (OPEN_SHOP.consumeClick()) {}
            while (INSPECT.consumeClick()) {}
            while (RULER.consumeClick()) {}
            while (OPEN_HUB.consumeClick()) {
                WorldModeSelectScreen.open(mc);
            }
            return;
        }
        if (mc.level != null && MatchLobby.contains(mc.level)) {
            boolean enterDown = InputConstants.isKeyDown(InputConstants.KEY_RETURN)
                    || InputConstants.isKeyDown(InputConstants.KEY_NUMPADENTER);
            boolean enterPressed = enterDown && !enterWasDown;
            enterWasDown = enterDown;

            boolean altDown = InputConstants.isKeyDown(InputConstants.KEY_LALT)
                    || InputConstants.isKeyDown(InputConstants.KEY_RALT);
            boolean altPressed = altDown && !altWasDown;
            altWasDown = altDown;

            boolean open = displayedLobby == null;
            boolean openShop = false;
            while (OPEN_HUB.consumeClick()) open = true;
            while (OPEN_SHOP.consumeClick()) openShop = true;
            while (INSPECT.consumeClick()) {}
            while (RULER.consumeClick()) {}
            if (open) {
                displayedLobby = mc.level;
                SoloRoundScreen.open(mc);
            } else if (altPressed && mc.options.keyPlayerList.isDown()) {
                mc.gui.setScreen(new GeoTabScreen());
            } else if (openShop && SoloRoundScreen.isExploring() && ClientShopState.isShopEnabled()
                    && !MpClientState.roundSync().selfLockedIn()) {
                SoloRoundScreen.openShop(mc, null);
            } else if (enterPressed && SoloRoundScreen.canQuickAdvanceFromInspect()) {
                SoloRoundScreen.quickAdvanceFromInspect();
            }
            return;
        }
        enterWasDown = false;
        altWasDown = false;
        while (OPEN_SHOP.consumeClick()) {}
        var conn = mc.getConnection();
        if (conn == null) return;

        while (OPEN_HUB.consumeClick()) {
            EarthGpsServices.network().sendToServerIfSupported(HubActionPayload.simple(HubActionPayload.Action.OPEN_HUB));
        }

        while (INSPECT.consumeClick()) {
            if (ClientInspectState.isVisible()) {
                ClientInspectOverlay.closeAndRestore(mc);
                continue;
            }
            if (mc.level == null || mc.level.dimension() != Level.OVERWORLD) continue;
            if (!EarthGpsServices.network().canSendToServer(InspectRequestPayload.TYPE)) continue;

            HitResult hit = mc.player.pick(128.0, 0.0f, false);
            BlockPos bp;
            boolean isSelf;
            if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
                bp = bhr.getBlockPos();
                isSelf = false;
            } else {
                bp = mc.player.blockPosition();
                isSelf = true;
            }
            int reqId = ClientInspectState.beginRequest(bp.getX(), bp.getY(), bp.getZ(), isSelf);
            EarthGpsServices.network().sendToServer(new InspectRequestPayload(reqId, bp.getX(), bp.getY(), bp.getZ(), isSelf));
        }

        while (RULER.consumeClick()) {
            if (mc.level == null || mc.level.dimension() != Level.OVERWORLD) continue;
            boolean shift = InputConstants.isKeyDown(InputConstants.KEY_LSHIFT)
                    || InputConstants.isKeyDown(InputConstants.KEY_RSHIFT);
            if (shift && ClientRulerState.isActive()) {
                ClientRulerState.reset();
            } else {
                ClientRulerState.addPointOrLock(ClientRulerRenderer.pickTargetPoint(mc));
            }
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15F));
        }

        boolean enterDown = InputConstants.isKeyDown(InputConstants.KEY_RETURN)
                || InputConstants.isKeyDown(InputConstants.KEY_NUMPADENTER);
        if (enterDown && !enterWasDown) {
            if (ClientRulerState.lockIfReady()) {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.3F));
            } else if (ClientGenerationHud.isEdgePromptActive()) {
                ClientGenerationHud.dismissEdgePrompt();
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15F));
                EarthGpsServices.network().sendToServerIfSupported(HubActionPayload.simple(HubActionPayload.Action.OPEN_EXPAND));
            }
        }
        enterWasDown = enterDown;
    }
}
