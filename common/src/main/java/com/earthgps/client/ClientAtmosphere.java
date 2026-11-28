package com.earthgps.client;

import com.earthgps.game.MatchLobby;
import com.earthgps.geo.ClimateAtmosphere;
import com.earthgps.net.AtmosphereSyncPayload;
import com.earthgps.client.ui.SoloRoundScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;

/**
 * Client-side atmospheric tinting (sky + horizon fog) and latitude-based celestial tilt.
 */
public final class ClientAtmosphere {
    private static Level boundLevel;
    private static boolean active;
    private static float celestialTiltDeg;
    private static ClimateAtmosphere.Profile profile = ClimateAtmosphere.Profile.NONE;

    private ClientAtmosphere() {}

    public static void updateLevel(Level level) {
        if (boundLevel != level) {
            boundLevel = level;
            clear();
        }
    }

    public static void receive(AtmosphereSyncPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        boundLevel = mc.level;
        if (payload == null || !payload.active()) {
            clear();
            return;
        }
        active = true;
        celestialTiltDeg = payload.celestialTiltDeg();
        profile = ClimateAtmosphere.byOrdinal(payload.profileOrdinal());
    }

    public static void clear() {
        active = false;
        celestialTiltDeg = 0.0f;
        profile = ClimateAtmosphere.Profile.NONE;
    }

    public static float celestialTiltDegrees() {
        Minecraft mc = Minecraft.getInstance();
        if (!isEnabledInWorld(mc)) return 0.0f;
        return celestialTiltDeg;
    }

    public static ClimateAtmosphere.Profile activeProfile() {
        Minecraft mc = Minecraft.getInstance();
        if (!isEnabledInWorld(mc)) return ClimateAtmosphere.Profile.NONE;
        return profile;
    }

    public static void applySkyTint(SkyRenderState state, ClientLevel level) {
        if (state == null || level == null || level.dimension() != Level.OVERWORLD) return;
        ClimateAtmosphere.Profile p = activeProfile();
        if (p == ClimateAtmosphere.Profile.NONE || state.skyColor == null) return;
        Vector3fc cur = state.skyColor;
        float r = cur.x();
        float g = cur.y();
        float b = cur.z();
        float lum = Math.clamp((r * 0.30f + g * 0.59f + b * 0.11f) * 1.45f, 0.0f, 1.0f);
        float w = p.skyBlend() * lum;
        if (w <= 0.005f) return;
        float tr = ((p.skyRgb() >> 16) & 0xFF) / 255.0f;
        float tg = ((p.skyRgb() >> 8) & 0xFF) / 255.0f;
        float tb = (p.skyRgb() & 0xFF) / 255.0f;
        state.skyColor = new Vector3f(
                r + (tr - r) * w,
                g + (tg - g) * w,
                b + (tb - b) * w
        );
    }

    public static void applyFogColor(Vector4f fogColor, ClientLevel level) {
        if (fogColor == null || level == null || level.dimension() != Level.OVERWORLD) return;
        ClimateAtmosphere.Profile p = activeProfile();
        if (p == ClimateAtmosphere.Profile.NONE) return;
        float r = fogColor.x();
        float g = fogColor.y();
        float b = fogColor.z();
        float lum = Math.clamp((r * 0.30f + g * 0.59f + b * 0.11f) * 1.45f, 0.0f, 1.0f);
        float w = p.fogBlend() * lum;
        if (w <= 0.005f) return;
        float tr = ((p.fogRgb() >> 16) & 0xFF) / 255.0f;
        float tg = ((p.fogRgb() >> 8) & 0xFF) / 255.0f;
        float tb = (p.fogRgb() & 0xFF) / 255.0f;
        fogColor.x = r + (tr - r) * w;
        fogColor.y = g + (tg - g) * w;
        fogColor.z = b + (tb - b) * w;
    }

    public static void applyFogDistance(FogData fog, ClientLevel level) {
        if (fog == null || level == null || level.dimension() != Level.OVERWORLD) return;
        if (SoloRoundScreen.isDenseFogActive()) return;
        ClimateAtmosphere.Profile p = activeProfile();
        if (p == ClimateAtmosphere.Profile.NONE || p.hazeFactor() >= 0.99f) return;
        float targetEnd = Math.max(72.0f, fog.renderDistanceEnd * p.hazeFactor());
        fog.environmentalEnd = Math.min(fog.environmentalEnd, targetEnd);
        fog.environmentalStart = Math.min(fog.environmentalStart, targetEnd * 0.35f);
    }

    private static boolean isEnabledInWorld(Minecraft mc) {
        if (!active || mc.level == null || mc.level.dimension() != Level.OVERWORLD) return false;
        if (MatchLobby.contains(mc.level)) {
            return SoloRoundScreen.isExploring() || SoloRoundScreen.isInspecting();
        }
        return true;
    }
}
