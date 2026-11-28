package com.earthgps.client.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class UiPreferencesTest {
    @TempDir
    Path directory;

    @Test
    void defaultsToReadableBackgroundsAndPersistsTheFullOpacityRange() throws Exception {
        Path file = directory.resolve("earthgps_client.json");
        UiPreferences settings = UiPreferences.read(file);
        assertEquals(90, settings.menuOpacity);
        assertEquals(90, settings.hudBgOpacity);
        settings.menuOpacity = 0;
        settings.write(file);
        assertEquals(0, UiPreferences.read(file).menuOpacity);
        settings.menuOpacity = 100;
        settings.write(file);
        assertEquals(100, UiPreferences.read(file).menuOpacity);
    }

    @Test
    void roundTripsBothColorsAndExistingDisplaySettings() throws Exception {
        Path file = directory.resolve("earthgps_client.json");
        UiPreferences settings = new UiPreferences();
        settings.accentHex = "71B6D4";
        settings.toneHex = "CFD7BF";
        settings.menuOpacity = 70;
        settings.hudCorner = "BOTTOM_LEFT";
        settings.hudBgOpacity = 35;
        settings.hudShowBorder = false;
        settings.write(file);
        UiPreferences loaded = UiPreferences.read(file);
        assertEquals(settings.accentHex, loaded.accentHex);
        assertEquals(settings.toneHex, loaded.toneHex);
        assertEquals(70, loaded.menuOpacity);
        assertEquals("BOTTOM_LEFT", loaded.hudCorner);
        assertEquals(35, loaded.hudBgOpacity);
        assertFalse(loaded.hudShowBorder);
        assertFalse(Files.exists(directory.resolve("earthgps_client.json.tmp")));
    }

    @Test
    void absentToneUsesDefaultWithoutResettingSavedPreferences() throws Exception {
        Path file = directory.resolve("earthgps_client.json");
        Files.writeString(file, """
                {"accentHex":"5BA4FF","menuOpacity":65,"hudShowBackground":false}
                """);
        UiPreferences loaded = UiPreferences.read(file);
        assertEquals("5BA4FF", loaded.accentHex);
        assertEquals(UiColors.hex(UiPalette.DEFAULT_TONE), loaded.toneHex);
        assertEquals(65, loaded.menuOpacity);
        assertFalse(loaded.hudShowBackground);
        assertTrue(loaded.menuShowBorder);
    }

    @Test
    void validatesColorsAndClampsOpacityAtThePersistenceBoundary() throws Exception {
        Path file = directory.resolve("earthgps_client.json");
        Files.writeString(file, """
                {"accentHex":"#aabbcc","toneHex":"ddeeff","hudOpacity":0,"menuOpacity":500,"hudBgOpacity":-20}
                """);
        UiPreferences loaded = UiPreferences.read(file);
        assertEquals("AABBCC", loaded.accentHex);
        assertEquals("DDEEFF", loaded.toneHex);
        assertEquals(20, loaded.hudOpacity);
        assertEquals(100, loaded.menuOpacity);
        assertEquals(0, loaded.hudBgOpacity);
        Files.writeString(file, "{\"toneHex\":\"broken\"}");
        assertThrows(IllegalArgumentException.class, () -> UiPreferences.read(file));
    }

    @Test
    void usesPurpleDefaultsAndMigratesV1DefaultsAndClampsNewFields() throws Exception {
        assertEquals(0xFFB5A1E6, UiPalette.DEFAULT_ACCENT);
        assertEquals(0xFFDDD0E8, UiPalette.DEFAULT_TONE);

        Path v1File = directory.resolve("v1.json");
        Files.writeString(v1File, """
                {"accentHex":"65D9CF","toneHex":"E8DFC5","menuBlur":250,"sidebarCollapsed":true,"lastHubTab":99}
                """);
        UiPreferences migrated = UiPreferences.read(v1File);
        assertEquals("B5A1E6", migrated.accentHex);
        assertEquals("DDD0E8", migrated.toneHex);
        assertEquals(100, migrated.menuBlur);
        assertTrue(migrated.sidebarCollapsed);
        assertEquals(5, migrated.lastHubTab);
        assertFalse(migrated.darkMap);
        assertEquals(UiPreferences.CURRENT_VERSION, migrated.configVersion);

        Path v2File = directory.resolve("v2.json");
        Files.writeString(v2File, """
                {"configVersion":2,"darkMap":true}
                """);
        UiPreferences migratedV2 = UiPreferences.read(v2File);
        assertFalse(migratedV2.darkMap);
        assertEquals(UiPreferences.CURRENT_VERSION, migratedV2.configVersion);
    }
}
