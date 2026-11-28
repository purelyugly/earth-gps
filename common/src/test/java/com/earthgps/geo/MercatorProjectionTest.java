package com.earthgps.geo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MercatorProjectionTest {
    @Test
    void originMapsToZeroZero() {
        MercatorProjection proj = new MercatorProjection(55.7558, 37.6173, 1.0);
        MercatorProjection.BlockPos2D pos = proj.toMinecraft(55.7558, 37.6173);
        assertEquals(0, pos.x());
        assertEquals(0, pos.z());
    }

    @Test
    void roundTripPreservesCoordinates() {
        MercatorProjection proj = new MercatorProjection(55.7558, 37.6173, 1.5);
        double targetLat = 55.7610;
        double targetLon = 37.6250;

        double x = proj.xForLon(targetLon);
        double z = proj.zForLat(targetLat);
        MercatorProjection.GpsCoords back = proj.toGps(x, z);

        assertEquals(targetLat, back.lat(), 1e-6);
        assertEquals(targetLon, back.lon(), 1e-6);
    }

    @Test
    void cardinalDirectionsMatchMinecraftAxes() {
        MercatorProjection proj = new MercatorProjection(50.0, 10.0, 1.0);
        MercatorProjection.BlockPos2D north = proj.toMinecraft(50.01, 10.0);
        MercatorProjection.BlockPos2D east = proj.toMinecraft(50.0, 10.01);

        assertTrue(north.z() < 0);
        assertTrue(east.x() > 0);
    }

    @Test
    void scaleMultipliesBlockDistance() {
        MercatorProjection proj1 = new MercatorProjection(50.0, 10.0, 1.0);
        MercatorProjection proj2 = new MercatorProjection(50.0, 10.0, 2.0);

        double x1 = proj1.xForLon(10.01);
        double x2 = proj2.xForLon(10.01);

        assertEquals(x1 * 2.0, x2, 1e-6);
    }

    @Test
    void rejectsPoleOriginAndNonPositiveScale() {
        assertThrows(IllegalArgumentException.class, () -> new MercatorProjection(90.0, 0.0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new MercatorProjection(-90.0, 0.0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new MercatorProjection(50.0, 181.0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new MercatorProjection(50.0, 10.0, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new MercatorProjection(50.0, 10.0, -1.0));
    }

    @Test
    void mercatorClampsExtremeLatitudesToFiniteValues() {
        assertTrue(Double.isFinite(MercatorProjection.mercatorYM(90.0)));
        assertTrue(Double.isFinite(MercatorProjection.mercatorYM(-90.0)));
    }
}
