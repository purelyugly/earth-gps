package com.earthgps.profile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerProfileTest {

    @Test
    void tracksRoundsMatchSummaryAndCountryMastery() {
        PlayerProfile p = new PlayerProfile();
        p.displayName = "Explorer";

        p.recordRound("CLASSIC", "JP", true, true, 5000, 120.0, 28, true, false);
        p.recordRound("CLASSIC", "JP", true, true, 4800, 1400.0, 35, false, false);
        p.recordRound("CLASSIC", "BR", true, false, 1200, 950_000.0, 72, false, true);
        p.recordRound("CLASSIC", "BR", true, false, 1800, 620_000.0, 61, false, false);
        p.recordMatchEnd("CLASSIC", "WORLD", 4, 12800, 0, "SOLO");

        assertEquals(1, p.lifetime.matchesPlayed);
        assertEquals(4, p.lifetime.roundsPlayed);
        assertEquals(1, p.lifetime.perfect5kRounds);
        assertEquals(1, p.lifetime.speedBonusPearls);
        assertEquals(1, p.lifetime.expansionsUsed);
        assertEquals(28, p.lifetime.fastestAccurateSeconds);
        assertEquals(3200, p.averageRoundPoints());
        assertEquals("CLASSIC", p.favoriteMode());
        assertEquals("WORLD", p.favoritePool());

        var best = p.bestCountries(5);
        assertEquals("JP", best.getFirst().getKey());
        assertEquals(1.0, best.getFirst().getValue().hitRate(), 0.001);

        var worst = p.worstCountries(5, List.of("JP"));
        assertEquals("BR", worst.getFirst().getKey());
        assertEquals(0.0, worst.getFirst().getValue().hitRate(), 0.001);
    }

    @Test
    void mergesTwoProfilesWithoutLosingStats() {
        PlayerProfile a = new PlayerProfile();
        a.recordRound("CLASSIC", "FR", true, true, 4900, 900.0, 30, true, false);
        a.recordMatchEnd("CLASSIC", "EUROPE", 1, 4900, 0, "WIN");

        PlayerProfile b = new PlayerProfile();
        b.recordRound("COUNTRY_STREAK", "FR", true, true, 4200, 8000.0, 20, false, false);
        b.recordMatchEnd("COUNTRY_STREAK", "WORLD", 5, 19000, 5, "SOLO");

        a.mergeFrom(b);

        assertEquals(2, a.lifetime.matchesPlayed);
        assertEquals(2, a.lifetime.roundsPlayed);
        assertEquals(20, a.lifetime.fastestAccurateSeconds);
        assertEquals(5, a.bestOverallStreak());
        assertEquals(2, a.countries.get("FR").seen);
        assertEquals(2, a.countries.get("FR").countryHits);
        assertEquals(1, a.modes.get("CLASSIC").wins);
        assertEquals(5, a.modes.get("COUNTRY_STREAK").bestStreak);
    }

    @Test
    void persistsRecoversFromBackupAndSupportsExportImport(@TempDir Path tempDir) throws Exception {
        Path profileFile = tempDir.resolve("player_profile.json");
        PlayerProfileStore store = new PlayerProfileStore(profileFile);

        PlayerProfile p = store.loadOrCreate("Alice");
        p.recordRound("CLASSIC", "IT", true, true, 4700, 2500.0, 40, false, false);
        p.recordMatchEnd("CLASSIC", "WORLD", 1, 4700, 0, "SOLO");
        assertTrue(store.save(p));

        // Second save creates .bak
        p.recordRound("CLASSIC", "IT", true, true, 5000, 50.0, 19, true, false);
        assertTrue(store.save(p));
        assertTrue(Files.isRegularFile(tempDir.resolve("player_profile.json.bak")));

        // Export to external file
        Path exported = tempDir.resolve("exported.json");
        assertTrue(store.exportTo(p, exported));

        // Corrupt primary file -> should recover from .bak
        Files.writeString(profileFile, "{ broken json", StandardCharsets.UTF_8);
        PlayerProfile recovered = store.loadOrCreate("Alice");
        assertEquals(1, recovered.lifetime.roundsPlayed);

        // Import Merge from exported
        var merged = store.importFrom(recovered, exported, true);
        assertTrue(merged.ok());
        assertEquals("earthgps.solo.profile.import_merged", merged.messageKey());
        assertEquals(3, merged.profile().lifetime.roundsPlayed);

        // Import Replace from exported
        var replaced = store.importFrom(merged.profile(), exported, false);
        assertTrue(replaced.ok());
        assertEquals("earthgps.solo.profile.import_replaced", replaced.messageKey());
        assertEquals(2, replaced.profile().lifetime.roundsPlayed);

        // Invalid import file rejected
        Path bad = tempDir.resolve("bad.json");
        Files.writeString(bad, "not json", StandardCharsets.UTF_8);
        assertFalse(store.importFrom(replaced.profile(), bad, true).ok());
    }
}
