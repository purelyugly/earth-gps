package com.earthgps.nav;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoutePathTest {
    @Test
    void doesNotCollapseUShapedBridgeDetour() {
        RoutePath path = new RoutePath("Across River", List.of(
                new RoutePath.Waypoint(50, 0, 55.750, 37.611),
                new RoutePath.Waypoint(100, 0, 55.750, 37.612),
                new RoutePath.Waypoint(100, 40, 55.751, 37.612),
                new RoutePath.Waypoint(50, 40, 55.751, 37.611),
                new RoutePath.Waypoint(0, 40, 55.751, 37.610)
        ), 240.0);

        assertFalse(path.advanceIfReached(0.0, 0.0));
        assertEquals(0, path.currentIndex());
        assertEquals(50, path.currentTarget().x());
        assertEquals(0, path.currentTarget().z());
    }

    @Test
    void skipsBypassedWaypointsWhenPhysicallyReachingForwardWaypoint() {
        RoutePath path = new RoutePath("Dest", List.of(
                new RoutePath.Waypoint(0, 0, 55.750, 37.610),
                new RoutePath.Waypoint(50, 0, 55.750, 37.611),
                new RoutePath.Waypoint(100, 0, 55.750, 37.612),
                new RoutePath.Waypoint(150, 0, 55.750, 37.613),
                new RoutePath.Waypoint(200, 0, 55.750, 37.614)
        ), 200.0);

        assertTrue(path.advanceIfReached(148.0, 2.0));
        assertEquals(4, path.currentIndex());
        assertEquals(200, path.currentTarget().x());
    }

    @Test
    void snapsForwardWhenWalkingOntoForwardRouteSegment() {
        RoutePath path = new RoutePath("Dest", List.of(
                new RoutePath.Waypoint(0, 0, 55.750, 37.610),
                new RoutePath.Waypoint(100, 0, 55.750, 37.612),
                new RoutePath.Waypoint(200, 0, 55.750, 37.614)
        ), 200.0);

        assertTrue(path.advanceIfReached(150.0, 4.0));
        assertEquals(2, path.currentIndex());
    }

    @Test
    void remainingMetersUsesGeodesicDistance() {
        RoutePath path = new RoutePath("Dest", List.of(
                new RoutePath.Waypoint(0, 0, 0.0, 0.0),
                new RoutePath.Waypoint(0, -100000, 1.0, 0.0)
        ), 111_195.0);

        double remaining = path.remainingMeters(0.0, 0.0);
        assertEquals(111_195.0, remaining, 250.0);
    }

    @Test
    void particleWindowSlidesAheadAsPlayerWalksLongRoute() {
        RoutePath path = new RoutePath("Long Route", List.of(
                new RoutePath.Waypoint(50, 0, 55.750, 37.611),
                new RoutePath.Waypoint(150, 0, 55.750, 37.613),
                new RoutePath.Waypoint(250, 0, 55.750, 37.615),
                new RoutePath.Waypoint(300, 0, 55.750, 37.616)
        ), 300.0);

        List<RoutePath.Point2D> startSamples = path.sampleAheadPoints(0.0, 0.5, 2.0, 55.0, 2.0);
        assertFalse(startSamples.isEmpty());
        assertTrue(startSamples.get(0).x() >= 2.0 && startSamples.get(0).x() <= 5.0);
        assertTrue(startSamples.get(startSamples.size() - 1).x() >= 53.0);

        path.advanceIfReached(155.0, 0.5);
        List<RoutePath.Point2D> midSamples = path.sampleAheadPoints(155.0, 0.5, 2.0, 55.0, 2.0);
        assertFalse(midSamples.isEmpty());
        assertTrue(midSamples.get(0).x() >= 157.0);
        assertTrue(midSamples.get(midSamples.size() - 1).x() >= 208.0);

        path.advanceIfReached(260.0, 0.5);
        List<RoutePath.Point2D> endSamples = path.sampleAheadPoints(260.0, 0.5, 2.0, 55.0, 2.0);
        assertFalse(endSamples.isEmpty());
        assertTrue(endSamples.get(endSamples.size() - 1).x() <= 300.5);
        assertTrue(endSamples.get(endSamples.size() - 1).x() >= 298.0);
    }
}
