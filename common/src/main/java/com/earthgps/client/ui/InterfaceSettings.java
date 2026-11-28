package com.earthgps.client.ui;

import com.earthgps.client.ClientArnisSetup;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.components.AbstractWidget;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

class InterfaceSettings {
    private static final int CONTENT_TOTAL_H = 382;
    private static final int ARNIS_CARD_H = 74;
    private static final int ARNIS_SECTION_OFFSET = ARNIS_CARD_H + 8;

    private record ThemePreset(String key, int accent, int tone) {}
    private static final ThemePreset[] THEME_PRESETS = {
            new ThemePreset("settings.preset.atlas", 0xFFE9B768, 0xFFE8DFC5),
            new ThemePreset("settings.preset.topograph", 0xFF65D9CF, 0xFFC8DFEA),
            new ThemePreset("settings.preset.amethyst", UiTheme.DEFAULT_ACCENT, UiTheme.DEFAULT_TONE)
    };

    private static final ClientUiConfig.HudCorner[] CORNERS = {
            ClientUiConfig.HudCorner.TOP_LEFT,
            ClientUiConfig.HudCorner.TOP_RIGHT,
            ClientUiConfig.HudCorner.BOTTOM_LEFT,
            ClientUiConfig.HudCorner.BOTTOM_RIGHT
    };
    private static final String[] CORNER_KEYS = {
            "settings.corner.top_left",
            "settings.corner.top_right",
            "settings.corner.bottom_left",
            "settings.corner.bottom_right"
    };

    private record ScrollControl(AbstractWidget widget, int baseY) {}

    private final UiMotionStore buttonMotion = new UiMotionStore();
    private final List<ScrollControl> controls = new ArrayList<>();
    private Runnable rebuildCallback;
    private int viewX, viewY, viewW, viewH, cardW;
    private float scroll = 0.0f;
    private float targetScroll = 0.0f;
    private AbstractWidget activeDragWidget;
    private int focusedControl = -1;
    private boolean showArnisSection = false;
    private Consumer<ClientArnisSetup.DropInstallResult> arnisResultCallback;
    private Supplier<String> dropNoticeSupplier = () -> "";
    private IntSupplier dropNoticeColorSupplier = UiTheme::textMuted;

    void setRebuildCallback(Runnable rebuildCallback) {
        this.rebuildCallback = rebuildCallback;
    }

    void enableArnisSection(Consumer<ClientArnisSetup.DropInstallResult> onResult,
                            Supplier<String> dropNotice, IntSupplier dropNoticeColor) {
        this.showArnisSection = true;
        this.arnisResultCallback = onResult;
        this.dropNoticeSupplier = dropNotice != null ? dropNotice : () -> "";
        this.dropNoticeColorSupplier = dropNoticeColor != null ? dropNoticeColor : UiTheme::textMuted;
    }

    public void init(int x, int y, int w, int h) {
        controls.clear();
        activeDragWidget = null;
        this.viewX = x;
        this.viewY = y;
        this.viewW = w;
        this.viewH = h;

        int maxScroll = maxScroll();
        targetScroll = Math.clamp(targetScroll, 0.0f, maxScroll);
        scroll = Math.clamp(scroll, 0.0f, maxScroll);

        this.cardW = maxScroll > 0 ? (w - 6) : w;
        int pad = 0;
        int innerW = cardW;
        int topOffset = showArnisSection ? ARNIS_SECTION_OFFSET : 0;

        if (showArnisSection) {
            int arnisY = y;
            addScrollControl(new FlatButton(x + cardW - pad - 20, arnisY + 20, 20, 20, Component.empty(),
                    ClientArnisSetup::triggerRecheck)
                    .icon(UiTheme.ICON.REFRESH, 12)
                    .hoverNote(text("hub.world.check")), arnisY + 20);

            int gap = 6;
            int bW = (innerW - gap * 2) / 3;
            int b3 = innerW - bW * 2 - gap * 2;
            int bx = x + pad;
            int by = arnisY + 46;
            addScrollControl(new FlatButton(bx, by, bW, 20, text("hub.world.browse"),
                    () -> ClientArnisSetup.browseAndSelectExecutable(arnisResultCallback))
                    .icon(UiTheme.ICON.TOOLS, 12)
                    .hoverNote(text("hub.world.browse_hint")), by);
            addScrollControl(new FlatButton(bx + bW + gap, by, bW, 20, text("hub.world.folder"),
                    ClientArnisSetup::openLocalFolder)
                    .icon(UiTheme.ICON.MAP, 12)
                    .hoverNote(text("hub.world.folder_hint")), by);
            addScrollControl(new FlatButton(bx + (bW + gap) * 2, by, b3, 20, text("hub.world.download"),
                    ClientArnisSetup::openDownloadPage)
                    .icon(UiTheme.ICON.ARROW_DOWN, 12)
                    .hoverNote(text("hub.world.download_hint")), by);
        }

        int baseY = y + topOffset;
        int pGap = 6;
        int pW = (innerW - pGap * 2) / 3;
        int pLastW = innerW - pW * 2 - pGap * 2;
        int curAccent = ClientUiConfig.accentColor();
        int curTone = ClientUiConfig.toneColor();
        for (int i = 0; i < THEME_PRESETS.length; i++) {
            ThemePreset preset = THEME_PRESETS[i];
            int px = x + pad + i * (pW + pGap);
            int pw = (i == THEME_PRESETS.length - 1) ? pLastW : pW;
            boolean activePreset = curAccent == preset.accent() && curTone == preset.tone();
            addScrollControl(new FlatButton(px, baseY + 22, pw, 20, text(preset.key()), () -> {
                ClientUiConfig.setColors(preset.accent(), preset.tone());
                if (rebuildCallback != null) rebuildCallback.run();
            })
                    .accent(preset.accent())
                    .selected(activePreset)
                    .showAccentBar(false), baseY + 22);
        }

        for (UiColorSetting setting : UiColorSetting.values()) {
            int colorY = baseY + 46 + setting.ordinal() * 24;
            addScrollControl(new FlatButton(x + pad, colorY, innerW, 20,
                    text(setting == UiColorSetting.ACCENT ? "settings.accent_title" : "settings.tone_title"),
                    () -> Minecraft.getInstance().gui.setScreen(new ThemeColorScreen(Minecraft.getInstance().gui.screen(), setting)))
                    .alignLeft(true), colorY);
        }

        int menuY = baseY + 112;
        int colGap = 6;
        int halfW = (innerW - colGap) / 2;
        int rightW = innerW - halfW - colGap;
        addScrollControl(new FlatRangeSlider(
                x + pad, menuY + 22, innerW, 20,
                text("settings.menu_bg_opacity"),
                0, 100, 1, ClientUiConfig.menuOpacityPercent(),
                v -> v + "%",
                ClientUiConfig::setMenuOpacityPercent
        ).onLiveChange(ClientUiConfig::previewMenuOpacityPercent).wheelEnabled(false), menuY + 22);

        addScrollControl(new FlatButton(x + pad, menuY + 48, halfW, 20, text("settings.menu_blur"), () -> {
            ClientUiConfig.setMenuBlurEnabled(!ClientUiConfig.menuBlurEnabled());
            if (rebuildCallback != null) rebuildCallback.run();
        })
                .alignLeft(true)
                .toggle(ClientUiConfig.menuBlurEnabled(), UiTheme::accent), menuY + 48);

        addScrollControl(new FlatButton(x + pad + halfW + colGap, menuY + 48, rightW, 20, text("settings.border"), () -> {
            ClientUiConfig.setMenuShowBorder(!ClientUiConfig.menuShowBorder());
            if (rebuildCallback != null) rebuildCallback.run();
        })
                .alignLeft(true)
                .toggle(ClientUiConfig.menuShowBorder(), UiTheme::accent), menuY + 48);

        int posY = baseY + 196;
        ClientUiConfig.HudCorner curCorner = ClientUiConfig.hudCorner();
        for (int i = 0; i < CORNERS.length; i++) {
            ClientUiConfig.HudCorner corner = CORNERS[i];
            int col = i % 2;
            int row = i / 2;
            int bx = x + pad + (col == 0 ? 0 : halfW + colGap);
            int bw = col == 0 ? halfW : rightW;
            int by = posY + 22 + row * 24;
            addScrollControl(new FlatButton(bx, by, bw, 20, text(CORNER_KEYS[i]), () -> {
                ClientUiConfig.setHudCorner(corner);
                if (rebuildCallback != null) rebuildCallback.run();
            })
                    .accent(UiTheme::accent)
                    .selected(curCorner == corner)
                    .showAccentBar(false), by);
        }

        int styleY = baseY + 280;
        addScrollControl(new FlatRangeSlider(
                x + pad, styleY + 22, innerW, 20,
                text("settings.hud_opacity"),
                20, 100, 5, ClientUiConfig.hudOpacityPercent(),
                v -> v + "%",
                ClientUiConfig::setHudOpacityPercent
        ).onLiveChange(ClientUiConfig::previewHudOpacityPercent).wheelEnabled(false), styleY + 22);

        addScrollControl(new FlatRangeSlider(
                x + pad, styleY + 48, innerW, 20,
                text("settings.hud_bg_opacity"),
                0, 100, 5, ClientUiConfig.hudBgOpacityPercent(),
                v -> v + "%",
                ClientUiConfig::setHudBgOpacityPercent
        ).onLiveChange(ClientUiConfig::previewHudBgOpacityPercent).wheelEnabled(false), styleY + 48);

        addScrollControl(new FlatButton(x + pad, styleY + 74, halfW, 20, text("settings.background"), () -> {
            ClientUiConfig.setHudShowBackground(!ClientUiConfig.hudShowBackground());
            if (rebuildCallback != null) rebuildCallback.run();
        })
                .alignLeft(true)
                .toggle(ClientUiConfig.hudShowBackground(), UiTheme::accent), styleY + 74);

        addScrollControl(new FlatButton(x + pad + halfW + colGap, styleY + 74, rightW, 20, text("settings.border"), () -> {
            ClientUiConfig.setHudShowBorder(!ClientUiConfig.hudShowBorder());
            if (rebuildCallback != null) rebuildCallback.run();
        })
                .alignLeft(true)
                .toggle(ClientUiConfig.hudShowBorder(), UiTheme::accent), styleY + 74);

        if (focusedControl >= controls.size()) focusedControl = -1;
        syncControlPositions();
    }

    public void render(Font font, GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float dt) {
        int maxScroll = maxScroll();
        targetScroll = Math.clamp(targetScroll, 0.0f, maxScroll);
        scroll = UiAnim.approach(scroll, targetScroll, 18.0f, dt);
        int scrollPx = Math.round(scroll);
        syncControlPositions();

        boolean inView = insideView(mouseX, mouseY);
        int effMouseX = inView ? mouseX : -1000;
        int effMouseY = inView ? mouseY : -1000;
        boolean shadow = UiDraw.menuTextShadow();

        g.enableScissor(x, y, x + w, y + h);

        int baseY = y - scrollPx;
        if (showArnisSection) {
            renderArnisCard(font, g, x, baseY, cardW, shadow);
            baseY += ARNIS_SECTION_OFFSET;
        }

        int colorY = baseY;
        if (showArnisSection) {
            g.horizontalLine(x, x + cardW - 1, colorY, UiTheme.borderSubtle());
        }
        g.text(font, text("settings.colors_title"), x, colorY + 6, UiTheme.textPrimary(), shadow);

        int menuY = baseY + 112;
        g.horizontalLine(x, x + cardW - 1, menuY, UiTheme.borderSubtle());
        g.text(font, text("settings.menu_style_title"), x, menuY + 6, UiTheme.textMuted(), shadow);

        int posY = baseY + 196;
        g.horizontalLine(x, x + cardW - 1, posY, UiTheme.borderSubtle());
        g.text(font, text("settings.hud_pos_title"), x, posY + 6, UiTheme.textMuted(), shadow);

        int styleY = baseY + 280;
        g.horizontalLine(x, x + cardW - 1, styleY, UiTheme.borderSubtle());
        g.text(font, text("settings.hud_style_title"), x, styleY + 6, UiTheme.textMuted(), shadow);

        for (ScrollControl sc : controls) {
            sc.widget.extractRenderState(g, effMouseX, effMouseY, 0.0f);
        }

        for (UiColorSetting setting : UiColorSetting.values()) {
            int btnY = colorY + 46 + setting.ordinal() * 24;
            int chipH = 12;
            int sy = btnY + (20 - chipH) / 2;
            int sx = x + cardW - 25;
            UiDraw.cutPanel(g, sx, sy, 20, chipH,
                    UiAnim.scaleAlpha(setting.current(), UiTheme.renderOpacity()),
                    UiTheme.borderOuter());
        }
        g.disableScissor();

        if (maxScroll > 0) {
            UiDraw.scrollbar(g, x + w - 3, y + 2, h - 4, scroll, maxScroll, h);
        }
    }

    private void renderArnisCard(Font font, GuiGraphicsExtractor g, int x, int y, int w, boolean shadow) {
        g.text(font, text("hub.world.local_title"), x, y + 6, UiTheme.textPrimary(), shadow);

        Component dropHint = text("hub.world.drop_hint");
        g.text(font, dropHint, x + w - font.width(dropHint), y + 6, UiTheme.textDim(), shadow);

        int pathMaxW = Math.max(40, w - 36);
        String notice = dropNoticeSupplier.get();
        if (notice != null && !notice.isBlank()) {
            int col = dropNoticeColorSupplier.getAsInt();
            g.fill(x, y + 27, x + 5, y + 32, col);
            g.text(font, font.plainSubstrByWidth(notice, pathMaxW), x + 10, y + 26, col, shadow);
        } else {
            Path exe = ClientArnisSetup.resolvedExecutable();
            boolean localOk = exe != null;
            g.fill(x, y + 27, x + 5, y + 32, localOk ? UiTheme.success() : UiTheme.warning());
            if (localOk) {
                g.text(font, shortenPath(exe.toString(), font, pathMaxW), x + 10, y + 26, UiTheme.textPrimary(), shadow);
            } else {
                g.text(font, font.plainSubstrByWidth(text("hub.world.local_missing").getString(), pathMaxW),
                        x + 10, y + 26, UiTheme.textMuted(), shadow);
            }
        }
    }

    private static String shortenPath(String fullPath, Font font, int maxW) {
        if (font.width(fullPath) <= maxW) return fullPath;
        String prefix = "…";
        int avail = Math.max(24, maxW - font.width(prefix));
        String tail = fullPath;
        while (!tail.isEmpty() && font.width(tail) > avail) {
            int sep = tail.indexOf('\\', 1);
            int slash = tail.indexOf('/', 1);
            int cut = (sep > 0 && slash > 0) ? Math.min(sep, slash) : Math.max(sep, slash);
            if (cut > 0 && cut < tail.length() - 1) {
                tail = tail.substring(cut);
            } else {
                tail = tail.substring(1);
            }
        }
        return prefix + tail;
    }

    Component hoveredTooltip(int mouseX, int mouseY) {
        if (!insideView(mouseX, mouseY)) return null;
        for (ScrollControl sc : controls) {
            if (sc.widget instanceof FlatButton btn && btn.containsPoint(mouseX, mouseY) && btn.hoverNote() != null) {
                return btn.hoverNote();
            }
        }
        return null;
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT || !insideView(mouseX, mouseY)) return false;
        syncControlPositions();

        MouseButtonEvent event = new MouseButtonEvent(mouseX, mouseY, new MouseButtonInfo(button, 0));
        for (int i = 0; i < controls.size(); i++) {
            AbstractWidget widget = controls.get(i).widget;
            if (widget.mouseClicked(event, false)) {
                if (widget instanceof FlatTextField) {
                    focus(i);
                } else {
                    focus(-1);
                }
                activeDragWidget = widget;
                return true;
            }
        }
        return false;
    }

    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (activeDragWidget != null) {
            return activeDragWidget.mouseDragged(new MouseButtonEvent(mouseX, mouseY, new MouseButtonInfo(button, 0)), dragX, dragY);
        }
        return false;
    }

    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (activeDragWidget != null) {
            AbstractWidget w = activeDragWidget;
            activeDragWidget = null;
            return w.mouseReleased(new MouseButtonEvent(mouseX, mouseY, new MouseButtonInfo(button, 0)));
        }
        return false;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (!insideView(mouseX, mouseY)) return false;
        int max = maxScroll();
        if (max <= 0) return false;
        targetScroll = Math.clamp(targetScroll - (float) (scrollY * 22.0), 0.0f, max);
        return true;
    }

    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == InputConstants.KEY_TAB && !controls.isEmpty()) {
            int step = Minecraft.getInstance().hasShiftDown() ? -1 : 1;
            focus(Math.floorMod(focusedControl + step, controls.size()));
            ScrollControl control = controls.get(focusedControl);
            int top = control.baseY - viewY;
            targetScroll = Math.clamp(targetScroll, top + control.widget.getHeight() - viewH, top);
            targetScroll = Math.clamp(targetScroll, 0, maxScroll());
            return true;
        }
        return focusedControl >= 0 && controls.get(focusedControl).widget.keyPressed(new KeyEvent(keyCode, scanCode, modifiers));
    }

    private void focus(int index) {
        focusedControl = index;
        for (int i = 0; i < controls.size(); i++) controls.get(i).widget.setFocused(i == index);
    }

    private void addScrollControl(AbstractWidget widget, int baseY) {
        if (widget instanceof FlatButton button) {
            button.motion(buttonMotion.button((widget.getX() - viewX) + ":" + (baseY - viewY)));
        }
        controls.add(new ScrollControl(widget, baseY));
    }

    private void syncControlPositions() {
        int s = Math.round(scroll);
        for (ScrollControl sc : controls) {
            sc.widget.setY(sc.baseY - s);
        }
    }

    private int maxScroll() {
        int totalH = CONTENT_TOTAL_H + (showArnisSection ? ARNIS_SECTION_OFFSET : 0);
        return Math.max(0, totalH - viewH);
    }

    private boolean insideView(double mx, double my) {
        return mx >= viewX && mx < viewX + viewW && my >= viewY && my < viewY + viewH;
    }
    private static Component text(String key) {
        return Component.translatable("earthgps." + key);
    }
}
