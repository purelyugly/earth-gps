package com.earthgps.solo;

import com.earthgps.geo.MercatorProjection.GpsCoords;
import com.earthgps.net.SoloRoundPayloads.ArenaSize;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.LocationPool;
import com.earthgps.net.SoloRoundPayloads.MatchConfig;
import com.earthgps.net.SoloRoundPayloads.MovementRule;
import com.earthgps.net.SoloRoundPayloads.RoundResult;
import com.earthgps.net.SoloRoundPayloads.SoloEvent;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;

import static com.earthgps.net.SoloRoundPayloads.ROUNDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoloMatchTest {
    @Test
    void rotatesThroughAllCitiesAcrossMatchesBeforeUsingTheOldestAgain() {
        int poolSize = SoloLocationCatalog.forPool(LocationPool.WORLD).size();
        assertTrue(poolSize >= 300);
        var history = new ArrayList<String>();
        int sessionsNeeded = (poolSize / ROUNDS) + 3;
        for (int session = 0; session < sessionsNeeded; session++) {
            var match = new SoloMatch(List.copyOf(history));
            for (int round = 0; round < ROUNDS; round++) {
                String city = match.currentLocation();
                int idx = history.indexOf(city);
                if (history.size() < poolSize - 2) {
                    assertEquals(-1, idx, "Unexpected repeat before exhausting catalog: " + city + " at " + history.size() + "/" + poolSize);
                } else if (idx >= 0) {
                    assertTrue(idx < 25, "Repeated city was not among oldest: idx=" + idx);
                }
                history.remove(city);
                history.add(city);
                match.record(match.generationTarget(false), null);
            }
        }
        assertEquals(poolSize, history.size());
    }

    @Test
    void backgroundAndForegroundPreparationUseTheSameDistinctLocations() {
        var match = new SoloMatch(java.util.List.of());
        var seen = new HashSet<GpsCoords>();
        for (int i = 0; i < ROUNDS; i++) {
            var current = match.generationTarget(false);
            var next = i + 1 < ROUNDS ? match.generationTarget(true) : null;
            assertTrue(seen.add(current));
            match.record(current, current);
            if (next != null) assertEquals(next, match.generationTarget(false));
        }

        assertEquals(ROUNDS, match.completed());
        assertEquals(25_000, RoundResult.total(match.results()));
    }

    @Test
    void failedSpawnCanBeReplacedWithoutChangingCompletedResultsOrFollowingLocations() {
        var match = new SoloMatch(java.util.List.of());
        var first = match.generationTarget(false);
        match.record(first, first);
        var rejected = match.generationTarget(false);
        var third = match.generationTarget(true);

        match.replaceCurrentLocation(java.util.List.of());
        var replacement = match.generationTarget(false);
        assertNotEquals(rejected, replacement);
        assertNotEquals(first, replacement);
        assertEquals(third, match.generationTarget(true));
        match.record(replacement, null);

        var results = match.results();
        assertEquals(5000, RoundResult.total(results));
        assertFalse(results.getLast().hasGuess());
        assertEquals(replacement.lat(), results.getLast().answerLat());
    }

    @Test
    void tracksPerRoundDurationsAndRecordSummaries() {
        var match = new SoloMatch(List.of());
        for (int i = 0; i < ROUNDS; i++) {
            var target = match.generationTarget(false);
            match.record(target, target, 10 + i * 5);
        }
        assertEquals(10 + 15 + 20 + 25 + 30, match.totalDurationSeconds());
        var summaries = match.summaries();
        assertEquals(ROUNDS, summaries.size());
        assertEquals(10, summaries.get(0).seconds());
        assertEquals(30, summaries.get(4).seconds());
        assertEquals(5000, summaries.get(0).points());
    }

    @Test
    void explicitSeedReproducesExactMatchSequenceAndSupportsCountryStreak() {
        var cfg = new MatchConfig(GameMode.COUNTRY_STREAK, LocationPool.EUROPE, 120, ArenaSize.MEDIUM, "EG-9X4K2P");
        var first = new SoloMatch(cfg, List.of("paris", "berlin"), true);
        var second = new SoloMatch(cfg, List.of("london"), true);

        for (int i = 0; i < 8; i++) {
            assertEquals(first.currentLocation(), second.currentLocation());
            assertEquals(first.pointSeed(false), second.pointSeed(false));
            var t = first.generationTarget(false);
            boolean ok1 = first.record(t, t, 15, first.currentEntry().countryCode(), "Test", "ru");
            boolean ok2 = second.record(t, t, 15, second.currentEntry().countryCode(), "Test", "ru");
            assertTrue(ok1);
            assertTrue(ok2);
        }
        assertEquals(8, first.completed());
    }

    @Test
    void scalesPearlBudgetsAndSpeedBonusesAndRollsDeterministicEvents() {
        var oneRound = new MatchConfig(GameMode.CLASSIC, LocationPool.WORLD, 1, 180,
                ArenaSize.SMALL, MovementRule.FREE, SoloEvent.ALL_MASK, "EG-111AAA");
        var tenRounds = new MatchConfig(GameMode.CLASSIC, LocationPool.WORLD, 10, 180,
                ArenaSize.SMALL, MovementRule.FREE, SoloEvent.ALL_MASK, "EG-111AAA");
        var pearlsTen = new MatchConfig(GameMode.CLASSIC, LocationPool.WORLD, 10, 180,
                ArenaSize.SMALL, MovementRule.PEARLS_ONLY, 0, "EG-111AAA");
        var streakPearls = new MatchConfig(GameMode.COUNTRY_STREAK, LocationPool.WORLD, 5, 180,
                ArenaSize.SMALL, MovementRule.PEARLS_ONLY, 0, "EG-111AAA");

        assertEquals(1, SoloMatch.startingPearls(oneRound));
        assertEquals(16, SoloMatch.startingPearls(tenRounds));
        assertEquals(30, SoloMatch.startingPearls(pearlsTen));
        assertEquals(4, SoloMatch.startingPearls(streakPearls));
        assertEquals(1, SoloMatch.streakRoundPearlReward(MovementRule.FREE));
        assertEquals(2, SoloMatch.streakRoundPearlReward(MovementRule.PEARLS_ONLY));

        assertTrue(SoloMatch.qualifiesSpeedPearl(GameMode.CLASSIC, 4600, false, 20));
        assertFalse(SoloMatch.qualifiesSpeedPearl(GameMode.CLASSIC, 4200, false, 15));
        assertFalse(SoloMatch.qualifiesSpeedPearl(GameMode.CLASSIC, 5000, false, 30));
        assertTrue(SoloMatch.qualifiesSpeedPearl(GameMode.COUNTRY_STREAK, 1200, true, 18));
        assertFalse(SoloMatch.qualifiesSpeedPearl(GameMode.COUNTRY_STREAK, 5000, false, 10));

        int rollA = SoloRoundEvents.rollEvents(SoloEvent.ALL_MASK, 123456789L);
        int rollB = SoloRoundEvents.rollEvents(SoloEvent.ALL_MASK, 123456789L);
        assertEquals(rollA, rollB);
        assertEquals(0, SoloRoundEvents.rollEvents(0, 123456789L));
        assertEquals(SoloEvent.ALL_MASK, SoloRoundEvents.rollEvents(List.of(100, 100, 100, 100, 100, 100), 123456789L));
        assertEquals(List.of(35, 35, 20, 20, 20, 0), SoloEvent.defaultChances());
        int defMask = SoloEvent.maskFromChances(SoloEvent.defaultChances());
        assertTrue(SoloEvent.REAL_TIME.enabledIn(defMask));
        assertFalse(SoloEvent.ZOMBIE_APOCALYPSE.enabledIn(defMask));
    }

    @Test
    void appliesExpansionRulesAndThirtyPercentClassicScorePenalty() {
        var small120 = new MatchConfig(GameMode.CLASSIC, LocationPool.WORLD, 5, 120,
                ArenaSize.SMALL, MovementRule.FREE, 0, "EG-111AAA");
        var small60 = new MatchConfig(GameMode.CLASSIC, LocationPool.WORLD, 5, 60,
                ArenaSize.SMALL, MovementRule.FREE, 0, "EG-111AAA");
        var smallUnlimited = new MatchConfig(GameMode.CLASSIC, LocationPool.WORLD, 5, 0,
                ArenaSize.SMALL, MovementRule.FREE, 0, "EG-111AAA");
        var medium180 = new MatchConfig(GameMode.CLASSIC, LocationPool.WORLD, 5, 180,
                ArenaSize.MEDIUM, MovementRule.FREE, 0, "EG-111AAA");

        assertTrue(SoloMatch.supportsExpansion(small120));
        assertTrue(SoloMatch.supportsExpansion(smallUnlimited));
        var noMoveSmall = new MatchConfig(GameMode.CLASSIC, LocationPool.WORLD, 5, 180,
                ArenaSize.SMALL, MovementRule.NO_MOVE, 0, "EG-111AAA");
        assertEquals(0, SoloMatch.startingPearls(noMoveSmall));
        assertEquals(0, SoloMatch.streakRoundPearlReward(MovementRule.NO_MOVE));
        assertFalse(SoloMatch.supportsExpansion(noMoveSmall));

        assertEquals(25_000.0, BullseyeRules.radiusMeters(LocationPool.WORLD, 0));
        assertEquals(300_000.0, BullseyeRules.radiusMeters(LocationPool.WORLD, 2));
        assertTrue(BullseyeRules.radiusMeters(LocationPool.EUROPE, 0) < BullseyeRules.radiusMeters(LocationPool.WORLD, 0));
        assertEquals(5000, BullseyeRules.score(LocationPool.WORLD, 0, 20_000.0, false));
        assertEquals(0, BullseyeRules.score(LocationPool.WORLD, 0, 30_000.0, false));
        assertEquals(3500, BullseyeRules.score(LocationPool.WORLD, 0, 10_000.0, true));
        assertFalse(SoloMatch.supportsExpansion(small60));
        assertFalse(SoloMatch.supportsExpansion(medium180));

        var match = new SoloMatch(small120, List.of(), true);
        var target = match.generationTarget(false);
        assertTrue(match.record(target, target, 12, "", "", "en", true));
        RoundResult res = match.results().getLast();
        assertEquals(3500, res.points());
        assertFalse(res.bonusPearl());
        assertTrue(res.expanded());

        var streakMatch = new SoloMatch(new MatchConfig(GameMode.COUNTRY_STREAK, LocationPool.EUROPE,
                120, ArenaSize.SMALL, "EG-222BBB"), List.of(), true);
        var streakTarget = streakMatch.generationTarget(false);
        assertTrue(streakMatch.record(streakTarget, streakTarget, 10,
                streakMatch.currentEntry().countryCode(), "Test", "en", true));
        RoundResult streakRes = streakMatch.results().getLast();
        assertEquals(5000, streakRes.points());
        assertFalse(streakRes.bonusPearl());
        assertTrue(streakRes.expanded());

        var compactLm = new MatchConfig(GameMode.LANDMARKS, LocationPool.EUROPE, 5, 120,
                ArenaSize.COMPACT, MovementRule.FREE, 0, "EG-LM1234");
        assertTrue(SoloMatch.supportsExpansion(compactLm));
        var lmMatch = new SoloMatch(compactLm, List.of(), true);
        assertTrue(lmMatch.currentLandmark() != null);
        var lmTarget = lmMatch.currentLandmark().monumentCoords();
        var wiki = new com.earthgps.http.WikipediaService.WikiSummary(
                "Eiffel Tower", "Landmark", "Iron lattice tower on the Champ de Mars in Paris.",
                "https://en.wikipedia.org/wiki/Eiffel_Tower", "", com.earthgps.http.WikiImageCredit.EMPTY);
        RoundResult lmRes = lmMatch.evaluateCurrentRound(
                lmTarget, lmTarget, 15, lmMatch.currentEntry().countryCode(), "Test", "en",
                false, BullseyeRules.DEFAULT_TIER, wiki);
        assertEquals(5000, lmRes.points());
        assertEquals("Eiffel Tower", lmRes.wikiTitle());
        assertEquals("https://en.wikipedia.org/wiki/Eiffel_Tower", lmRes.wikiUrl());
        assertTrue(lmMatch.recordResult(lmRes));

        var lmStreakCfg = new MatchConfig(GameMode.LANDMARK_STREAK, LocationPool.WORLD, 1, 120,
                ArenaSize.COMPACT, MovementRule.FREE, 0, "EG-LM5678");
        assertEquals(1, SoloMatch.startingPearls(lmStreakCfg));
        assertTrue(SoloMatch.qualifiesSpeedPearl(GameMode.LANDMARK_STREAK, 1200, true, 15));
        assertFalse(SoloMatch.qualifiesSpeedPearl(GameMode.LANDMARK_STREAK, 5000, false, 10));
        var lmStreakMatch = new SoloMatch(lmStreakCfg, List.of(), true);
        var lmStreakTarget = lmStreakMatch.currentLandmark().monumentCoords();
        var nearRes = lmStreakMatch.evaluateCurrentRound(
                lmStreakTarget, lmStreakTarget, 12, "XX", "Other", "en",
                false, BullseyeRules.DEFAULT_TIER, null, "WrongCity");
        assertTrue(nearRes.countryCorrect());

        var cityMatchRes = lmStreakMatch.evaluateCurrentRound(
                lmStreakTarget, new GpsCoords(lmStreakTarget.lat() + 1.5, lmStreakTarget.lon()), 12,
                "XX", "Other", "en", false, BullseyeRules.DEFAULT_TIER, null,
                lmStreakMatch.currentLandmark().cityEn());
        assertTrue(cityMatchRes.countryCorrect());

        var wrongRes = lmStreakMatch.evaluateCurrentRound(
                lmStreakTarget, new GpsCoords(lmStreakTarget.lat() + 1.5, lmStreakTarget.lon()),
                12, lmStreakMatch.currentEntry().countryCode(), "SameCountry", "en",
                false, BullseyeRules.DEFAULT_TIER, null, "Different City");
        assertFalse(lmStreakMatch.recordResult(wrongRes));
    }
}
