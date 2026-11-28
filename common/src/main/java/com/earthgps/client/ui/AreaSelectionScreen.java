package com.earthgps.client.ui;

import com.earthgps.arnis.AreaPreviewModel;
import com.earthgps.arnis.WorldTileGrid;
import com.earthgps.i18n.LangBundle;
import com.earthgps.net.AreaPreviewPayload;
import com.earthgps.net.AreaScreenActionPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import com.earthgps.platform.EarthGpsServices;

import java.util.ArrayList;
import java.util.List;

public final class AreaSelectionScreen extends AnimatedScreen {
    private static final LangBundle BUNDLE = new LangBundle();
    private static final int[] SPANS = {1, 3, 6, 9};
    private static final int[] ZOOM_SPANS = {1, 2, 3, 4, 6, 9, 12, 16};
    private static final int ZOOM_BTN_SIZE = 13;

    private final UiMotionStore buttonMotion = new UiMotionStore();
    private final AreaMapRenderer mapRenderer = new AreaMapRenderer();
    private final List<FlatButton> flatButtons = new ArrayList<>();

    private AreaPreviewModel model;
    private int selectedSpan;
    private int viewSpan;
    private boolean manualZoom = false;
    private boolean canUseHuge;
    private boolean confirmReplacement;
    private boolean notifyCloseOnRemove = true;
    private String noticeKey = "";
    private int noticeTicks = 0;
    private int keepAliveTicks = 0;

    private int panelX, panelY, panelW, panelH;
    private int mapX, mapY, mapSize;
    private int rightX, rightW, sizeSecY, sizeSecH, posSecY, posSecH;

    private AreaSelectionScreen(AreaPreviewPayload payload) {
        super(Component.empty());
        this.model = payload.model();
        this.selectedSpan = payload.selectedSpan();
        this.viewSpan = payload.selectedSpan();
        this.canUseHuge = payload.canUseHuge();
        setNotice(payload.noticeKey());
    }

    public static void receive(AreaPreviewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (mc.gui.screen() instanceof AreaSelectionScreen current) {
            current.applyPayload(payload);
        } else if (payload.openScreen()) {
            mc.gui.setScreen(new AreaSelectionScreen(payload));
        }
    }

    private void applyPayload(AreaPreviewPayload payload) {
        boolean tokenChanged = model == null || !model.token().equals(payload.model().token());
        boolean spanChanged = selectedSpan != payload.selectedSpan();
        boolean changedArea = tokenChanged
                || model.x() != payload.model().x()
                || model.z() != payload.model().z()
                || spanChanged
                || model.regenerate() != payload.model().regenerate();
        this.model = payload.model();
        this.selectedSpan = payload.selectedSpan();
        this.canUseHuge = payload.canUseHuge();
        if (tokenChanged) {
            this.viewSpan = this.selectedSpan;
            this.manualZoom = false;
        } else if (spanChanged) {
            if (!manualZoom || this.viewSpan < this.selectedSpan) {
                this.viewSpan = this.selectedSpan;
            }
        }
        if (changedArea) {
            this.confirmReplacement = false;
        }
        setNotice(payload.noticeKey());
        rebuildWidgets();
    }

    private void setNotice(String key) {
        if (key != null && !key.isBlank()) {
            this.noticeKey = key;
            this.noticeTicks = 80;
        } else {
            this.noticeKey = "";
            this.noticeTicks = 0;
        }
    }

    @Override
    protected void init() {
        flatButtons.clear();
        panelW = Math.min(404, this.width - 16);
        panelH = Math.min(272, this.height - 16);
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        int headerH = 28;
        int footerH = 32;
        int bodyY = panelY + headerH + 8;
        int bodyH = panelH - headerH - footerH - 16;

        mapSize = Math.max(96, Math.min(180, Math.min(bodyH - 16, panelW - 200)));
        mapX = panelX + 12;
        mapY = bodyY;

        rightX = mapX + mapSize + 12;
        rightW = panelX + panelW - 12 - rightX;

        sizeSecY = bodyY;
        sizeSecH = 62;
        posSecY = sizeSecY + sizeSecH + 6;
        posSecH = Math.max(104, mapSize - sizeSecH - 6);

        addFlat(new FlatButton(panelX + panelW - 22, panelY + 6, 16, 16, Component.empty(), this::onClose)
                .icon(UiTheme.ICON.CLOSE, 10)
                .hoverNote(txt("area_menu.cancel")));

        int btnW = (rightW - 20) / 2;
        int btnH = 20;
        for (int i = 0; i < SPANS.length; i++) {
            int span = SPANS[i];
            int col = i % 2;
            int row = i / 2;
            int bx = rightX + 8 + col * (btnW + 4);
            int by = sizeSecY + 16 + row * (btnH + 4);
            boolean sel = selectedSpan == span;
            FlatButton b = new FlatButton(bx, by, btnW, btnH,
                    txt("area_menu.size." + AreaPreviewModel.sizeKey(span)),
                    () -> sendAction(AreaScreenActionPayload.Action.RESIZE, span, 0))
                    .accent(() -> sel ? (model.regenerate() ? UiTheme.danger() : UiTheme.accent()) : 0)
                    .selected(sel)
                    .showAccentBar(false);
            if (span == 9 && !canUseHuge) {
                b.hoverNote(txt("area_menu.huge_solo_hint"));
            }
            addFlat(b);
        }

        int dSize = 20;
        int dGap = 3;
        int dTotal = dSize * 3 + dGap * 2;
        int padH = Math.max(dTotal + 12, posSecH - 30);
        int dCenterX = rightX + (rightW - dSize) / 2;
        int dTopY = posSecY + (padH - dTotal) / 2;

        addFlat(new FlatButton(dCenterX, dTopY, dSize, dSize, Component.empty(),
                () -> sendAction(AreaScreenActionPayload.Action.MOVE, 0, -1))
                .icon(UiTheme.ICON.ARROW_UP, 12)
                .hoverNote(txt("area_menu.north")));
        addFlat(new FlatButton(dCenterX - dSize - dGap, dTopY + dSize + dGap, dSize, dSize, Component.empty(),
                () -> sendAction(AreaScreenActionPayload.Action.MOVE, -1, 0))
                .icon(UiTheme.ICON.ARROW_LEFT, 12)
                .hoverNote(txt("area_menu.west")));
        addFlat(new FlatButton(dCenterX, dTopY + dSize + dGap, dSize, dSize, Component.empty(),
                () -> sendAction(AreaScreenActionPayload.Action.RESET, 0, 0))
                .icon(UiTheme.ICON.TARGET, 12)
                .hoverNote(txt("area_menu.reset")));
        addFlat(new FlatButton(dCenterX + dSize + dGap, dTopY + dSize + dGap, dSize, dSize, Component.empty(),
                () -> sendAction(AreaScreenActionPayload.Action.MOVE, 1, 0))
                .icon(UiTheme.ICON.ARROW_RIGHT, 12)
                .hoverNote(txt("area_menu.east")));
        addFlat(new FlatButton(dCenterX, dTopY + (dSize + dGap) * 2, dSize, dSize, Component.empty(),
                () -> sendAction(AreaScreenActionPayload.Action.MOVE, 0, 1))
                .icon(UiTheme.ICON.ARROW_DOWN, 12)
                .hoverNote(txt("area_menu.south")));

        int footerY = panelY + panelH - footerH;
        addFlat(new FlatButton(panelX + 12, footerY + 6, 76, 20, txt("area_menu.back"), this::handleBack)
                .icon(UiTheme.ICON.BACK, 12));

        boolean replace = model.regenerate();
        String confirmKey = replace ? (confirmReplacement ? "area_menu.confirm_replace" : "area_menu.regenerate") : "area_menu.generate";
        Component confirmLabel = txt(confirmKey);
        int confirmW = Math.max(116, Math.min(160, this.font.width(confirmLabel) + 30));
        addFlat(new FlatButton(panelX + panelW - confirmW - 12, footerY + 6, confirmW, 20, confirmLabel, this::handleConfirm)
                .icon(replace ? UiTheme.ICON.REFRESH : UiTheme.ICON.CHECK, 12)
                .accent(replace ? UiTheme.danger() : UiTheme.success())
                .primary(true));
    }

    private void addFlat(FlatButton button) {
        button.motion(buttonMotion.button((button.getX() - panelX) + ":" + (button.getY() - panelY)));
        flatButtons.add(button);
        addRenderableWidget(button);
    }

    @Override
    public void tick() {
        super.tick();
        if (noticeTicks > 0 && --noticeTicks == 0) {
            noticeKey = "";
        }
        if (++keepAliveTicks % 400 == 0 && model != null) {
            sendAction(AreaScreenActionPayload.Action.TOUCH, 0, 0);
        }
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        int headerH = 28;
        int footerH = 32;
        boolean replace = model.regenerate();
        int accent = replace ? UiTheme.danger() : UiTheme.accent();
        boolean showBg = ClientUiConfig.menuShowBackground();
        boolean showBorder = ClientUiConfig.menuShowBorder();
        float menuAlpha = ClientUiConfig.menuOpacity();
        boolean shadow = UiDraw.menuTextShadow();

        UiDraw.window(g, panelX, panelY, panelW, panelH, headerH);
        if (showBorder) {
            g.horizontalLine(panelX + 1, panelX + panelW - 2, panelY + panelH - footerH,
                    UiTheme.borderSubtle());
        }

        UiDraw.icon(g, replace ? UiTheme.ICON.REFRESH : UiTheme.ICON.TARGET, panelX + 10, panelY + 8, 12, accent);
        Component titleText = txt(replace ? "area_menu.regen_title" : "area_menu.title");
        g.text(this.font, titleText, panelX + 26, panelY + 10, UiTheme.textPrimary(), shadow);

        WorldTileGrid.TileRect area = model.area(selectedSpan);
        String dimText = area.width() + "×" + area.depth();
        int dimW = this.font.width(dimText) + 12;
        int dimX = panelX + panelW - 28 - dimW;
        UiDraw.cutPanel(g, dimX, panelY + 6, dimW, 16,
                showBg ? UiAnim.scaleAlpha(UiTheme.bgChip(), menuAlpha) : 0,
                showBorder ? UiTheme.borderSubtle() : 0);
        g.text(this.font, dimText, dimX + 6, panelY + 10, accent, shadow);

        boolean overZoom = isOverZoomOut(mouseX, mouseY) || isOverZoomIn(mouseX, mouseY);
        mapRenderer.render(g, model, selectedSpan, viewSpan, mapX, mapY, mapSize, mouseX, mouseY, overZoom, lang());
        if (!overZoom && !isClosing()
                && mapRenderer.worldBlockAt(model, selectedSpan, viewSpan, mapX, mapY, mapSize, mouseX, mouseY) != null) {
            UiCursor.requestPointer();
        }
        renderZoomPill(g, zoomOutX(), zoomY(), "-", isOverZoomOut(mouseX, mouseY), canZoomOut());
        renderZoomPill(g, zoomInX(), zoomY(), "+", isOverZoomIn(mouseX, mouseY), canZoomIn());

        int legY = mapY + mapSize + 6;
        g.fill(mapX, legY + 1, mapX + 6, legY + 7, UiAnim.scaleAlpha(0xFF5C7353, UiTheme.renderOpacity()));
        Component existingLabel = txt("preview.existing");
        g.text(this.font, existingLabel, mapX + 10, legY, UiTheme.textMuted(), shadow);
        int secondX = mapX + 18 + this.font.width(existingLabel);
        g.fill(secondX, legY + 1, secondX + 6, legY + 7, accent);
        g.text(this.font, txt(replace ? "preview.replacement" : "preview.planned"),
                secondX + 10, legY, UiTheme.textMuted(), shadow);

        g.text(this.font, this.font.plainSubstrByWidth(txt("area_menu.size_section").getString(), rightW),
                rightX + 8, sizeSecY + 4, UiTheme.textMuted(), shadow);

        int padH = Math.max(78, posSecH - 30);
        UiDraw.cutPanel(g, rightX + 8, posSecY, rightW - 16, padH,
                showBg ? UiAnim.scaleAlpha(UiTheme.bgSection(), menuAlpha) : 0,
                showBorder ? UiTheme.borderSubtle() : 0);

        int coordsY = posSecY + padH + 6;
        int coordsH = 24;
        UiDraw.cutPanel(g, rightX + 8, coordsY, rightW - 16, coordsH,
                showBg ? UiAnim.scaleAlpha(UiTheme.bgChip(), menuAlpha) : 0,
                showBorder ? UiTheme.borderSubtle() : 0);
        String xRange = txt("area_menu.x_range", area.minX(), area.maxX()).getString();
        String zRange = txt("area_menu.z_range", area.minZ(), area.maxZ()).getString();
        g.text(this.font, this.font.plainSubstrByWidth(xRange, rightW - 28), rightX + 14, coordsY + 3, UiTheme.textMuted(), shadow);
        g.text(this.font, this.font.plainSubstrByWidth(zRange, rightW - 28), rightX + 14, coordsY + 13, UiTheme.textDim(), shadow);

        int footerY = panelY + panelH - footerH;
        int footerMsgMaxW = panelW - 224;
        if (!noticeKey.isEmpty()) {
            String msg = this.font.plainSubstrByWidth(txt("area_menu." + noticeKey).getString(), footerMsgMaxW);
            g.text(this.font, msg, panelX + 94, footerY + 12, UiTheme.danger(), false);
        } else if (selectedSpan == 9 && !canUseHuge) {
            String soloWarn = this.font.plainSubstrByWidth(txt("area_menu.huge_solo_warning").getString(), footerMsgMaxW);
            g.text(this.font, soloWarn, panelX + 94, footerY + 12, UiTheme.warning(), false);
        }

        super.renderContent(g, mouseX, mouseY, partialTick);
        if (isOverZoomOut(mouseX, mouseY)) {
            g.setTooltipForNextFrame(this.font, txt("area_menu.zoom_out"), mouseX, mouseY);
            return;
        }
        if (isOverZoomIn(mouseX, mouseY)) {
            g.setTooltipForNextFrame(this.font, txt("area_menu.zoom_in"), mouseX, mouseY);
            return;
        }
        for (FlatButton btn : flatButtons) {
            if (btn.containsPoint(mouseX, mouseY) && btn.hoverNote() != null) {
                g.setTooltipForNextFrame(this.font, btn.hoverNote(), mouseX, mouseY);
                break;
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isClosing()) return true;
        double mouseX = event.x();
        double mouseY = event.y();
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (isOverZoomOut(mouseX, mouseY)) {
                if (adjustZoom(1)) {
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                }
                return true;
            }
            if (isOverZoomIn(mouseX, mouseY)) {
                if (adjustZoom(-1)) {
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                }
                return true;
            }
            int[] target = mapRenderer.worldBlockAt(model, selectedSpan, viewSpan, mapX, mapY, mapSize, mouseX, mouseY);
            if (target != null) {
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                sendAction(AreaScreenActionPayload.Action.MOVE_TO, target[0], target[1]);
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (isClosing()) return true;
        if (mouseX >= mapX && mouseX < mapX + mapSize && mouseY >= mapY && mouseY < mapY + mapSize && scrollY != 0) {
            adjustZoom(scrollY > 0 ? -1 : 1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (isClosing()) return true;
        int keyCode = event.key();
        if (keyCode == InputConstants.KEY_UP || keyCode == InputConstants.KEY_W) {
            sendAction(AreaScreenActionPayload.Action.MOVE, 0, -1);
            return true;
        }
        if (keyCode == InputConstants.KEY_DOWN || keyCode == InputConstants.KEY_S) {
            sendAction(AreaScreenActionPayload.Action.MOVE, 0, 1);
            return true;
        }
        if (keyCode == InputConstants.KEY_LEFT || keyCode == InputConstants.KEY_A) {
            sendAction(AreaScreenActionPayload.Action.MOVE, -1, 0);
            return true;
        }
        if (keyCode == InputConstants.KEY_RIGHT || keyCode == InputConstants.KEY_D) {
            sendAction(AreaScreenActionPayload.Action.MOVE, 1, 0);
            return true;
        }
        if (keyCode == InputConstants.KEY_R) {
            sendAction(AreaScreenActionPayload.Action.RESET, 0, 0);
            return true;
        }
        if (keyCode == InputConstants.KEY_EQUALS || keyCode == InputConstants.KEY_ADD) {
            adjustZoom(-1);
            return true;
        }
        if (keyCode == InputConstants.KEY_MINUS) {
            adjustZoom(1);
            return true;
        }
        if (keyCode == InputConstants.KEY_1) { sendAction(AreaScreenActionPayload.Action.RESIZE, 1, 0); return true; }
        if (keyCode == InputConstants.KEY_2) { sendAction(AreaScreenActionPayload.Action.RESIZE, 3, 0); return true; }
        if (keyCode == InputConstants.KEY_3) { sendAction(AreaScreenActionPayload.Action.RESIZE, 6, 0); return true; }
        if (keyCode == InputConstants.KEY_4) { sendAction(AreaScreenActionPayload.Action.RESIZE, 9, 0); return true; }
        if (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) {
            handleConfirm();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        super.removed();
        mapRenderer.dispose();
        if (notifyCloseOnRemove && model != null) {
            sendAction(AreaScreenActionPayload.Action.CLOSE, 0, 0);
        }
    }

    private void handleConfirm() {
        if (model.regenerate() && !confirmReplacement) {
            confirmReplacement = true;
            rebuildWidgets();
            return;
        }
        notifyCloseOnRemove = false;
        sendAction(AreaScreenActionPayload.Action.CONFIRM, selectedSpan, 0);
        onClose();
    }

    private void handleBack() {
        notifyCloseOnRemove = false;
        sendAction(AreaScreenActionPayload.Action.BACK, 0, 0);
    }

    private void sendAction(AreaScreenActionPayload.Action action, int arg1, int arg2) {
        if (model == null || Minecraft.getInstance().getConnection() == null) return;
        EarthGpsServices.network().sendToServer(new AreaScreenActionPayload(model.token(), action, arg1, arg2));
    }

    private int zoomOutX() { return mapX + 4; }
    private int zoomInX() { return mapX + 4 + ZOOM_BTN_SIZE + 2; }
    private int zoomY() { return mapY + 4; }

    private boolean isOverZoomOut(double mx, double my) {
        return mx >= zoomOutX() && mx < zoomOutX() + ZOOM_BTN_SIZE && my >= zoomY() && my < zoomY() + ZOOM_BTN_SIZE;
    }

    private boolean isOverZoomIn(double mx, double my) {
        return mx >= zoomInX() && mx < zoomInX() + ZOOM_BTN_SIZE && my >= zoomY() && my < zoomY() + ZOOM_BTN_SIZE;
    }

    private boolean canZoomIn() { return zoomIndex(viewSpan) > 0; }
    private boolean canZoomOut() { return zoomIndex(viewSpan) < ZOOM_SPANS.length - 1; }

    private boolean adjustZoom(int delta) {
        int idx = zoomIndex(viewSpan);
        int nextIdx = Math.clamp(idx + delta, 0, ZOOM_SPANS.length - 1);
        if (nextIdx == idx) return false;
        viewSpan = ZOOM_SPANS[nextIdx];
        manualZoom = true;
        return true;
    }

    private void renderZoomPill(GuiGraphicsExtractor g, int bx, int by, String symbol, boolean hovered, boolean enabled) {
        boolean pressed = hovered && enabled && UiCursor.isLeftMouseDown();
        UiButtonPainter.inlineButton(g, bx, by, ZOOM_BTN_SIZE, ZOOM_BTN_SIZE, UiTheme.accent(), hovered, pressed, enabled);
        int textColor = enabled ? (hovered ? UiTheme.textPrimary() : UiTheme.textMuted()) : UiTheme.textDim();
        int sw = this.font.width(symbol);
        g.text(this.font, symbol, bx + (ZOOM_BTN_SIZE - sw) / 2 + 1, by + 3, textColor, false);
    }

    private static int zoomIndex(int span) {
        for (int i = 0; i < ZOOM_SPANS.length; i++) {
            if (ZOOM_SPANS[i] >= span) return i;
        }
        return ZOOM_SPANS.length - 1;
    }

    private static String lang() {
        return LangBundle.normalizeLang(Minecraft.getInstance().options.languageCode);
    }

    private static Component txt(String key, Object... args) {
        return Component.literal(BUNDLE.format(lang(), "earthgps." + key, args));
    }
}
