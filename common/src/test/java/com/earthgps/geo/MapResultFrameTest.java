package com.earthgps.geo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MapResultFrameTest {
    @Test
    void nearbyCitiesAreSeparatedAndFitInsideTheResultViewport() {
        MapResultFrame frame = MapResultFrame.fit(490, 239, 41.01, 28.97, true, 38.42, 27.14);
        double dx = Math.abs(WebMercatorMap.x(28.97) - WebMercatorMap.x(27.14)) * frame.worldPixels();
        double dy = Math.abs(WebMercatorMap.y(41.01) - WebMercatorMap.y(38.42)) * frame.worldPixels();

        assertFalse(frame.wraps());
        assertTrue(dx > 50 && dx < 490);
        assertTrue(dy > 50 && dy < 239);
    }

    @Test
    void nearbyPointsAcrossTheAntimeridianFrameTheShortRoute() {
        MapResultFrame frame = MapResultFrame.fit(490, 239, 0, 179.9, true, 0, -179.9);

        assertTrue(frame.wraps());
        assertEquals(1, frame.centerX(), 1e-12);
        assertTrue(frame.worldPixels() > 100_000);
    }

    @Test
    void anExactGuessStillHasAFiniteZoom() {
        MapResultFrame frame = MapResultFrame.fit(490, 239, 41.01, 28.97, true, 41.01, 28.97);

        assertTrue(Double.isFinite(frame.worldPixels()));
        assertTrue(frame.worldPixels() > 490);
    }
}
