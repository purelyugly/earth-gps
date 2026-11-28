package com.earthgps.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.function.IntSupplier;

public final class FlatButton extends AbstractButton {
    private final Runnable onPress;
    private UiTheme.ICON icon;
    private int iconSize = 12;
    private IntSupplier accentColor = () -> 0;
    private boolean selected = false;
    private boolean primary = false;
    private boolean alignLeft = false;
    private boolean showAccentBar = true;
    private boolean toggleControl = false;
    private boolean toggleState = false;
    private boolean quiet = false;
    private boolean burgerGlyph = false;
    private boolean mouseHeld = false;
    private Component rightBadge;
    private IntSupplier rightBadgeColor = UiTheme::textMuted;
    private Component hoverNote;
    private float progress = -1.0f;

    private UiButtonMotion motion = new UiButtonMotion();

    public FlatButton(int x, int y, int width, int height, Component label, Runnable onPress) {
        super(x, y, width, height, label);
        this.onPress = onPress;
    }

    public FlatButton icon(UiTheme.ICON icon, int size) {
        this.icon = icon;
        this.iconSize = size;
        return this;
    }

    public FlatButton accent(int color) {
        return accent(() -> color);
    }

    public FlatButton accent(IntSupplier color) {
        this.accentColor = color;
        return this;
    }

    FlatButton motion(UiButtonMotion motion) {
        this.motion = motion;
        return this;
    }

    public FlatButton quiet(boolean quiet) {
        this.quiet = quiet;
        return this;
    }

    public FlatButton burgerGlyph(boolean burgerGlyph) {
        this.burgerGlyph = burgerGlyph;
        return this;
    }

    public FlatButton selected(boolean selected) {
        this.selected = selected;
        return this;
    }

    public FlatButton primary(boolean primary) {
        this.primary = primary;
        return this;
    }

    public FlatButton alignLeft(boolean alignLeft) {
        this.alignLeft = alignLeft;
        return this;
    }

    public FlatButton showAccentBar(boolean show) {
        this.showAccentBar = show;
        return this;
    }

    public FlatButton toggle(boolean state, IntSupplier onColor) {
        this.toggleControl = true;
        this.toggleState = state;
        this.accentColor = onColor;
        return this;
    }

    public FlatButton rightBadge(Component badge, IntSupplier color) {
        this.rightBadge = badge;
        this.rightBadgeColor = color;
        return this;
    }

    public FlatButton hoverNote(Component note) {
        this.hoverNote = note;
        return this;
    }

    public FlatButton progress(float progress) {
        this.progress = progress;
        return this;
    }

    public Component hoverNote() {
        return hoverNote;
    }

    public boolean containsPoint(double mouseX, double mouseY) {
        return visible && mouseX >= getX() && mouseX < getX() + width && mouseY >= getY() && mouseY < getY() + height;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || event.button() != InputConstants.MOUSE_BUTTON_LEFT || !containsPoint(event.x(), event.y())) return false;
        this.mouseHeld = true;
        boolean handled = super.mouseClicked(event, doubleClick);
        this.setFocused(false);
        return handled;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            this.mouseHeld = false;
        }
        return super.mouseReleased(event);
    }

    @Override
    public void onPress(InputWithModifiers modifiers) {
        if (active && onPress != null) {
            motion.press();
            onPress.run();
        }
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        if (mouseHeld && !UiCursor.isLeftMouseDown()) {
            mouseHeld = false;
        }
        boolean hovered = containsPoint(mouseX, mouseY) && isHovered();
        if (active && hovered) {
            UiCursor.requestPointer();
        }
        boolean kbFocus = isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard();
        boolean pressed = active && mouseHeld && hovered;
        motion.update(System.nanoTime(), active && (hovered || kbFocus), selected, toggleState, pressed);
        int accentColor = this.accentColor.getAsInt();
        int fg = active ? UiAnim.lerpArgb(UiTheme.textMuted(), UiTheme.textPrimary(),
                Math.max(primary ? 0.75f : motion.hover(), Math.max(motion.selection(), motion.pressAmount() * 0.5f)))
                : UiTheme.textDim();
        UiButtonPainter.background(g, getX(), getY(), width, height, quiet, active, kbFocus, primary,
                primary && accentColor == 0 ? UiTheme.accent() : accentColor, motion);
        if (selected && showAccentBar && accentColor != 0 && !primary && !quiet) {
            g.fill(getX() + 1, getY() + 2, getX() + 2, getY() + height - 2, accentColor);
        }
        if (progress >= 0.0f || progress <= -1.5f) {
            int barCol = accentColor != 0 ? accentColor : UiTheme.accent();
            UiDraw.progressOverlay(g, getX(), getY(), width, height, barCol, UiTheme.renderOpacity(), progress);
        }
        renderContents(g, fg, accentColor);
    }

    private void renderContents(GuiGraphicsExtractor g, int fg, int accentColor) {
        Font font = Minecraft.getInstance().font;
        String text = getMessage().getString();
        boolean hasText = !text.isEmpty();

        int iconTint = !active ? UiTheme.textDim()
                : UiAnim.lerpArgb(UiTheme.textMuted(), UiTheme.textPrimary(),
                Math.max(motion.hover(), motion.pressAmount() * 0.6f));
        if (active && accentColor != 0) {
            iconTint = UiAnim.lerpArgb(iconTint, accentColor, primary ? 1 : motion.selection());
        }

        int textY = getY() + (height - font.lineHeight) / 2 + 1;

        if (burgerGlyph) {
            int ix = getX() + (width - iconSize) / 2;
            int iy = getY() + (height - iconSize) / 2;
            UiDraw.burgerIcon(g, ix, iy, iconSize, iconTint);
            return;
        }

        if (icon != null && !hasText) {
            int ix = getX() + (width - iconSize) / 2;
            int iy = getY() + (height - iconSize) / 2;
            UiDraw.icon(g, icon, ix, iy, iconSize, iconTint);
            return;
        }

        if (alignLeft) {
            int padX = quiet ? 4 : 8;
            int iconGap = quiet ? 4 : 5;
            int rightPad = quiet ? 3 : 5;
            int curX = getX() + padX;
            if (icon != null) {
                int iy = getY() + (height - iconSize) / 2;
                UiDraw.icon(g, icon, curX, iy, iconSize, iconTint);
                curX += iconSize + iconGap;
            }
            int toggleX = getX() + width - 20 - rightPad;
            int badgeW = rightBadge != null ? font.width(rightBadge) : 0;
            int badgeX = getX() + width - badgeW - (quiet ? 4 : 7);
            int maxTextX = toggleControl ? toggleX - 4 : (rightBadge != null ? badgeX - 4 : getX() + width - padX);
            int maxTextW = maxTextX - curX;
            if (hasText && maxTextW > 0) {
                if (font.width(getMessage()) <= maxTextW) {
                    g.text(font, getMessage(), curX, textY, fg, UiDraw.menuTextShadow());
                } else {
                    String ell = "…";
                    int avail = Math.max(0, maxTextW - font.width(ell));
                    String trimmed = font.plainSubstrByWidth(text, avail) + ell;
                    g.text(font, trimmed, curX, textY, fg, UiDraw.menuTextShadow());
                }
            }
            if (toggleControl) {
                UiButtonPainter.toggle(g, toggleX, getY() + (height - 12) / 2, accentColor, motion);
            } else if (rightBadge != null) {
                g.text(font, rightBadge, badgeX, textY, rightBadgeColor.getAsInt(), UiDraw.menuTextShadow());
            }
            return;
        }

        if (icon != null) {
            int textW = font.width(getMessage());
            int gap = 4;
            int totalW = iconSize + gap + textW;
            int startX = getX() + Math.max(4, (width - totalW) / 2);
            int iy = getY() + (height - iconSize) / 2;
            UiDraw.icon(g, icon, startX, iy, iconSize, iconTint);
            g.text(font, getMessage(), startX + iconSize + gap, textY, fg, UiDraw.menuTextShadow());
        } else if (hasText) {
            int textW = font.width(getMessage());
            int startX = getX() + (width - textW) / 2;
            g.text(font, getMessage(), startX, textY, fg, UiDraw.menuTextShadow());
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput narration) {
        defaultButtonNarrationText(narration);
    }
}
