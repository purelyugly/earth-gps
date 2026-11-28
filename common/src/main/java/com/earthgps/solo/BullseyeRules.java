package com.earthgps.solo;

import com.earthgps.i18n.LangBundle;
import com.earthgps.net.SoloRoundPayloads.LocationPool;

/**
 * Radius tiers and instant pass/fail scoring rules for GeoGuessing Bullseye mode.
 */
public final class BullseyeRules {
    private static final LangBundle BUNDLE = new LangBundle();
    public static final int TIER_COUNT = 5;
    public static final int DEFAULT_TIER = 2;

    private static final double[] BASE_RADIUS_METERS = {
            25_000.0,
            100_000.0,
            300_000.0,
            900_000.0,
            2_500_000.0
    };

    private static final int[] TIER_POINTS = {
            5000,
            4000,
            3000,
            2000,
            1000
    };

    private BullseyeRules() {}

    public static int clampTier(int tier) {
        return Math.clamp(tier, 0, TIER_COUNT - 1);
    }

    public static int pointsForTier(int tier) {
        return TIER_POINTS[clampTier(tier)];
    }

    public static double radiusMeters(LocationPool pool, int tier) {
        int idx = clampTier(tier);
        double scale = (pool == null ? LocationPool.WORLD.scoreScaleMeters() : pool.scoreScaleMeters())
                / LocationPool.WORLD.scoreScaleMeters();
        double rawKm = (BASE_RADIUS_METERS[idx] * scale) / 1000.0;
        long roundedKm;
        if (rawKm >= 100.0) {
            roundedKm = Math.round(rawKm / 10.0) * 10L;
        } else if (rawKm >= 20.0) {
            roundedKm = Math.round(rawKm / 5.0) * 5L;
        } else {
            roundedKm = Math.max(5L, Math.round(rawKm));
        }
        return roundedKm * 1000.0;
    }

    public static int score(LocationPool pool, int tier, double distanceMeters, boolean expanded) {
        return score(pool, tier, distanceMeters, expanded ? SoloMatch.EXPAND_SCORE_MULTIPLIER : 1.0);
    }

    public static int score(LocationPool pool, int tier, double distanceMeters, double multiplier) {
        if (Double.isNaN(distanceMeters) || distanceMeters < 0.0 || distanceMeters > radiusMeters(pool, tier)) {
            return 0;
        }
        int base = pointsForTier(tier);
        return (int) Math.round(base * Math.clamp(multiplier, 0.0, 1.0));
    }

    public static String formatRadius(double meters, String lang) {
        long km = Math.max(1L, Math.round(meters / 1000.0));
        return km + " " + BUNDLE.template(LangBundle.normalizeLang(lang), "earthgps.unit.km");
    }
}
