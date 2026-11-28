package com.earthgps.client.ui;

final class UiWindowMotion {
    private final long openedAt;
    private long closedAt;
    private float closingFrom;

    UiWindowMotion(long now) {
        openedAt = now;
    }

    float visibility(long now) {
        if (closing()) return closingFrom * (1 - UiAnim.easeOutCubic((now - closedAt) / 120_000_000.0f));
        return UiAnim.easeOutCubic((now - openedAt) / 180_000_000.0f);
    }

    void close(long now) {
        if (closing()) return;
        closingFrom = visibility(now);
        closedAt = now;
    }

    boolean closing() { return closedAt != 0; }
    boolean finished(long now) { return closing() && now - closedAt >= 120_000_000L; }
}
