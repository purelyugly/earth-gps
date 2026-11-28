package com.earthgps.arnis;

import com.earthgps.arnis.LodSectionOrderer.ChunkCoord;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DistantHorizonsLodFeederTest {

    @Test
    void groupsAndOrdersRegionByL2AndL0AroundAnchor() {
        List<ChunkCoord> localChunks = new ArrayList<>(32 * 32);
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                localChunks.add(new ChunkCoord(x, z));
            }
        }

        int offsetX = 1000;
        int offsetZ = -500;
        int anchorCx = offsetX + 22;
        int anchorCz = offsetZ + 19;

        List<List<ChunkCoord>> groups = LodSectionOrderer.groupAndOrderByL0Section(
                localChunks, offsetX, offsetZ, anchorCx, anchorCz);

        assertEquals(64, groups.size(), "32x32 chunks should split into 64 4x4 L0 groups");

        int totalChunks = groups.stream().mapToInt(List::size).sum();
        assertEquals(1024, totalChunks, "All 1024 chunks must be preserved");

        // Every L0 group must have 16 chunks sharing the exact same world L0 section (worldCx >> 2, worldCz >> 2).
        for (List<ChunkCoord> group : groups) {
            assertEquals(16, group.size());
            int expectedL0x = (group.getFirst().x() + offsetX) >> 2;
            int expectedL0z = (group.getFirst().z() + offsetZ) >> 2;
            for (ChunkCoord p : group) {
                assertEquals(expectedL0x, (p.x() + offsetX) >> 2);
                assertEquals(expectedL0z, (p.z() + offsetZ) >> 2);
            }
        }

        // First L0 group must contain the anchor chunk.
        List<ChunkCoord> firstGroup = groups.getFirst();
        int firstL0x = (firstGroup.getFirst().x() + offsetX) >> 2;
        int firstL0z = (firstGroup.getFirst().z() + offsetZ) >> 2;
        assertEquals(anchorCx >> 2, firstL0x);
        assertEquals(anchorCz >> 2, firstL0z);
        assertTrue(firstGroup.stream().anyMatch(p -> (p.x() + offsetX) == anchorCx && (p.z() + offsetZ) == anchorCz));

        // Verify all 16 L0 groups of the same world L2 tile (worldCx >> 4, worldCz >> 4) appear contiguously.
        List<Long> seenL2Keys = new ArrayList<>();
        long currentL2Key = Long.MIN_VALUE;
        for (List<ChunkCoord> group : groups) {
            ChunkCoord rep = group.getFirst();
            int l2x = (rep.x() + offsetX) >> 4;
            int l2z = (rep.z() + offsetZ) >> 4;
            long l2Key = (((long) l2x) << 32) | (l2z & 0xFFFFFFFFL);
            if (l2Key != currentL2Key) {
                assertTrue(!seenL2Keys.contains(l2Key), "L2 tile groups should never interleave or repeat");
                seenL2Keys.add(l2Key);
                currentL2Key = l2Key;
            }
        }
    }
}
