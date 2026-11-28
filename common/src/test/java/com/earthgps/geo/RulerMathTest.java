package com.earthgps.geo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RulerMathTest {
    @Test
    void computesHorizontalVerticalAnd3DDistance() {
        var m = RulerMath.measure(0, 64, 0, 30, 104, -40, 1.0);
        assertEquals(50.0, m.horizMeters(), 1e-6);
        assertEquals(40.0, m.deltaY(), 1e-6);
        assertEquals(Math.hypot(50.0, 40.0), m.dist3DMeters(), 1e-6);
    }

    @Test
    void computesCardinalAzimuthsInMinecraftCoords() {
        assertEquals(0.0, RulerMath.measure(0, 0, 0, 0, 0, -10, 1.0).azimuthDegrees(), 1e-6);
        assertEquals("compass.n", RulerMath.measure(0, 0, 0, 0, 0, -10, 1.0).compassKey());

        assertEquals(90.0, RulerMath.measure(0, 0, 0, 10, 0, 0, 1.0).azimuthDegrees(), 1e-6);
        assertEquals("compass.e", RulerMath.measure(0, 0, 0, 10, 0, 0, 1.0).compassKey());

        assertEquals(180.0, RulerMath.measure(0, 0, 0, 0, 0, 10, 1.0).azimuthDegrees(), 1e-6);
        assertEquals("compass.s", RulerMath.measure(0, 0, 0, 0, 0, 10, 1.0).compassKey());

        assertEquals(270.0, RulerMath.measure(0, 0, 0, -10, 0, 0, 1.0).azimuthDegrees(), 1e-6);
        assertEquals("compass.w", RulerMath.measure(0, 0, 0, -10, 0, 0, 1.0).compassKey());
    }

    @Test
    void respectsWorldScaleAndVerticalOnlySegment() {
        var scaled = RulerMath.measure(0, 0, 0, 100, 0, 0, 2.0);
        assertEquals(50.0, scaled.horizMeters(), 1e-6);

        var vertical = RulerMath.measure(5, 10, 5, 5, 35, 5, 1.0);
        assertEquals(0.0, vertical.horizMeters(), 1e-6);
        assertEquals(25.0, vertical.deltaY(), 1e-6);
        assertEquals(90.0, vertical.slopeDegrees(), 1e-6);
    }

    @Test
    void sumsPolylineDistanceAcrossMultipleSegments() {
        double[][] pts = {
                {0, 64, 0},
                {30, 64, 0},
                {30, 74, -40}
        };
        var m = RulerMath.measurePolyline(pts, 1.0);
        assertEquals(70.0, m.horizMeters(), 1e-6);
        assertEquals(30.0 + Math.hypot(40.0, 10.0), m.dist3DMeters(), 1e-6);
        assertEquals(10.0, m.deltaY(), 1e-6);
        assertEquals(0.0, m.azimuthDegrees(), 1e-6);
        assertEquals("compass.n", m.compassKey());
    }
}
