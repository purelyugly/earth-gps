package com.earthgps.arnis;

import com.earthgps.config.WorldGeoConfig;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AreaPreviewRegistryTest {
    @Test
    void movingLargeSelectionUsesOneBaseSegmentAndPreservesGridForAllSizes() {
        var original = model("move");
        var east = original.shifted(1, 0);
        var northEast = east.shifted(0, -1);
        for (int span : new int[]{1, 3, 6, 9}) {
            var before = original.area(span);
            var after = northEast.area(span);
            assertEquals(384, after.minX() - before.minX());
            assertEquals(-384, after.minZ() - before.minZ());
            assertEquals(before.width(), after.width());
            assertEquals(0, Math.floorMod(after.minX() - original.offsetX(), 384));
            assertEquals(0, Math.floorMod(after.minZ() - original.offsetZ(), 384));
        }
        assertEquals(original, northEast.shifted(0, 1).shifted(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> original.shifted(1, 1));
        assertThrows(IllegalArgumentException.class, () -> original.shifted(6, 0));

        var jumped = original.at(1_000_900.0, 500.0);
        assertEquals(1_000_900.0, jumped.x());
        assertEquals(500.0, jumped.z());
        assertEquals(original.token(), jumped.token());
    }

    @Test
    void confirmationUsesMovedSnapshotAndClosingAnOldMenuDoesNotRemoveNewSelection() {
        var registry = new AreaPreviewRegistry();
        UUID owner = UUID.randomUUID();
        registry.put(owner, model("first"), null, 0);
        registry.select(owner, "first", 6, 1);
        var moved = model("first").shifted(-1, 0);
        assertTrue(registry.update(owner, "first", moved, 2));
        assertEquals(moved.area(6), registry.consume(owner, "first", 6, 3).model().area(6));
        registry.put(owner, model("reset"), null, 4);
        registry.remove(owner, "first");
        assertNotNull(registry.get(owner, "reset", 5));
        registry.remove(owner, "reset");
        assertNull(registry.get(owner, "reset", 6));
    }

    @Test
    void anOpenMenuCanStayAliveWithoutChangingTheSelection() {
        var registry = new AreaPreviewRegistry();
        UUID owner = UUID.randomUUID();
        registry.put(owner, model("keepalive"), null, 0);
        registry.select(owner, "keepalive", 3, 1);
        registry.touch(owner, "keepalive", 100_000);
        assertNotNull(registry.consume(owner, "keepalive", 3, 150_000));
        registry.put(owner, model("expired"), null, 0);
        registry.touch(owner, "expired", 150_000);
        assertNull(registry.get(owner, "expired", 150_001));
    }

    private static AreaPreviewModel model(String token) {
        return new AreaPreviewModel(token, 1_000_400.5, -20.25, 1_000_000, 0, 0, 0, 384, false, List.of());
    }

    @Test
    void selectedAreaStaysAtCapturedPositionInOffsetZone() {
        var registry = new AreaPreviewRegistry();
        UUID owner = UUID.randomUUID();
        registry.put(owner, model("first"), null, 100);
        registry.select(owner, "first", 1, 200);
        var selection = registry.consume(owner, "first", 1, 300);
        assertNotNull(selection);
        assertEquals(new WorldTileGrid.TileRect(1_000_384, 1_000_767, -384, -1), selection.model().area(1));
        assertEquals(1_000_400.5, selection.model().x());
        assertNull(registry.consume(owner, "first", 1, 301));
    }

    @Test
    void anotherPlayerCannotSelectOrConsumeTheArea() {
        var registry = new AreaPreviewRegistry();
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
        registry.put(owner, model("private"), null, 0);
        assertNull(registry.select(other, "private", 1, 1));
        assertNotNull(registry.select(owner, "private", 3, 2));
        assertNull(registry.consume(other, "private", 3, 3));
        assertNotNull(registry.consume(owner, "private", 3, 4));
    }

    @Test
    void changingSizeInvalidatesTheOldConfirmationAndRejectsUnselectedSizes() {
        var registry = new AreaPreviewRegistry();
        UUID owner = UUID.randomUUID();
        registry.put(owner, model("resize"), null, 0);
        assertNull(registry.consume(owner, "resize", 1, 1));
        assertNull(registry.select(owner, "resize", 2, 1));
        registry.select(owner, "resize", 1, 2);
        registry.select(owner, "resize", 6, 3);
        assertNull(registry.consume(owner, "resize", 1, 4));
        assertNotNull(registry.consume(owner, "resize", 6, 5));
    }

    @Test
    void expirationCancellationAndNewSelectionsInvalidateOldButtons() {
        var registry = new AreaPreviewRegistry();
        UUID owner = UUID.randomUUID();
        registry.put(owner, model("old"), null, 0);
        registry.select(owner, "old", 1, 1);
        assertNull(registry.consume(owner, "old", 1, AreaPreviewRegistry.LIFETIME_MS));
        registry.put(owner, model("cancelled"), null, 200_000);
        registry.select(owner, "cancelled", 1, 200_001);
        registry.remove(owner);
        assertNull(registry.consume(owner, "cancelled", 1, 200_002));
        registry.put(owner, model("replaced"), null, 300_000);
        registry.select(owner, "replaced", 1, 300_001);
        registry.put(owner, model("new"), null, 300_002);
        assertNull(registry.consume(owner, "replaced", 1, 300_003));
    }

    @Test
    void coverageSnapshotCannotBeMutatedAndEachViewContainsTheWholeSelection() {
        var bounds = new ArrayList<WorldGeoConfig.BlockBounds>();
        bounds.add(new WorldGeoConfig.BlockBounds(0, 100, 0, 100));
        var model = new AreaPreviewModel("snapshot", 0, 0, 0, 0, 0, 0, 384, true, bounds);
        bounds.clear();
        assertEquals(1, model.existing().size());
        assertThrows(UnsupportedOperationException.class, () -> model.existing().clear());
        for (int span : new int[]{1, 3, 6, 9}) {
            var area = model.area(span);
            var view = model.view(span);
            assertTrue(view.contains(area.minX(), area.minZ()));
            assertTrue(view.contains(area.maxX(), area.maxZ()));
        }
    }

    @Test
    void independentViewZoomPreservesSelectionCenterAndSupportsZoomOutAndIn() {
        var m = model("zoom");
        var small = m.area(1);
        var zoomedOut = m.view(1, 9);
        assertEquals(m.view(9).width(), zoomedOut.width());
        assertEquals(small.centerX(), zoomedOut.centerX());
        assertEquals(small.centerZ(), zoomedOut.centerZ());
        assertTrue(zoomedOut.contains(small.minX(), small.minZ()));
        assertTrue(zoomedOut.contains(small.maxX(), small.maxZ()));

        var large = m.area(6);
        var zoomedIn = m.view(6, 1);
        assertEquals(m.view(1).width(), zoomedIn.width());
        assertEquals(large.centerX(), zoomedIn.centerX());
        assertEquals(large.centerZ(), zoomedIn.centerZ());

        var maxZoomed = m.view(1, 99);
        assertEquals(m.view(1, AreaPreviewModel.MAX_VIEW_SPAN), maxZoomed);
    }
}
