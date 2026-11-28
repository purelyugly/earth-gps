package com.earthgps.client.ui;

import com.earthgps.geo.DistanceCalculator;
import com.mojang.blaze3d.platform.InputConstants;
import com.earthgps.net.SoloRoundPayloads;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.RoundSummary;
import com.earthgps.net.SoloRoundPayloads.Score;
import com.earthgps.net.SoloRoundPayloads.State;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Tabbed and dropdown-filtered expandable accordion list of GeoGuessing Solo world records.
 */
final class SoloRecordsView {
    private static final int GOLD = 0xFFF4CC77;
    private static final int SILVER = 0xFFC8D0D8;
    private static final int BRONZE = 0xFFD49A6A;
    private static final int HEADER_H = 38;
    private static final int CARD_GAP = 5;

    private GameMode activeTab = GameMode.CLASSIC;
    private int roundFilter = 0; // 0 = all round counts
    private boolean dropdownOpen = false;
    private boolean modeDropdownOpen = false;
    private int expandedIndex = -1;
    private final float[] openAnim = new float[64];
    private float scroll;
    private float targetScroll;
    private float maxScroll;
    private int lastX, lastY, lastW, lastH;
    private final List<int[]> headerRects = new ArrayList<>();
    private int[] modeTriggerRect;
    private int[] modeMenuRect;
    private final List<int[]> modeOptionRects = new ArrayList<>();
    private int[] dropdownTriggerRect;
    private int[] dropdownMenuRect;
    private final List<int[]> dropdownOptionRects = new ArrayList<>();

    private static final GameMode[] MODE_OPTIONS = {
            GameMode.CLASSIC,
            GameMode.LANDMARKS,
            GameMode.COUNTRY_STREAK,
            GameMode.LANDMARK_STREAK,
            GameMode.BULLSEYE
    };

    void resetScroll() {
        scroll = 0f;
        targetScroll = 0f;
        dropdownOpen = false;
        modeDropdownOpen = false;
    }

    void render(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, State state,
                String lang, int mouseX, int mouseY, float dt) {
        lastX = x;
        lastY = y;
        lastW = w;
        lastH = h;
        headerRects.clear();
        modeTriggerRect = null;
        modeMenuRect = null;
        modeOptionRects.clear();
        dropdownTriggerRect = null;
        dropdownMenuRect = null;
        dropdownOptionRects.clear();

        // Row 1: Title left | [Rounds Dropdown] [Mode Dropdown] pushed cleanly to right edge
        UiDraw.icon(g, UiTheme.ICON.TROPHY, x + 2, y + 3, 14, GOLD);

        Component modeLabel = modeDisplayName(activeTab);
        int modeW = Math.clamp(font.width(modeLabel) + 22, 74, 128);
        int modeX = x + w - modeW;

        Component filterLabel = roundFilter == 0 ? text("records.filter_all") : text("records.filter_n", roundFilter);
        int filterW = !activeTab.isStreakMode() ? Math.clamp(font.width(filterLabel) + 22, 56, 90) : 0;
        int filterX = modeX - (filterW > 0 ? 4 + filterW : 0);

        int controlsW = modeW + (filterW > 0 ? filterW + 4 : 0);
        String titleStr = font.plainSubstrByWidth(text("world_records").getString(), Math.max(24, w - controlsW - 26));
        g.text(font, titleStr, x + 20, y + 6, UiTheme.textPrimary(), false);

        renderDropdownTrigger(g, font, modeX, y + 1, modeW, 17, modeLabel, modeDropdownOpen, true, mouseX, mouseY);
        modeTriggerRect = new int[]{modeX, y + 1, modeW, 17};

        if (filterW > 0) {
            renderDropdownTrigger(g, font, filterX, y + 1, filterW, 17, filterLabel, dropdownOpen, roundFilter > 0, mouseX, mouseY);
            dropdownTriggerRect = new int[]{filterX, y + 1, filterW, 17};
        }

        int listY = y + 23;
        int listH = Math.max(0, y + h - listY);
        List<Score> records = filteredRecords(state.records());
        if (records.isEmpty()) {
            renderEmptyState(g, font, x, listY, w, Math.min(92, listH));
            maxScroll = 0f;
            if (modeDropdownOpen) {
                renderModeDropdownMenu(g, font, modeX, y + 20, modeW, w, mouseX, mouseY);
            } else if (dropdownOpen && filterW > 0) {
                renderDropdownMenu(g, font, filterX, y + 20, w, state.records(), mouseX, mouseY);
            }
            return;
        }

        for (int i = 0; i < openAnim.length; i++) {
            float target = (i == expandedIndex && i < records.size()) ? 1.0f : 0.0f;
            openAnim[i] = UiAnim.approach(openAnim[i], target, 15.0f, dt);
        }

        int totalH = 0;
        for (int i = 0; i < records.size(); i++) {
            int animIdx = Math.min(i, openAnim.length - 1);
            int bodyFullH = bodyHeight(records.get(i));
            int bodyCurH = Math.round(bodyFullH * openAnim[animIdx]);
            totalH += HEADER_H + bodyCurH + (i + 1 < records.size() ? CARD_GAP : 0);
        }
        maxScroll = Math.max(0.0f, totalH - listH);
        targetScroll = Math.clamp(targetScroll, 0.0f, maxScroll);
        scroll = UiAnim.approach(scroll, targetScroll, 18.0f, dt);

        int cardW = maxScroll > 0.5f ? (w - 6) : w;
        DateTimeFormatter dateFmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
                .withLocale(Locale.forLanguageTag(lang.replace('_', '-'))).withZone(ZoneId.systemDefault());

        boolean inList = !dropdownOpen && !modeDropdownOpen && mouseX >= x && mouseX < x + cardW && mouseY >= listY && mouseY < listY + listH;
        int curY = listY - Math.round(scroll);

        g.enableScissor(x, listY, x + w, listY + listH);
        for (int i = 0; i < records.size(); i++) {
            Score score = records.get(i);
            int animIdx = Math.min(i, openAnim.length - 1);
            int bodyFullH = bodyHeight(score);
            int bodyCurH = Math.round(bodyFullH * openAnim[animIdx]);
            int cardH = HEADER_H + bodyCurH;

            boolean headerHovered = inList && mouseX >= x && mouseX < x + cardW
                    && mouseY >= curY && mouseY < curY + HEADER_H;
            if (headerHovered) UiCursor.requestPointer();
            headerRects.add(new int[]{x, Math.max(curY, listY), cardW, Math.min(curY + HEADER_H, listY + listH) - Math.max(curY, listY)});

            int medalCol = medalColor(i);
            int borderCol = i == expandedIndex
                    ? UiAnim.scaleAlpha(medalCol, 0.78f)
                    : (headerHovered ? UiTheme.borderHover() : (i == 0 ? UiAnim.scaleAlpha(GOLD, 0.45f) : UiTheme.borderSubtle()));
            int cardBg = headerHovered ? UiColors.mix(UiTheme.bgInput(), UiTheme.bgButtonHover(), 0.45f) : UiTheme.bgInput();
            UiDraw.cutPanel(g, x, curY, cardW, cardH, cardBg, borderCol);

            // Rank chip with optically centered numeral
            int rx = x + 8;
            int ry = curY + 8;
            UiDraw.cutPanel(g, rx, ry, 16, 16,
                    UiAnim.scaleAlpha(medalCol, 0.16f), UiAnim.scaleAlpha(medalCol, 0.72f));
            String rank = Integer.toString(i + 1);
            int rankTextX = rx + (16 - (font.width(rank) - 1)) / 2;
            g.text(font, rank, rankTextX, ry + 4, medalCol, false);

            String playerName = score.playerName().isBlank()
                    ? text("player_fallback").getString()
                    : score.playerName();
            boolean isStreak = score.mode().isStreakMode();
            boolean showAvgHero = !isStreak && roundFilter == 0;
            String ptsTxt;
            if (isStreak) {
                ptsTxt = text("streak.hud", score.streak()).getString();
            } else if (showAvgHero) {
                int avg = Math.round(score.points() / (float) Math.max(1, score.roundCount()));
                ptsTxt = text("records.avg_hero", SoloResultsView.format(avg, lang), score.roundCount()).getString();
            } else {
                ptsTxt = SoloResultsView.format(score.points(), lang);
            }
            int ptsW = font.width(ptsTxt);
            int chevronX = x + cardW - 18;
            int ptsX = chevronX - 6 - ptsW;
            int nameX = x + 30;
            String clippedName = font.plainSubstrByWidth(playerName, Math.max(24, ptsX - nameX - 6));
            g.text(font, clippedName, nameX, curY + 8, UiTheme.textPrimary(), false);
            g.text(font, ptsTxt, ptsX, curY + 8, medalCol, false);
            UiDraw.icon(g, i == expandedIndex ? UiTheme.ICON.ARROW_UP : UiTheme.ICON.ARROW_DOWN,
                    chevronX, curY + 7, 10, headerHovered ? UiTheme.textPrimary() : UiTheme.textMuted());

            // Header Line 2
            int metaY = curY + 20;
            int metaX = nameX;
            if (score.durationSeconds() > 0) {
                String dur = formatDuration(score.durationSeconds());
                UiDraw.icon(g, UiTheme.ICON.CLOCK, metaX, metaY - 1, 9, UiTheme.textDim());
                metaX += 11;
                g.text(font, dur + " · ", metaX, metaY, UiTheme.textMuted(), false);
                metaX += font.width(dur + " · ");
            }
            String poolName = Component.translatable("earthgps.solo.pool." + score.pool().name().toLowerCase(Locale.ROOT)).getString();
            String tail;
            if (isStreak) {
                tail = poolName + " · " + SoloResultsView.format(score.points(), lang) + " " + text("streak.pts_short").getString()
                        + " · " + dateFmt.format(Instant.ofEpochMilli(score.playedAt()));
            } else if (showAvgHero) {
                tail = text("records.total_inline", SoloResultsView.format(score.points(), lang)).getString()
                        + " · " + poolName + " · " + dateFmt.format(Instant.ofEpochMilli(score.playedAt()));
            } else {
                tail = poolName + " · " + dateFmt.format(Instant.ofEpochMilli(score.playedAt())) + " · "
                        + text("record_best", SoloResultsView.format(score.bestRound(), lang)).getString();
            }
            String clippedMeta = font.plainSubstrByWidth(tail, Math.max(20, (x + cardW - 10) - metaX));
            g.text(font, clippedMeta, metaX, metaY, UiTheme.textMuted(), false);

            // Bottom hairline: round segments
            int barX = x + 8;
            int barY = curY + HEADER_H - 5;
            int barW = cardW - 16;
            if (!score.rounds().isEmpty()) {
                int n = score.rounds().size();
                for (int r = 0; r < n; r++) {
                    int off = barW * r / n;
                    int segW = Math.max(2, barW * (r + 1) / n - off - (r + 1 == n ? 0 : 2));
                    RoundSummary rs = score.rounds().get(r);
                    int segCol = RoundReveal.tierColor(rs.points(), rs.hasGuess());
                    g.fill(barX + off, barY, barX + off + segW, barY + 2, UiTheme.bgChip());
                    int fill = Math.max(2, Math.round(segW * (rs.points() / (float) SoloRoundPayloads.MAX_ROUND_POINTS)));
                    g.fill(barX + off, barY, barX + off + fill, barY + 2, segCol);
                }
            } else {
                int maxMatch = Math.max(1, score.roundCount()) * SoloRoundPayloads.MAX_ROUND_POINTS;
                int fill = Math.clamp(Math.round(barW * (score.points() / (float) maxMatch)), 0, barW);
                g.fill(barX, barY, barX + barW, barY + 2, UiTheme.bgChip());
                if (fill > 0) g.fill(barX, barY, barX + fill, barY + 2, medalCol);
            }

            // Animated Expanded Accordion Body
            if (bodyCurH > 1) {
                int bodyTop = curY + HEADER_H;
                int clipTop = Math.max(bodyTop, listY);
                int clipBot = Math.min(bodyTop + bodyCurH, listY + listH);
                if (clipBot > clipTop) {
                    g.enableScissor(x + 1, clipTop, x + cardW - 1, clipBot);
                    g.horizontalLine(x + 8, x + cardW - 9, bodyTop, UiTheme.borderSubtle());
                    renderExpandedBody(g, font, x, bodyTop, cardW, score, lang);
                    g.disableScissor();
                }
            }

            curY += cardH + CARD_GAP;
        }
        g.disableScissor();

        if (maxScroll > 0.5f) {
            UiDraw.scrollbar(g, x + w - 3, listY + 2, listH - 4, scroll, (int) Math.ceil(maxScroll), listH);
        }

        if (modeDropdownOpen) {
            renderModeDropdownMenu(g, font, modeX, y + 20, modeW, w, mouseX, mouseY);
        } else if (dropdownOpen && filterW > 0) {
            renderDropdownMenu(g, font, filterX, y + 20, w, state.records(), mouseX, mouseY);
        }
    }

    private void renderDropdownTrigger(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                       Component label, boolean isOpen, boolean highlighted, int mouseX, int mouseY) {
        boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        if (hovered) UiCursor.requestPointer();
        int bg = isOpen ? UiAnim.scaleAlpha(UiTheme.accent(), 0.20f)
                : (hovered ? UiTheme.bgButtonHover() : UiTheme.bgInput());
        int border = isOpen ? UiTheme.accent() : (hovered ? UiTheme.borderHover() : UiTheme.borderSubtle());
        int fg = (isOpen || highlighted || hovered) ? UiTheme.textPrimary() : UiTheme.textMuted();
        UiDraw.cutPanel(g, x, y, w, h, bg, border);
        String txt = font.plainSubstrByWidth(label.getString(), Math.max(12, w - 20));
        g.text(font, txt, x + 6, y + (h - font.lineHeight) / 2 + 1, fg, false);
        UiDraw.icon(g, isOpen ? UiTheme.ICON.ARROW_UP : UiTheme.ICON.ARROW_DOWN,
                x + w - 13, y + (h - 9) / 2, 9, isOpen ? UiTheme.accent() : UiTheme.textMuted());
    }

    private void renderModeDropdownMenu(GuiGraphicsExtractor g, Font font, int triggerX, int menuY, int triggerW, int viewW,
                                        int mouseX, int mouseY) {
        int menuW = Math.max(triggerW, 134);
        int pad = 5;
        int rowH = 18;
        int rowStep = 20;
        int menuH = pad * 2 + MODE_OPTIONS.length * rowStep - 2;
        int menuX = Math.clamp(triggerX + triggerW - menuW, lastX, lastX + viewW - menuW);
        modeMenuRect = new int[]{menuX, menuY, menuW, menuH};

        UiDraw.cutPanel(g, menuX, menuY, menuW, menuH, UiTheme.bgWindow(), UiTheme.accent());
        int innerW = menuW - pad * 2;
        for (int i = 0; i < MODE_OPTIONS.length; i++) {
            GameMode mode = MODE_OPTIONS[i];
            int oy = menuY + pad + i * rowStep;
            boolean selected = activeTab == mode;
            boolean hovered = mouseX >= menuX + pad && mouseX < menuX + pad + innerW && mouseY >= oy && mouseY < oy + rowH;
            if (hovered) UiCursor.requestPointer();
            int bg = selected ? UiAnim.scaleAlpha(UiTheme.accent(), 0.24f)
                    : (hovered ? UiTheme.bgButtonHover() : UiTheme.bgInput());
            int border = selected ? UiTheme.accent() : (hovered ? UiTheme.borderHover() : UiTheme.borderSubtle());
            int fg = (selected || hovered) ? UiTheme.textPrimary() : UiTheme.textMuted();
            UiDraw.cutPanel(g, menuX + pad, oy, innerW, rowH, bg, border);
            String lbl = modeDisplayName(mode).getString();
            g.text(font, font.plainSubstrByWidth(lbl, innerW - 10),
                    menuX + pad + 6, oy + (rowH - font.lineHeight) / 2 + 1, fg, false);
            modeOptionRects.add(new int[]{menuX + pad, oy, innerW, rowH, i});
        }
    }

    private void renderDropdownMenu(GuiGraphicsExtractor g, Font font, int triggerX, int menuY, int viewW,
                                    List<Score> allRecords, int mouseX, int mouseY) {
        int menuW = 128;
        int menuH = 124;
        int menuX = Math.clamp(triggerX, lastX, lastX + viewW - menuW);
        dropdownMenuRect = new int[]{menuX, menuY, menuW, menuH};

        UiDraw.cutPanel(g, menuX, menuY, menuW, menuH, UiTheme.bgWindow(), UiTheme.accent());

        int pad = 5;
        int innerW = menuW - pad * 2;
        int allY = menuY + pad;
        renderDropdownOption(g, font, menuX + pad, allY, innerW, 18, 0,
                text("records.filter_all").getString(), true, mouseX, mouseY);

        int gridTop = allY + 21;
        int colW = (innerW - 4) / 2;
        int rowH = 18;
        int rowStep = 19;
        for (int n = 1; n <= SoloRoundPayloads.MAX_ROUNDS; n++) {
            int col = (n - 1) / 5;
            int row = (n - 1) % 5;
            int ox = menuX + pad + col * (colW + 4);
            int oy = gridTop + row * rowStep;
            final int countVal = n;
            boolean hasAny = allRecords.stream().anyMatch(s -> s.mode() == activeTab && s.roundCount() == countVal);
            renderDropdownOption(g, font, ox, oy, colW, rowH, n,
                    text("records.filter_option", n).getString(), hasAny, mouseX, mouseY);
        }
    }

    private void renderDropdownOption(GuiGraphicsExtractor g, Font font, int ox, int oy, int ow, int oh,
                                      int countVal, String label, boolean hasAny, int mouseX, int mouseY) {
        boolean selected = roundFilter == countVal;
        boolean hovered = mouseX >= ox && mouseX < ox + ow && mouseY >= oy && mouseY < oy + oh;
        if (hovered) UiCursor.requestPointer();
        int bg = selected ? UiAnim.scaleAlpha(UiTheme.accent(), 0.24f)
                : (hovered ? UiTheme.bgButtonHover() : UiTheme.bgInput());
        int border = selected ? UiTheme.accent() : (hovered ? UiTheme.borderHover() : UiTheme.borderSubtle());
        int fg = selected ? UiTheme.textPrimary()
                : (hovered ? UiTheme.textPrimary() : (hasAny ? UiTheme.textMuted() : UiTheme.textDim()));
        UiDraw.cutPanel(g, ox, oy, ow, oh, bg, border);
        g.text(font, font.plainSubstrByWidth(label, ow - 8),
                ox + (ow - font.width(label)) / 2, oy + (oh - font.lineHeight) / 2 + 1, fg, false);
        dropdownOptionRects.add(new int[]{ox, oy, ow, oh, countVal});
    }

    private static Component modeDisplayName(GameMode mode) {
        return switch (mode) {
            case CLASSIC -> text("mode.classic");
            case LANDMARKS -> text("mode.landmarks");
            case COUNTRY_STREAK -> text("mp.mode_streak_short");
            case LANDMARK_STREAK -> text("mp.mode_landmark_streak_short");
            case BULLSEYE -> text("mode.bullseye");
            case DUELS -> text("mode.duels");
        };
    }

    private List<Score> filteredRecords(List<Score> all) {
        List<Score> list = new ArrayList<>();
        for (Score s : all) {
            if (s.mode() != activeTab) continue;
            if (!activeTab.isStreakMode() && roundFilter > 0 && s.roundCount() != roundFilter) {
                continue;
            }
            list.add(s);
        }
        if (activeTab.isStreakMode()) {
            list.sort(Comparator.comparingInt(Score::streak).reversed()
                    .thenComparing(Comparator.comparingInt(Score::points).reversed())
                    .thenComparingInt(SoloRecordsView::sortDuration)
                    .thenComparingLong(Score::playedAt));
        } else if (roundFilter == 0) {
            list.sort(Comparator.comparingDouble((Score s) -> s.points() / (double) Math.max(1, s.roundCount())).reversed()
                    .thenComparing(Comparator.comparingInt(Score::roundCount).reversed())
                    .thenComparingInt(SoloRecordsView::sortDuration)
                    .thenComparingLong(Score::playedAt));
        } else {
            list.sort(Comparator.comparingInt(Score::points).reversed()
                    .thenComparingInt(SoloRecordsView::sortDuration)
                    .thenComparingLong(Score::playedAt));
        }
        return list;
    }

    private static int sortDuration(Score s) {
        return s.durationSeconds() > 0 ? s.durationSeconds() : Integer.MAX_VALUE;
    }

    private void renderExpandedBody(GuiGraphicsExtractor g, Font font, int x, int bodyY, int w, Score score, String lang) {
        List<RoundSummary> rounds = score.rounds();
        if (rounds.isEmpty()) {
            String note = font.plainSubstrByWidth(text("record_no_details").getString(), w - 16);
            g.text(font, note, x + 8, bodyY + 7, UiTheme.textDim(), false);
            return;
        }

        int ry = bodyY + 5;
        double sumDist = 0.0;
        int guessCount = 0;
        for (int i = 0; i < rounds.size(); i++) {
            RoundSummary rs = rounds.get(i);
            if (rs.hasGuess()) {
                sumDist += rs.meters();
                guessCount++;
            }
            if (i >= 10) continue;
            int col = RoundReveal.tierColor(rs.points(), rs.hasGuess());

            String idxStr = Integer.toString(i + 1);
            UiDraw.cutPanel(g, x + 8, ry, 12, 11,
                    UiAnim.scaleAlpha(col, 0.16f), UiAnim.scaleAlpha(col, 0.65f));
            g.text(font, idxStr, x + 8 + (12 - (font.width(idxStr) - 1)) / 2, ry + 2, col, false);

            String ptsStr = SoloResultsView.format(rs.points(), lang);
            int ptsX = x + w - 8 - font.width(ptsStr);
            g.text(font, ptsStr, ptsX, ry + 2, col, false);

            String timePart = rs.seconds() > 0 ? formatDuration(rs.seconds()) : "";
            int timeX = ptsX - 8 - (timePart.isEmpty() ? 0 : font.width(timePart));
            if (!timePart.isEmpty()) {
                g.text(font, timePart, timeX, ry + 2, UiTheme.textDim(), false);
            }

            String distStr = rs.hasGuess()
                    ? DistanceCalculator.formatLocalized(rs.meters(), lang)
                    : text("record_miss_short").getString();
            int distX = (timePart.isEmpty() ? ptsX : timeX) - 8 - font.width(distStr);
            g.text(font, distStr, distX, ry + 2, UiTheme.textMuted(), false);

            String cityName = (rs.cityName() != null && !rs.cityName().isBlank())
                    ? rs.cityName()
                    : Component.translatable("earthgps.solo.city." + rs.location()).getString();
            int nameMaxW = Math.max(24, distX - (x + 25) - 6);
            g.text(font, font.plainSubstrByWidth(cityName, nameMaxW), x + 24, ry + 2, UiTheme.textPrimary(), false);

            ry += 14;
        }

        g.horizontalLine(x + 8, x + w - 9, ry, UiTheme.borderSubtle());
        int fy = ry + 4;
        if (score.durationSeconds() > 0) {
            g.text(font, text("record_duration", formatDuration(score.durationSeconds())),
                    x + 8, fy, UiTheme.textMuted(), false);
        }
        if (guessCount > 0) {
            String avg = text("record_avg_dist", DistanceCalculator.formatLocalized(sumDist / guessCount, lang)).getString();
            g.text(font, avg, x + w - 8 - font.width(avg), fy, UiTheme.textMuted(), false);
        }
    }

    private void renderEmptyState(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h) {
        if (h < 56) return;
        UiDraw.cutPanel(g, x, y, w, h, UiTheme.bgInput(), UiTheme.borderSubtle());
        int cy = y + Math.max(8, (h - 54) / 2);
        UiDraw.icon(g, UiTheme.ICON.TROPHY, x + (w - 16) / 2, cy, 16, UiTheme.textDim());
        Component title = text("records_empty_title");
        int titleW = font.width(title);
        g.text(font, title, x + (w - titleW) / 2, cy + 20, UiTheme.textPrimary(), false);

        int ly = cy + 33;
        for (var line : font.split(text("records_empty"), Math.max(80, w - 32))) {
            int lw = font.width(line);
            g.text(font, line, x + (w - lw) / 2, ly, UiTheme.textMuted(), false);
            ly += 10;
        }
    }

    boolean mouseClicked(double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (modeDropdownOpen) {
            for (int[] opt : modeOptionRects) {
                if (mx >= opt[0] && mx < opt[0] + opt[2] && my >= opt[1] && my < opt[1] + opt[3]) {
                    GameMode next = MODE_OPTIONS[opt[4]];
                    if (activeTab != next) {
                        activeTab = next;
                        expandedIndex = -1;
                        resetScroll();
                    }
                    modeDropdownOpen = false;
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
                    return true;
                }
            }
            if (modeMenuRect != null && mx >= modeMenuRect[0] && mx < modeMenuRect[0] + modeMenuRect[2]
                    && my >= modeMenuRect[1] && my < modeMenuRect[1] + modeMenuRect[3]) {
                return true;
            }
            modeDropdownOpen = false;
            return true;
        }
        if (dropdownOpen) {
            for (int[] opt : dropdownOptionRects) {
                if (mx >= opt[0] && mx < opt[0] + opt[2] && my >= opt[1] && my < opt[1] + opt[3]) {
                    if (roundFilter != opt[4]) {
                        roundFilter = opt[4];
                        expandedIndex = -1;
                        resetScroll();
                    }
                    dropdownOpen = false;
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
                    return true;
                }
            }
            if (dropdownMenuRect != null && mx >= dropdownMenuRect[0] && mx < dropdownMenuRect[0] + dropdownMenuRect[2]
                    && my >= dropdownMenuRect[1] && my < dropdownMenuRect[1] + dropdownMenuRect[3]) {
                return true;
            }
            dropdownOpen = false;
            return true;
        }
        if (modeTriggerRect != null && mx >= modeTriggerRect[0] && mx < modeTriggerRect[0] + modeTriggerRect[2]
                && my >= modeTriggerRect[1] && my < modeTriggerRect[1] + modeTriggerRect[3]) {
            modeDropdownOpen = true;
            dropdownOpen = false;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
            return true;
        }
        if (dropdownTriggerRect != null && mx >= dropdownTriggerRect[0] && mx < dropdownTriggerRect[0] + dropdownTriggerRect[2]
                && my >= dropdownTriggerRect[1] && my < dropdownTriggerRect[1] + dropdownTriggerRect[3]) {
            dropdownOpen = true;
            modeDropdownOpen = false;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
            return true;
        }
        for (int i = 0; i < headerRects.size(); i++) {
            int[] r = headerRects.get(i);
            if (r[2] > 0 && r[3] > 0 && mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
                expandedIndex = (expandedIndex == i) ? -1 : i;
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
                return true;
            }
        }
        return false;
    }

    boolean mouseScrolled(double mx, double my, double scrollY) {
        if (dropdownOpen || modeDropdownOpen) return true;
        if (maxScroll <= 0.5f) return false;
        if (mx < lastX || mx >= lastX + lastW || my < lastY || my >= lastY + lastH) return false;
        targetScroll = Math.clamp(targetScroll - (float) (scrollY * 24.0), 0.0f, maxScroll);
        return true;
    }

    private static int bodyHeight(Score score) {
        if (score.rounds().isEmpty()) return 22;
        int visible = Math.min(10, score.rounds().size());
        return 8 + visible * 14 + 16;
    }

    private static int medalColor(int index) {
        return switch (index) {
            case 0 -> GOLD;
            case 1 -> SILVER;
            case 2 -> BRONZE;
            default -> UiTheme.accent();
        };
    }

    private static String formatDuration(int seconds) {
        int mins = seconds / 60;
        int secs = seconds % 60;
        return String.format(Locale.ROOT, "%d:%02d", mins, secs);
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("earthgps.solo." + key, args);
    }
}
