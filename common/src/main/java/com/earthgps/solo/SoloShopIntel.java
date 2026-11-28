package com.earthgps.solo;

import com.earthgps.i18n.LangBundle;
import com.earthgps.geo.ClimateAtmosphere;
import com.earthgps.geo.OfflineTimezoneLocator;
import com.earthgps.http.GeoHttpClient;
import com.earthgps.http.WeatherClient;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Prepares per-round atmospheric classification and sanitized GeoGuessing shop intel (terrain, roads, signs, timezone).
 */
final class SoloShopIntel {
    private static final LangBundle BUNDLE = new LangBundle();
    private static final Logger LOGGER = LoggerFactory.getLogger(SoloShopIntel.class);
    private static final String OVERPASS_URL = "https://overpass-api.de/api/interpreter?data=";
    private static final List<String> REGION_SPOILERS = List.of((
            BUNDLE.template("en", "earthgps.search.region_terms") + "|"
                    + BUNDLE.template("ru", "earthgps.search.region_terms")).split("\\|"));

    record RoundIntel(
            int elevationMeters,
            String terrainKey,
            int tempC,
            ClimateAtmosphere.Profile climateProfile,
            boolean leftHandTraffic,
            boolean speedMph,
            String scriptKey,
            String plateStyleId,
            List<String> sanitizedSigns,
            int utcOffsetSeconds,
            double tzCenterLon
    ) {
        static final RoundIntel EMPTY = new RoundIntel(
                0, "plains", Integer.MIN_VALUE, ClimateAtmosphere.Profile.NONE,
                false, false, "latin", "white_std", List.of(), 0, 0.0);
    }

    private SoloShopIntel() {}

    static RoundIntel prepare(
            GeoHttpClient httpClient,
            WeatherClient weatherClient,
            WeatherClient.Snapshot existingWeather,
            double lat,
            double lon,
            String countryCode,
            String cityEn,
            String cityRu,
            String countryEn,
            String countryRu,
            boolean forceWinter
    ) {
        WeatherClient.Snapshot meteo = existingWeather;
        if (meteo == null && weatherClient != null) {
            meteo = weatherClient.fetch(lat, lon);
        }

        double elevD = meteo != null ? meteo.elevationMeters() : Double.NaN;
        double tempD = meteo != null ? meteo.temperatureC() : Double.NaN;
        double humD = meteo != null ? meteo.relativeHumidity() : Double.NaN;
        boolean hasSnow = forceWinter || (meteo != null && meteo.hasSnow());

        ClimateAtmosphere.Profile profile = ClimateAtmosphere.classify(
                lat, lon, countryCode, elevD, hasSnow, tempD, humD);

        int elev = Double.isFinite(elevD) ? (int) Math.round(elevD) : 0;
        int tempC = Double.isFinite(tempD) ? (int) Math.round(tempD) : Integer.MIN_VALUE;
        String terrainKey = classifyTerrain(elevD, countryCode);

        int utcOffset = meteo != null
                ? meteo.utcOffsetSeconds()
                : OfflineTimezoneLocator.resolve(lat, lon, java.time.Instant.now()).utcOffsetSeconds();
        double tzCenterLon = wrapLon((utcOffset / 3600.0) * 15.0);

        boolean lht = RegionRoadIntel.isLeftHandTraffic(countryCode);
        boolean mph = RegionRoadIntel.usesMph(countryCode);
        String script = RegionRoadIntel.scriptKey(countryCode);
        String plate = RegionRoadIntel.plateStyleId(countryCode);

        List<String> signs = fetchSanitizedSigns(httpClient, lat, lon, cityEn, cityRu, countryEn, countryRu);
        return new RoundIntel(elev, terrainKey, tempC, profile, lht, mph, script, plate, signs, utcOffset, tzCenterLon);
    }

    private static String classifyTerrain(double elevM, String countryCode) {
        if (Double.isFinite(elevM)) {
            if (elevM >= 1500.0) return "mountains";
            if (elevM >= 550.0) return "highland";
            if (elevM <= 35.0 && RegionRoadIntel.isIslandCountry(countryCode)) return "island";
            if (elevM <= 25.0) return "coast";
        } else if (RegionRoadIntel.isIslandCountry(countryCode)) {
            return "island";
        }
        return "plains";
    }

    private static List<String> fetchSanitizedSigns(
            GeoHttpClient httpClient,
            double lat,
            double lon,
            String cityEn,
            String cityRu,
            String countryEn,
            String countryRu
    ) {
        if (httpClient == null) return List.of();
        try {
            String ql = String.format(Locale.US,
                    "[out:json][timeout:4];(way[\"highway\"][\"name\"](around:220,%.6f,%.6f);"
                            + "nwr[\"shop\"][\"name\"](around:220,%.6f,%.6f);"
                            + "nwr[\"amenity\"][\"name\"](around:220,%.6f,%.6f););out tags 24;",
                    lat, lon, lat, lon, lat, lon);
            String url = OVERPASS_URL + URLEncoder.encode(ql, StandardCharsets.UTF_8);
            HttpResponse<String> resp = httpClient.get(url, Duration.ofSeconds(4), null);
            if (resp.statusCode() != 200) return List.of();

            JsonElement parsed = JsonParser.parseString(resp.body());
            if (!(parsed instanceof JsonObject root)) return List.of();
            if (!(root.get("elements") instanceof JsonArray elements)) return List.of();

            Set<String> unique = new LinkedHashSet<>();
            for (JsonElement el : elements) {
                if (!(el instanceof JsonObject obj)) continue;
                if (!(obj.get("tags") instanceof JsonObject tags)) continue;
                if (!tags.has("name") || tags.get("name").isJsonNull()) continue;
                String raw = tags.get("name").getAsString().trim();
                if (raw.length() < 2 || raw.length() > 42) continue;
                if (containsSpoiler(raw, cityEn, cityRu, countryEn, countryRu)) continue;
                unique.add(raw);
                if (unique.size() >= 3) break;
            }
            return List.copyOf(new ArrayList<>(unique));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (Exception e) {
            LOGGER.debug("Overpass sign intel skipped: {}", e.getMessage());
            return List.of();
        }
    }

    static boolean containsSpoiler(String text, String cityEn, String cityRu, String countryEn, String countryRu) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (String term : List.of(safe(cityEn), safe(cityRu), safe(countryEn), safe(countryRu))) {
            if (term.length() >= 3 && lower.contains(term)) return true;
        }
        for (String s : REGION_SPOILERS) {
            if (lower.contains(s)) return true;
        }
        return false;
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    private static double wrapLon(double lon) {
        double v = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
        return v;
    }
}
