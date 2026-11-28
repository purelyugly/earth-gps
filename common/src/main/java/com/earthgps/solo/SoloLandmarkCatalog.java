package com.earthgps.solo;

import com.earthgps.i18n.LangBundle;
import com.earthgps.geo.DistanceCalculator;
import com.earthgps.geo.MercatorProjection.GpsCoords;
import com.earthgps.net.SoloRoundPayloads.LocationPool;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Loads the curated worldwide landmarks catalog used for Landmarks and Landmark Streak modes.
 */
public final class SoloLandmarkCatalog {
    private static final LangBundle BUNDLE = new LangBundle();
    private static final String RESOURCE_PATH = "/assets/earthgps/solo_landmarks.json";

    public record Landmark(
            String id,
            String nameRu,
            String nameEn,
            String cityRu,
            String cityEn,
            String countryCode,
            String countryRu,
            String countryEn,
            double lat,
            double lon,
            double spawnLat,
            double spawnLon,
            String wikiEn,
            String wikiRu,
            Set<LocationPool> pools
    ) {
        public String name(String lang) {
            return lang != null && lang.startsWith("ru") ? nameRu : nameEn;
        }

        public String city(String lang) {
            return lang != null && lang.startsWith("ru") ? cityRu : cityEn;
        }

        public String country(String lang) {
            return lang != null && lang.startsWith("ru") ? countryRu : countryEn;
        }

        public String displayName(String lang) {
            String n = name(lang);
            String c = city(lang);
            if (c == null || c.isBlank() || c.equalsIgnoreCase(n)) return n;
            return n + " · " + c;
        }

        public String wikiTitle(String lang) {
            if (lang != null && lang.startsWith("ru") && wikiRu != null && !wikiRu.isBlank()) {
                return wikiRu;
            }
            return wikiEn != null && !wikiEn.isBlank() ? wikiEn : name(lang);
        }

        public GpsCoords centerMidpoint() {
            return new GpsCoords((lat + spawnLat) * 0.5, (lon + spawnLon) * 0.5);
        }

        public GpsCoords monumentCoords() {
            return new GpsCoords(lat, lon);
        }

        public GpsCoords spawnCoords() {
            return new GpsCoords(spawnLat, spawnLon);
        }

        public SoloLocationCatalog.Entry toLocationEntry() {
            return new SoloLocationCatalog.Entry(
                    id, nameRu, nameEn, countryCode, countryRu, countryEn,
                    lat, lon, 0.15, pools);
        }
    }

    private static final List<Landmark> ALL;
    private static final Map<String, Landmark> BY_ID;
    private static final Map<LocationPool, List<Landmark>> BY_POOL;

    static {
        List<Landmark> loaded = loadLandmarks();
        ALL = List.copyOf(loaded);

        Map<String, Landmark> idMap = new HashMap<>(loaded.size() * 2);
        Map<LocationPool, List<Landmark>> poolMap = new EnumMap<>(LocationPool.class);
        for (LocationPool p : LocationPool.values()) {
            poolMap.put(p, new ArrayList<>());
        }
        for (Landmark lm : loaded) {
            idMap.put(lm.id(), lm);
            poolMap.get(LocationPool.WORLD).add(lm);
            for (LocationPool p : lm.pools()) {
                if (p != LocationPool.WORLD) {
                    poolMap.get(p).add(lm);
                }
            }
        }
        BY_ID = Map.copyOf(idMap);
        Map<LocationPool, List<Landmark>> frozen = new EnumMap<>(LocationPool.class);
        poolMap.forEach((k, v) -> frozen.put(k, List.copyOf(v)));
        BY_POOL = Map.copyOf(frozen);
    }

    private SoloLandmarkCatalog() {}

    public static List<Landmark> all() {
        return ALL;
    }

    public static List<Landmark> forPool(LocationPool pool) {
        List<Landmark> list = BY_POOL.get(pool == null ? LocationPool.WORLD : pool);
        return list == null || list.isEmpty() ? ALL : list;
    }

    public static Landmark byId(String id) {
        return id == null ? null : BY_ID.get(id);
    }

    public static Landmark nearestKnown(double lat, double lon, double maxMeters) {
        Landmark best = null;
        double bestDist = maxMeters;
        for (Landmark lm : ALL) {
            double d = DistanceCalculator.calculateHaversine(lat, lon, lm.lat(), lm.lon());
            if (d <= bestDist) {
                bestDist = d;
                best = lm;
            }
        }
        return best;
    }

    private static List<Landmark> loadLandmarks() {
        try (InputStream in = SoloLandmarkCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (in == null) {
                throw new IllegalStateException("Missing solo landmarks resource: " + RESOURCE_PATH);
            }
            JsonArray arr = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
            List<Landmark> out = new ArrayList<>(arr.size());
            for (JsonElement el : arr) {
                JsonObject obj = el.getAsJsonObject();
                Set<LocationPool> pools = EnumSet.noneOf(LocationPool.class);
                if (obj.has("pools") && obj.get("pools").isJsonArray()) {
                    for (JsonElement p : obj.getAsJsonArray("pools")) {
                        try {
                            pools.add(LocationPool.valueOf(p.getAsString().trim().toUpperCase(Locale.ROOT)));
                        } catch (IllegalArgumentException ignored) {}
                    }
                }
                if (pools.isEmpty()) pools.add(LocationPool.WORLD);
                out.add(new Landmark(
                        obj.get("id").getAsString(),
                        BUNDLE.template("ru", "earthgps.catalog.landmark." + obj.get("id").getAsString() + ".name"),
                        BUNDLE.template("en", "earthgps.catalog.landmark." + obj.get("id").getAsString() + ".name"),
                        BUNDLE.template("ru", "earthgps.catalog.landmark." + obj.get("id").getAsString() + ".city"),
                        BUNDLE.template("en", "earthgps.catalog.landmark." + obj.get("id").getAsString() + ".city"),
                        obj.get("countryCode").getAsString().toUpperCase(Locale.ROOT),
                        BUNDLE.template("ru", "earthgps.catalog.landmark." + obj.get("id").getAsString() + ".country"),
                        BUNDLE.template("en", "earthgps.catalog.landmark." + obj.get("id").getAsString() + ".country"),
                        obj.get("lat").getAsDouble(),
                        obj.get("lon").getAsDouble(),
                        obj.get("spawnLat").getAsDouble(),
                        obj.get("spawnLon").getAsDouble(),
                        BUNDLE.template("en", "earthgps.catalog.landmark." + obj.get("id").getAsString() + ".wiki"),
                        BUNDLE.template("ru", "earthgps.catalog.landmark." + obj.get("id").getAsString() + ".wiki"),
                        Set.copyOf(pools)
                ));
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load solo landmarks catalog", e);
        }
    }
}
