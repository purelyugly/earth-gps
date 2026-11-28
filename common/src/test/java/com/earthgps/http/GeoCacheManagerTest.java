package com.earthgps.http;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeoCacheManagerTest {
    @Test
    void persistsAndReloadsIntoFreshInstance(@TempDir Path tempDir) {
        GeoCacheManager writer = new GeoCacheManager(tempDir, null);
        writer.putReverse(55.7558, 37.6173, "ru",
                new NominatimGeocoder.ReverseResult(com.earthgps.i18n.LocalizedTestData.text("GeoCacheManagerTest.1"), com.earthgps.i18n.LocalizedTestData.text("GeoCacheManagerTest.2"), com.earthgps.i18n.LocalizedTestData.text("GeoCacheManagerTest.3"), com.earthgps.i18n.LocalizedTestData.text("GeoCacheManagerTest.4")));
        writer.putSearch("Red Square", "37.0,56.0,38.0,55.0", "en", List.of(
                new NominatimGeocoder.GeoResult(55.7539, 37.6208, "Red Square", "Red Square, Moscow")
        ));
        writer.putReverse(10.0, 10.0, "en", null);
        writer.save();

        assertTrue(Files.exists(tempDir.resolve(GeoCacheManager.CACHE_FILE_NAME)));

        GeoCacheManager reader = new GeoCacheManager(tempDir, null);
        GeoCacheManager.CacheLookup<NominatimGeocoder.ReverseResult> rev = reader.getReverse(55.7558, 37.6173, "ru");
        assertTrue(rev.hit());
        assertEquals(com.earthgps.i18n.LocalizedTestData.text("GeoCacheManagerTest.5"), rev.value().road());

        GeoCacheManager.CacheLookup<NominatimGeocoder.ReverseResult> neg = reader.getReverse(10.0, 10.0, "en");
        assertTrue(neg.hit());
        assertNull(neg.value());

        assertFalse(reader.getReverse(55.7558, 37.6173, "en").hit());

        Optional<List<NominatimGeocoder.GeoResult>> search = reader.getSearch("  red square  ", "37.0,56.0,38.0,55.0", "en");
        assertTrue(search.isPresent());
        assertEquals(1, search.get().size());
    }

    @Test
    void lruEvictsLeastRecentlyUsedEntry(@TempDir Path tempDir) {
        GeoCacheManager cache = new GeoCacheManager(tempDir, null, 2);
        cache.putWiki("A", "en", new WikipediaService.WikiSummary("A", "", "extA", "", "", WikiImageCredit.EMPTY));
        cache.putWiki("B", "en", new WikipediaService.WikiSummary("B", "", "extB", "", "", WikiImageCredit.EMPTY));
        assertTrue(cache.getWiki("A", "en").hit());
        cache.putWiki("C", "en", new WikipediaService.WikiSummary("C", "", "extC", "", "", WikiImageCredit.EMPTY));

        assertTrue(cache.getWiki("A", "en").hit());
        assertFalse(cache.getWiki("B", "en").hit());
        assertTrue(cache.getWiki("C", "en").hit());
    }

    @Test
    void nearbyCacheCapsStoredPoisToAvoidBloat(@TempDir Path tempDir) {
        GeoCacheManager cache = new GeoCacheManager(tempDir, null);
        List<GeoCacheManager.CachedPoi> many = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            many.add(new GeoCacheManager.CachedPoi("Cafe " + i, 55.75 + i * 0.0001, 37.61));
        }
        cache.putNearby(55.75, 37.61, "cafe", 1000, "en", many);
        Optional<List<GeoCacheManager.CachedPoi>> stored = cache.getNearby(55.75, 37.61, "cafe", 1000, "en");
        assertTrue(stored.isPresent());
        assertEquals(30, stored.get().size());
    }

    @Test
    void wikipediaPathSegmentEncodingHandlesSpecialChars() {
        assertEquals("C%2B%2B", WikipediaService.encodePathSegment("C++"));
        assertEquals("AC%2FDC", WikipediaService.encodePathSegment("AC/DC"));
        assertEquals("Red_Square", WikipediaService.encodePathSegment("Red_Square"));
    }
}
