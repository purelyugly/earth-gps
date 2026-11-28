package com.earthgps.profile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Portable out-of-world player career profile persisted in config/earthgps/player_profile.json.
 */
public final class PlayerProfile {
    public static final int CURRENT_SCHEMA = 1;
    public static final int MAX_RECENT_MATCHES = 30;

    public int schemaVersion = CURRENT_SCHEMA;
    public String profileId = UUID.randomUUID().toString();
    public String displayName = "";
    public long createdAt = System.currentTimeMillis();
    public long updatedAt = createdAt;

    public LifetimeStats lifetime = new LifetimeStats();
    public Map<String, ModeStats> modes = new LinkedHashMap<>();
    public Map<String, Integer> poolsPlayed = new LinkedHashMap<>();
    public Map<String, CountryStats> countries = new LinkedHashMap<>();
    public List<RecentMatch> recentMatches = new ArrayList<>();

    public static final class LifetimeStats {
        public int matchesPlayed;
        public int roundsPlayed;
        public long totalPlaySeconds;
        public long totalPoints;
        public int perfect5kRounds;
        public int speedBonusPearls;
        public int expansionsUsed;
        public double totalDistanceMeters;
        public int fastestAccurateSeconds;
        public int bestRoundPoints;
    }

    public static final class ModeStats {
        public int matches;
        public int wins;
        public int losses;
        public int rounds;
        public long totalPoints;
        public int bestMatchScore;
        public int bestStreak;
        public int totalCorrectCountries;

        public int avgRoundPoints() {
            return rounds > 0 ? (int) Math.round((double) totalPoints / rounds) : 0;
        }
    }

    public static final class CountryStats {
        public int seen;
        public int countryHits;
        public long totalPoints;
        public int bestPoints;
        public double totalMeters;
        public long totalSeconds;

        public double hitRate() {
            return seen > 0 ? (double) countryHits / seen : 0.0;
        }

        public int avgPoints() {
            return seen > 0 ? (int) Math.round((double) totalPoints / seen) : 0;
        }

        public double avgMeters() {
            return seen > 0 ? totalMeters / seen : 0.0;
        }
    }

    public static final class RecentMatch {
        public long playedAt;
        public String mode = "CLASSIC";
        public String pool = "WORLD";
        public int rounds;
        public int score;
        public int streak;
        public String outcome = "SOLO";
    }

    public record CountryMasterySummary(String iso2, int seen, int hits, int avgPoints) {}

    public record ProfileSummary(
            String profileId,
            String displayName,
            int matchesPlayed,
            int roundsPlayed,
            long totalPlaySeconds,
            int avgRoundPoints,
            int perfect5kRounds,
            int bestStreak,
            String favoriteMode,
            String favoritePool,
            int mpWins,
            int mpLosses,
            List<CountryMasterySummary> bestCountries,
            List<CountryMasterySummary> worstCountries
    ) {}

    public void normalize() {
        if (schemaVersion <= 0) schemaVersion = CURRENT_SCHEMA;
        if (profileId == null || profileId.isBlank()) profileId = UUID.randomUUID().toString();
        if (displayName == null) displayName = "";
        if (createdAt <= 0L) createdAt = System.currentTimeMillis();
        if (updatedAt <= 0L) updatedAt = createdAt;
        if (lifetime == null) lifetime = new LifetimeStats();
        if (modes == null) modes = new LinkedHashMap<>();
        if (poolsPlayed == null) poolsPlayed = new LinkedHashMap<>();
        if (countries == null) countries = new LinkedHashMap<>();
        if (recentMatches == null) recentMatches = new ArrayList<>();
    }

    public void recordRound(
            String modeId,
            String targetCountryIso2,
            boolean hasGuess,
            boolean countryCorrect,
            int points,
            double meters,
            int elapsedSeconds,
            boolean bonusPearl,
            boolean expanded
    ) {
        normalize();
        String mode = cleanKey(modeId, "CLASSIC");
        int pts = Math.max(0, points);
        int secs = Math.max(0, elapsedSeconds);
        double dist = hasGuess && Double.isFinite(meters) ? Math.max(0.0, meters) : 0.0;

        lifetime.roundsPlayed++;
        lifetime.totalPlaySeconds += secs;
        lifetime.totalPoints += pts;
        if (pts >= 5000) lifetime.perfect5kRounds++;
        if (bonusPearl) lifetime.speedBonusPearls++;
        if (expanded) lifetime.expansionsUsed++;
        if (hasGuess) lifetime.totalDistanceMeters += dist;
        if (pts > lifetime.bestRoundPoints) lifetime.bestRoundPoints = pts;
        if (secs > 0 && (pts >= 4500 || countryCorrect)
                && (lifetime.fastestAccurateSeconds == 0 || secs < lifetime.fastestAccurateSeconds)) {
            lifetime.fastestAccurateSeconds = secs;
        }

        ModeStats ms = modes.computeIfAbsent(mode, k -> new ModeStats());
        ms.rounds++;
        ms.totalPoints += pts;
        if (countryCorrect) ms.totalCorrectCountries++;

        if (targetCountryIso2 != null && targetCountryIso2.trim().length() == 2) {
            String iso = targetCountryIso2.trim().toUpperCase(Locale.ROOT);
            CountryStats cs = countries.computeIfAbsent(iso, k -> new CountryStats());
            cs.seen++;
            if (countryCorrect) cs.countryHits++;
            cs.totalPoints += pts;
            if (pts > cs.bestPoints) cs.bestPoints = pts;
            if (hasGuess) cs.totalMeters += dist;
            cs.totalSeconds += secs;
        }
        updatedAt = System.currentTimeMillis();
    }

    public void recordMatchEnd(
            String modeId,
            String poolId,
            int rounds,
            int totalScore,
            int streak,
            String outcome
    ) {
        normalize();
        String mode = cleanKey(modeId, "CLASSIC");
        String pool = cleanKey(poolId, "WORLD");
        String res = cleanKey(outcome, "SOLO");

        lifetime.matchesPlayed++;
        ModeStats ms = modes.computeIfAbsent(mode, k -> new ModeStats());
        ms.matches++;
        if ("WIN".equals(res)) ms.wins++;
        else if ("LOSS".equals(res)) ms.losses++;
        if (totalScore > ms.bestMatchScore) ms.bestMatchScore = totalScore;
        if (streak > ms.bestStreak) ms.bestStreak = streak;

        poolsPlayed.merge(pool, 1, Integer::sum);

        RecentMatch rm = new RecentMatch();
        rm.playedAt = System.currentTimeMillis();
        rm.mode = mode;
        rm.pool = pool;
        rm.rounds = Math.max(1, rounds);
        rm.score = Math.max(0, totalScore);
        rm.streak = Math.max(0, streak);
        rm.outcome = res;
        recentMatches.add(0, rm);
        while (recentMatches.size() > MAX_RECENT_MATCHES) {
            recentMatches.remove(recentMatches.size() - 1);
        }
        updatedAt = rm.playedAt;
    }

    public void mergeFrom(PlayerProfile other) {
        if (other == null) return;
        normalize();
        other.normalize();
        if (other.createdAt > 0 && other.createdAt < createdAt) createdAt = other.createdAt;
        if (displayName.isBlank() && !other.displayName.isBlank()) displayName = other.displayName;

        lifetime.matchesPlayed += other.lifetime.matchesPlayed;
        lifetime.roundsPlayed += other.lifetime.roundsPlayed;
        lifetime.totalPlaySeconds += other.lifetime.totalPlaySeconds;
        lifetime.totalPoints += other.lifetime.totalPoints;
        lifetime.perfect5kRounds += other.lifetime.perfect5kRounds;
        lifetime.speedBonusPearls += other.lifetime.speedBonusPearls;
        lifetime.expansionsUsed += other.lifetime.expansionsUsed;
        lifetime.totalDistanceMeters += other.lifetime.totalDistanceMeters;
        lifetime.bestRoundPoints = Math.max(lifetime.bestRoundPoints, other.lifetime.bestRoundPoints);
        if (other.lifetime.fastestAccurateSeconds > 0
                && (lifetime.fastestAccurateSeconds == 0
                || other.lifetime.fastestAccurateSeconds < lifetime.fastestAccurateSeconds)) {
            lifetime.fastestAccurateSeconds = other.lifetime.fastestAccurateSeconds;
        }

        other.modes.forEach((k, om) -> {
            ModeStats m = modes.computeIfAbsent(k, ignored -> new ModeStats());
            m.matches += om.matches;
            m.wins += om.wins;
            m.losses += om.losses;
            m.rounds += om.rounds;
            m.totalPoints += om.totalPoints;
            m.bestMatchScore = Math.max(m.bestMatchScore, om.bestMatchScore);
            m.bestStreak = Math.max(m.bestStreak, om.bestStreak);
            m.totalCorrectCountries += om.totalCorrectCountries;
        });

        other.poolsPlayed.forEach((k, v) -> poolsPlayed.merge(k, v, Integer::sum));

        other.countries.forEach((iso, oc) -> {
            CountryStats c = countries.computeIfAbsent(iso, ignored -> new CountryStats());
            c.seen += oc.seen;
            c.countryHits += oc.countryHits;
            c.totalPoints += oc.totalPoints;
            c.bestPoints = Math.max(c.bestPoints, oc.bestPoints);
            c.totalMeters += oc.totalMeters;
            c.totalSeconds += oc.totalSeconds;
        });

        List<RecentMatch> mergedRecent = new ArrayList<>(recentMatches);
        for (RecentMatch rm : other.recentMatches) {
            boolean dup = mergedRecent.stream().anyMatch(e -> e.playedAt == rm.playedAt && e.score == rm.score && e.mode.equals(rm.mode));
            if (!dup) mergedRecent.add(rm);
        }
        mergedRecent.sort(Comparator.comparingLong((RecentMatch r) -> r.playedAt).reversed());
        recentMatches = new ArrayList<>(mergedRecent.subList(0, Math.min(MAX_RECENT_MATCHES, mergedRecent.size())));
        updatedAt = System.currentTimeMillis();
    }

    public int averageRoundPoints() {
        return lifetime.roundsPlayed > 0
                ? (int) Math.round((double) lifetime.totalPoints / lifetime.roundsPlayed)
                : 0;
    }

    public int bestOverallStreak() {
        int best = 0;
        for (ModeStats ms : modes.values()) {
            if (ms.bestStreak > best) best = ms.bestStreak;
        }
        return best;
    }

    public String favoriteMode() {
        String best = "";
        int bestCount = 0;
        for (Map.Entry<String, ModeStats> e : modes.entrySet()) {
            int count = e.getValue().matches > 0 ? e.getValue().matches : e.getValue().rounds;
            if (count > bestCount) {
                bestCount = count;
                best = e.getKey();
            }
        }
        return best;
    }

    public String favoritePool() {
        String best = "";
        int bestCount = 0;
        for (Map.Entry<String, Integer> e : poolsPlayed.entrySet()) {
            if (e.getValue() != null && e.getValue() > bestCount) {
                bestCount = e.getValue();
                best = e.getKey();
            }
        }
        return best;
    }

    public List<Map.Entry<String, CountryStats>> bestCountries(int limit) {
        return rankCountries(true, limit, List.of());
    }

    public List<Map.Entry<String, CountryStats>> worstCountries(int limit, List<String> excludeIso) {
        return rankCountries(false, limit, excludeIso);
    }

    private List<Map.Entry<String, CountryStats>> rankCountries(boolean bestFirst, int limit, List<String> exclude) {
        int minSeen = countries.values().stream().filter(c -> c.seen >= 2).count() >= 3 ? 2 : 1;
        List<Map.Entry<String, CountryStats>> eligible = new ArrayList<>();
        for (Map.Entry<String, CountryStats> e : countries.entrySet()) {
            if (e.getValue().seen < minSeen) continue;
            if (exclude.contains(e.getKey())) continue;
            eligible.add(e);
        }
        Comparator<Map.Entry<String, CountryStats>> cmp = Comparator
                .comparingDouble((Map.Entry<String, CountryStats> e) -> e.getValue().hitRate())
                .thenComparingInt(e -> e.getValue().avgPoints())
                .thenComparingInt(e -> e.getValue().seen);
        eligible.sort(bestFirst ? cmp.reversed() : cmp);
        return eligible.subList(0, Math.min(limit, eligible.size()));
    }

    public ProfileSummary toSummary() {
        normalize();
        int bestCap = countries.size() >= 2 ? Math.min(5, (countries.size() + 1) / 2) : 5;
        var best = bestCountries(bestCap);
        List<String> bestIsos = best.stream().map(Map.Entry::getKey).toList();
        var worst = worstCountries(5, bestIsos);
        int wins = 0;
        int losses = 0;
        for (ModeStats ms : modes.values()) {
            wins += ms.wins;
            losses += ms.losses;
        }
        return new ProfileSummary(
                profileId,
                displayName,
                lifetime.matchesPlayed,
                lifetime.roundsPlayed,
                lifetime.totalPlaySeconds,
                averageRoundPoints(),
                lifetime.perfect5kRounds,
                bestOverallStreak(),
                favoriteMode(),
                favoritePool(),
                wins,
                losses,
                best.stream().map(e -> new CountryMasterySummary(
                        e.getKey(), e.getValue().seen, e.getValue().countryHits, e.getValue().avgPoints())).toList(),
                worst.stream().map(e -> new CountryMasterySummary(
                        e.getKey(), e.getValue().seen, e.getValue().countryHits, e.getValue().avgPoints())).toList()
        );
    }

    private static String cleanKey(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        return raw.trim().toUpperCase(Locale.ROOT);
    }
}
