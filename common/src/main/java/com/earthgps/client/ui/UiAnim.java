package com.earthgps.client.ui;

public final class UiAnim {
    private UiAnim() {}

    public static float deltaSeconds(long nowNs, long prevNs) {
        if (prevNs <= 0L) return 0.016f;
        float dt = (nowNs - prevNs) / 1_000_000_000.0f;
        return Math.clamp(dt, 0.0f, 0.05f);
    }

    public static float approach(float current, float target, float speed, float dt) {
        if (Math.abs(target - current) < 0.001f) return target;
        float factor = 1.0f - (float) Math.exp(-speed * dt);
        return current + (target - current) * factor;
    }

    public static float easeOutCubic(float t) {
        float c = Math.clamp(t, 0.0f, 1.0f);
        float inv = 1.0f - c;
        return 1.0f - inv * inv * inv;
    }

    public static int lerpArgb(int from, int to, float t) {
        float c = Math.clamp(t, 0.0f, 1.0f);
        int a = Math.round(((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * c);
        int r = Math.round(((from >>> 16) & 0xFF) + (((to >>> 16) & 0xFF) - ((from >>> 16) & 0xFF)) * c);
        int g = Math.round(((from >>> 8) & 0xFF) + (((to >>> 8) & 0xFF) - ((from >>> 8) & 0xFF)) * c);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * c);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static int scaleAlpha(int argb, float factor) {
        int a = Math.clamp(Math.round(((argb >>> 24) & 0xFF) * factor), 0, 255);
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}
