package com.earthgps.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OsmTileGradingTest {
    private static int abgr(int a, int r, int g, int b) {
        return (a << 24) | (b << 16) | (g << 8) | r;
    }

    private static int red(int abgr) { return abgr & 0xFF; }
    private static int green(int abgr) { return (abgr >>> 8) & 0xFF; }
    private static int blue(int abgr) { return (abgr >>> 16) & 0xFF; }
    private static int alpha(int abgr) { return (abgr >>> 24) & 0xFF; }

    private static double luma(int abgr) {
        return 0.2126 * red(abgr) + 0.7152 * green(abgr) + 0.0722 * blue(abgr);
    }

    @Test
    void darkAtlasProducesCleanSlateNavyWithoutOliveCast() {
        int transparent = abgr(0, 255, 255, 255);
        assertEquals(transparent, OsmTileGrading.gradeAbgr(transparent, true));

        // Pale yellow-green OSM farmland should become neutral slate-charcoal, not olive/brown
        int osmFarmland = abgr(255, 238, 240, 213);
        int gradedLand = OsmTileGrading.gradeAbgr(osmFarmland, true);
        assertEquals(255, alpha(gradedLand));
        assertTrue(luma(gradedLand) < 60.0, "Land should become dark charcoal");
        assertTrue(blue(gradedLand) >= green(gradedLand) && green(gradedLand) >= red(gradedLand),
                "Land must stay neutral-cool without green/olive cast");

        int osmText = abgr(255, 34, 34, 34);
        int gradedText = OsmTileGrading.gradeAbgr(osmText, true);
        assertEquals(255, alpha(gradedText));
        assertTrue(luma(gradedText) > 180.0, "Dark labels should invert to readable silver");

        int osmWater = abgr(255, 170, 211, 223);
        int gradedWater = OsmTileGrading.gradeAbgr(osmWater, true);
        assertEquals(255, alpha(gradedWater));
        assertTrue(luma(gradedWater) < 55.0, "Water should be deep slate-navy");
        assertTrue(blue(gradedWater) > green(gradedWater) && green(gradedWater) > red(gradedWater));
    }

    @Test
    void lightAtlasKeepsOriginalOsmPixelsIntact() {
        int osmLand = abgr(255, 242, 239, 233);
        assertEquals(osmLand, OsmTileGrading.gradeAbgr(osmLand, false));
    }
}
