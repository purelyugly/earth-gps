package com.earthgps.solo;

import com.earthgps.http.WikiImageCredit;

import com.earthgps.i18n.LangBundle;
import com.earthgps.geo.DistanceCalculator;
import com.earthgps.geo.MercatorProjection.GpsCoords;
import com.earthgps.http.WikipediaService;
import com.earthgps.net.SoloRoundPayloads.ArenaSize;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.LocationPool;
import com.earthgps.net.SoloRoundPayloads.MatchConfig;
import com.earthgps.net.SoloRoundPayloads.MovementRule;
import com.earthgps.net.SoloRoundPayloads.RoundResult;
import com.earthgps.net.SoloRoundPayloads.RoundSummary;
import com.earthgps.net.SoloShopPayloads.ShopItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

import static com.earthgps.net.SoloRoundPayloads.MAX_ROUND_POINTS;

public final class SoloMatch {
    private static final LangBundle BUNDLE = new LangBundle();
    private static final String SEED_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    public static final int SPEED_CLASSIC_POINTS = 4500;
    public static final int SPEED_CLASSIC_SECONDS = 25;
    public static final int SPEED_STREAK_SECONDS = 20;
    public static final double EXPAND_SCORE_MULTIPLIER = 0.7;
    public static final int EXPAND_PENALTY_PCT = 30;
    public static final int MAX_SHOP_PENALTY_PCT = 85;
    public static final int EXPAND_STREAK_PEARL_COST = 2;
    public static final int EXPAND_MIN_TOTAL_SECONDS = 120;
    public static final int EXPAND_MIN_REMAINING_SECONDS = 30;
    public static final double LANDMARK_CITY_RADIUS_METERS = 35_000.0;

    private final MatchConfig config;
    private final String seedCode;
    private final long numericSeed;
    private final List<SoloLocationCatalog.Entry> sequence = new ArrayList<>();
    private final List<RoundResult> results = new ArrayList<>();
    private final List<Integer> roundSeconds = new ArrayList<>();
    private int generationPass = 0;

    SoloMatch(List<String> history) {
        this(MatchConfig.DEFAULT, history, false);
    }

    SoloMatch(MatchConfig rawConfig, List<String> history, boolean explicitSeed) {
        String resolvedSeed = normalizeOrCreateSeed(rawConfig != null ? rawConfig.seedCode() : "");
        MatchConfig base = rawConfig == null ? MatchConfig.DEFAULT : rawConfig;
        this.seedCode = resolvedSeed;
        this.config = new MatchConfig(
                base.mode(),
                base.pool(),
                base.roundCount(),
                base.roundSeconds(),
                base.arenaSize(),
                base.movementRule(),
                base.eventMask(),
                resolvedSeed,
                base.coop(),
                base.showOpponents(),
                base.pressureSeconds(),
                base.duelStartHp(),
                base.duelTeams(),
                base.eventChances(),
                base.shopEnabled());
        this.numericSeed = seedToLong(resolvedSeed) ^ (base.pool().ordinal() * 0x9E3779B97F4A7C15L);
        appendShuffledPass(explicitSeed ? List.of() : history);
    }

    public static int startingPearls(MatchConfig cfg) {
        MatchConfig c = cfg == null ? MatchConfig.DEFAULT : cfg;
        if (c.movementRule() == MovementRule.NO_MOVE) return 0;
        if (c.mode() == GameMode.DUELS) {
            return c.movementRule() == MovementRule.PEARLS_ONLY ? 12 : 6;
        }
        if (c.movementRule() == MovementRule.PEARLS_ONLY) {
            return c.mode().isStreakMode() ? 4 : c.roundCount() * 3;
        }
        if (c.mode().isStreakMode()) {
            return 1;
        }
        return (int) Math.round(1.0 + (c.roundCount() - 1) * 15.0 / 9.0);
    }

    public static int streakRoundPearlReward(MovementRule rule) {
        if (rule == MovementRule.NO_MOVE) return 0;
        return rule == MovementRule.PEARLS_ONLY ? 2 : 1;
    }

    public static int pearlCap(MatchConfig cfg) {
        MatchConfig c = cfg == null ? MatchConfig.DEFAULT : cfg;
        if (c.movementRule() == MovementRule.NO_MOVE) return 0;
        return (!c.mode().isStreakMode() && c.mode() != GameMode.DUELS
                && c.movementRule() == MovementRule.PEARLS_ONLY) ? 32 : 16;
    }

    public static boolean qualifiesSpeedPearl(GameMode mode, int points, boolean countryCorrect, int elapsedSeconds) {
        if (elapsedSeconds <= 0) return false;
        if (mode.isStreakMode()) {
            return countryCorrect && elapsedSeconds <= SPEED_STREAK_SECONDS;
        }
        return points >= SPEED_CLASSIC_POINTS && elapsedSeconds <= SPEED_CLASSIC_SECONDS;
    }

    public static boolean supportsExpansion(MatchConfig cfg) {
        return cfg != null
                && cfg.shopEnabled()
                && (cfg.arenaSize() == ArenaSize.SMALL || cfg.arenaSize() == ArenaSize.COMPACT)
                && cfg.movementRule() != MovementRule.NO_MOVE
                && (cfg.roundSeconds() == 0 || cfg.roundSeconds() >= EXPAND_MIN_TOTAL_SECONDS);
    }

    public static int totalPenaltyPct(boolean expanded, int purchasedShopMask) {
        int pct = expanded ? EXPAND_PENALTY_PCT : 0;
        for (ShopItem item : ShopItem.values()) {
            if (item.isPurchased(purchasedShopMask)) {
                pct += item.penaltyPct();
            }
        }
        return Math.min(MAX_SHOP_PENALTY_PCT, pct);
    }

    public static double scoreMultiplier(boolean expanded, int purchasedShopMask) {
        return (100 - totalPenaltyPct(expanded, purchasedShopMask)) / 100.0;
    }

    static boolean hasExplicitSeed(MatchConfig cfg) {
        return cfg != null && cfg.seedCode() != null && !cfg.seedCode().isBlank();
    }

    public static String normalizeOrCreateSeed(String raw) {
        if (raw != null && !raw.isBlank()) {
            String cleaned = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9-]", "");
            if (!cleaned.isEmpty()) {
                return cleaned.length() > 16 ? cleaned.substring(0, 16) : cleaned;
            }
        }
        StringBuilder sb = new StringBuilder("EG-");
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        for (int i = 0; i < 6; i++) {
            sb.append(SEED_ALPHABET.charAt(rng.nextInt(SEED_ALPHABET.length())));
        }
        return sb.toString();
    }

    static long seedToLong(String code) {
        long h = 0xCBF29CE484222325L;
        if (code != null) {
            for (int i = 0; i < code.length(); i++) {
                h ^= code.charAt(i);
                h *= 0x100000001B3L;
            }
        }
        return h;
    }

    private void appendShuffledPass(List<String> history) {
        List<SoloLocationCatalog.Entry> pool;
        if (config.mode().isLandmarkMode()) {
            List<SoloLandmarkCatalog.Landmark> landmarks = SoloLandmarkCatalog.forPool(config.pool());
            pool = new ArrayList<>(landmarks.size());
            for (SoloLandmarkCatalog.Landmark lm : landmarks) {
                pool.add(lm.toLocationEntry());
            }
        } else {
            pool = new ArrayList<>(SoloLocationCatalog.forPool(config.pool()));
        }
        Random rng = new Random(numericSeed ^ ((long) generationPass++ * 0x94D049BB133111EBL));
        Collections.shuffle(pool, rng);
        if (history != null && !history.isEmpty()) {
            pool.sort(Comparator.comparingInt(e -> history.indexOf(e.id())));
        }
        spreadCountries(pool);
        sequence.addAll(pool);
    }

    private static void spreadCountries(List<SoloLocationCatalog.Entry> list) {
        for (int i = 1; i < list.size() - 1; i++) {
            if (!list.get(i).countryCode().equals(list.get(i - 1).countryCode())) continue;
            int searchLimit = Math.min(list.size(), i + 12);
            for (int j = i + 1; j < searchLimit; j++) {
                if (!list.get(j).countryCode().equals(list.get(i - 1).countryCode())) {
                    Collections.swap(list, i, j);
                    break;
                }
            }
        }
    }

    private void ensureIndex(int idx) {
        while (idx >= sequence.size()) {
            appendShuffledPass(List.of());
        }
    }

    static String identify(double lat, double lon) {
        SoloLocationCatalog.Entry e = SoloLocationCatalog.nearestKnown(lat, lon, 3000.0);
        return e == null ? "" : e.id();
    }

    MatchConfig config() { return config; }
    String seedCode() { return seedCode; }

    SoloLocationCatalog.Entry currentEntry() {
        ensureIndex(results.size());
        return sequence.get(results.size());
    }

    SoloLocationCatalog.Entry entryFor(boolean nextRound) {
        int idx = results.size() + (nextRound ? 1 : 0);
        ensureIndex(idx);
        return sequence.get(idx);
    }

    long pointSeed(boolean nextRound) {
        int idx = results.size() + (nextRound ? 1 : 0);
        return numericSeed ^ ((long) (idx + 1) * 0xD6E8FEB86659FD93L);
    }

    String currentLocation() { return currentEntry().id(); }

    SoloLandmarkCatalog.Landmark currentLandmark() {
        return config.mode().isLandmarkMode() ? SoloLandmarkCatalog.byId(currentLocation()) : null;
    }

    SoloLandmarkCatalog.Landmark landmarkFor(boolean nextRound) {
        return config.mode().isLandmarkMode() ? SoloLandmarkCatalog.byId(entryFor(nextRound).id()) : null;
    }

    int completed() { return results.size(); }

    GpsCoords generationTarget(boolean nextRound) {
        SoloLandmarkCatalog.Landmark lm = landmarkFor(nextRound);
        if (lm != null) return lm.centerMidpoint();
        SoloLocationCatalog.Entry e = entryFor(nextRound);
        return new GpsCoords(e.lat(), e.lon());
    }

    void replaceCurrentLocation(List<String> history) {
        int curIdx = results.size();
        ensureIndex(curIdx + 1);
        SoloLocationCatalog.Entry rejected = sequence.get(curIdx);
        for (int j = curIdx + 2; j < sequence.size(); j++) {
            if (!sequence.get(j).id().equals(rejected.id())) {
                sequence.set(curIdx, sequence.get(j));
                sequence.remove(j);
                return;
            }
        }
        appendShuffledPass(history);
        sequence.set(curIdx, sequence.removeLast());
    }

    void record(GpsCoords target, GpsCoords guess) {
        record(target, guess, 0, "", "", "en");
    }

    void record(GpsCoords target, GpsCoords guess, int elapsedSeconds) {
        record(target, guess, elapsedSeconds, "", "", "en");
    }

    boolean record(GpsCoords target, GpsCoords guess, int elapsedSeconds,
                   String guessedCountryCode, String guessedCountryName, String lang) {
        return record(target, guess, elapsedSeconds, guessedCountryCode, guessedCountryName, lang, false);
    }

    boolean record(GpsCoords target, GpsCoords guess, int elapsedSeconds,
                   String guessedCountryCode, String guessedCountryName, String lang, boolean expanded) {
        RoundResult result = evaluateCurrentRound(target, guess, elapsedSeconds, guessedCountryCode, guessedCountryName, lang, expanded);
        return recordResult(result);
    }

    RoundResult evaluateCurrentRound(GpsCoords target, GpsCoords guess, int elapsedSeconds,
                                     String guessedCountryCode, String guessedCountryName, String lang, boolean expanded) {
        return evaluateCurrentRound(target, guess, elapsedSeconds, guessedCountryCode, guessedCountryName,
                lang, expanded, BullseyeRules.DEFAULT_TIER);
    }

    RoundResult evaluateCurrentRound(GpsCoords target, GpsCoords guess, int elapsedSeconds,
                                     String guessedCountryCode, String guessedCountryName, String lang,
                                     boolean expanded, int bullseyeTier) {
        return evaluateCurrentRound(target, guess, elapsedSeconds, guessedCountryCode, guessedCountryName,
                lang, expanded, bullseyeTier, null);
    }

    RoundResult evaluateCurrentRound(GpsCoords target, GpsCoords guess, int elapsedSeconds,
                                     String guessedCountryCode, String guessedCountryName, String lang,
                                     boolean expanded, int bullseyeTier, WikipediaService.WikiSummary wiki) {
        return evaluateCurrentRound(target, guess, elapsedSeconds, guessedCountryCode, guessedCountryName,
                lang, expanded, bullseyeTier, wiki, "");
    }

    RoundResult evaluateCurrentRound(GpsCoords target, GpsCoords guess, int elapsedSeconds,
                                     String guessedCountryCode, String guessedCountryName, String lang,
                                     boolean expanded, int bullseyeTier, WikipediaService.WikiSummary wiki,
                                     String guessedCityName) {
        return evaluateCurrentRound(target, guess, elapsedSeconds, guessedCountryCode, guessedCountryName,
                lang, expanded, 0, bullseyeTier, wiki, guessedCityName);
    }

    RoundResult evaluateCurrentRound(GpsCoords target, GpsCoords guess, int elapsedSeconds,
                                     String guessedCountryCode, String guessedCountryName, String lang,
                                     boolean expanded, int purchasedShopMask, int bullseyeTier,
                                     WikipediaService.WikiSummary wiki, String guessedCityName) {
        SoloLocationCatalog.Entry entry = currentEntry();
        SoloLandmarkCatalog.Landmark landmark = currentLandmark();
        double meters = guess == null ? 0.0
                : DistanceCalculator.calculateHaversine(guess.lat(), guess.lon(), target.lat(), target.lon());
        double scale = config.pool().scoreScaleMeters();
        double mult = config.mode().isStreakMode() ? 1.0 : scoreMultiplier(expanded, purchasedShopMask);
        double bullseyeRadiusMeters = 0.0;
        int points;
        if (config.mode() == GameMode.BULLSEYE) {
            bullseyeRadiusMeters = BullseyeRules.radiusMeters(config.pool(), bullseyeTier);
            points = guess == null ? 0 : BullseyeRules.score(config.pool(), bullseyeTier, meters, mult);
        } else {
            int rawPoints = guess == null ? 0 : (int) Math.round(MAX_ROUND_POINTS * Math.exp(-meters / scale));
            points = (mult < 0.999)
                    ? (int) Math.round(rawPoints * mult)
                    : rawPoints;
        }
        boolean landmarkCityStreak = config.mode() == GameMode.LANDMARK_STREAK && landmark != null;
        boolean countryCorrect = guess != null && (landmarkCityStreak
                ? matchesLandmarkCity(landmark, meters, guessedCityName)
                : (!entry.countryCode().isEmpty()
                        && entry.countryCode().equalsIgnoreCase(guessedCountryCode == null ? "" : guessedCountryCode.trim())));
        String wrongGuessLabel = landmarkCityStreak && guessedCityName != null && !guessedCityName.isBlank()
                ? guessedCityName.trim()
                : (guessedCountryName == null ? "" : guessedCountryName);
        int cleanElapsed = Math.max(0, elapsedSeconds);
        boolean bonusPearl = !expanded && purchasedShopMask == 0 && config.movementRule() != MovementRule.NO_MOVE
                && qualifiesSpeedPearl(config.mode(), points, countryCorrect, cleanElapsed);
        String cityLabel = landmark != null ? landmark.displayName(lang) : entry.name(lang);
        String wikiTitle = wiki != null ? clampString(wiki.title(), 120) : "";
        String wikiExtract = wiki != null ? clampWikiExtract(wiki.extract(), 560) : "";
        String wikiUrl = wiki != null ? clampString(wiki.pageUrl(), 256) : "";
        String wikiThumb = wiki != null ? clampString(wiki.thumbnailUrl(), 512) : "";
        return new RoundResult(
                entry.id(),
                cityLabel,
                entry.country(lang),
                entry.countryCode(),
                guess != null,
                guess == null ? 0.0 : guess.lat(),
                guess == null ? 0.0 : guess.lon(),
                target.lat(),
                target.lon(),
                meters,
                points,
                wrongGuessLabel,
                countryCorrect,
                bonusPearl,
                cleanElapsed,
                expanded,
                bullseyeRadiusMeters,
                wikiTitle,
                wikiExtract,
                wikiUrl,
                wikiThumb, wiki != null ? wiki.imageCredit() : WikiImageCredit.EMPTY);
    }

    public static boolean matchesLandmarkCity(SoloLandmarkCatalog.Landmark landmark, double meters, String guessedCity) {
        if (landmark == null) return false;
        if (meters <= LANDMARK_CITY_RADIUS_METERS) return true;
        String normGuess = normalizeCity(guessedCity);
        if (normGuess.isEmpty()) return false;
        String normEn = normalizeCity(landmark.cityEn());
        String normRu = normalizeCity(landmark.cityRu());
        return (!normEn.isEmpty() && normGuess.equals(normEn))
                || (!normRu.isEmpty() && normGuess.equals(normRu));
    }

    private static String normalizeCity(String s) {
        return BUNDLE.normalizeSearch(s);
    }

    private static String clampString(String s, int max) {
        if (s == null || s.isBlank()) return "";
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }

    private static String clampWikiExtract(String s, int max) {
        if (s == null || s.isBlank()) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        if (t.length() <= max) return t;
        int cut = t.lastIndexOf(' ', Math.max(1, max - 1));
        if (cut < max / 2) cut = max - 1;
        return t.substring(0, cut) + "…";
    }

    boolean recordResult(RoundResult result) {
        results.add(result);
        roundSeconds.add(Math.max(0, result.elapsedSeconds()));
        return !config.mode().isStreakMode() || result.countryCorrect();
    }

    int totalDurationSeconds() {
        return roundSeconds.stream().mapToInt(Integer::intValue).sum();
    }

    List<RoundSummary> summaries() {
        var list = new ArrayList<RoundSummary>(results.size());
        for (int i = 0; i < results.size(); i++) {
            RoundResult r = results.get(i);
            int secs = i < roundSeconds.size() ? roundSeconds.get(i) : 0;
            list.add(new RoundSummary(r.location(), r.cityName(), r.hasGuess(), r.meters(), r.points(), secs));
        }
        return List.copyOf(list);
    }

    List<RoundResult> results() {
        return List.copyOf(results);
    }

    LocationPool pool() {
        return config.pool();
    }
}
