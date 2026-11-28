package com.earthgps.client.ui;

import com.earthgps.client.ClientKeybinds;
import com.earthgps.net.SoloRoundPayloads.LocationPool;
import com.earthgps.net.SoloRoundPayloads.Phase;
import com.earthgps.net.SoloRoundPayloads.SoloEvent;
import com.earthgps.net.SoloRoundPayloads.State;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

/**
 * Renders non-map views inside SoloRoundScreen: Arnis onboarding,
 * failure state, editorial How-to-Play guide, and shared pool/timer formatting helpers.
 */
final class SoloLobbyViews {
    private SoloLobbyViews() {}

    static Component formatTimerLabel(int seconds) {
        if (seconds <= 0) return text("timer.unlimited");
        if (seconds < 60) return text("timer.sec", seconds);
        return text("timer.min", seconds / 60);
    }

    static Component eventStatusLabel(boolean enabled, int mask) {
        int count = Integer.bitCount(mask & SoloEvent.ALL_MASK);
        if (!enabled || count == 0) return text("events.off");
        if (count == SoloEvent.values().length) return text("events.all");
        return text("events.partial", count, SoloEvent.values().length);
    }

    static void renderArnisSetup(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                 String dropMsg, int dropCol) {
        boolean shadow = UiDraw.menuTextShadow();
        int cardH = Math.max(120, h - 30);
        UiDraw.cutPanel(g, x, y, w, cardH, UiTheme.bgInput(),
                UiAnim.scaleAlpha(UiTheme.accent(), 0.42f));

        int cx = x + w / 2;
        int maxTextW = Math.max(60, w - 24);
        boolean hasNotice = dropMsg != null && !dropMsg.isBlank();
        int contentH = 74 + (hasNotice ? 18 : 0);
        int cy = y + Math.max(12, (cardH - contentH) / 2);

        UiDraw.icon(g, UiTheme.ICON.ARROW_DOWN, cx - 12, cy, 24, UiTheme.accent());

        String heading = font.plainSubstrByWidth(text("arnis.title").getString(), maxTextW);
        g.text(font, heading, cx - font.width(heading) / 2, cy + 32, UiTheme.textPrimary(), shadow);

        String dropTitle = font.plainSubstrByWidth(
                Component.translatable("earthgps.bootstrap.drop_title").getString(), maxTextW);
        g.text(font, dropTitle, cx - font.width(dropTitle) / 2, cy + 48, UiTheme.textMuted(), shadow);

        String dropSub = font.plainSubstrByWidth(text("arnis.drop_sub").getString(), maxTextW);
        g.text(font, dropSub, cx - font.width(dropSub) / 2, cy + 61, UiTheme.textMuted(), shadow);

        if (hasNotice) {
            String clipped = font.plainSubstrByWidth(dropMsg, maxTextW);
            g.text(font, clipped, cx - font.width(clipped) / 2, cy + 80, dropCol, shadow);
        }
    }

    static void renderFailed(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, State snapshot,
                             String dropMsg, int dropCol) {
        boolean missingArnis = snapshot.phase() == Phase.FAILED && !snapshot.arnisAvailable();
        int cardH = Math.min(missingArnis ? 116 : 108, h - 32);
        UiDraw.cutPanel(g, x, y, w, cardH, UiTheme.bgSection(), UiAnim.scaleAlpha(UiTheme.danger(), 0.75f));
        UiDraw.icon(g, UiTheme.ICON.CLOSE, x + 12, y + 14, 16, UiTheme.danger());
        Component heading = missingArnis ? Component.translatable("earthgps.hub.world.local_title") : text("solo_mode");
        g.text(font, heading, x + 34, y + 15, UiTheme.danger(), false);
        Component msg = missingArnis
                ? text("arnis.failed")
                : text(snapshot.phase() == Phase.SPAWN_FAILED ? "spawn_failed" : "failed");
        int ly = y + 34;
        for (var line : font.split(msg, Math.max(60, w - 46))) {
            g.text(font, line, x + 34, ly, UiTheme.textPrimary(), false);
            ly += 10;
        }
        if (dropMsg != null && !dropMsg.isBlank()) {
            String clipped = font.plainSubstrByWidth(dropMsg, Math.max(60, w - 46));
            g.text(font, clipped, x + 34, ly + 8, dropCol, false);
        }
    }

    static int renderRules(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int scroll) {
        UiTheme.ICON[] icons = {
                UiTheme.ICON.GLOBE,
                UiTheme.ICON.MAP_PIN,
                UiTheme.ICON.COMPASS,
                UiTheme.ICON.TARGET,
                UiTheme.ICON.STAR
        };
        String[] keys = {"modes", "guess", "gear", "pearls", "events"};
        String keyLabel = ClientKeybinds.openHubKeyLabel().getString();
        int bodyIndent = 18;
        int innerW = Math.max(80, w - 6);
        int textMaxW = Math.max(60, innerW - bodyIndent);
        int lineStep = 11;
        int paraGap = 4;
        int sectionGap = 15;

        var sections = new java.util.ArrayList<List<List<net.minecraft.util.FormattedCharSequence>>>(keys.length);
        int totalHeight = 4;
        for (int i = 0; i < keys.length; i++) {
            String raw = "guess".equals(keys[i])
                    ? text("rules." + keys[i] + "_body", keyLabel).getString()
                    : text("rules." + keys[i] + "_body").getString();
            var paras = new java.util.ArrayList<List<net.minecraft.util.FormattedCharSequence>>();
            int blockH = 16;
            String[] split = raw.split("\n");
            for (int p = 0; p < split.length; p++) {
                var lines = font.split(Component.literal(split[p]), textMaxW);
                paras.add(lines);
                blockH += lines.size() * lineStep;
                if (p < split.length - 1) blockH += paraGap;
            }
            sections.add(paras);
            totalHeight += blockH + (i < keys.length - 1 ? sectionGap : 4);
        }

        int maxScroll = Math.max(0, totalHeight - h);
        int clampedScroll = Math.clamp(scroll, 0, maxScroll);
        int drawW = maxScroll > 0 ? (w - 6) : w;
        int curY = y + 2 - clampedScroll;

        g.enableScissor(x, y, x + w, y + h);
        for (int i = 0; i < sections.size(); i++) {
            // Editorial heading: subtle vertical accent tick + icon + title (no boxes or cards)
            g.fill(x, curY + 1, x + 2, curY + 10, UiTheme.accent());
            UiDraw.icon(g, icons[i], x + 5, curY, 10, UiTheme.accent());
            g.text(font, text("rules." + keys[i] + "_title"), x + bodyIndent, curY + 1, UiTheme.textPrimary(), false);

            int ly = curY + 15;
            var paras = sections.get(i);
            for (int p = 0; p < paras.size(); p++) {
                for (var line : paras.get(p)) {
                    g.text(font, line, x + bodyIndent, ly, UiTheme.textMuted(), false);
                    ly += lineStep;
                }
                if (p < paras.size() - 1) ly += paraGap;
            }
            if (i < sections.size() - 1) {
                int divY = ly + 6;
                g.horizontalLine(x + bodyIndent, x + drawW - 2, divY, UiAnim.scaleAlpha(UiTheme.borderSubtle(), 0.55f));
                curY = divY + 8;
            }
        }
        g.disableScissor();

        if (maxScroll > 0) {
            UiDraw.scrollbar(g, x + w - 3, y + 2, h - 4, clampedScroll, maxScroll, h);
        }
        return maxScroll;
    }

    static Component poolLabel(LocationPool pool) {
        return text("pool." + pool.name().toLowerCase(Locale.ROOT));
    }

    static Component poolDescription(LocationPool pool) {
        return text("pool.desc." + pool.name().toLowerCase(Locale.ROOT));
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("earthgps.solo." + key, args);
    }
}
