package com.earthgps.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;

import java.util.UUID;

/**
 * Draws actual player skin faces (base layer + hat overlay) without colored outlines.
 */
public final class UiPlayerHeads {
    private UiPlayerHeads() {}

    public static void drawHead(GuiGraphicsExtractor g, UUID playerId, int x, int y, int size, int fallbackColor) {
        drawHead(g, playerId, x, y, size, fallbackColor, 1.0f);
    }

    public static void drawHead(GuiGraphicsExtractor g, UUID playerId, int x, int y, int size, int fallbackColor, float alpha) {
        float effAlpha = Math.clamp(alpha * UiTheme.renderOpacity(), 0.0f, 1.0f);
        if (size <= 0 || effAlpha <= 0.02f) return;
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener conn = mc.getConnection();
        PlayerInfo info = (conn != null && playerId != null) ? conn.getPlayerInfo(playerId) : null;
        if (info != null) {
            g.fill(x, y, x + size, y + size, UiAnim.scaleAlpha(UiTheme.bgWindow(), alpha));
            PlayerFaceExtractor.extractRenderState(g, info.getSkin(), x, y, size, UiAnim.scaleAlpha(0xFFFFFFFF, effAlpha));
            return;
        }
        int fallback = fallbackColor != 0 ? fallbackColor : UiTheme.accent();
        g.fill(x, y, x + size, y + size, UiAnim.scaleAlpha(UiColors.mix(UiTheme.bgWindow(), fallback, 0.55f), alpha));
        int inner = Math.max(2, size / 3);
        int ox = x + (size - inner) / 2;
        int oy = y + (size - inner) / 2;
        g.fill(ox, oy, ox + inner, oy + inner, UiAnim.scaleAlpha(UiTheme.textPrimary(), 0.7f * alpha));
    }

    public static String localPlayerName(String fallback) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.getGameProfile() != null) {
            String name = mc.player.getGameProfile().name();
            if (name != null && !name.isBlank()) return name;
        }
        return fallback;
    }

    public static UUID localPlayerId() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null ? mc.player.getUUID() : null;
    }
}
