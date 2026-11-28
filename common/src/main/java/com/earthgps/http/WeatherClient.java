package com.earthgps.http;

import com.earthgps.geo.OfflineTimezoneLocator;
import com.earthgps.geo.SolarCalculator;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

public final class WeatherClient {
    private static final Logger LOGGER = LoggerFactory.getLogger(WeatherClient.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Duration MIN_CACHE_TTL = Duration.ofMinutes(10);
    private static final int MAX_CACHE_ENTRIES = 64;
    private static final int DEFAULT_SUNRISE_MIN = 360;
    private static final int DEFAULT_SUNSET_MIN = 1080;

    public record Snapshot(
            int utcOffsetSeconds,
            String timezone,
            int weatherMode,
            double temperatureC,
            int sunriseMin,
            int sunsetMin,
            boolean hasSnow,
            double elevationMeters,
            double relativeHumidity
    ) {
        public Snapshot(
                int utcOffsetSeconds,
                String timezone,
                int weatherMode,
                double temperatureC,
                int sunriseMin,
                int sunsetMin
        ) {
            this(utcOffsetSeconds, timezone, weatherMode, temperatureC, sunriseMin, sunsetMin, false, Double.NaN, Double.NaN);
        }

        public Snapshot(
                int utcOffsetSeconds,
                String timezone,
                int weatherMode,
                double temperatureC,
                int sunriseMin,
                int sunsetMin,
                boolean hasSnow
        ) {
            this(utcOffsetSeconds, timezone, weatherMode, temperatureC, sunriseMin, sunsetMin, hasSnow, Double.NaN, Double.NaN);
        }
    }

    public record WeatherReading(
            int weatherMode,
            double temperatureC,
            boolean hasSnow,
            double elevationMeters,
            double relativeHumidity
    ) {}

    private record CacheEntry(WeatherReading reading, Instant expiresAt, String lastModified) {}

    private final Supplier<GeoHttpClient> httpClientSupplier;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public WeatherClient(GeoHttpClient httpClient) {
        this(() -> httpClient);
    }

    public WeatherClient(Supplier<GeoHttpClient> httpClientSupplier) {
        this.httpClientSupplier = httpClientSupplier;
    }

    public Snapshot fetch(double lat, double lon) {
        return fetch(lat, lon, Instant.now());
    }

    Snapshot fetch(double lat, double lon, Instant now) {
        GeoHttpClient client = httpClientSupplier != null ? httpClientSupplier.get() : null;
        if (client == null) {
            LOGGER.warn("MET Norway weather skipped: httpClient is not initialized");
            return null;
        }
        String key = String.format(Locale.US, "%.3f,%.3f", lat, lon);
        CacheEntry cached = cache.get(key);
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return buildSnapshot(lat, lon, now, cached.reading());
        }

        // MET Norway Locationforecast TOS requires coordinates rounded to at most 4 decimal places
        String url = String.format(Locale.US,
                "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=%.4f&lon=%.4f",
                lat, lon);
        try {
            String ims = cached != null ? cached.lastModified() : null;
            HttpResponse<String> resp = client.getWeather(url, TIMEOUT, ims);
            int status = resp.statusCode();
            if (status == 304 && cached != null) {
                Instant nextExpiry = resolveExpiry(resp, now);
                String nextLm = resp.headers().firstValue("Last-Modified").orElse(cached.lastModified());
                cache.put(key, new CacheEntry(cached.reading(), nextExpiry, nextLm));
                return buildSnapshot(lat, lon, now, cached.reading());
            }
            if (status != 200) {
                LOGGER.warn("MET Norway weather returned HTTP {}", status);
                return null;
            }
            WeatherReading reading = parseMetNorwayResponse(resp.body(), now);
            if (reading == null) {
                return null;
            }
            if (cache.size() >= MAX_CACHE_ENTRIES) {
                cache.entrySet().removeIf(e -> !now.isBefore(e.getValue().expiresAt()));
                if (cache.size() >= MAX_CACHE_ENTRIES) {
                    cache.clear();
                }
            }
            Instant expiresAt = resolveExpiry(resp, now);
            String lastModified = resp.headers().firstValue("Last-Modified").orElse(null);
            cache.put(key, new CacheEntry(reading, expiresAt, lastModified));
            return buildSnapshot(lat, lon, now, reading);
        } catch (Exception e) {
            LOGGER.warn("MET Norway weather fetch failed: {}", GeoHttpClient.safeErrorMessage(e));
            return null;
        }
    }

    public static Snapshot buildSnapshot(double lat, double lon, Instant at, WeatherReading reading) {
        if (reading == null) return null;
        OfflineTimezoneLocator.TimezoneInfo tz = OfflineTimezoneLocator.resolve(lat, lon, at);
        SolarCalculator.SunTimes sun = SolarCalculator.calculate(lat, lon, at, tz.utcOffsetSeconds());
        return new Snapshot(
                tz.utcOffsetSeconds(),
                tz.timezone(),
                reading.weatherMode(),
                reading.temperatureC(),
                sun.sunriseMin(),
                sun.sunsetMin(),
                reading.hasSnow(),
                reading.elevationMeters(),
                reading.relativeHumidity()
        );
    }

    public static WeatherReading parseMetNorwayResponse(String json, Instant now) {
        if (json == null || json.isBlank()) return null;
        JsonElement parsed = JsonParser.parseString(json);
        if (!parsed.isJsonObject()) return null;
        JsonObject root = parsed.getAsJsonObject();

        double elevationM = Double.NaN;
        if (root.has("geometry") && root.get("geometry").isJsonObject()) {
            JsonObject geom = root.getAsJsonObject("geometry");
            if (geom.has("coordinates") && geom.get("coordinates").isJsonArray()) {
                JsonArray coords = geom.getAsJsonArray("coordinates");
                if (coords.size() >= 3 && coords.get(2).isJsonPrimitive()) {
                    elevationM = coords.get(2).getAsDouble();
                }
            }
        }

        if (!root.has("properties") || !root.get("properties").isJsonObject()) return null;
        JsonObject props = root.getAsJsonObject("properties");
        if (!props.has("timeseries") || !props.get("timeseries").isJsonArray()) return null;
        JsonArray series = props.getAsJsonArray("timeseries");
        if (series.isEmpty()) return null;

        JsonObject currentEntry = selectCurrentEntry(series, now);
        if (currentEntry == null || !currentEntry.has("data") || !currentEntry.get("data").isJsonObject()) {
            return null;
        }
        JsonObject data = currentEntry.getAsJsonObject("data");

        double tempC = Double.NaN;
        double humidityPct = Double.NaN;
        if (data.has("instant") && data.get("instant").isJsonObject()) {
            JsonObject instantObj = data.getAsJsonObject("instant");
            if (instantObj.has("details") && instantObj.get("details").isJsonObject()) {
                JsonObject details = instantObj.getAsJsonObject("details");
                if (details.has("air_temperature") && details.get("air_temperature").isJsonPrimitive()) {
                    tempC = details.get("air_temperature").getAsDouble();
                }
                if (details.has("relative_humidity") && details.get("relative_humidity").isJsonPrimitive()) {
                    humidityPct = details.get("relative_humidity").getAsDouble();
                }
            }
        }

        String symbolCode = extractSymbolCode(data);
        int weatherMode = symbolToWeather(symbolCode);
        boolean hasSnow = isSnowSymbol(symbolCode);
        return new WeatherReading(weatherMode, tempC, hasSnow, elevationM, humidityPct);
    }

    private static JsonObject selectCurrentEntry(JsonArray series, Instant now) {
        JsonObject fallback = null;
        JsonObject best = null;
        for (JsonElement el : series) {
            if (!el.isJsonObject()) continue;
            JsonObject entry = el.getAsJsonObject();
            if (fallback == null) fallback = entry;
            if (now == null || !entry.has("time") || !entry.get("time").isJsonPrimitive()) {
                continue;
            }
            try {
                Instant ts = Instant.parse(entry.get("time").getAsString());
                if (!ts.isAfter(now)) {
                    best = entry;
                } else {
                    break;
                }
            } catch (Exception ignored) {
            }
        }
        return best != null ? best : fallback;
    }

    private static String extractSymbolCode(JsonObject data) {
        for (String window : new String[]{"next_1_hours", "next_6_hours", "next_12_hours"}) {
            if (data.has(window) && data.get(window).isJsonObject()) {
                JsonObject block = data.getAsJsonObject(window);
                if (block.has("summary") && block.get("summary").isJsonObject()) {
                    JsonObject summary = block.getAsJsonObject("summary");
                    if (summary.has("symbol_code") && summary.get("symbol_code").isJsonPrimitive()) {
                        return summary.get("symbol_code").getAsString();
                    }
                }
            }
        }
        return "";
    }

    private static Instant resolveExpiry(HttpResponse<?> resp, Instant now) {
        Instant minExpiry = now.plus(MIN_CACHE_TTL);
        String header = resp.headers().firstValue("Expires").orElse("");
        if (!header.isBlank()) {
            try {
                Instant parsed = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                if (parsed.isAfter(minExpiry)) {
                    return parsed;
                }
            } catch (DateTimeParseException ignored) {
            }
        }
        return minExpiry;
    }

    public static boolean isSnowSymbol(String symbolCode) {
        if (symbolCode == null || symbolCode.isBlank()) return false;
        String lower = symbolCode.toLowerCase(Locale.ROOT);
        return lower.contains("snow") || lower.contains("sleet");
    }

    public static int symbolToWeather(String symbolCode) {
        if (symbolCode == null || symbolCode.isBlank()) return 0;
        String lower = symbolCode.toLowerCase(Locale.ROOT);
        if (lower.contains("thunder")) {
            return 2;
        }
        if (lower.contains("rain") || lower.contains("snow") || lower.contains("sleet")) {
            return 1;
        }
        return 0;
    }

    public static int realTimeToMinecraftTicks(double localMinuteOfDay, int sunriseMin, int sunsetMin) {
        double m = ((localMinuteOfDay % 1440.0) + 1440.0) % 1440.0;
        int sr = sunriseMin;
        int ss = sunsetMin;
        if (sr < 0 || ss <= sr + 30 || ss >= 1440) {
            sr = DEFAULT_SUNRISE_MIN;
            ss = DEFAULT_SUNSET_MIN;
        }
        double dayLen = ss - sr;
        double nightLen = 1440.0 - dayLen;
        double ticks;
        if (m >= sr && m < ss) {
            ticks = ((m - sr) / dayLen) * 12_000.0;
        } else {
            double sinceSunset = m >= ss ? (m - ss) : (m + 1440.0 - ss);
            ticks = 12_000.0 + (sinceSunset / nightLen) * 12_000.0;
        }
        return (int) Math.floorMod(Math.round(ticks), 24_000L);
    }

    public static String formatUtcOffset(int utcOffsetSeconds) {
        if (utcOffsetSeconds == 0) return "UTC";
        char sign = utcOffsetSeconds >= 0 ? '+' : '-';
        int abs = Math.abs(utcOffsetSeconds);
        int hours = abs / 3600;
        int mins = (abs % 3600) / 60;
        if (mins == 0) {
            return "UTC" + sign + hours;
        }
        return String.format(Locale.US, "UTC%c%d:%02d", sign, hours, mins);
    }

    public static String formatLocalClock(long epochSeconds, int utcOffsetSeconds) {
        long localSec = Math.floorMod(epochSeconds + utcOffsetSeconds, 86_400L);
        int h = (int) (localSec / 3600L);
        int m = (int) ((localSec % 3600L) / 60L);
        return String.format(Locale.US, "%02d:%02d", h, m);
    }
}
