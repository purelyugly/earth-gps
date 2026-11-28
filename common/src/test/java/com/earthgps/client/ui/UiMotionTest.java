package com.earthgps.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UiMotionTest {
    @Test
    void opensAndClosesWithoutOvershootingOrRestartingTheClose() {
        long start = 1_000_000_000L;
        UiWindowMotion window = new UiWindowMotion(start);
        assertEquals(0, window.visibility(start));
        float middle = window.visibility(start + 90_000_000L);
        assertTrue(middle > 0 && middle < 1);
        assertEquals(1, window.visibility(start + 180_000_000L));
        long close = start + 300_000_000L;
        window.close(close);
        assertEquals(1, window.visibility(close));
        assertFalse(window.finished(close + 100_000_000L));
        window.close(close + 100_000_000L);
        assertTrue(window.finished(close + 120_000_000L));
        assertEquals(0, window.visibility(close + 120_000_000L));
    }

    @Test
    void closingDuringOpeningContinuesFromTheCurrentVisibility() {
        long start = 1_000_000_000L;
        UiWindowMotion window = new UiWindowMotion(start);
        long close = start + 40_000_000L;
        float before = window.visibility(close);
        window.close(close);
        assertEquals(before, window.visibility(close));
        assertTrue(window.visibility(close + 30_000_000L) < before);
    }

    @Test
    void widgetReplacementKeepsTheSwitchAndPressInMotion() {
        UiMotionStore store = new UiMotionStore();
        UiButtonMotion first = store.button("street-toggle");
        long now = 1_000_000_000L;
        first.update(now, false, false, false);
        first.press();
        UiButtonMotion replacement = store.button("street-toggle");
        assertSame(first, replacement);
        replacement.update(now + 16_000_000L, true, true, true);
        assertTrue(replacement.toggle() > 0 && replacement.toggle() < 1);
        assertTrue(replacement.selection() > 0 && replacement.selection() < 1);
        assertTrue(replacement.pressAmount() > 0 && replacement.pressAmount() < 1);
        float current = replacement.toggle();
        replacement.update(now + 32_000_000L, true, false, false);
        assertTrue(replacement.toggle() > 0 && replacement.toggle() < current);
        for (int i = 3; i < 100; i++) replacement.update(now + i * 16_000_000L, false, false, false);
        assertEquals(0, replacement.toggle());
        assertEquals(0, replacement.pressAmount());
    }

    @Test
    void initiallyEnabledSwitchDoesNotAnimateFromAnIncorrectOffState() {
        UiButtonMotion motion = new UiButtonMotion();
        motion.update(1_000_000_000L, false, true, true);
        assertEquals(1, motion.toggle());
        assertEquals(1, motion.selection());
        assertEquals(0, motion.pressAmount());
    }

    @Test
    void heldDownButtonSustainsActiveStateAndReleasesSmoothly() {
        UiButtonMotion motion = new UiButtonMotion();
        long t = 1_000_000_000L;
        motion.update(t, true, false, false, false);
        motion.update(t + 30_000_000L, true, false, false, true);
        float held = motion.pressAmount();
        assertTrue(held > 0.3f && held <= 1.0f);
        motion.update(t + 180_000_000L, true, false, false, false);
        assertTrue(motion.pressAmount() >= 0.0f && motion.pressAmount() <= 1.0f);
    }
}
