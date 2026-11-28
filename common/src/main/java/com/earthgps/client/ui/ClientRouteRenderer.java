package com.earthgps.client.ui;

import com.earthgps.client.ClientHudState;
import com.earthgps.client.ClientInspectState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;

public final class ClientRouteRenderer {
    private static final double CHEVRON_SPACING = 3.0;
    private static final double MAX_ROUTE_DIST = 145.0;
    private static final double MAX_FINISH_DIST = 260.0;
    private static final int MAX_CANOPY_SCAN = 20;

    private ClientRouteRenderer() {}

    public static void renderLevel(PoseStack pose, SubmitNodeCollector collector, Vec3 cam) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.level.dimension() != Level.OVERWORLD) return;

        boolean drawRoute = ClientHudState.isConnected() && ClientHudState.hasRoute() && ClientHudState.lineEnabled();
        boolean drawPin = ClientInspectState.hasBlockTarget();
        if (!drawRoute && !drawPin) return;

        double timeSec = (System.nanoTime() & 0x7FFFFFFFFFFFFFFFL) * 1.0e-9;

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        collector.submitCustomGeometry(pose, RenderTypes.debugQuads(), (entry, vc) -> {
            Matrix4f mat = entry.pose();
            if (drawRoute) {
                renderRoute(mc, cam, timeSec, vc, mat);
            }
            if (drawPin) {
                int ar = (UiTheme.accent() >> 16) & 0xFF;
                int ag = (UiTheme.accent() >> 8) & 0xFF;
                int ab = UiTheme.accent() & 0xFF;
                float px = ClientInspectState.targetX() + 0.5f;
                float py = ClientInspectState.targetY() + 1.04f;
                float pz = ClientInspectState.targetZ() + 0.5f;
                drawGroundFrame(vc, mat, px, py, pz, 0.54f, 0.43f, ar, ag, ab, 185);
                float bob = (float) Math.sin(timeSec * 2.6) * 0.12f;
                drawDiamond(vc, mat, px, py + 1.45f + bob, pz, 0.22f, 0.36f, (float) (timeSec * 1.2), ar, ag, ab, 220);
            }
        });

        pose.popPose();
    }

    private static void renderRoute(Minecraft mc, Vec3 cam, double timeSec, VertexConsumer vc, Matrix4f mat) {
        int[] raw = ClientHudState.pathXZ();
        int totalPoints = raw.length / 2;
        if (totalPoints < 1) return;

        ClientLevel level = mc.level;
        Vec3 playerPos = mc.player.position();
        BlockPos.MutableBlockPos scratch = new BlockPos.MutableBlockPos();
        int currentIdx = Math.clamp(ClientHudState.currentWaypointIndex(), 0, totalPoints - 1);
        int startSeg = Math.max(0, currentIdx - 1);

        renderLeadInToRoad(level, scratch, vc, mat, playerPos, raw, totalPoints, startSeg, currentIdx, timeSec);

        double distAlong = 0.0;
        double nextChevronAt = 0.0;

        for (int i = startSeg; i < totalPoints - 1; i++) {
            double x1 = raw[i * 2] + 0.5;
            double z1 = raw[i * 2 + 1] + 0.5;
            double x2 = raw[(i + 1) * 2] + 0.5;
            double z2 = raw[(i + 1) * 2 + 1] + 0.5;
            double dx = x2 - x1;
            double dz = z2 - z1;
            double segLen = Math.hypot(dx, dz);
            if (segLen < 0.05) continue;

            float fx = (float) (dx / segLen);
            float fz = (float) (dz / segLen);

            double localPos = nextChevronAt - distAlong;
            while (localPos <= segLen) {
                double cx = x1 + dx * (localPos / segLen);
                double cz = z1 + dz * (localPos / segLen);
                double dPlayer = Math.hypot(cx - playerPos.x, cz - playerPos.z);

                if (dPlayer >= 1.5 && dPlayer <= MAX_ROUTE_DIST) {
                    boolean behindCurrent = (i == startSeg && i < currentIdx)
                            && ((cx - playerPos.x) * fx + (cz - playerPos.z) * fz) < -1.0;
                    if (!behindCurrent) {
                        double centerY = sampleRoadY(level, scratch, cx, cz);
                        if (!Double.isNaN(centerY)) {
                            float nearFade = (float) Math.clamp((dPlayer - 1.5) / 2.0, 0.0, 1.0);
                            float farFade = (float) Math.clamp((MAX_ROUTE_DIST - dPlayer) / 28.0, 0.0, 1.0);
                            float wave = 0.5f + 0.5f * (float) Math.sin((distAlong + localPos) * 0.35 - timeSec * 3.4);
                            int baseR = (UiTheme.accent() >> 16) & 0xFF;
                            int baseG = (UiTheme.accent() >> 8) & 0xFF;
                            int baseB = UiTheme.accent() & 0xFF;
                            int r = Math.min(255, Math.round(baseR + (255 - baseR) * 0.55f * wave));
                            int g = Math.min(255, Math.round(baseG + (255 - baseG) * 0.55f * wave));
                            int b = Math.min(255, Math.round(baseB + (255 - baseB) * 0.55f * wave));
                            int a = Math.round((130 + 115 * wave) * nearFade * farFade);
                            if (a > 12) {
                                drawSlopedChevron(level, scratch, vc, mat, cx, centerY, cz, fx, fz, r, g, b, a);
                            }
                        }
                    }
                }
                localPos += CHEVRON_SPACING;
            }
            distAlong += segLen;
            nextChevronAt = Math.ceil(distAlong / CHEVRON_SPACING) * CHEVRON_SPACING;
        }

        double endX = raw[(totalPoints - 1) * 2] + 0.5;
        double endZ = raw[(totalPoints - 1) * 2 + 1] + 0.5;
        double distToEnd = Math.hypot(endX - cam.x, endZ - cam.z);
        if (distToEnd <= MAX_FINISH_DIST) {
            double endY = sampleRoadY(level, scratch, endX, endZ);
            if (!Double.isNaN(endY)) {
                drawFinishMarker(vc, mat, (float) endX, (float) endY, (float) endZ, distToEnd, timeSec);
            }
        }
    }

    private static void renderLeadInToRoad(
            ClientLevel level, BlockPos.MutableBlockPos scratch, VertexConsumer vc, Matrix4f mat,
            Vec3 playerPos, int[] raw, int totalPoints, int startSeg, int currentIdx, double timeSec
    ) {
        double joinX = raw[currentIdx * 2] + 0.5;
        double joinZ = raw[currentIdx * 2 + 1] + 0.5;
        double bestDistSq = Double.MAX_VALUE;

        int endSeg = Math.min(totalPoints - 2, currentIdx + 12);
        if (totalPoints == 1) {
            bestDistSq = (joinX - playerPos.x) * (joinX - playerPos.x) + (joinZ - playerPos.z) * (joinZ - playerPos.z);
        } else {
            for (int i = startSeg; i <= endSeg; i++) {
                double x1 = raw[i * 2] + 0.5;
                double z1 = raw[i * 2 + 1] + 0.5;
                double x2 = raw[(i + 1) * 2] + 0.5;
                double z2 = raw[(i + 1) * 2 + 1] + 0.5;
                double dx = x2 - x1;
                double dz = z2 - z1;
                double lenSq = dx * dx + dz * dz;
                double t = lenSq > 1.0e-6
                        ? Math.clamp(((playerPos.x - x1) * dx + (playerPos.z - z1) * dz) / lenSq, 0.0, 1.0)
                        : 0.0;
                double px = x1 + dx * t;
                double pz = z1 + dz * t;
                double dSq = (px - playerPos.x) * (px - playerPos.x) + (pz - playerPos.z) * (pz - playerPos.z);
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    joinX = px;
                    joinZ = pz;
                }
            }
        }

        double joinDist = Math.sqrt(bestDistSq);
        if (joinDist <= 4.0) return;

        float fx = (float) ((joinX - playerPos.x) / joinDist);
        float fz = (float) ((joinZ - playerPos.z) / joinDist);
        int baseR = (UiTheme.accent() >> 16) & 0xFF;
        int baseG = (UiTheme.accent() >> 8) & 0xFF;
        int baseB = UiTheme.accent() & 0xFF;
        double limit = Math.min(joinDist - 1.5, MAX_ROUTE_DIST);

        for (double d = 1.8; d <= limit; d += CHEVRON_SPACING) {
            double cx = playerPos.x + fx * d;
            double cz = playerPos.z + fz * d;
            double centerY = sampleRoadY(level, scratch, cx, cz);
            if (Double.isNaN(centerY)) continue;

            float nearFade = (float) Math.clamp((d - 1.5) / 2.0, 0.0, 1.0);
            float farFade = (float) Math.clamp((MAX_ROUTE_DIST - d) / 28.0, 0.0, 1.0);
            float wave = 0.5f + 0.5f * (float) Math.sin(d * 0.35 - timeSec * 3.4);
            int r = Math.min(255, Math.round(baseR + (255 - baseR) * 0.55f * wave));
            int g = Math.min(255, Math.round(baseG + (255 - baseG) * 0.55f * wave));
            int b = Math.min(255, Math.round(baseB + (255 - baseB) * 0.55f * wave));
            int a = Math.round((130 + 115 * wave) * nearFade * farFade);
            if (a > 12) {
                drawSlopedChevron(level, scratch, vc, mat, cx, centerY, cz, fx, fz, r, g, b, a);
            }
        }
    }

    static void drawSlopedChevron(
            ClientLevel level, BlockPos.MutableBlockPos scratch,
            VertexConsumer vc, Matrix4f mat, double cx, double centerY, double cz,
            float fx, float fz, int r, int g, int b, int a
    ) {
        float rx = -fz;
        float rz = fx;

        float tipF = 0.44f;
        float wingF = -0.22f;
        float halfW = 0.62f;
        float thick = 0.22f;

        float tipX = (float) cx + fx * tipF, tipZ = (float) cz + fz * tipF;
        float innerTipX = (float) cx + fx * (tipF - thick), innerTipZ = (float) cz + fz * (tipF - thick);

        float lOutX = (float) cx + fx * wingF - rx * halfW, lOutZ = (float) cz + fz * wingF - rz * halfW;
        float lInX = (float) cx + fx * (wingF - thick) - rx * halfW, lInZ = (float) cz + fz * (wingF - thick) - rz * halfW;

        float rOutX = (float) cx + fx * wingF + rx * halfW, rOutZ = (float) cz + fz * wingF + rz * halfW;
        float rInX = (float) cx + fx * (wingF - thick) + rx * halfW, rInZ = (float) cz + fz * (wingF - thick) + rz * halfW;

        float yTip = clampedY(level, scratch, tipX, tipZ, centerY) + 0.16f;
        float yInTip = clampedY(level, scratch, innerTipX, innerTipZ, centerY) + 0.16f;
        float yLOut = clampedY(level, scratch, lOutX, lOutZ, centerY) + 0.16f;
        float yLIn = clampedY(level, scratch, lInX, lInZ, centerY) + 0.16f;
        float yROut = clampedY(level, scratch, rOutX, rOutZ, centerY) + 0.16f;
        float yRIn = clampedY(level, scratch, rInX, rInZ, centerY) + 0.16f;

        // Left wing (CCW from above)
        vc.addVertex(mat, lInX, yLIn, lInZ).setColor(r, g, b, a);
        vc.addVertex(mat, innerTipX, yInTip, innerTipZ).setColor(r, g, b, a);
        vc.addVertex(mat, tipX, yTip, tipZ).setColor(r, g, b, a);
        vc.addVertex(mat, lOutX, yLOut, lOutZ).setColor(r, g, b, a);

        // Right wing (CCW from above)
        vc.addVertex(mat, innerTipX, yInTip, innerTipZ).setColor(r, g, b, a);
        vc.addVertex(mat, rInX, yRIn, rInZ).setColor(r, g, b, a);
        vc.addVertex(mat, rOutX, yROut, rOutZ).setColor(r, g, b, a);
        vc.addVertex(mat, tipX, yTip, tipZ).setColor(r, g, b, a);
    }

    private static float clampedY(ClientLevel level, BlockPos.MutableBlockPos scratch, double x, double z, double fallback) {
        double y = sampleRoadY(level, scratch, x, z);
        if (Double.isNaN(y) || Math.abs(y - fallback) > 1.5) {
            return (float) fallback;
        }
        return (float) y;
    }

    private static void drawFinishMarker(
            VertexConsumer vc, Matrix4f mat, float cx, float groundY, float cz, double distToEnd, double timeSec
    ) {
        float pulse = 0.5f + 0.5f * (float) Math.sin(timeSec * 3.0);
        drawGroundFrame(vc, mat, cx, groundY + 0.14f, cz, 0.96f, 0.78f, 76, 209, 110, (int) (160 + 70 * pulse));
        drawGroundFrame(vc, mat, cx, groundY + 0.15f, cz, 0.42f + 0.14f * pulse, 0.34f + 0.14f * pulse, 150, 245, 175, 130);

        float bob = (float) Math.sin(timeSec * 2.4) * 0.18f;
        drawDiamond(vc, mat, cx, groundY + 2.35f + bob, cz, 0.36f, 0.58f, (float) (timeSec * 1.15), 76, 220, 120, 230);

        if (distToEnd > 24.0) {
            float farAlpha = (float) Math.clamp((distToEnd - 24.0) / 36.0, 0.0, 1.0);
            int aBot = Math.round(125 * farAlpha);
            float w = 0.05f;
            float baseY = groundY + 3.4f;
            float topY = groundY + 36.0f;
            quad(vc, mat, cx - w, baseY, cz - w, cx + w, baseY, cz - w, cx + w, topY, cz - w, cx - w, topY, cz - w, 90, 230, 130, aBot, 0);
            quad(vc, mat, cx + w, baseY, cz + w, cx - w, baseY, cz + w, cx - w, topY, cz + w, cx + w, topY, cz + w, 90, 230, 130, aBot, 0);
            quad(vc, mat, cx + w, baseY, cz - w, cx + w, baseY, cz + w, cx + w, topY, cz + w, cx + w, topY, cz - w, 90, 230, 130, aBot, 0);
            quad(vc, mat, cx - w, baseY, cz + w, cx - w, baseY, cz - w, cx - w, topY, cz - w, cx - w, topY, cz + w, 90, 230, 130, aBot, 0);
        }
    }

    static void drawGroundFrame(
            VertexConsumer vc, Matrix4f mat, float cx, float y, float cz,
            float outer, float inner, int r, int g, int b, int a
    ) {
        flatQuad(vc, mat, cx - outer, cz - outer, cx + outer, cz - inner, y, r, g, b, a);
        flatQuad(vc, mat, cx - outer, cz + inner, cx + outer, cz + outer, y, r, g, b, a);
        flatQuad(vc, mat, cx - outer, cz - inner, cx - inner, cz + inner, y, r, g, b, a);
        flatQuad(vc, mat, cx + inner, cz - inner, cx + outer, cz + inner, y, r, g, b, a);
    }

    private static void flatQuad(
            VertexConsumer vc, Matrix4f mat, float x1, float z1, float x2, float z2, float y,
            int r, int g, int b, int a
    ) {
        // CCW from above (+Y)
        vc.addVertex(mat, x1, y, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y, z1).setColor(r, g, b, a);
    }

    static void drawDiamond(
            VertexConsumer vc, Matrix4f mat, float cx, float cy, float cz,
            float radius, float halfH, float yaw, int r, int g, int b, int a
    ) {
        float cos = (float) Math.cos(yaw);
        float sin = (float) Math.sin(yaw);
        float[] vx = {cx + cos * radius, cx - sin * radius, cx - cos * radius, cx + sin * radius};
        float[] vz = {cz + sin * radius, cz + cos * radius, cz - sin * radius, cz - cos * radius};

        int tr = Math.min(255, r + 45), tg = Math.min(255, g + 35), tb = Math.min(255, b + 35);
        int br = (int) (r * 0.72f), bg = (int) (g * 0.72f), bb = (int) (b * 0.72f);

        for (int i = 0; i < 4; i++) {
            int next = (i + 1) & 3;
            tri(vc, mat, cx, cy + halfH, cz, vx[i], cy, vz[i], vx[next], cy, vz[next], tr, tg, tb, a);
            tri(vc, mat, cx, cy - halfH, cz, vx[next], cy, vz[next], vx[i], cy, vz[i], br, bg, bb, a);
        }
    }

    private static void tri(
            VertexConsumer vc, Matrix4f mat,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            int r, int g, int b, int a
    ) {
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, a);
        vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, a);
    }

    private static void quad(
            VertexConsumer vc, Matrix4f mat,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float x4, float y4, float z4,
            int r, int g, int b, int aBot, int aTop
    ) {
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, aBot);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, aBot);
        vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, aTop);
        vc.addVertex(mat, x4, y4, z4).setColor(r, g, b, aTop);
    }

    static double sampleRoadY(ClientLevel level, BlockPos.MutableBlockPos pos, double wx, double wz) {
        int bx = (int) Math.floor(wx);
        int bz = (int) Math.floor(wz);
        double center = columnSurfaceY(level, pos, bx, bz);
        if (Double.isNaN(center)) return Double.NaN;

        // If a lamp post or curb sits right on the waypoint center, pick the lower adjacent road surface.
        double best = center;
        int[][] offsets = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
        for (int[] off : offsets) {
            double ny = columnSurfaceY(level, pos, bx + off[0], bz + off[1]);
            if (!Double.isNaN(ny) && ny < best && (center - ny) <= 3.0) {
                best = ny;
            }
        }
        return best;
    }

    private static double columnSurfaceY(ClientLevel level, BlockPos.MutableBlockPos pos, int bx, int bz) {
        LevelChunk chunk = level.getChunkSource().getChunk(Math.floorDiv(bx, 16), Math.floorDiv(bz, 16), ChunkStatus.FULL, false);
        if (chunk == null || chunk.isEmpty()) return Double.NaN;

        // MOTION_BLOCKING is synced to clients; MOTION_BLOCKING_NO_LEAVES is server-only.
        int topY = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, bx & 15, bz & 15);
        int minY = level.getMinY();
        if (topY <= minY) return Double.NaN;

        int scanBottom = Math.max(minY, topY - MAX_CANOPY_SCAN);
        for (int y = topY; y >= scanBottom; y--) {
            pos.set(bx, y, bz);
            BlockState st = chunk.getBlockState(pos);
            if (isNonRoadCover(st)) continue;

            VoxelShape shape = st.getCollisionShape(level, pos);
            if (shape.isEmpty()) continue;
            double maxY = shape.max(Direction.Axis.Y);
            if (maxY < 0.35) continue;

            // Ensure walkable headroom (avoid landing inside a solid wall column beneath an overhang).
            if (y < topY) {
                BlockState above = chunk.getBlockState(pos.set(bx, y + 1, bz));
                if (!isNonRoadCover(above) && !above.getCollisionShape(level, pos).isEmpty()) {
                    continue;
                }
            }
            return y + maxY;
        }
        return topY + 1.0;
    }

    private static boolean isNonRoadCover(BlockState st) {
        if (st.isAir() || !st.getFluidState().isEmpty()) return true;
        return st.is(BlockTags.LEAVES)
                || st.is(BlockTags.LOGS)
                || st.is(BlockTags.FENCES)
                || st.is(BlockTags.FENCE_GATES)
                || st.is(BlockTags.WALLS)
                || st.is(BlockTags.ALL_SIGNS)
                || st.is(BlockTags.BANNERS)
                || st.is(BlockTags.REPLACEABLE)
                || st.is(Blocks.IRON_BARS)
                || st.is(Blocks.IRON_CHAIN)
                || st.is(Blocks.LANTERN)
                || st.is(Blocks.SOUL_LANTERN)
                || st.is(Blocks.SNOW)
                || st.is(Blocks.LIGHT);
    }
}
