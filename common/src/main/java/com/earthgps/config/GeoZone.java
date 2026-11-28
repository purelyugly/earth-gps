package com.earthgps.config;

import com.earthgps.geo.MercatorProjection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public record GeoZone(
        int id,
        String name,
        int offsetX,
        int offsetZ,
        MercatorProjection projection,
        double minLat,
        double minLon,
        double maxLat,
        double maxLon,
        List<WorldGeoConfig.BlockBounds> localBounds,
        int areaCount,
        int jobCount,
        boolean hasBounds
) {
    public static final int ZONE_STRIDE_BLOCKS = 1_000_000;
    public static final int ZONE_HALF_SPAN_BLOCKS = 450_000;
    public static final double ZONE_MATCH_RADIUS_METERS = 220_000.0;
    public static final int BOUNDS_MARGIN_BLOCKS = 128;

    public GeoZone {
        localBounds = List.copyOf(localBounds);
        name = (name != null && !name.isBlank()) ? name : ("Zone " + id);
    }

    public double originLat() {
        return projection.getOriginLat();
    }

    public double originLon() {
        return projection.getOriginLon();
    }

    public double scale() {
        return projection.getScale();
    }

    public boolean containsWorldSpan(double worldX, double worldZ) {
        return Math.abs(worldX - offsetX) <= ZONE_HALF_SPAN_BLOCKS
                && Math.abs(worldZ - offsetZ) <= ZONE_HALF_SPAN_BLOCKS;
    }

    public MercatorProjection.GpsCoords toGps(double worldX, double worldZ) {
        return projection.toGps(worldX - offsetX, worldZ - offsetZ);
    }

    public MercatorProjection.BlockPos2D toLocalBlock(double lat, double lon) {
        return projection.toMinecraft(lat, lon);
    }

    public MercatorProjection.BlockPos2D toWorldBlock(double lat, double lon) {
        MercatorProjection.BlockPos2D local = projection.toMinecraft(lat, lon);
        return new MercatorProjection.BlockPos2D(local.x() + offsetX, local.z() + offsetZ);
    }

    public boolean isInsideWorldBlocks(int worldX, int worldZ) {
        return isInsideLocalBlocks(worldX - offsetX, worldZ - offsetZ, 0);
    }

    public int gridOriginX(int tileSize) {
        if (localBounds.isEmpty() || tileSize <= 0) return 0;
        return Math.floorMod(localBounds.get(0).minX(), tileSize);
    }

    public int gridOriginZ(int tileSize) {
        if (localBounds.isEmpty() || tileSize <= 0) return 0;
        return Math.floorMod(localBounds.get(0).minZ(), tileSize);
    }

    public boolean isInsideLocalBlocks(int localX, int localZ, int margin) {
        if (!hasBounds || localBounds.isEmpty()) return true;
        for (WorldGeoConfig.BlockBounds region : localBounds) {
            if (region.contains(localX, localZ, margin)) {
                return true;
            }
        }
        return false;
    }

    public boolean isLocalRectCovered(int minX, int maxX, int minZ, int maxZ) {
        if (!hasBounds || localBounds.isEmpty()) return false;
        int[][] samples = {
                {minX + 16, minZ + 16},
                {maxX - 16, minZ + 16},
                {minX + 16, maxZ - 16},
                {maxX - 16, maxZ - 16},
                {(minX + maxX) / 2, (minZ + maxZ) / 2}
        };
        for (int[] p : samples) {
            if (!isInsideLocalBlocks(p[0], p[1], 0)) {
                return false;
            }
        }
        return true;
    }

    public List<WorldGeoConfig.BlockBounds> worldBounds() {
        if (offsetX == 0 && offsetZ == 0) {
            return localBounds;
        }
        List<WorldGeoConfig.BlockBounds> shifted = new ArrayList<>(localBounds.size());
        for (WorldGeoConfig.BlockBounds b : localBounds) {
            shifted.add(new WorldGeoConfig.BlockBounds(
                    b.minX() + offsetX,
                    b.maxX() + offsetX,
                    b.minZ() + offsetZ,
                    b.maxZ() + offsetZ
            ));
        }
        return List.copyOf(shifted);
    }

    public String viewBoxParam() {
        if (!hasBounds) {
            double lat = projection.getOriginLat();
            double lon = projection.getOriginLon();
            return String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", lon - 0.5, lat + 0.5, lon + 0.5, lat - 0.5);
        }
        return String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", minLon, maxLat, maxLon, minLat);
    }
}
