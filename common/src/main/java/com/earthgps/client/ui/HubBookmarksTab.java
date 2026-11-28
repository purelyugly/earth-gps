package com.earthgps.client.ui;

import com.earthgps.net.HubActionPayload;
import com.earthgps.net.HubStatePayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

import java.util.List;
import java.util.Locale;

final class HubBookmarksTab implements HubTab {
    private static final int ROW_H = 32;
    private static final int ROW_GAP = 4;
    private static final int BTN_SIZE = 20;

    private FlatTextField nameField;
    private FlatButton saveBtn;
    private String savedName = "";
    private float scroll = 0.0f;
    private float targetScroll = 0.0f;
    private int listX, listY, listW, listH;

    @Override
    public void init(Host host, int x, int y, int w, int h) {
        int addW = 84;
        nameField = host.addControl(new FlatTextField(
                host.font(), x, y, w - addW - 6, 20,
                UiTheme.ICON.BOOKMARK, host.txt("hub.bookmarks.placeholder")));
        nameField.setMaxLength(32);
        nameField.setValue(savedName);
        nameField.setResponder(v -> {
            savedName = v;
            if (saveBtn != null) {
                saveBtn.active = v != null && !v.trim().isEmpty();
            }
        });

        saveBtn = host.addFlat(new FlatButton(x + w - addW, y, addW, 20, host.txt("hub.bookmarks.save"),
                () -> submitAdd(host))
                .icon(UiTheme.ICON.PLUS, 12)
                .accent(UiTheme.success())
                .primary(true));
        saveBtn.active = savedName != null && !savedName.trim().isEmpty();

        listX = x;
        listY = y + 28;
        listW = w;
        listH = Math.max(64, h - 28);
        clampScroll(host.state().bookmarks().size());
    }

    @Override
    public void render(Host host, GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float dt) {
        List<HubStatePayload.BookmarkEntry> list = host.state().bookmarks();
        clampScroll(list.size());
        scroll = UiAnim.approach(scroll, targetScroll, 18.0f, dt);

        if (list.isEmpty()) {
            var empty = host.txt("hub.bookmarks.empty");
            int tw = host.font().width(empty);
            g.text(host.font(), empty, listX + (listW - tw) / 2, listY + listH / 2 - 4, UiTheme.textDim(), false);
            return;
        }

        boolean isOp = host.state().isOp();
        int maxScroll = maxScroll(list.size());
        int innerW = listW - (maxScroll > 0 ? 6 : 0);

        g.enableScissor(listX, listY, listX + listW, listY + listH);
        for (int i = 0; i < list.size(); i++) {
            int ry = listY + i * (ROW_H + ROW_GAP) - Math.round(scroll);
            if (ry + ROW_H < listY || ry > listY + listH) continue;
            int rx = listX;
            boolean rowHover = insideList(mouseX, mouseY) && mouseX >= rx && mouseX < rx + innerW && mouseY >= ry && mouseY < ry + ROW_H;
            UiDraw.cutPanel(g, rx, ry, innerW, ROW_H,
                    rowHover ? UiTheme.bgButtonHover() : UiTheme.bgButton(),
                    rowHover ? UiTheme.borderHover() : UiTheme.borderSubtle());

            HubStatePayload.BookmarkEntry b = list.get(i);
            int btnAreaW = isOp ? 76 : 52;
            int textMaxW = Math.max(40, innerW - btnAreaW - 14);

            String title = host.font().plainSubstrByWidth(b.name(), textMaxW);
            String subRaw = !b.address().isBlank()
                    ? b.address()
                    : String.format(Locale.US, "%.4f, %.4f", b.lat(), b.lon());
            String sub = host.font().plainSubstrByWidth(subRaw, textMaxW);
            g.text(host.font(), title, rx + 8, ry + 6, UiTheme.textPrimary(), false);
            g.text(host.font(), sub, rx + 8, ry + 18, UiTheme.textDim(), false);

            int btnY = ry + (ROW_H - BTN_SIZE) / 2;
            int delX = rx + innerW - BTN_SIZE - 6;
            int tpX = delX - BTN_SIZE - 4;
            int routeX = isOp ? tpX - BTN_SIZE - 4 : delX - BTN_SIZE - 4;

            drawActionIcon(host, g, routeX, btnY, UiTheme.ICON.FLAG, UiTheme.accent(), mouseX, mouseY, "hub.bookmarks.route");
            if (isOp) {
                drawActionIcon(host, g, tpX, btnY, UiTheme.ICON.TARGET, UiTheme.success(), mouseX, mouseY, "hub.bookmarks.tp");
            }
            drawActionIcon(host, g, delX, btnY, UiTheme.ICON.TRASH, UiTheme.danger(), mouseX, mouseY, "hub.bookmarks.delete");
        }
        g.disableScissor();

        UiDraw.scrollbar(g, listX + listW - 3, listY + 2, listH - 4, scroll, maxScroll, listH);
    }

    @Override
    public boolean mouseClicked(Host host, double mouseX, double mouseY, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT || !insideList(mouseX, mouseY)) return false;
        List<HubStatePayload.BookmarkEntry> list = host.state().bookmarks();
        boolean isOp = host.state().isOp();
        int innerW = listW - (maxScroll(list.size()) > 0 ? 6 : 0);

        for (int i = 0; i < list.size(); i++) {
            int ry = listY + i * (ROW_H + ROW_GAP) - Math.round(scroll);
            int rx = listX;
            if (mouseY < ry || mouseY >= ry + ROW_H || mouseX < rx || mouseX >= rx + innerW) continue;

            HubStatePayload.BookmarkEntry b = list.get(i);
            int btnY = ry + (ROW_H - BTN_SIZE) / 2;
            int delX = rx + innerW - BTN_SIZE - 6;
            int tpX = delX - BTN_SIZE - 4;
            int routeX = isOp ? tpX - BTN_SIZE - 4 : delX - BTN_SIZE - 4;

            if (hitBox(mouseX, mouseY, delX, btnY, BTN_SIZE, BTN_SIZE)) {
                playClick();
                host.send(HubActionPayload.withText(HubActionPayload.Action.BOOKMARK_REMOVE, b.name()), false);
                return true;
            }
            if (isOp && hitBox(mouseX, mouseY, tpX, btnY, BTN_SIZE, BTN_SIZE)) {
                playClick();
                host.send(HubActionPayload.withCoords(HubActionPayload.Action.TELEPORT_COORDS, b.name(), b.lat(), b.lon()), true);
                return true;
            }
            if (hitBox(mouseX, mouseY, routeX, btnY, BTN_SIZE, BTN_SIZE)) {
                playClick();
                host.send(HubActionPayload.withCoords(HubActionPayload.Action.ROUTE_COORDS, b.name(), b.lat(), b.lon()), true);
                return true;
            }
            return false;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(Host host, double mouseX, double mouseY, double scrollY) {
        if (!insideList(mouseX, mouseY)) return false;
        int max = maxScroll(host.state().bookmarks().size());
        if (max <= 0) return false;
        targetScroll = Math.clamp(targetScroll - (float) (scrollY * 22.0), 0.0f, max);
        return true;
    }

    @Override
    public boolean keyPressed(Host host, int keyCode, int scanCode, int modifiers) {
        if (nameField != null && nameField.isFocused()
                && (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER)) {
            submitAdd(host);
            return true;
        }
        return false;
    }

    private void submitAdd(Host host) {
        String name = nameField != null ? nameField.getValue().trim() : "";
        if (name.isEmpty()) return;
        savedName = "";
        nameField.setValue("");
        if (saveBtn != null) {
            saveBtn.active = false;
        }
        host.send(HubActionPayload.withText(HubActionPayload.Action.BOOKMARK_ADD, name), false);
    }

    private void drawActionIcon(Host host, GuiGraphicsExtractor g, int x, int y, UiTheme.ICON icon, int accent,
                                int mouseX, int mouseY, String tooltipKey) {
        boolean hovered = insideList(mouseX, mouseY) && hitBox(mouseX, mouseY, x, y, BTN_SIZE, BTN_SIZE);
        boolean pressed = hovered && UiCursor.isLeftMouseDown();
        UiButtonPainter.inlineButton(g, x, y, BTN_SIZE, BTN_SIZE, accent, hovered, pressed, true);
        UiDraw.icon(g, icon, x + 4, y + 4, 12, hovered ? accent : UiTheme.textMuted());
        if (hovered) {
            host.setHoverNote(host.txt(tooltipKey));
        }
    }

    private boolean insideList(double mx, double my) {
        return mx >= listX && mx < listX + listW && my >= listY && my < listY + listH;
    }

    private static boolean hitBox(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private int maxScroll(int count) {
        int content = count == 0 ? 0 : (count * ROW_H + (count - 1) * ROW_GAP);
        return Math.max(0, content - listH);
    }

    private void clampScroll(int count) {
        int max = maxScroll(count);
        targetScroll = Math.clamp(targetScroll, 0.0f, max);
        scroll = Math.clamp(scroll, 0.0f, max);
    }

    private static void playClick() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
