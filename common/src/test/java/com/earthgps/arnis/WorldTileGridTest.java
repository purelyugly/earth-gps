package com.earthgps.arnis;

import com.earthgps.geo.MercatorProjection;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldTileGridTest {
    @Test
    void everySizeUsesTheSameFixedSegmentGridAtPositiveAndNegativePositions() {
        for (int tileSize : new int[]{128, 368, 384, 512, 1024}) {
            for (double x : new double[]{-400.5, -1.5, 0, 383.9, 400.5}) {
                var anchor = WorldTileGrid.tileContaining((int) Math.floor(x), (int) Math.floor(-x), tileSize);
                for (int span : new int[]{1, 3, 6, 9}) {
                    var area = WorldTileGrid.areaOnGrid(x, -x, tileSize, span);
                    assertEquals(0, Math.floorMod(area.minX(), tileSize));
                    assertEquals(0, Math.floorMod(area.minZ(), tileSize));
                    assertEquals(tileSize * span, area.width());
                    assertTrue(area.contains(anchor.minX(), anchor.minZ()));
                    assertTrue(area.contains(anchor.maxX(), anchor.maxZ()));
                    assertEquals(area.offsetBy(tileSize, 0), WorldTileGrid.areaOnGrid(x + tileSize, -x, tileSize, span));
                }
            }
        }
    }

    @Test
    void expansionProtectsEntireChunksEvenAtPartialAndNegativeBoundaries() {
        var bounds = java.util.List.of(new com.earthgps.config.WorldGeoConfig.BlockBounds(-1, 16, 0, 15));
        assertTrue(WorldTileGrid.isChunkProtected(-1, 0, bounds));
        assertTrue(WorldTileGrid.isChunkProtected(0, 0, bounds));
        assertTrue(WorldTileGrid.isChunkProtected(1, 0, bounds));
        org.junit.jupiter.api.Assertions.assertFalse(WorldTileGrid.isChunkProtected(2, 0, bounds));
        org.junit.jupiter.api.Assertions.assertFalse(WorldTileGrid.isChunkProtected(0, -1, bounds));
        org.junit.jupiter.api.Assertions.assertFalse(WorldTileGrid.isChunkProtected(0, 1, bounds));
    }

    @Test
    void generationStaysCenteredOnPlayerAcrossGridAndNegativeBoundaries() {
        for (double x : new double[]{-400.5, -1.5, 0, 383.9, 400.5}) {
            for (int span : new int[]{1, 3, 6}) {
                WorldTileGrid.TileRect rect = WorldTileGrid.areaAtPlayer(x, -x, 384, span);
                assertEquals(384 * span, rect.width());
                assertEquals(384 * span, rect.depth());
                assertEquals(0, Math.floorMod(rect.minX(), 16));
                assertEquals(0, Math.floorMod(rect.minZ(), 16));
                assertTrue(Math.abs(rect.centerX() - x) < 16);
                assertTrue(Math.abs(rect.centerZ() + x) < 16);
                assertTrue(rect.contains((int) Math.floor(x), (int) Math.floor(-x)));
            }
        }
    }

    @Test
    void tileContainingSnapsPositiveAndNegativeCoordinates() {
        WorldTileGrid.TileRect pos = WorldTileGrid.tileContaining(400, 10, 384);
        assertEquals(384, pos.minX());
        assertEquals(767, pos.maxX());
        assertEquals(0, pos.minZ());
        assertEquals(383, pos.maxZ());
        assertEquals(384, pos.width());
        assertEquals(384, pos.depth());

        WorldTileGrid.TileRect neg = WorldTileGrid.tileContaining(-1, -385, 384);
        assertEquals(-384, neg.minX());
        assertEquals(-1, neg.maxX());
        assertEquals(-768, neg.minZ());
        assertEquals(-385, neg.maxZ());
    }

    @Test
    void tileAheadFollowsCardinalLookDirection() {
        // yRot = 0 -> South (+Z), yRot = -90 -> East (+X), yRot = 180 -> North (-Z), yRot = 90 -> West (-X)
        WorldTileGrid.TileRect south = WorldTileGrid.tileAhead(100, 100, 0f, 384);
        assertEquals(0, south.minX());
        assertEquals(384, south.minZ());

        WorldTileGrid.TileRect east = WorldTileGrid.tileAhead(100, 100, -90f, 384);
        assertEquals(384, east.minX());
        assertEquals(0, east.minZ());

        WorldTileGrid.TileRect north = WorldTileGrid.tileAhead(100, 100, 180f, 384);
        assertEquals(0, north.minX());
        assertEquals(-384, north.minZ());

        WorldTileGrid.TileRect west = WorldTileGrid.tileAhead(100, 100, 90f, 384);
        assertEquals(-384, west.minX());
        assertEquals(0, west.minZ());
    }

    @Test
    void area3x3SpansThreeTilesPerAxis() {
        WorldTileGrid.TileRect area = WorldTileGrid.area3x3Around(10, 10, 384);
        assertEquals(-384, area.minX());
        assertEquals(767, area.maxX());
        assertEquals(-384, area.minZ());
        assertEquals(767, area.maxZ());
        assertEquals(1152, area.width());
        assertEquals(1152, area.depth());
    }

    @Test
    void areaAround6x6CentersAndAlignsToTileGrid() {
        WorldTileGrid.TileRect area = WorldTileGrid.areaAround(10, -20, 384, 6);
        assertEquals(2304, area.width());
        assertEquals(2304, area.depth());
        assertEquals(0, Math.floorMod(area.minX(), 384));
        assertEquals(0, Math.floorMod(area.minZ(), 384));
        assertTrue(area.contains(10, -20));

        WorldTileGrid.TileRect shifted = WorldTileGrid.areaAround(350, 350, 384, 6);
        assertEquals(2304, shifted.width());
        assertEquals(2304, shifted.depth());
        assertEquals(-768, shifted.minX());
        assertEquals(1535, shifted.maxX());
        assertTrue(shifted.contains(350, 350));
    }

    @Test
    void toGeoBBoxRoundTripsInsideTile() {
        MercatorProjection proj = new MercatorProjection(41.312328, 69.256096, 1.0);
        WorldTileGrid.TileRect tile = WorldTileGrid.tileContaining(500, -200, 384);
        WorldTileGrid.GeoBBox bbox = WorldTileGrid.toGeoBBox(tile, proj);
        assertTrue(bbox.minLat() < bbox.maxLat());
        assertTrue(bbox.minLon() < bbox.maxLon());

        MercatorProjection.BlockPos2D nw = proj.toMinecraft(bbox.maxLat(), bbox.minLon());
        MercatorProjection.BlockPos2D se = proj.toMinecraft(bbox.minLat(), bbox.maxLon());
        assertTrue(tile.contains(nw.x(), nw.z()));
        assertTrue(tile.contains(se.x(), se.z()));
    }

    @Test
    void centeredStartAreaAlignsExactlyToOneSegmentWithoutOverlap() {
        int ox = Math.floorMod(-192, 384);
        int oz = Math.floorMod(-192, 384);
        var center = WorldTileGrid.tileContaining(0, 0, 384, ox, oz);
        assertEquals(new WorldTileGrid.TileRect(-192, 191, -192, 191), center);

        var east = WorldTileGrid.tileContaining(200, 0, 384, ox, oz);
        assertEquals(new WorldTileGrid.TileRect(192, 575, -192, 191), east);

        var medium = WorldTileGrid.areaOnGrid(0, 0, 384, 3, ox, oz);
        assertEquals(new WorldTileGrid.TileRect(-576, 575, -576, 575), medium);
    }
}
