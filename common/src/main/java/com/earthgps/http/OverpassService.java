package com.earthgps.http;

import com.earthgps.i18n.LangBundle;
import com.earthgps.geo.DistanceCalculator;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

public final class OverpassService {
    private static final LangBundle BUNDLE = new LangBundle();
    private static final Logger LOGGER = LoggerFactory.getLogger(OverpassService.class);
    private static final String OVERPASS_URL = "https://overpass-api.de/api/interpreter?data=";
    public static final int MIN_RADIUS = 200;
    public static final int MAX_RADIUS = 10000;
    private static final int OVERPASS_MAX_ELEMENTS = 250;

    public static final List<String> KNOWN_CATEGORIES = List.of(
            "cafe", "subway", "pharmacy", "park", "shop", "bank", "attraction", "hospital", "hotel", "school"
    );

    public record NearbyPOI(
            String name,
            String category,
            double lat,
            double lon,
            double distanceMeters,
            String compassKey
    ) {}

    private final GeoHttpClient httpClient;
    private final GeoCacheManager cache;
    private final NominatimGeocoder geocoder;

    public OverpassService(GeoHttpClient httpClient, GeoCacheManager cache, NominatimGeocoder geocoder) {
        this.httpClient = httpClient;
        this.cache = cache;
        this.geocoder = geocoder;
    }

    public List<NearbyPOI> findNearby(double centerLat, double centerLon, String categoryQuery, int radiusMeters, int limit, String lang) {
        int radius = Math.clamp(radiusMeters, MIN_RADIUS, MAX_RADIUS);
        Optional<List<GeoCacheManager.CachedPoi>> cached = cache.getNearby(centerLat, centerLon, categoryQuery, radius, lang);
        if (cached.isPresent()) {
            return rankAndSlice(cached.get(), centerLat, centerLon, categoryQuery, radius, limit);
        }

        List<GeoCacheManager.CachedPoi> rawPois = List.of();
        boolean hadTransientError = false;
        String osmFilter = resolveOverpassFilter(categoryQuery);

        if (osmFilter != null) {
            try {
                rawPois = searchOverpass(centerLat, centerLon, categoryQuery, osmFilter, radius, lang);
            } catch (Exception e) {
                hadTransientError = true;
                LOGGER.warn("Overpass search failed for '{}': {}", categoryQuery, e.getMessage());
            }
        }

        if (rawPois.isEmpty()) {
            try {
                rawPois = searchViaNominatim(centerLat, centerLon, categoryQuery, radius, lang);
                if (!rawPois.isEmpty() || osmFilter == null) {
                    hadTransientError = false;
                }
            } catch (Exception e) {
                hadTransientError = true;
                LOGGER.warn("Nominatim nearby fallback failed for '{}': {}", categoryQuery, e.getMessage());
            }
        }

        List<NearbyPOI> ranked = rankAndSlice(rawPois, centerLat, centerLon, categoryQuery, radius, Integer.MAX_VALUE);
        if (!hadTransientError || !ranked.isEmpty()) {
            List<GeoCacheManager.CachedPoi> toCache = ranked.stream()
                    .map(p -> new GeoCacheManager.CachedPoi(p.name(), p.lat(), p.lon()))
                    .toList();
            cache.putNearby(centerLat, centerLon, categoryQuery, radius, lang, toCache);
        }

        return ranked.size() > limit ? new ArrayList<>(ranked.subList(0, limit)) : ranked;
    }

    private List<GeoCacheManager.CachedPoi> searchOverpass(
            double centerLat,
            double centerLon,
            String categoryQuery,
            String osmFilter,
            int radius,
            String lang
    ) throws IOException, InterruptedException {
        String ql = String.format(Locale.US,
                "[out:json][timeout:10];nwr%s(around:%d,%.6f,%.6f);out center %d;",
                osmFilter, radius, centerLat, centerLon, OVERPASS_MAX_ELEMENTS);
        String url = OVERPASS_URL + URLEncoder.encode(ql, StandardCharsets.UTF_8);

        HttpResponse<String> response = httpClient.get(url, Duration.ofSeconds(12), null);
        if (response.statusCode() != 200) {
            throw new IOException("Overpass API returned HTTP " + response.statusCode());
        }

        JsonElement parsed = JsonParser.parseString(response.body());
        if (!(parsed instanceof JsonObject root)) return List.of();
        if (!(root.get("elements") instanceof JsonArray elements)) return List.of();

        List<GeoCacheManager.CachedPoi> list = new ArrayList<>();
        for (JsonElement el : elements) {
            if (!(el instanceof JsonObject obj)) continue;
            double lat;
            double lon;
            if (obj.has("lat") && obj.has("lon") && !obj.get("lat").isJsonNull() && !obj.get("lon").isJsonNull()) {
                lat = obj.get("lat").getAsDouble();
                lon = obj.get("lon").getAsDouble();
            } else if (obj.get("center") instanceof JsonObject center
                    && center.has("lat") && center.has("lon")
                    && !center.get("lat").isJsonNull() && !center.get("lon").isJsonNull()) {
                lat = center.get("lat").getAsDouble();
                lon = center.get("lon").getAsDouble();
            } else {
                continue;
            }
            list.add(new GeoCacheManager.CachedPoi(extractOverpassName(obj, categoryQuery, lang), lat, lon));
        }
        return list;
    }

    private List<GeoCacheManager.CachedPoi> searchViaNominatim(
            double centerLat,
            double centerLon,
            String categoryQuery,
            int radius,
            String lang
    ) throws IOException, InterruptedException {
        String term = resolveSearchTerms(categoryQuery);
        List<NominatimGeocoder.GeoResult> geoResults = geocoder.searchNearby(centerLat, centerLon, term, radius, 15, lang);
        List<GeoCacheManager.CachedPoi> list = new ArrayList<>(geoResults.size());
        for (NominatimGeocoder.GeoResult r : geoResults) {
            list.add(new GeoCacheManager.CachedPoi(r.name(), r.lat(), r.lon()));
        }
        return list;
    }

    private static List<NearbyPOI> rankAndSlice(
            List<GeoCacheManager.CachedPoi> raw,
            double centerLat,
            double centerLon,
            String categoryQuery,
            int radius,
            int limit
    ) {
        List<NearbyPOI> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        for (GeoCacheManager.CachedPoi poi : raw) {
            double dist = DistanceCalculator.calculateHaversine(centerLat, centerLon, poi.lat(), poi.lon());
            if (dist > radius) continue;

            String dedupKey = poi.name().toLowerCase(Locale.ROOT) + "|" + Math.round(poi.lat() * 1000) + "," + Math.round(poi.lon() * 1000);
            if (!seen.add(dedupKey)) continue;

            double bearing = DistanceCalculator.calculateBearing(centerLat, centerLon, poi.lat(), poi.lon());
            list.add(new NearbyPOI(poi.name(), categoryQuery, poi.lat(), poi.lon(), dist, DistanceCalculator.getCompassKey(bearing)));
        }

        list.sort(Comparator.comparingDouble(NearbyPOI::distanceMeters));
        return list.size() > limit ? new ArrayList<>(list.subList(0, limit)) : list;
    }

    private static String extractOverpassName(JsonObject obj, String fallback, String lang) {
        if (obj.get("tags") instanceof JsonObject tags) {
            String preferred = getTag(tags, "name:" + lang);
            if (preferred != null) return preferred;
            String generic = getTag(tags, "name");
            if (generic != null) return generic;
            String brand = getTag(tags, "brand");
            if (brand != null) return brand;
        }
        return fallback;
    }

    private static String getTag(JsonObject tags, String key) {
        JsonElement el = tags.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) return null;
        String value = el.getAsString();
        return value.isBlank() ? null : value;
    }

    static String normalizeCategory(String input) {
        String normalized = input.trim().toLowerCase(Locale.ROOT);
        for (String category : List.of("cafe", "subway", "pharmacy", "park", "shop", "bank", "attraction", "hospital", "hotel", "school")) {
            for (String lang : List.of("en", "ru")) {
                for (String alias : BUNDLE.template(lang, "earthgps.search.alias." + category).split("\\|")) {
                    if (normalized.equals(alias)) return category;
                }
            }
        }
        return normalized;
    }

    private static String resolveOverpassFilter(String input) {
        String key = normalizeCategory(input);
        return switch (key) {
            case "cafe" -> "[\"amenity\"~\"cafe|restaurant|fast_food\"]";
            case "subway" -> "[\"railway\"~\"station|subway_entrance\"]";
            case "pharmacy" -> "[\"amenity\"=\"pharmacy\"]";
            case "park" -> "[\"leisure\"=\"park\"][\"name\"]";
            case "shop" -> "[\"shop\"~\"supermarket|convenience|mall\"]";
            case "bank" -> "[\"amenity\"~\"bank|atm\"]";
            case "attraction" -> "[\"tourism\"~\"attraction|museum|monument|viewpoint\"][\"name\"]";
            case "hospital" -> "[\"amenity\"~\"hospital|clinic\"]";
            case "hotel" -> "[\"tourism\"~\"hotel|hostel\"]";
            case "school" -> "[\"amenity\"=\"school\"]";
            default -> null;
        };
    }

    private static String resolveSearchTerms(String input) {
        String key = normalizeCategory(input);
        return switch (key) {
            case "cafe" -> "cafe";
            case "subway" -> "metro";
            case "pharmacy" -> "pharmacy";
            case "park" -> "park";
            case "shop" -> "supermarket";
            case "bank" -> "bank";
            case "attraction" -> "museum";
            case "hospital" -> "hospital";
            case "hotel" -> "hotel";
            case "school" -> "school";
            default -> input;
        };
    }
}
