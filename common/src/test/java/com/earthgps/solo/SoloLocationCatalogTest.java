package com.earthgps.solo;

import com.earthgps.net.SoloRoundPayloads.LocationPool;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoloLocationCatalogTest {
    @Test
    void loadsLargeBalancedWorldCatalogAcrossAllPools() {
        var all = SoloLocationCatalog.all();
        assertTrue(all.size() >= 350, "Expected at least 350 settlements, got " + all.size());

        Set<String> ids = new HashSet<>();
        for (SoloLocationCatalog.Entry e : all) {
            assertTrue(ids.add(e.id()), "Duplicate catalog id: " + e.id());
            assertFalse(e.nameRu().isBlank());
            assertFalse(e.nameEn().isBlank());
            assertFalse(e.countryRu().isBlank());
            assertFalse(e.countryEn().isBlank());
            for (String label : java.util.List.of(e.name("en"), e.name("ru"), e.country("en"), e.country("ru"))) {
                assertFalse(label.startsWith("earthgps."), "Unresolved catalog translation: " + label);
            }
            assertTrue(e.countryCode().matches("[A-Z]{2}"), "Bad ISO2: " + e.countryCode());
            assertTrue(e.lat() >= -85 && e.lat() <= 85);
            assertTrue(e.lon() >= -180 && e.lon() <= 180);
            assertTrue(e.radiusKm() >= 0.5 && e.radiusKm() <= 8.0);
        }

        for (LocationPool pool : LocationPool.values()) {
            assertTrue(SoloLocationCatalog.forPool(pool).size() >= 50,
                    "Pool " + pool + " should have >= 50 settlements");
        }
    }
}
