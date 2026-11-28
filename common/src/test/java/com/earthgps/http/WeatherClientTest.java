package com.earthgps.http;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeatherClientTest {
    @Test
    void parsesMetNorwayCompactJsonResponse() {
        String json = """
                {
                  "type": "Feature",
                  "geometry": { "type": "Point", "coordinates": [69.2401, 41.2995, 455] },
                  "properties": {
                    "timeseries": [
                      {
                        "time": "2026-11-28T11:00:00Z",
                        "data": {
                          "instant": {
                            "details": {
                              "air_temperature": 14.3,
                              "relative_humidity": 61.5
                            }
                          },
                          "next_1_hours": {
                            "summary": { "symbol_code": "lightrain" }
                          }
                        }
                      },
                      {
                        "time": "2026-11-28T12:00:00Z",
                        "data": {
                          "instant": {
                            "details": {
                              "air_temperature": 12.0,
                              "relative_humidity": 70.0
                            }
                          },
                          "next_1_hours": {
                            "summary": { "symbol_code": "clearsky_day" }
                          }
                        }
                      }
                    ]
                  }
                }
                """;
        Instant at = Instant.parse("2026-11-28T11:30:00Z");
        WeatherClient.WeatherReading reading = WeatherClient.parseMetNorwayResponse(json, at);
        assertNotNull(reading);
        assertEquals(1, reading.weatherMode());
        assertEquals(14.3, reading.temperatureC(), 1e-6);
        assertEquals(61.5, reading.relativeHumidity(), 1e-6);
        assertEquals(455.0, reading.elevationMeters(), 1e-6);
        assertFalse(reading.hasSnow());

        WeatherClient.Snapshot snap = WeatherClient.buildSnapshot(41.2995, 69.2401, at, reading);
        assertNotNull(snap);
        assertEquals(18000, snap.utcOffsetSeconds());
        assertEquals(1, snap.weatherMode());
        assertEquals(14.3, snap.temperatureC(), 1e-6);
        assertTrue(snap.sunriseMin() >= 400 && snap.sunriseMin() <= 490);
        assertTrue(snap.sunsetMin() >= 960 && snap.sunsetMin() <= 1060);

        String snowJson = """
                {
                  "type": "Feature",
                  "geometry": { "type": "Point", "coordinates": [24.9384, 60.1699, 17] },
                  "properties": {
                    "timeseries": [
                      {
                        "time": "2026-11-28T11:00:00Z",
                        "data": {
                          "instant": { "details": { "air_temperature": -3.5, "relative_humidity": 88.0 } },
                          "next_6_hours": { "summary": { "symbol_code": "heavysnow" } }
                        }
                      }
                    ]
                  }
                }
                """;
        WeatherClient.WeatherReading snowReading = WeatherClient.parseMetNorwayResponse(snowJson, at);
        assertNotNull(snowReading);
        assertEquals(1, snowReading.weatherMode());
        assertTrue(snowReading.hasSnow());
    }

    @Test
    void mapsSunriseNoonSunsetMidnightWithRealDaylight() {
        int sunrise = 7 * 60;
        int sunset = 17 * 60;
        assertEquals(0, WeatherClient.realTimeToMinecraftTicks(sunrise, sunrise, sunset));
        assertEquals(6000, WeatherClient.realTimeToMinecraftTicks(12 * 60, sunrise, sunset));
        assertEquals(12000, WeatherClient.realTimeToMinecraftTicks(sunset, sunrise, sunset));
        assertEquals(18000, WeatherClient.realTimeToMinecraftTicks(0, sunrise, sunset));
    }

    @Test
    void mapsMetNorwaySymbolsToClearRainThunderAndSnow() {
        assertEquals(0, WeatherClient.symbolToWeather("clearsky_day"));
        assertEquals(0, WeatherClient.symbolToWeather("cloudy"));
        assertEquals(0, WeatherClient.symbolToWeather("fog"));
        assertEquals(1, WeatherClient.symbolToWeather("lightrain"));
        assertEquals(1, WeatherClient.symbolToWeather("heavysnowshowers_night"));
        assertEquals(1, WeatherClient.symbolToWeather("sleet"));
        assertEquals(2, WeatherClient.symbolToWeather("rainandthunder"));
        assertEquals(2, WeatherClient.symbolToWeather("heavysnowandthunder"));

        assertFalse(WeatherClient.isSnowSymbol("lightrain"));
        assertTrue(WeatherClient.isSnowSymbol("lightsnow"));
        assertTrue(WeatherClient.isSnowSymbol("sleetshowers_day"));
        assertTrue(WeatherClient.isSnowSymbol("heavysnowandthunder"));
    }

    @Test
    void formatsUtcOffsetsAndClockCleanly() {
        assertEquals("UTC", WeatherClient.formatUtcOffset(0));
        assertEquals("UTC+5", WeatherClient.formatUtcOffset(18000));
        assertEquals("UTC-4", WeatherClient.formatUtcOffset(-14400));
        assertEquals("UTC+5:30", WeatherClient.formatUtcOffset(19800));
        assertEquals("05:00", WeatherClient.formatLocalClock(0, 18000));
    }
}
