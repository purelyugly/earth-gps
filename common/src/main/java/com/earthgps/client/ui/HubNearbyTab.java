package com.earthgps.client.ui;

import com.earthgps.net.HubActionPayload;
import com.earthgps.net.SearchResultsPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

final class HubNearbyTab implements HubTab {
    private static final int[] RADII = {1000, 2000, 5000};
    private static final String[] GRID_CATEGORIES = {"cafe", "subway", "pharmacy", "park", "shop", "bank"};
    private static final UiTheme.ICON[] GRID_ICONS = {
            UiTheme.ICON.COFFEE, UiTheme.ICON.BUS, UiTheme.ICON.PLUS, UiTheme.ICON.TREE,
            UiTheme.ICON.CART, UiTheme.ICON.COINS
    };

    private final SearchResultList results = new SearchResultList();
    private FlatTextField customField;
    private String savedQuery = "";
    private String activeLabel = "";
    private int selectedRadius = 1000;
    private Runnable rebuildCallback;
    private int listX, listY, listW, listH;

    void setRebuildCallback(Runnable rebuildCallback) {
        this.rebuildCallback = rebuildCallback;
    }

    void applyResults(SearchResultsPayload payload) {
        if (payload.loading()) {
            results.startSearch();
        } else {
            results.apply(payload);
        }
    }

    @Override
    public void init(Host host, int x, int y, int w, int h) {
        int btnW = 68;
        customField = host.addControl(new FlatTextField(
                host.font(), x, y, w - btnW - 6, 20,
                UiTheme.ICON.SEARCH, host.txt("hub.nearby.placeholder")));
        customField.setValue(savedQuery);
        customField.setResponder(v -> savedQuery = v);

        host.addFlat(new FlatButton(x + w - btnW, y, btnW, 20, host.txt("hub.nearby.find"),
                () -> startSearch(host, customField.getValue().trim(), customField.getValue().trim()))
                .accent(UiTheme::accent)
                .primary(true));

        int radY = y + 28;
        int chipW = 44;
        int chipGap = 4;
        int totalChipW = RADII.length * chipW + (RADII.length - 1) * chipGap;
        int startX = x + w - totalChipW;
        String kmUnit = host.txt("hub.nearby.km_unit").getString();
        for (int i = 0; i < RADII.length; i++) {
            int radius = RADII[i];
            String label = (radius / 1000) + " " + kmUnit;
            host.addFlat(new FlatButton(startX + i * (chipW + chipGap), radY, chipW, 20, Component.literal(label),
                    () -> {
                        selectedRadius = radius;
                        if (rebuildCallback != null) rebuildCallback.run();
                    })
                    .accent(UiTheme::accent)
                    .selected(selectedRadius == radius)
                    .showAccentBar(false));
        }

        if (results.isActive()) {
            boolean confirming = results.isConfirmingGen();
            host.addFlat(new FlatButton(x + w - 86, y + 56, 86, 20,
                    host.txt(confirming ? "hub.search.back" : "hub.nearby.categories"),
                    () -> {
                        if (results.isConfirmingGen()) {
                            results.clearPendingGen();
                        } else {
                            results.clear();
                            activeLabel = "";
                        }
                        if (rebuildCallback != null) rebuildCallback.run();
                    })
                    .icon(UiTheme.ICON.BACK, 12));
            listX = x;
            listY = y + 80;
            listW = w;
            listH = Math.max(64, h - 80);
            results.initControls(host, listX, listY, listW, listH);
            return;
        }

        int featuredY = y + 56;
        int cardH = 24;
        Component attrTitle = host.txt("menu.cat.attraction");
        host.addFlat(new FlatButton(x, featuredY, w, cardH, attrTitle,
                () -> startSearch(host, "attraction", attrTitle.getString()))
                .icon(UiTheme.ICON.STAR, 12)
                .alignLeft(true)
                .hoverNote(host.txt("menu.cat.attraction.desc")));

        int gridY = featuredY + cardH + 6;
        int colGap = 6;
        int rowGap = 6;
        int cardW = (w - colGap) / 2;
        for (int i = 0; i < GRID_CATEGORIES.length; i++) {
            String cat = GRID_CATEGORIES[i];
            int col = i % 2;
            int row = i / 2;
            int cx = x + col * (cardW + colGap);
            int cy = gridY + row * (cardH + rowGap);
            Component catTitle = host.txt("menu.cat." + cat);
            host.addFlat(new FlatButton(cx, cy, cardW, cardH, catTitle,
                    () -> startSearch(host, cat, catTitle.getString()))
                    .icon(GRID_ICONS[i], 12)
                    .alignLeft(true)
                    .hoverNote(host.txt("menu.cat." + cat + ".desc")));
        }
    }

    @Override
    public void render(Host host, GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float dt) {
        g.text(host.font(), host.txt("hub.nearby.radius"), x, y + 34, UiTheme.textMuted(), false);
        if (results.isActive()) {
            String header = activeLabel.isBlank() ? host.txt("hub.search.results").getString() : activeLabel;
            String clipped = host.font().plainSubstrByWidth(header, w - 96);
            g.text(host.font(), clipped, x, y + 62, UiTheme.textMuted(), false);
            results.render(host, g, listX, listY, listW, listH, mouseX, mouseY, dt);
        }
    }

    @Override
    public boolean mouseClicked(Host host, double mouseX, double mouseY, int button) {
        if (results.isActive()) {
            return results.mouseClicked(host, listX, listY, listW, listH, mouseX, mouseY, button, rebuildCallback);
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(Host host, double mouseX, double mouseY, double scrollY) {
        if (results.isActive()) {
            return results.mouseScrolled(listX, listY, listW, listH, mouseX, mouseY, scrollY);
        }
        return false;
    }

    @Override
    public boolean keyPressed(Host host, int keyCode, int scanCode, int modifiers) {
        if (customField != null && customField.isFocused()
                && (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER)) {
            String q = customField.getValue().trim();
            startSearch(host, q, q);
            return true;
        }
        return false;
    }

    private void startSearch(Host host, String query, String label) {
        if (query == null || query.isBlank()) return;
        activeLabel = label != null ? label : query;
        results.startSearch();
        if (rebuildCallback != null) rebuildCallback.run();
        host.send(HubActionPayload.withTextInt(HubActionPayload.Action.SEARCH_NEARBY, query, selectedRadius), false);
    }
}
