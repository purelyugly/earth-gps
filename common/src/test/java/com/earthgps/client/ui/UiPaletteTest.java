package com.earthgps.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UiPaletteTest {
    @Test
    void keepsTextReadableForDarkAndSaturatedChoices() {
        for (int tone : new int[]{0, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, UiPalette.DEFAULT_TONE}) {
            for (int accent : new int[]{0, 0xFFFFFF, 0xFF0000, 0x0000FF, UiPalette.DEFAULT_ACCENT}) {
                UiPalette palette = UiPalette.create(accent, tone);
                assertTrue(UiColors.contrast(palette.textPrimary(), 0x404040) >= 7);
                assertTrue(UiColors.contrast(palette.textMuted(), 0x404040) >= 4.5);
                assertTrue(UiColors.contrast(palette.accent(), 0x404040) >= 4.5);
            }
        }
    }

    @Test
    void separatesAccentFromToneAndAllowsFullyOpaqueBackgrounds() {
        UiPalette original = UiPalette.create(UiPalette.DEFAULT_ACCENT, UiPalette.DEFAULT_TONE);
        UiPalette accentChanged = UiPalette.create(0xA090FF, UiPalette.DEFAULT_TONE);
        UiPalette toneChanged = UiPalette.create(UiPalette.DEFAULT_ACCENT, 0xC8DFEA);
        assertEquals(original.bgWindow(), accentChanged.bgWindow());
        assertEquals(original.textPrimary(), accentChanged.textPrimary());
        assertNotEquals(original.accent(), accentChanged.accent());
        assertEquals(original.accent(), toneChanged.accent());
        assertNotEquals(original.bgWindow(), toneChanged.bgWindow());
        assertNotEquals(original.textPrimary(), toneChanged.textPrimary());
        assertEquals(255, original.bgWindow() >>> 24);
        assertTrue((original.bgInput() >>> 24) < (original.bgWindow() >>> 24));
    }

    @Test
    void parsesStrictHexWithoutSilentlyTruncatingInput() {
        assertEquals(0xFF65D9CF, UiColors.parse(" #65d9cf "));
        assertEquals("65D9CF", UiColors.hex(0xFF65D9CF));
        for (String invalid : new String[]{"", "123", "1234567", "##123456", "GG1122", "-12345"}) {
            assertThrows(IllegalArgumentException.class, () -> UiColors.parse(invalid));
        }
    }

    @Test
    void convertsHsvPrimariesAndRoundTripsPickerColors() {
        assertEquals(0xFFFF0000, UiColors.hsv(0, 1, 1));
        assertEquals(0xFF00FF00, UiColors.hsv(120, 1, 1));
        assertEquals(0xFF0000FF, UiColors.hsv(240, 1, 1));
        assertEquals(UiColors.hsv(0, 1, 1), UiColors.hsv(360, 1, 1));
        for (int color : new int[]{0, 0xFFFFFF, 0xE8DFC5, 0x65D9CF, 0xFF0080, 0x22114A}) {
            float[] hsv = UiColors.toHsv(color);
            assertEquals(UiColors.opaque(color), UiColors.hsv(hsv[0], hsv[1], hsv[2]));
        }
    }
}
