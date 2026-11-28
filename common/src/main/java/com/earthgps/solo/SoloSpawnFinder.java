package com.earthgps.solo;

import com.earthgps.command.TeleportHandler;
import com.earthgps.config.GeoZone;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Selects a street-level spawn point and an open view yaw inside a generated Arnis arena,
 * avoiding building rooftops, enclosed courtyards, and tree canopies.
 */
final class SoloSpawnFinder {
    record SpawnSpot(BlockPos pos, float yaw) {}

    private static final int SEARCH_RADIUS = 24;
    private static final Set<Block> ROAD_BLOCKS = Set.of(
            Blocks.CONCRETE.black(),
            Blocks.CONCRETE.gray(),
            Blocks.CONCRETE.lightGray(),
            Blocks.DYED_TERRACOTTA.cyan(),
            Blocks.CONCRETE_POWDER.black(),
            Blocks.CONCRETE_POWDER.gray(),
            Blocks.STONE,
            Blocks.ANDESITE,
            Blocks.POLISHED_ANDESITE,
            Blocks.SMOOTH_STONE,
            Blocks.SMOOTH_STONE_SLAB,
            Blocks.COBBLESTONE,
            Blocks.STONE_BRICKS,
            Blocks.GRAVEL,
            Blocks.DIRT_PATH
    );

    private SoloSpawnFinder() {}

    /**
     * Checks whether the loaded center area around the planned spawn is predominantly water
     * (e.g. a lone boat/pier in a bay or river with no surrounding city streets).
     */
    static boolean isMostlyWater(ServerLevel level, GeoZone arena, int cx, int cz) {
        int sampled = 0;
        int waterCols = 0;
        for (int dx = -32; dx <= 32; dx += 4) {
            for (int dz = -32; dz <= 32; dz += 4) {
                int x = cx + dx;
                int z = cz + dz;
                if (!arena.isInsideWorldBlocks(x, z)) continue;
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) continue;
                int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                if (y <= level.getMinY() + 1) continue;
                sampled++;
                BlockPos top = new BlockPos(x, y - 1, z);
                if (!level.getFluidState(top).isEmpty() || !level.getFluidState(top.above()).isEmpty()) {
                    waterCols++;
                }
            }
        }
        return sampled >= 25 && (waterCols / (double) sampled) > 0.55;
    }

    static SpawnSpot findStreetSpawn(ServerLevel level, GeoZone arena, int cx, int cz) {
        List<Integer> heights = new ArrayList<>((SEARCH_RADIUS * 2 + 1) * (SEARCH_RADIUS * 2 + 1));
        for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx++) {
            for (int dz = -SEARCH_RADIUS; dz <= SEARCH_RADIUS; dz++) {
                int x = cx + dx;
                int z = cz + dz;
                if (!arena.isInsideWorldBlocks(x, z)) continue;
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (y > level.getMinY() + 1) {
                    heights.add(y);
                }
            }
        }

        if (heights.isEmpty()) {
            BlockPos fallback = TeleportHandler.findDryLandingPos(level, cx, cz);
            return fallback == null ? null : new SpawnSpot(fallback, bestViewYaw(level, fallback));
        }

        Collections.sort(heights);
        int groundY = heights.get(Math.min(heights.size() - 1, Math.max(0, heights.size() / 5)));

        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;
        for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx++) {
            for (int dz = -SEARCH_RADIUS; dz <= SEARCH_RADIUS; dz++) {
                int x = cx + dx;
                int z = cz + dz;
                if (!arena.isInsideWorldBlocks(x, z)) continue;
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (y <= level.getMinY() + 1 || y >= level.getMaxY() - 3) continue;

                BlockPos pos = new BlockPos(x, y, z);
                BlockPos belowPos = pos.below();
                BlockPos headPos = pos.above();
                BlockState below = level.getBlockState(belowPos);
                BlockState feet = level.getBlockState(pos);
                BlockState head = level.getBlockState(headPos);
                if (below.getCollisionShape(level, belowPos).isEmpty() || !below.getFluidState().isEmpty() || below.is(BlockTags.LEAVES)) continue;
                if (!feet.getCollisionShape(level, pos).isEmpty() || !feet.getFluidState().isEmpty()) continue;
                if (!head.getCollisionShape(level, headPos).isEmpty() || !head.getFluidState().isEmpty()) continue;
                if (!level.canSeeSky(pos)) continue;

                double score = 0.0;
                if (y > groundY + 3) {
                    score -= 120.0 * (y - groundY);
                } else {
                    score -= Math.abs(y - groundY) * 2.5;
                }
                if (ROAD_BLOCKS.contains(below.getBlock())) {
                    score += 75.0;
                }
                if (isFlatClearPad(level, x, y, z)) {
                    score += 30.0;
                }
                score -= Math.hypot(dx, dz) * 0.55;

                if (score > bestScore) {
                    bestScore = score;
                    best = pos;
                }
            }
        }

        if (best == null) {
            best = TeleportHandler.findDryLandingPos(level, cx, cz);
            if (best == null) return null;
        }
        return new SpawnSpot(best, bestViewYaw(level, best));
    }

    private static boolean isFlatClearPad(ServerLevel level, int x, int y, int z) {
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                if (ox == 0 && oz == 0) continue;
                int ny = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + ox, z + oz);
                if (Math.abs(ny - y) > 1) return false;
            }
        }
        return true;
    }

    private static float bestViewYaw(ServerLevel level, BlockPos origin) {
        int[][] dirs = {{0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}, {1, 0}, {1, 1}};
        int bestClear = -1;
        float bestYaw = 0.0f;
        int eyeY = origin.getY() + 1;
        for (int[] d : dirs) {
            int clear = 0;
            for (int step = 1; step <= 18; step++) {
                int rx = origin.getX() + (int) Math.round(d[0] * step / Math.hypot(d[0], d[1]));
                int rz = origin.getZ() + (int) Math.round(d[1] * step / Math.hypot(d[0], d[1]));
                if (level.getChunkSource().getChunkNow(rx >> 4, rz >> 4) == null) break;
                BlockPos rayPos = new BlockPos(rx, eyeY, rz);
                if (!level.getBlockState(rayPos).getCollisionShape(level, rayPos).isEmpty()) break;
                clear++;
            }
            if (clear > bestClear) {
                bestClear = clear;
                bestYaw = (float) Math.toDegrees(Math.atan2(-d[0], d[1]));
            }
        }
        return bestYaw;
    }
}
