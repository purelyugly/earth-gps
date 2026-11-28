package com.earthgps.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

public final class FlatTextField extends EditBox {
    private int boxX;
    private int boxY;
    private final int innerOffsetX;
    private final int innerOffsetY;
    private final int boxW;
    private final int boxH;
    private final UiTheme.ICON leadingIcon;
    private final Component placeholder;
    private float focusProgress = 0.0f;
    private long lastFrameNs = 0L;

    public FlatTextField(
            Font font,
            int x,
            int y,
            int width,
            int height,
            UiTheme.ICON leadingIcon,
            Component placeholder
    ) {
        super(font, x + (leadingIcon != null ? 22 : 6), y + (height - font.lineHeight) / 2 + 1,
                width - (leadingIcon != null ? 28 : 12), font.lineHeight + 2, Component.empty());
        this.boxX = x;
        this.boxY = y;
        this.innerOffsetX = leadingIcon != null ? 22 : 6;
        this.innerOffsetY = (height - font.lineHeight) / 2 + 1;
        this.boxW = width;
        this.boxH = height;
        this.leadingIcon = leadingIcon;
        this.placeholder = placeholder;
        setBordered(false);
        setMaxLength(120);
        setTextColor(UiTheme.textPrimary());
        setTextColorUneditable(UiTheme.textDim());
    }

    @Override
    public void setX(int x) {
        this.boxX = x;
        super.setX(x + innerOffsetX);
    }

    @Override
    public void setY(int y) {
        this.boxY = y;
        super.setY(y + innerOffsetY);
    }

    @Override
    public boolean isMouseOver(double mouseX, double mouseY) {
        return visible && mouseX >= boxX && mouseX < boxX + boxW && mouseY >= boxY && mouseY < boxY + boxH;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isMouseOver(event.x(), event.y())) {
            setFocused(true);
            super.mouseClicked(event, doubleClick);
            return true;
        }
        setFocused(false);
        return false;
    }

    @Override
    public void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        if (visible && active && isMouseOver(mouseX, mouseY)) {
            UiCursor.requestText();
        }
        long now = System.nanoTime();
        float dt = UiAnim.deltaSeconds(now, lastFrameNs);
        lastFrameNs = now;
        focusProgress = UiAnim.approach(focusProgress, isFocused() ? 1.0f : 0.0f, 16.0f, dt);

        int border = UiAnim.lerpArgb(UiTheme.borderSubtle(), UiTheme.accent(), focusProgress);
        UiDraw.cutPanel(g, boxX, boxY, boxW, boxH, UiTheme.bgInput(), border);
        if (boxW > 5) {
            g.fill(boxX + 2, boxY + 1, boxX + boxW - 2, boxY + 2, UiTheme.shadowInset());
        }

        if (leadingIcon != null) {
            int iconColor = UiAnim.lerpArgb(UiTheme.textDim(), UiTheme.accent(), focusProgress);
            UiDraw.icon(g, leadingIcon, boxX + 6, boxY + (boxH - 12) / 2, 12, iconColor);
        }

        setTextColor(UiTheme.textPrimary());
        setTextColorUneditable(UiTheme.textDim());
        super.extractWidgetRenderState(g, mouseX, mouseY, partialTick);

        if (getValue().isEmpty() && placeholder != null && !isFocused()) {
            g.text(net.minecraft.client.Minecraft.getInstance().font,
                    placeholder, getX(), getY(), UiTheme.textDim(), false);
        }
    }
}
