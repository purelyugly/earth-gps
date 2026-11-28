package com.earthgps.client.ui;

import com.earthgps.game.MatchLobby;
import com.earthgps.net.SoloRoundPayloads.ArenaBorder;
import com.earthgps.net.SoloRoundPayloads.ExpandDir;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.function.Consumer;

public final class SoloArenaBorderRenderer {
    private static final Identifier FORCEFIELD_TEXTURE =
            Identifier.withDefaultNamespace("textures/misc/forcefield.png");
    private static final double MARGIN = 0.35;
    private static final double INPUT_LOCK_DIST = 0.20;
    private static final double MAX_VISIBLE_DIST = 140.0;
    private static final double BELT_BELOW = 48.0;
    private static final double BELT_ABOVE = 192.0;

    private static boolean active;
    private static double minX, maxX, minZ, maxZ, anchorY;
    private static double curMinX, curMaxX, curMinZ, curMaxZ;
    private static ExpandDir expandingDir = ExpandDir.NONE;
    private static long expandedBannerUntilNs;
    private static long lastFrameNs;

    private SoloArenaBorderRenderer() {}

    public static void receive(ArenaBorder payload) {
        if (!payload.active()) {
            active = false;
            expandingDir = ExpandDir.NONE;
            expandedBannerUntilNs = 0L;
            return;
        }
        boolean wasActive = active;
        active = true;
        minX = payload.minX();
        maxX = payload.maxX();
        minZ = payload.minZ();
        maxZ = payload.maxZ();
        anchorY = payload.anchorY();
        expandingDir = payload.expandingDir() == null ? ExpandDir.NONE : payload.expandingDir();
        if (!wasActive) {
            curMinX = minX;
            curMaxX = maxX;
            curMinZ = minZ;
            curMaxZ = maxZ;
        }
        if (payload.justExpanded()) {
            expandedBannerUntilNs = System.nanoTime() + 3_500_000_000L;
        }
    }

    public static boolean isActive() { return active; }
    public static double minX() { return minX; }
    public static double maxX() { return maxX; }
    public static double minZ() { return minZ; }
    public static double maxZ() { return maxZ; }

    public static boolean isExpandedBannerVisible() {
        return active && expandedBannerUntilNs > 0L && System.nanoTime() < expandedBannerUntilNs;
    }

    public static void onMovementInput(LocalPlayer player, ClientInput in, Consumer<Vec2> setMoveVector) {
        Minecraft mc = Minecraft.getInstance();
        if (!active || player == null || mc.level == null || !MatchLobby.contains(mc.level)) return;

        double loX = minX + MARGIN;
        double hiX = maxX - MARGIN;
        double loZ = minZ + MARGIN;
        double hiZ = maxZ - MARGIN;

        boolean atMinX = player.getX() <= loX + INPUT_LOCK_DIST;
        boolean atMaxX = player.getX() >= hiX - INPUT_LOCK_DIST;
        boolean atMinZ = player.getZ() <= loZ + INPUT_LOCK_DIST;
        boolean atMaxZ = player.getZ() >= hiZ - INPUT_LOCK_DIST;
        if (!atMinX && !atMaxX && !atMinZ && !atMaxZ) return;

        Vec2 move = in.getMoveVector();
        float str = move.x;
        float fwd = move.y;
        if (fwd == 0.0f && str == 0.0f) return;

        double rad = Math.toRadians(player.getYRot());
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);
        double vx = str * cos - fwd * sin;
        double vz = fwd * cos + str * sin;

        boolean changed = false;
        if (atMinX && vx < 0.0) { vx = 0.0; changed = true; }
        if (atMaxX && vx > 0.0) { vx = 0.0; changed = true; }
        if (atMinZ && vz < 0.0) { vz = 0.0; changed = true; }
        if (atMaxZ && vz > 0.0) { vz = 0.0; changed = true; }
        if (changed) {
            float newFwd = (float) (vz * cos - vx * sin);
            float newStr = (float) (vx * cos + vz * sin);
            setMoveVector.accept(new Vec2(newStr, newFwd));
        }
    }

    public static void onClientTick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (!active || player == null || mc.level == null || !MatchLobby.contains(mc.level)) return;

        double loX = minX + MARGIN;
        double hiX = maxX - MARGIN;
        double loZ = minZ + MARGIN;
        double hiZ = maxZ - MARGIN;
        if (loX > hiX || loZ > hiZ) return;

        double x = player.getX();
        double z = player.getZ();
        double cx = Math.clamp(x, loX, hiX);
        double cz = Math.clamp(z, loZ, hiZ);
        if (cx != x || cz != z) {
            player.setPos(cx, player.getY(), cz);
            player.xo = Math.clamp(player.xo, loX, hiX);
            player.zo = Math.clamp(player.zo, loZ, hiZ);
            player.xOld = Math.clamp(player.xOld, loX, hiX);
            player.zOld = Math.clamp(player.zOld, loZ, hiZ);
            Vec3 vel = player.getDeltaMovement();
            double vx = (x < loX && vel.x < 0.0) || (x > hiX && vel.x > 0.0) ? 0.0 : vel.x;
            double vz = (z < loZ && vel.z < 0.0) || (z > hiZ && vel.z > 0.0) ? 0.0 : vel.z;
            player.setDeltaMovement(vx, vel.y, vz);
        }
    }

    public static void renderLevel(PoseStack pose, SubmitNodeCollector collector, Vec3 cam) {
        Minecraft mc = Minecraft.getInstance();
        if (!active || mc.player == null || mc.level == null || !MatchLobby.contains(mc.level)) return;

        long now = System.nanoTime();
        double dt = Math.min(0.1, UiAnim.deltaSeconds(now, lastFrameNs));
        lastFrameNs = now;

        curMinX = approachDouble(curMinX, minX, 5.5, dt);
        curMaxX = approachDouble(curMaxX, maxX, 5.5, dt);
        curMinZ = approachDouble(curMinZ, minZ, 5.5, dt);
        curMaxZ = approachDouble(curMaxZ, maxZ, 5.5, dt);

        double worldMinY = anchorY - BELT_BELOW;
        double worldMaxY = anchorY + BELT_ABOVE;
        double timeSec = (now & 0x7FFFFFFFFFFFFFFFL) * 1.0e-9;
        double vScroll = (timeSec * 0.45) % 1.0;

        double snapMinX = curMinX;
        double snapMaxX = curMaxX;
        double snapMinZ = curMinZ;
        double snapMaxZ = curMaxZ;
        ExpandDir snapExpanding = expandingDir;

        collector.submitCustomGeometry(pose, RenderTypes.entityTranslucentEmissive(FORCEFIELD_TEXTURE), (entry, vc) -> {
            drawWallZ(entry, vc, cam, snapMinZ, snapMinX, snapMaxX, worldMinY, worldMaxY,
                    timeSec, vScroll, snapExpanding == ExpandDir.NORTH);
            drawWallZ(entry, vc, cam, snapMaxZ, snapMinX, snapMaxX, worldMinY, worldMaxY,
                    timeSec, vScroll, snapExpanding == ExpandDir.SOUTH);
            drawWallX(entry, vc, cam, snapMinX, snapMinZ, snapMaxZ, worldMinY, worldMaxY,
                    timeSec, vScroll, snapExpanding == ExpandDir.WEST);
            drawWallX(entry, vc, cam, snapMaxX, snapMinZ, snapMaxZ, worldMinY, worldMaxY,
                    timeSec, vScroll, snapExpanding == ExpandDir.EAST);
        });
    }

    private static void drawWallZ(
            PoseStack.Pose entry, VertexConsumer vc, Vec3 cam, double z, double xStart, double xEnd,
            double minY, double maxY, double timeSec, double vScroll, boolean expanding
    ) {
        double dist = Math.abs(cam.z - z);
        float alpha = computeAlpha(dist, expanding, timeSec);
        if (alpha <= 0.01f || xEnd <= xStart + 0.1) return;

        float r = expanding ? 0.96f : 0.22f;
        float g = expanding ? 0.80f : 0.68f;
        float b = expanding ? 0.47f : 1.0f;

        float x0 = (float) (xStart - cam.x);
        float x1 = (float) (xEnd - cam.x);
        float y0 = (float) (minY - cam.y);
        float y1 = (float) (maxY - cam.y);
        float zRel = (float) (z - cam.z);

        double uBase = Math.floor(xStart * 0.5) * 2.0;
        float u0 = (float) ((xStart - uBase) * 0.5 + vScroll);
        float u1 = (float) ((xEnd - uBase) * 0.5 + vScroll);
        float v0 = (float) (-minY * 0.5 + vScroll);
        float v1 = (float) (-maxY * 0.5 + vScroll);

        Matrix4f mat = entry.pose();
        emitVertex(vc, entry, mat, x0, y0, zRel, r, g, b, alpha, u0, v0, 0f, 0f, 1f);
        emitVertex(vc, entry, mat, x1, y0, zRel, r, g, b, alpha, u1, v0, 0f, 0f, 1f);
        emitVertex(vc, entry, mat, x1, y1, zRel, r, g, b, alpha, u1, v1, 0f, 0f, 1f);
        emitVertex(vc, entry, mat, x0, y1, zRel, r, g, b, alpha, u0, v1, 0f, 0f, 1f);
    }

    private static void drawWallX(
            PoseStack.Pose entry, VertexConsumer vc, Vec3 cam, double x, double zStart, double zEnd,
            double minY, double maxY, double timeSec, double vScroll, boolean expanding
    ) {
        double dist = Math.abs(cam.x - x);
        float alpha = computeAlpha(dist, expanding, timeSec);
        if (alpha <= 0.01f || zEnd <= zStart + 0.1) return;

        float r = expanding ? 0.96f : 0.22f;
        float g = expanding ? 0.80f : 0.68f;
        float b = expanding ? 0.47f : 1.0f;

        float xRel = (float) (x - cam.x);
        float z0 = (float) (zStart - cam.z);
        float z1 = (float) (zEnd - cam.z);
        float y0 = (float) (minY - cam.y);
        float y1 = (float) (maxY - cam.y);

        double uBase = Math.floor(zStart * 0.5) * 2.0;
        float u0 = (float) ((zStart - uBase) * 0.5 + vScroll);
        float u1 = (float) ((zEnd - uBase) * 0.5 + vScroll);
        float v0 = (float) (-minY * 0.5 + vScroll);
        float v1 = (float) (-maxY * 0.5 + vScroll);

        Matrix4f mat = entry.pose();
        emitVertex(vc, entry, mat, xRel, y0, z0, r, g, b, alpha, u0, v0, 1f, 0f, 0f);
        emitVertex(vc, entry, mat, xRel, y0, z1, r, g, b, alpha, u1, v0, 1f, 0f, 0f);
        emitVertex(vc, entry, mat, xRel, y1, z1, r, g, b, alpha, u1, v1, 1f, 0f, 0f);
        emitVertex(vc, entry, mat, xRel, y1, z0, r, g, b, alpha, u0, v1, 1f, 0f, 0f);
    }

    private static void emitVertex(
            VertexConsumer vc, PoseStack.Pose entry, Matrix4f mat,
            float x, float y, float z, float r, float g, float b, float a,
            float u, float v, float nx, float ny, float nz
    ) {
        vc.addVertex(mat, x, y, z)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightCoordsUtil.FULL_BRIGHT)
                .setNormal(entry, nx, ny, nz);
    }

    private static float computeAlpha(double dist, boolean expanding, double timeSec) {
        if (dist > MAX_VISIBLE_DIST) return 0.0f;
        float nearBoost = (float) Math.clamp(1.0 - dist / MAX_VISIBLE_DIST, 0.0, 1.0);
        float base = expanding ? 0.42f : 0.28f;
        float alpha = base + nearBoost * 0.36f;
        if (expanding) {
            alpha *= 0.72f + 0.28f * (float) Math.sin(timeSec * 4.5);
        }
        return Math.clamp(alpha, 0.0f, 0.85f);
    }

    private static double approachDouble(double current, double target, double speed, double dt) {
        if (Math.abs(target - current) <= 0.001) return target;
        double factor = 1.0 - Math.exp(-speed * dt);
        return current + (target - current) * factor;
    }
}
