package com.earthgps.client.ui;

import com.earthgps.game.LobbyGlobe;
import com.earthgps.game.MatchLobby;
import com.earthgps.net.HubActionPayload;
import com.earthgps.platform.EarthGpsServices;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Renders 60 FPS theme-reactive 3D holographic orbital rings around the lobby's Voxel Earth
 * and a soft interactive halo around the central Cartography Table pedestal.
 */
public final class ClientLobbyRenderer {
    private static final float AXIAL_TILT_RAD = (float) Math.toRadians(23.4);
    private static final float SATELLITE_TILT_RAD = (float) Math.toRadians(-52.0);
    private static final int RING_SEGMENTS = 48;

    private ClientLobbyRenderer() {}

    private static boolean hasLobby(net.minecraft.world.level.Level level) {
        return MatchLobby.contains(level) || MatchLobby.hasExploreLobby(level);
    }

    public static boolean isLookingAtLobbyTable(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null || !hasLobby(mc.level)) {
            return false;
        }
        HitResult hit = mc.hitResult;
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            return MatchLobby.isLobbyTable(bhr.getBlockPos());
        }
        return false;
    }

    public static void openFromLobbyTable() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || !hasLobby(mc.level)) return;
        if (mc.gui.screen() != null) return;
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
        if (MatchLobby.isUndecided(mc.level)) {
            WorldModeSelectScreen.open(mc);
        } else if (MatchLobby.contains(mc.level)) {
            SoloRoundScreen.open(mc);
        } else {
            EarthGpsServices.network().sendToServerIfSupported(HubActionPayload.simple(HubActionPayload.Action.OPEN_HUB));
        }
    }

    public static void renderLevel(PoseStack pose, SubmitNodeCollector collector, Vec3 cam) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !hasLobby(mc.level)) return;

        double dx = mc.player.getX() - LobbyGlobe.CENTER_X;
        double dz = mc.player.getZ() - LobbyGlobe.CENTER_Z;
        double distSq = dx * dx + dz * dz;
        if (distSq > 48.0 * 48.0) return;

        double timeSec = (System.nanoTime() & 0x7FFFFFFFFFFFFFFFL) * 1.0e-9;
        float bob = (float) Math.sin(timeSec * 1.15) * 0.06f;

        int accent = UiTheme.accent();
        int ar = (accent >> 16) & 0xFF;
        int ag = (accent >> 8) & 0xFF;
        int ab = accent & 0xFF;

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        collector.submitCustomGeometry(pose, RenderTypes.debugQuads(), (entry, vc) -> {
            Matrix4f mat = entry.pose();
            float cx = (float) LobbyGlobe.CENTER_X;
            float cy = (float) LobbyGlobe.CENTER_Y + bob;
            float cz = (float) LobbyGlobe.CENTER_Z;

            // 1. Primary equatorial holographic ring matching Earth's 23.4° axial tilt
            Quaternionf eqRot = new Quaternionf()
                    .rotateZ(AXIAL_TILT_RAD)
                    .rotateY((float) (timeSec * 0.22));
            drawRing(vc, mat, cx, cy, cz, 1.24f, 0.024f, eqRot, ar, ag, ab, 190, true);

            // 2. Inclined polar satellite orbit + glowing gold orbiting diamond
            Quaternionf satRot = new Quaternionf()
                    .rotateY((float) (timeSec * 0.14))
                    .rotateZ(SATELLITE_TILT_RAD);
            drawRing(vc, mat, cx, cy, cz, 1.46f, 0.015f, satRot, ar, ag, ab, 88, false);

            float satAngle = (float) (timeSec * 1.05);
            Vector3f satPos = new Vector3f(
                    (float) Math.cos(satAngle) * 1.46f,
                    0.0f,
                    (float) Math.sin(satAngle) * 1.46f
            );
            satRot.transform(satPos);
            ClientRouteRenderer.drawDiamond(vc, mat,
                    cx + satPos.x, cy + satPos.y, cz + satPos.z,
                    0.065f, 0.095f, (float) (timeSec * 2.4),
                    244, 204, 119, 235);
        });

        pose.popPose();
    }

    private static void drawRing(
            VertexConsumer vc, Matrix4f mat,
            float cx, float cy, float cz,
            float radius, float halfWidth, Quaternionf rot,
            int r, int g, int b, int a, boolean withCardinalTicks
    ) {
        float rIn = radius - halfWidth;
        float rOut = radius + halfWidth;
        Vector3f p0In = new Vector3f();
        Vector3f p0Out = new Vector3f();
        Vector3f p1In = new Vector3f();
        Vector3f p1Out = new Vector3f();

        for (int i = 0; i < RING_SEGMENTS; i++) {
            float a0 = (float) (i * (Math.PI * 2.0 / RING_SEGMENTS));
            float a1 = (float) ((i + 1) * (Math.PI * 2.0 / RING_SEGMENTS));
            float c0 = (float) Math.cos(a0);
            float s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1);
            float s1 = (float) Math.sin(a1);

            p0In.set(c0 * rIn, 0.0f, s0 * rIn);
            p0Out.set(c0 * rOut, 0.0f, s0 * rOut);
            p1In.set(c1 * rIn, 0.0f, s1 * rIn);
            p1Out.set(c1 * rOut, 0.0f, s1 * rOut);
            rot.transform(p0In);
            rot.transform(p0Out);
            rot.transform(p1In);
            rot.transform(p1Out);

            doubleSidedQuad(vc, mat,
                    cx + p0In.x, cy + p0In.y, cz + p0In.z,
                    cx + p0Out.x, cy + p0Out.y, cz + p0Out.z,
                    cx + p1Out.x, cy + p1Out.y, cz + p1Out.z,
                    cx + p1In.x, cy + p1In.y, cz + p1In.z,
                    r, g, b, a);

            // 4 crisp cardinal tick notches along the main equatorial ring
            if (withCardinalTicks && i % (RING_SEGMENTS / 4) == 0) {
                float tickOut = rOut + 0.11f;
                float angHalf = 0.025f;
                float tc0 = (float) Math.cos(a0 - angHalf);
                float ts0 = (float) Math.sin(a0 - angHalf);
                float tc1 = (float) Math.cos(a0 + angHalf);
                float ts1 = (float) Math.sin(a0 + angHalf);

                p0In.set(tc0 * rOut, 0.0f, ts0 * rOut);
                p0Out.set(tc0 * tickOut, 0.0f, ts0 * tickOut);
                p1Out.set(tc1 * tickOut, 0.0f, ts1 * tickOut);
                p1In.set(tc1 * rOut, 0.0f, ts1 * rOut);
                rot.transform(p0In);
                rot.transform(p0Out);
                rot.transform(p1Out);
                rot.transform(p1In);

                doubleSidedQuad(vc, mat,
                        cx + p0In.x, cy + p0In.y, cz + p0In.z,
                        cx + p0Out.x, cy + p0Out.y, cz + p0Out.z,
                        cx + p1Out.x, cy + p1Out.y, cz + p1Out.z,
                        cx + p1In.x, cy + p1In.y, cz + p1In.z,
                        244, 204, 119, Math.min(255, a + 40));
            }
        }
    }

    private static void doubleSidedQuad(
            VertexConsumer vc, Matrix4f mat,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float x4, float y4, float z4,
            int r, int g, int b, int a
    ) {
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, a);
        vc.addVertex(mat, x4, y4, z4).setColor(r, g, b, a);

        vc.addVertex(mat, x4, y4, z4).setColor(r, g, b, a);
        vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a);
    }
}
