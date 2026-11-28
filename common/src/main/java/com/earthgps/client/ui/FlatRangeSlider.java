package com.earthgps.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public final class FlatRangeSlider extends AbstractWidget {
    private final int minValue;
    private final int maxValue;
    private final int step;
    private final IntFunction<String> formatter;
    private final IntConsumer onCommit;
    private IntConsumer onLiveChange;
    private boolean wheelEnabled = true;
    private boolean dimAtMin = false;
    private Component hoverNote;

    private int value;
    private boolean dragging = false;
    private float hoverProgress = 0.0f;
    private float displayedValue = Float.NaN;
    private long lastFrameNs = 0L;

    public FlatRangeSlider(
            int x,
            int y,
            int width,
            int height,
            Component label,
            int minValue,
            int maxValue,
            int step,
            int initialValue,
            IntFunction<String> formatter,
            IntConsumer onCommit
    ) {
        super(x, y, width, height, label);
        this.minValue = minValue;
        this.maxValue = Math.max(minValue + 1, maxValue);
        this.step = Math.max(1, step);
        this.value = snap(initialValue);
        this.formatter = formatter;
        this.onCommit = onCommit;
    }

    public FlatRangeSlider onLiveChange(IntConsumer onLiveChange) {
        this.onLiveChange = onLiveChange;
        return this;
    }

    public FlatRangeSlider wheelEnabled(boolean wheelEnabled) {
        this.wheelEnabled = wheelEnabled;
        return this;
    }

    public FlatRangeSlider dimAtMin(boolean dimAtMin) {
        this.dimAtMin = dimAtMin;
        return this;
    }

    public FlatRangeSlider hoverNote(Component hoverNote) {
        this.hoverNote = hoverNote;
        return this;
    }

    public Component hoverNote() {
        return hoverNote;
    }

    public void setValue(int value) {
        this.value = snap(value);
    }

    public boolean containsPoint(double mouseX, double mouseY) {
        return visible && mouseX >= getX() && mouseX < getX() + width && mouseY >= getY() && mouseY < getY() + height;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        if (dragging && !UiCursor.isLeftMouseDown()) {
            dragging = false;
            if (active && onCommit != null) {
                onCommit.accept(value);
            }
        }
        long now = System.nanoTime();
        float dt = UiAnim.deltaSeconds(now, lastFrameNs);
        lastFrameNs = now;
        boolean hovered = containsPoint(mouseX, mouseY) && isHovered();
        boolean kbFocus = isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard();
        if (active && (hovered || dragging)) {
            UiCursor.requestResizeEW();
        }
        hoverProgress = UiAnim.approach(hoverProgress, (active && (hovered || kbFocus || dragging)) ? 1.0f : 0.0f, 18.0f, dt);

        int bg = active ? UiTheme.bgInput() : UiTheme.bgButtonDisabled();
        int border = !active ? UiTheme.borderSubtle()
                : kbFocus ? UiTheme.accent()
                : UiAnim.lerpArgb(UiTheme.borderSubtle(), UiTheme.borderHover(), hoverProgress);
        UiDraw.cutPanel(g, getX(), getY(), width, height, bg, border);

        if (Float.isNaN(displayedValue) || dragging) displayedValue = value;
        else displayedValue = UiAnim.approach(displayedValue, value, 24, dt);
        float norm = (displayedValue - minValue) / (maxValue - minValue);
        int innerW = Math.max(2, width - 2);
        int fillW = Math.clamp(Math.round(norm * innerW), 0, innerW);

        int fillBg = active ? UiTheme.withAlpha(UiTheme.accent(), dragging ? 0x46 : 0x30)
                : UiTheme.withAlpha(UiTheme.textDim(), 0x1A);
        int edgeCol = !active ? UiTheme.textDim()
                : dragging ? UiTheme.textPrimary()
                : UiAnim.lerpArgb(UiTheme.accent(), UiTheme.textPrimary(), hoverProgress * 0.45f);
        UiDraw.cutFill(g, getX(), getY(), width, height, fillW, fillBg, fillW > 0 ? edgeCol : 0);

        if (active && width > 5) {
            g.fill(getX() + 2, getY() + 1, getX() + width - 2, getY() + 2, UiTheme.shadowInset());
        }

        Font font = Minecraft.getInstance().font;
        int textY = getY() + (height - font.lineHeight) / 2 + 1;
        boolean dimmed = dimAtMin && value <= minValue;
        int labelCol = (!active || dimmed) ? UiTheme.textDim()
                : UiAnim.lerpArgb(UiTheme.textMuted(), UiTheme.textPrimary(), hoverProgress);
        g.text(font, getMessage(), getX() + 8, textY, labelCol, false);

        String valText = formatter.apply(value);
        int valW = font.width(valText);
        int valCol = (!active || dimmed) ? UiTheme.textDim() : UiTheme.accent();
        g.text(font, valText, getX() + width - valW - 8, textY, valCol, false);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || event.button() != InputConstants.MOUSE_BUTTON_LEFT || !containsPoint(event.x(), event.y())) return false;
        dragging = true;
        setFocused(false);
        setValueFromMouse(event.x());
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (!active || !dragging || event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        setValueFromMouse(event.x());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragging = false;
            setFocused(false);
            if (active && onCommit != null) {
                onCommit.accept(value);
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!wheelEnabled || !active || !visible || scrollY == 0.0 || !containsPoint(mouseX, mouseY)) return false;
        int next = snap(value + (scrollY > 0 ? step : -step));
        if (next != value) {
            value = next;
            if (onLiveChange != null) {
                onLiveChange.accept(value);
            }
            if (onCommit != null) {
                onCommit.accept(value);
            }
        }
        return true;
    }

    private void setValueFromMouse(double mouseX) {
        double innerLeft = getX() + 4.0;
        double innerSpan = Math.max(1.0, width - 8.0);
        double norm = Math.clamp((mouseX - innerLeft) / innerSpan, 0.0, 1.0);
        int raw = (int) Math.round(minValue + norm * (maxValue - minValue));
        int next = snap(raw);
        if (next != this.value) {
            this.value = next;
            if (onLiveChange != null) {
                onLiveChange.accept(this.value);
            }
        }
    }

    private int snap(int raw) {
        int clamped = Math.clamp(raw, minValue, maxValue);
        int stepsFromMin = Math.round((float) (clamped - minValue) / step);
        return Math.clamp(minValue + stepsFromMin * step, minValue, maxValue);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!active || !isFocused()) return false;
        int next = switch (event.key()) {
            case InputConstants.KEY_LEFT, InputConstants.KEY_DOWN -> snap(value - step);
            case InputConstants.KEY_RIGHT, InputConstants.KEY_UP -> snap(value + step);
            case InputConstants.KEY_HOME -> minValue;
            case InputConstants.KEY_END -> maxValue;
            default -> value;
        };
        if (next == value) return false;
        value = next;
        if (onLiveChange != null) onLiveChange.accept(value);
        if (onCommit != null) onCommit.accept(value);
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput narration) {
        defaultButtonNarrationText(narration);
    }
}
