package com.earthgps.client.ui;

import java.util.Locale;

final class UiColors {
    private UiColors() {}

    static int opaque(int color) {
        return 0xFF000000 | (color & 0xFFFFFF);
    }

    static int parse(String hex) {
        String value = hex == null ? "" : hex.trim().replaceFirst("^#", "");
        if (!value.matches("[0-9a-fA-F]{6}")) {
            throw new IllegalArgumentException("Expected six hexadecimal color digits");
        }
        return opaque(Integer.parseInt(value, 16));
    }

    static String hex(int color) {
        return String.format(Locale.ROOT, "%06X", color & 0xFFFFFF);
    }

    static int mix(int from, int to, float amount) {
        int mixed = UiAnim.lerpArgb(opaque(from), opaque(to), amount);
        int alpha = (from >>> 24);
        return alpha == 0 ? mixed : ((alpha << 24) | (mixed & 0xFFFFFF));
    }

    static double contrast(int first, int second) {
        double a = luminance(first);
        double b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    static int readable(int color, int background, double minimum) {
        for (int i = 0; i <= 100; i++) {
            int candidate = mix(color, 0xFFFFFF, i / 100.0f);
            if (contrast(candidate, background) >= minimum) return candidate;
        }
        return 0xFFFFFFFF;
    }

    static int hsv(float hue, float saturation, float value) {
        float h = ((hue % 360 + 360) % 360) / 60;
        float s = Math.clamp(saturation, 0, 1);
        float v = Math.clamp(value, 0, 1);
        float c = v * s;
        float x = c * (1 - Math.abs(h % 2 - 1));
        float m = v - c;
        float r = h < 1 || h >= 5 ? c : h < 2 || h >= 4 ? x : 0;
        float g = h >= 1 && h < 3 ? c : h < 1 || h < 4 ? x : 0;
        float b = h >= 3 && h < 5 ? c : h >= 2 && h < 3 || h >= 5 ? x : 0;
        return 0xFF000000 | Math.round((r + m) * 255) << 16
                | Math.round((g + m) * 255) << 8 | Math.round((b + m) * 255);
    }

    static float[] toHsv(int color) {
        float r = (color >> 16 & 255) / 255.0f;
        float g = (color >> 8 & 255) / 255.0f;
        float b = (color & 255) / 255.0f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float delta = max - min;
        float hue = delta == 0 ? 0 : max == r ? 60 * ((g - b) / delta % 6)
                : max == g ? 60 * ((b - r) / delta + 2) : 60 * ((r - g) / delta + 4);
        return new float[]{(hue + 360) % 360, max == 0 ? 0 : delta / max, max};
    }

    private static double luminance(int color) {
        return 0.2126 * channel(color >> 16 & 255) + 0.7152 * channel(color >> 8 & 255)
                + 0.0722 * channel(color & 255);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
