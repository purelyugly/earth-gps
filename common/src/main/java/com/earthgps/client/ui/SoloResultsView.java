package com.earthgps.client.ui;

import com.earthgps.http.WikiImageCredit;

import com.earthgps.client.ClientGenerationState;
import com.earthgps.client.MpClientState;
import com.earthgps.geo.DistanceCalculator;
import com.earthgps.net.GenerationHudPayload;
import com.earthgps.net.MpPayloads.DuelState;
import com.earthgps.net.MpPayloads.PlayerStanding;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.RoundResult;
import com.earthgps.net.SoloRoundPayloads.State;
import com.earthgps.solo.DuelRules;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

import static com.earthgps.net.SoloRoundPayloads.MAX_ROUND_POINTS;

final class SoloResultsView {
    private static final int GOLD = 0xFFF4CC77;
    private static int[] wikiLinkRect;
    private static String wikiLinkUrl = "";
    private static WikiImageCredit wikiImageCredit = WikiImageCredit.EMPTY;
    private static float wikiScroll;
    private static float wikiTargetScroll;
    private static float wikiMaxScroll;
    private static int[] wikiBodyBounds;
    private static String lastWikiKey = "";

    private SoloResultsView() {}

    static Component city(RoundResult result) {
        if (result.cityName() != null && !result.cityName().isBlank()) {
            return Component.literal(result.cityName());
        }
        return Component.translatable("earthgps.solo.city." + result.location());
    }

    static Component country(RoundResult result) {
        if (result.countryName() != null && !result.countryName().isBlank()) {
            return Component.literal(result.countryName());
        }
        return Component.translatable("earthgps.solo.country." + result.location());
    }

    static void round(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, State state,
                      RoundReveal reveal, String lang, double mouseX, double mouseY, float dt) {
        wikiLinkRect = null;
        wikiLinkUrl = "";
        wikiBodyBounds = null;
        wikiMaxScroll = 0.0f;
        UiDraw.cutPanel(g, x, y, w, h, UiTheme.bgSection(), UiTheme.borderSubtle());
        int pad = 10;
        int left = x + pad;
        int inner = w - pad * 2;
        RoundResult result = state.results().getLast();
        int points = reveal.pointsShown();
        boolean revealed = reveal.answerVisible();
        boolean isStreak = state.config().mode().isStreakMode();
        boolean isBullseye = state.config().mode() == GameMode.BULLSEYE;
        int tierCol = !revealed ? UiTheme.accent()
                : isStreak ? (result.countryCorrect() ? UiTheme.success() : UiTheme.danger())
                : isBullseye ? (result.points() > 0 ? UiTheme.success() : UiTheme.danger())
                : RoundReveal.tierColor(result.points(), result.hasGuess());

        // 1. Location header
        UiDraw.icon(g, UiTheme.ICON.FLAG, left, y + 10, 12, tierCol);
        Component title = revealed ? city(result) : text("revealing_short");
        clipped(g, font, title, left + 16, y + 11, inner - 16, UiTheme.textPrimary());
        if (revealed) {
            clipped(g, font, country(result), left + 16, y + 23, inner - 16, UiTheme.textMuted());
        }
        g.horizontalLine(left, left + inner - 1, y + 38, UiTheme.borderSubtle());

        // 2. Score + distance (flat typography, single thin bar, no nested boxes or slop badges)
        String ptsStr = format(points, lang);
        largeScore(g, font, ptsStr, left, y + 46, tierCol, 1.85f);
        int ptsW = Math.round(font.width(ptsStr) * 1.85f);
        String maxSuffix = "/ " + format(MAX_ROUND_POINTS, lang);
        if (ptsW + 6 + font.width(maxSuffix) <= inner) {
            g.text(font, maxSuffix, left + ptsW + 5, y + 54, UiTheme.textDim(), false);
        }

        int metaY = y + 68;
        if (revealed) {
            if (result.hasGuess()) {
                String dist = DistanceCalculator.formatLocalized(result.meters(), lang);
                if (isStreak && !result.countryCorrect() && !result.guessedCountryName().isBlank()) {
                    String wrong = result.guessedCountryName() + " · " + dist;
                    UiDraw.icon(g, UiTheme.ICON.CLOSE, left, metaY - 1, 9, UiTheme.danger());
                    clipped(g, font, Component.literal(wrong), left + 12, metaY, inner - 12, UiTheme.danger());
                } else {
                    StringBuilder extra = new StringBuilder();
                    if (isBullseye && result.bullseyeRadiusMeters() > 0.0) {
                        extra.append(" · ").append(com.earthgps.solo.BullseyeRules.formatRadius(result.bullseyeRadiusMeters(), lang))
                                .append(" · ").append(text(result.points() > 0 ? "bullseye.hit" : "bullseye.miss").getString());
                    }
                    if (result.bonusPearl()) extra.append(" · ").append(text("speed_pearl_badge").getString());
                    if (result.expanded()) {
                        extra.append(" · ").append(text(isStreak ? "expand.result_badge_streak" : "expand.result_badge_classic").getString());
                    }
                    int distW = font.width(dist);
                    g.text(font, font.plainSubstrByWidth(dist, inner), left, metaY, UiTheme.textMuted(), false);
                    if (!extra.isEmpty() && distW + 4 < inner) {
                        int extraCol = isBullseye ? (result.points() > 0 ? UiTheme.success() : UiTheme.danger()) : GOLD;
                        clipped(g, font, Component.literal(extra.toString()), left + distW, metaY, inner - distW, extraCol);
                    }
                }
            } else {
                clipped(g, font, text("no_guess"), left, metaY, inner, UiTheme.danger());
            }
        } else {
            clipped(g, font, text("revealing_short"), left, metaY, inner, UiTheme.textMuted());
        }

        int barY = y + 82;
        g.fill(left, barY, left + inner, barY + 3, UiTheme.bgInput());
        float frac = isStreak ? (revealed ? 1.0f : 0.0f) : Math.clamp(points / (float) MAX_ROUND_POINTS, 0.0f, 1.0f);
        int fillW = Math.round(inner * frac);
        if (fillW > 0) {
            g.fill(left, barY, left + fillW, barY + 3, tierCol);
        }

        g.horizontalLine(left, left + inner - 1, y + 93, UiTheme.borderSubtle());

        // 3. Match scorecard / Streak history / Duel & MP standings + optional Wikipedia fact card
        int bodyY = y + 101;
        int bottomY = y + h - 8;
        boolean hasWiki = revealed && result.wikiExtract() != null
                && (!result.wikiTitle().isBlank() || !result.wikiExtract().isBlank());
        int wikiCardH = 0;
        if (hasWiki && bottomY - bodyY >= 104) {
            int avail = bottomY - bodyY;
            int visibleRounds = Math.min(Math.max(1, state.results().size()), 3);
            int scorecardMin = Math.min(avail - 76, 16 + visibleRounds * 15 + 4);
            wikiCardH = Math.clamp(avail - scorecardMin - 6, 74, 136);
            bottomY -= wikiCardH + 6;
        }
        var mp = MpClientState.roundSync();
        boolean isDuel = state.config().mode() == GameMode.DUELS && mp.duel() != null && mp.duel().active();

        if (isDuel) {
            int afterDuel = renderDuelRoundClash(g, font, left, bodyY, inner, mp.duel(), revealed, lang);
            if (mp.standings().size() >= 2 && revealed && bottomY - afterDuel >= 28) {
                renderMpStandingsTable(g, font, left, afterDuel, inner, bottomY - afterDuel, mp.standings(), mp.coop(), true, lang);
            }
        } else if (mp.multiplayer() && mp.standings().size() >= 2 && revealed) {
            renderMpStandingsTable(g, font, left, bodyY, inner, Math.max(0, bottomY - bodyY), mp.standings(), mp.coop(), false, lang);
        } else if (isStreak) {
            renderStreakScorecard(g, font, left, bodyY, inner, Math.max(0, bottomY - bodyY), state, points, lang);
        } else {
            renderClassicScorecard(g, font, left, bodyY, inner, Math.max(0, bottomY - bodyY), state, points, tierCol, lang);
        }

        if (wikiCardH > 0) {
            renderWikiFactCard(g, font, left, bottomY + 6, inner, wikiCardH, state, result, mouseX, mouseY, dt);
        }
    }

    static boolean mouseScrolled(double mx, double my, double scrollY) {
        if (wikiMaxScroll <= 0.5f || wikiBodyBounds == null) return false;
        if (mx < wikiBodyBounds[0] || mx >= wikiBodyBounds[0] + wikiBodyBounds[2]
                || my < wikiBodyBounds[1] || my >= wikiBodyBounds[1] + wikiBodyBounds[3]) {
            return false;
        }
        wikiTargetScroll = Math.clamp(wikiTargetScroll - (float) (scrollY * 18.0), 0.0f, wikiMaxScroll);
        return true;
    }

    static boolean mouseClicked(double mx, double my, int button, Screen parent) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT || wikiLinkRect == null
                || wikiLinkUrl == null) {
            return false;
        }
        if (mx >= wikiLinkRect[0] && mx < wikiLinkRect[0] + wikiLinkRect[2]
                && my >= wikiLinkRect[1] && my < wikiLinkRect[1] + wikiLinkRect[3]) {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
            Minecraft.getInstance().gui.setScreen(new SourceCreditsScreen(parent, wikiLinkUrl, wikiImageCredit));
            return true;
        }
        return false;
    }

    private static void renderWikiFactCard(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                           State state, RoundResult result, double mouseX, double mouseY, float dt) {
        String wikiKey = result.location() + "|" + state.results().size();
        if (!wikiKey.equals(lastWikiKey)) {
            wikiScroll = 0.0f;
            wikiTargetScroll = 0.0f;
            lastWikiKey = wikiKey;
        }

        g.horizontalLine(x, x + w - 1, y, UiTheme.borderSubtle());
        int topY = y + 6;
        int availH = h - 6;

        String linkLabel = Component.translatable("earthgps.sources.title").getString();
        boolean canOpen = !result.wikiExtract().isBlank() || result.imageCredit().reusable();
        int linkW = canOpen ? font.width(linkLabel) + 8 : 0;
        int linkX = x + w - linkW;
        if (canOpen) {
            boolean hovered = mouseX >= linkX && mouseX < linkX + linkW && mouseY >= topY - 2 && mouseY < topY + 11;
            if (hovered) UiCursor.requestPointer();
            UiDraw.cutPanel(g, linkX, topY - 2, linkW, 13,
                    hovered ? UiAnim.scaleAlpha(UiTheme.accent(), 0.25f) : UiTheme.bgInput(),
                    hovered ? UiTheme.accent() : UiTheme.borderSubtle());
            g.text(font, linkLabel, linkX + 4, topY, hovered ? UiTheme.textPrimary() : UiTheme.accent(), false);
            wikiLinkRect = new int[]{linkX, topY - 2, linkW, 13};
            wikiLinkUrl = result.wikiUrl();
            wikiImageCredit = result.imageCredit();
        }

        UiDraw.icon(g, UiTheme.ICON.BOOK, x, topY, 10, UiTheme.accent());
        String title = result.wikiTitle() != null && !result.wikiTitle().isBlank()
                ? result.wikiTitle() : city(result).getString();
        int titleMaxW = Math.max(24, w - 14 - (linkW > 0 ? linkW + 6 : 0));
        g.text(font, font.plainSubstrByWidth(title, titleMaxW), x + 13, topY + 1, UiTheme.textPrimary(), false);

        g.text(font, Component.translatable("earthgps.sources.short_notice"), x, topY + 12, UiTheme.textDim(), false);
        int contentY = topY + 25;
        int contentH = availH - 25;
        int textX = x;
        int textW = w;

        if (result.imageCredit().reusable() && result.wikiThumbUrl() != null && !result.wikiThumbUrl().isBlank() && contentH >= 28 && w >= 120) {
            ClientWikiImageCache.Entry img = ClientWikiImageCache.getOrLoad(result.wikiThumbUrl());
            if (img.status() == ClientWikiImageCache.Status.READY && img.textureId() != null) {
                int thumbSize = Math.min(44, contentH);
                int tx = x;
                int ty = contentY;
                UiDraw.cutPanel(g, tx, ty, thumbSize, thumbSize, UiTheme.bgInput(), UiTheme.borderSubtle());
                int ix = tx + 1, iy = ty + 1, iw = thumbSize - 2, ih = thumbSize - 2;
                double imgAspect = (double) img.width() / img.height();
                float u = 0.0f, v = 0.0f;
                int rw = img.width(), rh = img.height();
                if (imgAspect > 1.0) {
                    rw = Math.max(1, img.height());
                    u = (img.width() - rw) * 0.5f;
                } else {
                    rh = Math.max(1, img.width());
                    v = (img.height() - rh) * 0.5f;
                }
                g.blit(RenderPipelines.GUI_TEXTURED, img.textureId(), ix, iy, u, v, iw, ih,
                        rw, rh, img.width(), img.height(), 0xFFFFFFFF);
                textX = x + thumbSize + 6;
                textW = Math.max(40, w - thumbSize - 6);
            }
        }

        if (result.wikiExtract() != null && !result.wikiExtract().isBlank() && contentH >= 10) {
            var lines = font.split(Component.literal(result.wikiExtract()), textW);
            if (lines.size() * 10 > contentH) {
                lines = font.split(Component.literal(result.wikiExtract()), Math.max(36, textW - 6));
            }
            int totalH = lines.size() * 10;
            wikiMaxScroll = Math.max(0.0f, totalH - contentH);
            wikiTargetScroll = Math.clamp(wikiTargetScroll, 0.0f, wikiMaxScroll);
            wikiScroll = UiAnim.approach(wikiScroll, wikiTargetScroll, 18.0f, dt);

            g.enableScissor(textX, contentY, textX + textW, contentY + contentH);
            int scrollPx = Math.round(wikiScroll);
            for (int i = 0; i < lines.size(); i++) {
                int lineY = contentY + i * 10 - scrollPx;
                if (lineY + 10 >= contentY && lineY <= contentY + contentH) {
                    g.text(font, lines.get(i), textX, lineY, UiTheme.textMuted(), false);
                }
            }
            g.disableScissor();
            if (wikiMaxScroll > 0.5f) {
                UiDraw.scrollbar(g, x + w - 3, contentY, contentH, wikiScroll, (int) Math.ceil(wikiMaxScroll), contentH);
            }
            wikiBodyBounds = new int[]{x, contentY, w, contentH};
        }
    }

    private static void renderClassicScorecard(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                               State state, int shownPoints, int currentTierCol, String lang) {
        if (h < 14) return;
        RoundResult last = state.results().getLast();
        int total = state.total() - last.points() + shownPoints;
        String totalStr = format(total, lang);
        int totalW = font.width(totalStr);
        clipped(g, font, text("match_score"), x, y, Math.max(20, w - totalW - 8), UiTheme.textMuted());
        g.text(font, totalStr, x + w - totalW, y, UiTheme.textPrimary(), false);

        int totalRounds = state.config().roundCount();
        int ry = y + 16;
        int rowH = 15;
        int maxRows = Math.max(0, (h - 16) / rowH);
        int startIdx = totalRounds > maxRows ? Math.max(0, state.results().size() - maxRows) : 0;
        int endIdx = Math.min(totalRounds, startIdx + maxRows);

        for (int i = startIdx; i < endIdx; i++) {
            boolean done = i < state.results().size();
            boolean current = i == state.results().size() - 1;
            int dotCol = !done ? UiTheme.borderSubtle()
                    : (current ? currentTierCol : RoundReveal.tierColor(state.results().get(i).points(), state.results().get(i).hasGuess()));
            g.fill(x, ry + 3, x + 3, ry + 6, dotCol);

            if (done) {
                RoundResult r = state.results().get(i);
                int rPts = current ? shownPoints : r.points();
                String pts = format(rPts, lang);
                int pw = font.width(pts);
                String name = (i + 1) + ". " + city(r).getString();
                clipped(g, font, Component.literal(name), x + 7, ry + 1, Math.max(20, w - pw - 12),
                        current ? UiTheme.textPrimary() : UiTheme.textMuted());
                g.text(font, pts, x + w - pw, ry + 1, dotCol, false);
            } else {
                String label = (i + 1) + ".";
                g.text(font, label, x + 7, ry + 1, UiTheme.textDim(), false);
                int dashW = font.width("—");
                g.text(font, "—", x + w - dashW, ry + 1, UiTheme.textDim(), false);
            }
            ry += rowH;
        }
    }

    private static void renderStreakScorecard(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                              State state, int shownPoints, String lang) {
        if (h < 14) return;
        String streakTxt = Integer.toString(state.streak());
        int sw = font.width(streakTxt);
        clipped(g, font, text("streak.current_label"), x, y, Math.max(20, w - sw - 8), UiTheme.textMuted());
        g.text(font, streakTxt, x + w - sw, y, state.streakBroken() ? UiTheme.danger() : UiTheme.success(), false);

        int ry = y + 16;
        int rowH = 15;
        int maxRows = Math.max(0, (h - 16) / rowH);
        int count = state.results().size();
        int startIdx = Math.max(0, count - maxRows);
        boolean landmarkStreak = state.config().mode() == GameMode.LANDMARK_STREAK;
        for (int i = startIdx; i < count; i++) {
            RoundResult r = state.results().get(i);
            boolean current = i == count - 1;
            int col = r.countryCorrect() ? UiTheme.success() : UiTheme.danger();
            g.fill(x, ry + 3, x + 3, ry + 6, col);
            String line = (i + 1) + ". " + (landmarkStreak ? city(r).getString() : country(r).getString());
            clipped(g, font, Component.literal(line), x + 7, ry + 1, Math.max(20, w - 22),
                    current ? UiTheme.textPrimary() : UiTheme.textMuted());
            UiDraw.icon(g, r.countryCorrect() ? UiTheme.ICON.CHECK : UiTheme.ICON.CLOSE, x + w - 10, ry, 10, col);
            ry += rowH;
        }
    }

    private static int renderDuelRoundClash(GuiGraphicsExtractor g, Font font, int x, int y, int w,
                                            DuelState d, boolean revealed, String lang) {
        String multStr = DuelRules.formatMultiplier(d.multiplier());
        int multCol = d.multiplier() > 1.01 ? GOLD : UiTheme.textMuted();
        g.text(font, text("duel.hp_header"), x, y, UiTheme.textMuted(), false);
        int mw = font.width(multStr);
        g.text(font, multStr, x + w - mw, y, multCol, false);

        double elapsedSec = revealed && MpClientState.resultStageStartNs() > 0L
                ? Math.max(0.0, (System.nanoTime() - MpClientState.resultStageStartNs()) / 1_000_000_000.0)
                : 0.0;
        double drainT = Math.clamp((elapsedSec - 0.45) / 0.70, 0.0, 1.0);
        double drainEase = 1.0 - Math.pow(1.0 - drainT, 3.0);

        String nameA = d.labelA().isBlank() ? text("duel.team_a").getString() : d.labelA();
        String nameB = d.labelB().isBlank() ? text("duel.team_b").getString() : d.labelB();
        renderDuelHpRow(g, font, x, y + 14, w, d.primaryIdA(), nameA,
                d.prevHpA(), d.hpA(), d.maxHp(), revealed ? d.lastDamageA() : 0,
                revealed, drainEase, SoloUnifiedLobbyView.TEAM_A_COLOR, lang);
        renderDuelHpRow(g, font, x, y + 37, w, d.primaryIdB(), nameB,
                d.prevHpB(), d.hpB(), d.maxHp(), revealed ? d.lastDamageB() : 0,
                revealed, drainEase, SoloUnifiedLobbyView.TEAM_B_COLOR, lang);
        return y + 60;
    }

    private static void renderDuelHpRow(GuiGraphicsExtractor g, Font font, int x, int y, int w, java.util.UUID headId,
                                        String label, int prevHp, int hp, int maxHp, int dmg,
                                        boolean revealed, double drainEase, int col, String lang) {
        UiPlayerHeads.drawHead(g, headId, x, y + 1, 14, 0);
        int tx = x + 19;
        int tw = Math.max(30, w - 19);

        int shownHp = revealed ? (int) Math.round(prevHp + (hp - prevHp) * drainEase) : prevHp;
        String hpStr = format(shownHp, lang);
        String dmgStr = (revealed && dmg > 0) ? (" -" + format(dmg, lang)) : "";
        int rightW = font.width(hpStr) + font.width(dmgStr);

        g.text(font, font.plainSubstrByWidth(label, Math.max(20, tw - rightW - 5)), tx, y, UiTheme.textPrimary(), false);
        int hpX = tx + tw - rightW;
        g.text(font, hpStr, hpX, y, col, false);
        if (!dmgStr.isEmpty()) {
            g.text(font, dmgStr, hpX + font.width(hpStr), y, UiTheme.danger(), false);
        }

        int barY = y + 10;
        int trailHp = revealed ? (int) Math.round(prevHp + (hp - prevHp) * drainEase) : prevHp;
        ClientRoundHud.drawSegmentedHpBar(g, tx, barY, tw, 6, revealed ? hp : prevHp,
                (revealed && dmg > 0) ? trailHp : hp, maxHp, col, false, 1.0f);
    }

    private static void renderMpStandingsTable(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                               List<PlayerStanding> standings, boolean coop, boolean duel, String lang) {
        g.text(font, text(coop ? "mp.team_pins_title" : "mp.standings_title"), x, y, UiTheme.textMuted(), false);
        int ry = y + 13;
        for (PlayerStanding st : standings) {
            if (ry + 13 > y + h) break;
            UiPlayerHeads.drawHead(g, st.id(), x, ry + 1, 10, 0);
            String right = (coop || duel)
                    ? (st.hasGuess() ? format(st.roundPoints(), lang) : "—")
                    : ("+" + format(st.roundPoints(), lang) + " · " + format(st.totalPoints(), lang));
            int rightW = font.width(right);
            String name = (st.bestTeamPin() ? "★ " : "") + st.name();
            int nameMaxW = Math.max(24, w - 18 - rightW);
            g.text(font, font.plainSubstrByWidth(name, nameMaxW), x + 14, ry + 2,
                    st.bestTeamPin() ? GOLD : UiTheme.textPrimary(), false);
            g.text(font, right, x + w - rightW, ry + 2, UiTheme.textMuted(), false);
            ry += 14;
        }
    }

    static int liveActivePercent() {
        List<GenerationHudPayload.JobEntry> jobs = ClientGenerationState.activeJobs();
        if (jobs.isEmpty()) return -1;
        return jobs.getFirst().percent();
    }

    static GenerationHudPayload.JobEntry liveActiveJob() {
        List<GenerationHudPayload.JobEntry> jobs = ClientGenerationState.activeJobs();
        return jobs.isEmpty() ? null : jobs.getFirst();
    }

    static int summaryCardHeight(int mapHeight) {
        return mapHeight >= 220 ? 54 : 50;
    }

    static void summary(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, State state,
                        String lang, double summaryElapsedMs) {
        UiDraw.cutPanel(g, x, y, w, h, UiTheme.bgSection(), UiTheme.borderSubtle());
        int pad = 10;
        int left = x + pad;
        int inner = w - pad * 2;
        int cardH = summaryCardHeight(h);
        boolean isStreak = state.config().mode().isStreakMode();
        var mp = MpClientState.roundSync();
        boolean isDuel = state.config().mode() == GameMode.DUELS && mp.duel() != null && mp.duel().active();
        boolean duelWon = isDuel && mp.duel().winningTeam() != 0 && mp.duel().winningTeam() == mp.duel().selfTeam();
        int accent = isDuel ? (duelWon ? UiTheme.success() : UiTheme.danger())
                : (state.newRecord() ? GOLD : UiTheme.accent());

        // Clean inline header (no heavy colored box banner)
        UiDraw.icon(g, isDuel ? (duelWon ? UiTheme.ICON.TROPHY : UiTheme.ICON.TARGET)
                : (isStreak ? UiTheme.ICON.FLAG : UiTheme.ICON.TROPHY), left, y + 9, 12, accent);
        Component heading = isDuel ? text(duelWon ? "mp.victory_hero" : "mp.defeat_hero")
                : text(state.newRecord() ? "new_record" : (isStreak ? "streak.summary_title" : "match_score"));
        clipped(g, font, heading, left + 16, y + 11, inner - 16, state.newRecord() || isDuel ? accent : UiTheme.textMuted());

        double animatedSum = 0.0;
        for (int i = 0; i < state.results().size(); i++) {
            double slotTargetMs = SoloMapRenderer.SUMMARY_SLOT_START_MS + i * SoloMapRenderer.SUMMARY_SLOT_STEP_MS + 360.0;
            double frac = Math.clamp((summaryElapsedMs - slotTargetMs) / 360.0, 0.0, 1.0);
            double ease = 1.0 - Math.pow(1.0 - frac, 3);
            animatedSum += state.results().get(i).points() * ease;
        }

        int roundCount = state.config().roundCount();
        int heroY = y + 27;
        if (isDuel) {
            DuelState d = mp.duel();
            UiPlayerHeads.drawHead(g, d.primaryIdA(), left, heroY, 14, 0);
            String hpPair = format(d.hpA(), lang) + " — " + format(d.hpB(), lang);
            int hpW = font.width(hpPair);
            g.text(font, hpPair, left + (inner - hpW) / 2, heroY + 3, UiTheme.textPrimary(), false);
            UiPlayerHeads.drawHead(g, d.primaryIdB(), left + inner - 14, heroY, 14, 0);
            clipped(g, font, text("duel.summary_rounds", state.results().size(), DuelRules.formatMultiplier(d.multiplier())),
                    left, heroY + 18, inner, UiTheme.textMuted());
        } else if (isStreak) {
            UiPlayerHeads.drawHead(g, UiPlayerHeads.localPlayerId(), left, heroY, 16, 0);
            int sx = left + 22;
            int sInner = Math.max(24, inner - 22);
            String streakLine = text("streak.hud", state.streak()).getString();
            clipped(g, font, Component.literal(streakLine), sx, heroY, sInner, UiTheme.textPrimary());
            String ptsSub = format((int) Math.round(animatedSum), lang) + " " + text("streak.pts_short").getString();
            clipped(g, font, Component.literal(ptsSub), sx, heroY + 10, sInner, UiTheme.textMuted());
        } else {
            UiPlayerHeads.drawHead(g, UiPlayerHeads.localPlayerId(), left, heroY, 16, 0);
            int sx = left + 22;
            int sInner = Math.max(24, inner - 22);
            String animatedTotal = format((int) Math.round(animatedSum), lang);
            int matchMax = roundCount * MAX_ROUND_POINTS;
            String maxTxt = " / " + format(matchMax, lang);
            int totW = font.width(animatedTotal);
            g.text(font, animatedTotal, sx, heroY, UiTheme.textPrimary(), false);
            if (totW + font.width(maxTxt) <= sInner) {
                g.text(font, maxTxt, sx + totW, heroY, UiTheme.textDim(), false);
            }
            int barY = heroY + 12;
            g.fill(sx, barY, sx + sInner, barY + 3, UiTheme.bgInput());
            int fillW = Math.clamp((int) Math.round(sInner * (animatedSum / Math.max(1, matchMax))), 0, sInner);
            if (fillW > 0) {
                g.fill(sx, barY, sx + fillW, barY + 3, accent);
            }
        }
        g.horizontalLine(left, left + inner - 1, y + cardH - 2, UiTheme.borderSubtle());
    }

    static String format(int points, String lang) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag(lang.replace('_', '-'))).format(points);
    }

    private static void clipped(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int w, int color) {
        g.text(font, font.plainSubstrByWidth(text.getString(), Math.max(0, w)), x, y, color, false);
    }

    private static void largeScore(GuiGraphicsExtractor g, Font font, String score, int x, int y, int color, float scale) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        g.text(font, score, 0, 0, color, false);
        g.pose().popMatrix();
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("earthgps.solo." + key, args);
    }
}
