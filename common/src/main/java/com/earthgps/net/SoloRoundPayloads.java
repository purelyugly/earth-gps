package com.earthgps.net;

import com.earthgps.http.WikiImageCredit;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

public final class SoloRoundPayloads {
    public static final int ROUNDS = 5;
    public static final int MIN_ROUNDS = 1;
    public static final int MAX_ROUNDS = 10;
    public static final int MAX_ROUND_POINTS = 5000;
    public static final int ROUND_SECONDS = 180;

    public enum Preparation { IDLE, GENERATING, READY, LOADING, FAILED }
    public enum Phase { LOBBY, GENERATING, EXPLORING, RESULT, FAILED, LOADING, SPAWN_FAILED, SUMMARY }
    public enum Action { START, MARK, CONFIRM, LOBBY, RETURN_TO_START, NEXT, SUMMARY, ABANDON, INSPECT_ARENA, EXPAND }
    public enum ExpandStatus { IDLE, GENERATING, DONE }
    public enum ExpandDir {
        NONE(0, 0, "none"),
        NORTH(0, -1, "north"),
        SOUTH(0, 1, "south"),
        WEST(-1, 0, "west"),
        EAST(1, 0, "east");

        private final int dx;
        private final int dz;
        private final String id;

        ExpandDir(int dx, int dz, String id) {
            this.dx = dx;
            this.dz = dz;
            this.id = id;
        }

        public int dx() { return dx; }
        public int dz() { return dz; }
        public String id() { return id; }
    }
    public enum GameMode {
        CLASSIC, COUNTRY_STREAK, DUELS, BULLSEYE, LANDMARKS, LANDMARK_STREAK;

        public boolean isLandmarkMode() { return this == LANDMARKS || this == LANDMARK_STREAK; }
        public boolean isStreakMode() { return this == COUNTRY_STREAK || this == LANDMARK_STREAK; }
    }
    public enum MovementRule { FREE, PEARLS_ONLY, NO_MOVE }

    public enum SoloEvent {
        REAL_TIME(1 << 0, "real_time", 35),
        REAL_WEATHER(1 << 1, "real_weather", 35),
        DENSE_FOG(1 << 2, "dense_fog", 20),
        SHRINKING_ZONE(1 << 3, "shrinking_zone", 20),
        LOW_GRAVITY(1 << 4, "low_gravity", 20),
        ZOMBIE_APOCALYPSE(1 << 5, "zombie_apocalypse", 0);

        public static final int ALL_MASK;
        static {
            int m = 0;
            for (SoloEvent ev : values()) m |= ev.bit;
            ALL_MASK = m;
        }

        private final int bit;
        private final String id;
        private final int defaultChance;

        SoloEvent(int bit, String id, int defaultChance) {
            this.bit = bit;
            this.id = id;
            this.defaultChance = defaultChance;
        }

        public int bit() { return bit; }
        public String id() { return id; }
        public int defaultChance() { return defaultChance; }
        public boolean enabledIn(int mask) { return (mask & bit) != 0; }

        public static List<Integer> defaultChances() {
            SoloEvent[] events = values();
            List<Integer> out = new ArrayList<>(events.length);
            for (SoloEvent ev : events) out.add(ev.defaultChance);
            return List.copyOf(out);
        }

        public static List<Integer> normalizeChances(List<Integer> raw) {
            SoloEvent[] events = values();
            List<Integer> out = new ArrayList<>(events.length);
            for (int i = 0; i < events.length; i++) {
                int v = (raw != null && i < raw.size() && raw.get(i) != null)
                        ? raw.get(i)
                        : events[i].defaultChance;
                out.add(snapChance(v));
            }
            return List.copyOf(out);
        }

        public static List<Integer> chancesFromMask(int mask) {
            SoloEvent[] events = values();
            List<Integer> out = new ArrayList<>(events.length);
            for (SoloEvent ev : events) {
                if (!ev.enabledIn(mask)) {
                    out.add(0);
                } else {
                    out.add(ev.defaultChance > 0 ? ev.defaultChance : 25);
                }
            }
            return List.copyOf(out);
        }

        public static int maskFromChances(List<Integer> chances) {
            List<Integer> norm = normalizeChances(chances);
            SoloEvent[] events = values();
            int mask = 0;
            for (int i = 0; i < events.length; i++) {
                if (norm.get(i) > 0) mask |= events[i].bit;
            }
            return mask;
        }

        public static int chanceOf(List<Integer> chances, SoloEvent ev) {
            if (chances == null || ev.ordinal() >= chances.size()) return ev.defaultChance;
            Integer v = chances.get(ev.ordinal());
            return snapChance(v == null ? ev.defaultChance : v);
        }

        public static int snapChance(int raw) {
            int clamped = Math.clamp(raw, 0, 100);
            return Math.round(clamped / 5.0f) * 5;
        }
    }

    public enum LocationPool {
        WORLD(2_000_000.0),
        METROPOLIS(2_000_000.0),
        EUROPE(550_000.0),
        ASIA(1_100_000.0),
        AMERICAS(1_100_000.0),
        CIS(1_100_000.0);

        private final double scaleMeters;
        LocationPool(double scaleMeters) { this.scaleMeters = scaleMeters; }
        public double scoreScaleMeters() { return scaleMeters; }
    }

    public enum ArenaSize {
        COMPACT(256),
        SMALL(384),
        MEDIUM(768);

        private final int blocks;
        ArenaSize(int blocks) { this.blocks = blocks; }
        public int blocks() { return blocks; }
    }

    public record MatchConfig(
            GameMode mode,
            LocationPool pool,
            int roundCount,
            int roundSeconds,
            ArenaSize arenaSize,
            MovementRule movementRule,
            int eventMask,
            String seedCode,
            boolean coop,
            boolean showOpponents,
            int pressureSeconds,
            int duelStartHp,
            boolean duelTeams,
            List<Integer> eventChances,
            boolean shopEnabled
    ) {
        public static final int MAX_PRESSURE_SECONDS = 30;
        public static final int DEFAULT_PRESSURE_SECONDS = 20;
        public static final int DEFAULT_DUEL_HP = 6000;
        public static final MatchConfig DEFAULT = new MatchConfig(
                GameMode.CLASSIC, LocationPool.WORLD, ROUNDS, ROUND_SECONDS,
                ArenaSize.SMALL, MovementRule.FREE, 0, "", false, false, DEFAULT_PRESSURE_SECONDS,
                DEFAULT_DUEL_HP, false, SoloEvent.chancesFromMask(0), true);

        public MatchConfig(GameMode mode, LocationPool pool, int roundSeconds, ArenaSize arenaSize, String seedCode) {
            this(mode, pool, ROUNDS, roundSeconds, arenaSize, MovementRule.FREE, 0, seedCode,
                    false, false, DEFAULT_PRESSURE_SECONDS, DEFAULT_DUEL_HP, false, SoloEvent.chancesFromMask(0), true);
        }

        public MatchConfig(GameMode mode, LocationPool pool, int roundCount, int roundSeconds,
                           ArenaSize arenaSize, MovementRule movementRule, int eventMask, String seedCode) {
            this(mode, pool, roundCount, roundSeconds, arenaSize, movementRule, eventMask, seedCode,
                    false, false, DEFAULT_PRESSURE_SECONDS, DEFAULT_DUEL_HP, false, SoloEvent.chancesFromMask(eventMask), true);
        }

        public MatchConfig(GameMode mode, LocationPool pool, int roundCount, int roundSeconds,
                           ArenaSize arenaSize, MovementRule movementRule, int eventMask, String seedCode,
                           boolean coop, boolean showOpponents, int pressureSeconds) {
            this(mode, pool, roundCount, roundSeconds, arenaSize, movementRule, eventMask, seedCode,
                    coop, showOpponents, pressureSeconds, DEFAULT_DUEL_HP, false, SoloEvent.chancesFromMask(eventMask), true);
        }

        public MatchConfig(GameMode mode, LocationPool pool, int roundCount, int roundSeconds,
                           ArenaSize arenaSize, MovementRule movementRule, int eventMask, String seedCode,
                           boolean coop, boolean showOpponents, int pressureSeconds,
                           int duelStartHp, boolean duelTeams) {
            this(mode, pool, roundCount, roundSeconds, arenaSize, movementRule, eventMask, seedCode,
                    coop, showOpponents, pressureSeconds, duelStartHp, duelTeams, SoloEvent.chancesFromMask(eventMask), true);
        }

        public MatchConfig(GameMode mode, LocationPool pool, int roundCount, int roundSeconds,
                           ArenaSize arenaSize, MovementRule movementRule, int eventMask, String seedCode,
                           boolean coop, boolean showOpponents, int pressureSeconds,
                           int duelStartHp, boolean duelTeams, List<Integer> eventChances) {
            this(mode, pool, roundCount, roundSeconds, arenaSize, movementRule, eventMask, seedCode,
                    coop, showOpponents, pressureSeconds, duelStartHp, duelTeams, eventChances, true);
        }

        public MatchConfig {
            mode = mode == null ? GameMode.CLASSIC : mode;
            pool = pool == null ? LocationPool.WORLD : pool;
            roundCount = Math.clamp(roundCount, MIN_ROUNDS, MAX_ROUNDS);
            roundSeconds = Math.clamp(roundSeconds, 0, 600);
            arenaSize = arenaSize == null ? ArenaSize.SMALL : arenaSize;
            movementRule = movementRule == null ? MovementRule.FREE : movementRule;
            List<Integer> normalized = eventChances == null
                    ? SoloEvent.chancesFromMask(eventMask)
                    : SoloEvent.normalizeChances(eventChances);
            eventChances = normalized;
            eventMask = SoloEvent.maskFromChances(normalized);
            seedCode = seedCode == null ? "" : seedCode.trim();
            pressureSeconds = Math.clamp(pressureSeconds, 0, MAX_PRESSURE_SECONDS);
            duelStartHp = duelStartHp <= 0 ? DEFAULT_DUEL_HP : Math.clamp(duelStartHp, 1000, 20000);
        }

        public void write(FriendlyByteBuf buf) {
            buf.writeEnum(mode);
            buf.writeEnum(pool);
            buf.writeVarInt(roundCount);
            buf.writeVarInt(roundSeconds);
            buf.writeEnum(arenaSize);
            buf.writeEnum(movementRule);
            buf.writeVarInt(eventMask);
            buf.writeUtf(seedCode, 24);
            buf.writeBoolean(coop);
            buf.writeBoolean(showOpponents);
            buf.writeVarInt(pressureSeconds);
            buf.writeVarInt(duelStartHp);
            buf.writeBoolean(duelTeams);
            buf.writeVarInt(eventChances.size());
            for (int c : eventChances) buf.writeVarInt(c);
            buf.writeBoolean(shopEnabled);
        }

        public static MatchConfig read(FriendlyByteBuf buf) {
            GameMode mode = buf.readEnum(GameMode.class);
            LocationPool pool = buf.readEnum(LocationPool.class);
            int roundCount = buf.readVarInt();
            int roundSeconds = buf.readVarInt();
            ArenaSize arenaSize = buf.readEnum(ArenaSize.class);
            MovementRule movementRule = buf.readEnum(MovementRule.class);
            int eventMask = buf.readVarInt();
            String seedCode = buf.readUtf(24);
            boolean coop = buf.readBoolean();
            boolean showOpponents = buf.readBoolean();
            int pressureSeconds = buf.readVarInt();
            int duelStartHp = buf.readVarInt();
            boolean duelTeams = buf.readBoolean();
            int len = Math.clamp(buf.readVarInt(), 0, 32);
            List<Integer> chances = new ArrayList<>(len);
            for (int i = 0; i < len; i++) chances.add(buf.readVarInt());
            boolean shopEnabled = buf.readBoolean();
            return new MatchConfig(
                    mode, pool, roundCount, roundSeconds, arenaSize, movementRule,
                    eventMask, seedCode, coop, showOpponents, pressureSeconds, duelStartHp, duelTeams, chances, shopEnabled
            );
        }
    }

    private SoloRoundPayloads() {}

    public record Input(Action action, int round, double lat, double lon, MatchConfig config, ExpandDir expandDir, int bullseyeTier) implements CustomPacketPayload {
        public Input(Action action, int round, double lat, double lon) {
            this(action, round, lat, lon, MatchConfig.DEFAULT, ExpandDir.NONE, 2);
        }

        public Input(Action action, int round, double lat, double lon, MatchConfig config) {
            this(action, round, lat, lon, config, ExpandDir.NONE, 2);
        }

        public Input(Action action, int round, double lat, double lon, MatchConfig config, ExpandDir expandDir) {
            this(action, round, lat, lon, config, expandDir, 2);
        }

        public static final Type<Input> TYPE = new Type<>(Identifier.fromNamespaceAndPath("earthgps", "solo_input_v9"));
        public static final StreamCodec<FriendlyByteBuf, Input> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeEnum(p.action);
            buf.writeVarInt(p.round);
            buf.writeDouble(p.lat);
            buf.writeDouble(p.lon);
            (p.config == null ? MatchConfig.DEFAULT : p.config).write(buf);
            buf.writeEnum(p.expandDir == null ? ExpandDir.NONE : p.expandDir);
            buf.writeVarInt(p.bullseyeTier);
        }, buf -> new Input(buf.readEnum(Action.class), buf.readVarInt(), buf.readDouble(), buf.readDouble(),
                MatchConfig.read(buf), buf.readEnum(ExpandDir.class), buf.readVarInt()));

        @Override
        public Type<Input> type() { return TYPE; }
    }

    public record RoundResult(
            String location,
            String cityName,
            String countryName,
            String countryCode,
            boolean hasGuess,
            double guessLat,
            double guessLon,
            double answerLat,
            double answerLon,
            double meters,
            int points,
            String guessedCountryName,
            boolean countryCorrect,
            boolean bonusPearl,
            int elapsedSeconds,
            boolean expanded,
            double bullseyeRadiusMeters,
            String wikiTitle,
            String wikiExtract,
            String wikiUrl,
            String wikiThumbUrl,
            WikiImageCredit imageCredit
    ) {
        public RoundResult {
            imageCredit = imageCredit == null ? WikiImageCredit.EMPTY : imageCredit;
            if (!imageCredit.reusable()) wikiThumbUrl = "";
        }
        public RoundResult(String location, boolean hasGuess, double guessLat, double guessLon,
                           double answerLat, double answerLon, double meters, int points) {
            this(location, "", "", "", hasGuess, guessLat, guessLon, answerLat, answerLon, meters, points, "", false, false, 0, false, 0.0, "", "", "", "", WikiImageCredit.EMPTY);
        }

        public RoundResult(String location, String cityName, String countryName, String countryCode,
                           boolean hasGuess, double guessLat, double guessLon, double answerLat, double answerLon,
                           double meters, int points, String guessedCountryName, boolean countryCorrect,
                           boolean bonusPearl, int elapsedSeconds) {
            this(location, cityName, countryName, countryCode, hasGuess, guessLat, guessLon, answerLat, answerLon,
                    meters, points, guessedCountryName, countryCorrect, bonusPearl, elapsedSeconds, false, 0.0, "", "", "", "", WikiImageCredit.EMPTY);
        }

        public RoundResult(String location, String cityName, String countryName, String countryCode,
                           boolean hasGuess, double guessLat, double guessLon, double answerLat, double answerLon,
                           double meters, int points, String guessedCountryName, boolean countryCorrect,
                           boolean bonusPearl, int elapsedSeconds, boolean expanded) {
            this(location, cityName, countryName, countryCode, hasGuess, guessLat, guessLon, answerLat, answerLon,
                    meters, points, guessedCountryName, countryCorrect, bonusPearl, elapsedSeconds, expanded, 0.0, "", "", "", "", WikiImageCredit.EMPTY);
        }

        public RoundResult(String location, String cityName, String countryName, String countryCode,
                           boolean hasGuess, double guessLat, double guessLon, double answerLat, double answerLon,
                           double meters, int points, String guessedCountryName, boolean countryCorrect,
                           boolean bonusPearl, int elapsedSeconds, boolean expanded, double bullseyeRadiusMeters) {
            this(location, cityName, countryName, countryCode, hasGuess, guessLat, guessLon, answerLat, answerLon,
                    meters, points, guessedCountryName, countryCorrect, bonusPearl, elapsedSeconds, expanded, bullseyeRadiusMeters,
                    "", "", "", "", WikiImageCredit.EMPTY);
        }

        public static int total(List<RoundResult> results) {
            return results.stream().mapToInt(RoundResult::points).sum();
        }

        private void write(FriendlyByteBuf buf) {
            buf.writeUtf(location == null ? "" : location, 64);
            buf.writeUtf(cityName == null ? "" : cityName, 80);
            buf.writeUtf(countryName == null ? "" : countryName, 64);
            buf.writeUtf(countryCode == null ? "" : countryCode, 8);
            buf.writeBoolean(hasGuess);
            buf.writeDouble(guessLat);
            buf.writeDouble(guessLon);
            buf.writeDouble(answerLat);
            buf.writeDouble(answerLon);
            buf.writeDouble(meters);
            buf.writeVarInt(points);
            buf.writeUtf(guessedCountryName == null ? "" : guessedCountryName, 64);
            buf.writeBoolean(countryCorrect);
            buf.writeBoolean(bonusPearl);
            buf.writeVarInt(elapsedSeconds);
            buf.writeBoolean(expanded);
            buf.writeDouble(bullseyeRadiusMeters);
            buf.writeUtf(wikiTitle == null ? "" : wikiTitle, 120);
            buf.writeUtf(wikiExtract == null ? "" : wikiExtract, 640);
            buf.writeUtf(wikiUrl == null ? "" : wikiUrl, 256);
            buf.writeUtf(wikiThumbUrl == null ? "" : wikiThumbUrl, 512);
            imageCredit.write(buf);
        }

        private static RoundResult read(FriendlyByteBuf buf) {
            return new RoundResult(buf.readUtf(64), buf.readUtf(80), buf.readUtf(64), buf.readUtf(8),
                    buf.readBoolean(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readVarInt(),
                    buf.readUtf(64), buf.readBoolean(), buf.readBoolean(), buf.readVarInt(), buf.readBoolean(), buf.readDouble(),
                    buf.readUtf(120), buf.readUtf(640), buf.readUtf(256), buf.readUtf(512), WikiImageCredit.read(buf));
        }
    }

    public record RoundSummary(String location, String cityName, boolean hasGuess, double meters, int points, int seconds) {
        public RoundSummary(String location, boolean hasGuess, double meters, int points, int seconds) {
            this(location, "", hasGuess, meters, points, seconds);
        }

        private void write(FriendlyByteBuf buf) {
            buf.writeUtf(location == null ? "" : location, 64);
            buf.writeUtf(cityName == null ? "" : cityName, 80);
            buf.writeBoolean(hasGuess);
            buf.writeDouble(meters);
            buf.writeVarInt(points);
            buf.writeVarInt(seconds);
        }

        private static RoundSummary read(FriendlyByteBuf buf) {
            return new RoundSummary(buf.readUtf(64), buf.readUtf(80), buf.readBoolean(),
                    buf.readDouble(), buf.readVarInt(), buf.readVarInt());
        }
    }

    public record Score(
            int points,
            int bestRound,
            long playedAt,
            String playerName,
            int durationSeconds,
            GameMode mode,
            LocationPool pool,
            int streak,
            int roundCount,
            MovementRule movementRule,
            List<RoundSummary> rounds
    ) {
        public Score(int points, int bestRound, long playedAt, String playerName, int durationSeconds,
                     List<RoundSummary> rounds) {
            this(points, bestRound, playedAt, playerName, durationSeconds,
                    GameMode.CLASSIC, LocationPool.WORLD, 0,
                    rounds == null || rounds.isEmpty() ? ROUNDS : rounds.size(),
                    MovementRule.FREE, rounds);
        }

        public Score {
            playerName = playerName == null ? "" : playerName;
            mode = mode == null ? GameMode.CLASSIC : mode;
            pool = pool == null ? LocationPool.WORLD : pool;
            movementRule = movementRule == null ? MovementRule.FREE : movementRule;
            rounds = rounds == null ? List.of() : List.copyOf(rounds);
            if (roundCount <= 0) {
                roundCount = rounds.isEmpty() ? ROUNDS : rounds.size();
            }
        }
    }

    public record State(
            Phase phase,
            int round,
            List<RoundResult> results,
            Preparation preparation,
            boolean advancing,
            List<Score> records,
            boolean newRecord,
            MatchConfig config,
            int streak,
            boolean streakBroken,
            int activeEventsMask,
            boolean inspecting,
            ExpandStatus expandStatus,
            ExpandDir expandDir,
            boolean arnisAvailable
    ) implements CustomPacketPayload {
        public State(Phase phase, int round, List<RoundResult> results, Preparation preparation,
                     boolean advancing, List<Score> records, boolean newRecord) {
            this(phase, round, results, preparation, advancing, records, newRecord,
                    MatchConfig.DEFAULT, 0, false, 0, false, ExpandStatus.IDLE, ExpandDir.NONE, true);
        }

        public State(Phase phase, int round, List<RoundResult> results, Preparation preparation,
                     boolean advancing, List<Score> records, boolean newRecord,
                     MatchConfig config, int streak, boolean streakBroken,
                     int activeEventsMask, boolean inspecting) {
            this(phase, round, results, preparation, advancing, records, newRecord,
                    config, streak, streakBroken, activeEventsMask, inspecting,
                    ExpandStatus.IDLE, ExpandDir.NONE, true);
        }

        public static final Type<State> TYPE = new Type<>(Identifier.fromNamespaceAndPath("earthgps", "solo_match_state_v15"));
        public static final StreamCodec<FriendlyByteBuf, State> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeEnum(p.phase);
            buf.writeVarInt(p.round);
            buf.writeEnum(p.preparation);
            buf.writeBoolean(p.advancing);
            buf.writeVarInt(p.results.size());
            for (RoundResult result : p.results) result.write(buf);
            buf.writeVarInt(p.records.size());
            for (Score score : p.records) {
                buf.writeVarInt(score.points());
                buf.writeVarInt(score.bestRound());
                buf.writeLong(score.playedAt());
                buf.writeUtf(score.playerName(), 32);
                buf.writeVarInt(score.durationSeconds());
                buf.writeEnum(score.mode());
                buf.writeEnum(score.pool());
                buf.writeVarInt(score.streak());
                buf.writeVarInt(score.roundCount());
                buf.writeEnum(score.movementRule());
                buf.writeVarInt(score.rounds().size());
                for (RoundSummary rs : score.rounds()) rs.write(buf);
            }
            buf.writeBoolean(p.newRecord);
            (p.config == null ? MatchConfig.DEFAULT : p.config).write(buf);
            buf.writeVarInt(p.streak);
            buf.writeBoolean(p.streakBroken);
            buf.writeVarInt(p.activeEventsMask);
            buf.writeBoolean(p.inspecting);
            buf.writeEnum(p.expandStatus == null ? ExpandStatus.IDLE : p.expandStatus);
            buf.writeEnum(p.expandDir == null ? ExpandDir.NONE : p.expandDir);
            buf.writeBoolean(p.arnisAvailable);
        }, buf -> {
            Phase phase = buf.readEnum(Phase.class);
            int round = buf.readVarInt();
            Preparation preparation = buf.readEnum(Preparation.class);
            boolean advancing = buf.readBoolean();
            int count = buf.readVarInt();
            if (count < 0 || count > 100) throw new IllegalArgumentException("Invalid round results count");
            var results = new ArrayList<RoundResult>(count);
            for (int i = 0; i < count; i++) results.add(RoundResult.read(buf));
            int scores = buf.readVarInt();
            if (scores < 0 || scores > 64) throw new IllegalArgumentException("Invalid world record count");
            var records = new ArrayList<Score>(scores);
            for (int i = 0; i < scores; i++) {
                int pts = buf.readVarInt();
                int best = buf.readVarInt();
                long playedAt = buf.readLong();
                String playerName = buf.readUtf(32);
                int duration = buf.readVarInt();
                GameMode mode = buf.readEnum(GameMode.class);
                LocationPool pool = buf.readEnum(LocationPool.class);
                int streak = buf.readVarInt();
                int roundCount = buf.readVarInt();
                MovementRule mv = buf.readEnum(MovementRule.class);
                int rc = buf.readVarInt();
                if (rc < 0 || rc > 100) throw new IllegalArgumentException("Invalid record round count");
                var rounds = new ArrayList<RoundSummary>(rc);
                for (int r = 0; r < rc; r++) rounds.add(RoundSummary.read(buf));
                records.add(new Score(pts, best, playedAt, playerName, duration, mode, pool, streak, roundCount, mv, rounds));
            }
            return new State(phase, round, List.copyOf(results), preparation, advancing,
                    List.copyOf(records), buf.readBoolean(), MatchConfig.read(buf),
                    buf.readVarInt(), buf.readBoolean(), buf.readVarInt(), buf.readBoolean(),
                    buf.readEnum(ExpandStatus.class), buf.readEnum(ExpandDir.class), buf.readBoolean());
        });

        public int total() { return RoundResult.total(results); }

        @Override
        public Type<State> type() { return TYPE; }
    }

    public record Clock(int seconds, int totalSeconds, boolean slowed) implements CustomPacketPayload {
        public Clock(int seconds, int totalSeconds) {
            this(seconds, totalSeconds, false);
        }

        public static final Type<Clock> TYPE = new Type<>(Identifier.fromNamespaceAndPath("earthgps", "solo_clock_v3"));
        public static final StreamCodec<FriendlyByteBuf, Clock> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.seconds);
                    buf.writeVarInt(p.totalSeconds);
                    buf.writeBoolean(p.slowed);
                },
                buf -> new Clock(buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));

        @Override
        public Type<Clock> type() { return TYPE; }
    }

    public record ArenaBorder(
            boolean active,
            double minX,
            double maxX,
            double minZ,
            double maxZ,
            double anchorY,
            ExpandDir expandingDir,
            boolean justExpanded
    ) implements CustomPacketPayload {
        public static final Type<ArenaBorder> TYPE = new Type<>(Identifier.fromNamespaceAndPath("earthgps", "solo_arena_border_v2"));
        public static final StreamCodec<FriendlyByteBuf, ArenaBorder> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.active);
                    buf.writeDouble(p.minX);
                    buf.writeDouble(p.maxX);
                    buf.writeDouble(p.minZ);
                    buf.writeDouble(p.maxZ);
                    buf.writeDouble(p.anchorY);
                    buf.writeEnum(p.expandingDir == null ? ExpandDir.NONE : p.expandingDir);
                    buf.writeBoolean(p.justExpanded);
                },
                buf -> new ArenaBorder(
                        buf.readBoolean(),
                        buf.readDouble(),
                        buf.readDouble(),
                        buf.readDouble(),
                        buf.readDouble(),
                        buf.readDouble(),
                        buf.readEnum(ExpandDir.class),
                        buf.readBoolean()));

        @Override
        public Type<ArenaBorder> type() { return TYPE; }
    }
}
