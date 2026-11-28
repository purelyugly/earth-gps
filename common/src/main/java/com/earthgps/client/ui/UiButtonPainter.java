package com.earthgps.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

final class UiButtonPainter {
    private UiButtonPainter() {}

    static void background(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean quiet,
                           boolean active, boolean focused, boolean primary, int accent, UiButtonMotion motion) {
        float hover = motion.hover();
        float press = active ? motion.pressAmount() : 0.0f;
        int effAccent = accent != 0 ? accent : UiTheme.accent();
        if (quiet) {
            int idle = UiAnim.scaleAlpha(UiTheme.bgButtonHover(), hover * 0.45f);
            int selected = UiTheme.withAlpha(effAccent, 0x32);
            int bg = UiAnim.lerpArgb(idle, selected, motion.selection());
            if (press > 0.01f) {
                bg = UiAnim.lerpArgb(bg, UiTheme.withAlpha(effAccent, 0x46), press);
            }
            UiDraw.cutPanel(g, x, y, w, h, bg, focused ? UiTheme.accent() : 0);
            return;
        }

        int bg = active ? UiAnim.lerpArgb(UiTheme.bgButton(), UiTheme.bgButtonHover(), hover)
                : UiTheme.bgButtonDisabled();
        int border = active ? UiAnim.lerpArgb(UiTheme.borderSubtle(), UiTheme.borderHover(), hover)
                : UiTheme.borderSubtle();
        if (active && accent != 0) {
            float highlight = Math.max(motion.selection(), primary ? 0.3f : 0);
            int tinted = UiColors.mix(UiTheme.bgButtonHover(), accent, 0.12f);
            bg = UiAnim.lerpArgb(bg, UiTheme.withAlpha(tinted, 0xF0), highlight);
            border = UiAnim.lerpArgb(border, UiTheme.withAlpha(accent, 0x90), highlight);
        }
        if (press > 0.01f) {
            int pressedBg = UiColors.mix(bg, UiTheme.bgInput(), 0.55f);
            bg = UiAnim.lerpArgb(bg, pressedBg, press);
        }
        UiDraw.cutPanel(g, x, y, w, h, bg, focused ? UiTheme.accent() : border);
        if (active && w > 5 && h > 4) {
            if (press < 0.4f) {
                g.horizontalLine(x + 2, x + w - 3, y + 1, UiTheme.highlightTop());
                g.horizontalLine(x + 2, x + w - 3, y + h - 2, UiTheme.shadowInset());
            } else {
                g.horizontalLine(x + 2, x + w - 3, y + 1, UiTheme.shadowInset());
            }
        }
    }

    static void inlineButton(GuiGraphicsExtractor g, int x, int y, int w, int h, int accent,
                             boolean hovered, boolean pressed, boolean enabled) {
        int effAccent = accent != 0 ? accent : UiTheme.accent();
        int bg;
        int border;
        if (!enabled) {
            bg = UiTheme.bgButtonDisabled();
            border = UiTheme.borderSubtle();
        } else if (pressed) {
            bg = UiColors.mix(UiTheme.withAlpha(effAccent, 0x38), UiTheme.bgInput(), 0.55f);
            border = UiTheme.borderHover();
        } else if (hovered) {
            bg = UiTheme.withAlpha(effAccent, 0x38);
            border = UiTheme.borderHover();
        } else {
            bg = UiTheme.bgChip();
            border = UiTheme.borderSubtle();
        }
        UiDraw.cutPanel(g, x, y, w, h, bg, border);
        if (enabled && hovered) {
            UiCursor.requestPointer();
            if (!pressed && w > 5 && h > 4) {
                g.horizontalLine(x + 2, x + w - 3, y + 1, UiTheme.highlightTop());
            }
        }
    }

    static void toggle(GuiGraphicsExtractor g, int x, int y, int accent, UiButtonMotion motion) {
        float progress = motion.toggle();
        int bg = UiAnim.lerpArgb(UiTheme.bgInput(), UiTheme.withAlpha(accent, 0x28), progress);
        int border = UiAnim.lerpArgb(UiTheme.borderOuter(), UiTheme.withAlpha(accent, 0xA0), progress);
        UiDraw.cutPanel(g, x, y, 20, 12, bg, border);
        int knobX = x + 2 + Math.round(8 * progress);
        int knobColor = UiAnim.lerpArgb(UiTheme.textDim(), accent, progress);
        UiDraw.cutRect1(g, knobX, y + 2, 8, 8, knobColor);
    }
}
