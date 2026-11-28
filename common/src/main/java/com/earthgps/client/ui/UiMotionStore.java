package com.earthgps.client.ui;

import java.util.HashMap;
import java.util.Map;

final class UiMotionStore {
    private final Map<String, UiButtonMotion> buttons = new HashMap<>();

    UiButtonMotion button(String key) {
        return buttons.computeIfAbsent(key, ignored -> new UiButtonMotion());
    }
}
