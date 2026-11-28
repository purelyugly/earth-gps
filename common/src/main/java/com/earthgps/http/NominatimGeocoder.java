package com.earthgps.http;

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
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public final class NominatimGeocoder {
    private static final Logger LOGGER = LoggerFactory.getLogger(NominatimGeocoder.class);

    public record GeoResult(double lat, double lon, String name, String displayName) {}

    public record ReverseResult(String displayName, String road, String district, String city,
                                String country, String countryCode) {
        public ReverseResult(String displayName, String road, String district, String city) {
            this(displayName, road, district, city, "", "");
        }

        public String shortLabel() {
            if (road != null && !road.isBlank()) {
                if (district != null && !district.isBlank()) {
                    return road + " · " + district;
                }
                return road;
            }
            if (district != null && !district.isBlank()) {
                return district;
            }
            return city != null ? city : "";
        }
    }

    public record InspectPlace(
            String name,
            String category,
            String road,
            String district,
            String city,
            String displayName,
            String wikiTag
    ) {
        public String addressLine() {
            StringBuilder sb = new StringBuilder();
            appendPart(sb, road);
            appendPart(sb, district);
            appendPart(sb, city);
            return sb.toString();
        }

        private static void appendPart(StringBuilder sb, String part) {
            if (part == null || part.isBlank()) return;
            if (sb.indexOf(part) >= 0) return;
            if (!sb.isEmpty()) sb.append(" · ");
            sb.append(part);
        }
    }

    private final GeoHttpClient httpClient;
    private final GeoCacheManager cache;

    public NominatimGeocoder(GeoHttpClient httpClient, GeoCacheManager cache) {
        this.httpClient = httpClient;
        this.cache = cache;
    }

    private String cacheLang(String lang) {
        return httpClient.services().current().geocoderUrl + "|" + lang;
    }

    public boolean allowsAutomaticAddresses() {
        return httpClient.services().allowsAutomaticAddresses();
    }

    public ReverseResult reverseAutomatically(double lat, double lon, String lang) {
        GeoCacheManager.CacheLookup<ReverseResult> cached = getCachedReverse(lat, lon, lang);
        return cached.hit() ? cached.value() : (allowsAutomaticAddresses() ? reverse(lat, lon, lang) : null);
    }

    public List<GeoResult> geocode(String query, String viewbox, String lang) throws Exception {
        Optional<List<GeoResult>> cached = cache.getSearch(query, viewbox, cacheLang(lang));
        if (cached.isPresent()) return cached.get();

        List<GeoResult> results;
        if (viewbox != null && !viewbox.isEmpty()) {
            results = doSearch(query, viewbox, true, 5, lang);
            if (results.isEmpty()) {
                results = doSearch(query, viewbox, false, 5, lang);
            }
        } else {
            results = doSearch(query, null, false, 5, lang);
        }

        cache.putSearch(query, viewbox, cacheLang(lang), results);
        return results;
    }

    public List<GeoResult> searchNearby(
            double centerLat,
            double centerLon,
            String query,
            int radiusMeters,
            int limit,
            String lang
    ) throws IOException, InterruptedException {
        double deltaLat = radiusMeters / 111320.0;
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(centerLat)));
        double deltaLon = radiusMeters / (111320.0 * cosLat);
        String viewbox = String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f",
                centerLon - deltaLon, centerLat + deltaLat,
                centerLon + deltaLon, centerLat - deltaLat);
        return doSearch(query, viewbox, true, limit, lang);
    }

    public ReverseResult reverse(double lat, double lon, String lang) {
        GeoCacheManager.CacheLookup<ReverseResult> cached = cache.getReverse(lat, lon, cacheLang(lang));
        if (cached.hit()) return cached.value();

        try {
            String url = String.format(Locale.US,
                    httpClient.services().geocoderEndpoint("reverse") + "?lat=%.7f&lon=%.7f&format=json&addressdetails=1",
                    lat, lon);

            HttpResponse<String> response = httpClient.getNominatim(url, Duration.ofSeconds(12), GeoHttpClient.acceptLanguageHeader(lang));
            int status = response.statusCode();
            if (status == 404) {
                cache.putReverse(lat, lon, cacheLang(lang), null);
                return null;
            }
            if (status != 200) {
                LOGGER.warn("Nominatim reverse API returned HTTP {}", status);
                return null;
            }

            JsonElement parsed = JsonParser.parseString(response.body());
            ReverseResult result = (parsed instanceof JsonObject json) ? parseReverse(json) : null;
            cache.putReverse(lat, lon, cacheLang(lang), result);
            return result;
        } catch (Exception e) {
            LOGGER.warn("Nominatim reverse failed at {}, {}: {}", lat, lon, e.getMessage());
            return null;
        }
    }

    public GeoCacheManager.CacheLookup<ReverseResult> getCachedReverse(double lat, double lon, String lang) {
        return cache.getReverse(lat, lon, cacheLang(lang));
    }

    public String reverseCountryCode(double lat, double lon) {
        ReverseResult r = reverse(lat, lon, "en");
        return r != null && r.countryCode() != null ? r.countryCode() : "";
    }

    public String reverseCountryName(double lat, double lon, String lang) {
        ReverseResult r = reverse(lat, lon, lang);
        return r != null && r.country() != null ? r.country() : "";
    }

    public InspectPlace reverseInspect(double lat, double lon, String lang) {
        try {
            String url = String.format(Locale.US,
                    httpClient.services().geocoderEndpoint("reverse") + "?lat=%.7f&lon=%.7f&format=json&addressdetails=1&extratags=1&zoom=18",
                    lat, lon);
            HttpResponse<String> response = httpClient.getNominatim(url, Duration.ofSeconds(12), GeoHttpClient.acceptLanguageHeader(lang));
            if (response.statusCode() != 200) {
                LOGGER.warn("Nominatim reverseInspect returned HTTP {}", response.statusCode());
                return null;
            }
            JsonElement parsed = JsonParser.parseString(response.body());
            if (!(parsed instanceof JsonObject json) || json.has("error")) return null;
            return parseInspect(json);
        } catch (Exception e) {
            LOGGER.warn("Nominatim reverseInspect failed at {}, {}: {}", lat, lon, e.getMessage());
            return null;
        }
    }

    private static InspectPlace parseInspect(JsonObject obj) {
        String name = nonNull(getString(obj, "name"));
        String type = nonNull(getString(obj, "type"));
        String category = nonNull(getString(obj, "category"));
        String displayName = nonNull(getString(obj, "display_name"));

        String road = "";
        String district = "";
        String city = "";
        String houseNumber = "";
        if (obj.get("address") instanceof JsonObject addr) {
            road = nonNull(firstNonBlank(addr, "road", "pedestrian", "square", "footway", "cycleway", "path"));
            houseNumber = nonNull(getString(addr, "house_number"));
            district = nonNull(firstNonBlank(addr, "district", "city_district", "suburb", "neighbourhood", "quarter"));
            city = nonNull(firstNonBlank(addr, "city", "town", "village", "hamlet", "municipality"));
        }
        if (!road.isEmpty() && !houseNumber.isEmpty()) {
            road = road + ", " + houseNumber;
        }

        String wikiTag = "";
        if (obj.get("extratags") instanceof JsonObject extra) {
            wikiTag = nonNull(getString(extra, "wikipedia"));
        }

        String catLabel = !type.isEmpty() && !"yes".equalsIgnoreCase(type) ? type : category;
        if (name.isEmpty() && road.isEmpty() && district.isEmpty() && city.isEmpty() && displayName.isEmpty()) {
            return null;
        }
        return new InspectPlace(name, catLabel, road, district, city, displayName, wikiTag);
    }

    private static String nonNull(String s) {
        return s != null ? s.trim() : "";
    }

    private static ReverseResult parseReverse(JsonObject obj) {
        if (obj == null || obj.has("error")) return null;

        String displayName = getString(obj, "display_name");
        String road = null;
        String district = null;
        String city = null;
        String country = "";
        String countryCode = "";

        if (obj.get("address") instanceof JsonObject addr) {
            road = firstNonBlank(addr, "road", "pedestrian", "square", "footway", "cycleway", "path");
            district = firstNonBlank(addr, "district", "city_district", "suburb", "neighbourhood", "quarter");
            city = firstNonBlank(addr, "city", "town", "village", "hamlet", "municipality");
            country = nonNull(getString(addr, "country"));
            countryCode = nonNull(getString(addr, "country_code")).toUpperCase(Locale.ROOT);
        }

        if (displayName == null && road == null && district == null && city == null) {
            return null;
        }
        return new ReverseResult(displayName, road, district, city, country, countryCode);
    }

    private List<GeoResult> doSearch(String query, String viewbox, boolean bounded, int limit, String lang)
            throws IOException, InterruptedException {
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(httpClient.services().geocoderEndpoint("search") + "?q=");
        sb.append(encoded).append("&format=json&limit=").append(limit).append("&addressdetails=1");

        if (viewbox != null && !viewbox.isEmpty()) {
            sb.append("&viewbox=").append(viewbox).append("&bounded=").append(bounded ? "1" : "0");
        }

        HttpResponse<String> response = httpClient.getNominatim(sb.toString(), Duration.ofSeconds(15), GeoHttpClient.acceptLanguageHeader(lang));
        if (response.statusCode() != 200) {
            throw new IOException("Nominatim API status HTTP " + response.statusCode());
        }

        JsonElement parsed = JsonParser.parseString(response.body());
        List<GeoResult> results = new ArrayList<>();
        if (!(parsed instanceof JsonArray array)) return results;

        for (JsonElement el : array) {
            if (!(el instanceof JsonObject obj)) continue;
            if (!obj.has("lat") || !obj.has("lon") || obj.get("lat").isJsonNull() || obj.get("lon").isJsonNull()) {
                continue;
            }
            double lat = obj.get("lat").getAsDouble();
            double lon = obj.get("lon").getAsDouble();
            String displayName = getString(obj, "display_name");
            if (displayName == null) displayName = query;
            String rawName = getString(obj, "name");
            String name = (rawName != null && !rawName.isBlank()) ? rawName : displayName.split(",")[0].trim();

            results.add(new GeoResult(lat, lon, name, displayName));
        }
        return results;
    }

    private static String firstNonBlank(JsonObject obj, String... keys) {
        for (String key : keys) {
            String value = getString(obj, key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String getString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) {
            return null;
        }
        return el.getAsString();
    }
}
