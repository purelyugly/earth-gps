package com.earthgps.geo;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CoordinateParser {
    private static final Pattern COORDS_PATTERN = Pattern.compile(
            "^\\s*(-?\\d+(?:\\.\\d+)?)\\s*[,;\\s]+\\s*(-?\\d+(?:\\.\\d+)?)\\s*$"
    );

    private CoordinateParser() {}

    public static double[] parseLatLon(String raw) {
        if (raw == null) return null;
        Matcher m = COORDS_PATTERN.matcher(raw);
        if (!m.matches()) return null;
        try {
            double lat = Double.parseDouble(m.group(1));
            double lon = Double.parseDouble(m.group(2));
            if (lat >= -85.0 && lat <= 85.0 && lon >= -180.0 && lon <= 180.0) {
                return new double[]{lat, lon};
            }
        } catch (NumberFormatException ignored) {}
        return null;
    }
}
