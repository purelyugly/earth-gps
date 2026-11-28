package com.earthgps.client.ui;

import net.minecraft.network.chat.Component;

import com.earthgps.http.WikiImageCredit;

import com.earthgps.net.HubActionPayload;
import com.earthgps.net.HubStatePayload;
import com.earthgps.net.SearchResultsPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class HubNavigateTab implements HubTab {
    private static final int ROUTE_CARD_H = 70;
    private static final int LOC_CARD_H = 74;
    private static final int QUICK_CARD_H = 54;
    private static final int CARD_GAP = 8;
    private static final int ZONE_ROW_H = 24;
    private static final int ZONE_ROW_GAP = 4;

    private record ScrollBtn(FlatButton button, int baseY) {}

    private final UiMotionStore buttonMotion = new UiMotionStore();
    private final SearchResultList results = new SearchResultList();
    private final List<ScrollBtn> scrollButtons = new ArrayList<>();
    private FlatTextField queryField;
    private String savedQuery = "";
    private Runnable rebuildCallback;
    private int listX, listY, listW, listH;
    private int viewX, viewY, viewW, viewH, cardW, totalContentH;
    private float scroll = 0.0f;
    private float targetScroll = 0.0f;
    private long copiedUntilNs = 0L;

    void setRebuildCallback(Runnable rebuildCallback) {
        this.rebuildCallback = rebuildCallback;
    }

    void applyResults(SearchResultsPayload payload) {
        if (payload.query() != null && !payload.query().isBlank()) {
            this.savedQuery = payload.query();
        }
        if (payload.loading()) {
            results.startSearch();
        } else {
            results.apply(payload);
        }
    }

    @Override
    public void init(Host host, int x, int y, int w, int h) {
        scrollButtons.clear();
        int btnW = 68;
        queryField = host.addControl(new FlatTextField(
                host.font(), x, y, w - btnW - 6, 20,
                UiTheme.ICON.SEARCH, host.txt("hub.nav.placeholder")));
        queryField.setValue(savedQuery);
        queryField.setResponder(v -> savedQuery = v);

        host.addFlat(new FlatButton(x + w - btnW, y, btnW, 20, host.txt("hub.nearby.find"),
                () -> submitSearch(host))
                .accent(UiTheme::accent)
                .primary(true));

        if (results.isActive()) {
            host.addFlat(new FlatButton(x + w - 72, y + 28, 72, 20, host.txt("hub.search.back"),
                    () -> {
                        if (results.isConfirmingGen()) {
                            results.clearPendingGen();
                        } else {
                            results.clear();
                        }
                        if (rebuildCallback != null) rebuildCallback.run();
                    })
                    .icon(UiTheme.ICON.BACK, 12));
            listX = x;
            listY = y + 52;
            listW = w;
            listH = Math.max(72, h - 52);
            results.initControls(host, listX, listY, listW, listH);
            return;
        }

        HubStatePayload s = host.state();
        this.viewX = x;
        this.viewY = y + 28;
        this.viewW = w;
        this.viewH = Math.max(64, h - 28);

        List<HubStatePayload.ZoneEntry> zones = s.zones();
        int zonesCardH = zones.isEmpty() ? 0 : (26 + zones.size() * ZONE_ROW_H + Math.max(0, zones.size() - 1) * ZONE_ROW_GAP);
        this.totalContentH = ROUTE_CARD_H + CARD_GAP + LOC_CARD_H + CARD_GAP + QUICK_CARD_H
                + (zonesCardH > 0 ? (CARD_GAP + zonesCardH) : 0);

        int maxScroll = maxScroll();
        targetScroll = Math.clamp(targetScroll, 0.0f, maxScroll);
        scroll = Math.clamp(scroll, 0.0f, maxScroll);
        this.cardW = maxScroll > 0 ? (w - 6) : w;

        int pad = 0;
        int innerW = cardW;
        int routeSecY = viewY;
        addScrollBtn(new FlatButton(x, routeSecY + 44, cardW, 20,
                Component.translatable("earthgps.sources.navigation"), () -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.gui.setScreen(new SourceCreditsScreen(mc.gui.screen(), "", WikiImageCredit.EMPTY));
                }), routeSecY + 44);
        if (!s.activeRouteDest().isEmpty()) {
            addScrollBtn(new FlatButton(x + cardW - pad - 82, routeSecY + 18, 82, 20, host.txt("hub.nav.clear"),
                    () -> host.send(HubActionPayload.simple(HubActionPayload.Action.CLEAR_ROUTE), false))
                    .icon(UiTheme.ICON.CLOSE, 12)
                    .accent(UiTheme.danger()), routeSecY + 18);
        }

        int locY = routeSecY + ROUTE_CARD_H + CARD_GAP;
        boolean recentlyCopied = System.nanoTime() < copiedUntilNs;
        int copyW = copyButtonWidth(host);
        addScrollBtn(new FlatButton(x + cardW - pad - copyW, locY + 46, copyW, 20,
                host.txt(recentlyCopied ? "hub.nav.copied" : "hub.nav.copy"),
                () -> copyCoords(s))
                .icon(recentlyCopied ? UiTheme.ICON.CHECK : UiTheme.ICON.MAP_PIN, 12)
                .accent(recentlyCopied ? UiTheme.success() : 0)
                .selected(recentlyCopied)
                .showAccentBar(false), locY + 46);

        int quickY = locY + LOC_CARD_H + CARD_GAP;
        addScrollBtn(new FlatButton(x + pad, quickY + 24, innerW, 22, host.txt("hub.nav.random"),
                () -> host.send(HubActionPayload.simple(HubActionPayload.Action.RANDOM_LOCATION), true))
                .icon(UiTheme.ICON.SHUFFLE, 12)
                .hoverNote(host.txt("hub.nav.random_hint")), quickY + 24);

        if (!zones.isEmpty() && s.isOp()) {
            int zonesY = quickY + QUICK_CARD_H + CARD_GAP;
            int goW = Math.max(66, host.font().width(host.txt("hub.nav.zone_go")) + 24);
            for (int i = 0; i < zones.size(); i++) {
                HubStatePayload.ZoneEntry z = zones.get(i);
                int ry = zonesY + 20 + i * (ZONE_ROW_H + ZONE_ROW_GAP);
                int by = ry + 2;
                addScrollBtn(new FlatButton(x + cardW - goW - 2, by, goW, 20, host.txt("hub.nav.zone_go"),
                        () -> host.send(HubActionPayload.withCoords(
                                HubActionPayload.Action.TELEPORT_COORDS, z.name(), z.centerLat(), z.centerLon()), true))
                        .icon(UiTheme.ICON.TARGET, 12)
                        .accent(UiTheme::accent)
                        .hoverNote(host.txt("hub.nav.zone_go_hint")), by);
            }
        }

        syncButtonPositions();
    }

    @Override
    public void render(Host host, GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float dt) {
        if (results.isActive()) {
            g.text(host.font(), host.txt("hub.search.results"), x, y + 34, UiTheme.textMuted(), false);
            results.render(host, g, listX, listY, listW, listH, mouseX, mouseY, dt);
            return;
        }

        if (copiedUntilNs > 0L && System.nanoTime() >= copiedUntilNs) {
            copiedUntilNs = 0L;
            if (rebuildCallback != null) rebuildCallback.run();
        }

        int maxScroll = maxScroll();
        targetScroll = Math.clamp(targetScroll, 0.0f, maxScroll);
        scroll = UiAnim.approach(scroll, targetScroll, 18.0f, dt);
        int scrollPx = Math.round(scroll);
        syncButtonPositions();

        boolean inView = insideView(mouseX, mouseY);
        int effMouseX = inView ? mouseX : -1000;
        int effMouseY = inView ? mouseY : -1000;

        HubStatePayload s = host.state();
        boolean showBg = ClientUiConfig.menuShowBackground();
        boolean showBorder = ClientUiConfig.menuShowBorder();
        float menuAlpha = ClientUiConfig.menuOpacity();
        boolean shadow = UiDraw.menuTextShadow();

        g.enableScissor(viewX, viewY, viewX + viewW, viewY + viewH);

        int routeSecY = viewY - scrollPx;
        g.text(host.font(), host.txt("hub.nav.active_route"), x, routeSecY + 6, UiTheme.textPrimary(), shadow);
        if (!s.activeRouteDest().isEmpty()) {
            g.fill(x, routeSecY + 26, x + 5, routeSecY + 31, UiTheme.success());
            String dest = host.font().plainSubstrByWidth(s.activeRouteDest(), cardW - 100);
            g.text(host.font(), dest, x + 10, routeSecY + 24, UiTheme.textPrimary(), shadow);
        } else {
            g.text(host.font(), host.txt("hub.nav.no_route"), x, routeSecY + 24, UiTheme.textDim(), shadow);
        }

        int locY = routeSecY + ROUTE_CARD_H + CARD_GAP;
        UiDraw.sectionPanel(g, x, locY, cardW, LOC_CARD_H);
        g.text(host.font(), host.txt("hub.nav.current_pos"), x, locY + 7, UiTheme.textPrimary(), shadow);

        String addr = !s.currentAddress().isBlank()
                ? s.currentAddress()
                : host.txt("hub.nav.address_unknown").getString();
        String clippedAddr = host.font().plainSubstrByWidth(addr, cardW);
        g.text(host.font(), clippedAddr, x, locY + 24,
                s.currentAddress().isBlank() ? UiTheme.textDim() : UiTheme.textPrimary(), shadow);

        int copyW = copyButtonWidth(host);
        String gps = String.format(Locale.US, "%.5f, %.5f", s.lat(), s.lon());
        int chipW = Math.max(48, cardW - copyW - 6);
        UiDraw.cutPanel(g, x, locY + 46, chipW, 20,
                showBg ? UiAnim.scaleAlpha(UiTheme.bgChip(), menuAlpha) : 0,
                showBorder ? UiTheme.borderSubtle() : 0);
        UiDraw.icon(g, UiTheme.ICON.MAP_PIN, x + 5, locY + 50, 12, UiTheme.accent());
        String clippedGps = host.font().plainSubstrByWidth(gps, Math.max(24, chipW - 26));
        g.text(host.font(), clippedGps, x + 20, locY + 52, UiTheme.accent(), shadow);

        int quickY = locY + LOC_CARD_H + CARD_GAP;
        UiDraw.sectionPanel(g, x, quickY, cardW, QUICK_CARD_H);
        g.text(host.font(), host.txt("hub.nav.quick"), x, quickY + 7, UiTheme.textPrimary(), shadow);

        List<HubStatePayload.ZoneEntry> zones = s.zones();
        if (!zones.isEmpty()) {
            int zonesY = quickY + QUICK_CARD_H + CARD_GAP;
            int zonesCardH = 26 + zones.size() * ZONE_ROW_H + Math.max(0, zones.size() - 1) * ZONE_ROW_GAP;
            UiDraw.sectionPanel(g, x, zonesY, cardW, zonesCardH);
            g.text(host.font(), host.txt("hub.nav.zones_title"), x, zonesY + 6, UiTheme.textPrimary(), shadow);

            int goW = s.isOp() ? (Math.max(66, host.font().width(host.txt("hub.nav.zone_go")) + 24) + 8) : 0;
            int rowX = x;
            int rowW = cardW;
            for (int i = 0; i < zones.size(); i++) {
                HubStatePayload.ZoneEntry z = zones.get(i);
                int ry = zonesY + 20 + i * (ZONE_ROW_H + ZONE_ROW_GAP);
                UiDraw.cutPanel(g, rowX, ry, rowW, ZONE_ROW_H,
                        showBg ? UiAnim.scaleAlpha(UiTheme.bgButton(), menuAlpha) : 0,
                        showBorder ? UiTheme.borderSubtle() : 0);
                UiDraw.icon(g, UiTheme.ICON.MAP, rowX + 6, ry + 6, 12, UiTheme.accent());

                String segStr = z.segments() > 0 ? host.txt("hub.nav.zone_segments", z.segments()).getString() : "";
                int segW = segStr.isEmpty() ? 0 : (host.font().width(segStr) + 8);
                int nameMaxW = Math.max(36, rowW - 24 - goW - segW - 6);
                String clippedName = host.font().plainSubstrByWidth(z.name(), nameMaxW);
                g.text(host.font(), clippedName, rowX + 22, ry + 8, UiTheme.textPrimary(), shadow);
                if (!segStr.isEmpty()) {
                    int segX = rowX + 22 + host.font().width(clippedName) + 6;
                    g.text(host.font(), segStr, segX, ry + 8, UiTheme.textDim(), shadow);
                }
            }
        }

        for (ScrollBtn sb : scrollButtons) {
            sb.button.extractRenderState(g, effMouseX, effMouseY, 0.0f);
            if (inView && sb.button.containsPoint(mouseX, mouseY) && sb.button.hoverNote() != null) {
                host.setHoverNote(sb.button.hoverNote());
            }
        }

        g.disableScissor();

        if (maxScroll > 0) {
            UiDraw.scrollbar(g, viewX + viewW - 3, viewY + 2, viewH - 4, scroll, maxScroll, viewH);
        }
    }

    private void addScrollBtn(FlatButton button, int baseY) {
        button.motion(buttonMotion.button((button.getX() - viewX) + ":" + (baseY - viewY)));
        scrollButtons.add(new ScrollBtn(button, baseY));
    }

    private void syncButtonPositions() {
        int s = Math.round(scroll);
        for (ScrollBtn sb : scrollButtons) {
            sb.button.setY(sb.baseY - s);
        }
    }

    private int maxScroll() {
        return Math.max(0, totalContentH - viewH);
    }

    private boolean insideView(double mx, double my) {
        return mx >= viewX && mx < viewX + viewW && my >= viewY && my < viewY + viewH;
    }

    private static int copyButtonWidth(Host host) {
        int textW = Math.max(
                host.font().width(host.txt("hub.nav.copy")),
                host.font().width(host.txt("hub.nav.copied")));
        return Math.max(94, textW + 28);
    }

    private void copyCoords(HubStatePayload s) {
        String text = String.format(Locale.US, "%.6f, %.6f", s.lat(), s.lon());
        Minecraft.getInstance().keyboardHandler.setClipboard(text);
        copiedUntilNs = System.nanoTime() + 2_000_000_000L;
        if (rebuildCallback != null) rebuildCallback.run();
    }

    @Override
    public boolean mouseClicked(Host host, double mouseX, double mouseY, int button) {
        if (results.isActive()) {
            return results.mouseClicked(host, listX, listY, listW, listH, mouseX, mouseY, button, rebuildCallback);
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT || !insideView(mouseX, mouseY)) return false;
        syncButtonPositions();
        MouseButtonEvent event = new MouseButtonEvent(mouseX, mouseY, new MouseButtonInfo(button, 0));
        for (ScrollBtn sb : scrollButtons) {
            if (sb.button.mouseClicked(event, false)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(Host host, double mouseX, double mouseY, double scrollY) {
        if (results.isActive()) {
            return results.mouseScrolled(listX, listY, listW, listH, mouseX, mouseY, scrollY);
        }
        if (!insideView(mouseX, mouseY)) return false;
        int max = maxScroll();
        if (max <= 0) return false;
        targetScroll = Math.clamp(targetScroll - (float) (scrollY * 22.0), 0.0f, max);
        return true;
    }

    @Override
    public boolean keyPressed(Host host, int keyCode, int scanCode, int modifiers) {
        if (queryField != null && queryField.isFocused()
                && (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER)) {
            submitSearch(host);
            return true;
        }
        return false;
    }

    private void submitSearch(Host host) {
        String q = queryField != null ? queryField.getValue().trim() : "";
        if (q.isEmpty()) return;
        results.startSearch();
        if (rebuildCallback != null) rebuildCallback.run();
        host.send(HubActionPayload.withText(HubActionPayload.Action.SEARCH_ADDRESS, q), false);
    }
}
