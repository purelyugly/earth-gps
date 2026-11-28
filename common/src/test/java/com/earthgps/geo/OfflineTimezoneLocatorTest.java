package com.earthgps.geo;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OfflineTimezoneLocatorTest {
    private static final Instant WINTER = Instant.parse("2026-01-15T12:00:00Z");
    private static final Instant SUMMER = Instant.parse("2026-07-15T12:00:00Z");

    @Test
    void loadsTimezonePolygonsResource() {
        assertTrue(OfflineTimezoneLocator.polygonCount() > 500, "Expected populated timezone polygon set");
    }

    @Test
    void resolvesMajorCitiesAndNonStandardOffsets() {
        // Moscow: permanent UTC+3
        var moscow = OfflineTimezoneLocator.resolve(55.7558, 37.6173, WINTER);
        assertEquals(3 * 3600, moscow.utcOffsetSeconds());

        // Yerevan: permanent UTC+4 (must NOT be merged with Moscow!)
        var yerevan = OfflineTimezoneLocator.resolve(40.1872, 44.5152, WINTER);
        assertEquals(4 * 3600, yerevan.utcOffsetSeconds());

        // India (Delhi): UTC+5:30
        var delhi = OfflineTimezoneLocator.resolve(28.6139, 77.2090, WINTER);
        assertEquals(5 * 3600 + 1800, delhi.utcOffsetSeconds());

        // Kathmandu: UTC+5:45
        var kathmandu = OfflineTimezoneLocator.resolve(27.7172, 85.3240, WINTER);
        assertEquals(5 * 3600 + 2700, kathmandu.utcOffsetSeconds());

        // Beijing: UTC+8
        var beijing = OfflineTimezoneLocator.resolve(39.9042, 116.4074, WINTER);
        assertEquals(8 * 3600, beijing.utcOffsetSeconds());

        // Tokyo: UTC+9
        var tokyo = OfflineTimezoneLocator.resolve(35.6762, 139.6503, WINTER);
        assertEquals(9 * 3600, tokyo.utcOffsetSeconds());

        // Tashkent: UTC+5
        var tashkent = OfflineTimezoneLocator.resolve(41.2995, 69.2401, WINTER);
        assertEquals(5 * 3600, tashkent.utcOffsetSeconds());
    }

    @Test
    void handlesDstAndNonDstDifferencesCorrectly() {
        // Paris: UTC+1 winter, UTC+2 summer
        assertEquals(3600, OfflineTimezoneLocator.resolve(48.8566, 2.3522, WINTER).utcOffsetSeconds());
        assertEquals(7200, OfflineTimezoneLocator.resolve(48.8566, 2.3522, SUMMER).utcOffsetSeconds());

        // Lagos (Nigeria): UTC+1 year-round (no DST)
        assertEquals(3600, OfflineTimezoneLocator.resolve(6.5244, 3.3792, WINTER).utcOffsetSeconds());
        assertEquals(3600, OfflineTimezoneLocator.resolve(6.5244, 3.3792, SUMMER).utcOffsetSeconds());

        // New York: UTC-5 winter, UTC-4 summer
        assertEquals(-5 * 3600, OfflineTimezoneLocator.resolve(40.7128, -74.0060, WINTER).utcOffsetSeconds());
        assertEquals(-4 * 3600, OfflineTimezoneLocator.resolve(40.7128, -74.0060, SUMMER).utcOffsetSeconds());

        // Sydney: UTC+11 in January (Southern Hemisphere summer), UTC+10 in July
        assertEquals(11 * 3600, OfflineTimezoneLocator.resolve(-33.8688, 151.2093, WINTER).utcOffsetSeconds());
        assertEquals(10 * 3600, OfflineTimezoneLocator.resolve(-33.8688, 151.2093, SUMMER).utcOffsetSeconds());
    }

    @Test
    void fallsBackCleanlyInOpenOcean() {
        var pacific = OfflineTimezoneLocator.resolve(0.0, -150.0, WINTER);
        assertNotNull(pacific.timezone());
        assertEquals(-10 * 3600, pacific.utcOffsetSeconds());
        assertTrue(!pacific.timezone().contains("/"), "Ocean fallback should not fake a city timezone name");

        // Every looked-up land zone ID must be accepted by JDK ZoneId
        String parisTz = OfflineTimezoneLocator.lookupZoneId(48.8566, 2.3522);
        assertNotNull(parisTz);
        assertNotNull(ZoneId.of(parisTz));
    }
}
