package com.earthgps.client.ui;

import com.earthgps.client.ClientArnisSetup;
import com.earthgps.i18n.LangBundle;
import com.earthgps.net.HubActionPayload;
import com.earthgps.net.HubStatePayload;
import com.earthgps.net.SearchResultsPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import com.earthgps.platform.EarthGpsServices;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class EarthGpsHubScreen extends AnimatedScreen implements HubTab.Host {
    private static final LangBundle BUNDLE = new LangBundle();
    private static final int FULL_SIDE_W = 118;
    private static final String[] TAB_KEYS = {
            "hub.tab.navigate", "hub.tab.nearby", "hub.tab.bookmarks", "hub.tab.generate", "hub.tab.world", "hub.tab.settings"
    };
    private static final UiTheme.ICON[] TAB_ICONS = {
            UiTheme.ICON.COMPASS, UiTheme.ICON.MAP_PIN, UiTheme.ICON.BOOKMARK, UiTheme.ICON.MAP, UiTheme.ICON.SUN, UiTheme.ICON.TOOLS
    };

    private final UiMotionStore buttonMotion = new UiMotionStore();
    private final HubNavigateTab navigateTab;
    private final HubNearbyTab nearbyTab;
    private final HubWorldControlsTab worldControlsTab;
    private final HubSettingsTab settingsTab;
    private final HubBootstrapView bootstrapView;
    private final HubTab[] tabs;
    private final List<FlatButton> flatButtons = new ArrayList<>();
    private final List<Renderable> allRenderables = new ArrayList<>();
    private final Set<Renderable> sidebarRenderables = new HashSet<>();

    private HubStatePayload state;
    private int activeTab;
    private FlatButton burgerButton;
    private FlatRangeSlider sidebarFlySlider;
    private float sidebarOpen;
    private int panelX, panelY, panelW, panelH;
    private int sideW, contentX, contentY, contentW, contentH, sidebarDividerY;
    private Component dynamicHoverNote;
    private String dropNotice = "";
    private int dropNoticeColor = UiTheme.textMuted();
    private int dropNoticeTicks = 0;

    private long lastFrameNs = 0L;

    private EarthGpsHubScreen(HubStatePayload payload) {
        super(Component.empty());
        this.state = payload;
        this.sidebarOpen = ClientUiConfig.sidebarCollapsed() ? 0.0f : 1.0f;
        if (!payload.hasWorldConfig()) {
            this.activeTab = ClientUiConfig.lastHubTab() == 5 ? 5 : 3;
        } else if (payload.initialTab() >= 0 && payload.initialTab() < TAB_KEYS.length) {
            this.activeTab = payload.initialTab();
            ClientUiConfig.setLastHubTab(this.activeTab);
        } else {
            this.activeTab = Math.clamp(ClientUiConfig.lastHubTab(), 0, TAB_KEYS.length - 1);
        }
        this.navigateTab = new HubNavigateTab();
        this.navigateTab.setRebuildCallback(this::rebuildWidgets);
        this.nearbyTab = new HubNearbyTab();
        this.nearbyTab.setRebuildCallback(this::rebuildWidgets);
        this.worldControlsTab = new HubWorldControlsTab();
        this.worldControlsTab.setRebuildCallback(this::rebuildWidgets);
        this.settingsTab = new HubSettingsTab();
        this.settingsTab.setRebuildCallback(this::rebuildWidgets);
        this.bootstrapView = new HubBootstrapView(this::rebuildWidgets);
        this.tabs = new HubTab[]{
                navigateTab, nearbyTab, new HubBookmarksTab(), new HubWorldTab(), worldControlsTab, settingsTab
        };
    }

    public static void receive(HubStatePayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (mc.gui.screen() instanceof EarthGpsHubScreen current) {
            current.applyState(payload);
        } else if (payload.openScreen()) {
            mc.gui.setScreen(new EarthGpsHubScreen(payload));
        }
    }

    public static void receiveSearchResults(SearchResultsPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof EarthGpsHubScreen current) {
            if (!current.state.hasWorldConfig() && payload.kind() == SearchResultsPayload.Kind.ADDRESS) {
                current.bootstrapView.applyResults(payload);
            } else if (payload.kind() == SearchResultsPayload.Kind.ADDRESS) {
                current.navigateTab.applyResults(payload);
                current.activeTab = 0;
            } else {
                current.nearbyTab.applyResults(payload);
                current.activeTab = 1;
            }
            current.rebuildWidgets();
        }
    }

    private void applyState(HubStatePayload incoming) {
        boolean hadConfig = this.state != null && this.state.hasWorldConfig();
        this.state = incoming;
        if (!incoming.hasWorldConfig()) {
            if (activeTab != 3 && activeTab != 5) {
                activeTab = 3;
            }
        } else if (!hadConfig) {
            activeTab = incoming.initialTab() >= 0 && incoming.initialTab() < tabs.length
                    ? incoming.initialTab()
                    : Math.clamp(ClientUiConfig.lastHubTab(), 0, tabs.length - 1);
            ClientUiConfig.setLastHubTab(activeTab);
        } else if (incoming.initialTab() >= 0 && incoming.initialTab() < tabs.length) {
            this.activeTab = incoming.initialTab();
            ClientUiConfig.setLastHubTab(this.activeTab);
        }
        rebuildWidgets();
    }

    @Override
    protected void init() {
        flatButtons.clear();
        allRenderables.clear();
        sidebarRenderables.clear();
        sidebarFlySlider = null;
        panelW = Math.min(476, this.width - 16);
        panelH = Math.min(286, this.height - 16);
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        int headerH = 28;
        boolean collapsed = ClientUiConfig.sidebarCollapsed();
        burgerButton = addFlat(new FlatButton(panelX + 4, panelY + 4, 20, 20, Component.empty(), () -> {
            boolean next = !ClientUiConfig.sidebarCollapsed();
            ClientUiConfig.setSidebarCollapsed(next);
            if (burgerButton != null) {
                burgerButton.hoverNote(txt(next ? "hub.sidebar.expand" : "hub.sidebar.collapse"));
            }
        })
                .burgerGlyph(true)
                .quiet(true)
                .accent(UiTheme::accent)
                .hoverNote(txt(collapsed ? "hub.sidebar.expand" : "hub.sidebar.collapse")));

        addFlat(new FlatButton(panelX + panelW - 22, panelY + 6, 16, 16, Component.empty(), this::onClose)
                .icon(UiTheme.ICON.CLOSE, 10)
                .hoverNote(txt("area_menu.cancel")));

        boolean hasWorld = state.hasWorldConfig();
        if (!hasWorld && activeTab != 3 && activeTab != 5) {
            activeTab = 3;
        }

        sideW = Math.round(FULL_SIDE_W * sidebarOpen);
        contentX = panelX + sideW + 12;
        contentY = panelY + headerH + 12;
        contentW = panelW - sideW - 24;
        contentH = panelH - headerH - 24;

        if (sideW > 2) {
            int slideShift = FULL_SIDE_W - sideW;
            int sx = panelX + 8 - slideShift;
            int sw = FULL_SIDE_W - 16;
            boolean sideInteractive = !collapsed && sideW >= FULL_SIDE_W / 2;

            int trailY = panelY + panelH - 26;
            int hudY = trailY - 22;
            int flyY = hudY - 23;
            sidebarDividerY = flyY - 6;

            int tabTop = panelY + headerH + 8;
            int availH = Math.max(TAB_KEYS.length * 18, sidebarDividerY - 4 - tabTop);
            int tabStep = Math.min(25, availH / TAB_KEYS.length);
            int tabH = Math.min(21, Math.max(16, tabStep - 3));
            for (int i = 0; i < TAB_KEYS.length; i++) {
                int idx = i;
                FlatButton tb = new FlatButton(sx, tabTop + i * tabStep, sw, tabH, txt(TAB_KEYS[i]),
                        () -> selectTab(idx))
                        .icon(TAB_ICONS[i], 12)
                        .alignLeft(true)
                        .accent(UiTheme::accent)
                        .quiet(true)
                        .selected(activeTab == i)
                        .showAccentBar(false);
                tb.active = sideInteractive && (hasWorld || i == 3 || i == 5);
                if (hasWorld && i == 2 && !state.bookmarks().isEmpty()) {
                    tb.rightBadge(Component.literal(String.valueOf(state.bookmarks().size())), UiTheme::textDim);
                }
                addSidebarFlat(tb, i);
            }

            sidebarFlySlider = new FlatRangeSlider(
                    sx, flyY, sw, 20,
                    txt("hub.sidebar.flight"),
                    10, 300, 5, state.worldControls().flySpeedTenths(),
                    EarthGpsHubScreen::formatFlySpeed,
                    tenths -> send(HubActionPayload.withTextInt(HubActionPayload.Action.WORLD_SET_FLY_SPEED, "", tenths), false)
            );
            sidebarFlySlider.active = sideInteractive && hasWorld && state.isOp();
            sidebarRenderables.add(sidebarFlySlider);
            addRenderableWidget(sidebarFlySlider);

            FlatButton hudToggle = new FlatButton(sx, hudY, sw, 20, txt("hub.toggle.hud"),
                    () -> send(HubActionPayload.simple(HubActionPayload.Action.TOGGLE_HUD), false))
                    .icon(UiTheme.ICON.EYE, 12)
                    .alignLeft(true)
                    .quiet(true)
                    .toggle(state.autoHudEnabled(), UiTheme::accent)
                    .hoverNote(txt("hub.toggle.hud_hint"));
            hudToggle.active = sideInteractive && hasWorld;
            addSidebarFlat(hudToggle, 100);

            FlatButton trailToggle = new FlatButton(sx, trailY, sw, 20, txt("hub.toggle.trail"),
                    () -> send(HubActionPayload.simple(HubActionPayload.Action.TOGGLE_TRAIL), false))
                    .icon(UiTheme.ICON.FLAG, 12)
                    .alignLeft(true)
                    .quiet(true)
                    .toggle(state.trailEnabled(), UiTheme::accent)
                    .hoverNote(txt("hub.toggle.trail_hint"));
            trailToggle.active = sideInteractive && hasWorld;
            addSidebarFlat(trailToggle, 101);
        }

        if (!hasWorld && activeTab == 3) {
            bootstrapView.init(this, contentX, contentY, contentW, contentH);
        } else {
            tabs[activeTab].init(this, contentX, contentY, contentW, contentH);
        }
    }

    @Override
    protected <T extends GuiEventListener & Renderable & NarratableEntry> T addRenderableWidget(T widget) {
        allRenderables.add(widget);
        return super.addRenderableWidget(widget);
    }

    private void addSidebarFlat(FlatButton button, int slotKey) {
        button.motion(buttonMotion.button("sidebar:" + slotKey));
        flatButtons.add(button);
        sidebarRenderables.add(button);
        addRenderableWidget(button);
    }

    private void selectTab(int idx) {
        if (idx == activeTab || idx < 0 || idx >= tabs.length) return;
        activeTab = idx;
        if (state.hasWorldConfig()) {
            ClientUiConfig.setLastHubTab(idx);
        }
        rebuildWidgets();
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        boolean showBg = ClientUiConfig.menuShowBackground();
        boolean showBorder = ClientUiConfig.menuShowBorder();
        float menuAlpha = ClientUiConfig.menuOpacity();

        long now = System.nanoTime();
        float dt = UiAnim.deltaSeconds(now, lastFrameNs);
        lastFrameNs = now;

        float targetSide = ClientUiConfig.sidebarCollapsed() ? 0.0f : 1.0f;
        sidebarOpen = UiAnim.approach(sidebarOpen, targetSide, 16.0f, dt);
        int animatedSideW = Math.round(FULL_SIDE_W * sidebarOpen);
        if (animatedSideW != sideW) {
            rebuildWidgets();
        }

        int headerH = 28;

        UiDraw.window(g, panelX, panelY, panelW, panelH, headerH);

        UiDraw.icon(g, UiTheme.ICON.COMPASS, panelX + 28, panelY + 8, 12, UiTheme.accent());
        String title = state.hasWorldConfig() ? "EarthGPS" : txt("bootstrap.header").getString();
        g.text(this.font, title, panelX + 44, panelY + 10, UiTheme.textPrimary(), UiDraw.menuTextShadow());

        if (sideW > 1) {
            g.enableScissor(panelX + 1, panelY + headerH + 1, panelX + sideW, panelY + panelH - 1);
            if (showBorder && sideW > 18) {
                int slideShift = FULL_SIDE_W - sideW;
                g.horizontalLine(panelX + 8 - slideShift, panelX + FULL_SIDE_W - 9 - slideShift, sidebarDividerY,
                        UiTheme.borderSubtle());
            }
            for (Renderable renderable : this.allRenderables) {
                if (sidebarRenderables.contains(renderable)) {
                    renderable.extractRenderState(g, mouseX, mouseY, partialTick);
                }
            }
            g.disableScissor();
            if (showBorder) {
                g.verticalLine(panelX + sideW, panelY + headerH, panelY + panelH - 2,
                        UiTheme.borderSubtle());
            }
        }

        dynamicHoverNote = null;
        if (!state.hasWorldConfig() && activeTab == 3) {
            bootstrapView.render(this, g, contentX, contentY, contentW, contentH, mouseX, mouseY,
                    dropNotice, UiAnim.scaleAlpha(dropNoticeColor, UiTheme.renderOpacity()));
        } else {
            tabs[activeTab].render(this, g, contentX, contentY, contentW, contentH, mouseX, mouseY, dt);
        }

        if (state.hasWorldConfig() && !state.isOp() && sidebarFlySlider != null
                && sideW >= FULL_SIDE_W / 2 && sidebarFlySlider.containsPoint(mouseX, mouseY)) {
            dynamicHoverNote = txt("menu.explore.expand.need_op");
        }

        for (Renderable renderable : this.allRenderables) {
            if (!sidebarRenderables.contains(renderable)) {
                renderable.extractRenderState(g, mouseX, mouseY, partialTick);
            }
        }
        if (dynamicHoverNote != null) {
            g.setTooltipForNextFrame(this.font, dynamicHoverNote, mouseX, mouseY);
            return;
        }
        for (FlatButton btn : flatButtons) {
            if (sidebarRenderables.contains(btn) && sideW < FULL_SIDE_W / 2) continue;
            if (btn.containsPoint(mouseX, mouseY) && btn.hoverNote() != null) {
                g.setTooltipForNextFrame(this.font, btn.hoverNote(), mouseX, mouseY);
                break;
            }
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (dropNoticeTicks > 0 && --dropNoticeTicks == 0) {
            dropNotice = "";
        }
    }

    @Override
    public void onFilesDrop(List<Path> packs) {
        if (packs == null || packs.isEmpty()) return;
        dropNotice = txt("bootstrap.drop_installing").getString();
        dropNoticeColor = UiTheme.accent();
        dropNoticeTicks = 200;
        if (state.hasWorldConfig() && activeTab != 3) {
            activeTab = 3;
            rebuildWidgets();
        }
        ClientArnisSetup.installDroppedFiles(packs, res -> {
            String lang = LangBundle.normalizeLang(Minecraft.getInstance().options.languageCode);
            dropNotice = res.version().isBlank()
                    ? BUNDLE.format(lang, res.messageKey())
                    : BUNDLE.format(lang, res.messageKey(), res.version());
            dropNoticeColor = res.ok() ? UiTheme.success() : UiTheme.warning();
            dropNoticeTicks = 120;
            rebuildWidgets();
        });
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isClosing()) return true;
        if (!state.hasWorldConfig() && activeTab == 3) {
            if (bootstrapView.mouseClicked(event.x(), event.y(), event.button())) return true;
            return super.mouseClicked(event, doubleClick);
        }
        if (tabs[activeTab].mouseClicked(this, event.x(), event.y(), event.button())) {
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (isClosing()) return true;
        if ((state.hasWorldConfig() || activeTab != 3) && tabs[activeTab].mouseDragged(this, event.x(), event.y(), event.button(), dragX, dragY)) {
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (isClosing()) return true;
        if ((state.hasWorldConfig() || activeTab != 3) && tabs[activeTab].mouseReleased(this, event.x(), event.y(), event.button())) {
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (isClosing()) return true;
        if (!state.hasWorldConfig() && activeTab == 3) {
            if (bootstrapView.mouseScrolled(mouseX, mouseY, scrollY)) return true;
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
        if (tabs[activeTab].mouseScrolled(this, mouseX, mouseY, scrollY)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (isClosing()) return true;
        if (!state.hasWorldConfig() && activeTab == 3) {
            if (bootstrapView.keyPressed(this, event.key())) return true;
            return super.keyPressed(event);
        }
        if (tabs[activeTab].keyPressed(this, event.key(), event.keycode(), event.modifiers())) {
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public HubStatePayload state() {
        return state;
    }

    @Override
    public Font font() {
        return this.font;
    }

    @Override
    public String lang() {
        return LangBundle.normalizeLang(Minecraft.getInstance().options.languageCode);
    }

    @Override
    public Component txt(String key, Object... args) {
        return Component.literal(BUNDLE.format(lang(), "earthgps." + key, args));
    }

    @Override
    public <T extends GuiEventListener & Renderable & NarratableEntry> T addControl(T widget) {
        return addRenderableWidget(widget);
    }

    @Override
    public FlatButton addFlat(FlatButton button) {
        String scope = button.getY() < panelY + 28 ? "header"
                : (button.getX() < contentX ? "sidebar" : "tab" + activeTab);
        button.motion(buttonMotion.button(scope + ":" + (button.getX() - panelX) + ":" + (button.getY() - panelY)));
        flatButtons.add(button);
        return addRenderableWidget(button);
    }

    private static String formatFlySpeed(int tenths) {
        if (tenths % 10 == 0) {
            return (tenths / 10) + "×";
        }
        return String.format(Locale.US, "%.1f×", tenths / 10.0);
    }

    @Override
    public void send(HubActionPayload payload, boolean closeAfter) {
        if (Minecraft.getInstance().getConnection() == null) return;
        EarthGpsServices.network().sendToServer(payload);
        if (closeAfter) {
            onClose();
        }
    }

    @Override
    public void closeScreen() {
        onClose();
    }

    @Override
    public void setHoverNote(Component note) {
        this.dynamicHoverNote = note;
    }

    @Override
    public String dropNotice() {
        return dropNotice;
    }

    @Override
    public int dropNoticeColor() {
        return UiAnim.scaleAlpha(dropNoticeColor, UiTheme.renderOpacity());
    }
}
