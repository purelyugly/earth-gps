package com.earthgps.geo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WebMercatorMapTest {
    @Test
    void matchesSlippyMapTileBoundaries() {
        assertEquals(0.5, WebMercatorMap.x(0), 1e-12);
        assertEquals(0.5, WebMercatorMap.y(0), 1e-12);
        assertEquals(0.25, WebMercatorMap.y(66.51326044311186), 1e-12);
        assertEquals(0, WebMercatorMap.y(90), 1e-12);
        assertEquals(1, WebMercatorMap.y(-90), 1e-12);
    }

    @Test
    void markersRoundTripThroughMapCoordinates() {
        assertEquals(144.9631, WebMercatorMap.longitude(WebMercatorMap.x(144.9631)), 1e-10);
        assertEquals(-37.8136, WebMercatorMap.latitude(WebMercatorMap.y(-37.8136)), 1e-10);
    }
}
