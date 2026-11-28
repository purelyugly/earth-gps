package com.earthgps.client.ui;

import com.earthgps.client.ClientInspectState;
import com.earthgps.geo.DistanceCalculator;
import com.earthgps.i18n.LangBundle;
import com.earthgps.net.InspectResultPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.Locale;

final class InspectCardRenderer {
    static final int CARD_W = 236;
    private static final int PAD = 8;
    private static final int INNER_W = CARD_W - PAD * 2;
    private static final int IMG_H = 96;
    private static final int LINE_H = 10;

    static final class Layout {
        final int[] card = new int[4];
        final int[] close = new int[4];
        final int[] route = new int[4];
        final int[] bookmark = new int[4];
        final int[] wiki = new int[4];
        boolean hasRoute;
        boolean hasBookmark;
        boolean hasWiki;
        float maxScrollPx;

        void clear() {
            zero(card);
            zero(close);
            zero(route);
            zero(bookmark);
            zero(wiki);
            hasRoute = false;
            hasBookmark = false;
            hasWiki = false;
            maxScrollPx = 0.0f;
        }

        static void set(int[] r, int x, int y, int w, int h) {
            r[0] = x; r[1] = y; r[2] = w; r[3] = h;
        }

        static void zero(int[] r) {
            r[0] = r[1] = r[2] = r[3] = 0;
        }

        static boolean hit(int[] r, double mx, double my) {
            return r[2] > 0 && r[3] > 0 && mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
        }
    }

    private InspectCardRenderer() {}

    static boolean isSafeWikiUrl(String url) {
        try {
            java.net.URI uri = java.net.URI.create(url);
            return "https".equals(uri.getScheme()) && uri.getUserInfo() == null
                    && ("en.wikipedia.org".equals(uri.getHost()) || "ru.wikipedia.org".equals(uri.getHost()))
                    && uri.getPath().startsWith("/wiki/");
        } catch (IllegalArgumentException | NullPointerException error) {
            return false;
        }
    }

    static void renderCompactStatus(
            GuiGraphicsExtractor g, Font font, LangBundle bundle, Layout layout,
            int x, int anchorY, boolean alignBottom, float animAlpha, String lang, long nowNs,
            boolean cursorMode, double mx, double my,
            UiTheme.ICON icon, int accent, String message, boolean animateBar
    ) {
        layout.clear();
        int h = 52;
        int y = alignBottom ? (anchorY - h) : anchorY;
        float alpha = animAlpha * ClientUiConfig.hudOpacity();
        boolean shadow = UiDraw.hudTextShadow();
        Layout.set(layout.card, x, y, CARD_W, h);
        UiDraw.hudCard(g, x, y, CARD_W, h, animAlpha, accent, cursorMode ? UiTheme.accent() : UiTheme.borderOuter());
        drawClose(g, layout.close, x + CARD_W - 21, y + 5, animAlpha, alpha, cursorMode, mx, my);

        UiDraw.icon(g, icon, x + PAD + 2, y + 7, 12, UiAnim.scaleAlpha(accent, alpha));
        String clipped = font.plainSubstrByWidth(message, INNER_W - 40);
        g.text(font, clipped, x + PAD + 18, y + 9, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha), shadow);

        if (animateBar) {
            int barY = y + 26;
            g.fill(x + PAD, barY, x + CARD_W - PAD, barY + 2, UiAnim.scaleAlpha(UiTheme.borderSubtle(), alpha));
            double t = 0.5 - 0.5 * Math.cos((nowNs * 1.0e-9) * Math.PI * 1.5);
            int segW = 54;
            int segX = x + PAD + (int) Math.round((INNER_W - segW) * t);
            g.fill(segX, barY, segX + segW, barY + 2, UiAnim.scaleAlpha(UiTheme.accent(), alpha));
        }

        UiDraw.keyHint(g, font, x + PAD, y + h - 16, alpha, false,
                "I", bundle.format(lang, "earthgps.inspect.key_close"));
    }

    static void renderResult(
            GuiGraphicsExtractor g, Font font, LangBundle bundle, Layout layout,
            int x, int anchorY, int maxH, boolean alignBottom, float animAlpha, String lang, long nowNs,
            boolean cursorMode, double mx, double my, InspectResultPayload res
    ) {
        ClientWikiImageCache.Entry img = (res.hasWiki() && res.imageCredit().reusable() && !res.thumbnailUrl().isBlank())
                ? ClientWikiImageCache.getOrLoad(res.thumbnailUrl())
                : ClientWikiImageCache.Entry.EMPTY;
        boolean showImg = img.status() == ClientWikiImageCache.Status.LOADING
                || img.status() == ClientWikiImageCache.Status.READY;
        boolean hasAddr = !res.addressLine().isBlank();
        boolean showWikiSub = res.hasWiki() && !res.wikiTitle().isBlank()
                && !res.wikiTitle().equalsIgnoreCase(res.placeTitle());
        List<FormattedCharSequence> descLines = (res.hasWiki() && !res.wikiDescription().isBlank())
                ? font.split(Component.literal(res.wikiDescription()), INNER_W) : List.of();
        int descCount = Math.min(2, descLines.size());
        List<FormattedCharSequence> extractLines = (res.hasWiki() && !res.wikiExtract().isBlank())
                ? font.split(Component.literal(res.wikiExtract()), INNER_W - 6) : List.of();

        int fixedH = 26 + (hasAddr ? 11 : 0) + 12 + (showImg ? IMG_H + 6 : 0)
                + (showWikiSub ? 12 : 0) + (descCount > 0 ? descCount * LINE_H + 3 : 0)
                + 40;
        int extractFullH = extractLines.size() * LINE_H;
        int extractBoxH = extractLines.isEmpty() ? 0
                : Math.min(extractFullH, Math.min(106, Math.max(30, maxH - fixedH - 6)));
        int h = Math.min(maxH, fixedH + (extractBoxH > 0 ? extractBoxH + 6 : 0));
        int y = alignBottom ? (anchorY - h) : anchorY;
        float alpha = animAlpha * ClientUiConfig.hudOpacity();
        float bgAlpha = animAlpha * ClientUiConfig.hudBgOpacity();
        boolean shadow = UiDraw.hudTextShadow();

        Layout.set(layout.card, x, y, CARD_W, h);
        int accent = res.hasWiki() ? UiTheme.accent() : UiTheme.success();
        UiDraw.hudCard(g, x, y, CARD_W, h, animAlpha, accent,
                cursorMode ? UiTheme.borderHover() : UiTheme.borderOuter());

        int closeX = x + CARD_W - 21;
        drawClose(g, layout.close, closeX, y + 5, animAlpha, alpha, cursorMode, mx, my);

        String distStr = res.distanceMeters() >= 2.0 ? DistanceCalculator.formatLocalized(res.distanceMeters(), lang) : "";
        int distW = distStr.isEmpty() ? 0 : font.width(distStr) + 8;
        int titleMaxW = INNER_W - 40 - (distW > 0 ? distW + 4 : 0);
        UiDraw.icon(g, res.hasWiki() ? UiTheme.ICON.BOOK : UiTheme.ICON.MAP_PIN,
                x + PAD + 1, y + 6, 12, UiAnim.scaleAlpha(accent, alpha));
        g.text(font, font.plainSubstrByWidth(res.placeTitle(), Math.max(40, titleMaxW)),
                x + PAD + 17, y + 8, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha), shadow);

        if (distW > 0) {
            int dx = closeX - distW - 4;
            int chipBg = (ClientUiConfig.hudShowBackground() && bgAlpha > 0.01f)
                    ? UiAnim.scaleAlpha(UiTheme.bgChip(), bgAlpha) : 0;
            int chipBorder = ClientUiConfig.hudShowBorder()
                    ? UiAnim.scaleAlpha(UiTheme.borderSubtle(), alpha) : 0;
            UiDraw.cutPanel(g, dx, y + 6, distW, 14, chipBg, chipBorder);
            g.text(font, distStr, dx + 4, y + 9, UiAnim.scaleAlpha(UiTheme.textMuted(), alpha), shadow);
        }

        int cy = y + 25;
        if (hasAddr) {
            g.text(font, font.plainSubstrByWidth(res.addressLine(), INNER_W),
                    x + PAD, cy, UiAnim.scaleAlpha(UiTheme.textMuted(), alpha), shadow);
            cy += 11;
        }
        String coords = String.format(Locale.US, "%.5f, %.5f", res.lat(), res.lon());
        g.text(font, coords, x + PAD, cy, UiAnim.scaleAlpha(UiTheme.textDim(), alpha), shadow);
        cy += 12;

        if (showImg) {
            renderThumbnail(g, x + PAD, cy, INNER_W, IMG_H, img, alpha, nowNs);
            cy += IMG_H + 6;
        }

        if (showWikiSub) {
            g.text(font, font.plainSubstrByWidth(res.wikiTitle(), INNER_W),
                    x + PAD, cy, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha), shadow);
            cy += 12;
        }
        for (int i = 0; i < descCount; i++) {
            g.text(font, descLines.get(i), x + PAD, cy, UiAnim.scaleAlpha(UiTheme.accent(), alpha), shadow);
            cy += LINE_H;
        }
        if (descCount > 0) cy += 3;

        layout.maxScrollPx = Math.max(0.0f, extractFullH - extractBoxH);
        if (extractBoxH > 0) {
            renderExtract(g, font, x + PAD, cy, extractBoxH, extractFullH, layout.maxScrollPx, extractLines, alpha, shadow);
        }

        int footerY = y + h - 24;
        if (res.hasWiki()) {
            g.text(font, bundle.format(lang, "earthgps.sources.short_notice"), x + PAD, footerY - 14,
                    UiAnim.scaleAlpha(UiTheme.textDim(), alpha), false);
        }
        if (ClientUiConfig.hudShowBorder()) {
            g.horizontalLine(x + 8, x + CARD_W - 9, footerY - 3, UiAnim.scaleAlpha(UiTheme.borderSubtle(), alpha));
        }

        int hintY = footerY + 2;
        int hx = x + PAD;
        if (cursorMode) {
            if (layout.maxScrollPx > 1.0f) {
                int capW = 15;
                int capH = 13;
                UiDraw.cutPanel(g, hx, hintY, capW, capH,
                        UiAnim.scaleAlpha(UiTheme.withAlpha(UiTheme.accent(), 0x2A), alpha),
                        UiAnim.scaleAlpha(UiTheme.accent(), alpha));
                UiDraw.mouseScrollIcon(g, hx + 4, hintY + 2,
                        UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha),
                        UiAnim.scaleAlpha(UiTheme.accent(), alpha));
                hx += capW + 8;
            }
            UiDraw.keyHint(g, font, hx, hintY, alpha, false,
                    "I", bundle.format(lang, "earthgps.inspect.key_close"));
        } else {
            hx += UiDraw.keyHint(g, font, hx, hintY, alpha, false,
                    "Alt", bundle.format(lang, "earthgps.inspect.key_cursor")) + 8;
            UiDraw.keyHint(g, font, hx, hintY, alpha, false,
                    "I", bundle.format(lang, "earthgps.inspect.key_close"));
        }

        String hoveredTip = renderMiniButtons(g, layout, x + CARD_W - PAD, footerY, animAlpha, alpha, lang, bundle, cursorMode, mx, my, res);
        if (cursorMode && hoveredTip == null && Layout.hit(layout.close, mx, my)) {
            hoveredTip = bundle.format(lang, "earthgps.inspect.key_close");
        }
        if (cursorMode && hoveredTip != null && !hoveredTip.isEmpty()) {
            renderMiniTooltip(g, font, hoveredTip, (int) mx, (int) my, alpha);
        }
    }

    private static void renderExtract(
            GuiGraphicsExtractor g, Font font, int x, int y, int boxH, int fullH, float maxScroll,
            List<FormattedCharSequence> lines, float alpha, boolean shadow
    ) {
        float scroll = Math.clamp(ClientInspectState.scrollPx(), 0.0f, maxScroll);
        g.enableScissor(x, y, x + INNER_W, y + boxH);
        int ty = y - Math.round(scroll);
        int col = UiAnim.scaleAlpha(UiTheme.textMuted(), alpha);
        for (FormattedCharSequence line : lines) {
            if (ty + LINE_H >= y && ty <= y + boxH) {
                g.text(font, line, x, ty, col, shadow);
            }
            ty += LINE_H;
        }
        g.disableScissor();

        if (maxScroll > 1.0f) {
            int trackX = x + INNER_W - 2;
            g.fill(trackX, y, trackX + 2, y + boxH, UiAnim.scaleAlpha(UiTheme.borderSubtle(), alpha));
            int thumbH = Math.max(14, (int) (boxH * (boxH / (float) fullH)));
            int thumbY = y + (int) ((boxH - thumbH) * (scroll / maxScroll));
            g.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, UiAnim.scaleAlpha(UiTheme.accent(), alpha));
        }
    }

    private static void renderThumbnail(
            GuiGraphicsExtractor g, int x, int y, int w, int h, ClientWikiImageCache.Entry img, float alpha, long nowNs
    ) {
        UiDraw.cutPanel(g, x, y, w, h,
                UiAnim.scaleAlpha(UiTheme.bgSection(), alpha),
                UiAnim.scaleAlpha(UiTheme.borderSubtle(), alpha));
        if (img.status() == ClientWikiImageCache.Status.READY && img.textureId() != null) {
            int ix = x + 1, iy = y + 1, iw = w - 2, ih = h - 2;
            double imgAspect = (double) img.width() / img.height();
            double boxAspect = (double) iw / ih;
            float u = 0.0f, v = 0.0f;
            int rw = img.width(), rh = img.height();
            if (imgAspect > boxAspect) {
                rw = Math.max(1, (int) Math.round(img.height() * boxAspect));
                u = (img.width() - rw) * 0.5f;
            } else {
                rh = Math.max(1, (int) Math.round(img.width() / boxAspect));
                v = (img.height() - rh) * 0.5f;
            }
            g.blit(RenderPipelines.GUI_TEXTURED, img.textureId(), ix, iy, u, v, iw, ih,
                    rw, rh, img.width(), img.height(), UiAnim.scaleAlpha(0xFFFFFFFF, alpha));
        } else {
            double t = 0.5 - 0.5 * Math.cos((nowNs * 1.0e-9) * Math.PI * 1.5);
            int segW = 46;
            int segX = x + 8 + (int) Math.round((w - 16 - segW) * t);
            g.fill(segX, y + h / 2, segX + segW, y + h / 2 + 2, UiAnim.scaleAlpha(UiTheme.borderOuter(), alpha));
        }
    }

    private static String renderMiniButtons(
            GuiGraphicsExtractor g, Layout layout, int rightEdge, int y, float animAlpha, float alpha,
            String lang, LangBundle bundle, boolean cursorMode, double mx, double my, InspectResultPayload res
    ) {
        boolean wiki = res.hasWiki();
        layout.hasRoute = true;
        layout.hasBookmark = true;
        layout.hasWiki = wiki;

        int size = 18;
        int gap = 4;
        int curRight = rightEdge;
        if (wiki) {
            curRight -= size;
            Layout.set(layout.wiki, curRight, y, size, size);
            curRight -= gap;
        } else {
            Layout.zero(layout.wiki);
        }
        curRight -= size;
        Layout.set(layout.bookmark, curRight, y, size, size);
        curRight -= gap + size;
        Layout.set(layout.route, curRight, y, size, size);

        String hoveredTip = null;
        boolean routed = ClientInspectState.isRouteStarted();
        if (drawIconBtn(g, layout.route, animAlpha, alpha, cursorMode, mx, my,
                routed ? UiTheme.ICON.CHECK : UiTheme.ICON.FLAG,
                routed ? UiTheme.success() : UiTheme.accent())) {
            hoveredTip = bundle.format(lang, routed ? "earthgps.inspect.btn_routed" : "earthgps.inspect.btn_route");
        }

        boolean saved = ClientInspectState.isBookmarked();
        if (drawIconBtn(g, layout.bookmark, animAlpha, alpha, cursorMode, mx, my,
                saved ? UiTheme.ICON.CHECK : UiTheme.ICON.BOOKMARK,
                saved ? UiTheme.success() : UiTheme.textMuted())) {
            hoveredTip = bundle.format(lang, saved ? "earthgps.inspect.btn_saved" : "earthgps.inspect.btn_bookmark");
        }

        if (wiki && drawIconBtn(g, layout.wiki, animAlpha, alpha, cursorMode, mx, my,
                UiTheme.ICON.BOOK, UiTheme.textMuted())) {
            hoveredTip = bundle.format(lang, "earthgps.sources.title");
        }
        return hoveredTip;
    }

    private static boolean drawIconBtn(
            GuiGraphicsExtractor g, int[] r, float animAlpha, float alpha, boolean cursorMode, double mx, double my,
            UiTheme.ICON icon, int iconColor
    ) {
        boolean hov = cursorMode && Layout.hit(r, mx, my);
        boolean pressed = hov && UiCursor.isLeftMouseDown();
        boolean showBg = ClientUiConfig.hudShowBackground();
        boolean showBorder = ClientUiConfig.hudShowBorder();
        float bgAlpha = animAlpha * ClientUiConfig.hudBgOpacity();
        int bg = 0;
        if (pressed || hov || (showBg && bgAlpha > 0.01f)) {
            float a = (pressed || hov) ? alpha : bgAlpha;
            int rawBg = pressed ? UiColors.mix(UiTheme.bgInput(), iconColor, 0.22f)
                    : hov ? UiTheme.bgButtonHover() : UiTheme.bgButton();
            bg = UiAnim.scaleAlpha(rawBg, a);
        }
        int border = (hov || showBorder)
                ? UiAnim.scaleAlpha(hov ? UiTheme.borderHover() : UiTheme.borderSubtle(), alpha)
                : 0;
        UiDraw.cutPanel(g, r[0], r[1], r[2], r[3], bg, border);
        if (hov) {
            UiCursor.requestPointer();
        }
        UiDraw.icon(g, icon, r[0] + (r[2] - 12) / 2, r[1] + (r[3] - 12) / 2, 12,
                UiAnim.scaleAlpha(hov ? UiTheme.textPrimary() : iconColor, alpha));
        return hov;
    }

    private static void renderMiniTooltip(GuiGraphicsExtractor g, Font font, String text, int mx, int my, float alpha) {
        int tw = font.width(text) + 10;
        int th = 16;
        int tx = Math.clamp(mx - tw / 2, 4, g.guiWidth() - tw - 4);
        int ty = Math.max(4, my - th - 6);
        UiDraw.cutPanel(g, tx, ty, tw, th,
                UiAnim.scaleAlpha(UiTheme.withAlpha(UiTheme.bgWindow(), 0xF0), alpha),
                UiAnim.scaleAlpha(UiTheme.borderOuter(), alpha));
        g.text(font, text, tx + 5, ty + 4, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha), false);
    }

    private static void drawClose(GuiGraphicsExtractor g, int[] rect, int x, int y, float animAlpha, float alpha,
                                  boolean cursorMode, double mx, double my) {
        Layout.set(rect, x, y, 16, 16);
        boolean hov = cursorMode && Layout.hit(rect, mx, my);
        boolean pressed = hov && UiCursor.isLeftMouseDown();
        float bgAlpha = animAlpha * ClientUiConfig.hudBgOpacity();
        int bg = 0;
        if (pressed || hov || (ClientUiConfig.hudShowBackground() && bgAlpha > 0.01f)) {
            float a = (pressed || hov) ? alpha : bgAlpha;
            int rawBg = pressed ? UiTheme.bgInput() : hov ? UiTheme.bgButtonHover() : UiTheme.bgChip();
            bg = UiAnim.scaleAlpha(rawBg, a);
        }
        int border = (hov || ClientUiConfig.hudShowBorder())
                ? UiAnim.scaleAlpha(hov ? UiTheme.borderHover() : UiTheme.borderSubtle(), alpha)
                : 0;
        UiDraw.cutPanel(g, x, y, 16, 16, bg, border);
        if (hov) {
            UiCursor.requestPointer();
        }
        UiDraw.icon(g, UiTheme.ICON.CLOSE, x + 2, y + 2, 12,
                UiAnim.scaleAlpha(hov ? UiTheme.textPrimary() : UiTheme.textDim(), alpha));
    }
}
