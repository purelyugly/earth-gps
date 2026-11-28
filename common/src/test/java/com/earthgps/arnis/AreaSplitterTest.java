package com.earthgps.arnis;

import com.earthgps.config.WorldGeoConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AreaSplitterTest {
    @Test
    void splits3x3_6x6_9x9WithoutOverlapOrGaps() {
        for (int span : new int[]{3, 6, 9}) {
            WorldTileGrid.TileRect area = WorldTileGrid.areaOnGrid(100, -50, 384, span);
            for (int workers : new int[]{2, 3, 4, 6}) {
                List<WorldTileGrid.TileRect> parts = AreaSplitter.split(area, workers, true, List.of());
                assertEquals(workers, parts.size(), "span=" + span + " workers=" + workers);

                long totalArea = 0L;
                for (int i = 0; i < parts.size(); i++) {
                    WorldTileGrid.TileRect a = parts.get(i);
                    assertEquals(0, Math.floorMod(a.minX(), 16));
                    assertEquals(0, Math.floorMod(a.minZ(), 16));
                    assertEquals(0, Math.floorMod(a.width(), 16));
                    assertEquals(0, Math.floorMod(a.depth(), 16));
                    assertTrue(area.contains(a.minX(), a.minZ()));
                    assertTrue(area.contains(a.maxX(), a.maxZ()));
                    totalArea += (long) a.width() * a.depth();

                    for (int j = i + 1; j < parts.size(); j++) {
                        WorldTileGrid.TileRect b = parts.get(j);
                        boolean overlaps = a.minX() <= b.maxX() && a.maxX() >= b.minX()
                                && a.minZ() <= b.maxZ() && a.maxZ() >= b.minZ();
                        assertFalse(overlaps, "Parts must not overlap: " + a + " vs " + b);
                    }
                }
                assertEquals((long) area.width() * area.depth(), totalArea);
            }
        }
    }

    @Test
    void fourWorkersProduceQuadrantsForSquareAreas() {
        WorldTileGrid.TileRect area = WorldTileGrid.areaOnGrid(0, 0, 384, 6);
        List<WorldTileGrid.TileRect> parts = AreaSplitter.split(area, 4, true, List.of());
        assertEquals(4, parts.size());
        for (WorldTileGrid.TileRect p : parts) {
            assertEquals(1152, p.width());
            assertEquals(1152, p.depth());
        }
    }

    @Test
    void expandTrimsAlreadyCoveredEdgesBeforeSplitting() {
        WorldTileGrid.TileRect area = new WorldTileGrid.TileRect(0, 2303, 0, 2303);
        List<WorldGeoConfig.BlockBounds> existing = List.of(
                new WorldGeoConfig.BlockBounds(0, 767, 0, 2303)
        );
        List<WorldTileGrid.TileRect> parts = AreaSplitter.split(area, 2, false, existing);
        assertEquals(2, parts.size());
        assertEquals(768, parts.get(0).minX());
        assertEquals(2303, parts.get(1).maxX());
        long combined = (long) parts.get(0).width() * parts.get(0).depth()
                + (long) parts.get(1).width() * parts.get(1).depth();
        assertEquals((long) (2304 - 768) * 2304, combined);
    }

    @Test
    void regenerateDoesNotTrimExistingCoverage() {
        WorldTileGrid.TileRect area = new WorldTileGrid.TileRect(0, 1151, 0, 1151);
        List<WorldGeoConfig.BlockBounds> existing = List.of(
                new WorldGeoConfig.BlockBounds(0, 1151, 0, 1151)
        );
        assertTrue(AreaSplitter.split(area, 2, false, existing).isEmpty());
        List<WorldTileGrid.TileRect> regenParts = AreaSplitter.split(area, 2, true, existing);
        assertEquals(2, regenParts.size());
        assertEquals(576, regenParts.get(0).width());
        assertEquals(576, regenParts.get(1).width());
    }
}
