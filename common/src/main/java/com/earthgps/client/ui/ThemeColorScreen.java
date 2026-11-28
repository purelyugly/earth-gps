package com.earthgps.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

final class ThemeColorScreen extends AnimatedScreen {
    private static final int SV_TEX_W = 96;
    private static final int SV_TEX_H = 64;
    private static final int HUE_TEX_H = 96;

    private final UiMotionStore buttonMotion = new UiMotionStore();
    private final Screen parent;
    private final UiColorSetting setting;
    private final int savedAccent = ClientUiConfig.accentColor();
    private final int savedTone = ClientUiConfig.toneColor();
    private float[] hsv;
    private FlatTextField hexField;
    private FlatButton applyButton;
    private String hexInput;
    private boolean syncingHex;
    private boolean validHex = true;
    private boolean applied;
    private boolean draggingSv;
    private boolean draggingHue;

    private int x, y, w, h;
    private int svX, svY, svW, svH;
    private int hueX, hueY, hueW, hueH;
    private int presetX, presetY, presetCellW, presetCellH;

    private Identifier svTexId;
    private DynamicTexture svTexture;
    private float cachedSvHue = -1.0f;
    private Identifier hueTexId;

    ThemeColorScreen(Screen parent, UiColorSetting setting) {
        super(Component.translatable(setting.titleKey));
        this.parent = parent;
        this.setting = setting;
        hsv = UiColors.toHsv(setting.current());
        hexInput = UiColors.hex(setting.current());
    }

    @Override
    protected void init() {
        w = Math.min(308, width - 12);
        h = Math.min(198, height - 12);
        x = (width - w) / 2;
        y = (height - h) / 2;
        int innerW = w - 24;

        svX = x + 12;
        svY = y + 28;
        svH = 96;
        hueW = 16;
        int presetsBlockW = 54;
        svW = Math.max(96, innerW - hueW - presetsBlockW - 16);
        hueX = svX + svW + 8;
        hueY = svY;
        hueH = svH;
        presetX = hueX + hueW + 8;
        presetY = svY;
        presetCellW = (presetsBlockW - 4) / 2;
        presetCellH = (svH - 12) / 4;

        int hexRowY = svY + svH + 10;
        hexField = addRenderableWidget(new FlatTextField(font, x + 56, hexRowY, 78, 20,
                null, Component.literal("RRGGBB")));
        hexField.setMaxLength(7);
        hexField.setValue(hexInput);
        hexField.setResponder(this::editHex);

        int buttonW = (innerW - 8) / 3;
        int buttonY = y + h - 28;
        addButton(new FlatButton(x + 12, buttonY, buttonW, 20,
                label("reset"), () -> choose(setting.defaultColor)));
        addButton(new FlatButton(x + 16 + buttonW, buttonY, buttonW, 20,
                label("cancel"), this::onClose));
        applyButton = addButton(new FlatButton(x + 20 + buttonW * 2, buttonY, buttonW, 20,
                label("apply"), () -> {
                    ClientUiConfig.setColors(ClientUiConfig.accentColor(), ClientUiConfig.toneColor());
                    applied = true;
                    onClose();
                }).accent(UiTheme::accent).primary(true));
        applyButton.active = validHex;
    }

    private FlatButton addButton(FlatButton button) {
        button.motion(buttonMotion.button((button.getX() - x) + ":" + (button.getY() - y)));
        return addRenderableWidget(button);
    }

    private void choose(int color) {
        setting.preview(color);
        hsv = UiColors.toHsv(color);
        validHex = true;
        hexInput = UiColors.hex(color);
        if (hexField != null) {
            syncingHex = true;
            hexField.setValue(hexInput);
            syncingHex = false;
        }
        if (applyButton != null) {
            applyButton.active = true;
        }
    }

    private void applyHsv() {
        int color = UiColors.hsv(hsv[0], hsv[1], hsv[2]);
        setting.preview(color);
        hexInput = UiColors.hex(color);
        if (hexField != null) {
            syncingHex = true;
            hexField.setValue(hexInput);
            syncingHex = false;
        }
        validHex = true;
        if (applyButton != null) {
            applyButton.active = true;
        }
    }

    private void editHex(String value) {
        hexInput = value;
        if (syncingHex) return;
        try {
            int color = UiColors.parse(value);
            setting.preview(color);
            hsv = UiColors.toHsv(color);
            validHex = true;
        } catch (IllegalArgumentException exception) {
            validHex = false;
        }
        if (applyButton != null) {
            applyButton.active = validHex;
        }
    }

    private void updateSvFromMouse(double mouseX, double mouseY) {
        float s = (float) Math.clamp((mouseX - (svX + 1)) / Math.max(1.0, svW - 2), 0.0, 1.0);
        float v = 1.0f - (float) Math.clamp((mouseY - (svY + 1)) / Math.max(1.0, svH - 2), 0.0, 1.0);
        hsv[1] = s;
        hsv[2] = v;
        applyHsv();
    }

    private void updateHueFromMouse(double mouseY) {
        float t = (float) Math.clamp((mouseY - (hueY + 1)) / Math.max(1.0, hueH - 2), 0.0, 1.0);
        hsv[0] = t * 360.0f;
        applyHsv();
    }

    private static Component label(String key) {
        return Component.translatable("earthgps.settings.color." + key);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {}

    @Override
    protected void renderUnderlay(GuiGraphicsExtractor g, float partialTick, float visibility) {
        parent.extractRenderState(g, -1000, -1000, partialTick);
        g.nextStratum();
        g.fill(0, 0, width, height, UiAnim.scaleAlpha(0x58000000, visibility));
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        if ((draggingSv || draggingHue) && !UiCursor.isLeftMouseDown()) {
            draggingSv = false;
            draggingHue = false;
        }
        ensureTextures();

        UiDraw.cutPanel(g, x, y, w, h, UiTheme.withAlpha(UiTheme.bgWindow(), 0xF4), UiTheme.borderOuter());
        g.text(font, title, x + 12, y + 10, UiTheme.textPrimary(), false);

        float op = UiTheme.renderOpacity();
        int curColor = setting.current();

        renderSvField(g, mouseX, mouseY, op);
        renderHueBar(g, mouseX, mouseY, op);
        renderPresets(g, mouseX, mouseY, op, curColor);

        int hexRowY = svY + svH + 10;
        UiDraw.cutPanel(g, x + 12, hexRowY, 30, 20, UiAnim.scaleAlpha(curColor, op), UiTheme.borderOuter());
        g.text(font, "#", x + 47, hexRowY + 6, UiTheme.textMuted(), false);

        String hsvText = Math.round(hsv[0]) + "° · " + Math.round(hsv[1] * 100) + "% · " + Math.round(hsv[2] * 100) + "%";
        g.text(font, hsvText, x + w - 12 - font.width(hsvText), hexRowY + 6, UiTheme.textDim(), false);

        super.renderContent(g, mouseX, mouseY, partialTick);
        if (!validHex) {
            UiDraw.cutPanel(g, x + 56, hexRowY, 78, 20, 0, UiTheme.danger());
        }
        if (!isClosing() && !validHex) {
            g.setTooltipForNextFrame(font, label("invalid_hex"), mouseX, mouseY);
        }
    }

    private void renderSvField(GuiGraphicsExtractor g, int mouseX, int mouseY, float op) {
        boolean hov = !isClosing() && inside(mouseX, mouseY, svX, svY, svW, svH);
        if (hov || draggingSv) {
            UiCursor.requestPointer();
        }
        g.blit(RenderPipelines.GUI_TEXTURED, svTexId, svX + 1, svY + 1, 0.0f, 0.0f,
                svW - 2, svH - 2, SV_TEX_W, SV_TEX_H, SV_TEX_W, SV_TEX_H, UiAnim.scaleAlpha(0xFFFFFFFF, op));
        UiDraw.cutPanel(g, svX, svY, svW, svH, 0, (hov || draggingSv) ? UiTheme.borderHover() : UiTheme.borderOuter());

        int cx = svX + 1 + Math.round(hsv[1] * (svW - 3));
        int cy = svY + 1 + Math.round((1.0f - hsv[2]) * (svH - 3));
        int outer = UiAnim.scaleAlpha(0xFF101215, op);
        int inner = UiAnim.scaleAlpha(0xFFFFFFFF, op);
        g.outline(cx - 4, cy - 4, 9, 9, outer);
        g.outline(cx - 3, cy - 3, 7, 7, inner);
    }

    private void renderHueBar(GuiGraphicsExtractor g, int mouseX, int mouseY, float op) {
        boolean hov = !isClosing() && inside(mouseX, mouseY, hueX, hueY, hueW, hueH);
        if (hov || draggingHue) {
            UiCursor.requestPointer();
        }
        g.blit(RenderPipelines.GUI_TEXTURED, hueTexId, hueX + 1, hueY + 1, 0.0f, 0.0f,
                hueW - 2, hueH - 2, 1, HUE_TEX_H, 1, HUE_TEX_H, UiAnim.scaleAlpha(0xFFFFFFFF, op));
        UiDraw.cutPanel(g, hueX, hueY, hueW, hueH, 0, (hov || draggingHue) ? UiTheme.borderHover() : UiTheme.borderOuter());

        int hy = hueY + 1 + Math.round((hsv[0] / 360.0f) * (hueH - 3));
        int hyClamped = Math.clamp(hy, hueY + 2, hueY + hueH - 3);
        g.fill(hueX - 1, hyClamped - 1, hueX + hueW + 1, hyClamped + 2, UiAnim.scaleAlpha(0xFF101215, op));
        g.fill(hueX, hyClamped, hueX + hueW, hyClamped + 1, UiAnim.scaleAlpha(0xFFFFFFFF, op));
    }

    private void renderPresets(GuiGraphicsExtractor g, int mouseX, int mouseY, float op, int curColor) {
        int count = setting.presetCount();
        for (int i = 0; i < count; i++) {
            int col = i % 2;
            int row = i / 2;
            int sx = presetX + col * (presetCellW + 4);
            int sy = presetY + row * (presetCellH + 4);
            int color = setting.preset(i);
            boolean selected = color == curColor;
            boolean hovered = !isClosing() && inside(mouseX, mouseY, sx, sy, presetCellW, presetCellH);
            boolean pressed = hovered && UiCursor.isLeftMouseDown();
            if (hovered) {
                UiCursor.requestPointer();
            }
            int fill = pressed ? UiColors.mix(color, 0x000000, 0.14f)
                    : hovered ? UiColors.mix(color, 0xFFFFFF, 0.08f) : color;
            int border = selected ? UiTheme.textPrimary()
                    : hovered ? UiTheme.borderHover() : UiTheme.borderSubtle();
            UiDraw.cutPanel(g, sx, sy, presetCellW, presetCellH, UiAnim.scaleAlpha(fill, op), border);
            if (selected) {
                int checkCol = UiColors.contrast(color, 0xFF141618) >= 3.0
                        ? UiAnim.scaleAlpha(0xFF141618, op)
                        : UiAnim.scaleAlpha(0xFFFFFFFF, op);
                UiDraw.icon(g, UiTheme.ICON.CHECK, sx + (presetCellW - 10) / 2, sy + (presetCellH - 10) / 2, 10, checkCol);
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x();
        double mouseY = event.y();
        if (!isClosing() && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (inside(mouseX, mouseY, svX, svY, svW, svH)) {
                draggingSv = true;
                updateSvFromMouse(mouseX, mouseY);
                setFocused(null);
                return true;
            }
            if (inside(mouseX, mouseY, hueX, hueY, hueW, hueH)) {
                draggingHue = true;
                updateHueFromMouse(mouseY);
                setFocused(null);
                return true;
            }
            int count = setting.presetCount();
            for (int i = 0; i < count; i++) {
                int col = i % 2;
                int row = i / 2;
                int sx = presetX + col * (presetCellW + 4);
                int sy = presetY + row * (presetCellH + 4);
                if (inside(mouseX, mouseY, sx, sy, presetCellW, presetCellH)) {
                    Minecraft.getInstance().getSoundManager()
                            .play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    choose(setting.preset(i));
                    setFocused(null);
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (draggingSv) {
                updateSvFromMouse(event.x(), event.y());
                return true;
            }
            if (draggingHue) {
                updateHueFromMouse(event.y());
                return true;
            }
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            draggingSv = false;
            draggingHue = false;
        }
        return super.mouseReleased(event);
    }

    private void ensureTextures() {
        Minecraft mc = Minecraft.getInstance();
        if (hueTexId == null) {
            NativeImage hueImg = new NativeImage(1, HUE_TEX_H, false);
            for (int row = 0; row < HUE_TEX_H; row++) {
                float hDeg = (row / (float) (HUE_TEX_H - 1)) * 360.0f;
                hueImg.setPixel(0, row, UiColors.hsv(hDeg, 1.0f, 1.0f));
            }
            hueTexId = Identifier.fromNamespaceAndPath("earthgps", "dynamic/hue_bar");
            mc.getTextureManager().register(hueTexId, new DynamicTexture(hueTexId::toString, hueImg));
        }
        if (svTexture == null) {
            svTexId = Identifier.fromNamespaceAndPath("earthgps", "dynamic/sv_field");
            svTexture = new DynamicTexture(svTexId::toString, new NativeImage(SV_TEX_W, SV_TEX_H, false));
            mc.getTextureManager().register(svTexId, svTexture);
            cachedSvHue = -1.0f;
        }
        if (Math.abs(cachedSvHue - hsv[0]) > 0.25f) {
            NativeImage img = svTexture.getPixels();
            if (img != null) {
                for (int row = 0; row < SV_TEX_H; row++) {
                    float v = 1.0f - (row / (float) (SV_TEX_H - 1));
                    for (int col = 0; col < SV_TEX_W; col++) {
                        float s = col / (float) (SV_TEX_W - 1);
                        img.setPixel(col, row, UiColors.hsv(hsv[0], s, v));
                    }
                }
                svTexture.upload();
                cachedSvHue = hsv[0];
            }
        }
    }

    private static boolean inside(double mx, double my, int rx, int ry, int rw, int rh) {
        return mx >= rx && mx < rx + rw && my >= ry && my < ry + rh;
    }

    @Override
    protected void finishClose() {
        Minecraft.getInstance().gui.setScreen(parent);
    }

    @Override
    public void removed() {
        super.removed();
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getTextureManager() != null) {
            if (svTexId != null) {
                mc.getTextureManager().release(svTexId);
                svTexId = null;
                svTexture = null;
            }
            if (hueTexId != null) {
                mc.getTextureManager().release(hueTexId);
                hueTexId = null;
            }
        }
        if (!applied) ClientUiConfig.previewColors(savedAccent, savedTone);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
