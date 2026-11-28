package com.earthgps.solo;

/**
 * GeoGuessing Duels / Team Duels combat math tuned for crisp 5-7 round matches:
 * no healing, accelerated multiplier escalation from Round 4 (1v1) / Round 3 (Teams),
 * and a round-winner distance bonus so blind rounds still advance the match.
 */
public final class DuelRules {
    public static final int DEFAULT_START_HP = 6000;
    public static final int DEFAULT_PRESSURE_SECONDS = 15;
    public static final int[] HP_PRESETS = {3000, 6000, 10000};
    public static final int ROUND_WIN_BASE_BONUS = 250;
    public static final double MIN_DISTANCE_EDGE_METERS = 200_000.0;

    public record RoundOutcome(
            int scoreA,
            int scoreB,
            double multiplier,
            int damageToA,
            int damageToB,
            int newHpA,
            int newHpB,
            int winningTeam // 0 = ongoing, 1 = Team A KO win, 2 = Team B KO win
    ) {}

    private DuelRules() {}

    public static int clampStartHp(int raw) {
        if (raw <= 0) return DEFAULT_START_HP;
        return Math.clamp(raw, 1000, 20000);
    }

    /**
     * Snappy multiplier escalation:
     * 1v1: R1-3 = 1.0x, R4 = 1.5x, R5 = 2.0x, R6 = 2.5x, R7 = 3.0x, R8 = 4.0x, R9+ = 5.0x+
     * Team Duels: starts 1 round earlier (R1-2 = 1.0x, R3 = 1.5x, ...).
     */
    public static double multiplierForRound(int roundNumber, boolean teamDuels) {
        int r = teamDuels ? (roundNumber + 1) : roundNumber;
        if (r <= 3) return 1.0;
        if (r == 4) return 1.5;
        if (r == 5) return 2.0;
        if (r == 6) return 2.5;
        if (r == 7) return 3.0;
        return 3.0 + (r - 7); // R8 = 4.0x, R9 = 5.0x, ...
    }

    public static RoundOutcome resolveRound(int scoreA, int scoreB, int hpA, int hpB, int roundNumber, boolean teamDuels) {
        return resolveRound(scoreA, scoreB, -1.0, -1.0, hpA, hpB, roundNumber, teamDuels);
    }

    public static RoundOutcome resolveRound(int scoreA, int scoreB, double distMetersA, double distMetersB,
                                            int hpA, int hpB, int roundNumber, boolean teamDuels) {
        int a = Math.max(0, scoreA);
        int b = Math.max(0, scoreB);
        int curA = Math.max(0, hpA);
        int curB = Math.max(0, hpB);
        double mult = multiplierForRound(roundNumber, teamDuels);

        int dmgA = 0;
        int dmgB = 0;
        boolean hasDist = distMetersA >= 0.0 && distMetersB >= 0.0;
        boolean aClearlyCloser = hasDist && (distMetersB - distMetersA) >= MIN_DISTANCE_EDGE_METERS;
        boolean bClearlyCloser = hasDist && (distMetersA - distMetersB) >= MIN_DISTANCE_EDGE_METERS;

        if (a > b || (a == b && aClearlyCloser)) {
            int baseDiff = a - b;
            int bonus = (baseDiff >= 100 || aClearlyCloser) ? ROUND_WIN_BASE_BONUS : 0;
            dmgB = (int) Math.round((baseDiff + bonus) * mult);
        } else if (b > a || (a == b && bClearlyCloser)) {
            int baseDiff = b - a;
            int bonus = (baseDiff >= 100 || bClearlyCloser) ? ROUND_WIN_BASE_BONUS : 0;
            dmgA = (int) Math.round((baseDiff + bonus) * mult);
        }

        int nextA = Math.max(0, curA - dmgA);
        int nextB = Math.max(0, curB - dmgB);

        int winner = 0;
        if (nextA == 0 && nextB > 0) winner = 2;
        else if (nextB == 0 && nextA > 0) winner = 1;
        else if (nextA == 0 && nextB == 0) winner = (a >= b) ? 1 : 2;

        return new RoundOutcome(a, b, mult, dmgA, dmgB, nextA, nextB, winner);
    }

    public static String formatMultiplier(double mult) {
        if (Math.abs(mult - Math.rint(mult)) < 0.01) {
            return "\u00d7" + (int) Math.rint(mult);
        }
        return String.format(java.util.Locale.ROOT, "\u00d7%.1f", mult);
    }
}
