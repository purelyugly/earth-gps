package com.earthgps.solo;

import com.earthgps.config.ZoneManifestStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoloArenaCleanerTest {
    @Test
    void purgeStaleSoloFilesDeletesMc263OverworldRegionsAndPreservesLobby(@TempDir Path worldDir) throws Exception {
        Path modernOverworld = worldDir.resolve("dimensions").resolve("minecraft").resolve("overworld");
        Path modernRegion = Files.createDirectories(modernOverworld.resolve("region"));
        Path modernEntities = Files.createDirectories(modernOverworld.resolve("entities"));
        Path modernPoi = Files.createDirectories(modernOverworld.resolve("poi"));
        Path legacyRegion = Files.createDirectories(worldDir.resolve("region"));
        Path zoneDir = Files.createDirectories(worldDir.resolve(ZoneManifestStore.ZONES_DIR).resolve("zone_1"));

        Path staleModernRegion = Files.writeString(modernRegion.resolve("r.1953.0.mca"), "stale");
        Path staleModernEntities = Files.writeString(modernEntities.resolve("r.1953.0.mca"), "stale");
        Path staleModernPoi = Files.writeString(modernPoi.resolve("r.1953.-1.mca"), "stale");
        Path staleLegacyRegion = Files.writeString(legacyRegion.resolve("r.1954.0.mca"), "stale");
        Path zoneManifest = Files.writeString(zoneDir.resolve("arnis_one_world.json"), "{}");

        Path lobbyOrigin = Files.writeString(modernRegion.resolve("r.0.0.mca"), "lobby");
        Path lobbyEdge = Files.writeString(modernRegion.resolve("r.-2.2.mca"), "lobby");
        Path lobbyEntities = Files.writeString(modernEntities.resolve("r.1.-1.mca"), "lobby");

        int deleted = SoloArenaCleaner.purgeStaleSoloFiles(worldDir);

        assertEquals(4, deleted);
        assertFalse(Files.exists(staleModernRegion));
        assertFalse(Files.exists(staleModernEntities));
        assertFalse(Files.exists(staleModernPoi));
        assertFalse(Files.exists(staleLegacyRegion));
        assertFalse(Files.exists(zoneManifest));
        assertFalse(Files.exists(zoneDir));
        assertTrue(Files.exists(lobbyOrigin));
        assertTrue(Files.exists(lobbyEdge));
        assertTrue(Files.exists(lobbyEntities));
    }

    @Test
    void deleteRegionRangeRemovesMc263FilesAndProtectsLobby(@TempDir Path worldDir) throws Exception {
        Path modernRegion = Files.createDirectories(
                worldDir.resolve("dimensions").resolve("minecraft").resolve("overworld").resolve("region"));
        Path targetA = Files.writeString(modernRegion.resolve("r.1952.0.mca"), "a");
        Path targetB = Files.writeString(modernRegion.resolve("r.1953.0.mca"), "b");
        Path untouchedOther = Files.writeString(modernRegion.resolve("r.3906.0.mca"), "other");
        Path lobby = Files.writeString(modernRegion.resolve("r.0.0.mca"), "lobby");

        boolean cleared = SoloArenaCleaner.deleteRegionRange(worldDir, 1952, 1953, -1, 1);

        assertTrue(cleared);
        assertFalse(Files.exists(targetA));
        assertFalse(Files.exists(targetB));
        assertTrue(Files.exists(untouchedOther));
        assertTrue(Files.exists(lobby));

        assertTrue(SoloArenaCleaner.deleteRegionRange(worldDir, -2, 2, -2, 2));
        assertTrue(Files.exists(lobby));
    }
}
