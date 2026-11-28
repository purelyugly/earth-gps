package com.earthgps.client.ui;

final class UiButtonMotion {
    private boolean initialized;
    private long lastFrameNs;
    private float pulseSeconds;
    private float hover;
    private float selection;
    private float toggle;
    private float press;

    void update(long now, boolean hovered, boolean selected, boolean switchedOn) {
        update(now, hovered, selected, switchedOn, false);
    }

    void update(long now, boolean hovered, boolean selected, boolean switchedOn, boolean heldDown) {
        float dt = UiAnim.deltaSeconds(now, lastFrameNs);
        lastFrameNs = now;
        if (!initialized) {
            selection = selected ? 1 : 0;
            toggle = switchedOn ? 1 : 0;
            initialized = true;
        }
        hover = UiAnim.approach(hover, hovered ? 1 : 0, 22, dt);
        selection = UiAnim.approach(selection, selected ? 1 : 0, 20, dt);
        toggle = UiAnim.approach(toggle, switchedOn ? 1 : 0, 24, dt);
        if (pulseSeconds > 0.0f) {
            pulseSeconds = Math.max(0.0f, pulseSeconds - dt);
        }
        boolean activeTarget = heldDown || pulseSeconds > 0.0f;
        press = UiAnim.approach(press, activeTarget ? 1 : 0, activeTarget ? 36 : 18, dt);
    }

    void press() {
        pulseSeconds = 0.09f;
        press = Math.max(press, 0.85f);
    }

    float hover() { return hover; }
    float selection() { return selection; }
    float toggle() { return toggle; }
    float pressAmount() { return press; }
}
