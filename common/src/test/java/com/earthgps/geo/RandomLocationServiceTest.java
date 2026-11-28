package com.earthgps.geo;

import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RandomLocationServiceTest {
    @Test
    void picksPointsStrictlyInsideConfiguredRegions() {
        MercatorProjection proj = new MercatorProjection(55.7558, 37.6173, 1.0);
        WorldGeoConfig.BlockBounds regionA = new WorldGeoConfig.BlockBounds(0, 1000, 0, 1000);
        WorldGeoConfig.BlockBounds regionB = new WorldGeoConfig.BlockBounds(50000, 51000, 0, 1000);
        GeoZone zone = new GeoZone(0, "Main", 0, 0, proj, 55.7, 37.6, 55.8, 38.5, List.of(regionA, regionB), 2, 0, true);
        WorldGeoConfig.WorldInfo info = new WorldGeoConfig.WorldInfo(List.of(zone));

        RandomLocationService service = new RandomLocationService();
        Random rng = new Random(42L);
        boolean hitA = false;
        boolean hitB = false;

        for (int i = 0; i < 100; i++) {
            RandomLocationService.RandomSpot spot = service.pickRandom(info, rng);
            assertNotNull(spot);
            boolean inA = regionA.contains(spot.x(), spot.z(), 0);
            boolean inB = regionB.contains(spot.x(), spot.z(), 0);
            assertTrue(inA || inB, "Spot fell outside all regions: " + spot);
            hitA |= inA;
            hitB |= inB;
        }
        assertTrue(hitA && hitB, "Expected both equal-area regions to be sampled");
    }

    @Test
    void picksFiniteSpotWhenWorldHasNoBounds() {
        MercatorProjection proj = new MercatorProjection(51.5074, -0.1278, 1.0);
        GeoZone zone = new GeoZone(0, "Main", 0, 0, proj, 51.2, -0.4, 51.8, 0.2, List.of(), 0, 0, false);
        WorldGeoConfig.WorldInfo info = new WorldGeoConfig.WorldInfo(List.of(zone));

        RandomLocationService.RandomSpot spot = new RandomLocationService().pickRandom(info, new Random(7L));
        assertNotNull(spot);
        assertTrue(Double.isFinite(spot.lat()) && Double.isFinite(spot.lon()));
        assertTrue(Math.hypot(spot.x(), spot.z()) <= 1501.0);
    }
}
