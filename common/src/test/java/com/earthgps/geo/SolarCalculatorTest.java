package com.earthgps.geo;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SolarCalculatorTest {
    @Test
    void computesEquinoxSunriseAndSunsetNearSixAndEighteen() {
        // Equator on March equinox at 0° longitude, UTC+0
        SolarCalculator.SunTimes eq = SolarCalculator.calculate(0.0, 0.0, LocalDate.of(2026, 3, 21), 0);
        assertTrue(Math.abs(eq.sunriseMin() - 360) <= 15, "Expected sunrise near 06:00, got " + eq.sunriseMin());
        assertTrue(Math.abs(eq.sunsetMin() - 1080) <= 15, "Expected sunset near 18:00, got " + eq.sunsetMin());
    }

    @Test
    void computesParisWinterAndSummerDayLengthAccurately() {
        // Paris in late December (UTC+1): sunrise ~08:40 (520), sunset ~16:55 (1015)
        SolarCalculator.SunTimes winter = SolarCalculator.calculate(48.8566, 2.3522, LocalDate.of(2026, 12, 21), 3600);
        assertTrue(winter.sunriseMin() >= 505 && winter.sunriseMin() <= 535, "Winter sunrise: " + winter.sunriseMin());
        assertTrue(winter.sunsetMin() >= 1000 && winter.sunsetMin() <= 1030, "Winter sunset: " + winter.sunsetMin());

        // Paris in late June (UTC+2): sunrise ~05:45 (345), sunset ~21:55 (1315)
        SolarCalculator.SunTimes summer = SolarCalculator.calculate(48.8566, 2.3522, LocalDate.of(2026, 6, 21), 7200);
        assertTrue(summer.sunriseMin() >= 330 && summer.sunriseMin() <= 360, "Summer sunrise: " + summer.sunriseMin());
        assertTrue(summer.sunsetMin() >= 1300 && summer.sunsetMin() <= 1335, "Summer sunset: " + summer.sunsetMin());
    }

    @Test
    void handlesPolarDayAndPolarNightWithoutCrashing() {
        // Tromso (69.65°N) in June -> midnight sun
        SolarCalculator.SunTimes polarDay = SolarCalculator.calculate(69.6492, 18.9553, LocalDate.of(2026, 6, 21), 7200);
        assertTrue(polarDay.sunsetMin() - polarDay.sunriseMin() > 1300);

        // Tromso in December -> polar night
        SolarCalculator.SunTimes polarNight = SolarCalculator.calculate(69.6492, 18.9553, LocalDate.of(2026, 12, 21), 3600);
        assertTrue(polarNight.sunsetMin() - polarNight.sunriseMin() <= 60);
    }
}
