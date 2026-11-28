package com.earthgps.solo;

import com.earthgps.geo.MercatorProjection.GpsCoords;
import com.earthgps.http.GeoHttpClient;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Resolves a real, street-snapped, building-dense land generation point inside a catalog settlement
 * via Overpass API before triggering Arnis terrain generation (avoiding bridges, water, and empty shores).
 */
final class SoloLocationResolver {
    private static final Logger LOGGER = LoggerFactory.getLogger(SoloLocationResolver.class);
    private static final String OVERPASS_URL = "https://overpass-api.de/api/interpreter?data=";
    private static final int MIN_BUILDINGS = 6;
    private static final int MIN_NEARBY_BUILDINGS = 3;
    private static final int ATTEMPTS = 3;

    private SoloLocationResolver() {}

    static GpsCoords resolveStreetPoint(GeoHttpClient httpClient, SoloLocationCatalog.Entry entry, long pointSeed) {
        Random rng = new Random(pointSeed);
        if (httpClient == null) {
            return new GpsCoords(entry.lat(), entry.lon());
        }

        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            GpsCoords candidate = attempt < 2
                    ? jitter(entry, rng, attempt == 0 ? 0.65 : 0.35)
                    : new GpsCoords(entry.lat(), entry.lon());
            try {
                GpsCoords snapped = trySnapAndValidate(httpClient, candidate, rng);
                if (snapped != null) {
                    return snapped;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                LOGGER.debug("Overpass street snap failed for {} (attempt {}): {}", entry.id(), attempt + 1, e.getMessage());
            }
        }
        // Safe fallback: exact curated urban center rather than blind jitter that may land in water
        return new GpsCoords(entry.lat(), entry.lon());
    }

    private static GpsCoords trySnapAndValidate(GeoHttpClient httpClient, GpsCoords center, Random rng)
            throws Exception {
        String ql = String.format(Locale.US,
                "[out:json][timeout:6];(way[\"highway\"~\"^(primary|secondary|tertiary|residential|living_street|unclassified|pedestrian)$\"][!\"bridge\"][!\"tunnel\"](around:380,%.6f,%.6f);"
                        + "way[\"building\"](around:240,%.6f,%.6f););out center 55;",
                center.lat(), center.lon(), center.lat(), center.lon());
        String url = OVERPASS_URL + URLEncoder.encode(ql, StandardCharsets.UTF_8);

        HttpResponse<String> response = httpClient.get(url, Duration.ofSeconds(7), null);
        if (response.statusCode() != 200) {
            return null;
        }

        JsonElement parsed = JsonParser.parseString(response.body());
        if (!(parsed instanceof JsonObject root)) return null;
        if (!(root.get("elements") instanceof JsonArray elements)) return null;

        List<double[]> roads = new ArrayList<>();
        List<double[]> buildings = new ArrayList<>();
        for (JsonElement el : elements) {
            if (!(el instanceof JsonObject obj)) continue;
            if (!(obj.get("center") instanceof JsonObject c)) continue;
            if (!c.has("lat") || !c.has("lon") || c.get("lat").isJsonNull() || c.get("lon").isJsonNull()) continue;
            double ptLat = c.get("lat").getAsDouble();
            double ptLon = c.get("lon").getAsDouble();
            JsonObject tags = obj.get("tags") instanceof JsonObject t ? t : null;
            if (tags != null && tags.has("highway")) {
                roads.add(new double[]{ptLat, ptLon});
            } else if (tags != null && tags.has("building")) {
                buildings.add(new double[]{ptLat, ptLon});
            }
        }

        if (roads.isEmpty() || buildings.size() < MIN_BUILDINGS) {
            return null;
        }

        double bLat = 0.0;
        double bLon = 0.0;
        for (double[] b : buildings) {
            bLat += b[0];
            bLon += b[1];
        }
        double clusterLat = bLat / buildings.size();
        double clusterLon = bLon / buildings.size();

        // Keep only roads that actually have multiple buildings nearby (~160m) to avoid docks/seafront piers
        double maxDegSq = (0.16 / 111.32) * (0.16 / 111.32);
        List<double[]> denseRoads = new ArrayList<>();
        for (double[] r : roads) {
            int near = 0;
            for (double[] b : buildings) {
                if (sqDist(r[0], r[1], b[0], b[1]) <= maxDegSq) {
                    near++;
                    if (near >= MIN_NEARBY_BUILDINGS) break;
                }
            }
            if (near >= MIN_NEARBY_BUILDINGS) denseRoads.add(r);
        }
        if (denseRoads.isEmpty()) return null;

        denseRoads.sort(Comparator.comparingDouble(r -> sqDist(r[0], r[1], clusterLat, clusterLon)));
        int pickRange = Math.min(3, denseRoads.size());
        double[] chosen = denseRoads.get(rng.nextInt(pickRange));
        return new GpsCoords(chosen[0], chosen[1]);
    }

    private static GpsCoords jitter(SoloLocationCatalog.Entry entry, Random rng, double maxFraction) {
        double distKm = entry.radiusKm() * maxFraction * Math.sqrt(rng.nextDouble());
        double angle = rng.nextDouble() * Math.PI * 2.0;
        double dLat = (distKm / 111.32) * Math.sin(angle);
        double cosLat = Math.max(0.15, Math.cos(Math.toRadians(entry.lat())));
        double dLon = (distKm / (111.32 * cosLat)) * Math.cos(angle);
        return new GpsCoords(
                Math.clamp(entry.lat() + dLat, -85.0, 85.0),
                Math.clamp(entry.lon() + dLon, -180.0, 180.0));
    }

    private static double sqDist(double aLat, double aLon, double bLat, double bLon) {
        double dx = aLon - bLon;
        double dy = aLat - bLat;
        return dx * dx + dy * dy;
    }
}
