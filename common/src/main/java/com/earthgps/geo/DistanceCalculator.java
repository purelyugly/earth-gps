package com.earthgps.geo;

import com.earthgps.i18n.LangBundle;
import java.util.Locale;

public final class DistanceCalculator {
    private static final LangBundle BUNDLE = new LangBundle();
    private static final String[] COMPASS_KEYS = {
            "compass.n", "compass.ne", "compass.e", "compass.se",
            "compass.s", "compass.sw", "compass.w", "compass.nw"
    };

    public record GeoPoint(double x, double y, double z, double lat, double lon) {}

    public record DistanceResult(
            double blocks3D,
            double blocksHoriz,
            double realGroundMeters,
            double gpsMeters,
            double azimuthDegrees,
            String compassDirKey
    ) {}

    private DistanceCalculator() {}

    public static DistanceResult calculate(GeoPoint a, GeoPoint b, double scale) {
        double dx = b.x() - a.x();
        double dy = b.y() - a.y();
        double dz = b.z() - a.z();

        double blocks3D = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double blocksHoriz = Math.hypot(dx, dz);
        double realGroundMeters = blocksHoriz / (scale > 0 ? scale : 1.0);

        double gpsMeters = calculateHaversine(a.lat(), a.lon(), b.lat(), b.lon());
        double azimuth = calculateBearing(a.lat(), a.lon(), b.lat(), b.lon());
        String compassKey = getCompassKey(azimuth);

        return new DistanceResult(blocks3D, blocksHoriz, realGroundMeters, gpsMeters, azimuth, compassKey);
    }

    public static double calculateHaversine(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double deltaPhi = Math.toRadians(lat2 - lat1);
        double deltaLambda = Math.toRadians(lon2 - lon1);

        double a = Math.sin(deltaPhi / 2.0) * Math.sin(deltaPhi / 2.0)
                + Math.cos(phi1) * Math.cos(phi2)
                * Math.sin(deltaLambda / 2.0) * Math.sin(deltaLambda / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));

        return MercatorProjection.EARTH_RADIUS * c;
    }

    public static double calculateBearing(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double deltaLambda = Math.toRadians(lon2 - lon1);

        double y = Math.sin(deltaLambda) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(deltaLambda);
        double theta = Math.toDegrees(Math.atan2(y, x));

        return (theta + 360.0) % 360.0;
    }

    public static String getCompassKey(double bearingDegrees) {
        double normalized = ((bearingDegrees % 360.0) + 360.0) % 360.0;
        int index = (int) Math.round(normalized / 45.0) % COMPASS_KEYS.length;
        return COMPASS_KEYS[index];
    }

    public static String formatMetersOrKm(double meters) {
        if (meters >= 1000.0) {
            return String.format(Locale.US, "%.2f km", meters / 1000.0);
        }
        return String.format(Locale.US, "%.1f m", meters);
    }

    public static String formatLocalized(double meters, String lang) {
        String language = LangBundle.normalizeLang(lang);
        String mUnit = BUNDLE.template(language, "earthgps.unit.m");
        String kmUnit = BUNDLE.template(language, "earthgps.unit.km");
        double safe = Math.max(0.0, meters);
        if (safe >= 10_000.0) {
            return String.format(Locale.US, "%.0f %s", safe / 1000.0, kmUnit);
        }
        if (safe >= 1000.0) {
            return String.format(Locale.US, "%.1f %s", safe / 1000.0, kmUnit);
        }
        if (safe >= 100.0) {
            return String.format(Locale.US, "%.0f %s", safe, mUnit);
        }
        return String.format(Locale.US, "%.1f %s", safe, mUnit);
    }
}
