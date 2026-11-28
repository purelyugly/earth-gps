package com.earthgps.client.ui;

import com.earthgps.client.MpClientState;
import com.earthgps.net.MpPayloads.LobbyActionType;
import com.earthgps.net.SoloRoundPayloads.MatchConfig;
import com.earthgps.net.SoloRoundPayloads.SoloEvent;
import com.earthgps.solo.SoloMatch;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Scrollable "More rules" modal for individual Random Events, Match Seed,
 * and (in multiplayer) visibility/pressure options.
 */
final class SoloMatchConfigScreen extends AnimatedScreen {
    private static final int HEADER_H = 28;
    private static final int FOOTER_H = 32;
    private static final int SEC_GAP = 14;

    private record ScrollControl(AbstractWidget widget, int baseY) {}

    private final SoloRoundScreen parent;
    private final UiMotionStore motion = new UiMotionStore();
    private final List<ScrollControl> controls = new ArrayList<>();
    private final List<FlatButton> fixedButtons = new ArrayList<>();

    private int left, top, panelW, panelH;
    private int vpX, vpY, vpW, vpH, contentW;
    private int secShopY, secShopH, secEventsY, secEventsH, secMpY, secMpH, secSeedY, secSeedH;
    private int totalContentH;
    private float scroll, targetScroll;
    private long lastFrameNs;
    private boolean showMpSection;

    private AbstractWidget activeDragWidget;
    private FlatTextField seedField;

    SoloMatchConfigScreen(SoloRoundScreen parent) {
        super(label("modal.more_title"));
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void renderUnderlay(GuiGraphicsExtractor g, float partialTick, float visibility) {
        UiBlur.renderMenuBlur(g, parent != null ? 1.0f : visibility);
    }

    @Override
    protected void init() {
        controls.clear();
        fixedButtons.clear();
        activeDragWidget = null;
        seedField = null;

        MatchConfig cfg = SoloLobbyConfig.currentUnifiedConfig();
        showMpSection = MpClientState.isInActiveParty() || MpClientState.hasMultiplePlayers();
        SoloEvent[] allEvents = SoloEvent.values();

        secShopH = 38;
        secSeedH = 52;
        secEventsH = 26 + allEvents.length * 24;
        secMpH = showMpSection ? 72 : 0;
        int gaps = showMpSection ? (SEC_GAP * 3) : (SEC_GAP * 2);
        totalContentH = secShopH + secSeedH + secEventsH + secMpH + gaps + 6;

        panelW = Math.min(404, width - 20);
        int idealH = totalContentH + HEADER_H + FOOTER_H + 22;
        panelH = Math.min(Math.max(206, idealH), Math.min(340, height - 20));
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        vpX = left + 16;
        vpY = top + HEADER_H + 10;
        vpW = panelW - 32;
        vpH = Math.max(100, panelH - HEADER_H - FOOTER_H - 20);
        contentW = totalContentH > vpH ? (vpW - 8) : vpW;

        int colGap = 8;

        fixedButtons.add(motionFix(new FlatButton(left + panelW - 22, top + 6, 16, 16, Component.empty(), this::onClose)
                .icon(UiTheme.ICON.CLOSE, 10).hoverNote(Component.translatable("earthgps.area_menu.cancel"))));

        // 0. Shop & Expansion toggle
        secShopY = vpY;
        int shopBtnY = secShopY + 14;
        addScrollControl(new FlatButton(vpX, shopBtnY, contentW, 20, label("config.shop"), () -> {
            SoloLobbyConfig.toggleShopEnabled();
            rebuildWidgets();
        }).icon(UiTheme.ICON.CART, 12).alignLeft(true).toggle(cfg.shopEnabled(), UiTheme::accent)
                .hoverNote(label("config.shop_desc")), shopBtnY);

        // 1. Match Seed
        secSeedY = secShopY + secShopH + SEC_GAP;
        int randW = Math.min(104, Math.max(84, contentW / 3));
        int seedW = contentW - randW - colGap;
        String seed = SoloLobbyConfig.seed();
        int seedRowY = secSeedY + 26;
        seedField = new FlatTextField(font, vpX, seedRowY, seedW, 20,
                UiTheme.ICON.SHUFFLE, label("seed.placeholder"));
        seedField.setMaxLength(16);
        seedField.setValue(seed);
        seedField.setResponder(val -> SoloLobbyConfig.setSeed(val.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9-]", "")));
        controls.add(new ScrollControl(seedField, seedRowY));

        boolean hasSeed = !seed.isBlank();
        addScrollControl(new FlatButton(vpX + seedW + colGap, seedRowY, randW, 20,
                label(hasSeed ? "modal.seed_clear" : "modal.seed_generate"), () -> {
            SoloLobbyConfig.setSeed(hasSeed ? "" : SoloMatch.normalizeOrCreateSeed(""));
            rebuildWidgets();
        }).icon(hasSeed ? UiTheme.ICON.CLOSE : UiTheme.ICON.REFRESH, 11), seedRowY);

        // 2. Random Events (per-event probability sliders, 0% = off)
        secEventsY = secSeedY + secSeedH + SEC_GAP;
        for (int i = 0; i < allEvents.length; i++) {
            SoloEvent ev = allEvents[i];
            int ey = secEventsY + 26 + i * 24;
            int chance = SoloLobbyConfig.eventChance(ev);
            FlatRangeSlider slider = new FlatRangeSlider(
                    vpX, ey, contentW, 20,
                    label("event." + ev.id()),
                    0, 100, 5, chance,
                    val -> val == 0 ? label("events.off").getString() : val + "%",
                    val -> SoloLobbyConfig.setEventChance(ev, val)
            ).onLiveChange(val -> SoloLobbyConfig.setEventChance(ev, val))
                    .dimAtMin(true)
                    .wheelEnabled(false)
                    .hoverNote(label("event." + ev.id() + ".desc"));
            addScrollControl(slider, ey);
        }

        // 3. Multiplayer options (only when 2+ players are online / in party)
        secMpY = secEventsY + secEventsH + SEC_GAP;
        if (showMpSection) {
            int visY = secMpY + 14;
            addScrollControl(new FlatButton(vpX, visY, contentW, 20, label("mp.show_players"), () -> {
                SoloLobbyConfig.toggleShowOpponents();
                rebuildWidgets();
            }).icon(UiTheme.ICON.EYE, 12).alignLeft(true).toggle(cfg.showOpponents(), UiTheme::accent), visY);

            int pressY = secMpY + 42;
            FlatRangeSlider pressureSlider = new FlatRangeSlider(
                    vpX, pressY, contentW, 20,
                    label("mp.pressure_timer"),
                    0, MatchConfig.MAX_PRESSURE_SECONDS, 1, cfg.pressureSeconds(),
                    val -> val == 0 ? label("events.off").getString() : label("timer.sec", val).getString(),
                    val -> {
                        SoloLobbyConfig.setPressureSeconds(val);
                        rebuildWidgets();
                    }
            ).onLiveChange(SoloLobbyConfig::setPressureSeconds).wheelEnabled(false);
            addScrollControl(pressureSlider, pressY);
        }

        // Footer: Reset + Done
        int footerY = top + panelH - FOOTER_H + 6;
        int resetW = Math.max(84, font.width(label("modal.reset")) + 26);
        fixedButtons.add(motionFix(new FlatButton(left + 12, footerY, resetW, 20, label("modal.reset"), () -> {
            SoloLobbyConfig.resetDefaults();
            rebuildWidgets();
        }).icon(UiTheme.ICON.REFRESH, 12)));

        int doneW = Math.max(92, font.width(label("modal.done")) + 26);
        fixedButtons.add(motionFix(new FlatButton(left + panelW - 12 - doneW, footerY, doneW, 20, label("modal.done"), this::onClose)
                .icon(UiTheme.ICON.CHECK, 12).accent(UiTheme::accent).primary(true)));

        int max = maxScroll();
        targetScroll = Math.clamp(targetScroll, 0f, max);
        scroll = Math.clamp(scroll, 0f, max);
        syncScrollPositions();
    }

    private void addScrollControl(AbstractWidget w, int baseY) {
        if (w instanceof FlatButton btn) {
            btn.motion(motion.button("mc:" + (btn.getX() - vpX) + ":" + (baseY - vpY)));
        }
        controls.add(new ScrollControl(w, baseY));
    }

    private FlatButton motionFix(FlatButton btn) {
        btn.motion(motion.button("fx:" + (btn.getX() - left) + ":" + (btn.getY() - top)));
        return btn;
    }

    @Override
    protected void finishClose() {
        if (MpClientState.isSelfInitiator()) {
            MpClientState.sendConfigAction(LobbyActionType.UPDATE_CONFIG, SoloLobbyConfig.currentPartyConfig());
        }
        minecraft.gui.setScreen(parent);
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        float dt = UiAnim.deltaSeconds(now, lastFrameNs);
        lastFrameNs = now;
        int max = maxScroll();
        targetScroll = Math.clamp(targetScroll, 0f, max);
        scroll = UiAnim.approach(scroll, targetScroll, 18.0f, dt);
        syncScrollPositions();

        MatchConfig cfg = SoloLobbyConfig.currentUnifiedConfig();

        UiDraw.window(g, left, top, panelW, panelH, HEADER_H);
        if (ClientUiConfig.menuShowBorder()) {
            g.horizontalLine(left + 1, left + panelW - 2, top + panelH - FOOTER_H, UiTheme.borderSubtle());
        }

        UiDraw.icon(g, UiTheme.ICON.TOOLS, left + 12, top + 8, 12, UiTheme.accent());
        g.text(font, label("modal.more_title"), left + 28, top + 10, UiTheme.textPrimary(), UiDraw.menuTextShadow());

        int scrollPx = Math.round(scroll);
        boolean inVp = insideViewport(mouseX, mouseY);
        int vpMx = inVp ? mouseX : -1000;
        int vpMy = inVp ? mouseY : -1000;

        g.enableScissor(vpX - 2, vpY, vpX + vpW + 2, vpY + vpH);

        // 0. Shop header
        int ySh = secShopY - scrollPx;
        g.text(font, label("config.shop_section"), vpX, ySh, UiTheme.textPrimary(), false);
        Component shStat = label(cfg.shopEnabled() ? "config.shop_on" : "events.off");
        g.text(font, shStat, vpX + contentW - font.width(shStat), ySh,
                cfg.shopEnabled() ? UiTheme.accent() : UiTheme.textDim(), false);

        // 1. Seed header
        int ySd = secSeedY - scrollPx;
        g.horizontalLine(vpX, vpX + contentW - 1, ySd - 5, UiTheme.borderSubtle());
        g.text(font, label("modal.section_seed"), vpX, ySd + 2, UiTheme.textPrimary(), false);
        g.text(font, font.plainSubstrByWidth(label("modal.seed_desc").getString(), contentW),
                vpX, ySd + 14, UiTheme.textMuted(), false);

        // 2. Events header
        int yEv = secEventsY - scrollPx;
        g.horizontalLine(vpX, vpX + contentW - 1, yEv - 5, UiTheme.borderSubtle());
        g.text(font, label("modal.section_events"), vpX, yEv + 2, UiTheme.textPrimary(), false);
        Component evStatus = SoloLobbyViews.eventStatusLabel(cfg.eventMask() != 0, cfg.eventMask());
        g.text(font, evStatus, vpX + contentW - font.width(evStatus), yEv + 2,
                cfg.eventMask() != 0 ? UiTheme.accent() : UiTheme.textDim(), false);
        g.text(font, font.plainSubstrByWidth(label("modal.events_sub").getString(), contentW),
                vpX, yEv + 14, UiTheme.textMuted(), false);

        // 3. Multiplayer header (only when 2+ players)
        if (showMpSection) {
            int yMp = secMpY - scrollPx;
            g.horizontalLine(vpX, vpX + contentW - 1, yMp - 5, UiTheme.borderSubtle());
            g.text(font, label("mp.section_title"), vpX, yMp + 2, UiTheme.textDim(), false);
        }

        for (ScrollControl sc : controls) {
            sc.widget.extractRenderState(g, vpMx, vpMy, partialTick);
        }
        g.disableScissor();

        if (max > 0) {
            UiDraw.scrollbar(g, vpX + vpW - 3, vpY + 2, vpH - 4, scroll, max, vpH);
        }

        for (FlatButton btn : fixedButtons) btn.extractRenderState(g, mouseX, mouseY, partialTick);

        if (inVp) {
            for (ScrollControl sc : controls) {
                if (sc.widget instanceof FlatButton btn && btn.containsPoint(mouseX, mouseY) && btn.hoverNote() != null) {
                    g.setTooltipForNextFrame(font, btn.hoverNote(), mouseX, mouseY);
                    return;
                }
                if (sc.widget instanceof FlatRangeSlider slider && slider.containsPoint(mouseX, mouseY) && slider.hoverNote() != null) {
                    g.setTooltipForNextFrame(font, slider.hoverNote(), mouseX, mouseY);
                    return;
                }
            }
        }
        for (FlatButton btn : fixedButtons) {
            if (btn.containsPoint(mouseX, mouseY) && btn.hoverNote() != null) {
                g.setTooltipForNextFrame(font, btn.hoverNote(), mouseX, mouseY);
                return;
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isClosing()) return true;
        for (FlatButton btn : fixedButtons) {
            if (btn.mouseClicked(event, doubleClick)) return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && insideViewport(event.x(), event.y())) {
            syncScrollPositions();
            for (ScrollControl sc : controls) {
                if (sc.widget.mouseClicked(event, doubleClick)) {
                    activeDragWidget = sc.widget;
                    if (seedField != null && sc.widget != seedField) seedField.setFocused(false);
                    return true;
                }
            }
        }
        if (seedField != null) seedField.setFocused(false);
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (isClosing()) return true;
        if (activeDragWidget != null && activeDragWidget.mouseDragged(event, dx, dy)) return true;
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (isClosing()) return true;
        if (activeDragWidget != null) {
            AbstractWidget w = activeDragWidget;
            activeDragWidget = null;
            if (w.mouseReleased(event)) return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (isClosing()) return true;
        int max = maxScroll();
        if (max > 0 && insideViewport(mouseX, mouseY)) {
            targetScroll = Math.clamp(targetScroll - (float) (scrollY * 24.0), 0.0f, max);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (isClosing()) return true;
        if (event.key() == InputConstants.KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (seedField != null && seedField.isFocused()) return seedField.keyPressed(event);
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (isClosing()) return true;
        if (seedField != null && seedField.isFocused()) return seedField.charTyped(event);
        return super.charTyped(event);
    }

    private void syncScrollPositions() {
        int s = Math.round(scroll);
        for (ScrollControl sc : controls) {
            sc.widget.setY(sc.baseY - s);
        }
    }

    private int maxScroll() {
        return Math.max(0, totalContentH - vpH);
    }

    private boolean insideViewport(double mx, double my) {
        return mx >= vpX && mx < vpX + vpW && my >= vpY && my < vpY + vpH;
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("earthgps.solo." + key, args);
    }
}
