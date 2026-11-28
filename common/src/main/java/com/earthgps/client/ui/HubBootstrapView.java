package com.earthgps.client.ui;

import com.earthgps.client.ClientArnisSetup;
import com.earthgps.net.HubActionPayload;
import com.earthgps.net.HubStatePayload;
import com.earthgps.net.SearchResultsPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

final class HubBootstrapView {
    private static final int ROW_H = 24;
    private static final int[] START_SPANS = {1, 3, 6, 9};
    private static final String[] START_SIZE_KEYS = {"small", "medium", "large", "huge"};

    private final Runnable rebuildCallback;
    private FlatTextField queryField;
    private String lastQuery = "";
    private boolean searching = false;
    private String searchError = "";
    private List<SearchResultsPayload.Entry> results = List.of();
    private int selectedIdx = -1;
    private int scrollOffset = 0;
    private int startSpanIdx = 0;
    private int listX, listY, listW, listH;

    HubBootstrapView(Runnable rebuildCallback) {
        this.rebuildCallback = rebuildCallback;
    }

    void applyResults(SearchResultsPayload payload) {
        this.searching = false;
        this.searchError = payload.errorMessage() != null ? payload.errorMessage() : "";
        this.results = payload.entries();
        this.scrollOffset = 0;
        this.selectedIdx = results.isEmpty() ? -1 : 0;
    }

    void init(HubTab.Host host, int x, int y, int w, int h) {
        HubStatePayload s = host.state();
        if (!s.supportsBootstrap()) {
            return;
        }
        if (!s.arnisAvailable()) {
            initArnisMissing(host, x, y, w, h);
        } else {
            initWorldStart(host, x, y, w, h);
        }
    }

    private void initArnisMissing(HubTab.Host host, int x, int y, int w, int h) {
        int btnY = y + h - 38;
        int gap = 6;
        int btnW = (w - gap * 3) / 4;
        int lastW = w - (btnW + gap) * 3;
        host.addFlat(new FlatButton(x, btnY, btnW, 24, host.txt("hub.world.download"),
                ClientArnisSetup::openDownloadPage)
                .icon(UiTheme.ICON.ARROW_DOWN, 12)
                .accent(UiTheme::accent)
                .primary(true)
                .hoverNote(host.txt("hub.world.download_hint")));
        host.addFlat(new FlatButton(x + btnW + gap, btnY, btnW, 24, host.txt("hub.world.browse"),
                () -> ClientArnisSetup.browseAndSelectExecutable(null))
                .icon(UiTheme.ICON.TOOLS, 12)
                .hoverNote(host.txt("hub.world.browse_hint")));
        host.addFlat(new FlatButton(x + (btnW + gap) * 2, btnY, btnW, 24, host.txt("hub.world.folder"),
                ClientArnisSetup::openLocalFolder)
                .icon(UiTheme.ICON.MAP, 12)
                .hoverNote(host.txt("hub.world.folder_hint")));
        host.addFlat(new FlatButton(x + (btnW + gap) * 3, btnY, lastW, 24, host.txt("hub.world.check"),
                ClientArnisSetup::triggerRecheck)
                .icon(UiTheme.ICON.REFRESH, 12));
    }

    private void initWorldStart(HubTab.Host host, int x, int y, int w, int h) {
        HubStatePayload s = host.state();
        int searchBtnW = 64;
        queryField = new FlatTextField(host.font(), x, y, w - searchBtnW - 6, 20,
                UiTheme.ICON.SEARCH, host.txt("bootstrap.search_placeholder"));
        queryField.setValue(lastQuery);
        queryField.setResponder(v -> lastQuery = v);
        host.addControl(queryField);

        host.addFlat(new FlatButton(x + w - searchBtnW, y, searchBtnW, 20, host.txt("hub.nearby.find"),
                () -> triggerSearch(host))
                .accent(UiTheme::accent)
                .primary(true));

        listX = x;
        listY = y + 28;
        listW = w;
        listH = Math.max(44, h - 154);

        int sizeY = listY + listH + 6;
        FlatRangeSlider sizeSlider = new FlatRangeSlider(
                x, sizeY, w, 20,
                host.txt("area_menu.size_section"),
                0, START_SPANS.length - 1, 1, startSpanIdx,
                idx -> {
                    int clamped = Math.clamp(idx, 0, START_SPANS.length - 1);
                    int blocks = START_SPANS[clamped] * 384;
                    return host.txt("area_menu.size." + START_SIZE_KEYS[clamped]).getString() + " · " + blocks + "×" + blocks;
                },
                idx -> startSpanIdx = Math.clamp(idx, 0, START_SPANS.length - 1)
        ).onLiveChange(idx -> startSpanIdx = Math.clamp(idx, 0, START_SPANS.length - 1));
        host.addControl(sizeSlider);

        int genY = sizeY + 26;
        GenSettingsBar.addControls(host, x, genY + 18, w, s.isOp());

        int ctaY = y + h - 22;
        boolean canStart = s.isOp() && !s.arnisBusy() && selectedIdx >= 0 && selectedIdx < results.size();
        FlatButton startBtn = new FlatButton(x, ctaY, w, 22, host.txt("bootstrap.create_btn"),
                () -> startGeneration(host))
                .icon(UiTheme.ICON.CHECK, 12)
                .accent(UiTheme.success())
                .primary(true);
        startBtn.active = canStart;
        if (!s.isOp()) {
            startBtn.hoverNote(host.txt("menu.explore.expand.need_op"));
        }
        host.addFlat(startBtn);
    }

    void render(HubTab.Host host, GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, String dropMsg, int dropCol) {
        HubStatePayload s = host.state();
        if (!s.supportsBootstrap()) {
            renderWrongWorldType(host, g, x, y, w, h);
            return;
        }
        if (!s.arnisAvailable()) {
            renderArnisMissing(host, g, x, y, w, h, dropMsg, dropCol);
        } else {
            renderWorldStart(host, g, x, y, w, h, mouseX, mouseY);
        }
    }

    private void renderWrongWorldType(HubTab.Host host, GuiGraphicsExtractor g, int x, int y, int w, int h) {
        boolean shadow = UiDraw.menuTextShadow();
        int cx = x + w / 2;
        int cy = y + h / 2 - 32;
        UiDraw.icon(g, UiTheme.ICON.MAP, cx - 12, cy, 24, UiTheme.warning());

        Component title = host.txt("bootstrap.wrong_world_title");
        g.text(host.font(), title, cx - host.font().width(title) / 2, cy + 32, UiTheme.textPrimary(), shadow);

        Component sub1 = host.txt("bootstrap.wrong_world_sub1");
        g.text(host.font(), sub1, cx - host.font().width(sub1) / 2, cy + 48, UiTheme.textMuted(), shadow);

        Component sub2 = host.txt("bootstrap.wrong_world_sub2");
        g.text(host.font(), sub2, cx - host.font().width(sub2) / 2, cy + 60, UiTheme.textDim(), shadow);
    }

    private void renderArnisMissing(
            HubTab.Host host, GuiGraphicsExtractor g, int x, int y, int w, int h, String dropMsg, int dropCol
    ) {
        boolean shadow = UiDraw.menuTextShadow();
        int dropH = h - 46;

        int cx = x + w / 2;
        int cy = y + dropH / 2 - 36;
        UiDraw.icon(g, UiTheme.ICON.ARROW_DOWN, cx - 12, cy, 24, UiTheme.accent());

        Component title = host.txt("bootstrap.drop_title");
        g.text(host.font(), title, cx - host.font().width(title) / 2, cy + 30, UiTheme.textPrimary(), shadow);

        Component sub = host.txt("bootstrap.drop_sub");
        g.text(host.font(), sub, cx - host.font().width(sub) / 2, cy + 44, UiTheme.textMuted(), shadow);

        Path folder = ClientArnisSetup.localArnisFolder();
        String pathStr = folder != null ? folder.toString() : "config/earthgps/arnis";
        String clippedPath = host.font().plainSubstrByWidth(pathStr, w - 28);
        int chipW = host.font().width(clippedPath) + 12;
        int chipX = cx - chipW / 2;
        UiDraw.cutPanel(g, chipX, cy + 58, chipW, 16, UiTheme.bgChip(), UiTheme.borderSubtle());
        g.text(host.font(), clippedPath, chipX + 6, cy + 62, UiTheme.textDim(), shadow);

        if (dropMsg != null && !dropMsg.isBlank()) {
            String clipped = host.font().plainSubstrByWidth(dropMsg, w - 16);
            g.text(host.font(), clipped, cx - host.font().width(clipped) / 2, y + h - 10, dropCol, shadow);
        }
    }

    private void renderWorldStart(HubTab.Host host, GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY) {
        boolean shadow = UiDraw.menuTextShadow();

        if (searching) {
            Component msg = host.txt("hub.search.loading");
            g.text(host.font(), msg, listX + (listW - host.font().width(msg)) / 2,
                    listY + listH / 2 - 4, UiTheme.textMuted(), false);
        } else if (!searchError.isBlank()) {
            String clipped = host.font().plainSubstrByWidth(searchError, listW - 16);
            g.text(host.font(), clipped, listX + (listW - host.font().width(clipped)) / 2,
                    listY + listH / 2 - 4, UiTheme.warning(), false);
        } else if (results.isEmpty()) {
            String hint = host.font().plainSubstrByWidth(host.txt("bootstrap.search_hint").getString(), listW - 16);
            g.text(host.font(), hint, listX + (listW - host.font().width(hint)) / 2,
                    listY + listH / 2 - 4, UiTheme.textDim(), false);
        } else {
            int visible = Math.max(1, (listH - 4) / ROW_H);
            int maxOff = Math.max(0, results.size() - visible);
            scrollOffset = Math.clamp(scrollOffset, 0, maxOff);
            for (int i = 0; i < visible && (i + scrollOffset) < results.size(); i++) {
                int idx = i + scrollOffset;
                SearchResultsPayload.Entry e = results.get(idx);
                int ry = listY + 2 + i * ROW_H;
                boolean sel = idx == selectedIdx;
                boolean hov = mouseX >= listX && mouseX < listX + listW && mouseY >= ry && mouseY < ry + ROW_H - 1;
                boolean pressed = hov && UiCursor.isLeftMouseDown();
                if (hov) {
                    UiCursor.requestPointer();
                }
                int bg = pressed ? UiColors.mix(UiTheme.bgInput(), UiTheme.accent(), 0.22f)
                        : sel ? UiTheme.bgButtonHover() : hov ? UiTheme.bgButton() : 0x00000000;
                int border = (sel || pressed) ? UiTheme.accent() : UiTheme.borderSubtle();
                if (sel || hov) {
                    UiDraw.cutPanel(g, listX, ry, listW, ROW_H - 1, bg, border);
                }
                if (sel) {
                    g.fill(listX + 1, ry + 1, listX + 3, ry + ROW_H - 2, UiTheme.accent());
                }
                UiDraw.icon(g, sel ? UiTheme.ICON.CHECK : UiTheme.ICON.MAP_PIN,
                        listX + 6, ry + 6, 12, sel ? UiTheme.accent() : UiTheme.textDim());

                String coords = String.format(Locale.US, "%.4f, %.4f", e.lat(), e.lon());
                int cw = host.font().width(coords);
                int titleMax = Math.max(40, listW - 32 - cw);
                String title = host.font().plainSubstrByWidth(e.title(), titleMax);
                g.text(host.font(), title, listX + 22, ry + 8,
                        sel ? UiTheme.textPrimary() : UiTheme.textMuted(), false);
                g.text(host.font(), coords, listX + listW - cw - 6, ry + 8, UiTheme.textDim(), false);
            }
        }

        int genY = listY + listH + 32;
        UiDraw.sectionPanel(g, x, genY, w, 66);
        g.text(host.font(), host.txt("hub.gen.title"), x, genY + 5, UiTheme.textMuted(), shadow);
    }

    boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT || results.isEmpty()) return false;
        if (mouseX < listX || mouseX >= listX + listW || mouseY < listY + 2 || mouseY >= listY + listH - 2) {
            return false;
        }
        int row = (int) ((mouseY - (listY + 2)) / ROW_H);
        int idx = scrollOffset + row;
        if (idx >= 0 && idx < results.size()) {
            selectedIdx = idx;
            rebuildCallback.run();
            return true;
        }
        return false;
    }

    boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (results.isEmpty()) return false;
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH) {
            int visible = Math.max(1, (listH - 4) / ROW_H);
            int maxOff = Math.max(0, results.size() - visible);
            scrollOffset = Math.clamp(scrollOffset - (int) Math.signum(scrollY), 0, maxOff);
            return true;
        }
        return false;
    }

    boolean keyPressed(HubTab.Host host, int keyCode) {
        if (queryField != null && queryField.isFocused()
                && (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER)) {
            triggerSearch(host);
            return true;
        }
        return false;
    }

    private void triggerSearch(HubTab.Host host) {
        String q = lastQuery != null ? lastQuery.trim() : "";
        if (q.isEmpty()) return;
        searching = true;
        searchError = "";
        results = List.of();
        selectedIdx = -1;
        host.send(HubActionPayload.withText(HubActionPayload.Action.SEARCH_ADDRESS, q), false);
    }

    private void startGeneration(HubTab.Host host) {
        if (selectedIdx < 0 || selectedIdx >= results.size()) return;
        SearchResultsPayload.Entry e = results.get(selectedIdx);
        int span = START_SPANS[Math.clamp(startSpanIdx, 0, START_SPANS.length - 1)];
        host.send(HubActionPayload.withCoordsInt(
                HubActionPayload.Action.BOOTSTRAP_WORLD, e.title(), span, e.lat(), e.lon()), true);
    }
}
