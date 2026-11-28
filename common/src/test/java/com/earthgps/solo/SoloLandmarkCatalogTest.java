package com.earthgps.solo;

import com.earthgps.geo.DistanceCalculator;
import com.earthgps.net.SoloRoundPayloads.ArenaSize;
import com.earthgps.net.SoloRoundPayloads.LocationPool;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SoloLandmarkCatalogTest {
    @Test
    void loadsValidUniqueLandmarksAcrossAllPoolsAndFitsCompactArena() {
        List<SoloLandmarkCatalog.Landmark> all = SoloLandmarkCatalog.all();
        assertTrue(all.size() >= 60, "Expected curated catalog with >= 60 landmarks");

        Set<String> ids = new HashSet<>();
        for (SoloLandmarkCatalog.Landmark lm : all) {
            assertTrue(ids.add(lm.id()), "Duplicate landmark id: " + lm.id());
            assertFalse(lm.nameEn().isBlank());
            assertFalse(lm.nameRu().isBlank());
            assertFalse(lm.cityEn().isBlank());
            assertFalse(lm.cityRu().isBlank());
            assertEquals(2, lm.countryCode().length(), "Expected ISO-2 code for " + lm.id());
            assertFalse(lm.wikiEn().isBlank());
            assertFalse(lm.wikiRu().isBlank());
            for (String label : List.of(lm.name("en"), lm.name("ru"), lm.city("en"), lm.city("ru"),
                    lm.country("en"), lm.country("ru"), lm.wikiTitle("en"), lm.wikiTitle("ru"))) {
                assertFalse(label.startsWith("earthgps."), "Unresolved landmark translation: " + label);
            }

            double dist = DistanceCalculator.calculateHaversine(lm.lat(), lm.lon(), lm.spawnLat(), lm.spawnLon());
            assertTrue(dist >= 15.0 && dist <= 220.0,
                    lm.id() + " spawn distance " + dist + "m must fit comfortably inside COMPACT (256m) arena");
            assertSame(lm, SoloLandmarkCatalog.byId(lm.id()));
        }

        assertEquals(256, ArenaSize.COMPACT.blocks());
        for (LocationPool pool : LocationPool.values()) {
            List<SoloLandmarkCatalog.Landmark> poolList = SoloLandmarkCatalog.forPool(pool);
            assertTrue(poolList.size() >= 10, "Pool " + pool + " must have at least 10 landmarks");
        }
    }
}
