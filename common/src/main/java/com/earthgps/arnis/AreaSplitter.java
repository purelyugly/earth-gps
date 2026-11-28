package com.earthgps.arnis;

import com.earthgps.config.WorldGeoConfig;

import java.util.ArrayList;
import java.util.List;

public final class AreaSplitter {
    private AreaSplitter() {}

    public static List<WorldTileGrid.TileRect> split(
            WorldTileGrid.TileRect area,
            int workerCount,
            boolean regenerate,
            List<WorldGeoConfig.BlockBounds> existingBounds
    ) {
        if (area == null || workerCount <= 0) return List.of();
        WorldTileGrid.TileRect working = (!regenerate && existingBounds != null && !existingBounds.isEmpty())
                ? trimCoveredEdges(area, existingBounds)
                : area;
        if (working == null) return List.of();
        if (workerCount == 1) return List.of(working);

        int chunksX = Math.max(1, working.width() / 16);
        int chunksZ = Math.max(1, working.depth() / 16);

        if (workerCount == 4 && chunksX >= 2 && chunksZ >= 2) {
            return splitQuadrants(working, chunksX, chunksZ);
        }

        boolean splitAlongX = chunksX >= chunksZ;
        int axisChunks = splitAlongX ? chunksX : chunksZ;
        int parts = Math.min(workerCount, axisChunks);
        List<WorldTileGrid.TileRect> result = new ArrayList<>(parts);
        for (int i = 0; i < parts; i++) {
            int start = (i * axisChunks) / parts;
            int end = ((i + 1) * axisChunks) / parts;
            if (end <= start) continue;
            if (splitAlongX) {
                int minX = working.minX() + start * 16;
                int maxX = working.minX() + end * 16 - 1;
                result.add(new WorldTileGrid.TileRect(minX, maxX, working.minZ(), working.maxZ()));
            } else {
                int minZ = working.minZ() + start * 16;
                int maxZ = working.minZ() + end * 16 - 1;
                result.add(new WorldTileGrid.TileRect(working.minX(), working.maxX(), minZ, maxZ));
            }
        }
        return List.copyOf(result);
    }

    private static List<WorldTileGrid.TileRect> splitQuadrants(WorldTileGrid.TileRect rect, int chunksX, int chunksZ) {
        int halfX = chunksX / 2;
        int halfZ = chunksZ / 2;
        int midX = rect.minX() + halfX * 16;
        int midZ = rect.minZ() + halfZ * 16;
        return List.of(
                new WorldTileGrid.TileRect(rect.minX(), midX - 1, rect.minZ(), midZ - 1),
                new WorldTileGrid.TileRect(midX, rect.maxX(), rect.minZ(), midZ - 1),
                new WorldTileGrid.TileRect(rect.minX(), midX - 1, midZ, rect.maxZ()),
                new WorldTileGrid.TileRect(midX, rect.maxX(), midZ, rect.maxZ())
        );
    }

    private static WorldTileGrid.TileRect trimCoveredEdges(
            WorldTileGrid.TileRect area,
            List<WorldGeoConfig.BlockBounds> bounds
    ) {
        int minCx = Math.floorDiv(area.minX(), 16);
        int maxCx = Math.floorDiv(area.maxX(), 16);
        int minCz = Math.floorDiv(area.minZ(), 16);
        int maxCz = Math.floorDiv(area.maxZ(), 16);

        while (minCx <= maxCx && isColumnCovered(minCx, minCz, maxCz, bounds)) minCx++;
        while (maxCx >= minCx && isColumnCovered(maxCx, minCz, maxCz, bounds)) maxCx--;
        while (minCz <= maxCz && isRowCovered(minCz, minCx, maxCx, bounds)) minCz++;
        while (maxCz >= minCz && isRowCovered(maxCz, minCx, maxCx, bounds)) maxCz--;

        if (minCx > maxCx || minCz > maxCz) return null;
        return new WorldTileGrid.TileRect(minCx * 16, maxCx * 16 + 15, minCz * 16, maxCz * 16 + 15);
    }

    private static boolean isColumnCovered(int cx, int minCz, int maxCz, List<WorldGeoConfig.BlockBounds> bounds) {
        for (int cz = minCz; cz <= maxCz; cz++) {
            if (!WorldTileGrid.isChunkProtected(cx, cz, bounds)) return false;
        }
        return true;
    }

    private static boolean isRowCovered(int cz, int minCx, int maxCx, List<WorldGeoConfig.BlockBounds> bounds) {
        for (int cx = minCx; cx <= maxCx; cx++) {
            if (!WorldTileGrid.isChunkProtected(cx, cz, bounds)) return false;
        }
        return true;
    }
}
