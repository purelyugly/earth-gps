package com.earthgps.http;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class OpenMeteoClientTest {
    @Test
    void parsesOpenMeteoJsonResponse() {
        String json = """
                {
                  "utc_offset_seconds": 18000,
                  "timezone": "Asia/Tashkent",
                  "current": { "weather_code": 61, "temperature_2m": 14.3 },
                  "daily": {
                    "sunrise": ["2026-11-23T07:20"],
                    "sunset": ["2026-11-23T17:00"]
                  }
                }
                """;
        OpenMeteoClient.Snapshot snap = OpenMeteoClient.parseResponse(json);
        assertNotNull(snap);
        assertEquals(18000, snap.utcOffsetSeconds());
        assertEquals("Asia/Tashkent", snap.timezone());
        assertEquals(1, snap.weatherMode());
        assertEquals(14.3, snap.temperatureC(), 1e-6);
        assertEquals(7 * 60 + 20, snap.sunriseMin());
        assertEquals(17 * 60, snap.sunsetMin());
        assertEquals(false, snap.hasSnow());

        String snowJson = """
                {
                  "utc_offset_seconds": 7200,
                  "timezone": "Europe/Helsinki",
                  "current": { "weather_code": 73, "temperature_2m": -3.5, "snowfall": 0.4, "snow_depth": 0.12 },
                  "daily": { "sunrise": ["2026-11-23T08:30"], "sunset": ["2026-11-23T15:30"] }
                }
                """;
        OpenMeteoClient.Snapshot snowSnap = OpenMeteoClient.parseResponse(snowJson);
        assertNotNull(snowSnap);
        assertEquals(true, snowSnap.hasSnow());
    }

    @Test
    void mapsSunriseNoonSunsetMidnightWithRealDaylight() {
        int sunrise = 7 * 60;  // 07:00
        int sunset = 17 * 60;  // 17:00 (10h day, 14h night)
        assertEquals(0, OpenMeteoClient.realTimeToMinecraftTicks(sunrise, sunrise, sunset));
        assertEquals(6000, OpenMeteoClient.realTimeToMinecraftTicks(12 * 60, sunrise, sunset));
        assertEquals(12000, OpenMeteoClient.realTimeToMinecraftTicks(sunset, sunrise, sunset));
        assertEquals(18000, OpenMeteoClient.realTimeToMinecraftTicks(0, sunrise, sunset));
    }

    @Test
    void mapsWmoWeatherCodesToClearRainThunder() {
        assertEquals(0, OpenMeteoClient.wmoToWeather(0));
        assertEquals(0, OpenMeteoClient.wmoToWeather(3));
        assertEquals(1, OpenMeteoClient.wmoToWeather(61));
        assertEquals(1, OpenMeteoClient.wmoToWeather(73));
        assertEquals(2, OpenMeteoClient.wmoToWeather(95));
        assertEquals(2, OpenMeteoClient.wmoToWeather(99));
    }

    @Test
    void formatsUtcOffsetsAndClockCleanly() {
        assertEquals("UTC", OpenMeteoClient.formatUtcOffset(0));
        assertEquals("UTC+5", OpenMeteoClient.formatUtcOffset(18000));
        assertEquals("UTC-4", OpenMeteoClient.formatUtcOffset(-14400));
        assertEquals("UTC+5:30", OpenMeteoClient.formatUtcOffset(19800));
        assertEquals("05:00", OpenMeteoClient.formatLocalClock(0, 18000));
    }
}
