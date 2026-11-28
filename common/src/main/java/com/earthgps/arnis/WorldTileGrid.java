package com.earthgps.arnis;

import com.earthgps.geo.MercatorProjection;

import java.util.Locale;

public final class WorldTileGrid {
    public record TileRect(int minX, int maxX, int minZ, int maxZ) {
        public int width() {
            return maxX - minX + 1;
        }

        public int depth() {
            return maxZ - minZ + 1;
        }

        public int centerX() {
            return minX + width() / 2;
        }

        public int centerZ() {
            return minZ + depth() / 2;
        }

        public boolean contains(int x, int z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }

        public TileRect offsetBy(int dx, int dz) {
            return new TileRect(minX + dx, maxX + dx, minZ + dz, maxZ + dz);
        }
    }

    public record GeoBBox(double minLat, double minLon, double maxLat, double maxLon) {
        public String toArnisArg() {
            return String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", minLat, minLon, maxLat, maxLon);
        }
    }

    private WorldTileGrid() {}

    static boolean isChunkProtected(int chunkX, int chunkZ, java.util.List<com.earthgps.config.WorldGeoConfig.BlockBounds> bounds) {
        int minX = chunkX * 16;
        int minZ = chunkZ * 16;
        return bounds.stream().anyMatch(b -> minX <= b.maxX() && minX + 15 >= b.minX()
                && minZ <= b.maxZ() && minZ + 15 >= b.minZ());
    }

    public static TileRect tileContaining(int localX, int localZ, int tileSize) {
        return tileContaining(localX, localZ, tileSize, 0, 0);
    }

    public static TileRect tileContaining(int localX, int localZ, int tileSize, int originX, int originZ) {
        int size = normalizeTileSize(tileSize);
        int ox = Math.floorMod(originX, size);
        int oz = Math.floorMod(originZ, size);
        int tx = Math.floorDiv(localX - ox, size);
        int tz = Math.floorDiv(localZ - oz, size);
        int minX = tx * size + ox;
        int minZ = tz * size + oz;
        return new TileRect(minX, minX + size - 1, minZ, minZ + size - 1);
    }

    /** Center on the requested location; chunk alignment must not depend on viewing direction. */
    public static TileRect areaAtPlayer(double localX, double localZ, int tileSize, int gridSpan) {
        int width = normalizeTileSize(tileSize) * Math.clamp(gridSpan, 1, 16);
        int minX = Math.floorDiv((int) Math.floor(localX) - width / 2, 16) * 16;
        int minZ = Math.floorDiv((int) Math.floor(localZ) - width / 2, 16) * 16;
        return new TileRect(minX, minX + width - 1, minZ, minZ + width - 1);
    }

    /** All sizes share one segment grid. The selected anchor segment stays inside every size. */
    public static TileRect areaOnGrid(double localX, double localZ, int tileSize, int gridSpan) {
        return areaOnGrid(localX, localZ, tileSize, gridSpan, 0, 0);
    }

    public static TileRect areaOnGrid(double localX, double localZ, int tileSize, int gridSpan, int originX, int originZ) {
        int size = normalizeTileSize(tileSize);
        int span = Math.clamp(gridSpan, 1, 16);
        TileRect anchor = tileContaining((int) Math.floor(localX), (int) Math.floor(localZ), size, originX, originZ);
        int before = (span - 1) / 2;
        int minX = anchor.minX() - before * size;
        int minZ = anchor.minZ() - before * size;
        return new TileRect(minX, minX + span * size - 1, minZ, minZ + span * size - 1);
    }

    public static TileRect tileAhead(double localX, double localZ, float yRotDeg, int tileSize) {
        int size = normalizeTileSize(tileSize);
        int baseX = (int) Math.floor(localX);
        int baseZ = (int) Math.floor(localZ);
        TileRect current = tileContaining(baseX, baseZ, size);

        double rad = Math.toRadians(yRotDeg);
        double dirX = -Math.sin(rad);
        double dirZ = Math.cos(rad);

        int stepX = Math.abs(dirX) >= Math.abs(dirZ) ? (dirX >= 0 ? 1 : -1) : 0;
        int stepZ = Math.abs(dirZ) > Math.abs(dirX) ? (dirZ >= 0 ? 1 : -1) : 0;

        int minX = current.minX() + stepX * size;
        int minZ = current.minZ() + stepZ * size;
        return new TileRect(minX, minX + size - 1, minZ, minZ + size - 1);
    }

    public static TileRect area3x3Around(int localX, int localZ, int tileSize) {
        return areaAround(localX, localZ, tileSize, 3);
    }

    public static TileRect areaAround(int localX, int localZ, int tileSize, int gridSpan) {
        int size = normalizeTileSize(tileSize);
        int span = Math.clamp(gridSpan, 1, 16);
        int startTx;
        int startTz;
        if (span % 2 == 1) {
            int half = span / 2;
            startTx = Math.floorDiv(localX, size) - half;
            startTz = Math.floorDiv(localZ, size) - half;
        } else {
            int half = span / 2;
            startTx = (int) Math.round((double) localX / size) - half;
            startTz = (int) Math.round((double) localZ / size) - half;
        }
        int minX = startTx * size;
        int minZ = startTz * size;
        return new TileRect(
                minX,
                minX + span * size - 1,
                minZ,
                minZ + span * size - 1
        );
    }

    public static GeoBBox toGeoBBox(TileRect localRect, MercatorProjection projection) {
        // Inset by 1 block inside the tile so Arnis' outward chunk-snap lands exactly on localRect
        double inset = 1.0;
        double minX = localRect.minX() + inset;
        double maxX = localRect.maxX() + 1.0 - inset;
        double minZ = localRect.minZ() + inset;
        double maxZ = localRect.maxZ() + 1.0 - inset;

        MercatorProjection.GpsCoords nw = projection.toGps(minX, minZ);
        MercatorProjection.GpsCoords se = projection.toGps(maxX, maxZ);

        double minLat = Math.min(nw.lat(), se.lat());
        double maxLat = Math.max(nw.lat(), se.lat());
        double minLon = Math.min(nw.lon(), se.lon());
        double maxLon = Math.max(nw.lon(), se.lon());
        return new GeoBBox(minLat, minLon, maxLat, maxLon);
    }

    public static GeoBBox bboxAroundPoint(double centerLat, double centerLon, int sizeMeters) {
        int size = Math.max(128, (Math.min(sizeMeters, 4096) / 16) * 16);
        MercatorProjection proj = new MercatorProjection(centerLat, centerLon, 1.0);
        int half = size / 2;
        TileRect rect = new TileRect(-half, half - 1, -half, half - 1);
        return toGeoBBox(rect, proj);
    }

    private static int normalizeTileSize(int tileSize) {
        int clamped = Math.clamp(tileSize, 128, 1024);
        return (clamped / 16) * 16;
    }
}
