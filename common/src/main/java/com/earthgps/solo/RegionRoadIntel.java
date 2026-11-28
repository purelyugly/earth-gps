package com.earthgps.solo;

import java.util.Locale;
import java.util.Set;

/**
 * Offline country-level road, unit, alphabet script, and license-plate style lookups for GeoGuessing shop intel.
 */
public final class RegionRoadIntel {
    private static final Set<String> LHT_COUNTRIES = Set.of(
            "AU", "BD", "BB", "BM", "BT", "BN", "BW", "BS", "CY", "DM", "FJ", "GD", "GY",
            "HK", "IN", "ID", "IE", "JM", "JP", "KE", "KI", "LS", "MO", "MW", "MY", "MV",
            "MT", "MU", "MZ", "NA", "NP", "NZ", "PK", "PG", "KN", "LC", "VC", "WS", "SC",
            "SG", "SB", "ZA", "LK", "SR", "SZ", "TZ", "TH", "TL", "TO", "TT", "TV", "UG",
            "GB", "ZM", "ZW"
    );

    private static final Set<String> MPH_COUNTRIES = Set.of(
            "US", "GB", "LR", "MM", "BS", "BZ", "DM", "GD", "PR"
    );

    private static final Set<String> ISLAND_COUNTRIES = Set.of(
            "AU", "JP", "GB", "IE", "IS", "NZ", "TW", "PH", "ID", "LK", "MG", "CU", "JM",
            "DO", "HT", "PR", "BS", "BB", "CY", "MT", "SG", "MV", "FJ", "GL", "FO", "MU",
            "SC", "HK", "MO", "BH", "CV"
    );

    private static final Set<String> CYRILLIC_COUNTRIES = Set.of(
            "RU", "UA", "BY", "KZ", "KG", "TJ", "MN", "BG"
    );
    private static final Set<String> LATIN_CYRILLIC_COUNTRIES = Set.of(
            "RS", "ME", "MK", "BA", "UZ"
    );
    private static final Set<String> CJK_COUNTRIES = Set.of("JP", "CN", "TW", "HK", "MO");
    private static final Set<String> ARABIC_COUNTRIES = Set.of(
            "SA", "AE", "OM", "QA", "KW", "BH", "JO", "EG", "MA", "DZ", "TN", "LY",
            "IQ", "SY", "LB", "YE", "SD", "IR", "AF", "PK"
    );
    private static final Set<String> DEVANAGARI_COUNTRIES = Set.of("IN", "NP");

    private static final Set<String> EU_BLUE_COUNTRIES = Set.of(
            "FR", "DE", "IT", "ES", "PL", "RO", "CZ", "HU", "SK", "AT", "BE", "PT", "GR",
            "SE", "FI", "DK", "NO", "IE", "HR", "BG", "SI", "LT", "LV", "EE", "RS", "BA",
            "AL", "ME", "MK", "UA", "TR", "CH"
    );
    private static final Set<String> MERCOSUR_COUNTRIES = Set.of("BR", "AR", "UY", "PY");
    private static final Set<String> US_SHORT_COUNTRIES = Set.of("US", "CA", "MX", "PR", "PA", "CR", "DO");

    private RegionRoadIntel() {}

    public static boolean isLeftHandTraffic(String cc) {
        return cc != null && LHT_COUNTRIES.contains(norm(cc));
    }

    public static boolean usesMph(String cc) {
        return cc != null && MPH_COUNTRIES.contains(norm(cc));
    }

    public static boolean isIslandCountry(String cc) {
        return cc != null && ISLAND_COUNTRIES.contains(norm(cc));
    }

    public static String scriptKey(String cc) {
        String c = norm(cc);
        if (c.isEmpty()) return "latin";
        if ("KR".equals(c) || "KP".equals(c)) return "hangul";
        if (CJK_COUNTRIES.contains(c)) return "cjk";
        if ("TH".equals(c)) return "thai";
        if ("GR".equals(c) || "CY".equals(c)) return "greek";
        if ("IL".equals(c)) return "hebrew";
        if ("GE".equals(c)) return "georgian";
        if ("AM".equals(c)) return "armenian";
        if (LATIN_CYRILLIC_COUNTRIES.contains(c)) return "latin_cyrillic";
        if (CYRILLIC_COUNTRIES.contains(c)) return "cyrillic";
        if (ARABIC_COUNTRIES.contains(c)) return "arabic";
        if (DEVANAGARI_COUNTRIES.contains(c)) return "devanagari";
        return "latin";
    }

    public static String plateStyleId(String cc) {
        String c = norm(cc);
        if ("GB".equals(c)) return "uk_split";
        if ("NL".equals(c) || "LU".equals(c) || "CO".equals(c)) return "yellow_solid";
        if ("PT".equals(c) || "IL".equals(c)) return "yellow_eu";
        if ("ID".equals(c) || "MY".equals(c) || "SZ".equals(c)) return "dark_plate";
        if ("JP".equals(c) || "KR".equals(c) || "TW".equals(c)) return "jp_kr_short";
        if (MERCOSUR_COUNTRIES.contains(c)) return "mercosur";
        if (US_SHORT_COUNTRIES.contains(c)) return "us_short";
        if (EU_BLUE_COUNTRIES.contains(c)) return "eu_blue";
        if (CYRILLIC_COUNTRIES.contains(c) || "UZ".equals(c)) return "cis_white";
        return "white_std";
    }

    private static String norm(String cc) {
        return cc == null ? "" : cc.trim().toUpperCase(Locale.ROOT);
    }
}
