package com.earthgps.geo;

import com.earthgps.net.SoloShopPayloads.ShopItem;
import com.earthgps.solo.RegionRoadIntel;
import com.earthgps.solo.SoloMatch;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClimateAtmosphereTest {
    @Test
    void classifiesDistinctRegionalClimates() {
        assertEquals(ClimateAtmosphere.Profile.EAST_ASIA_HUMID,
                ClimateAtmosphere.classify(25.03, 121.56, "TW", 18.0, false, 28.0, 80.0));
        assertEquals(ClimateAtmosphere.Profile.OUTBACK_RED,
                ClimateAtmosphere.classify(-23.70, 133.88, "AU", 545.0, false, 34.0, 22.0));
        assertEquals(ClimateAtmosphere.Profile.HIGH_ALTITUDE,
                ClimateAtmosphere.classify(-16.50, -68.15, "BO", 3640.0, false, 14.0, 40.0));
        assertEquals(ClimateAtmosphere.Profile.CENTRAL_ASIA_STEPPE,
                ClimateAtmosphere.classify(51.16, 71.47, "KZ", 350.0, false, 20.0, 35.0));
        assertEquals(ClimateAtmosphere.Profile.NORDIC_SUBARCTIC,
                ClimateAtmosphere.classify(64.15, -21.94, "IS", 15.0, false, 7.0, 75.0));
        assertEquals(ClimateAtmosphere.Profile.MARITIME_NORTH,
                ClimateAtmosphere.classify(53.35, -6.26, "IE", 20.0, false, 12.0, 84.0));
        assertEquals(ClimateAtmosphere.Profile.MONSOON_SOUTH_ASIA,
                ClimateAtmosphere.classify(28.61, 77.21, "IN", 216.0, false, 33.0, 68.0));
        assertEquals(ClimateAtmosphere.Profile.EQUATORIAL_TROPICS,
                ClimateAtmosphere.classify(-3.12, -60.02, "BR", 90.0, false, 30.0, 88.0));
        assertEquals(ClimateAtmosphere.Profile.BOREAL_WINTER,
                ClimateAtmosphere.classify(52.0, 20.0, "PL", 100.0, true, -3.0, 70.0));
    }

    @Test
    void clampsCelestialTiltToEarthHemisphereBounds() {
        assertEquals(45.0f, ClimateAtmosphere.celestialTiltDegrees(45.0), 0.001f);
        assertEquals(-33.8f, ClimateAtmosphere.celestialTiltDegrees(-33.8), 0.001f);
        assertEquals(72.0f, ClimateAtmosphere.celestialTiltDegrees(85.0), 0.001f);
        assertEquals(-72.0f, ClimateAtmosphere.celestialTiltDegrees(-89.0), 0.001f);
        assertEquals(0.0f, ClimateAtmosphere.celestialTiltDegrees(Double.NaN), 0.001f);
    }

    @Test
    void mapsRoadAndShopPenaltiesAccurately() {
        assertTrue(RegionRoadIntel.isLeftHandTraffic("JP"));
        assertTrue(RegionRoadIntel.isLeftHandTraffic("GB"));
        assertFalse(RegionRoadIntel.isLeftHandTraffic("FR"));

        assertTrue(RegionRoadIntel.usesMph("US"));
        assertTrue(RegionRoadIntel.usesMph("GB"));
        assertFalse(RegionRoadIntel.usesMph("DE"));

        assertEquals("hangul", RegionRoadIntel.scriptKey("KR"));
        assertEquals("eu_blue", RegionRoadIntel.plateStyleId("FR"));
        assertEquals("mercosur", RegionRoadIntel.plateStyleId("BR"));

        assertEquals(0, SoloMatch.totalPenaltyPct(false, 0));
        assertEquals(15, SoloMatch.totalPenaltyPct(false, ShopItem.CLIMATE.bit()));
        assertEquals(35, SoloMatch.totalPenaltyPct(false, ShopItem.CLIMATE.bit() | ShopItem.ROADS.bit()));
        assertEquals(75, SoloMatch.totalPenaltyPct(false,
                ShopItem.CLIMATE.bit() | ShopItem.ROADS.bit() | ShopItem.TIMEZONE.bit()));
        assertEquals(85, SoloMatch.totalPenaltyPct(true,
                ShopItem.CLIMATE.bit() | ShopItem.ROADS.bit() | ShopItem.TIMEZONE.bit()));
        assertEquals(0.15, SoloMatch.scoreMultiplier(true,
                ShopItem.CLIMATE.bit() | ShopItem.ROADS.bit() | ShopItem.TIMEZONE.bit()), 0.0001);
    }
}
