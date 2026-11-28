package com.earthgps.client.ui;

import com.earthgps.net.ToastNotifyPayload;
import com.earthgps.platform.EarthGpsServices;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Stacks non-intrusive HUD toast cards in the configured HUD corner, chaining below
 * {@link ClientNavigationHud} and {@link ClientGenerationHud} and exposing {@link #nextAnchorY()}
 * for {@link ClientInspectOverlay}.
 */
public final class ClientToastHud {
    public static final Identifier LAYER_ID =
            Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "toast_hud");

    private static final int MAX_TOASTS = 3;
    private static final int MARGIN = 8;
    private static final int CARD_GAP = 5;
    private static final int MIN_W = 148;
    private static final int MAX_W = 246;
    private static final long FADE_IN_MS = 180L;
    private static final long FADE_OUT_MS = 220L;
    private static final long PULSE_MS = 320L;

    private static final class Entry {
        ToastNotifyPayload.Kind kind;
        final String replaceKey;
        String title;
        String subtitle;
        long createdMs;
        long updatedMs;
        long durationMs;

        Entry(ToastNotifyPayload.Kind kind, String replaceKey, String title, String subtitle, long now, long durationMs) {
            this.kind = kind;
            this.replaceKey = replaceKey;
            this.title = title;
            this.subtitle = subtitle;
            this.createdMs = now;
            this.updatedMs = now;
            this.durationMs = durationMs;
        }
    }

    private static final List<Entry> TOASTS = new ArrayList<>();
    private static int lastNextAnchorY = MARGIN;

    private ClientToastHud() {}

    public static void push(ToastNotifyPayload payload) {
        if (payload == null) return;
        pushLocal(payload.kind(), payload.replaceKey(), payload.title(), payload.subtitle(), payload.durationMs());
    }

    public static void pushLocal(
            ToastNotifyPayload.Kind kind, String replaceKey, String title, String subtitle, int durationMs
    ) {
        ToastNotifyPayload.Kind k = kind != null ? kind : ToastNotifyPayload.Kind.INFO;
        String key = replaceKey != null ? replaceKey.trim() : "";
        String t = title != null ? title.trim() : "";
        String sub = subtitle != null ? subtitle.trim() : "";
        if (t.isEmpty() && sub.isEmpty()) return;
        if (t.isEmpty()) {
            t = sub;
            sub = "";
        }
        long dur = Math.clamp(durationMs, 1200, 15000);
        long now = System.currentTimeMillis();

        synchronized (TOASTS) {
            if (!key.isEmpty()) {
                for (Entry e : TOASTS) {
                    if (key.equals(e.replaceKey) && now < e.createdMs + e.durationMs) {
                        e.kind = k;
                        e.title = t;
                        e.subtitle = sub;
                        e.createdMs = now;
                        e.updatedMs = now;
                        e.durationMs = dur;
                        return;
                    }
                }
            }
            while (TOASTS.size() >= MAX_TOASTS) {
                TOASTS.remove(0);
            }
            TOASTS.add(new Entry(k, key, t, sub, now, dur));
        }
    }

    public static void clear() {
        synchronized (TOASTS) {
            TOASTS.clear();
        }
    }

    public static int nextAnchorY() {
        return lastNextAnchorY;
    }

    public static void renderHud(GuiGraphicsExtractor g, DeltaTracker delta) {
        int baseAnchor = ClientGenerationHud.nextAnchorY();
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.getDebugOverlay().showDebugScreen()
                || mc.player == null || mc.level == null) {
            lastNextAnchorY = baseAnchor;
            return;
        }

        long now = System.currentTimeMillis();
        List<Entry> snapshot;
        synchronized (TOASTS) {
            Iterator<Entry> it = TOASTS.iterator();
            while (it.hasNext()) {
                Entry e = it.next();
                if (now >= e.createdMs + e.durationMs + FADE_OUT_MS) {
                    it.remove();
                }
            }
            if (TOASTS.isEmpty()) {
                lastNextAnchorY = baseAnchor;
                return;
            }
            snapshot = new ArrayList<>(TOASTS);
        }

        Font font = mc.font;
        ClientUiConfig.HudCorner corner = ClientUiConfig.hudCorner();
        int screenW = g.guiWidth();
        int screenH = g.guiHeight();
        int curY = corner.isBottom()
                ? Math.min(baseAnchor, screenH - MARGIN)
                : Math.max(baseAnchor, MARGIN);

        // Render newest closest to the anchor so existing stack flows away naturally
        for (int i = snapshot.size() - 1; i >= 0; i--) {
            Entry e = snapshot.get(i);
            long elapsed = Math.max(0L, now - e.createdMs);
            float inT = Math.min(1.0f, elapsed / (float) FADE_IN_MS);
            float inEase = UiAnim.easeOutCubic(inT);
            float outT = elapsed > e.durationMs
                    ? Math.clamp((elapsed - e.durationMs) / (float) FADE_OUT_MS, 0.0f, 1.0f)
                    : 0.0f;
            float animAlpha = inEase * (1.0f - outT);
            if (animAlpha < 0.02f) continue;

            boolean hasSub = !e.subtitle.isEmpty();
            int maxCardW = Math.min(MAX_W, Math.max(MIN_W, screenW - 2 * MARGIN));
            int availTextW = Math.max(40, maxCardW - 34);
            List<FormattedCharSequence> titleLines = clipLines(font.split(Component.literal(e.title), availTextW), hasSub ? 1 : 2);
            List<FormattedCharSequence> subLines = hasSub
                    ? clipLines(font.split(Component.literal(e.subtitle), availTextW), 2)
                    : List.of();

            int widestText = Math.max(maxLineWidth(font, titleLines), maxLineWidth(font, subLines));
            int cardW = Math.clamp(widestText + 34, Math.min(MIN_W, maxCardW), maxCardW);
            int lineH = 10;
            int contentH = titleLines.size() * lineH + (subLines.isEmpty() ? 0 : (1 + subLines.size() * 9));
            int cardH = Math.max(24, 6 + contentH + 7);

            int y = corner.isBottom() ? (curY - cardH) : curY;
            if (y < MARGIN || y + cardH > screenH - MARGIN) break;

            int slidePx = Math.round((1.0f - inEase) * 14.0f + outT * 10.0f);
            int baseX = corner.isLeft() ? MARGIN : (screenW - cardW - MARGIN);
            int cardX = corner.isLeft() ? (baseX - slidePx) : (baseX + slidePx);

            renderCard(g, font, cardX, y, cardW, cardH, animAlpha, e, now, titleLines, subLines);
            curY = corner.isBottom() ? (y - CARD_GAP) : (y + cardH + CARD_GAP);
        }

        lastNextAnchorY = curY;
    }

    private static void renderCard(
            GuiGraphicsExtractor g,
            Font font,
            int x,
            int y,
            int w,
            int h,
            float animAlpha,
            Entry e,
            long now,
            List<FormattedCharSequence> titleLines,
            List<FormattedCharSequence> subLines
    ) {
        int accent = accentFor(e.kind);
        UiTheme.ICON icon = iconFor(e.kind);
        float alpha = animAlpha * ClientUiConfig.hudOpacity();
        boolean shadow = UiDraw.hudTextShadow();

        UiDraw.hudCard(g, x, y, w, h, animAlpha, accent, UiTheme.borderOuter());

        // Subtle left accent pulse when a toast replaces an earlier state in-place
        long sinceUpdate = Math.max(0L, now - e.updatedMs);
        if (sinceUpdate < PULSE_MS) {
            float pulse = 1.0f - (sinceUpdate / (float) PULSE_MS);
            UiDraw.leftAccentBar(g, x, y + 1, h - 2, UiAnim.scaleAlpha(accent, alpha * (0.45f + 0.55f * pulse)));
        }

        UiDraw.icon(g, icon, x + 8, y + 6, 11, UiAnim.scaleAlpha(accent, alpha));

        int ty = y + 6;
        int titleColor = UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha);
        for (FormattedCharSequence line : titleLines) {
            g.text(font, line, x + 23, ty, titleColor, shadow);
            ty += 10;
        }
        if (!subLines.isEmpty()) {
            ty += 1;
            int subColor = UiAnim.scaleAlpha(UiTheme.textMuted(), alpha);
            for (FormattedCharSequence line : subLines) {
                g.text(font, line, x + 23, ty, subColor, shadow);
                ty += 9;
            }
        }

        // Slim bottom duration bar
        double remainFrac = 1.0 - Math.clamp((now - e.createdMs) / (double) e.durationMs, 0.0, 1.0);
        int barX = x + 6;
        int barW = w - 12;
        int fillW = Math.clamp((int) Math.round(barW * remainFrac), 0, barW);
        if (fillW > 0) {
            g.fill(barX, y + h - 3, barX + fillW, y + h - 2, UiAnim.scaleAlpha(accent, alpha * 0.78f));
        }
    }

    private static int accentFor(ToastNotifyPayload.Kind kind) {
        return switch (kind) {
            case SUCCESS -> UiTheme.success();
            case WARNING, BOOKMARK -> UiTheme.warning();
            case ERROR -> UiTheme.danger();
            case INFO, ROUTE, TELEPORT -> UiTheme.accent();
        };
    }

    private static UiTheme.ICON iconFor(ToastNotifyPayload.Kind kind) {
        return switch (kind) {
            case SUCCESS -> UiTheme.ICON.CHECK;
            case WARNING -> UiTheme.ICON.TARGET;
            case ERROR -> UiTheme.ICON.CLOSE;
            case ROUTE -> UiTheme.ICON.FLAG;
            case TELEPORT -> UiTheme.ICON.MAP_PIN;
            case BOOKMARK -> UiTheme.ICON.BOOKMARK;
            case INFO -> UiTheme.ICON.COMPASS;
        };
    }

    private static List<FormattedCharSequence> clipLines(List<FormattedCharSequence> lines, int maxLines) {
        if (lines.size() <= maxLines) return lines;
        return lines.subList(0, maxLines);
    }

    private static int maxLineWidth(Font font, List<FormattedCharSequence> lines) {
        int max = 0;
        for (FormattedCharSequence seq : lines) {
            max = Math.max(max, font.width(seq));
        }
        return max;
    }
}
