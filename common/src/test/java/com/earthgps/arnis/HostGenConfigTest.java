package com.earthgps.arnis;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HostGenConfigTest {
    @ParameterizedTest
    @ValueSource(strings = {"arnis-windows.exe", "arnis-linux", "arnis-mac-universal"})
    void tracksWhetherTheDefaultFolderContainsArnis(String fileName, @TempDir Path configDir) throws Exception {
        HostGenConfig cfg = new HostGenConfig(configDir);
        assertTrue(Files.isDirectory(cfg.defaultArnisDir()));
        assertFalse(cfg.isAvailable());
        assertEquals(HostGenConfig.DEFAULT_TILE_SIZE, cfg.defaultTileSize());

        Path fakeExe = cfg.defaultArnisDir().resolve(fileName);
        Files.writeString(fakeExe, "stub");
        assertTrue(cfg.isAvailable());
        assertEquals(fakeExe.toAbsolutePath().normalize(), cfg.resolveExecutable());
        Files.delete(fakeExe);
        assertFalse(cfg.isAvailable());
    }

    @Test
    void customPathOverridesDefaultAndPersistsAcrossReload(@TempDir Path configDir) throws Exception {
        Path customExe = configDir.resolve("custom-arnis.exe");
        Files.writeString(customExe, "stub");

        HostGenConfig cfg = new HostGenConfig(configDir);
        assertFalse(cfg.setExecutablePath(configDir.resolve("missing.exe").toString()));
        assertTrue(cfg.setExecutablePath(customExe.toString()));

        HostGenConfig reloaded = new HostGenConfig(configDir);
        assertNotNull(reloaded.resolveExecutable());
        assertEquals(customExe.toAbsolutePath().normalize(), reloaded.resolveExecutable());
    }
}
