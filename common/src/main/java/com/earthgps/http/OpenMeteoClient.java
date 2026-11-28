package com.earthgps.http;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.function.Supplier;

public final class OpenMeteoClient {
    private static final Logger LOGGER = LoggerFactory.getLogger(OpenMeteoClient.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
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

    private final Supplier<GeoHttpClient> httpClientSupplier;

    public OpenMeteoClient(GeoHttpClient httpClient) {
        this(() -> httpClient);
    }

    public OpenMeteoClient(Supplier<GeoHttpClient> httpClientSupplier) {
        this.httpClientSupplier = httpClientSupplier;
    }

    public Snapshot fetch(double lat, double lon) {
        GeoHttpClient client = httpClientSupplier != null ? httpClientSupplier.get() : null;
        if (client == null) {
            LOGGER.warn("Open-Meteo skipped: httpClient is not initialized");
            return null;
        }
        String url = String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.5f&longitude=%.5f"
                        + "&current=weather_code,temperature_2m,relative_humidity_2m,snowfall,snow_depth&daily=sunrise,sunset&timezone=auto&forecast_days=1",
                lat, lon);
        try {
            HttpResponse<String> resp = client.get(url, TIMEOUT, null);
            if (resp.statusCode() != 200) {
                LOGGER.warn("Open-Meteo returned HTTP {}", resp.statusCode());
                return null;
            }
            return parseResponse(resp.body());
        } catch (Exception e) {
            LOGGER.warn("Open-Meteo fetch failed: {}", GeoHttpClient.safeErrorMessage(e));
            return null;
        }
    }

    public static Snapshot parseResponse(String json) {
        if (json == null || json.isBlank()) return null;
        JsonElement parsed = JsonParser.parseString(json);
        if (!parsed.isJsonObject()) return null;
        JsonObject root = parsed.getAsJsonObject();

        int utcOffset = root.has("utc_offset_seconds") && root.get("utc_offset_seconds").isJsonPrimitive()
                ? root.get("utc_offset_seconds").getAsInt() : 0;
        String tz = root.has("timezone") && root.get("timezone").isJsonPrimitive()
                ? root.get("timezone").getAsString() : "UTC";
        double elevationM = root.has("elevation") && root.get("elevation").isJsonPrimitive()
                ? root.get("elevation").getAsDouble() : Double.NaN;

        int weatherMode = 0;
        double tempC = Double.NaN;
        double humidityPct = Double.NaN;
        boolean hasSnow = false;
        if (root.has("current") && root.get("current").isJsonObject()) {
            JsonObject cur = root.getAsJsonObject("current");
            if (cur.has("weather_code") && cur.get("weather_code").isJsonPrimitive()) {
                int wmo = cur.get("weather_code").getAsInt();
                weatherMode = wmoToWeather(wmo);
                if (isSnowWmoCode(wmo)) {
                    hasSnow = true;
                }
            }
            if (cur.has("temperature_2m") && cur.get("temperature_2m").isJsonPrimitive()) {
                tempC = cur.get("temperature_2m").getAsDouble();
            }
            if (cur.has("relative_humidity_2m") && cur.get("relative_humidity_2m").isJsonPrimitive()) {
                humidityPct = cur.get("relative_humidity_2m").getAsDouble();
            }
            if (cur.has("snowfall") && cur.get("snowfall").isJsonPrimitive()
                    && cur.get("snowfall").getAsDouble() > 0.0) {
                hasSnow = true;
            }
            if (cur.has("snow_depth") && cur.get("snow_depth").isJsonPrimitive()
                    && cur.get("snow_depth").getAsDouble() > 0.0) {
                hasSnow = true;
            }
        }

        int sunrise = DEFAULT_SUNRISE_MIN;
        int sunset = DEFAULT_SUNSET_MIN;
        if (root.has("daily") && root.get("daily").isJsonObject()) {
            JsonObject daily = root.getAsJsonObject("daily");
            sunrise = parseFirstTime(daily, "sunrise", DEFAULT_SUNRISE_MIN);
            sunset = parseFirstTime(daily, "sunset", DEFAULT_SUNSET_MIN);
        }
        return new Snapshot(utcOffset, tz, weatherMode, tempC, sunrise, sunset, hasSnow, elevationM, humidityPct);
    }

    public static boolean isSnowWmoCode(int wmoCode) {
        return (wmoCode >= 71 && wmoCode <= 77) || wmoCode == 85 || wmoCode == 86;
    }

    public static int wmoToWeather(int wmoCode) {
        if (wmoCode == 95 || wmoCode == 96 || wmoCode == 99) {
            return 2;
        }
        if ((wmoCode >= 51 && wmoCode <= 67)
                || (wmoCode >= 71 && wmoCode <= 77)
                || (wmoCode >= 80 && wmoCode <= 82)
                || (wmoCode >= 85 && wmoCode <= 86)) {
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

    public static int parseIsoMinuteOfDay(String iso, int fallback) {
        if (iso == null || iso.isBlank()) return fallback;
        int tIdx = iso.indexOf('T');
        if (tIdx < 0 || tIdx + 5 > iso.length()) return fallback;
        String hm = iso.substring(tIdx + 1);
        int colon = hm.indexOf(':');
        if (colon <= 0 || colon + 3 > hm.length()) return fallback;
        try {
            int h = Integer.parseInt(hm.substring(0, colon));
            int min = Integer.parseInt(hm.substring(colon + 1, colon + 3));
            if (h < 0 || h > 23 || min < 0 || min > 59) return fallback;
            return h * 60 + min;
        } catch (NumberFormatException e) {
            return fallback;
        }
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

    private static int parseFirstTime(JsonObject daily, String key, int fallback) {
        if (!daily.has(key) || !daily.get(key).isJsonArray()) return fallback;
        JsonArray arr = daily.getAsJsonArray(key);
        if (arr.isEmpty() || !arr.get(0).isJsonPrimitive()) return fallback;
        return parseIsoMinuteOfDay(arr.get(0).getAsString(), fallback);
    }
}
