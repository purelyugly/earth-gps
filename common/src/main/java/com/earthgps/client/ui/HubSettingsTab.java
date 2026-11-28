package com.earthgps.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

final class HubSettingsTab extends InterfaceSettings implements HubTab {
    @Override
    public void init(Host host, int x, int y, int w, int h) {
        init(x, y, w, h);
    }

    @Override
    public void render(Host host, GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float dt) {
        render(host.font(), g, x, y, w, h, mouseX, mouseY, dt);
    }

    @Override
    public boolean mouseClicked(Host host, double x, double y, int button) {
        return mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(Host host, double x, double y, int button, double dx, double dy) {
        return mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(Host host, double x, double y, int button) {
        return mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(Host host, double x, double y, double scroll) {
        return mouseScrolled(x, y, scroll);
    }

    @Override
    public boolean keyPressed(Host host, int keyCode, int scanCode, int modifiers) {
        return keyPressed(keyCode, scanCode, modifiers);
    }
}
