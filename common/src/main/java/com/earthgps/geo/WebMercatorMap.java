package com.earthgps.geo;

public final class WebMercatorMap {
    public static final double MAX_LATITUDE = Math.toDegrees(Math.atan(Math.sinh(Math.PI)));

    private WebMercatorMap() {}

    public static double x(double longitude) {
        return (longitude + 180) / 360;
    }

    public static double y(double latitude) {
        double radians = Math.toRadians(Math.clamp(latitude, -MAX_LATITUDE, MAX_LATITUDE));
        double mercator = Math.log(Math.tan(Math.PI / 4 + radians / 2));
        return Math.clamp((1 - mercator / Math.PI) / 2, 0, 1);
    }

    public static double longitude(double x) {
        return Math.clamp(x, 0, 1) * 360 - 180;
    }

    public static double latitude(double y) {
        return Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * Math.clamp(y, 0, 1)))));
    }
}
