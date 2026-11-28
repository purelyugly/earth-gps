package com.earthgps.geo;

import com.earthgps.config.WorldGeoConfig;

import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

public final class RandomLocationService {
    private static final int DEFAULT_UNBOUNDED_RADIUS_BLOCKS = 1500;
    private static final int EDGE_INSET_BLOCKS = 32;

    public record RandomSpot(int x, int z, double lat, double lon) {}

    public RandomSpot pickRandom(WorldGeoConfig.WorldInfo worldInfo) {
        return pickRandom(worldInfo, ThreadLocalRandom.current());
    }

    public RandomSpot pickRandom(WorldGeoConfig.WorldInfo worldInfo, Random random) {
        if (worldInfo == null) return null;

        int x;
        int z;
        List<WorldGeoConfig.BlockBounds> regions = worldInfo.blockBounds();
        if (worldInfo.hasBounds() && !regions.isEmpty()) {
            WorldGeoConfig.BlockBounds chosen = pickRegionByArea(regions, random);
            x = pickAxisCoord(chosen.minX(), chosen.maxX(), random);
            z = pickAxisCoord(chosen.minZ(), chosen.maxZ(), random);
        } else {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = DEFAULT_UNBOUNDED_RADIUS_BLOCKS * Math.sqrt(random.nextDouble());
            x = (int) Math.round(Math.cos(angle) * radius);
            z = (int) Math.round(Math.sin(angle) * radius);
        }

        MercatorProjection.GpsCoords gps = worldInfo.toGpsAtWorld(x + 0.5, z + 0.5);
        return new RandomSpot(x, z, gps.lat(), gps.lon());
    }

    private static WorldGeoConfig.BlockBounds pickRegionByArea(List<WorldGeoConfig.BlockBounds> regions, Random random) {
        if (regions.size() == 1) {
            return regions.get(0);
        }
        double totalArea = 0.0;
        double[] weights = new double[regions.size()];
        for (int i = 0; i < regions.size(); i++) {
            WorldGeoConfig.BlockBounds r = regions.get(i);
            long width = Math.max(1L, (long) r.maxX() - r.minX() + 1L);
            long depth = Math.max(1L, (long) r.maxZ() - r.minZ() + 1L);
            double area = (double) width * (double) depth;
            weights[i] = area;
            totalArea += area;
        }

        double roll = random.nextDouble() * totalArea;
        double acc = 0.0;
        for (int i = 0; i < regions.size(); i++) {
            acc += weights[i];
            if (roll <= acc) {
                return regions.get(i);
            }
        }
        return regions.get(regions.size() - 1);
    }

    private static int pickAxisCoord(int min, int max, Random random) {
        int span = max - min;
        if (span <= 0) return min;
        int inset = Math.min(EDGE_INSET_BLOCKS, span / 4);
        int lo = min + inset;
        int hi = max - inset;
        if (hi <= lo) return min + random.nextInt(span + 1);
        return lo + random.nextInt(hi - lo + 1);
    }
}
