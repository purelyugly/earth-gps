package com.earthgps.geo;

public final class RulerMath {
    public record Measurement(
            double horizMeters,
            double dist3DMeters,
            double deltaY,
            double slopeDegrees,
            double azimuthDegrees,
            String compassKey
    ) {}

    private RulerMath() {}

    public static Measurement measure(
            double ax, double ay, double az,
            double bx, double by, double bz,
            double worldScale
    ) {
        double dx = bx - ax;
        double dy = by - ay;
        double dz = bz - az;

        double scale = (Double.isFinite(worldScale) && worldScale > 0.0) ? worldScale : 1.0;
        double horizBlocks = Math.hypot(dx, dz);
        double blocks3D = Math.sqrt(dx * dx + dy * dy + dz * dz);

        double horizMeters = horizBlocks / scale;
        double dist3DMeters = blocks3D / scale;
        double deltaY = dy;
        double slopeDeg = horizBlocks > 1e-4
                ? Math.toDegrees(Math.atan2(dy, horizBlocks))
                : (Math.abs(dy) > 1e-4 ? (dy > 0.0 ? 90.0 : -90.0) : 0.0);

        double azimuth = horizBlocks > 1e-4
                ? (Math.toDegrees(Math.atan2(dx, -dz)) + 360.0) % 360.0
                : 0.0;
        String compassKey = DistanceCalculator.getCompassKey(azimuth);

        return new Measurement(horizMeters, dist3DMeters, deltaY, slopeDeg, azimuth, compassKey);
    }

    public static Measurement measurePolyline(double[][] points, double worldScale) {
        if (points == null || points.length < 2) {
            return new Measurement(0.0, 0.0, 0.0, 0.0, 0.0, "compass.n");
        }
        double scale = (Double.isFinite(worldScale) && worldScale > 0.0) ? worldScale : 1.0;
        double totalHoriz = 0.0;
        double total3D = 0.0;
        double lastDx = 0.0;
        double lastDz = 0.0;
        for (int i = 0; i < points.length - 1; i++) {
            double dx = points[i + 1][0] - points[i][0];
            double dy = points[i + 1][1] - points[i][1];
            double dz = points[i + 1][2] - points[i][2];
            double segH = Math.hypot(dx, dz);
            totalHoriz += segH;
            total3D += Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (segH > 1e-4) {
                lastDx = dx;
                lastDz = dz;
            }
        }
        double netDeltaY = points[points.length - 1][1] - points[0][1];
        double slopeDeg = totalHoriz > 1e-4
                ? Math.toDegrees(Math.atan2(netDeltaY, totalHoriz))
                : (Math.abs(netDeltaY) > 1e-4 ? (netDeltaY > 0.0 ? 90.0 : -90.0) : 0.0);
        double lastHoriz = Math.hypot(lastDx, lastDz);
        double azimuth = lastHoriz > 1e-4
                ? (Math.toDegrees(Math.atan2(lastDx, -lastDz)) + 360.0) % 360.0
                : 0.0;
        return new Measurement(
                totalHoriz / scale,
                total3D / scale,
                netDeltaY,
                slopeDeg,
                azimuth,
                DistanceCalculator.getCompassKey(azimuth)
        );
    }
}
