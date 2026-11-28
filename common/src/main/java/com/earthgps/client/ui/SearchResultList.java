package com.earthgps.client.ui;

import com.earthgps.geo.DistanceCalculator;
import com.mojang.blaze3d.platform.InputConstants;
import com.earthgps.net.HubActionPayload;
import com.earthgps.net.HubStatePayload;
import com.earthgps.net.SearchResultsPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

import java.util.List;
import java.util.Locale;

final class SearchResultList {
    private static final int ROW_H = 32;
    private static final int ROW_GAP = 4;
    private static final int BTN_SIZE = 20;
    private static final int[] GEN_SPANS = {1, 3, 6, 9};
    private static final String[] GEN_SIZE_KEYS = {"small", "medium", "large", "huge"};

    private List<SearchResultsPayload.Entry> entries = List.of();
    private String errorMessage = "";
    private boolean searching = false;
    private float scroll = 0.0f;
    private float targetScroll = 0.0f;
    private SearchResultsPayload.Entry pendingGen = null;
    private int genSpanIdx = 0;

    void startSearch() {
        this.searching = true;
        this.entries = List.of();
        this.errorMessage = "";
        this.scroll = 0.0f;
        this.targetScroll = 0.0f;
        this.pendingGen = null;
    }

    void apply(SearchResultsPayload payload) {
        this.searching = false;
        this.entries = payload.entries();
        this.errorMessage = payload.errorMessage();
        this.scroll = 0.0f;
        this.targetScroll = 0.0f;
        this.pendingGen = null;
    }

    void clear() {
        this.searching = false;
        this.entries = List.of();
        this.errorMessage = "";
        this.scroll = 0.0f;
        this.targetScroll = 0.0f;
        this.pendingGen = null;
    }

    boolean isConfirmingGen() {
        return pendingGen != null;
    }

    void clearPendingGen() {
        this.pendingGen = null;
    }

    void initControls(HubTab.Host host, int x, int y, int w, int h) {
        SearchResultsPayload.Entry entry = this.pendingGen;
        if (entry == null) return;

        FlatRangeSlider sizeSlider = new FlatRangeSlider(
                x, y + 44, w, 20,
                host.txt("area_menu.size_section"),
                0, GEN_SPANS.length - 1, 1, genSpanIdx,
                idx -> {
                    int clamped = Math.clamp(idx, 0, GEN_SPANS.length - 1);
                    int blocks = GEN_SPANS[clamped] * 384;
                    return host.txt("area_menu.size." + GEN_SIZE_KEYS[clamped]).getString() + " · " + blocks + "×" + blocks;
                },
                idx -> genSpanIdx = Math.clamp(idx, 0, GEN_SPANS.length - 1)
        ).onLiveChange(idx -> genSpanIdx = Math.clamp(idx, 0, GEN_SPANS.length - 1));
        host.addControl(sizeSlider);

        FlatButton startBtn = new FlatButton(x, y + h - 24, w, 22, host.txt("hub.search.tpgen"), () -> {
            int span = GEN_SPANS[Math.clamp(genSpanIdx, 0, GEN_SPANS.length - 1)];
            pendingGen = null;
            host.send(HubActionPayload.withCoordsInt(
                    HubActionPayload.Action.TPGEN_COORDS, entry.title(), span, entry.lat(), entry.lon()), true);
        })
                .icon(UiTheme.ICON.CHECK, 12)
                .accent(UiTheme.success())
                .primary(true);
        startBtn.active = host.state().isOp() && !host.state().arnisBusy();
        if (!host.state().isOp()) {
            startBtn.hoverNote(host.txt("menu.explore.expand.need_op"));
        }
        host.addFlat(startBtn);
    }

    boolean isActive() {
        return searching || !entries.isEmpty() || !errorMessage.isEmpty();
    }

    void render(HubTab.Host host, GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float dt) {
        if (pendingGen != null) {
            UiDraw.icon(g, UiTheme.ICON.MAP_PIN, x, y + 8, 12, UiTheme.accent());
            String title = host.font().plainSubstrByWidth(pendingGen.title(), Math.max(40, w - 20));
            g.text(host.font(), title, x + 16, y + 10, UiTheme.textPrimary(), false);

            String coords = String.format(Locale.US, "%.5f, %.5f", pendingGen.lat(), pendingGen.lon());
            String meta = !pendingGen.subtitle().isBlank() ? (coords + " · " + pendingGen.subtitle()) : coords;
            String clippedMeta = host.font().plainSubstrByWidth(meta, w);
            g.text(host.font(), clippedMeta, x, y + 24, UiTheme.textDim(), false);
            g.horizontalLine(x, x + w - 1, y + 36, UiTheme.borderSubtle());
            return;
        }

        if (searching) {
            var comp = host.txt("hub.search.loading");
            int tw = host.font().width(comp);
            g.text(host.font(), comp, x + (w - tw) / 2, y + h / 2 - 4, UiTheme.textMuted(), false);
            return;
        }
        if (!errorMessage.isEmpty()) {
            String clipped = host.font().plainSubstrByWidth(errorMessage, w - 16);
            int tw = host.font().width(clipped);
            g.text(host.font(), clipped, x + (w - tw) / 2, y + h / 2 - 4, UiTheme.textMuted(), false);
            return;
        }
        if (entries.isEmpty()) {
            var comp = host.txt("hub.search.none");
            int tw = host.font().width(comp);
            g.text(host.font(), comp, x + (w - tw) / 2, y + h / 2 - 4, UiTheme.textDim(), false);
            return;
        }

        int maxScroll = maxScroll(h);
        targetScroll = Math.clamp(targetScroll, 0.0f, maxScroll);
        scroll = UiAnim.approach(scroll, targetScroll, 18.0f, dt);

        HubStatePayload state = host.state();
        int innerW = w - (maxScroll > 0 ? 6 : 0);

        g.enableScissor(x, y, x + w, y + h);
        for (int i = 0; i < entries.size(); i++) {
            int ry = y + i * (ROW_H + ROW_GAP) - Math.round(scroll);
            if (ry + ROW_H < y || ry > y + h) continue;
            int rx = x;
            boolean inside = inside(mouseX, mouseY, x, y, w, h);
            boolean rowHover = inside && mouseX >= rx && mouseX < rx + innerW && mouseY >= ry && mouseY < ry + ROW_H;
            UiDraw.cutPanel(g, rx, ry, innerW, ROW_H,
                    rowHover ? UiTheme.bgButtonHover() : UiTheme.bgButton(),
                    rowHover ? UiTheme.borderHover() : UiTheme.borderSubtle());

            SearchResultsPayload.Entry e = entries.get(i);
            boolean canTp = state.isOp() && e.insideWorld();
            boolean canTpGen = state.isOp() && !e.insideWorld() && state.arnisAvailable();
            int btnAreaW = (canTp || canTpGen) ? 52 : 28;
            int textMaxW = Math.max(40, innerW - btnAreaW - 14);

            String title = host.font().plainSubstrByWidth(e.title(), textMaxW);
            g.text(host.font(), title, rx + 8, ry + 6, UiTheme.textPrimary(), false);

            renderMetaLine(host, g, e, rx + 8, ry + 18, textMaxW);

            int btnY = ry + (ROW_H - BTN_SIZE) / 2;
            int rightBtnX = rx + innerW - BTN_SIZE - 6;
            int leftBtnX = rightBtnX - BTN_SIZE - 4;

            if (canTp) {
                drawAction(host, g, leftBtnX, btnY, UiTheme.ICON.FLAG, UiTheme.accent(), inside, mouseX, mouseY, "hub.bookmarks.route");
                drawAction(host, g, rightBtnX, btnY, UiTheme.ICON.TARGET, UiTheme.success(), inside, mouseX, mouseY, "hub.bookmarks.tp");
            } else if (canTpGen) {
                drawAction(host, g, leftBtnX, btnY, UiTheme.ICON.FLAG, UiTheme.accent(), inside, mouseX, mouseY, "hub.bookmarks.route");
                drawAction(host, g, rightBtnX, btnY, UiTheme.ICON.MAP, UiTheme.warning(), inside, mouseX, mouseY, "hub.search.tpgen");
            } else {
                drawAction(host, g, rightBtnX, btnY, UiTheme.ICON.FLAG, UiTheme.accent(), inside, mouseX, mouseY, "hub.bookmarks.route");
            }
        }
        g.disableScissor();

        UiDraw.scrollbar(g, x + w - 3, y + 2, h - 4, scroll, maxScroll, h);
    }

    boolean mouseClicked(HubTab.Host host, int x, int y, int w, int h, double mouseX, double mouseY, int button, Runnable rebuildCallback) {
        if (pendingGen != null) return false;
        if (button != InputConstants.MOUSE_BUTTON_LEFT || entries.isEmpty() || !inside(mouseX, mouseY, x, y, w, h)) return false;
        HubStatePayload state = host.state();
        int maxScroll = maxScroll(h);
        int innerW = w - (maxScroll > 0 ? 6 : 0);

        for (int i = 0; i < entries.size(); i++) {
            int ry = y + i * (ROW_H + ROW_GAP) - Math.round(scroll);
            int rx = x;
            if (mouseY < ry || mouseY >= ry + ROW_H || mouseX < rx || mouseX >= rx + innerW) continue;

            SearchResultsPayload.Entry e = entries.get(i);
            boolean canTp = state.isOp() && e.insideWorld();
            boolean canTpGen = state.isOp() && !e.insideWorld() && state.arnisAvailable();
            int btnY = ry + (ROW_H - BTN_SIZE) / 2;
            int rightBtnX = rx + innerW - BTN_SIZE - 6;
            int leftBtnX = rightBtnX - BTN_SIZE - 4;

            if (canTp) {
                if (hit(mouseX, mouseY, rightBtnX, btnY)) {
                    playClick();
                    host.send(HubActionPayload.withCoords(HubActionPayload.Action.TELEPORT_COORDS, e.title(), e.lat(), e.lon()), true);
                    return true;
                }
                if (hit(mouseX, mouseY, leftBtnX, btnY)) {
                    playClick();
                    host.send(HubActionPayload.withCoords(HubActionPayload.Action.ROUTE_COORDS, e.title(), e.lat(), e.lon()), true);
                    return true;
                }
            } else if (canTpGen) {
                if (hit(mouseX, mouseY, rightBtnX, btnY)) {
                    playClick();
                    pendingGen = e;
                    if (rebuildCallback != null) rebuildCallback.run();
                    return true;
                }
                if (hit(mouseX, mouseY, leftBtnX, btnY)) {
                    playClick();
                    host.send(HubActionPayload.withCoords(HubActionPayload.Action.ROUTE_COORDS, e.title(), e.lat(), e.lon()), true);
                    return true;
                }
            } else if (hit(mouseX, mouseY, rightBtnX, btnY)) {
                playClick();
                host.send(HubActionPayload.withCoords(HubActionPayload.Action.ROUTE_COORDS, e.title(), e.lat(), e.lon()), true);
                return true;
            }
            return false;
        }
        return false;
    }

    boolean mouseScrolled(int x, int y, int w, int h, double mouseX, double mouseY, double scrollY) {
        if (pendingGen != null || !inside(mouseX, mouseY, x, y, w, h)) return false;
        int max = maxScroll(h);
        if (max <= 0) return false;
        targetScroll = Math.clamp(targetScroll - (float) (scrollY * 22.0), 0.0f, max);
        return true;
    }

    private static void renderMetaLine(HubTab.Host host, GuiGraphicsExtractor g, SearchResultsPayload.Entry e, int x, int y, int maxW) {
        StringBuilder base = new StringBuilder();
        if (e.distanceMeters() >= 0.0) {
            base.append(DistanceCalculator.formatLocalized(e.distanceMeters(), host.lang()));
            if (!e.compassKey().isBlank()) {
                base.append(" · ").append(host.txt(e.compassKey()).getString());
            }
        }
        if (!e.subtitle().isBlank()) {
            if (!base.isEmpty()) base.append(" · ");
            base.append(e.subtitle());
            String clipped = host.font().plainSubstrByWidth(base.toString(), maxW);
            g.text(host.font(), clipped, x, y, UiTheme.textDim(), false);
            return;
        }

        boolean showOutside = !e.insideWorld();
        if (!showOutside) {
            String clipped = host.font().plainSubstrByWidth(base.toString(), maxW);
            g.text(host.font(), clipped, x, y, UiTheme.textDim(), false);
            return;
        }

        String outsideTag = host.txt("hub.search.outside_world").getString();
        String sep = base.isEmpty() ? "" : " · ";
        int tagW = host.font().width(outsideTag);
        int sepW = host.font().width(sep);
        int baseAvail = Math.max(0, maxW - tagW - sepW);
        int curX = x;
        if (!base.isEmpty() && baseAvail > 12) {
            String clippedBase = host.font().plainSubstrByWidth(base.toString(), baseAvail);
            g.text(host.font(), clippedBase + sep, curX, y, UiTheme.textDim(), false);
            curX += host.font().width(clippedBase + sep);
        }
        String clippedTag = host.font().plainSubstrByWidth(outsideTag, Math.max(10, x + maxW - curX));
        g.text(host.font(), clippedTag, curX, y, UiTheme.warning(), false);
    }

    private static void drawAction(HubTab.Host host, GuiGraphicsExtractor g, int x, int y, UiTheme.ICON icon, int accent,
                                   boolean listHovered, int mouseX, int mouseY, String tooltipKey) {
        boolean hovered = listHovered && hit(mouseX, mouseY, x, y);
        boolean pressed = hovered && UiCursor.isLeftMouseDown();
        UiButtonPainter.inlineButton(g, x, y, BTN_SIZE, BTN_SIZE, accent, hovered, pressed, true);
        UiDraw.icon(g, icon, x + 4, y + 4, 12, hovered ? accent : UiTheme.textMuted());
        if (hovered) {
            host.setHoverNote(host.txt(tooltipKey));
        }
    }

    private int maxScroll(int listH) {
        int content = entries.isEmpty() ? 0 : (entries.size() * ROW_H + (entries.size() - 1) * ROW_GAP);
        return Math.max(0, content - listH);
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static boolean hit(double mx, double my, int x, int y) {
        return mx >= x && mx < x + BTN_SIZE && my >= y && my < y + BTN_SIZE;
    }

    private static void playClick() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
