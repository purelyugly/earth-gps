package com.earthgps.client.ui;

import com.earthgps.client.ClientHudState;
import com.earthgps.client.ClientRulerState;
import com.earthgps.geo.DistanceCalculator;
import com.earthgps.geo.RulerMath;
import com.earthgps.i18n.LangBundle;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import com.earthgps.platform.EarthGpsServices;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

public final class ClientRulerHud {
    private static final LangBundle BUNDLE = new LangBundle();
    public static final Identifier LAYER_ID =
            Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "ruler_hud");

    private static float alpha = 0.0f;
    private static long lastFrameNs = 0L;

    private ClientRulerHud() {}

    public static void renderHud(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.getDebugOverlay().showDebugScreen() || mc.gui.screen() != null) return;
        if (mc.player == null || mc.level == null || mc.level.dimension() != Level.OVERWORLD) return;

        long now = System.nanoTime();
        float dt = UiAnim.deltaSeconds(now, lastFrameNs);
        lastFrameNs = now;

        boolean active = ClientRulerState.isActive();
        alpha = UiAnim.approach(alpha, active ? 1.0f : 0.0f, 14.0f, dt);
        if (alpha < 0.02f || !active) return;

        var poly = ClientRulerState.activePolyline();
        if (poly.isEmpty()) return;

        boolean locked = ClientRulerState.mode() == ClientRulerState.Mode.LOCKED;
        double[][] coords = new double[poly.size()][3];
        for (int i = 0; i < poly.size(); i++) {
            Vec3 p = poly.get(i);
            coords[i][0] = p.x;
            coords[i][1] = p.y;
            coords[i][2] = p.z;
        }
        RulerMath.Measurement m = RulerMath.measurePolyline(coords, ClientHudState.worldScale());

        Font font = mc.font;
        String lang = LangBundle.normalizeLang(mc.options.languageCode);
        String mUnit = BUNDLE.template(lang, "earthgps.unit.m");

        String distStr = DistanceCalculator.formatLocalized(m.horizMeters(), lang);
        int ptCount = ClientRulerState.placedCount();
        String ptsStr = ptCount >= 2 ? BUNDLE.format(lang, "earthgps.ruler.points", ptCount) : "";
        String dyStr = Math.abs(m.deltaY()) >= 0.5
                ? String.format(Locale.US, "ΔY %+.1f %s", m.deltaY(), mUnit)
                : "";
        String d3Str = (m.dist3DMeters() - m.horizMeters()) >= 0.5
                ? "3D " + DistanceCalculator.formatLocalized(m.dist3DMeters(), lang)
                : "";
        String azChip = String.format(Locale.US, "%.0f° %s",
                m.azimuthDegrees(), ClientNavigationHud.shortCompass(lang, m.compassKey()));

        String pointLbl = BUNDLE.format(lang, ptCount <= 1 ? "earthgps.ruler.key_point_second" : "earthgps.ruler.key_point_more");
        String lockKeys = BUNDLE.format(lang, "earthgps.ruler.key_lock_keys");
        String lockLbl = BUNDLE.format(lang, "earthgps.ruler.key_lock");
        String resetLbl = BUNDLE.format(lang, ptCount <= 1 ? "earthgps.ruler.key_cancel" : "earthgps.ruler.key_reset");
        String clearLbl = BUNDLE.format(lang, "earthgps.ruler.key_clear");
        String lockedTag = BUNDLE.format(lang, "earthgps.ruler.locked_badge", ptCount);

        int row2W;
        if (locked) {
            row2W = 16 + font.width(lockedTag) + 10 + UiDraw.keyHintWidth(font, "K", clearLbl) + 8;
        } else if (ptCount >= 2) {
            row2W = 16 + UiDraw.keyHintWidth(font, "K", pointLbl)
                    + 10 + UiDraw.keyHintWidth(font, lockKeys, lockLbl)
                    + 10 + UiDraw.keyHintWidth(font, "Shift+K", resetLbl) + 8;
        } else {
            row2W = 16 + UiDraw.keyHintWidth(font, "K", pointLbl)
                    + 10 + UiDraw.keyHintWidth(font, "Shift+K", resetLbl) + 8;
        }

        int row1W = 24 + font.width(distStr);
        if (!ptsStr.isEmpty() && !locked) row1W += 8 + font.width(ptsStr);
        if (!dyStr.isEmpty()) row1W += 8 + font.width(dyStr);
        if (!d3Str.isEmpty()) row1W += 8 + font.width(d3Str);
        int chipW = font.width(azChip) + 8;
        row1W += 10 + chipW + 8;

        int w = Math.max(164, Math.max(row1W, row2W));
        int h = 42;
        int x = (g.guiWidth() - w) / 2;
        int y = g.guiHeight() - 70;

        int accent = locked ? UiTheme.success() : UiTheme.accent();
        float effAlpha = alpha * ClientUiConfig.hudOpacity();
        float bgAlpha = alpha * ClientUiConfig.hudBgOpacity();
        boolean shadow = UiDraw.hudTextShadow();
        UiDraw.hudCard(g, x, y, w, h, alpha, accent, UiTheme.borderOuter());

        int cx = x + 8;
        UiDraw.icon(g, UiTheme.ICON.TARGET, cx, y + 5, 12, UiAnim.scaleAlpha(accent, effAlpha));
        cx += 16;
        g.text(font, distStr, cx, y + 7, UiAnim.scaleAlpha(UiTheme.textPrimary(), effAlpha), shadow);
        cx += font.width(distStr) + 8;

        if (!ptsStr.isEmpty() && !locked) {
            g.text(font, ptsStr, cx, y + 7, UiAnim.scaleAlpha(UiTheme.textDim(), effAlpha), shadow);
            cx += font.width(ptsStr) + 8;
        }
        if (!dyStr.isEmpty()) {
            int dyCol = m.deltaY() >= 0.0 ? UiTheme.accent() : UiTheme.warning();
            g.text(font, dyStr, cx, y + 7, UiAnim.scaleAlpha(dyCol, effAlpha), shadow);
            cx += font.width(dyStr) + 8;
        }
        if (!d3Str.isEmpty()) {
            g.text(font, d3Str, cx, y + 7, UiAnim.scaleAlpha(UiTheme.textMuted(), effAlpha), shadow);
        }

        int chipX = x + w - chipW - 6;
        UiDraw.cutPanel(g, chipX, y + 4, chipW, 14,
                (ClientUiConfig.hudShowBackground() && bgAlpha > 0.01f) ? UiAnim.scaleAlpha(UiTheme.bgChip(), bgAlpha) : 0,
                ClientUiConfig.hudShowBorder() ? UiAnim.scaleAlpha(UiTheme.borderSubtle(), effAlpha) : 0);
        g.text(font, azChip, chipX + 4, y + 7, UiAnim.scaleAlpha(UiTheme.textMuted(), effAlpha), shadow);

        int hx = x + 8;
        int hy = y + 23;
        if (locked) {
            g.text(font, lockedTag, hx, hy + 3, UiAnim.scaleAlpha(UiTheme.success(), effAlpha), shadow);
            hx += font.width(lockedTag) + 10;
            UiDraw.keyHint(g, font, hx, hy, effAlpha, false, "K", clearLbl);
        } else if (ptCount >= 2) {
            hx += UiDraw.keyHint(g, font, hx, hy, effAlpha, false, "K", pointLbl) + 10;
            hx += UiDraw.keyHint(g, font, hx, hy, effAlpha, true, lockKeys, lockLbl) + 10;
            UiDraw.keyHint(g, font, hx, hy, effAlpha, false, "Shift+K", resetLbl);
        } else {
            hx += UiDraw.keyHint(g, font, hx, hy, effAlpha, false, "K", pointLbl) + 10;
            UiDraw.keyHint(g, font, hx, hy, effAlpha, false, "Shift+K", resetLbl);
        }
    }
}
