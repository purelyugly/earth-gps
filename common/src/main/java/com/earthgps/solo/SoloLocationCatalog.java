package com.earthgps.solo;

import com.earthgps.i18n.LangBundle;
import com.earthgps.geo.DistanceCalculator;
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
 * Loads the curated worldwide urban settlements catalog used for GeoGuessing Solo rounds.
 */
public final class SoloLocationCatalog {
    private static final LangBundle BUNDLE = new LangBundle();
    private static final String RESOURCE_PATH = "/assets/earthgps/solo_locations.json";

    public record Entry(
            String id,
            String nameRu,
            String nameEn,
            String countryCode,
            String countryRu,
            String countryEn,
            double lat,
            double lon,
            double radiusKm,
            Set<LocationPool> pools
    ) {
        public String name(String lang) {
            return lang != null && lang.startsWith("ru") ? nameRu : nameEn;
        }

        public String country(String lang) {
            return lang != null && lang.startsWith("ru") ? countryRu : countryEn;
        }
    }

    private static final List<Entry> ALL;
    private static final Map<String, Entry> BY_ID;
    private static final Map<LocationPool, List<Entry>> BY_POOL;

    static {
        List<Entry> loaded = loadEntries();
        ALL = List.copyOf(loaded);

        Map<String, Entry> idMap = new HashMap<>(loaded.size() * 2);
        Map<LocationPool, List<Entry>> poolMap = new EnumMap<>(LocationPool.class);
        for (LocationPool p : LocationPool.values()) {
            poolMap.put(p, new ArrayList<>());
        }
        for (Entry e : loaded) {
            idMap.put(e.id(), e);
            poolMap.get(LocationPool.WORLD).add(e);
            for (LocationPool p : e.pools()) {
                if (p != LocationPool.WORLD) {
                    poolMap.get(p).add(e);
                }
            }
        }
        BY_ID = Map.copyOf(idMap);
        Map<LocationPool, List<Entry>> frozen = new EnumMap<>(LocationPool.class);
        poolMap.forEach((k, v) -> frozen.put(k, List.copyOf(v)));
        BY_POOL = Map.copyOf(frozen);
    }

    private SoloLocationCatalog() {}

    public static List<Entry> all() {
        return ALL;
    }

    public static List<Entry> forPool(LocationPool pool) {
        List<Entry> list = BY_POOL.get(pool == null ? LocationPool.WORLD : pool);
        return list == null || list.isEmpty() ? ALL : list;
    }

    public static Entry byId(String id) {
        return id == null ? null : BY_ID.get(id);
    }

    public static Entry nearestKnown(double lat, double lon, double maxMeters) {
        Entry best = null;
        double bestDist = maxMeters;
        for (Entry e : ALL) {
            double d = DistanceCalculator.calculateHaversine(lat, lon, e.lat(), e.lon());
            if (d < bestDist) {
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    private static List<Entry> loadEntries() {
        try (InputStream stream = SoloLocationCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                throw new IllegalStateException("Missing resource: " + RESOURCE_PATH);
            }
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                JsonArray arr = JsonParser.parseReader(reader).getAsJsonArray();
                List<Entry> list = new ArrayList<>(arr.size());
                for (JsonElement el : arr) {
                    JsonObject obj = el.getAsJsonObject();
                    EnumSet<LocationPool> pools = EnumSet.of(LocationPool.WORLD);
                    if (obj.get("pools") instanceof JsonArray pArr) {
                        for (JsonElement pEl : pArr) {
                            try {
                                pools.add(LocationPool.valueOf(pEl.getAsString().toUpperCase(Locale.ROOT)));
                            } catch (IllegalArgumentException ignored) {}
                        }
                    }
                    list.add(new Entry(
                            obj.get("id").getAsString(),
                            BUNDLE.template("ru", "earthgps.catalog.location." + obj.get("id").getAsString() + ".name"),
                            BUNDLE.template("en", "earthgps.catalog.location." + obj.get("id").getAsString() + ".name"),
                            obj.get("cc").getAsString().toUpperCase(Locale.ROOT),
                            BUNDLE.template("ru", "earthgps.catalog.location." + obj.get("id").getAsString() + ".country"),
                            BUNDLE.template("en", "earthgps.catalog.location." + obj.get("id").getAsString() + ".country"),
                            obj.get("lat").getAsDouble(),
                            obj.get("lon").getAsDouble(),
                            obj.has("radiusKm") ? obj.get("radiusKm").getAsDouble() : 1.8,
                            Set.copyOf(pools)
                    ));
                }
                return list;
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load solo_locations.json", e);
        }
    }
}
