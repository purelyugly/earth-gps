package com.earthgps.client.ui;

import com.earthgps.client.ClientRulerState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.List;

public final class ClientRulerRenderer {
    private static final double PICK_RANGE = 192.0;
    private static final double CHEVRON_SPACING = 2.6;
    private static final double MAX_CHEVRON_DIST = 180.0;

    private ClientRulerRenderer() {}

    public static Vec3 pickTargetPoint(Minecraft mc) {
        if (mc.player == null) return Vec3.ZERO;
        HitResult hit = mc.player.pick(PICK_RANGE, 0.0f, false);
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos bp = bhr.getBlockPos();
            Direction dir = bhr.getDirection();
            double x = bp.getX() + 0.5 + dir.getStepX() * 0.52;
            double y = bp.getY() + 0.5 + dir.getStepY() * 0.52;
            double z = bp.getZ() + 0.5 + dir.getStepZ() * 0.52;
            return new Vec3(x, y, z);
        }
        return new Vec3(
                Math.floor(mc.player.getX()) + 0.5,
                Math.floor(mc.player.getY()) + 0.02,
                Math.floor(mc.player.getZ()) + 0.5
        );
    }

    public static void onDisconnect() {
        ClientRulerState.reset();
    }

    public static void renderLevel(PoseStack pose, SubmitNodeCollector collector, Vec3 cam) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.level.dimension() != Level.OVERWORLD) return;
        if (!ClientRulerState.isActive()) return;

        if (ClientRulerState.mode() == ClientRulerState.Mode.AIMING) {
            ClientRulerState.updateLivePoint(pickTargetPoint(mc));
        }

        List<Vec3> placed = ClientRulerState.placedPoints();
        List<Vec3> polyline = ClientRulerState.activePolyline();
        if (placed.isEmpty()) return;

        boolean locked = ClientRulerState.mode() == ClientRulerState.Mode.LOCKED;
        ClientLevel level = mc.level;
        double timeSec = (System.nanoTime() & 0x7FFFFFFFFFFFFFFFL) * 1.0e-9;

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        int accent = locked ? UiTheme.success() : UiTheme.accent();
        int baseR = (accent >> 16) & 0xFF;
        int baseG = (accent >> 8) & 0xFF;
        int baseB = accent & 0xFF;

        collector.submitCustomGeometry(pose, RenderTypes.debugQuads(), (entry, vc) -> {
            Matrix4f mat = entry.pose();
            BlockPos.MutableBlockPos scratch = new BlockPos.MutableBlockPos();

            double distAlong = 0.0;
            for (int i = 0; i < polyline.size() - 1; i++) {
                Vec3 a = polyline.get(i);
                Vec3 b = polyline.get(i + 1);
                boolean isLiveSeg = !locked && i == polyline.size() - 2;
                distAlong = renderSegment(level, scratch, vc, mat, cam, a, b, distAlong, timeSec,
                        baseR, baseG, baseB, isLiveSeg ? 0.62f : 1.0f);
            }

            float bob = (float) Math.sin(timeSec * 2.6) * 0.10f;
            for (int i = 0; i < placed.size(); i++) {
                Vec3 p = placed.get(i);
                boolean isEnd = i == 0 || i == placed.size() - 1;
                int mr = (locked && i == placed.size() - 1) ? 76 : baseR;
                int mg = (locked && i == placed.size() - 1) ? 209 : baseG;
                int mb = (locked && i == placed.size() - 1) ? 110 : baseB;
                float outer = isEnd ? 0.46f : 0.34f;
                float inner = isEnd ? 0.35f : 0.24f;
                ClientRouteRenderer.drawGroundFrame(vc, mat, (float) p.x, (float) p.y + 0.06f, (float) p.z,
                        outer, inner, mr, mg, mb, 195);
                if (isEnd) {
                    ClientRouteRenderer.drawDiamond(vc, mat, (float) p.x, (float) p.y + 1.15f + bob, (float) p.z,
                            0.18f, 0.30f, (float) (timeSec * 1.25), mr, mg, mb, 225);
                }
            }

            if (!locked) {
                Vec3 live = ClientRulerState.livePoint();
                if (live != null) {
                    ClientRouteRenderer.drawGroundFrame(vc, mat, (float) live.x, (float) live.y + 0.06f, (float) live.z,
                            0.38f, 0.28f, 245, 248, 252, 165);
                }
            }
        });

        pose.popPose();
    }

    private static double renderSegment(
            ClientLevel level, BlockPos.MutableBlockPos scratch, VertexConsumer vc, Matrix4f mat,
            Vec3 cam, Vec3 a, Vec3 b, double distStart, double timeSec,
            int baseR, int baseG, int baseB, float alphaScale
    ) {
        double dx = b.x - a.x;
        double dy = b.y - a.y;
        double dz = b.z - a.z;
        double horizLen = Math.hypot(dx, dz);
        double totalLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (totalLen < 0.08) return distStart;

        if (horizLen < 1.2) {
            // Purely vertical measurement (e.g., building/tower height): draw a subtle vertical guide beam.
            drawVerticalGuide(vc, mat, cam, a, b, baseR, baseG, baseB, Math.round(165 * alphaScale));
            return distStart + totalLen;
        }

        float fx = (float) (dx / horizLen);
        float fz = (float) (dz / horizLen);

        double groundA = ClientRouteRenderer.sampleRoadY(level, scratch, a.x, a.z);
        double groundB = ClientRouteRenderer.sampleRoadY(level, scratch, b.x, b.z);
        boolean hugGround = !Double.isNaN(groundA) && !Double.isNaN(groundB)
                && Math.abs(a.y - groundA) <= 2.5 && Math.abs(b.y - groundB) <= 2.5;

        double firstOffset = Math.max(0.9, CHEVRON_SPACING - (distStart % CHEVRON_SPACING));
        if (firstOffset > CHEVRON_SPACING) firstOffset = 0.9;

        for (double d = firstOffset; d <= horizLen - 0.5; d += CHEVRON_SPACING) {
            double t = d / horizLen;
            double cx = a.x + dx * t;
            double cz = a.z + dz * t;
            double dCam = Math.hypot(cx - cam.x, cz - cam.z);
            if (dCam > MAX_CHEVRON_DIST) continue;

            float farFade = (float) Math.clamp((MAX_CHEVRON_DIST - dCam) / 28.0, 0.0, 1.0);
            float wave = 0.5f + 0.5f * (float) Math.sin((distStart + d) * 0.38 - timeSec * 3.4);
            int r = Math.min(255, Math.round(baseR + (255 - baseR) * 0.55f * wave));
            int g = Math.min(255, Math.round(baseG + (255 - baseG) * 0.55f * wave));
            int bl = Math.min(255, Math.round(baseB + (255 - baseB) * 0.55f * wave));
            int alpha = Math.round((130 + 115 * wave) * farFade * alphaScale);
            if (alpha <= 12) continue;

            if (hugGround) {
                double y = ClientRouteRenderer.sampleRoadY(level, scratch, cx, cz);
                if (!Double.isNaN(y)) {
                    ClientRouteRenderer.drawSlopedChevron(level, scratch, vc, mat, cx, y, cz, fx, fz, r, g, bl, alpha);
                }
            } else {
                double y = a.y + dy * t;
                drawAirChevron(vc, mat, cx, y + 0.12, cz, fx, fz, r, g, bl, alpha);
            }
        }
        return distStart + horizLen;
    }

    private static void drawAirChevron(
            VertexConsumer vc, Matrix4f mat, double cx, double y, double cz,
            float fx, float fz, int r, int g, int b, int a
    ) {
        float rx = -fz;
        float rz = fx;
        float tipF = 0.44f, wingF = -0.22f, halfW = 0.62f, thick = 0.22f;
        float fy = (float) y;

        float tipX = (float) cx + fx * tipF, tipZ = (float) cz + fz * tipF;
        float innerTipX = (float) cx + fx * (tipF - thick), innerTipZ = (float) cz + fz * (tipF - thick);
        float lOutX = (float) cx + fx * wingF - rx * halfW, lOutZ = (float) cz + fz * wingF - rz * halfW;
        float lInX = (float) cx + fx * (wingF - thick) - rx * halfW, lInZ = (float) cz + fz * (wingF - thick) - rz * halfW;
        float rOutX = (float) cx + fx * wingF + rx * halfW, rOutZ = (float) cz + fz * wingF + rz * halfW;
        float rInX = (float) cx + fx * (wingF - thick) + rx * halfW, rInZ = (float) cz + fz * (wingF - thick) + rz * halfW;

        vc.addVertex(mat, lInX, fy, lInZ).setColor(r, g, b, a);
        vc.addVertex(mat, innerTipX, fy, innerTipZ).setColor(r, g, b, a);
        vc.addVertex(mat, tipX, fy, tipZ).setColor(r, g, b, a);
        vc.addVertex(mat, lOutX, fy, lOutZ).setColor(r, g, b, a);

        vc.addVertex(mat, innerTipX, fy, innerTipZ).setColor(r, g, b, a);
        vc.addVertex(mat, rInX, fy, rInZ).setColor(r, g, b, a);
        vc.addVertex(mat, rOutX, fy, rOutZ).setColor(r, g, b, a);
        vc.addVertex(mat, tipX, fy, tipZ).setColor(r, g, b, a);
    }

    private static void drawVerticalGuide(
            VertexConsumer vc, Matrix4f mat, Vec3 cam, Vec3 a, Vec3 b, int r, int g, int bl, int alpha
    ) {
        Vec3 dir = b.subtract(a);
        Vec3 mid = a.add(b).scale(0.5);
        Vec3 side = dir.cross(cam.subtract(mid));
        if (side.lengthSqr() < 1e-6) side = new Vec3(1.0, 0.0, 0.0);
        Vec3 off = side.normalize().scale(0.05);
        float ax = (float) a.x, ay = (float) a.y, az = (float) a.z;
        float bx = (float) b.x, by = (float) b.y, bz = (float) b.z;
        float ox = (float) off.x, oy = (float) off.y, oz = (float) off.z;
        vc.addVertex(mat, ax - ox, ay - oy, az - oz).setColor(r, g, bl, alpha);
        vc.addVertex(mat, ax + ox, ay + oy, az + oz).setColor(r, g, bl, alpha);
        vc.addVertex(mat, bx + ox, by + oy, bz + oz).setColor(r, g, bl, alpha);
        vc.addVertex(mat, bx - ox, by - oy, bz - oz).setColor(r, g, bl, alpha);
    }
}
