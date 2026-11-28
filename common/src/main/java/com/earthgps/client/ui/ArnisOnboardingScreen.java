package com.earthgps.client.ui;

import com.earthgps.client.ClientArnisSetup;
import com.earthgps.game.MatchLobby;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;

final class ArnisOnboardingScreen extends AnimatedScreen {
    private static final int LINE_HEIGHT = 11;
    private static final int FOOTER_HEIGHT = 60;

    private int contentX;
    private int contentWidth;
    private int footerY;
    private int scroll;
    private int maxScroll;
    private boolean revealStatus;
    private Component status = Component.empty();

    ArnisOnboardingScreen() {
        super(text("title"));
    }

    @Override
    protected void init() {
        int margin = width >= 280 ? 18 : 8;
        contentWidth = Math.min(420, width - margin * 2);
        contentX = (width - contentWidth) / 2;
        footerY = height - FOOTER_HEIGHT;

        int buttonWidth = (contentWidth - 8) / 2;
        int right = contentX + contentWidth - buttonWidth;
        addRenderableWidget(new FlatButton(contentX, footerY + 8, buttonWidth, 20,
                text("download"), ClientArnisSetup::openDownloadPage)
                .icon(UiTheme.ICON.ARROW_DOWN, 10).accent(UiTheme::accent));
        addRenderableWidget(new FlatButton(right, footerY + 8, buttonWidth, 20,
                Component.translatable("earthgps.hub.world.folder"), this::openFolder)
                .icon(UiTheme.ICON.BOOKMARK, 10));
        addRenderableWidget(new FlatButton(contentX, footerY + 32, buttonWidth, 20,
                Component.translatable("earthgps.hub.world.browse"), this::browse)
                .icon(UiTheme.ICON.SEARCH, 10));
        addRenderableWidget(new FlatButton(right, footerY + 32, buttonWidth, 20,
                text("continue"), this::checkAndContinue)
                .icon(UiTheme.ICON.CHECK, 10).accent(UiTheme::accent).primary(true));
    }

    @Override
    protected void renderUnderlay(GuiGraphicsExtractor g, float partialTick, float visibility) {
        g.fill(0, 0, width, height, UiColors.mix(0xFF111820, UiTheme.bgWindow(), 0.5f) | 0xFF000000);
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        Path folder = ClientArnisSetup.localArnisFolder();
        Component path = folder == null ? Component.empty() : Component.literal(folder.toString());
        int viewY = 8;
        int viewBottom = footerY - 4;
        int viewHeight = Math.max(1, viewBottom - viewY);
        int contentHeight = 74 + textHeight(text("about")) + textHeight(text("use"))
                + textHeight(text("setup")) + textHeight(text("instructions")) + textHeight(path) + textHeight(status);
        maxScroll = Math.max(0, contentHeight - viewHeight);
        scroll = revealStatus ? maxScroll : Math.clamp(scroll, 0, maxScroll);
        revealStatus = false;

        int y = viewY + Math.max(0, (viewHeight - contentHeight) / 2) - scroll;
        g.enableScissor(0, viewY, width, viewBottom);
        UiDraw.icon(g, UiTheme.ICON.GLOBE, contentX, y, 20, UiTheme.accent());
        g.pose().pushMatrix();
        g.pose().translate(contentX + 28, y + 4);
        g.pose().scale(1.35f, 1.35f);
        g.text(font, getTitle(), 0, 0, UiTheme.textPrimary(), false);
        g.pose().popMatrix();

        y = drawText(g, text("about"), y + 30, UiTheme.textPrimary());
        y = drawText(g, text("use"), y + 7, UiTheme.textMuted());
        g.horizontalLine(contentX, contentX + contentWidth - 1, y + 8, UiTheme.borderOuter());
        y = drawText(g, text("setup"), y + 18, UiTheme.accent());
        y = drawText(g, text("instructions"), y + 5, UiTheme.textPrimary());
        y = drawText(g, path, y + 7, UiTheme.textMuted());
        drawText(g, status, y + 7, UiTheme.warning());
        g.disableScissor();

        UiDraw.scrollbar(g, width - 6, viewY, viewHeight, scroll, maxScroll, viewHeight);
        g.horizontalLine(contentX, contentX + contentWidth - 1, footerY, UiTheme.borderOuter());
        super.renderContent(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!isClosing() && mouseY < footerY && maxScroll > 0 && scrollY != 0) {
            scroll = Math.clamp(scroll - (int) Math.round(scrollY * 24), 0, maxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void openFolder() {
        if (ClientArnisSetup.openFolderCommand() == 0) {
            showStatus(Component.translatable("earthgps.arnis.setup.open_failed"));
        }
    }

    private void browse() {
        ClientArnisSetup.browseAndSelectExecutable(result -> {
            if (minecraft.gui.screen() != this || isClosing()) return;
            if (result.ok()) {
                checkAndContinue();
            } else {
                showStatus(text("invalid_file"));
            }
        });
    }

    private void checkAndContinue() {
        if (!MatchLobby.isUndecided(minecraft.level) || !MatchLobby.clientCanChooseMode()) {
            onClose();
        } else if (ClientArnisSetup.hasLocalArnis()) {
            minecraft.gui.setScreen(new WorldModeSelectScreen(true));
        } else {
            showStatus(text("not_found"));
        }
    }

    private void showStatus(Component message) {
        status = message;
        revealStatus = true;
    }

    private int textHeight(Component text) {
        return text.getString().isEmpty() ? 0 : font.split(text, contentWidth).size() * LINE_HEIGHT;
    }

    private int drawText(GuiGraphicsExtractor g, Component text, int y, int color) {
        if (text.getString().isEmpty()) return y;
        for (var line : font.split(text, contentWidth)) {
            g.text(font, line, contentX, y, color, false);
            y += LINE_HEIGHT;
        }
        return y;
    }

    private static Component text(String key) {
        return Component.translatable("earthgps.arnis.onboarding." + key);
    }
}
