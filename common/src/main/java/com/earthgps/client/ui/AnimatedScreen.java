package com.earthgps.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

abstract class AnimatedScreen extends Screen {
    private final UiWindowMotion motion = new UiWindowMotion(System.nanoTime());

    protected AnimatedScreen(Component title) {
        super(title);
    }

    @Override
    public final void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        float visibility = motion.visibility(System.nanoTime());
        renderUnderlay(g, partialTick, visibility);
        if (visibility < 0.02f) {
            UiCursor.reset();
            return;
        }
        UiCursor.beginFrame();
        float previousOpacity = UiTheme.renderOpacity();
        UiTheme.setRenderOpacity(previousOpacity * visibility);
        try {
            renderContent(g, mouseX, mouseY, partialTick);
        } finally {
            UiTheme.setRenderOpacity(previousOpacity);
            if (isClosing()) {
                UiCursor.reset();
            } else {
                UiCursor.applyFrame(g);
            }
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {}

    protected void renderUnderlay(GuiGraphicsExtractor g, float partialTick, float visibility) {
        UiBlur.renderMenuBlur(g, visibility);
    }

    protected void renderContent(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    @Override
    public final void onClose() {
        UiCursor.reset();
        motion.close(System.nanoTime());
    }

    @Override
    public void removed() {
        super.removed();
        UiCursor.reset();
    }

    protected void finishClose() {
        super.onClose();
    }

    protected final boolean isClosing() {
        return motion.closing();
    }

    @Override
    public void tick() {
        super.tick();
        if (motion.finished(System.nanoTime())) finishClose();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return isClosing() || super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return isClosing() || super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return isClosing() || super.charTyped(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        return isClosing() || super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return isClosing() || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return isClosing() || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }
}
