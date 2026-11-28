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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fast offline point-in-polygon ISO-2 country lookup using simplified Natural Earth 50m polygons.
 * Also supplies indexed country outlines and visual label anchors for overview map rendering.
 */
public final class OfflineCountryLocator {
    private static final Logger LOGGER = LoggerFactory.getLogger(OfflineCountryLocator.class);
    private static final String RESOURCE_PATH = "/assets/earthgps/country_polygons.json";
    private static final int COASTAL_MARGIN = 18; // 0.18 deg (~18 km) tolerance for simplified 50m coastlines
    private static final double COASTAL_MARGIN_SQ = COASTAL_MARGIN * COASTAL_MARGIN;

    private record Poly(String iso2, int minLon, int maxLon, int minLat, int maxLat, long bboxArea, int[] coords) {}
    public record CountryAnchor(String iso2, double lat, double lon, long areaScore) {}

    private static final List<Poly> POLYGONS = loadPolygons();
    private static final List<CountryAnchor> ANCHORS = buildAnchors(POLYGONS);

    private OfflineCountryLocator() {}

    public static int polygonCount() {
        return POLYGONS.size();
    }

    public static List<CountryAnchor> countryAnchors() {
        return ANCHORS;
    }

    /**
     * Returns uppercase ISO-2 country code (e.g. "FR", "JP", "RU") or null if point is outside polygons.
     */
    public static String lookupIso2(double lat, double lon) {
        if (!Double.isFinite(lat) || !Double.isFinite(lon) || POLYGONS.isEmpty()) return null;
        double x = lon * 100.0;
        double y = lat * 100.0;
        int ix = (int) Math.round(x);
        int iy = (int) Math.round(y);

        String bestIso = null;
        long bestArea = Long.MAX_VALUE;

        for (Poly poly : POLYGONS) {
            if (ix < poly.minLon || ix > poly.maxLon || iy < poly.minLat || iy > poly.maxLat) continue;
            if (poly.bboxArea >= bestArea) continue;
            if (containsPoint(poly.coords, x, y)) {
                bestIso = poly.iso2;
                bestArea = poly.bboxArea;
            }
        }
        if (bestIso != null) return bestIso;

        // Coastal fallback for harbors, piers, and small islands clipped by 50m polygon simplification
        double bestDistSq = COASTAL_MARGIN_SQ;
        for (Poly poly : POLYGONS) {
            if (ix < poly.minLon - COASTAL_MARGIN || ix > poly.maxLon + COASTAL_MARGIN
                    || iy < poly.minLat - COASTAL_MARGIN || iy > poly.maxLat + COASTAL_MARGIN) {
                continue;
            }
            double dSq = minEdgeDistSq(poly.coords, x, y);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                bestIso = poly.iso2;
            }
        }
        return bestIso;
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

    public static String localizedCountryName(String iso2, String lang) {
        if (iso2 == null || iso2.isBlank()) return "";
        String code = iso2.trim().toUpperCase(Locale.ROOT);
        Locale displayLocale = (lang != null && lang.toLowerCase(Locale.ROOT).startsWith("ru"))
                ? Locale.forLanguageTag("ru")
                : Locale.ENGLISH;
        String name = Locale.of("", code).getDisplayCountry(displayLocale);
        return (name == null || name.isBlank()) ? code : name;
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

    private static List<Poly> loadPolygons() {
        List<Poly> out = new ArrayList<>(1700);
        try (InputStream in = OfflineCountryLocator.class.getResourceAsStream(RESOURCE_PATH)) {
            if (in == null) {
                LOGGER.warn("Missing offline country polygons resource {}", RESOURCE_PATH);
                return List.of();
            }
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
                for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                    String iso = entry.getKey().trim().toUpperCase(Locale.ROOT);
                    if (iso.length() != 2 || !entry.getValue().isJsonArray()) continue;
                    JsonArray polyArr = entry.getValue().getAsJsonArray();
                    for (JsonElement polyEl : polyArr) {
                        if (!polyEl.isJsonArray()) continue;
                        JsonArray flat = polyEl.getAsJsonArray();
                        int len = flat.size();
                        if (len < 6 || (len & 1) != 0) continue;
                        int[] coords = new int[len];
                        int minLon = Integer.MAX_VALUE, maxLon = Integer.MIN_VALUE;
                        int minLat = Integer.MAX_VALUE, maxLat = Integer.MIN_VALUE;
                        for (int i = 0; i < len; i += 2) {
                            int lo = flat.get(i).getAsInt();
                            int la = flat.get(i + 1).getAsInt();
                            coords[i] = lo;
                            coords[i + 1] = la;
                            if (lo < minLon) minLon = lo;
                            if (lo > maxLon) maxLon = lo;
                            if (la < minLat) minLat = la;
                            if (la > maxLat) maxLat = la;
                        }
                        long area = Math.max(1L, (long) (maxLon - minLon + 1) * (long) (maxLat - minLat + 1));
                        out.add(new Poly(iso, minLon, maxLon, minLat, maxLat, area, coords));
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed loading offline country polygons: {}", e.getMessage());
            return List.of();
        }
        return List.copyOf(out);
    }

    private static List<CountryAnchor> buildAnchors(List<Poly> polys) {
        Map<String, Poly> largest = new LinkedHashMap<>();
        Map<String, Long> totalArea = new LinkedHashMap<>();
        for (Poly p : polys) {
            totalArea.merge(p.iso2, p.bboxArea, Long::sum);
            Poly prev = largest.get(p.iso2);
            if (prev == null || p.bboxArea > prev.bboxArea) {
                largest.put(p.iso2, p);
            }
        }
        List<CountryAnchor> out = new ArrayList<>(largest.size());
        for (Map.Entry<String, Poly> entry : largest.entrySet()) {
            Poly main = entry.getValue();
            double lon = ((main.minLon + main.maxLon) * 0.5) / 100.0;
            double lat = ((main.minLat + main.maxLat) * 0.5) / 100.0;
            out.add(new CountryAnchor(entry.getKey(), lat, lon, totalArea.getOrDefault(entry.getKey(), main.bboxArea)));
        }
        return List.copyOf(out);
    }
}
