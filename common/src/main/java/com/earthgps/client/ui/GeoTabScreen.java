package com.earthgps.client.ui;

import com.earthgps.game.MatchLobby;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Interactive cursor-unlocked wrapper around {@link ClientGeoTabOverlay} opened via Tab + Alt.
 */
public final class GeoTabScreen extends Screen {
    private final List<ClientGeoTabOverlay.HitZone> zones = new ArrayList<>();
    private int[] panelBounds;

    public GeoTabScreen() {
        super(Component.translatable("earthgps.solo.tab.title", 0));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (minecraft == null || minecraft.level == null || !MatchLobby.contains(minecraft.level)) {
            onClose();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        UiCursor.beginFrame();
        zones.clear();
        panelBounds = ClientGeoTabOverlay.renderInteractive(g, width, height, mouseX, mouseY, zones, this::onClose);
        UiCursor.applyFrame(g);
    }

    @Override
    public void removed() {
        UiCursor.reset();
        super.removed();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            for (ClientGeoTabOverlay.HitZone hz : zones) {
                if (hz.contains(event.x(), event.y())) {
                    hz.action().run();
                    return true;
                }
            }
            if (panelBounds != null) {
                boolean inside = event.x() >= panelBounds[0] && event.x() < panelBounds[0] + panelBounds[2]
                        && event.y() >= panelBounds[1] && event.y() < panelBounds[1] + panelBounds[3];
                if (!inside) {
                    onClose();
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE
                || (minecraft != null && minecraft.options.keyPlayerList.matches(event))) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }
}
