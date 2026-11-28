package com.earthgps.solo;

import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.net.SoloRoundPayloads;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.LocationPool;
import com.earthgps.net.SoloRoundPayloads.MovementRule;
import com.earthgps.net.SoloRoundPayloads.RoundResult;
import com.earthgps.net.SoloRoundPayloads.RoundSummary;
import com.earthgps.net.SoloRoundPayloads.Score;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class SoloWorldHistory extends SavedData {
    private static final int MAX_RECORDS_PER_ROUND_COUNT = 5;
    private static final int MAX_STREAK_RECORDS = 10;
    private static final Comparator<Score> CLASSIC_BUCKET_ORDER = Comparator
            .comparingInt(Score::points).reversed()
            .thenComparingInt(SoloWorldHistory::sortableDuration)
            .thenComparingLong(Score::playedAt);
    private static final Comparator<Score> STREAK_ORDER = Comparator
            .comparingInt(Score::streak).reversed()
            .thenComparingInt(Score::points).reversed()
            .thenComparingInt(SoloWorldHistory::sortableDuration)
            .thenComparingLong(Score::playedAt);

    private static final SavedDataType<SoloWorldHistory> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("earthgps", "solo_history"),
            SoloWorldHistory::new,
            CompoundTag.CODEC.xmap(SoloWorldHistory::load, SoloWorldHistory::saveToTag),
            null
    );

    private final List<String> locations = new ArrayList<>();
    private final List<Score> classicRecords = new ArrayList<>();
    private final List<Score> streakRecords = new ArrayList<>();
    private int nextZoneId = 1;
    private boolean initialized;

    static SoloWorldHistory get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    int nextZoneId() {
        return nextZoneId;
    }

    void recordAllocatedZoneId(int zoneId) {
        nextZoneId = (zoneId >= WorldGeoConfig.MAX_SOLO_ZONE_ID || zoneId < 1) ? 1 : zoneId + 1;
        setDirty();
    }

    void importLegacyZones(List<GeoZone> zones) {
        if (initialized) return;
        zones.stream().filter(zone -> zone.name().matches("Solo [0-9]+"))
                .sorted(Comparator.comparingInt(GeoZone::id))
                .map(zone -> SoloMatch.identify(zone.originLat(), zone.originLon()))
                .filter(location -> !location.isEmpty())
                .forEach(this::visit);
        initialized = true;
        setDirty();
    }

    void visit(String location) {
        locations.remove(location);
        locations.add(location);
        while (locations.size() > 160) {
            locations.removeFirst();
        }
        setDirty();
    }

    boolean finish(String playerName, List<RoundResult> results, int durationSeconds,
                   GameMode mode, LocationPool pool, int streak, int roundCount,
                   MovementRule movementRule, List<RoundSummary> rounds) {
        int total = RoundResult.total(results);
        int bestRound = results.stream().mapToInt(RoundResult::points).max().orElse(0);
        int normalizedRounds = mode.isStreakMode()
                ? Math.max(1, results.size())
                : Math.clamp(roundCount > 0 ? roundCount : results.size(),
                SoloRoundPayloads.MIN_ROUNDS, SoloRoundPayloads.MAX_ROUNDS);
        Score entry = new Score(
                total,
                bestRound,
                System.currentTimeMillis(),
                playerName == null ? "" : playerName,
                Math.max(0, durationSeconds),
                mode,
                pool,
                streak,
                normalizedRounds,
                movementRule,
                rounds);

        boolean isNewBest;
        if (mode.isStreakMode()) {
            isNewBest = streak > 0 && (streakRecords.isEmpty()
                    || STREAK_ORDER.compare(entry, streakRecords.getFirst()) < 0);
            streakRecords.add(entry);
            streakRecords.sort(STREAK_ORDER);
            while (streakRecords.size() > MAX_STREAK_RECORDS) streakRecords.removeLast();
        } else {
            Score currentBucketBest = classicRecords.stream()
                    .filter(s -> s.roundCount() == normalizedRounds)
                    .min(CLASSIC_BUCKET_ORDER)
                    .orElse(null);
            isNewBest = currentBucketBest == null || CLASSIC_BUCKET_ORDER.compare(entry, currentBucketBest) < 0;
            classicRecords.add(entry);
            pruneClassicBuckets();
        }
        setDirty();
        return isNewBest;
    }

    private void pruneClassicBuckets() {
        Map<Integer, List<Score>> byRounds = new HashMap<>();
        for (Score s : classicRecords) {
            byRounds.computeIfAbsent(s.roundCount(), k -> new ArrayList<>()).add(s);
        }
        classicRecords.clear();
        for (List<Score> bucket : byRounds.values()) {
            bucket.sort(CLASSIC_BUCKET_ORDER);
            for (int i = 0; i < Math.min(MAX_RECORDS_PER_ROUND_COUNT, bucket.size()); i++) {
                classicRecords.add(bucket.get(i));
            }
        }
        classicRecords.sort(CLASSIC_BUCKET_ORDER);
    }

    private static int sortableDuration(Score score) {
        return score.durationSeconds() > 0 ? score.durationSeconds() : Integer.MAX_VALUE;
    }

    List<String> locations() { return List.copyOf(locations); }

    List<Score> records() {
        var combined = new ArrayList<Score>(classicRecords.size() + streakRecords.size());
        combined.addAll(classicRecords);
        combined.addAll(streakRecords);
        return List.copyOf(combined);
    }

    private CompoundTag saveToTag() {
        CompoundTag tag = new CompoundTag();
        var visits = new ListTag();
        locations.forEach(location -> visits.add(StringTag.valueOf(location)));
        tag.put("locations", visits);
        var scores = new ListTag();
        for (Score score : records()) {
            var entry = new CompoundTag();
            entry.putInt("points", score.points());
            entry.putInt("best_round", score.bestRound());
            entry.putLong("played_at", score.playedAt());
            if (!score.playerName().isEmpty()) entry.putString("player", score.playerName());
            entry.putInt("duration_sec", score.durationSeconds());
            entry.putString("mode", score.mode().name());
            entry.putString("pool", score.pool().name());
            entry.putInt("streak", score.streak());
            entry.putInt("round_count", score.roundCount());
            entry.putString("movement_rule", score.movementRule().name());
            if (!score.rounds().isEmpty()) {
                var roundsList = new ListTag();
                for (RoundSummary rs : score.rounds()) {
                    var rt = new CompoundTag();
                    rt.putString("location", rs.location());
                    if (!rs.cityName().isEmpty()) rt.putString("city_name", rs.cityName());
                    rt.putBoolean("has_guess", rs.hasGuess());
                    rt.putDouble("meters", rs.meters());
                    rt.putInt("points", rs.points());
                    rt.putInt("seconds", rs.seconds());
                    roundsList.add(rt);
                }
                entry.put("rounds", roundsList);
            }
            scores.add(entry);
        }
        tag.put("records", scores);
        tag.putInt("next_zone_id", nextZoneId);
        return tag;
    }

    private static SoloWorldHistory load(CompoundTag tag) {
        var history = new SoloWorldHistory();
        ListTag locs = tag.getListOrEmpty("locations");
        for (int i = 0; i < locs.size(); i++) {
            locs.getString(i).ifPresent(history.locations::add);
        }
        int loadedNextZone = tag.getIntOr("next_zone_id", 0);
        if (loadedNextZone >= 1 && loadedNextZone <= WorldGeoConfig.MAX_SOLO_ZONE_ID) {
            history.nextZoneId = loadedNextZone;
        } else if (!history.locations.isEmpty()) {
            // Worlds upgraded from <= 1.0.1 have no saved cursor; advance past earlier slots
            // so the next round avoids stale Distant Horizons LODs cached at zone_1.
            history.nextZoneId = (history.locations.size() % WorldGeoConfig.MAX_SOLO_ZONE_ID) + 1;
        }
        ListTag recordsList = tag.getListOrEmpty("records");
        for (int i = 0; i < recordsList.size(); i++) {
            CompoundTag score = recordsList.getCompound(i).orElse(null);
            if (score == null) continue;
            var rounds = new ArrayList<RoundSummary>();
            ListTag roundsList = score.getListOrEmpty("rounds");
            for (int r = 0; r < roundsList.size(); r++) {
                roundsList.getCompound(r).ifPresent(rt -> rounds.add(new RoundSummary(
                        rt.getStringOr("location", ""),
                        rt.getStringOr("city_name", ""),
                        rt.getBooleanOr("has_guess", false),
                        rt.getDoubleOr("meters", 0.0),
                        rt.getIntOr("points", 0),
                        rt.getIntOr("seconds", 0))));
            }
            GameMode mode = parseEnum(score.getStringOr("mode", ""), GameMode.CLASSIC);
            LocationPool pool = parseEnum(score.getStringOr("pool", ""), LocationPool.WORLD);
            MovementRule mv = parseEnum(score.getStringOr("movement_rule", ""), MovementRule.FREE);
            int roundCount = score.getInt("round_count")
                    .orElse(rounds.isEmpty() ? SoloRoundPayloads.ROUNDS : rounds.size());
            Score loaded = new Score(
                    score.getIntOr("points", 0),
                    score.getIntOr("best_round", 0),
                    score.getLongOr("played_at", 0L),
                    score.getStringOr("player", ""),
                    score.getIntOr("duration_sec", 0),
                    mode,
                    pool,
                    score.getIntOr("streak", 0),
                    roundCount,
                    mv,
                    rounds);
            if (mode.isStreakMode()) {
                history.streakRecords.add(loaded);
            } else {
                history.classicRecords.add(loaded);
            }
        }
        history.pruneClassicBuckets();
        history.streakRecords.sort(STREAK_ORDER);
        while (history.streakRecords.size() > MAX_STREAK_RECORDS) history.streakRecords.removeLast();
        history.initialized = true;
        return history;
    }

    private static <E extends Enum<E>> E parseEnum(String raw, E fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
