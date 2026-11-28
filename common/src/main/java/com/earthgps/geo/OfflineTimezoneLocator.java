package com.earthgps.geo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class OfflineTimezoneLocator {
    private static final Logger LOGGER = LoggerFactory.getLogger(OfflineTimezoneLocator.class);
    private static final String RESOURCE_PATH = "/assets/earthgps/timezone_polygons.json";
    private static final int COASTAL_MARGIN = 18;
    private static final double COASTAL_MARGIN_SQ = COASTAL_MARGIN * COASTAL_MARGIN;

    public record TimezoneInfo(String timezone, int utcOffsetSeconds) {}

    private record Poly(
            String tzId,
            int minLon,
            int maxLon,
            int minLat,
            int maxLat,
            long bboxArea,
            int[] outer,
            int[][] holes
    ) {}

    private static final List<Poly> POLYGONS = loadPolygons();

    private OfflineTimezoneLocator() {}

    public static int polygonCount() {
        return POLYGONS.size();
    }

    public static String lookupZoneId(double lat, double lon) {
        if (!Double.isFinite(lat) || !Double.isFinite(lon) || POLYGONS.isEmpty()) {
            return null;
        }
        double normLon = wrapLon(lon);
        double x = normLon * 100.0;
        double y = Math.clamp(lat, -90.0, 90.0) * 100.0;
        int ix = (int) Math.round(x);
        int iy = (int) Math.round(y);

        String bestTz = null;
        long bestArea = Long.MAX_VALUE;
        for (Poly poly : POLYGONS) {
            if (ix < poly.minLon || ix > poly.maxLon || iy < poly.minLat || iy > poly.maxLat) continue;
            if (poly.bboxArea >= bestArea) continue;
            if (containsWithHoles(poly, x, y)) {
                bestTz = poly.tzId;
                bestArea = poly.bboxArea;
            }
        }
        if (bestTz != null) return bestTz;

        double bestDistSq = COASTAL_MARGIN_SQ;
        for (Poly poly : POLYGONS) {
            if (ix < poly.minLon - COASTAL_MARGIN || ix > poly.maxLon + COASTAL_MARGIN
                    || iy < poly.minLat - COASTAL_MARGIN || iy > poly.maxLat + COASTAL_MARGIN) {
                continue;
            }
            double dSq = minEdgeDistSq(poly.outer, x, y);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                bestTz = poly.tzId;
            }
        }
        return bestTz;
    }

    public static TimezoneInfo resolve(double lat, double lon, Instant at) {
        Instant instant = at != null ? at : Instant.now();
        String tzId = lookupZoneId(lat, lon);
        if (tzId != null) {
            try {
                ZoneId zone = ZoneId.of(tzId);
                int offset = zone.getRules().getOffset(instant).getTotalSeconds();
                return new TimezoneInfo(tzId, offset);
            } catch (Exception e) {
                LOGGER.debug("Unsupported ZoneId {}: {}", tzId, e.getMessage());
            }
        }
        int hours = Double.isFinite(lon) ? (int) Math.clamp(Math.round(wrapLon(lon) / 15.0), -12, 12) : 0;
        ZoneOffset offset = ZoneOffset.ofHours(hours);
        return new TimezoneInfo(hours == 0 ? "UTC" : offset.getId(), offset.getTotalSeconds());
    }

    private static boolean containsWithHoles(Poly poly, double px, double py) {
        if (!containsPoint(poly.outer, px, py)) return false;
        for (int[] hole : poly.holes) {
            if (containsPoint(hole, px, py)) return false;
        }
        return true;
    }

    private static boolean containsPoint(int[] c, double px, double py) {
        int n = c.length / 2;
        if (n < 3) return false;
        boolean inside = false;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = c[i * 2];
            double yi = c[i * 2 + 1];
            double xj = c[j * 2];
            double yj = c[j * 2 + 1];
            boolean intersect = ((yi > py) != (yj > py))
                    && (px < (xj - xi) * (py - yi) / (yj - yi) + xi);
            if (intersect) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static double minEdgeDistSq(int[] c, double px, double py) {
        int n = c.length / 2;
        if (n < 2) return Double.MAX_VALUE;
        double minSq = Double.MAX_VALUE;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double ax = c[j * 2];
            double ay = c[j * 2 + 1];
            double bx = c[i * 2];
            double by = c[i * 2 + 1];
            double dx = bx - ax;
            double dy = by - ay;
            double lenSq = dx * dx + dy * dy;
            double t = lenSq > 0.0 ? Math.clamp(((px - ax) * dx + (py - ay) * dy) / lenSq, 0.0, 1.0) : 0.0;
            double cx = ax + t * dx - px;
            double cy = ay + t * dy - py;
            double dSq = cx * cx + cy * cy;
            if (dSq < minSq) minSq = dSq;
        }
        return minSq;
    }

    private static double wrapLon(double lon) {
        double v = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
        return v == -180.0 && lon > 0.0 ? 180.0 : v;
    }

    private static List<Poly> loadPolygons() {
        List<Poly> out = new ArrayList<>(700);
        try (InputStream in = OfflineTimezoneLocator.class.getResourceAsStream(RESOURCE_PATH)) {
            if (in == null) {
                LOGGER.warn("Missing offline timezone polygons resource {}", RESOURCE_PATH);
                return List.of();
            }
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
                for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                    String tzId = entry.getKey().trim();
                    if (tzId.isEmpty() || !entry.getValue().isJsonArray()) continue;
                    JsonArray polyArr = entry.getValue().getAsJsonArray();
                    for (JsonElement polyEl : polyArr) {
                        if (!polyEl.isJsonArray()) continue;
                        JsonArray arr = polyEl.getAsJsonArray();
                        if (arr.isEmpty()) continue;
                        int[] outer;
                        int[][] holes;
                        if (arr.get(0).isJsonArray()) {
                            outer = parseRing(arr.get(0).getAsJsonArray());
                            if (outer == null) continue;
                            List<int[]> holeList = new ArrayList<>(Math.max(0, arr.size() - 1));
                            for (int h = 1; h < arr.size(); h++) {
                                if (!arr.get(h).isJsonArray()) continue;
                                int[] hr = parseRing(arr.get(h).getAsJsonArray());
                                if (hr != null) holeList.add(hr);
                            }
                            holes = holeList.toArray(new int[0][]);
                        } else {
                            outer = parseRing(arr);
                            if (outer == null) continue;
                            holes = new int[0][];
                        }
                        int minLon = Integer.MAX_VALUE, maxLon = Integer.MIN_VALUE;
                        int minLat = Integer.MAX_VALUE, maxLat = Integer.MIN_VALUE;
                        for (int i = 0; i < outer.length; i += 2) {
                            int lo = outer[i];
                            int la = outer[i + 1];
                            if (lo < minLon) minLon = lo;
                            if (lo > maxLon) maxLon = lo;
                            if (la < minLat) minLat = la;
                            if (la > maxLat) maxLat = la;
                        }
                        long area = Math.max(1L, (long) (maxLon - minLon + 1) * (long) (maxLat - minLat + 1));
                        out.add(new Poly(tzId, minLon, maxLon, minLat, maxLat, area, outer, holes));
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed loading offline timezone polygons: {}", e.getMessage());
            return List.of();
        }
        return List.copyOf(out);
    }

    private static int[] parseRing(JsonArray flat) {
        int len = flat.size();
        if (len < 6 || (len & 1) != 0) return null;
        int[] coords = new int[len];
        for (int i = 0; i < len; i++) {
            coords[i] = flat.get(i).getAsInt();
        }
        return coords;
    }
}
