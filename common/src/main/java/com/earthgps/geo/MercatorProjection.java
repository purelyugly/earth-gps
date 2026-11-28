package com.earthgps.geo;

public final class MercatorProjection {
    public static final double EARTH_RADIUS = 6_371_000.0;
    public static final double MAX_MERCATOR_LAT = 85.05112878;

    public record BlockPos2D(int x, int z) {}
    public record GpsCoords(double lat, double lon) {}

    private final double originLat;
    private final double originLon;
    private final double scale;
    private final double k;
    private final double originMercY;

    public MercatorProjection(double originLat, double originLon, double scale) {
        if (!Double.isFinite(originLat) || Math.abs(originLat) > MAX_MERCATOR_LAT) {
            throw new IllegalArgumentException("originLat out of valid Mercator range [-85.05, 85.05]: " + originLat);
        }
        if (!Double.isFinite(originLon) || Math.abs(originLon) > 180.0) {
            throw new IllegalArgumentException("originLon out of range [-180, 180]: " + originLon);
        }
        if (!Double.isFinite(scale) || scale <= 0.0) {
            throw new IllegalArgumentException("scale must be positive and finite: " + scale);
        }

        this.originLat = originLat;
        this.originLon = originLon;
        this.scale = scale;
        this.k = scale * Math.cos(Math.toRadians(originLat));
        this.originMercY = mercatorYM(originLat);
    }

    public static double clampLat(double latDeg) {
        return Math.clamp(latDeg, -MAX_MERCATOR_LAT, MAX_MERCATOR_LAT);
    }

    public static double mercatorYM(double latDeg) {
        double safeLat = clampLat(latDeg);
        return EARTH_RADIUS * Math.log(Math.tan(Math.PI / 4.0 + Math.toRadians(safeLat) / 2.0));
    }

    public double xForLon(double lon) {
        return EARTH_RADIUS * Math.toRadians(lon - this.originLon) * this.k;
    }

    public double zForLat(double lat) {
        return -(mercatorYM(lat) - this.originMercY) * this.k;
    }

    public double lonForX(double x) {
        return this.originLon + Math.toDegrees(x / (EARTH_RADIUS * this.k));
    }

    public double latForZ(double z) {
        double y = this.originMercY - (z / this.k);
        return Math.toDegrees(2.0 * Math.atan(Math.exp(y / EARTH_RADIUS)) - Math.PI / 2.0);
    }

    public BlockPos2D toMinecraft(double lat, double lon) {
        return new BlockPos2D((int) Math.round(xForLon(lon)), (int) Math.round(zForLat(lat)));
    }

    public GpsCoords toGps(double x, double z) {
        return new GpsCoords(latForZ(z), lonForX(x));
    }

    public double getOriginLat() {
        return originLat;
    }

    public double getOriginLon() {
        return originLon;
    }

    public double getScale() {
        return scale;
    }
}
