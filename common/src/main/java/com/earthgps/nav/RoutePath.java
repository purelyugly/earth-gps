package com.earthgps.nav;

import com.earthgps.geo.DistanceCalculator;

import java.util.ArrayList;
import java.util.List;

public final class RoutePath {
    public static final double WAYPOINT_REACH_RADIUS = 12.0;
    public static final double SEGMENT_SNAP_RADIUS = 10.0;

    public record Waypoint(int x, int z, double lat, double lon) {}
    public record Point2D(double x, double z) {}

    private final String destName;
    private final List<Waypoint> waypoints;
    private final double totalDistance;
    private int currentIndex;

    public RoutePath(String destName, List<Waypoint> waypoints, double totalDistance) {
        if (waypoints == null || waypoints.isEmpty()) {
            throw new IllegalArgumentException("Route must have at least one waypoint");
        }
        this.destName = destName;
        this.waypoints = List.copyOf(waypoints);
        this.totalDistance = totalDistance;
        this.currentIndex = 0;
    }

    public String destName() {
        return destName;
    }

    public double totalDistance() {
        return totalDistance;
    }

    public int currentIndex() {
        return currentIndex;
    }

    public List<Waypoint> waypoints() {
        return waypoints;
    }

    public Waypoint currentTarget() {
        return waypoints.get(currentIndex);
    }

    public Waypoint finalTarget() {
        return waypoints.get(waypoints.size() - 1);
    }

    public boolean advanceIfReached(double px, double pz) {
        int previous = currentIndex;
        int lastIdx = waypoints.size() - 1;

        for (int i = lastIdx - 1; i >= currentIndex; i--) {
            if (horizDist(px, pz, waypoints.get(i)) < WAYPOINT_REACH_RADIUS) {
                currentIndex = i + 1;
                return currentIndex != previous;
            }
        }

        for (int i = lastIdx - 1; i >= currentIndex; i--) {
            if (distanceToSegment(px, pz, waypoints.get(i), waypoints.get(i + 1)) <= SEGMENT_SNAP_RADIUS) {
                if (i + 1 > currentIndex) {
                    currentIndex = i + 1;
                    return true;
                }
                break;
            }
        }

        return false;
    }

    public List<Point2D> sampleAheadPoints(
            double px,
            double pz,
            double startOffsetBlocks,
            double maxDistanceBlocks,
            double stepBlocks
    ) {
        if (stepBlocks <= 0.1 || maxDistanceBlocks <= startOffsetBlocks) {
            return List.of();
        }

        List<Point2D> polyline = new ArrayList<>(waypoints.size() - currentIndex + 1);
        polyline.add(new Point2D(px, pz));
        for (int i = currentIndex; i < waypoints.size(); i++) {
            Waypoint wp = waypoints.get(i);
            polyline.add(new Point2D(wp.x() + 0.5, wp.z() + 0.5));
        }

        List<Point2D> samples = new ArrayList<>();
        double walked = 0.0;
        double nextSampleAt = startOffsetBlocks;

        for (int i = 0; i < polyline.size() - 1 && nextSampleAt <= maxDistanceBlocks; i++) {
            Point2D a = polyline.get(i);
            Point2D b = polyline.get(i + 1);
            double dx = b.x() - a.x();
            double dz = b.z() - a.z();
            double segLen = Math.hypot(dx, dz);
            if (segLen < 1e-6) continue;

            while (nextSampleAt <= walked + segLen && nextSampleAt <= maxDistanceBlocks) {
                double frac = (nextSampleAt - walked) / segLen;
                samples.add(new Point2D(a.x() + dx * frac, a.z() + dz * frac));
                nextSampleAt += stepBlocks;
            }
            walked += segLen;
        }
        return samples;
    }

    public double remainingMeters(double playerLat, double playerLon) {
        Waypoint current = waypoints.get(currentIndex);
        double meters = DistanceCalculator.calculateHaversine(playerLat, playerLon, current.lat(), current.lon());
        for (int i = currentIndex; i < waypoints.size() - 1; i++) {
            Waypoint a = waypoints.get(i);
            Waypoint b = waypoints.get(i + 1);
            meters += DistanceCalculator.calculateHaversine(a.lat(), a.lon(), b.lat(), b.lon());
        }
        return meters;
    }

    public static double horizDist(double px, double pz, Waypoint wp) {
        return Math.hypot(px - (wp.x() + 0.5), pz - (wp.z() + 0.5));
    }

    private static double distanceToSegment(double px, double pz, Waypoint a, Waypoint b) {
        double ax = a.x() + 0.5;
        double az = a.z() + 0.5;
        double bx = b.x() + 0.5;
        double bz = b.z() + 0.5;
        double dx = bx - ax;
        double dz = bz - az;
        double lenSq = dx * dx + dz * dz;
        if (lenSq < 1e-9) {
            return Math.hypot(px - ax, pz - az);
        }
        double t = Math.clamp(((px - ax) * dx + (pz - az) * dz) / lenSq, 0.0, 1.0);
        return Math.hypot(px - (ax + t * dx), pz - (az + t * dz));
    }
}
