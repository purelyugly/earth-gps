package com.earthgps.geo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DistanceCalculatorTest {
    @Test
    void scaleDividesBlocksToMeters() {
        DistanceCalculator.GeoPoint a = new DistanceCalculator.GeoPoint(0, 64, 0, 50.0, 10.0);
        DistanceCalculator.GeoPoint b = new DistanceCalculator.GeoPoint(200, 64, 0, 50.0, 10.001);

        DistanceCalculator.DistanceResult res = DistanceCalculator.calculate(a, b, 2.0);
        assertEquals(200.0, res.blocksHoriz(), 1e-6);
        assertEquals(100.0, res.realGroundMeters(), 1e-6);
    }

    @Test
    void haversineOneDegreeLatitudeApprox111Km() {
        double meters = DistanceCalculator.calculateHaversine(0.0, 0.0, 1.0, 0.0);
        assertEquals(111_195.0, meters, 200.0);
    }

    @Test
    void bearingAndCompassKeysMatchCardinals() {
        assertEquals("compass.n", DistanceCalculator.getCompassKey(DistanceCalculator.calculateBearing(50.0, 10.0, 51.0, 10.0)));
        assertEquals("compass.e", DistanceCalculator.getCompassKey(DistanceCalculator.calculateBearing(50.0, 10.0, 50.0, 11.0)));
        assertEquals("compass.s", DistanceCalculator.getCompassKey(DistanceCalculator.calculateBearing(50.0, 10.0, 49.0, 10.0)));
        assertEquals("compass.w", DistanceCalculator.getCompassKey(DistanceCalculator.calculateBearing(50.0, 10.0, 50.0, 9.0)));
    }

    @Test
    void formatMetersOrKmFormatsCorrectly() {
        assertEquals("250.5 m", DistanceCalculator.formatMetersOrKm(250.5));
        assertEquals("1.50 km", DistanceCalculator.formatMetersOrKm(1500.0));
    }

    @Test
    void formatLocalizedRoundsCleanlyByRangeAndLocale() {
        assertEquals(com.earthgps.i18n.LocalizedTestData.text("DistanceCalculatorTest.1"), DistanceCalculator.formatLocalized(12.4, "ru_ru"));
        assertEquals(com.earthgps.i18n.LocalizedTestData.text("DistanceCalculatorTest.2"), DistanceCalculator.formatLocalized(504.3, "ru_ru"));
        assertEquals(com.earthgps.i18n.LocalizedTestData.text("DistanceCalculatorTest.3"), DistanceCalculator.formatLocalized(1500.0, "ru_ru"));
        assertEquals(com.earthgps.i18n.LocalizedTestData.text("DistanceCalculatorTest.4"), DistanceCalculator.formatLocalized(14_200.0, "ru_ru"));
        assertEquals("12.4 m", DistanceCalculator.formatLocalized(12.4, "en_us"));
        assertEquals("504 m", DistanceCalculator.formatLocalized(504.3, "en_us"));
        assertEquals("1.5 km", DistanceCalculator.formatLocalized(1500.0, "en_us"));
    }
}
