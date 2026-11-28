package com.earthgps.geo;

import java.util.Locale;
import java.util.Set;

/**
 * Classifies real-world locations into subtle sky/fog atmosphere profiles and
 * computes celestial sphere latitude tilt for authentic Sun/Moon/Star arcs.
 */
public final class ClimateAtmosphere {
    public enum Profile {
        NONE("none", 0x000000, 0.00f, 0x000000, 0.00f, 1.00f),
        EAST_ASIA_HUMID("east_asia_humid", 0x9ACCD2, 0.34f, 0xB8DDE0, 0.42f, 0.72f),
        JAPAN_KOREA_COASTAL("japan_korea_coastal", 0x93C3DC, 0.26f, 0xC2DCE9, 0.34f, 0.84f),
        MEDITERRANEAN("mediterranean", 0x3D94EB, 0.28f, 0xE2DFC8, 0.28f, 1.05f),
        ARID_DESERT("arid_desert", 0xB8CADF, 0.24f, 0xDECBA8, 0.44f, 0.78f),
        OUTBACK_RED("outback_red", 0x5EA4EA, 0.26f, 0xDFBD9A, 0.42f, 0.86f),
        CENTRAL_ASIA_STEPPE("central_asia_steppe", 0x8FC0EC, 0.24f, 0xDDD4BE, 0.36f, 0.88f),
        HIGH_ALTITUDE("high_altitude", 0x2A78DF, 0.36f, 0xA8CCF0, 0.24f, 1.25f),
        NORDIC_SUBARCTIC("nordic_subarctic", 0x8AB4DB, 0.28f, 0xC9DCE9, 0.32f, 1.08f),
        MARITIME_NORTH("maritime_north", 0x99B4CC, 0.28f, 0xC6D2DC, 0.38f, 0.82f),
        MONSOON_SOUTH_ASIA("monsoon_south_asia", 0xB7C7C8, 0.32f, 0xDBD6BD, 0.46f, 0.68f),
        EQUATORIAL_TROPICS("equatorial_tropics", 0x74C4DC, 0.30f, 0xBBE3DC, 0.38f, 0.76f),
        AFRICAN_SAVANNA("african_savanna", 0x62A8EA, 0.22f, 0xE2CFAA, 0.36f, 0.88f),
        CALIFORNIA_PACIFIC("california_pacific", 0x69AFE8, 0.24f, 0xE4D8BF, 0.34f, 0.85f),
        CONTINENTAL_EUROPE("continental_europe", 0x85B6E2, 0.16f, 0xC8D8E6, 0.22f, 0.94f),
        NORTH_AMERICA_PLAINS("north_america_plains", 0x73B3EC, 0.20f, 0xD2E1EC, 0.24f, 0.98f),
        LATIN_SUBTROPICAL("latin_subtropical", 0x6FBBE8, 0.24f, 0xDCE3CA, 0.32f, 0.86f),
        BOREAL_WINTER("boreal_winter", 0x9BBBD8, 0.28f, 0xDCE7F0, 0.36f, 0.90f);

        private final String key;
        private final int skyRgb;
        private final float skyBlend;
        private final int fogRgb;
        private final float fogBlend;
        private final float hazeFactor;

        Profile(String key, int skyRgb, float skyBlend, int fogRgb, float fogBlend, float hazeFactor) {
            this.key = key;
            this.skyRgb = skyRgb;
            this.skyBlend = skyBlend;
            this.fogRgb = fogRgb;
            this.fogBlend = fogBlend;
            this.hazeFactor = hazeFactor;
        }

        public String key() { return key; }
        public int skyRgb() { return skyRgb; }
        public float skyBlend() { return skyBlend; }
        public int fogRgb() { return fogRgb; }
        public float fogBlend() { return fogBlend; }
        public float hazeFactor() { return hazeFactor; }
    }

    private static final Set<String> MEDITERRANEAN_CC = Set.of(
            "GR", "IT", "ES", "PT", "HR", "ME", "AL", "CY", "MT", "TR", "LB", "TN", "MA");
    private static final Set<String> NORDIC_CC = Set.of("NO", "SE", "FI", "IS", "FO", "GL", "EE");
    private static final Set<String> MARITIME_NORTH_CC = Set.of("GB", "IE", "NL", "BE", "DK", "NZ");
    private static final Set<String> CENTRAL_ASIA_CC = Set.of("KZ", "UZ", "KG", "TJ", "TM", "MN");
    private static final Set<String> ARID_DESERT_CC = Set.of(
            "SA", "AE", "OM", "QA", "KW", "BH", "JO", "EG", "LY", "DZ", "IQ", "YE", "NA", "BW", "NE", "ML");
    private static final Set<String> MONSOON_CC = Set.of("IN", "BD", "PK", "LK", "NP", "TH", "KH", "LA", "MM", "PH");
    private static final Set<String> EQUATORIAL_CC = Set.of("MY", "SG", "ID", "CO", "EC", "PE", "BR", "PA", "CR", "NG", "GH", "KE", "UG", "RW");
    private static final Set<String> SAVANNA_CC = Set.of("ZA", "SZ", "LS", "ZW", "ZM", "TZ", "ET", "SN", "NA");
    private static final Set<String> LATIN_SUBTROPICAL_CC = Set.of("AR", "UY", "CL", "PY", "MX", "GT", "DO", "PR");

    private ClimateAtmosphere() {}

    public static float celestialTiltDegrees(double lat) {
        if (!Double.isFinite(lat)) return 0.0f;
        return (float) Math.clamp(lat, -72.0, 72.0);
    }

    public static Profile byOrdinal(int ord) {
        Profile[] vals = Profile.values();
        return (ord >= 0 && ord < vals.length) ? vals[ord] : Profile.NONE;
    }

    public static Profile classify(
            double lat,
            double lon,
            String countryCode,
            double elevationMeters,
            boolean hasSnow,
            double temperatureC,
            double humidityPct
    ) {
        if (!Double.isFinite(lat) || !Double.isFinite(lon)) return Profile.NONE;
        String cc = countryCode == null ? "" : countryCode.trim().toUpperCase(Locale.ROOT);
        double absLat = Math.abs(lat);

        if (hasSnow || (Double.isFinite(temperatureC) && temperatureC <= -2.0)) {
            return Profile.BOREAL_WINTER;
        }
        if (Double.isFinite(elevationMeters) && elevationMeters >= 1700.0) {
            return Profile.HIGH_ALTITUDE;
        }
        if ("TW".equals(cc) || "HK".equals(cc) || "MO".equals(cc) || "VN".equals(cc)
                || ("CN".equals(cc) && lat < 31.5 && lon > 105.0)) {
            return Profile.EAST_ASIA_HUMID;
        }
        if ("JP".equals(cc) || "KR".equals(cc)) {
            return Profile.JAPAN_KOREA_COASTAL;
        }
        if ("AU".equals(cc)) {
            return (lat > -30.0 && lon < 146.0) ? Profile.OUTBACK_RED : Profile.CALIFORNIA_PACIFIC;
        }
        if (ARID_DESERT_CC.contains(cc)) {
            return Profile.ARID_DESERT;
        }
        if (CENTRAL_ASIA_CC.contains(cc)) {
            return Profile.CENTRAL_ASIA_STEPPE;
        }
        if (MONSOON_CC.contains(cc)) {
            return Profile.MONSOON_SOUTH_ASIA;
        }
        if (NORDIC_CC.contains(cc) || absLat >= 59.0) {
            return Profile.NORDIC_SUBARCTIC;
        }
        if (MARITIME_NORTH_CC.contains(cc) || (lat <= -41.0 && ("CL".equals(cc) || "AR".equals(cc)))) {
            return Profile.MARITIME_NORTH;
        }
        if (MEDITERRANEAN_CC.contains(cc) && lat < 45.5) {
            return Profile.MEDITERRANEAN;
        }
        if ("US".equals(cc)) {
            if (lon < -114.0 && lat >= 31.5 && lat <= 42.5) return Profile.CALIFORNIA_PACIFIC;
            if (lon < -104.0 && lat < 37.5) return Profile.ARID_DESERT;
            return Profile.NORTH_AMERICA_PLAINS;
        }
        if ("CA".equals(cc)) {
            return lat >= 52.0 ? Profile.NORDIC_SUBARCTIC : Profile.NORTH_AMERICA_PLAINS;
        }
        if (EQUATORIAL_CC.contains(cc)) {
            if ("BR".equals(cc) && lat < -18.0) return Profile.LATIN_SUBTROPICAL;
            if (("KE".equals(cc) || "EC".equals(cc) || "PE".equals(cc)) && absLat > 1.5 && lon > -78.0 && lon < 0) {
                return Profile.AFRICAN_SAVANNA;
            }
            return absLat < 16.0 ? Profile.EQUATORIAL_TROPICS : Profile.AFRICAN_SAVANNA;
        }
        if (SAVANNA_CC.contains(cc)) {
            return Profile.AFRICAN_SAVANNA;
        }
        if (LATIN_SUBTROPICAL_CC.contains(cc)) {
            if ("MX".equals(cc) && lat > 23.0 && lon < -101.0) return Profile.ARID_DESERT;
            return Profile.LATIN_SUBTROPICAL;
        }
        if (Double.isFinite(humidityPct) && humidityPct >= 82.0 && absLat < 26.0) {
            return Profile.EQUATORIAL_TROPICS;
        }
        if (absLat < 18.0) {
            return Profile.EQUATORIAL_TROPICS;
        }
        if (lon >= -25.0 && lon <= 65.0 && lat >= 35.0) {
            return Profile.CONTINENTAL_EUROPE;
        }
        if (lon < -30.0) {
            return Profile.NORTH_AMERICA_PLAINS;
        }
        return Profile.CONTINENTAL_EUROPE;
    }
}
