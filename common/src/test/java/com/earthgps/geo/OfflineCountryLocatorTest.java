package com.earthgps.geo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OfflineCountryLocatorTest {

    @Test
    void loadsBundledCountryPolygonsAndResolvesMajorCities() {
        assertTrue(OfflineCountryLocator.polygonCount() > 500, "Expected bundled country polygons");

        assertEquals("RU", OfflineCountryLocator.lookupIso2(55.7558, 37.6173));
        assertEquals("JP", OfflineCountryLocator.lookupIso2(35.6762, 139.6503));
        assertEquals("FR", OfflineCountryLocator.lookupIso2(48.8566, 2.3522));
        assertEquals("US", OfflineCountryLocator.lookupIso2(40.7128, -74.0060));
        assertEquals("IT", OfflineCountryLocator.lookupIso2(41.9028, 12.4964));
        assertEquals("OM", OfflineCountryLocator.lookupIso2(23.5880, 58.3829));
        assertEquals("BR", OfflineCountryLocator.lookupIso2(-22.9068, -43.1729));
        assertEquals("AU", OfflineCountryLocator.lookupIso2(-33.8688, 151.2093));
        assertEquals("NO", OfflineCountryLocator.lookupIso2(59.9139, 10.7522));
    }

    @Test
    void returnsNullForOpenOceanAndInvalidCoords() {
        assertNull(OfflineCountryLocator.lookupIso2(0.0, -140.0));
        assertNull(OfflineCountryLocator.lookupIso2(Double.NaN, 10.0));
        assertNull(OfflineCountryLocator.lookupIso2(10.0, Double.POSITIVE_INFINITY));
    }

    @Test
    void formatsLocalizedCountryNames() {
        String en = OfflineCountryLocator.localizedCountryName("JP", "en_us");
        String ru = OfflineCountryLocator.localizedCountryName("JP", "ru_ru");
        assertEquals("Japan", en);
        assertFalse(ru.isBlank());
        assertEquals(com.earthgps.i18n.LocalizedTestData.text("OfflineCountryLocatorTest.1"), ru);
    }
}
