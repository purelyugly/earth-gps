package com.earthgps.client.ui;

import com.earthgps.client.ClientHudState;
import com.earthgps.geo.DistanceCalculator;
import com.earthgps.i18n.LangBundle;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import com.earthgps.platform.EarthGpsServices;
import net.minecraft.world.level.Level;

public final class ClientNavigationHud {
    private static final LangBundle BUNDLE = new LangBundle();
    public static final Identifier LAYER_ID =
            Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "navigation_hud");

    private static float routeAlpha = 0.0f;
    private static float streetAlpha = 0.0f;
    private static long lastFrameNs = 0L;
    private static int lastAnchorY = 8;

    private ClientNavigationHud() {}

    public static int nextAnchorY() {
        return lastAnchorY;
    }

    public static void renderHud(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.getDebugOverlay().showDebugScreen()) return;
        if (mc.player == null || mc.level == null || mc.level.dimension() != Level.OVERWORLD) return;
        ClientUiConfig.HudCorner corner = ClientUiConfig.hudCorner();
        int screenH = g.guiHeight();
        int baseY = corner.isBottom()
                ? (screenH - 8)
                : ((!corner.isLeft() && !mc.player.getActiveEffects().isEmpty()) ? 34 : 8);
        if (!ClientHudState.isConnected()) {
            lastAnchorY = baseY;
            return;
        }

        long now = System.nanoTime();
        float dt = UiAnim.deltaSeconds(now, lastFrameNs);
        lastFrameNs = now;

        boolean showRoute = ClientHudState.hasRoute();
        boolean showStreet = ClientHudState.streetsEnabled() && !ClientHudState.streetPrimary().isBlank();

        routeAlpha = UiAnim.approach(routeAlpha, showRoute ? 1.0f : 0.0f, 12.0f, dt);
        streetAlpha = UiAnim.approach(streetAlpha, showStreet ? 1.0f : 0.0f, 12.0f, dt);

        int screenW = g.guiWidth();

        if (routeAlpha < 0.02f && streetAlpha < 0.02f) {
            lastAnchorY = baseY;
            return;
        }

        Font font = mc.font;
        String lang = LangBundle.normalizeLang(mc.options.languageCode);
        int curY = baseY;

        if (corner.isBottom()) {
            if (streetAlpha >= 0.02f && showStreet) {
                curY = renderStreetCard(g, font, mc, lang, screenW, curY, streetAlpha, corner) - 4;
            }
            if (routeAlpha >= 0.02f && showRoute) {
                curY = renderRouteCard(g, font, mc, lang, screenW, curY, routeAlpha, corner) - 4;
            }
        } else {
            if (routeAlpha >= 0.02f && showRoute) {
                curY = renderRouteCard(g, font, mc, lang, screenW, curY, routeAlpha, corner) + 4;
            }
            if (streetAlpha >= 0.02f && showStreet) {
                curY = renderStreetCard(g, font, mc, lang, screenW, curY, streetAlpha, corner) + 4;
            }
        }
        lastAnchorY = curY;
    }

    private static int renderRouteCard(
            GuiGraphicsExtractor g, Font font, Minecraft mc, String lang, int screenW, int anchorY,
            float animAlpha, ClientUiConfig.HudCorner corner
    ) {
        String dest = ClientHudState.routeDest();
        double meters = Math.max(0.0, ClientHudState.routeRemainingMeters());
        int walkMinutes = Math.max(1, (int) Math.round(meters / 258.0));
        String distText = DistanceCalculator.formatLocalized(meters, lang);
        String etaText = BUNDLE.format(lang, "earthgps.hud.eta_min", walkMinutes);
        String subLine = distText + " · " + etaText;

        int maxContentW = 200;
        String clippedDest = font.plainSubstrByWidth(dest, maxContentW - 32);
        int w = Math.clamp(Math.max(font.width(clippedDest) + 32, font.width(subLine) + 32), 128, maxContentW);
        int h = 36;
        int x = corner.isLeft() ? 8 : (screenW - w - 8);
        int y = corner.isBottom() ? (anchorY - h) : anchorY;
        float alpha = animAlpha * ClientUiConfig.hudOpacity();
        boolean shadow = UiDraw.hudTextShadow();

        UiDraw.hudCard(g, x, y, w, h, animAlpha, UiTheme.success(), UiTheme.borderOuter());

        UiDraw.icon(g, UiTheme.ICON.FLAG, x + 8, y + 5, 12, UiAnim.scaleAlpha(UiTheme.success(), alpha));
        g.text(font, clippedDest, x + 24, y + 7, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha), shadow);

        UiTheme.ICON turnIcon = computeTurnIcon(mc);
        UiDraw.icon(g, turnIcon, x + 8, y + 20, 12, UiAnim.scaleAlpha(UiTheme.accent(), alpha));
        g.text(font, subLine, x + 24, y + 22, UiAnim.scaleAlpha(UiTheme.textMuted(), alpha), shadow);
        return corner.isBottom() ? y : (y + h);
    }

    private static int renderStreetCard(
            GuiGraphicsExtractor g, Font font, Minecraft mc, String lang, int screenW, int anchorY,
            float animAlpha, ClientUiConfig.HudCorner corner
    ) {
        String primary = ClientHudState.streetPrimary();
        String secondary = ClientHudState.streetSecondary();
        boolean hasSub = secondary != null && !secondary.isBlank();

        double bearing = ((mc.player.getYRot() + 180.0) % 360.0 + 360.0) % 360.0;
        String dir = shortCompass(lang, DistanceCalculator.getCompassKey(bearing));
        int dirW = font.width(dir) + 8;

        int maxW = 208;
        String clippedPrimary = font.plainSubstrByWidth(primary, maxW - dirW - 36);
        String clippedSub = hasSub ? font.plainSubstrByWidth(secondary, maxW - 32) : "";
        int topW = 24 + font.width(clippedPrimary) + 8 + dirW + 6;
        int subW = hasSub ? (24 + font.width(clippedSub) + 8) : 0;
        int w = Math.clamp(Math.max(topW, subW), 116, maxW);
        int h = hasSub ? 36 : 24;
        int x = corner.isLeft() ? 8 : (screenW - w - 8);
        int y = corner.isBottom() ? (anchorY - h) : anchorY;
        float alpha = animAlpha * ClientUiConfig.hudOpacity();
        float bgAlpha = animAlpha * ClientUiConfig.hudBgOpacity();
        boolean shadow = UiDraw.hudTextShadow();

        UiDraw.hudCard(g, x, y, w, h, animAlpha, UiTheme.accent(), UiTheme.borderOuter());

        UiDraw.icon(g, UiTheme.ICON.MAP_PIN, x + 8, y + 6, 12, UiAnim.scaleAlpha(UiTheme.accent(), alpha));
        g.text(font, clippedPrimary, x + 24, y + 8, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha), shadow);

        int chipX = x + w - dirW - 5;
        UiDraw.cutPanel(g, chipX, y + 5, dirW, 14,
                (ClientUiConfig.hudShowBackground() && bgAlpha > 0.01f) ? UiAnim.scaleAlpha(UiTheme.bgChip(), bgAlpha) : 0,
                ClientUiConfig.hudShowBorder() ? UiAnim.scaleAlpha(UiTheme.borderSubtle(), alpha) : 0);
        g.text(font, dir, chipX + 4, y + 8, UiAnim.scaleAlpha(UiTheme.textMuted(), alpha), shadow);

        if (hasSub) {
            g.text(font, clippedSub, x + 24, y + 22, UiAnim.scaleAlpha(UiTheme.textDim(), alpha), shadow);
        }
        return corner.isBottom() ? y : (y + h);
    }

    private static UiTheme.ICON computeTurnIcon(Minecraft mc) {
        int[] pts = ClientHudState.pathXZ();
        int count = pts.length / 2;
        if (count == 0 || mc.player == null) return UiTheme.ICON.ARROW_UP;
        int idx = Math.clamp(ClientHudState.currentWaypointIndex(), 0, count - 1);
        double dx = (pts[idx * 2] + 0.5) - mc.player.getX();
        double dz = (pts[idx * 2 + 1] + 0.5) - mc.player.getZ();
        if (dx * dx + dz * dz < 1.0) return UiTheme.ICON.ARROW_UP;

        double targetYaw = Math.toDegrees(Math.atan2(-dx, dz));
        double rel = ((targetYaw - mc.player.getYRot()) % 360.0 + 540.0) % 360.0 - 180.0;
        if (rel >= -45.0 && rel <= 45.0) return UiTheme.ICON.ARROW_UP;
        if (rel > 45.0 && rel < 135.0) return UiTheme.ICON.ARROW_RIGHT;
        if (rel < -45.0 && rel > -135.0) return UiTheme.ICON.ARROW_LEFT;
        return UiTheme.ICON.ARROW_DOWN;
    }

    static String shortCompass(String lang, String key) {
        return switch (key) {
            case "compass.n", "compass.ne", "compass.e", "compass.se",
                    "compass.s", "compass.sw", "compass.w", "compass.nw" ->
                    BUNDLE.template(LangBundle.normalizeLang(lang), "earthgps." + key + ".short");
            default -> "";
        };
    }
}
