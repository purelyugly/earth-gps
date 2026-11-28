package com.earthgps.geo;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

public final class SolarCalculator {
    private static final double SOLAR_ZENITH_RAD = Math.toRadians(90.833);

    public record SunTimes(int sunriseMin, int sunsetMin) {}

    private SolarCalculator() {}

    public static SunTimes calculate(double lat, double lon, Instant instant, int utcOffsetSeconds) {
        Instant at = instant != null ? instant : Instant.now();
        ZoneOffset offset = ZoneOffset.ofTotalSeconds(Math.clamp(utcOffsetSeconds, -64_800, 64_800));
        LocalDate localDate = at.atOffset(offset).toLocalDate();
        return calculate(lat, lon, localDate, utcOffsetSeconds);
    }

    public static SunTimes calculate(double lat, double lon, LocalDate localDate, int utcOffsetSeconds) {
        if (!Double.isFinite(lat) || !Double.isFinite(lon) || localDate == null) {
            return new SunTimes(360, 1080);
        }
        double clampedLat = Math.clamp(lat, -89.9, 89.9);
        int dayOfYear = localDate.getDayOfYear();
        int daysInYear = localDate.lengthOfYear();

        // NOAA fractional year approximation evaluated at local solar noon
        double gamma = (2.0 * Math.PI / daysInYear) * (dayOfYear - 1);
        double eqTimeMin = 229.18 * (0.000075
                + 0.001868 * Math.cos(gamma)
                - 0.032077 * Math.sin(gamma)
                - 0.014615 * Math.cos(2.0 * gamma)
                - 0.040849 * Math.sin(2.0 * gamma));

        double decl = 0.006918
                - 0.399912 * Math.cos(gamma)
                + 0.070257 * Math.sin(gamma)
                - 0.006758 * Math.cos(2.0 * gamma)
                + 0.000907 * Math.sin(2.0 * gamma)
                - 0.002697 * Math.cos(3.0 * gamma)
                + 0.00148 * Math.sin(3.0 * gamma);

        double latRad = Math.toRadians(clampedLat);
        double cosHa = (Math.cos(SOLAR_ZENITH_RAD) / (Math.cos(latRad) * Math.cos(decl)))
                - Math.tan(latRad) * Math.tan(decl);

        if (cosHa < -1.0) {
            return new SunTimes(1, 1439);
        }
        if (cosHa > 1.0) {
            return new SunTimes(700, 740);
        }

        double haDeg = Math.toDegrees(Math.acos(cosHa));
        double offsetMin = utcOffsetSeconds / 60.0;
        double solarNoonUtcMin = 720.0 - 4.0 * lon - eqTimeMin;
        double sunriseLocal = solarNoonUtcMin - 4.0 * haDeg + offsetMin;
        double sunsetLocal = solarNoonUtcMin + 4.0 * haDeg + offsetMin;

        int sr = (int) Math.round(wrapDayMinutes(sunriseLocal));
        int ss = (int) Math.round(wrapDayMinutes(sunsetLocal));
        if (ss <= sr + 30 || ss >= 1440) {
            return new SunTimes(360, 1080);
        }
        return new SunTimes(sr, ss);
    }

    private static double wrapDayMinutes(double minutes) {
        return ((minutes % 1440.0) + 1440.0) % 1440.0;
    }
}
