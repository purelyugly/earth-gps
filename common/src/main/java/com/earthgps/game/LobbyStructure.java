package com.earthgps.game;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndRodBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;

/**
 * Procedural builder for the EarthGPS Sky Observatory lobby island centered at (0, FLOOR, 0).
 * Idempotent: clears the bounded lobby volume before rebuilding so existing worlds upgrade cleanly.
 */
final class LobbyStructure {
    static final int FLOOR = 63;
    private static final int CLEAR_RADIUS = 17;
    private static final int CLEAR_MIN_Y = 52;
    private static final int CLEAR_MAX_Y = 76;

    private static final Block LIGHT_GRAY_GLASS = Blocks.STAINED_GLASS.lightGray();
    private static final Block LIGHT_GRAY_PANE = Blocks.STAINED_GLASS_PANE.lightGray();
    private static final Block OXIDIZED_COPPER = Blocks.COPPER_BLOCK.waxed().oxidized();
    private static final Block CUT_COPPER = Blocks.CUT_COPPER.waxed().unaffected();
    private static final Block CUT_COPPER_SLAB = Blocks.CUT_COPPER_SLAB.waxed().unaffected();
    private static final Block CUT_COPPER_STAIRS = Blocks.CUT_COPPER_STAIRS.waxed().unaffected();

    private LobbyStructure() {}

    static void build(ServerLevel level) {
        clearVolume(level);
        buildUnderHull(level);
        buildCompassFloor(level);
        buildBalustrade(level);
        buildCardinalPiers(level);
        buildNorthObservatoryArch(level);
        buildCornerGardens(level);
        buildCentralPedestal(level);
    }

    private static void clearVolume(ServerLevel level) {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = CLEAR_MIN_Y; y <= CLEAR_MAX_Y; y++) {
            for (int x = -CLEAR_RADIUS; x <= CLEAR_RADIUS; x++) {
                for (int z = -CLEAR_RADIUS; z <= CLEAR_RADIUS; z++) {
                    pos.set(x, y, z);
                    if (!level.getBlockState(pos).isAir()) {
                        level.setBlock(pos, air, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }

    private static void buildUnderHull(ServerLevel level) {
        int[][] layers = {
                {FLOOR - 1, 132},
                {FLOOR - 2, 114},
                {FLOOR - 3, 92},
                {FLOOR - 4, 68},
                {FLOOR - 5, 44},
                {FLOOR - 6, 24}
        };
        for (int i = 0; i < layers.length; i++) {
            int y = layers[i][0];
            double radius = layers[i][1] / 10.0;
            int bound = (int) Math.ceil(radius);
            for (int x = -bound; x <= bound; x++) {
                for (int z = -bound; z <= bound; z++) {
                    double r = Math.hypot(x, z);
                    if (r > radius || Math.abs(x) > 13 || Math.abs(z) > 13) continue;
                    boolean rim = r >= radius - 1.1;
                    Block block = switch (i) {
                        case 0 -> rim ? Blocks.POLISHED_DEEPSLATE : Blocks.DEEPSLATE_TILES;
                        case 1 -> rim ? Blocks.DEEPSLATE_TILES : Blocks.COBBLED_DEEPSLATE;
                        case 2 -> rim ? Blocks.COBBLED_DEEPSLATE : Blocks.DEEPSLATE;
                        case 3 -> Blocks.BLACKSTONE;
                        case 4 -> Blocks.POLISHED_BLACKSTONE_BRICKS;
                        default -> Blocks.POLISHED_DEEPSLATE;
                    };
                    set(level, x, y, z, block.defaultBlockState());
                }
            }
        }

        // Tapered central keel crystal beneath the pedestal
        set(level, 0, FLOOR - 7, 0, Blocks.CHISELED_DEEPSLATE.defaultBlockState());
        set(level, 1, FLOOR - 7, 0, Blocks.DEEPSLATE_TILE_WALL.defaultBlockState());
        set(level, -1, FLOOR - 7, 0, Blocks.DEEPSLATE_TILE_WALL.defaultBlockState());
        set(level, 0, FLOOR - 7, 1, Blocks.DEEPSLATE_TILE_WALL.defaultBlockState());
        set(level, 0, FLOOR - 7, -1, Blocks.DEEPSLATE_TILE_WALL.defaultBlockState());
        set(level, 0, FLOOR - 8, 0, Blocks.SEA_LANTERN.defaultBlockState());
        set(level, 0, FLOOR - 9, 0, Blocks.END_ROD.defaultBlockState().setValue(EndRodBlock.FACING, Direction.DOWN));
    }

    private static void buildCompassFloor(ServerLevel level) {
        for (int x = -13; x <= 13; x++) {
            for (int z = -13; z <= 13; z++) {
                double r = Math.hypot(x, z);
                if (r > 13.45) continue;

                Block floor = pickFloorBlock(x, z, r);
                set(level, x, FLOOR, z, floor.defaultBlockState());
            }
        }

        // Recessed soft glass floor lighting (zero torch spam)
        int[][] lights = {
                {0, -6}, {0, 6}, {6, 0}, {-6, 0},
                {0, -10}, {0, 10}, {10, 0}, {-10, 0},
                {4, 2}, {-4, 2}, {4, -2}, {-4, -2},
                {2, 4}, {-2, 4}, {2, -4}, {-2, -4},
                {1, 0}, {-1, 0}, {0, 1}, {0, -1}
        };
        for (int[] pt : lights) {
            set(level, pt[0], FLOOR - 1, pt[1], Blocks.SEA_LANTERN.defaultBlockState());
            set(level, pt[0], FLOOR, pt[1], LIGHT_GRAY_GLASS.defaultBlockState());
        }

        // Crisp North pointer arrowhead pointing straight ahead (-Z)
        set(level, 0, FLOOR, -12, Blocks.GOLD_BLOCK.defaultBlockState());
        set(level, -1, FLOOR, -11, OXIDIZED_COPPER.defaultBlockState());
        set(level, 1, FLOOR, -11, OXIDIZED_COPPER.defaultBlockState());
        set(level, 0, FLOOR, -11, OXIDIZED_COPPER.defaultBlockState());
    }

    private static Block pickFloorBlock(int x, int z, double r) {
        int ax = Math.abs(x);
        int az = Math.abs(z);

        // Outer polished deepslate border ring
        if (r >= 12.25) return Blocks.POLISHED_DEEPSLATE;

        // Cardinal compass arms
        if (x == 0 && z < 0 && az >= 2 && az <= 12) {
            return (az % 2 == 0) ? OXIDIZED_COPPER : Blocks.SMOOTH_QUARTZ;
        }
        if (x == 0 && z > 0 && az >= 2 && az <= 12) {
            return Blocks.SMOOTH_QUARTZ;
        }
        if (z == 0 && ax >= 2 && ax <= 12) {
            return (ax == 5 || ax == 9 || ax == 12) ? CUT_COPPER : Blocks.SMOOTH_QUARTZ;
        }
        // Subtle flanking inlay along South arrival runway
        if (ax == 1 && z >= 3 && z <= 11) {
            return Blocks.POLISHED_ANDESITE;
        }

        // Diagonal 45-degree compass rays
        if (ax == az && ax >= 3 && ax <= 9) {
            return CUT_COPPER;
        }

        // Concentric latitude rings
        if ((r >= 4.25 && r <= 5.05) || (r >= 8.55 && r <= 9.45)) {
            return (ax <= 1 || az <= 1) ? Blocks.SMOOTH_QUARTZ : Blocks.POLISHED_ANDESITE;
        }

        // Subtle cartographic 4x4 grid lines inside the dark slate deck
        if (x % 4 == 0 || z % 4 == 0) {
            return Blocks.POLISHED_DEEPSLATE;
        }
        return Blocks.DEEPSLATE_TILES;
    }

    private static void buildBalustrade(ServerLevel level) {
        for (int x = -13; x <= 13; x++) {
            for (int z = -13; z <= 13; z++) {
                double r = Math.hypot(x, z);
                if (r < 12.35 || r > 13.45) continue;

                // Keep the 4 cardinal pier openings walkable
                if (Math.abs(x) <= 2 && Math.abs(z) >= 11) continue;
                if (Math.abs(z) <= 2 && Math.abs(x) >= 11) continue;

                boolean post = Math.abs(x) == Math.abs(z) || (Math.abs(x) + Math.abs(z)) % 4 == 0;
                if (post) {
                    set(level, x, FLOOR + 1, z, Blocks.DEEPSLATE_TILE_WALL.defaultBlockState());
                    if (Math.abs(x) == Math.abs(z)) {
                        set(level, x, FLOOR + 2, z, CUT_COPPER_SLAB.defaultBlockState());
                    }
                } else {
                    set(level, x, FLOOR + 1, z, LIGHT_GRAY_PANE.defaultBlockState());
                }
            }
        }
    }

    private static void buildCardinalPiers(ServerLevel level) {
        for (int i = -2; i <= 2; i++) {
            for (int d = 12; d <= 15; d++) {
                boolean rim = d == 15 || Math.abs(i) == 2;
                Block nBlock = (i == 0 && d <= 14) ? OXIDIZED_COPPER
                        : (rim ? Blocks.POLISHED_DEEPSLATE : Blocks.DEEPSLATE_TILES);
                Block sBlock = (i == 0 && d <= 14) ? Blocks.SMOOTH_QUARTZ
                        : (rim ? Blocks.POLISHED_DEEPSLATE : Blocks.DEEPSLATE_TILES);
                Block ewBlock = (i == 0 && d <= 14) ? Blocks.SMOOTH_QUARTZ
                        : (rim ? Blocks.POLISHED_DEEPSLATE : Blocks.DEEPSLATE_TILES);

                placePierTile(level, i, -d, nBlock, d == 15);
                placePierTile(level, i, d, sBlock, d == 15);
                placePierTile(level, d, i, ewBlock, d == 15);
                placePierTile(level, -d, i, ewBlock, d == 15);
            }
        }

        // Corner lantern posts on East, West, and South piers
        int[][] lanternPosts = {
                {13, -2}, {13, 2}, {-13, -2}, {-13, 2},
                {-2, 13}, {2, 13}
        };
        for (int[] p : lanternPosts) {
            set(level, p[0], FLOOR + 1, p[1], Blocks.POLISHED_DEEPSLATE.defaultBlockState());
            set(level, p[0], FLOOR + 2, p[1], Blocks.DEEPSLATE_TILE_WALL.defaultBlockState());
            set(level, p[0], FLOOR + 3, p[1], Blocks.LANTERN.defaultBlockState());
        }

        // Panoramic spruce viewing benches on East & West overlooks
        set(level, 12, FLOOR + 1, -1, stair(Blocks.SPRUCE_STAIRS, Direction.EAST, Half.BOTTOM));
        set(level, 12, FLOOR + 1, 1, stair(Blocks.SPRUCE_STAIRS, Direction.EAST, Half.BOTTOM));
        set(level, -12, FLOOR + 1, -1, stair(Blocks.SPRUCE_STAIRS, Direction.WEST, Half.BOTTOM));
        set(level, -12, FLOOR + 1, 1, stair(Blocks.SPRUCE_STAIRS, Direction.WEST, Half.BOTTOM));
    }

    private static void placePierTile(ServerLevel level, int x, int z, Block deck, boolean outerEdge) {
        set(level, x, FLOOR, z, deck.defaultBlockState());
        set(level, x, FLOOR - 1, z, Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        if (!outerEdge) {
            set(level, x, FLOOR - 2, z, Blocks.DEEPSLATE_TILES.defaultBlockState());
        } else {
            boolean corner = Math.abs(x) == 2 || Math.abs(z) == 2;
            set(level, x, FLOOR + 1, z, corner
                    ? Blocks.DEEPSLATE_TILE_WALL.defaultBlockState()
                    : LIGHT_GRAY_PANE.defaultBlockState());
        }
    }

    private static void buildNorthObservatoryArch(ServerLevel level) {
        int z = -12;
        for (int side : new int[]{-3, 3}) {
            set(level, side, FLOOR, z, Blocks.POLISHED_DEEPSLATE.defaultBlockState());
            set(level, side, FLOOR + 1, z, Blocks.CHISELED_DEEPSLATE.defaultBlockState());
            set(level, side, FLOOR + 2, z, Blocks.DEEPSLATE_BRICKS.defaultBlockState());
            set(level, side, FLOOR + 3, z, Blocks.DEEPSLATE_BRICKS.defaultBlockState());
            set(level, side, FLOOR + 4, z, Blocks.DEEPSLATE_BRICKS.defaultBlockState());
            set(level, side, FLOOR + 5, z, Blocks.DEEPSLATE_BRICKS.defaultBlockState());
            set(level, side, FLOOR + 6, z, Blocks.CHISELED_DEEPSLATE.defaultBlockState());
            set(level, side, FLOOR + 7, z, CUT_COPPER_SLAB.defaultBlockState());
        }

        // Sculpted arch lintel framing the central globe from spawn (grounded copper crest, no floating rods)
        set(level, -2, FLOOR + 6, z, Blocks.DEEPSLATE_BRICKS.defaultBlockState());
        set(level, 2, FLOOR + 6, z, Blocks.DEEPSLATE_BRICKS.defaultBlockState());
        set(level, -2, FLOOR + 7, z, Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState());
        set(level, 2, FLOOR + 7, z, Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState());

        set(level, -1, FLOOR + 6, z, stair(Blocks.DEEPSLATE_BRICK_STAIRS, Direction.WEST, Half.TOP));
        set(level, 1, FLOOR + 6, z, stair(Blocks.DEEPSLATE_BRICK_STAIRS, Direction.EAST, Half.TOP));
        set(level, -1, FLOOR + 7, z, stair(Blocks.POLISHED_DEEPSLATE_STAIRS, Direction.EAST, Half.BOTTOM));
        set(level, 1, FLOOR + 7, z, stair(Blocks.POLISHED_DEEPSLATE_STAIRS, Direction.WEST, Half.BOTTOM));

        set(level, 0, FLOOR + 7, z, Blocks.GOLD_BLOCK.defaultBlockState());
        set(level, 0, FLOOR + 8, z, CUT_COPPER_SLAB.defaultBlockState());

        // Hanging soul lanterns securely anchored under the solid brick haunches
        BlockState hangingSoul = Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
        set(level, -2, FLOOR + 5, z, hangingSoul);
        set(level, 2, FLOOR + 5, z, hangingSoul);
    }

    private static void buildCornerGardens(ServerLevel level) {
        int[][] corners = {{-7, -7}, {7, -7}, {-7, 7}, {7, 7}};
        for (int[] c : corners) {
            int cx = c[0];
            int cz = c[1];
            int sx = Integer.signum(cx);
            int sz = Integer.signum(cz);

            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (Math.abs(dx) + Math.abs(dz) > 1) continue;
                    set(level, cx + dx, FLOOR, cz + dz, Blocks.MOSS_BLOCK.defaultBlockState());
                }
            }
            set(level, cx, FLOOR + 1, cz, Blocks.FLOWERING_AZALEA.defaultBlockState());
            set(level, cx - sx, FLOOR + 1, cz, Blocks.AZALEA.defaultBlockState());
            set(level, cx, FLOOR + 1, cz - sz, Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState());

            set(level, cx + sx, FLOOR + 1, cz + sz, Blocks.DEEPSLATE_TILE_WALL.defaultBlockState());
            set(level, cx + sx, FLOOR + 2, cz + sz, Blocks.LANTERN.defaultBlockState());
        }
    }

    private static void buildCentralPedestal(ServerLevel level) {
        set(level, 0, FLOOR - 1, 0, Blocks.SEA_LANTERN.defaultBlockState());
        set(level, 0, FLOOR, 0, Blocks.CHISELED_DEEPSLATE.defaultBlockState());

        // Interactive Cartography Table centerpiece
        set(level, 0, FLOOR + 1, 0, Blocks.CARTOGRAPHY_TABLE.defaultBlockState());

        // Copper-trimmed octagonal dais cradling the table
        set(level, 0, FLOOR + 1, -1, stair(CUT_COPPER_STAIRS, Direction.SOUTH, Half.BOTTOM));
        set(level, 0, FLOOR + 1, 1, stair(CUT_COPPER_STAIRS, Direction.NORTH, Half.BOTTOM));
        set(level, -1, FLOOR + 1, 0, stair(CUT_COPPER_STAIRS, Direction.EAST, Half.BOTTOM));
        set(level, 1, FLOOR + 1, 0, stair(CUT_COPPER_STAIRS, Direction.WEST, Half.BOTTOM));

        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                set(level, sx, FLOOR + 1, sz, Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState());
            }
        }
    }

    private static BlockState stair(Block block, Direction facing, Half half) {
        return block.defaultBlockState()
                .setValue(StairBlock.FACING, facing)
                .setValue(StairBlock.HALF, half);
    }

    private static void set(ServerLevel level, int x, int y, int z, BlockState state) {
        level.setBlockAndUpdate(new BlockPos(x, y, z), state);
    }
}
