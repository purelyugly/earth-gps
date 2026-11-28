package com.earthgps.http;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class GeoCacheManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(GeoCacheManager.class);
    private static final Gson GSON = new Gson();
    private static final int DEFAULT_MAX_SIZE = 1000;
    private static final int MAX_CACHED_POIS_PER_QUERY = 30;
    private static final long POSITIVE_TTL_MS = TimeUnit.DAYS.toMillis(7);
    private static final long NEGATIVE_TTL_MS = TimeUnit.MINUTES.toMillis(10);
    private static final long SAVE_DEBOUNCE_MS = 5_000L;
    public static final String CACHE_FILE_NAME = "earthgps_cache.json";

    public record CacheEntry<V>(V value, long expiresAtMs) {
        public boolean isExpired(long nowMs) {
            return nowMs >= expiresAtMs;
        }
    }

    public record CachedPoi(String name, double lat, double lon) {}

    public record CacheLookup<V>(boolean hit, V value) {
        public static <V> CacheLookup<V> miss() {
            return new CacheLookup<>(false, null);
        }

        public static <V> CacheLookup<V> found(V value) {
            return new CacheLookup<>(true, value);
        }
    }

    private final Path cachePath;
    private final ScheduledExecutorService scheduler;

    private final Map<String, CacheEntry<List<NominatimGeocoder.GeoResult>>> searchCache;
    private final Map<String, CacheEntry<NominatimGeocoder.ReverseResult>> reverseCache;
    private final Map<String, CacheEntry<WikipediaService.WikiSummary>> wikiCache;
    private final Map<String, CacheEntry<WikipediaService.WikiSummary>> wikiGeoCache;
    private final Map<String, CacheEntry<List<CachedPoi>>> nearbyCache;

    private final AtomicLong mutationVersion = new AtomicLong(0L);
    private volatile long savedVersion = 0L;
    private final Object debounceLock = new Object();
    private ScheduledFuture<?> pendingSave;

    public GeoCacheManager(Path configDir, ScheduledExecutorService scheduler) {
        this(configDir, scheduler, DEFAULT_MAX_SIZE);
    }

    public GeoCacheManager(Path configDir, ScheduledExecutorService scheduler, int maxSize) {
        this.scheduler = scheduler;
        int limit = Math.max(1, maxSize);
        this.searchCache = createLruMap(limit);
        this.reverseCache = createLruMap(limit);
        this.wikiCache = createLruMap(limit);
        this.wikiGeoCache = createLruMap(limit);
        this.nearbyCache = createLruMap(limit);
        this.cachePath = resolveCachePath(configDir);
        load();
    }

    private static Path resolveCachePath(Path configDir) {
        if (configDir == null) return null;
        try {
            Files.createDirectories(configDir);
            return configDir.resolve(CACHE_FILE_NAME);
        } catch (Exception e) {
            LOGGER.warn("Failed to create geo cache directory {}: {}", configDir, e.getMessage());
            return null;
        }
    }

    private static <K, V> Map<K, V> createLruMap(int limit) {
        return Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > limit;
            }
        });
    }

    public Optional<List<NominatimGeocoder.GeoResult>> getSearch(String query, String viewbox, String lang) {
        return getEntry(searchCache, searchKey(query, viewbox, lang));
    }

    public void putSearch(String query, String viewbox, String lang, List<NominatimGeocoder.GeoResult> results) {
        List<NominatimGeocoder.GeoResult> safe = (results == null) ? List.of() : List.copyOf(results);
        long ttl = safe.isEmpty() ? NEGATIVE_TTL_MS : POSITIVE_TTL_MS;
        putEntry(searchCache, searchKey(query, viewbox, lang), safe, ttl);
    }

    public CacheLookup<NominatimGeocoder.ReverseResult> getReverse(double lat, double lon, String lang) {
        return lookupEntry(reverseCache, coordLangKey(lat, lon, lang));
    }

    public void putReverse(double lat, double lon, String lang, NominatimGeocoder.ReverseResult result) {
        long ttl = (result == null) ? NEGATIVE_TTL_MS : POSITIVE_TTL_MS;
        putEntry(reverseCache, coordLangKey(lat, lon, lang), result, ttl);
    }

    public CacheLookup<WikipediaService.WikiSummary> getWiki(String query, String lang) {
        return lookupEntry(wikiCache, "credits-v2|" + lang + "|" + query.trim().toLowerCase(Locale.ROOT));
    }

    public void putWiki(String query, String lang, WikipediaService.WikiSummary summary) {
        long ttl = (summary == null) ? NEGATIVE_TTL_MS : POSITIVE_TTL_MS;
        putEntry(wikiCache, "credits-v2|" + lang + "|" + query.trim().toLowerCase(Locale.ROOT), summary, ttl);
    }

    public CacheLookup<WikipediaService.WikiSummary> getWikiGeo(double lat, double lon, int radiusMeters, String lang) {
        return lookupEntry(wikiGeoCache, "credits-v2|" + coordLangKey(lat, lon, lang) + "|" + radiusMeters);
    }

    public void putWikiGeo(double lat, double lon, int radiusMeters, String lang, WikipediaService.WikiSummary summary) {
        long ttl = (summary == null) ? NEGATIVE_TTL_MS : POSITIVE_TTL_MS;
        putEntry(wikiGeoCache, "credits-v2|" + coordLangKey(lat, lon, lang) + "|" + radiusMeters, summary, ttl);
    }

    public Optional<List<CachedPoi>> getNearby(double lat, double lon, String category, int radiusMeters, String lang) {
        return getEntry(nearbyCache, nearbyKey(lat, lon, category, radiusMeters, lang));
    }

    public void putNearby(double lat, double lon, String category, int radiusMeters, String lang, List<CachedPoi> pois) {
        List<CachedPoi> trimmed;
        if (pois == null || pois.isEmpty()) {
            trimmed = List.of();
        } else if (pois.size() > MAX_CACHED_POIS_PER_QUERY) {
            trimmed = List.copyOf(pois.subList(0, MAX_CACHED_POIS_PER_QUERY));
        } else {
            trimmed = List.copyOf(pois);
        }
        long ttl = trimmed.isEmpty() ? NEGATIVE_TTL_MS : POSITIVE_TTL_MS;
        putEntry(nearbyCache, nearbyKey(lat, lon, category, radiusMeters, lang), trimmed, ttl);
    }

    public void clearMemory() {
        searchCache.clear();
        reverseCache.clear();
        wikiCache.clear();
        wikiGeoCache.clear();
        nearbyCache.clear();
    }

    private <V> Optional<V> getEntry(Map<String, CacheEntry<V>> map, String key) {
        CacheLookup<V> lookup = lookupEntry(map, key);
        return lookup.hit() ? Optional.ofNullable(lookup.value()) : Optional.empty();
    }

    private <V> CacheLookup<V> lookupEntry(Map<String, CacheEntry<V>> map, String key) {
        CacheEntry<V> entry = map.get(key);
        if (entry == null) return CacheLookup.miss();
        if (entry.isExpired(System.currentTimeMillis())) {
            map.remove(key, entry);
            return CacheLookup.miss();
        }
        return CacheLookup.found(entry.value());
    }

    private <V> void putEntry(Map<String, CacheEntry<V>> map, String key, V value, long ttlMs) {
        map.put(key, new CacheEntry<>(value, System.currentTimeMillis() + ttlMs));
        scheduleDebouncedSave();
    }

    private void scheduleDebouncedSave() {
        mutationVersion.incrementAndGet();
        if (scheduler == null || scheduler.isShutdown()) return;
        synchronized (debounceLock) {
            if (pendingSave != null && !pendingSave.isDone()) {
                pendingSave.cancel(false);
            }
            pendingSave = scheduler.schedule(this::save, SAVE_DEBOUNCE_MS, TimeUnit.MILLISECONDS);
        }
    }

    public synchronized void save() {
        Path target = cachePath;
        long versionBeforeSnapshot = mutationVersion.get();
        if (target == null || versionBeforeSnapshot == savedVersion) return;

        long now = System.currentTimeMillis();
        CacheData snapshot = new CacheData(
                snapshotValid(searchCache, now),
                snapshotValid(reverseCache, now),
                snapshotValid(wikiCache, now),
                snapshotValid(wikiGeoCache, now),
                snapshotValid(nearbyCache, now)
        );

        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(snapshot, writer);
            }
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            savedVersion = versionBeforeSnapshot;
        } catch (Exception e) {
            LOGGER.warn("Failed to save geo cache to {}: {}", target, e.getMessage());
            try {
                Files.deleteIfExists(tmp);
            } catch (Exception ignored) {
            }
        }
    }

    private synchronized void load() {
        clearMemory();
        Path target = cachePath;
        if (target == null || !Files.exists(target)) return;

        long now = System.currentTimeMillis();
        try (Reader reader = Files.newBufferedReader(target, StandardCharsets.UTF_8)) {
            Type type = new TypeToken<CacheData>() {}.getType();
            CacheData data = GSON.fromJson(reader, type);
            if (data != null) {
                loadValid(searchCache, data.search, now);
                loadValid(reverseCache, data.reverse, now);
                loadValid(wikiCache, data.wiki, now);
                loadValid(wikiGeoCache, data.wikiGeo, now);
                loadValid(nearbyCache, data.nearby, now);
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to load geo cache from {}: {}", target, e.getMessage());
        }
    }

    private static <V> Map<String, CacheEntry<V>> snapshotValid(Map<String, CacheEntry<V>> source, long now) {
        Map<String, CacheEntry<V>> copy = new LinkedHashMap<>();
        synchronized (source) {
            for (Map.Entry<String, CacheEntry<V>> entry : source.entrySet()) {
                if (entry.getValue() != null && !entry.getValue().isExpired(now)) {
                    copy.put(entry.getKey(), entry.getValue());
                }
            }
        }
        return copy;
    }

    private static <V> void loadValid(Map<String, CacheEntry<V>> target, Map<String, CacheEntry<V>> source, long now) {
        if (source == null) return;
        for (Map.Entry<String, CacheEntry<V>> entry : source.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isExpired(now)) {
                target.put(entry.getKey(), entry.getValue());
            }
        }
    }

    private static String searchKey(String query, String viewbox, String lang) {
        return (lang + "|" + query.trim().toLowerCase(Locale.ROOT) + "|" + (viewbox != null ? viewbox : "")).trim();
    }

    private static String coordLangKey(double lat, double lon, String lang) {
        return String.format(Locale.US, "%s|%.4f,%.4f", lang, lat, lon);
    }

    private static String nearbyKey(double lat, double lon, String category, int radiusMeters, String lang) {
        return String.format(Locale.US, "%s|%.3f,%.3f|%s|%d",
                lang, lat, lon, category.trim().toLowerCase(Locale.ROOT), radiusMeters);
    }

    private record CacheData(
            Map<String, CacheEntry<List<NominatimGeocoder.GeoResult>>> search,
            Map<String, CacheEntry<NominatimGeocoder.ReverseResult>> reverse,
            Map<String, CacheEntry<WikipediaService.WikiSummary>> wiki,
            Map<String, CacheEntry<WikipediaService.WikiSummary>> wikiGeo,
            Map<String, CacheEntry<List<CachedPoi>>> nearby
    ) {}
}
