package com.earthgps.client.ui;

enum UiColorSetting {
    ACCENT("accent_title", UiTheme.DEFAULT_ACCENT,
            new int[]{0xB5A1E6, 0x65D9CF, 0x70C98B, 0x7AB5EF, 0xE9B768, 0xED9393, 0xE8E8E8}),
    TONE("tone_title", UiTheme.DEFAULT_TONE,
            new int[]{0xDDD0E8, 0xE8DFC5, 0xE3E6EA, 0xC8DFEA, 0xD2E2CF, 0xE6CFC7, 0xFFFFFF});

    final String titleKey;
    final int defaultColor;
    private final int[] presets;

    UiColorSetting(String titleKey, int defaultColor, int[] presets) {
        this.titleKey = "earthgps.settings." + titleKey;
        this.defaultColor = defaultColor;
        this.presets = presets;
    }

    int current() {
        return this == ACCENT ? ClientUiConfig.accentColor() : ClientUiConfig.toneColor();
    }

    int preset(int index) {
        return UiColors.opaque(presets[index]);
    }

    int presetCount() {
        return presets.length;
    }

    void preview(int color) {
        ClientUiConfig.previewColors(this == ACCENT ? color : ClientUiConfig.accentColor(),
                this == TONE ? color : ClientUiConfig.toneColor());
    }
}
