package com.earthgps.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;

public final class UiDraw {
    private UiDraw() {}

    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, int bg, int border) {
        g.fill(x, y, x + w, y + h, bg);
        g.outline(x, y, w, h, border);
    }

    public static void cutPanel(GuiGraphicsExtractor g, int x, int y, int w, int h, int bg, int border) {
        if (w <= 0 || h <= 0) return;
        if ((bg >>> 24) != 0) {
            if (w <= 4 || h <= 4) {
                g.fill(x, y, x + w, y + h, bg);
            } else {
                g.fill(x + 2, y, x + w - 2, y + 1, bg);
                g.fill(x + 1, y + 1, x + w - 1, y + 2, bg);
                g.fill(x, y + 2, x + w, y + h - 2, bg);
                g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, bg);
                g.fill(x + 2, y + h - 1, x + w - 2, y + h, bg);
            }
        }
        if (border == 0 || w < 4 || h < 4) return;
        g.horizontalLine(x + 2, x + w - 3, y, border);
        g.horizontalLine(x + 2, x + w - 3, y + h - 1, border);
        g.verticalLine(x, y + 1, y + h - 2, border);
        g.verticalLine(x + w - 1, y + 1, y + h - 2, border);
        g.fill(x + 1, y + 1, x + 2, y + 2, border);
        g.fill(x + w - 2, y + 1, x + w - 1, y + 2, border);
        g.fill(x + 1, y + h - 2, x + 2, y + h - 1, border);
        g.fill(x + w - 2, y + h - 2, x + w - 1, y + h - 1, border);
    }

    public static void cutRect1(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        if (w <= 0 || h <= 0 || (color >>> 24) == 0) return;
        if (w <= 2 || h <= 2) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        g.fill(x + 1, y, x + w - 1, y + 1, color);
        g.fill(x, y + 1, x + w, y + h - 1, color);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, color);
    }

    public static void cutFill(GuiGraphicsExtractor g, int x, int y, int w, int h, int fillW, int fillBg, int edgeColor) {
        int innerW = Math.max(0, w - 2);
        int clamped = Math.clamp(fillW, 0, innerW);
        if (clamped <= 0 || h <= 2) return;
        int endX = x + 1 + clamped;
        if ((fillBg >>> 24) != 0) {
            int r1End = Math.min(endX, x + w - 2);
            if (r1End > x + 2) {
                g.fill(x + 2, y + 1, r1End, y + 2, fillBg);
            }
            int rmEnd = Math.min(endX, x + w - 1);
            if (rmEnd > x + 1 && h > 4) {
                g.fill(x + 1, y + 2, rmEnd, y + h - 2, fillBg);
            }
            int r2End = Math.min(endX, x + w - 2);
            if (r2End > x + 2 && h > 3) {
                g.fill(x + 2, y + h - 2, r2End, y + h - 1, fillBg);
            }
        }
        if (edgeColor != 0 && clamped < innerW) {
            int leftCol = Math.max(x + 1, endX - (clamped >= 2 ? 2 : 1));
            for (int cx = leftCol; cx < endX; cx++) {
                boolean endCap = cx <= x + 1 || cx >= x + w - 2;
                int top = endCap ? y + 2 : y + 1;
                int bot = endCap ? y + h - 2 : y + h - 1;
                if (bot > top) {
                    g.fill(cx, top, cx + 1, bot, edgeColor);
                }
            }
        }
    }

    public static void sectionPanel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        if (ClientUiConfig.menuShowBorder()) {
            g.horizontalLine(x, x + w - 1, y, UiTheme.borderSubtle());
        }
    }

    public static void window(GuiGraphicsExtractor g, int x, int y, int w, int h, int headerH) {
        float alpha = ClientUiConfig.menuOpacity();
        int bg = ClientUiConfig.menuShowBackground() ? UiAnim.scaleAlpha(UiTheme.bgWindow(), alpha) : 0;
        int border = ClientUiConfig.menuShowBorder() ? UiTheme.borderOuter() : 0;
        cutPanel(g, x, y, w, h, bg, border);
        if (ClientUiConfig.menuShowBackground() && w > 4 && headerH > 2) {
            int hdr = UiAnim.scaleAlpha(UiTheme.bgHeader(), alpha);
            g.fill(x + 2, y + 1, x + w - 2, y + 2, hdr);
            g.fill(x + 1, y + 2, x + w - 1, y + headerH, hdr);
            drawCartographicBackdrop(g, x + 2, y + headerH + 1, w - 4, h - headerH - 3, alpha);
        }
        if (ClientUiConfig.menuShowBorder()) {
            g.horizontalLine(x + 1, x + w - 2, y + headerH, UiTheme.borderSubtle());
            if (w > 24 && h > headerH + 8) {
                int tickCol = UiAnim.scaleAlpha(UiTheme.textPrimary(), 0.08f * alpha);
                for (int tx = x + 18; tx < x + w - 14; tx += 18) {
                    g.fill(tx, y + headerH + 1, tx + 1, y + headerH + 3, tickCol);
                }
            }
        }
    }

    public static void drawCartographicBackdrop(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
        if (w < 48 || h < 48 || alpha < 0.15f) return;
        int gridStep = 36;
        int lineCol = UiAnim.scaleAlpha(UiTheme.textPrimary(), 0.036f * alpha);
        int crossCol = UiAnim.scaleAlpha(UiTheme.textPrimary(), 0.085f * alpha);
        int firstX = x + ((w % gridStep) / 2);
        if (firstX <= x + 6) firstX += gridStep;
        int firstY = y + ((h % gridStep) / 2);
        if (firstY <= y + 6) firstY += gridStep;

        for (int gx = firstX; gx < x + w - 4; gx += gridStep) {
            g.verticalLine(gx, y, y + h - 1, lineCol);
        }
        for (int gy = firstY; gy < y + h - 4; gy += gridStep) {
            g.horizontalLine(x, x + w - 1, gy, lineCol);
        }
        for (int gx = firstX; gx < x + w - 4; gx += gridStep) {
            for (int gy = firstY; gy < y + h - 4; gy += gridStep) {
                g.horizontalLine(gx - 2, gx + 2, gy, crossCol);
                g.verticalLine(gx, gy - 2, gy + 2, crossCol);
            }
        }
    }

    public static void cornerTicks(GuiGraphicsExtractor g, int x, int y, int w, int h, int len, int color) {
        if (w < len * 2 + 4 || h < len * 2 + 4 || (color >>> 24) == 0) return;
        int r = x + w - 1;
        int b = y + h - 1;
        // Trace the exact 1px-chamfered rounded corners of cutPanel
        g.horizontalLine(x + 2, x + len, y, color);
        g.fill(x + 1, y + 1, x + 2, y + 2, color);
        g.verticalLine(x, y + 1, y + len, color);

        g.horizontalLine(r - len, r - 2, y, color);
        g.fill(r - 1, y + 1, r, y + 2, color);
        g.verticalLine(r, y + 1, y + len, color);

        g.horizontalLine(x + 2, x + len, b, color);
        g.fill(x + 1, b - 1, x + 2, b, color);
        g.verticalLine(x, b - len, b - 1, color);

        g.horizontalLine(r - len, r - 2, b, color);
        g.fill(r - 1, b - 1, r, b, color);
        g.verticalLine(r, b - len, b - 1, color);
    }

    /** Edge-to-edge chamfered progress wash + bottom hairline inside any cutPanel or FlatButton. */
    public static void progressOverlay(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                       int accent, float alpha, float progress) {
        if ((progress < 0.0f && progress > -1.5f) || w <= 6 || h <= 4 || alpha <= 0.01f) return;
        int innerW = w - 2;
        if (progress >= 0.0f) {
            int fillW = Math.clamp(Math.round(innerW * progress), 0, innerW);
            if (fillW <= 0) return;
            cutFill(g, x, y, w, h, fillW, UiAnim.scaleAlpha(accent, 0.16f * alpha), 0);
            int lineEnd = Math.min(x + 1 + fillW, x + w - 2);
            if (lineEnd > x + 2) {
                g.fill(x + 2, y + h - 2, lineEnd, y + h - 1, UiAnim.scaleAlpha(accent, 0.88f * alpha));
            }
            int topEnd = Math.min(x + 1 + fillW, x + w - 1);
            if (topEnd > x + 1 && h > 5) {
                g.fill(x + 1, y + h - 3, topEnd, y + h - 2, UiAnim.scaleAlpha(accent, 0.36f * alpha));
            }
        } else {
            double osc = 0.5 - 0.5 * Math.cos((System.nanoTime() * 1.0e-9) * Math.PI * 1.5);
            int segW = Math.max(18, innerW / 4);
            int sx = x + 2 + (int) Math.round((Math.max(0, innerW - 2 - segW)) * osc);
            int ex = Math.min(x + w - 2, sx + segW);
            if (ex > sx) {
                g.fill(sx, y + h - 2, ex, y + h - 1, UiAnim.scaleAlpha(accent, 0.85f * alpha));
                if (h > 5) {
                    g.fill(sx, y + h - 3, ex, y + h - 2, UiAnim.scaleAlpha(accent, 0.30f * alpha));
                }
            }
        }
    }

    /** Unified cartographic HUD toast/pill: dark glass + neutral border + chamfered accent corners + optional progress. */
    public static void hudPill(GuiGraphicsExtractor g, int x, int y, int w, int h,
                               int accent, float alpha, float progress) {
        if (w <= 0 || h <= 0 || alpha <= 0.01f) return;
        int bg = UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.90f * alpha);
        int border = UiAnim.scaleAlpha(UiTheme.borderOuter(), 0.92f * alpha);
        cutPanel(g, x, y, w, h, bg, border);
        progressOverlay(g, x, y, w, h, accent, alpha, progress);
        cornerTicks(g, x, y, w, h, 4, UiAnim.scaleAlpha(accent, 0.85f * alpha));
    }

    private static final String[] COMPASS_LABELS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

    public static void compassStrip(GuiGraphicsExtractor g, Font font, int x, int y, int w,
                                    float headingDeg, float alpha) {
        if (w < 44 || alpha <= 0.02f) return;
        float h = ((headingDeg % 360.0f) + 360.0f) % 360.0f;
        float pxPerDeg = 1.45f;
        int centerX = x + w / 2;
        int tickCol = UiAnim.scaleAlpha(UiTheme.textDim(), 0.65f * alpha);
        int majorCol = UiAnim.scaleAlpha(UiTheme.textMuted(), 0.85f * alpha);
        int northCol = UiAnim.scaleAlpha(UiTheme.accent(), 0.95f * alpha);
        int interCol = UiAnim.scaleAlpha(UiTheme.textDim(), 0.85f * alpha);

        g.enableScissor(x, y, x + w, y + 12);
        int startStep = Math.floorDiv((int) Math.floor(h - (w / (2.0f * pxPerDeg))) - 15, 15);
        int endStep = Math.floorDiv((int) Math.ceil(h + (w / (2.0f * pxPerDeg))) + 15, 15);
        for (int step = startStep; step <= endStep; step++) {
            float deg = step * 15.0f;
            int sx = centerX + Math.round((deg - h) * pxPerDeg);
            if (sx < x - 12 || sx > x + w + 12) continue;
            int norm = Math.floorMod(step, 24);
            if (norm % 3 == 0) {
                String lbl = COMPASS_LABELS[norm / 3];
                boolean north = norm == 0;
                boolean cardinal = norm % 6 == 0;
                int lw = font.width(lbl);
                int col = north ? northCol : (cardinal ? majorCol : interCol);
                g.text(font, lbl, sx - lw / 2, y + 2, col, false);
            } else {
                g.fill(sx, y + 6, sx + 1, y + 8, tickCol);
            }
        }
        g.fill(centerX, y, centerX + 1, y + 2, northCol);
        g.disableScissor();
    }

    public static boolean menuTextShadow() {
        return !ClientUiConfig.menuShowBackground() || ClientUiConfig.menuOpacity() < 0.65f;
    }

    public static void hudCard(GuiGraphicsExtractor g, int x, int y, int w, int h,
                               float animAlpha, int accent, int borderColor) {
        boolean showBg = ClientUiConfig.hudShowBackground();
        boolean showBorder = ClientUiConfig.hudShowBorder();
        float bgAlpha = animAlpha * ClientUiConfig.hudBgOpacity();
        float borderAlpha = animAlpha * ClientUiConfig.hudOpacity();
        int bg = (showBg && bgAlpha > 0.01f) ? UiAnim.scaleAlpha(UiTheme.bgWindow(), bgAlpha) : 0;
        int border = showBorder ? UiAnim.scaleAlpha(borderColor, borderAlpha) : 0;
        cutPanel(g, x, y, w, h, bg, border);
        if (showBg && bgAlpha > 0.01f && w > 5 && h > 4) {
            g.fill(x + 3, y + 1, x + w - 2, y + 2, UiAnim.scaleAlpha(UiTheme.highlightTop(), bgAlpha));
        }
        if (showBorder && h > 4) {
            cornerTicks(g, x, y, w, h, 4, UiAnim.scaleAlpha(accent, borderAlpha * 0.85f));
        }
    }

    public static void leftAccentBar(GuiGraphicsExtractor g, int x, int y, int h, int color) {
        if (h <= 4 || (color >>> 24) == 0) return;
        g.fill(x + 2, y + 1, x + 3, y + 2, color);
        g.fill(x + 1, y + 2, x + 3, y + h - 2, color);
        g.fill(x + 2, y + h - 2, x + 3, y + h - 1, color);
    }

    public static boolean hudTextShadow() {
        return !ClientUiConfig.hudShowBackground() || ClientUiConfig.hudBgOpacity() < 0.45f;
    }

    public static void raisedPanel(GuiGraphicsExtractor g, int x, int y, int w, int h, int bg, int border) {
        raisedPanel(g, x, y, w, h, bg, border, 1.0f);
    }

    public static void raisedPanel(GuiGraphicsExtractor g, int x, int y, int w, int h, int bg, int border, float alpha) {
        panel(g, x, y, w, h, bg, border);
        if (w > 2 && h > 4) {
            g.fill(x + 1, y + 1, x + w - 1, y + 2, UiAnim.scaleAlpha(UiTheme.highlightTop(), alpha));
            g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, UiAnim.scaleAlpha(UiTheme.shadowInset(), alpha));
        }
    }

    public static void dividerH(GuiGraphicsExtractor g, int x, int y, int w) {
        g.horizontalLine(x, x + w - 1, y, UiTheme.borderSubtle());
    }

    public static void scrollbar(GuiGraphicsExtractor g, int x, int y, int h, float scroll, int maxScroll, int viewportH) {
        if (maxScroll <= 0 || h <= 0) return;
        int thumbH = Math.max(18, Math.round(h * ((float) viewportH / (viewportH + maxScroll))));
        int thumbY = y + Math.round((h - thumbH) * (scroll / maxScroll));
        g.fill(x, y, x + 2, y + h, UiTheme.borderSubtle());
        g.fill(x, thumbY, x + 2, thumbY + thumbH, UiTheme.borderHover());
    }

    public static int keycap(GuiGraphicsExtractor g, Font font, String keyLabel, int x, int y, float alpha, boolean highlighted) {
        int textW = font.width(keyLabel);
        int w = Math.max(15, textW + 12);
        int h = 13;
        int bg = highlighted ? UiTheme.withAlpha(UiTheme.accent(), 0x2A) : UiTheme.bgChip();
        int border = highlighted ? UiTheme.accent() : UiTheme.borderOuter();
        int fg = highlighted ? UiTheme.textPrimary() : UiTheme.textMuted();
        cutPanel(g, x, y, w, h, UiAnim.scaleAlpha(bg, alpha), UiAnim.scaleAlpha(border, alpha));
        int textX = x + (w - textW) / 2;
        g.text(font, keyLabel, textX, y + 3, UiAnim.scaleAlpha(fg, alpha), false);
        return w;
    }

    public static int keyHint(GuiGraphicsExtractor g, Font font, int x, int y, float alpha, boolean highlighted,
                              String key, String label) {
        int kw = keycap(g, font, key, x, y, alpha, highlighted);
        int textX = x + kw + 5;
        g.text(font, label, textX, y + 3,
                UiAnim.scaleAlpha(highlighted ? UiTheme.textMuted() : UiTheme.textDim(), alpha),
                hudTextShadow());
        return kw + 5 + font.width(label);
    }

    public static int keyHintWidth(Font font, String key, String label) {
        return Math.max(15, font.width(key) + 12) + 5 + font.width(label);
    }

    public static void icon(GuiGraphicsExtractor g, UiTheme.ICON icon, int x, int y, int argb) {
        icon(g, icon, x, y, 12, argb);
    }

    public static void burgerIcon(GuiGraphicsExtractor g, int x, int y, int size, int argb) {
        int barW = Math.max(6, size - 2);
        int bx = x + (size - barW) / 2;
        int gap = Math.max(2, (size - 3) / 3);
        int top = y + (size - (gap * 2 + 1)) / 2;
        g.fill(bx, top, bx + barW, top + 1, argb);
        g.fill(bx, top + gap, bx + barW, top + gap + 1, argb);
        g.fill(bx, top + gap * 2, bx + barW, top + gap * 2 + 1, argb);
    }

    /** Crisp 7x9 pixel-art mouse icon with highlighted scroll wheel (pixelarticons style). */
    public static void mouseScrollIcon(GuiGraphicsExtractor g, int x, int y, int bodyColor, int wheelColor) {
        g.fill(x + 1, y, x + 6, y + 1, bodyColor);
        g.fill(x, y + 1, x + 1, y + 8, bodyColor);
        g.fill(x + 6, y + 1, x + 7, y + 8, bodyColor);
        g.fill(x + 1, y + 8, x + 6, y + 9, bodyColor);
        g.fill(x + 3, y + 2, x + 4, y + 5, wheelColor);
    }

    public static void icon(GuiGraphicsExtractor g, UiTheme.ICON icon, int x, int y, int size, int argb) {
        if (icon == UiTheme.ICON.COMPASS) {
            compass(g, x, y, size, argb);
            return;
        }
        g.blit(RenderPipelines.GUI_TEXTURED, UiTheme.ICONS_TEXTURE, x, y,
                icon.ordinal() * (float) UiTheme.ICON_CELL, 0.0f, size, size,
                UiTheme.ICON_CELL, UiTheme.ICON_CELL,
                UiTheme.ICON_SHEET_WIDTH, UiTheme.ICON_SHEET_HEIGHT, argb);
    }

    private static void compass(GuiGraphicsExtractor g, int x, int y, int size, int color) {
        if (size <= 0) return;
        float half = (size - 1) * 0.5f;
        float spine = (size % 2 == 0) ? 0.51f : 0.01f;
        float core = half * 0.72f;
        int lightCol = color;
        int darkCol = UiAnim.scaleAlpha(color, 0.55f);
        for (int row = 0; row < size; row++) {
            float dy = Math.abs(row - half);
            for (int col = 0; col < size; col++) {
                float dx = Math.abs(col - half);
                if (Math.min(dx, dy) > spine && dx + dy > core) continue;
                boolean light = (row < half && col >= half) || (row >= half && col < half);
                g.fill(x + col, y + row, x + col + 1, y + row + 1, light ? lightCol : darkCol);
            }
        }
    }
}
