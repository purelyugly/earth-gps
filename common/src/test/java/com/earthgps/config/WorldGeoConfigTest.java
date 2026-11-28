package com.earthgps.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldGeoConfigTest {
    @Test
    void disjointAreasDoNotMergeGapBetweenCities(@TempDir Path worldDir) throws Exception {
        String manifest = """
                {
                  "origin_lat": 55.7558,
                  "origin_lon": 37.6173,
                  "scale": 1.0,
                  "areas": [
                    { "min_x": 0, "max_x": 1000, "min_z": 0, "max_z": 1000, "min_lat": 55.7, "max_lat": 55.8, "min_lon": 37.6, "max_lon": 37.7 },
                    { "min_x": 50000, "max_x": 51000, "min_z": 0, "max_z": 1000, "min_lat": 55.7, "max_lat": 55.8, "min_lon": 38.4, "max_lon": 38.5 }
                  ]
                }
                """;
        Files.writeString(worldDir.resolve(WorldGeoConfig.ARNIS_MANIFEST_FILE), manifest, StandardCharsets.UTF_8);

        WorldGeoConfig manager = new WorldGeoConfig();
        WorldGeoConfig.WorldInfo info = manager.getWorldInfoAt(worldDir);
        assertNotNull(info);
        assertTrue(info.hasBounds());
        assertTrue(info.isInsideBlocks(500, 500));
        assertTrue(info.isInsideBlocks(50500, 500));
        assertFalse(info.isInsideBlocks(25000, 500));
    }

    @Test
    void manualOriginHasNoArtificialBoundsAndOverridesManifest(@TempDir Path worldDir) throws Exception {
        String manifest = """
                {
                  "origin_lat": 55.7558,
                  "origin_lon": 37.6173,
                  "scale": 1.0
                }
                """;
        Files.writeString(worldDir.resolve(WorldGeoConfig.ARNIS_MANIFEST_FILE), manifest, StandardCharsets.UTF_8);

        WorldGeoConfig manager = new WorldGeoConfig();
        manager.setCustomOriginAt(worldDir, 51.5074, -0.1278, 2.0);

        WorldGeoConfig.WorldInfo info = manager.reloadAt(worldDir);
        assertNotNull(info);
        assertFalse(info.hasBounds());
        assertEquals(51.5074, info.originLat(), 1e-6);
        assertEquals(-0.1278, info.originLon(), 1e-6);
        assertEquals(2.0, info.scale(), 1e-6);
        assertTrue(info.isInsideBlocks(100_000, -100_000));
    }

    @Test
    void areasWithOnlyBlockBoundsStillEnableBoundsCheck(@TempDir Path worldDir) throws Exception {
        String manifest = """
                {
                  "origin_lat": 55.7558,
                  "origin_lon": 37.6173,
                  "scale": 1.0,
                  "areas": [
                    { "min_x": -500, "max_x": 500, "min_z": -500, "max_z": 500 }
                  ]
                }
                """;
        Files.writeString(worldDir.resolve(WorldGeoConfig.ARNIS_MANIFEST_FILE), manifest, StandardCharsets.UTF_8);

        WorldGeoConfig manager = new WorldGeoConfig();
        WorldGeoConfig.WorldInfo info = manager.getWorldInfoAt(worldDir);
        assertNotNull(info);
        assertTrue(info.hasBounds());
        assertTrue(info.isInsideBlocks(0, 0));
        assertTrue(info.isInsideBlocks(500, -500));
        assertFalse(info.isInsideBlocks(501, 0));
        assertFalse(info.isInsideBlocks(5000, 5000));
    }

    @Test
    void multiZoneResolutionSeparatesDistantCitiesWithHonestScale(@TempDir Path worldDir) throws Exception {
        String tashkent = """
                {
                  "origin_lat": 41.3123,
                  "origin_lon": 69.2561,
                  "scale": 1.0,
                  "areas": [
                    { "id": 1, "min_x": -500, "max_x": 500, "min_z": -500, "max_z": 500, "min_lat": 41.30, "max_lat": 41.32, "min_lon": 69.24, "max_lon": 69.27 }
                  ]
                }
                """;
        String newYork = """
                {
                  "origin_lat": 40.7580,
                  "origin_lon": -73.9855,
                  "scale": 1.0,
                  "areas": [
                    { "id": 1, "min_x": -200, "max_x": 200, "min_z": -200, "max_z": 200, "min_lat": 40.75, "max_lat": 40.76, "min_lon": -73.99, "max_lon": -73.98 }
                  ]
                }
                """;
        Files.writeString(worldDir.resolve(WorldGeoConfig.ARNIS_MANIFEST_FILE), tashkent, StandardCharsets.UTF_8);
        Path stagedNy = worldDir.resolve("staged_ny.json");
        Files.writeString(stagedNy, newYork, StandardCharsets.UTF_8);

        ZoneManifestStore.registerNewZone(worldDir, 1, "New York", GeoZone.ZONE_STRIDE_BLOCKS, 0, stagedNy);

        WorldGeoConfig manager = new WorldGeoConfig();
        WorldGeoConfig.WorldInfo info = manager.getWorldInfoAt(worldDir);
        assertNotNull(info);
        assertEquals(2, info.zones().size());
        assertEquals(2, info.nextZoneId());

        GeoZone zTashkent = info.zoneForGps(41.3123, 69.2561);
        GeoZone zNy = info.zoneForGps(40.7580, -73.9855);
        GeoZone zTokyo = info.zoneForGps(35.6762, 139.6503);
        assertNotNull(zTashkent);
        assertNotNull(zNy);
        assertEquals(0, zTashkent.id());
        assertEquals(1, zNy.id());
        assertEquals(null, zTokyo);

        assertEquals(0, info.zoneForBlock(0, 0).id());
        assertEquals(1, info.zoneForBlock(1_000_050, -30).id());
        assertEquals(40.7580, info.toGpsAtWorld(1_000_000, 0).lat(), 1e-4);
        assertTrue(info.isInsideBlocks(1_000_100, 100));
        assertFalse(info.isInsideBlocks(1_005_000, 0));
    }

    @Test
    void mergeOrWriteManifestAppendsNewAreasWithoutDuplicates(@TempDir Path dir) throws Exception {
        Path target = dir.resolve("arnis_one_world.json");
        Path staged = dir.resolve("staged.json");
        Files.writeString(target, """
                {
                  "origin_lat": 41.31,
                  "origin_lon": 69.25,
                  "scale": 1.0,
                  "areas": [
                    { "id": 1, "min_x": 0, "max_x": 383, "min_z": 0, "max_z": 383 }
                  ]
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(staged, """
                {
                  "origin_lat": 41.31,
                  "origin_lon": 69.25,
                  "scale": 1.0,
                  "areas": [
                    { "id": 1, "min_x": 0, "max_x": 383, "min_z": 0, "max_z": 383 },
                    { "id": 2, "min_x": 384, "max_x": 767, "min_z": 0, "max_z": 383 }
                  ]
                }
                """, StandardCharsets.UTF_8);

        ZoneManifestStore.mergeOrWriteManifest(target, staged);
        GeoZone parsed = ZoneManifestStore.parseArnisManifest(target, 0, "Main", 0, 0);
        assertEquals(2, parsed.localBounds().size());
        assertTrue(parsed.isLocalRectCovered(384, 767, 0, 383));
    }

    @Test
    void removeZonesRemovesRetiredZonesAndPreservesActive(@TempDir Path worldDir) throws Exception {
        Path staged = worldDir.resolve("staged.json");
        Files.writeString(staged, """
                {
                  "origin_lat": 48.85,
                  "origin_lon": 2.35,
                  "scale": 1.0,
                  "areas": [
                    { "id": 1, "min_x": 0, "max_x": 383, "min_z": 0, "max_z": 383 }
                  ]
                }
                """, StandardCharsets.UTF_8);

        ZoneManifestStore.registerNewZone(worldDir, 1, "Solo 1", 10000, 10000, staged);
        ZoneManifestStore.registerNewZone(worldDir, 2, "Solo 2", 20000, 20000, staged);
        ZoneManifestStore.removeZones(worldDir, Set.of(1));

        WorldGeoConfig.WorldInfo info = new WorldGeoConfig().reloadAt(worldDir);
        assertEquals(1, info.zones().size());
        assertEquals(2, info.zones().get(0).id());
        assertTrue(Files.exists(ZoneManifestStore.manifestPathForZone(worldDir, 2)));
    }

    @Test
    void allocateNextUnusedZoneIdAdvancesFromCursorAndWrapsCleanly() {
        WorldGeoConfig config = new WorldGeoConfig();

        assertEquals(5, config.allocateNextUnusedZoneId(null, Set.of(1, 2), 5));
        assertEquals(6, config.allocateNextUnusedZoneId(null, Set.of(5), 5));
        assertEquals(1, config.allocateNextUnusedZoneId(null, Set.of(WorldGeoConfig.MAX_SOLO_ZONE_ID),
                WorldGeoConfig.MAX_SOLO_ZONE_ID));
        assertEquals(2, config.allocateNextUnusedZoneId(null, Set.of(WorldGeoConfig.MAX_SOLO_ZONE_ID, 1),
                WorldGeoConfig.MAX_SOLO_ZONE_ID));
    }
}
