package com.earthgps.geo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CoordinateParserTest {
    @Test
    void parsesCoordinatePairsWithCommaOrSpace() {
        double[] comma = CoordinateParser.parseLatLon("41.312328, 69.256096");
        assertNotNull(comma);
        assertEquals(41.312328, comma[0], 1e-6);
        assertEquals(69.256096, comma[1], 1e-6);

        double[] space = CoordinateParser.parseLatLon("  -33.8688   151.2093 ");
        assertNotNull(space);
        assertEquals(-33.8688, space[0], 1e-6);
        assertEquals(151.2093, space[1], 1e-6);

        assertNull(CoordinateParser.parseLatLon("Tashkent Chorsu"));
        assertNull(CoordinateParser.parseLatLon("95.0, 10.0"));
        assertNull(CoordinateParser.parseLatLon("41.0, 181.0"));
        assertNull(CoordinateParser.parseLatLon(""));
    }
}
