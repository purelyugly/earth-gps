package com.earthgps.client.ui;

import com.earthgps.http.WikiImageCredit;
import com.earthgps.config.ExternalServiceConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

final class SourceCreditsScreen extends AnimatedScreen {
    static final String TEXT_LICENSE = "https://creativecommons.org/licenses/by-sa/4.0/";
    private final Screen parent;
    private final String articleUrl;
    private final WikiImageCredit image;
    private int contentX;
    private int contentWidth;
    private int footerY;
    private int scroll;
    private int maxScroll;

    SourceCreditsScreen(Screen parent, String articleUrl, WikiImageCredit image) {
        super(text("title"));
        this.parent = parent;
        this.articleUrl = articleUrl;
        this.image = image;
    }

    @Override
    protected void init() {
        contentWidth = Math.min(440, width - 24);
        contentX = (width - contentWidth) / 2;
        footerY = height - 104;
        int half = (contentWidth - 6) / 2;
        link(contentX, footerY, half, "article", articleUrl, InspectCardRenderer.isSafeWikiUrl(articleUrl));
        link(contentX + half + 6, footerY, half, "text_license", TEXT_LICENSE, !articleUrl.isBlank());
        link(contentX, footerY + 24, half, "image_page", image.fileUrl(), image.reusable());
        link(contentX + half + 6, footerY + 24, half, "image_license", image.licenseUrl(), image.reusable());
        link(contentX, footerY + 48, half, "map_credit", ExternalServiceConfig.OSM_COPYRIGHT, true);
        link(contentX + half + 6, footerY + 48, half, "map_fix", ExternalServiceConfig.MAP_FIX, true);
        addRenderableWidget(new FlatButton(contentX, footerY + 76, contentWidth, 20,
                Component.translatable("gui.back"), this::onClose));
    }

    private void link(int x, int y, int w, String key, String url, boolean enabled) {
        FlatButton button = new FlatButton(x, y, w, 20, text(key),
                () -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(url)));
        button.active = enabled;
        addRenderableWidget(button);
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.text(font, getTitle(), contentX, 12, UiTheme.textPrimary(), false);
        List<Component> paragraphs = new ArrayList<>();
        if (!articleUrl.isBlank()) paragraphs.add(text("text_notice"));
        if (image.reusable()) {
            paragraphs.add(Component.translatable("earthgps.sources.author", image.author()));
            if (!image.credit().isBlank()) paragraphs.add(Component.literal(image.credit()));
            paragraphs.add(Component.translatable("earthgps.sources.image_terms", image.license()));
            paragraphs.add(text("image_changes"));
        }
        paragraphs.add(text("map_notice"));
        int contentHeight = paragraphs.stream().mapToInt(p -> font.split(p, contentWidth).size() * 11 + 8).sum();
        int viewY = 32;
        int viewH = Math.max(1, footerY - viewY - 6);
        maxScroll = Math.max(0, contentHeight - viewH);
        scroll = Math.clamp(scroll, 0, maxScroll);
        int y = viewY - scroll;
        g.enableScissor(contentX, viewY, contentX + contentWidth, viewY + viewH);
        for (Component paragraph : paragraphs) {
            for (var line : font.split(paragraph, contentWidth)) {
                g.text(font, line, contentX, y, UiTheme.textMuted(), false);
                y += 11;
            }
            y += 8;
        }
        g.disableScissor();
        UiDraw.scrollbar(g, width - 6, viewY, viewH, scroll, maxScroll, viewH);
        super.renderContent(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (y < footerY && maxScroll > 0) {
            scroll = Math.clamp(scroll - (int) Math.round(dy * 24), 0, maxScroll);
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    @Override protected void finishClose() { minecraft.gui.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }

    private static Component text(String key) { return Component.translatable("earthgps.sources." + key); }
}
