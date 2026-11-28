package com.earthgps.arnis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Groups and radially orders chunks by Distant Horizons L2 -> L1 -> L0 sections
 * without depending on Minecraft classes so unit tests run standalone.
 */
final class LodSectionOrderer {
    record ChunkCoord(int x, int z) {}

    private record L0SectionGroup(int l0x, int l0z, List<ChunkCoord> chunks) {}

    private LodSectionOrderer() {}

    static List<List<ChunkCoord>> groupAndOrderByL0Section(
            List<ChunkCoord> localChunks,
            int chunkOffsetX,
            int chunkOffsetZ,
            int anchorCx,
            int anchorCz
    ) {
        if (localChunks == null || localChunks.isEmpty()) {
            return List.of();
        }
        Map<Long, L0SectionGroup> grouped = new HashMap<>();
        for (ChunkCoord localPos : localChunks) {
            int worldCx = localPos.x() + chunkOffsetX;
            int worldCz = localPos.z() + chunkOffsetZ;
            int l0x = worldCx >> 2;
            int l0z = worldCz >> 2;
            long key = (((long) l0x) << 32) | (l0z & 0xFFFFFFFFL);
            L0SectionGroup group = grouped.get(key);
            if (group == null) {
                group = new L0SectionGroup(l0x, l0z, new ArrayList<>(16));
                grouped.put(key, group);
            }
            group.chunks().add(localPos);
        }

        Comparator<ChunkCoord> chunkOrder = Comparator.comparingInt(ChunkCoord::z).thenComparingInt(ChunkCoord::x);
        for (L0SectionGroup group : grouped.values()) {
            group.chunks().sort(chunkOrder);
        }

        int anchorL0x = anchorCx >> 2;
        int anchorL0z = anchorCz >> 2;
        int anchorL1x = anchorCx >> 3;
        int anchorL1z = anchorCz >> 3;
        int anchorL2x = anchorCx >> 4;
        int anchorL2z = anchorCz >> 4;

        List<L0SectionGroup> sortedGroups = new ArrayList<>(grouped.values());
        sortedGroups.sort((a, b) -> {
            int aL2x = a.l0x() >> 2;
            int aL2z = a.l0z() >> 2;
            int bL2x = b.l0x() >> 2;
            int bL2z = b.l0z() >> 2;
            int cmp = Long.compare(distSq(aL2x, aL2z, anchorL2x, anchorL2z), distSq(bL2x, bL2z, anchorL2x, anchorL2z));
            if (cmp != 0) return cmp;
            cmp = Integer.compare(aL2x, bL2x);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(aL2z, bL2z);
            if (cmp != 0) return cmp;

            int aL1x = a.l0x() >> 1;
            int aL1z = a.l0z() >> 1;
            int bL1x = b.l0x() >> 1;
            int bL1z = b.l0z() >> 1;
            cmp = Long.compare(distSq(aL1x, aL1z, anchorL1x, anchorL1z), distSq(bL1x, bL1z, anchorL1x, anchorL1z));
            if (cmp != 0) return cmp;
            cmp = Integer.compare(aL1x, bL1x);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(aL1z, bL1z);
            if (cmp != 0) return cmp;

            cmp = Long.compare(distSq(a.l0x(), a.l0z(), anchorL0x, anchorL0z), distSq(b.l0x(), b.l0z(), anchorL0x, anchorL0z));
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.l0x(), b.l0x());
            if (cmp != 0) return cmp;
            return Integer.compare(a.l0z(), b.l0z());
        });

        List<List<ChunkCoord>> result = new ArrayList<>(sortedGroups.size());
        for (L0SectionGroup group : sortedGroups) {
            result.add(group.chunks());
        }
        return result;
    }

    static long distSq(int ax, int az, int bx, int bz) {
        long dx = (long) ax - bx;
        long dz = (long) az - bz;
        return dx * dx + dz * dz;
    }
}
