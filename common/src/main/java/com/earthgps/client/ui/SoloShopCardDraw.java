package com.earthgps.client.ui;

import com.earthgps.net.SoloShopPayloads.ShopItem;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Drawing primitives for the Master-Detail SoloShopScreen:
 * selectable left-rail catalog rows (no prices on rail, check icon when owned),
 * detail container frame, full-height accent chips, structured telemetry rows,
 * miniature regional license plates, and UTC meridian ruler graphic.
 */
final class SoloShopCardDraw {
    static final int ACCENT_EXPAND = 0xFFA28BFF;
    static final int ACCENT_CLIMATE = 0xFF56D6C4;
    static final int ACCENT_ROADS = 0xFFF4CC77;
    static final int ACCENT_TIMEZONE = 0xFF63C5FF;

    private SoloShopCardDraw() {}

    static void drawDetailContainer(
            GuiGraphicsExtractor g, Font font,
            int x, int y, int w, int h,
            int accent, UiTheme.ICON icon, String title, String badgeText,
            boolean owned
    ) {
        int bg = owned ? UiAnim.lerpArgb(UiTheme.bgSection(), accent, 0.06f) : UiTheme.bgSection();
        int border = owned ? UiAnim.scaleAlpha(accent, 0.58f) : UiTheme.borderOuter();
        UiDraw.cutPanel(g, x, y, w, h, bg, border);
        if (owned) {
            UiDraw.cornerTicks(g, x, y, w, h, 4, UiAnim.scaleAlpha(accent, 0.85f));
        }

        UiDraw.icon(g, icon, x + 10, y + 9, 13, accent);
        int badgeW = font.width(badgeText) + 12;
        int maxTitleW = Math.max(40, w - 40 - badgeW);
        String clippedTitle = font.plainSubstrByWidth(title, maxTitleW);
        g.text(font, clippedTitle, x + 28, y + 12, UiTheme.textPrimary(), false);

        int bx = x + w - 10 - badgeW;
        int by = y + 9;
        int badgeBg = owned ? UiAnim.scaleAlpha(UiTheme.success(), 0.22f) : UiTheme.bgInput();
        int badgeRim = owned ? UiAnim.scaleAlpha(UiTheme.success(), 0.75f) : UiAnim.scaleAlpha(accent, 0.55f);
        int badgeFg = owned ? UiTheme.success() : accent;
        UiDraw.cutPanel(g, bx, by, badgeW, 13, badgeBg, badgeRim);
        g.text(font, badgeText, bx + 6, by + 3, badgeFg, false);

        g.horizontalLine(x + 10, x + w - 11, y + 29, UiAnim.scaleAlpha(UiTheme.borderSubtle(), 0.85f));
    }

    static void drawNavRow(
            GuiGraphicsExtractor g, Font font,
            int x, int y, int w, int h,
            int accent, UiTheme.ICON icon, String label,
            boolean selected, boolean owned, boolean hovered
    ) {
        int bg = selected
                ? UiAnim.lerpArgb(UiTheme.bgButtonHover(), accent, 0.14f)
                : (hovered ? UiTheme.bgButtonHover() : UiTheme.bgSection());
        int rim = selected
                ? UiAnim.scaleAlpha(accent, 0.85f)
                : (hovered ? UiTheme.borderHover() : UiTheme.borderSubtle());
        UiDraw.cutPanel(g, x, y, w, h, bg, rim);
        if (selected) {
            UiDraw.leftAccentBar(g, x, y, h, accent);
        }

        int iconX = x + (selected ? 8 : 7);
        int iconY = y + (h - 11) / 2;
        UiDraw.icon(g, icon, iconX, iconY, 11, (selected || owned) ? accent : UiTheme.textMuted());

        int rightReserve = 6;
        if (owned) {
            int badgeSize = 14;
            int badgeX = x + w - 6 - badgeSize;
            int badgeY = y + (h - badgeSize) / 2;
            UiDraw.cutPanel(g, badgeX, badgeY, badgeSize, badgeSize,
                    UiAnim.scaleAlpha(UiTheme.success(), 0.20f),
                    UiAnim.scaleAlpha(UiTheme.success(), 0.72f));
            UiDraw.icon(g, UiTheme.ICON.CHECK, badgeX + 2, badgeY + 2, 10, UiTheme.success());
            rightReserve = badgeSize + 10;
        }

        int textX = iconX + 15;
        int maxTextW = Math.max(20, (x + w - rightReserve) - textX);
        String clipped = font.plainSubstrByWidth(label, maxTextW);
        int textCol = selected ? UiTheme.textPrimary() : (hovered ? UiTheme.textPrimary() : UiTheme.textMuted());
        g.text(font, clipped, textX, y + (h - 7) / 2, textCol, false);
    }

    static int drawChip(GuiGraphicsExtractor g, Font font, int x, int y, int accent, String label) {
        int h = 15;
        int cw = font.width(label) + 12;
        UiDraw.cutPanel(g, x, y, cw, h, UiTheme.bgInput(), UiTheme.borderSubtle());
        UiDraw.leftAccentBar(g, x, y, h, accent);
        g.text(font, label, x + 7, y + 4, UiTheme.textPrimary(), false);
        return cw;
    }

    static void drawDataRow(
            GuiGraphicsExtractor g, Font font,
            int x, int y, int w, int accent,
            String keyLabel, String valueLabel
    ) {
        int h = 18;
        UiDraw.cutPanel(g, x, y, w, h, UiTheme.bgInput(), UiTheme.borderSubtle());
        UiDraw.leftAccentBar(g, x, y, h, accent);
        g.text(font, keyLabel, x + 8, y + 5, UiTheme.textMuted(), false);
        int maxValW = Math.max(30, w - font.width(keyLabel) - 20);
        String clippedVal = font.plainSubstrByWidth(valueLabel, maxValW);
        int vx = x + w - 8 - font.width(clippedVal);
        g.text(font, clippedVal, vx, y + 5, UiTheme.textPrimary(), false);
    }

    static void drawMiniPlate(GuiGraphicsExtractor g, int x, int y, String styleId) {
        int w = 26;
        int h = 12;
        String style = styleId == null ? "white_std" : styleId;
        int bodyBg;
        int border = 0xFF2B2F36;
        switch (style) {
            case "yellow_solid", "yellow_eu" -> bodyBg = 0xFFF0C43E;
            case "dark_plate" -> bodyBg = 0xFF1F2329;
            default -> bodyBg = 0xFFF2F3F5;
        }
        g.fill(x, y, x + w, y + h, border);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bodyBg);

        switch (style) {
            case "eu_blue", "yellow_eu" -> g.fill(x + 1, y + 1, x + 6, y + h - 1, 0xFF1D4ED8);
            case "uk_split" -> {
                g.fill(x + 1, y + 1, x + 5, y + h - 1, 0xFF1D4ED8);
                g.fill(x + w / 2, y + 1, x + w - 1, y + h - 1, 0xFFF0C43E);
            }
            case "mercosur" -> g.fill(x + 1, y + 1, x + w - 1, y + 3, 0xFF1D4ED8);
            case "cis_white" -> {
                g.fill(x + w - 7, y + 1, x + w - 6, y + h - 1, 0xFF3A404B);
                g.fill(x + w - 5, y + 7, x + w - 2, y + 10, 0xFFDC2626);
            }
            case "jp_kr_short" -> g.fill(x + 5, y + 2, x + 11, y + 4, 0xFF16A34A);
            case "us_short" -> g.fill(x + 3, y + 2, x + w - 3, y + 4, 0xFF2563EB);
            case "dark_plate" -> g.fill(x + 4, y + 5, x + w - 4, y + 7, 0xFFCBD5E1);
            default -> {}
        }

        if (!"dark_plate".equals(style)) {
            int textCol = 0xFF1E293B;
            int sx = ("eu_blue".equals(style) || "yellow_eu".equals(style)) ? x + 8 : x + 4;
            g.fill(sx, y + 6, sx + 4, y + 7, textCol);
            g.fill(sx + 6, y + 6, sx + 10, y + 7, textCol);
            g.fill(sx + 12, y + 6, sx + 16, y + 7, textCol);
        }
    }

    static void drawTimeZoneRuler(GuiGraphicsExtractor g, int x, int y, int w, int utcOffsetSeconds, int accent) {
        int h = 16;
        UiDraw.cutPanel(g, x, y, w, h, UiTheme.bgInput(), UiTheme.borderSubtle());
        int innerX = x + 8;
        int innerW = Math.max(24, w - 16);
        int midY = y + 8;
        g.horizontalLine(innerX, innerX + innerW, midY, UiTheme.borderOuter());

        for (int hr = -12; hr <= 12; hr += 3) {
            int tx = innerX + Math.round(((hr + 12) / 24.0f) * innerW);
            int th = (hr == 0) ? 5 : 2;
            g.verticalLine(tx, midY - th, midY + th, hr == 0 ? UiTheme.textMuted() : UiTheme.textDim());
        }

        float hours = Math.clamp(utcOffsetSeconds / 3600.0f, -12.0f, 14.0f);
        float norm = Math.clamp((hours + 12.0f) / 26.0f, 0.0f, 1.0f);
        int markerX = innerX + Math.round(norm * innerW);
        g.fill(markerX - 2, y + 2, markerX + 3, y + h - 2, accent);
        g.fill(markerX - 1, y + 3, markerX + 2, y + h - 3, 0xFFFFFFFF);
    }

    static int accentFor(ShopItem item) {
        return switch (item) {
            case CLIMATE -> ACCENT_CLIMATE;
            case ROADS -> ACCENT_ROADS;
            case TIMEZONE -> ACCENT_TIMEZONE;
        };
    }
}
