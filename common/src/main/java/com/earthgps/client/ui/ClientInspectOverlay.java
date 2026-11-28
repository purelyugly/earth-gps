package com.earthgps.client.ui;

import com.earthgps.client.ClientInspectState;
import com.earthgps.i18n.LangBundle;
import com.earthgps.net.HubActionPayload;
import com.earthgps.net.InspectResultPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.Level;
import com.earthgps.platform.EarthGpsServices;


public final class ClientInspectOverlay {
    private static final LangBundle BUNDLE = new LangBundle();
    public static final Identifier LAYER_ID =
            Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "inspect_overlay");

    private static final InspectCardRenderer.Layout LAYOUT = new InspectCardRenderer.Layout();
    private static float slideT = 0.0f;
    private static long lastFrameNs = 0L;
    private static boolean cursorMode = false;

    private ClientInspectOverlay() {}

    public static void closeAndRestore(Minecraft mc) {
        ClientInspectState.close();
        exitCursorMode(mc);
    }

    public static void onClientTick() {
        Minecraft mc = Minecraft.getInstance();
        boolean canInteract = ClientInspectState.isVisible()
                && mc.gui.screen() == null
                && mc.player != null
                && mc.level != null
                && mc.isWindowActive();
        boolean altHeld = canInteract
                && (InputConstants.isKeyDown(InputConstants.KEY_LALT)
                || InputConstants.isKeyDown(InputConstants.KEY_RALT));

        if (altHeld && !cursorMode) {
            cursorMode = true;
            if (mc.mouseHandler.isMouseGrabbed()) {
                mc.mouseHandler.releaseMouse();
            }
        } else if (!altHeld && cursorMode) {
            exitCursorMode(mc);
        }
    }

    private static void exitCursorMode(Minecraft mc) {
        if (!cursorMode) return;
        cursorMode = false;
        UiCursor.reset();
        if (mc.gui.screen() == null && mc.isWindowActive() && !mc.mouseHandler.isMouseGrabbed()) {
            mc.mouseHandler.grabMouse();
        }
    }

    public static boolean onMouseButton(int button, int action) {
        if (!cursorMode) return false;
        if (action != InputConstants.PRESS || button != InputConstants.MOUSE_BUTTON_LEFT) return true;

        Minecraft mc = Minecraft.getInstance();
        double mx = guiMouseX(mc);
        double my = guiMouseY(mc);

        if (InspectCardRenderer.Layout.hit(LAYOUT.close, mx, my)) {
            playClick(mc);
            closeAndRestore(mc);
            return true;
        }
        InspectResultPayload res = ClientInspectState.result();
        if (res == null || !res.ok()) return true;

        if (LAYOUT.hasRoute && InspectCardRenderer.Layout.hit(LAYOUT.route, mx, my)) {
            playClick(mc);
            sendHubCoords(mc, HubActionPayload.Action.ROUTE_COORDS, res.placeTitle(), res.lat(), res.lon());
            ClientInspectState.markRouteStarted();
        } else if (LAYOUT.hasBookmark && InspectCardRenderer.Layout.hit(LAYOUT.bookmark, mx, my)) {
            playClick(mc);
            sendHubCoords(mc, HubActionPayload.Action.BOOKMARK_ADD_AT, res.placeTitle(), res.lat(), res.lon());
            ClientInspectState.markBookmarked();
        } else if (LAYOUT.hasWiki && InspectCardRenderer.Layout.hit(LAYOUT.wiki, mx, my)) {
            playClick(mc);
            exitCursorMode(mc);
            mc.gui.setScreen(new SourceCreditsScreen(null, res.wikiUrl(), res.imageCredit()));
        }
        return true;
    }

    public static boolean onMouseScroll(double scrollDeltaX, double scrollDeltaY) {
        if (!cursorMode) return false;
        if (LAYOUT.maxScrollPx <= 0.0f) return true;
        double delta = scrollDeltaY != 0.0 ? scrollDeltaY : scrollDeltaX;
        if (delta == 0.0) return true;
        float next = ClientInspectState.scrollPx() - (float) delta * 16.0f;
        ClientInspectState.setScrollPx(Math.clamp(next, 0.0f, LAYOUT.maxScrollPx));
        return true;
    }

    public static void onDisconnect() {
        cursorMode = false;
        UiCursor.reset();
        slideT = 0.0f;
        LAYOUT.clear();
        ClientInspectState.reset();
        ClientWikiImageCache.clear();
    }

    public static void renderHud(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.getDebugOverlay().showDebugScreen() || mc.gui.screen() != null) return;
        if (mc.player == null || mc.level == null || mc.level.dimension() != Level.OVERWORLD) return;

        long now = System.nanoTime();
        float dt = UiAnim.deltaSeconds(now, lastFrameNs);
        lastFrameNs = now;

        slideT = UiAnim.approach(slideT, ClientInspectState.isVisible() ? 1.0f : 0.0f, 14.0f, dt);
        if (slideT < 0.02f) {
            LAYOUT.clear();
            return;
        }

        ClientUiConfig.HudCorner corner = ClientUiConfig.hudCorner();
        float animAlpha = Math.clamp(slideT, 0.0f, 1.0f);
        int slideOff = Math.round((1.0f - slideT) * (InspectCardRenderer.CARD_W + 16));
        int x = corner.isLeft()
                ? (8 - slideOff)
                : (g.guiWidth() - InspectCardRenderer.CARD_W - 8 + slideOff);
        int anchorY = ClientToastHud.nextAnchorY();
        int maxH = corner.isBottom()
                ? Math.max(80, anchorY - 12)
                : Math.max(80, g.guiHeight() - anchorY - 12);
        String lang = LangBundle.normalizeLang(mc.options.languageCode);
        double mx = cursorMode ? guiMouseX(mc) : -1000.0;
        double my = cursorMode ? guiMouseY(mc) : -1000.0;

        if (cursorMode) {
            UiCursor.beginFrame();
        }
        try {
            if (ClientInspectState.isLoading()) {
                InspectCardRenderer.renderCompactStatus(g, mc.font, BUNDLE, LAYOUT, x, anchorY, corner.isBottom(),
                        animAlpha, lang, now, cursorMode, mx, my, UiTheme.ICON.SEARCH, UiTheme.accent(),
                        BUNDLE.format(lang, "earthgps.inspect.loading"), true);
                return;
            }

            InspectResultPayload res = ClientInspectState.result();
            if (res == null) {
                LAYOUT.clear();
                return;
            }
            if (!res.ok()) {
                InspectCardRenderer.renderCompactStatus(g, mc.font, BUNDLE, LAYOUT, x, anchorY, corner.isBottom(),
                        animAlpha, lang, now, cursorMode, mx, my, UiTheme.ICON.CLOSE, UiTheme.warning(), res.error(), false);
                return;
            }
            InspectCardRenderer.renderResult(g, mc.font, BUNDLE, LAYOUT, x, anchorY, maxH, corner.isBottom(),
                    animAlpha, lang, now, cursorMode, mx, my, res);
        } finally {
            if (cursorMode) {
                UiCursor.applyFrame(g);
            }
        }
    }

    private static void sendHubCoords(Minecraft mc, HubActionPayload.Action action, String title, double lat, double lon) {
        EarthGpsServices.network().sendToServerIfSupported(HubActionPayload.withCoords(action, title, lat, lon));
    }

    private static double guiMouseX(Minecraft mc) {
        int sw = mc.getWindow().getScreenWidth();
        return sw > 0 ? mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / (double) sw : 0.0;
    }

    private static double guiMouseY(Minecraft mc) {
        int sh = mc.getWindow().getScreenHeight();
        return sh > 0 ? mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / (double) sh : 0.0;
    }

    private static void playClick(Minecraft mc) {
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
