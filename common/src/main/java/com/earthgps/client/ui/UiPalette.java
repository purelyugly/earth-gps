package com.earthgps.client.ui;

record UiPalette(int accent, int textPrimary, int textMuted, int textDim,
                 int bgWindow, int bgHeader, int bgSidebar, int bgSection, int bgInput,
                 int bgButton, int bgButtonHover, int bgButtonDisabled, int bgChip,
                 int borderOuter, int borderSubtle, int borderHover, int highlightTop) {
    static final int DEFAULT_ACCENT = 0xFFB5A1E6;
    static final int DEFAULT_TONE = 0xFFDDD0E8;

    static UiPalette create(int accent, int tone) {
        int base = UiColors.mix(0x151819, tone, 0.035f);
        int text = UiColors.readable(tone, 0xFF404040, 7.0);
        int muted = UiColors.readable(UiColors.mix(text, base, 0.24f), 0xFF404040, 4.5);
        int dim = UiColors.readable(UiColors.mix(text, base, 0.42f), 0xFF404040, 3.0);
        int accentText = UiColors.readable(accent, 0xFF404040, 4.5);
        return new UiPalette(accentText, text, muted, dim,
                alpha(base, 0xFF), alpha(text, 0x08), alpha(base, 0x16), alpha(base, 0x18),
                alpha(UiColors.mix(base, 0, 0.25f), 0xD0),
                alpha(UiColors.mix(0x272C2E, tone, 0.035f), 0xF0),
                alpha(UiColors.mix(0x353C3E, tone, 0.045f), 0xF8), alpha(base, 0x90),
                alpha(base, 0x70), alpha(text, 0x68), alpha(text, 0x38),
                alpha(text, 0x88), alpha(text, 0x12));
    }

    private static int alpha(int color, int alpha) {
        return alpha << 24 | color & 0xFFFFFF;
    }
}
