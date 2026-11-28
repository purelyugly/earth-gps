package com.earthgps.client.ui;

import com.earthgps.client.ClientKeybinds;
import com.earthgps.client.ClientPlayerProfile;
import com.earthgps.client.MpClientState;
import com.earthgps.game.MatchLobby;
import com.earthgps.net.MpPayloads;
import com.earthgps.net.MpPayloads.DuelState;
import com.earthgps.net.MpPayloads.MpRoundSync;
import com.earthgps.net.SoloRoundPayloads;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.MatchConfig;
import com.earthgps.net.SoloRoundPayloads.SoloEvent;
import com.earthgps.profile.PlayerProfile;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.solo.DuelRules;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Unified top-center match HUD dock (adapts cleanly to Duels 1v1/Teams, Classic Solo/FFA/Co-op, and Country Streak),
 * with a non-overlapping vertical toast stack underneath and translucent GeoGuessing inter-round countdown overlay.
 */
public final class ClientRoundHud {
    public static final Identifier LAYER_ID =
            Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "round_clock");
    private static final int GOLD = 0xFFF4CC77;
    private static final int SKY_WEATHER = 0xFF7DD3FC;
    private static final int DOCK_Y = 8;
    private static final int DOCK_H = 24;
    private static final int DUEL_DOCK_H = 28;

    private static int seconds;
    private static int totalSeconds = SoloRoundPayloads.ROUND_SECONDS;
    private static boolean clockSlowed = false;
    private static int lastAnnouncedSecond = -1;
    private static float visAlpha = 0.0f;
    private static long lastFrameNs = 0L;

    private static long transitionStartNs = 0L;
    private static int transitionRound = 0;
    private static int transitionTotalRounds = SoloRoundPayloads.ROUNDS;
    private static boolean transitionStreak = false;
    private static boolean transitionDuel = false;
    private static int transitionEventMask = 0;
    private static int activeRoundEventMask = 0;

    private ClientRoundHud() {}

    public static void receive(int secondsLeft, int durationSeconds) {
        receive(secondsLeft, durationSeconds, false);
    }

    public static void receive(int secondsLeft, int durationSeconds, boolean slowed) {
        seconds = Math.max(0, secondsLeft);
        totalSeconds = Math.max(0, durationSeconds);
        clockSlowed = slowed;
        if (totalSeconds > 0 && SoloRoundScreen.isExploring()) {
            if (seconds <= 10 && seconds > 0 && lastAnnouncedSecond != seconds) {
                float pitch = 1.05f + (10 - seconds) * 0.07f;
                Minecraft.getInstance().getSoundManager().play(
                        SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, 0.42f));
            } else if (seconds == 0 && lastAnnouncedSecond > 0) {
                Minecraft.getInstance().getSoundManager().play(
                        SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), 0.85f, 0.50f));
            }
            lastAnnouncedSecond = seconds;
        }
    }

    static int summaryReturnSecondsLeft() {
        return (totalSeconds == 30 && seconds > 0 && seconds <= 15) ? seconds : 0;
    }

    static void onRoundEntered(int roundNum, int totalRounds, GameMode mode, int activeEventsMask) {
        transitionStartNs = System.nanoTime();
        transitionRound = Math.max(1, roundNum);
        transitionTotalRounds = Math.max(1, totalRounds);
        transitionStreak = mode.isStreakMode();
        transitionDuel = (mode == GameMode.DUELS);
        transitionEventMask = activeEventsMask;
        activeRoundEventMask = activeEventsMask;
        lastAnnouncedSecond = -1;
        Minecraft.getInstance().getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.15f, 0.25f));
    }

    static int secondsLeft() { return seconds; }
    static int totalDurationSeconds() { return totalSeconds; }

    static String formattedTime() {
        if (totalSeconds == 0) return "\u221e";
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    public static void onMovementInput(ClientInput in, Consumer<Vec2> setMoveVector) {
        if (!SoloRoundScreen.isPearlsOnlyLocked()) return;
        in.keyPresses = Input.EMPTY;
        setMoveVector.accept(Vec2.ZERO);
    }

    public static void renderHud(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        float dt = UiAnim.deltaSeconds(now, lastFrameNs);
        lastFrameNs = now;

        boolean hudVisible = mc.player != null && !mc.gui.hud.isHidden() && !mc.getDebugOverlay().showDebugScreen();
        if (!hudVisible) {
            visAlpha = UiAnim.approach(visAlpha, 0.0f, 12.0f, dt);
            return;
        }

        MpRoundSync mp = MpClientState.roundSync();
        Font font = mc.font;
        String lang = mc.options.languageCode;

        // Lobby HUD: undecided world chooser, incoming invite, live generation bar, or Sky Observatory dock
        if (mc.gui.screen() == null && mc.level != null) {
            if (MatchLobby.isUndecided(mc.level)) {
                renderChooseWorldModePill(g, font, 10, ClientLobbyRenderer.isLookingAtLobbyTable(mc));
            } else if (MatchLobby.contains(mc.level)) {
                if (MpClientState.isPendingInviteForSelf()) {
                    renderIncomingInvitePill(g, font, 10);
                } else if (SoloRoundScreen.isGeneratingInLobby()) {
                    renderLobbyGeneratingPill(g, font, 10);
                } else if (SoloRoundScreen.isInLobby()) {
                    renderLobbyDockPill(g, font, lang, 10, ClientLobbyRenderer.isLookingAtLobbyTable(mc));
                }
            }
        }

        // Translucent GeoGuessing inter-round countdown / generation overlay while flying freely
        if (mc.gui.screen() == null && mp.multiplayer()
                && (mp.interStage() == MpPayloads.STAGE_COUNTDOWN || mp.interStage() == MpPayloads.STAGE_WAITING_GEN)) {
            renderMpTransitionOverlay(g, font, mp, now);
        }

        // Solo post-round free-fly inspect pill
        if (mc.gui.screen() == null && SoloRoundScreen.isInspecting() && !mp.multiplayer()) {
            renderInspectPill(g, font, 10);
        }

        boolean exploring = SoloRoundScreen.isExploring();
        if (!exploring) {
            transitionStartNs = 0L;
        }
        visAlpha = UiAnim.approach(visAlpha, exploring ? 1.0f : 0.0f, 12.0f, dt);

        int dockBottom = 4;
        if (exploring && visAlpha >= 0.02f && mc.gui.screen() == null) {
            boolean hasDuelHud = mp.duel() != null && mp.duel().active();
            if (hasDuelHud) {
                dockBottom = renderDuelDock(g, font, mp, lang);
            } else {
                dockBottom = renderStandardDock(g, font, mp, lang);
            }
        }

        // Portal arrival shimmer + round entry banner (positioned safely below the dock)
        if (exploring && transitionStartNs > 0L && mc.gui.screen() == null) {
            renderRoundTransition(g, font, now, dockBottom);
        }

        // Non-overlapping vertical stack of temporary notifications strictly beneath the dock
        if (exploring && mc.gui.screen() == null) {
            int stackY = dockBottom + 6;
            if (mp.multiplayer() && mp.selfLockedIn()) {
                stackY += renderMpWaitingPill(g, font, mp.lockedCount(), mp.totalParticipants(), stackY) + 4;
            }
            if (SoloRoundScreen.activeExpandStatus() == SoloRoundPayloads.ExpandStatus.GENERATING) {
                renderExpandProgressPill(g, font, stackY);
            } else if (SoloArenaBorderRenderer.isExpandedBannerVisible()) {
                renderExpandReadyPill(g, font, stackY);
            }
        }
    }

    /**
     * Compact 32px monolithic Duels top-bar:
     * [Head A] [Name A  HP A / bar] | [Timer / small R# · mult + icons / full-width bar] | [HP B  Name B / bar] [Head B]
     */
    private static int renderDuelDock(GuiGraphicsExtractor g, Font font, MpRoundSync mp, String lang) {
        DuelState d = mp.duel();
        int totalW = Math.min(332, g.guiWidth() - 16);
        int x = (g.guiWidth() - totalW) / 2;
        int y = DOCK_Y;
        int h = DUEL_DOCK_H;

        float alpha = visAlpha * ClientUiConfig.hudOpacity();
        float bgAlpha = visAlpha * ClientUiConfig.hudBgOpacity();
        boolean shadow = UiDraw.hudTextShadow();
        int timerCol = timerAccent(mp.pressureActive());
        boolean urgent = (totalSeconds > 0 && seconds <= 10) || mp.pressureActive();

        int cardBg = ClientUiConfig.hudShowBackground()
                ? UiAnim.scaleAlpha(UiTheme.bgWindow(), bgAlpha)
                : UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.80f * alpha);
        int cardBorder = urgent ? UiAnim.scaleAlpha(UiTheme.danger(), 0.88f * alpha)
                : UiAnim.scaleAlpha(UiTheme.borderOuter(), alpha);
        UiDraw.cutPanel(g, x, y, totalW, h, cardBg, cardBorder);
        g.fill(x + 3, y + 1, x + totalW - 3, y + 2, UiAnim.scaleAlpha(UiTheme.highlightTop(), alpha * 0.7f));

        // Monolithic center timer section separated by clean vertical dividers
        int midW = Math.min(74, Math.max(64, totalW / 5));
        int midX = x + (totalW - midW) / 2;
        int divCol = urgent ? UiAnim.scaleAlpha(UiTheme.danger(), 0.55f * alpha)
                : UiAnim.scaleAlpha(UiTheme.borderSubtle(), alpha);
        g.fill(midX + 1, y + 1, midX + midW - 1, y + h - 1,
                UiAnim.scaleAlpha(UiTheme.bgInput(), ClientUiConfig.hudShowBackground() ? bgAlpha : 0.75f * alpha));
        g.verticalLine(midX, y + 2, y + h - 3, divCol);
        g.verticalLine(midX + midW - 1, y + 2, y + h - 3, divCol);

        String timeStr = formattedTime();
        int timeCol = urgent ? UiTheme.danger()
                : (totalSeconds > 0 && seconds <= 30) ? UiTheme.warning() : UiTheme.textPrimary();
        g.text(font, timeStr, midX + (midW - font.width(timeStr)) / 2, y + 4, UiAnim.scaleAlpha(timeCol, alpha), shadow);

        // Smaller sub-row (0.76x): R# · mult + compact event icons
        String rTxt = Component.translatable("earthgps.solo.duel.hud_round", SoloRoundScreen.activeRound()).getString();
        String multStr = DuelRules.formatMultiplier(d.multiplier());
        int evCount = activeEventIconCount();
        boolean showSlow = clockSlowed && totalSeconds > 0;
        String slowStr = showSlow ? " 0.5\u00d7" : "";
        float subScale = 0.76f;
        int textRawW = font.width(rTxt) + 4 + font.width(multStr) + font.width(slowStr);
        int textScaledW = Math.round(textRawW * subScale);
        int iconsW = evCount > 0 ? (evCount * 10 + 2) : 0;
        int row2W = textScaledW + iconsW;
        int rx = midX + Math.max(3, (midW - row2W) / 2);
        int ry = y + 15;

        g.pose().pushMatrix();
        g.pose().translate(rx, ry);
        g.pose().scale(subScale, subScale);
        int lx = 0;
        g.text(font, rTxt, lx, 0, UiAnim.scaleAlpha(UiTheme.textMuted(), alpha), shadow);
        lx += font.width(rTxt) + 4;
        int multCol = d.multiplier() > 1.01 ? GOLD : UiTheme.textDim();
        g.text(font, multStr, lx, 0, UiAnim.scaleAlpha(multCol, alpha), shadow);
        lx += font.width(multStr);
        if (showSlow) {
            g.text(font, slowStr, lx, 0, UiAnim.scaleAlpha(GOLD, alpha), shadow);
        }
        g.pose().popMatrix();

        if (evCount > 0) {
            drawEventIconsOnly(g, rx + textScaledW + 3, ry - 1, alpha);
        }

        drawTimerBar(g, midX + 5, y + h - 3, midW - 10, timerCol, alpha);

        // Team A (left wing)
        int headSize = 16;
        int headY = y + (h - headSize) / 2;
        int headAX = x + 6;
        UiPlayerHeads.drawHead(g, d.primaryIdA(), headAX, headY, headSize, 0, alpha);
        if (d.lockedA()) {
            g.fill(headAX + headSize - 4, headY + headSize - 4, headAX + headSize + 1, headY + headSize + 1,
                    UiAnim.scaleAlpha(UiTheme.success(), alpha));
        }
        int barAX = headAX + headSize + 6;
        int barAW = Math.max(24, (midX - 6) - barAX);
        String nameA = d.labelA().isBlank() ? Component.translatable("earthgps.solo.duel.team_a").getString() : d.labelA();
        String hpAStr = SoloResultsView.format(d.hpA(), lang);
        int hpAW = font.width(hpAStr);
        if (barAW - hpAW > 14) {
            g.text(font, font.plainSubstrByWidth(nameA, barAW - hpAW - 4),
                    barAX, y + 5, UiAnim.scaleAlpha(d.selfTeam() == 1 ? UiTheme.textPrimary() : UiTheme.textMuted(), alpha), shadow);
        }
        g.text(font, hpAStr, barAX + barAW - hpAW, y + 5, UiAnim.scaleAlpha(SoloUnifiedLobbyView.TEAM_A_COLOR, alpha), shadow);
        drawSegmentedHpBar(g, barAX, y + 16, barAW, 6, d.hpA(), d.hpA(), d.maxHp(), SoloUnifiedLobbyView.TEAM_A_COLOR, false, alpha);

        // Team B (right wing)
        int headBX = x + totalW - 6 - headSize;
        UiPlayerHeads.drawHead(g, d.primaryIdB(), headBX, headY, headSize, 0, alpha);
        if (d.lockedB()) {
            g.fill(headBX - 1, headY + headSize - 4, headBX + 4, headY + headSize + 1,
                    UiAnim.scaleAlpha(UiTheme.success(), alpha));
        }
        int barBX = midX + midW + 6;
        int barBW = Math.max(24, (headBX - 6) - barBX);
        String nameB = d.labelB().isBlank() ? Component.translatable("earthgps.solo.duel.team_b").getString() : d.labelB();
        String hpBStr = SoloResultsView.format(d.hpB(), lang);
        int hpBW = font.width(hpBStr);
        g.text(font, hpBStr, barBX, y + 5, UiAnim.scaleAlpha(SoloUnifiedLobbyView.TEAM_B_COLOR, alpha), shadow);
        if (barBW - hpBW > 14) {
            String clippedB = font.plainSubstrByWidth(nameB, barBW - hpBW - 4);
            g.text(font, clippedB, barBX + barBW - font.width(clippedB), y + 5,
                    UiAnim.scaleAlpha(d.selfTeam() == 2 ? UiTheme.textPrimary() : UiTheme.textMuted(), alpha), shadow);
        }
        drawSegmentedHpBar(g, barBX, y + 16, barBW, 6, d.hpB(), d.hpB(), d.maxHp(), SoloUnifiedLobbyView.TEAM_B_COLOR, true, alpha);
        UiDraw.cornerTicks(g, x, y, totalW, h, 4, UiAnim.scaleAlpha(timerCol, 0.80f * alpha));

        return y + h;
    }

    /**
     * Slim 24px single-row top-bar for Solo / Classic / Country Streak / FFA / Co-op:
     * [Head] [1/5 · 🏆 1 605 / slim pips] | [event icons + 2:59 / slim bar]
     */
    private static int renderStandardDock(GuiGraphicsExtractor g, Font font, MpRoundSync mp, String lang) {
        List<java.util.UUID> headIds = collectStandardDockHeads(mp);
        int extraHeads = Math.max(0, headIds.size() - 1);
        int headSize = 14;
        int stackW = headSize + extraHeads * 8;

        boolean isStreak = SoloRoundScreen.activeMode().isStreakMode();
        String leftMetric = isStreak
                ? Integer.toString(SoloRoundScreen.activeStreak())
                : (SoloRoundScreen.activeRound() + "/" + SoloRoundScreen.activeRoundCount());
        String totalTxt = SoloResultsView.format(SoloRoundScreen.total(), lang);

        int evCount = activeEventIconCount();
        boolean showSlow = clockSlowed && totalSeconds > 0;
        String timeStr = formattedTime();
        String slowStr = showSlow ? " 0.5\u00d7" : "";

        int leftContentW = 6 + stackW + 6 + (isStreak ? 12 : 0) + font.width(leftMetric)
                + 12 + 12 + font.width(totalTxt) + 8;
        int evRowW = evCount > 0 ? (evCount * 11 - 3 + 5) : 0;
        int timerContentW = 8 + evRowW + font.width(timeStr) + font.width(slowStr) + 8;
        int timerW = Math.max(54, timerContentW);
        int totalW = Math.min(Math.max(186, leftContentW + timerW), g.guiWidth() - 16);
        int x = (g.guiWidth() - totalW) / 2;
        int y = DOCK_Y;
        int h = DOCK_H;

        float alpha = visAlpha * ClientUiConfig.hudOpacity();
        float bgAlpha = visAlpha * ClientUiConfig.hudBgOpacity();
        boolean shadow = UiDraw.hudTextShadow();
        int timerCol = timerAccent(mp.pressureActive());
        boolean urgent = (totalSeconds > 0 && seconds <= 10) || mp.pressureActive();

        int cardBg = ClientUiConfig.hudShowBackground()
                ? UiAnim.scaleAlpha(UiTheme.bgWindow(), bgAlpha)
                : UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.80f * alpha);
        int cardBorder = urgent ? UiAnim.scaleAlpha(UiTheme.danger(), 0.88f * alpha)
                : UiAnim.scaleAlpha(UiTheme.borderOuter(), alpha);
        UiDraw.cutPanel(g, x, y, totalW, h, cardBg, cardBorder);
        g.fill(x + 3, y + 1, x + totalW - 3, y + 2, UiAnim.scaleAlpha(UiTheme.highlightTop(), alpha * 0.7f));

        // Right recessed timer section (single inline row + bottom hairline)
        int sepX = x + totalW - timerW;
        int divCol = urgent ? UiAnim.scaleAlpha(UiTheme.danger(), 0.55f * alpha)
                : UiAnim.scaleAlpha(UiTheme.borderSubtle(), alpha);
        int recessBg = UiAnim.scaleAlpha(UiTheme.bgInput(), ClientUiConfig.hudShowBackground() ? bgAlpha : 0.75f * alpha);
        g.fill(sepX + 1, y + 1, x + totalW - 2, y + 2, recessBg);
        g.fill(sepX + 1, y + 2, x + totalW - 1, y + h - 2, recessBg);
        g.fill(sepX + 1, y + h - 2, x + totalW - 2, y + h - 1, recessBg);
        g.verticalLine(sepX, y + 2, y + h - 3, divCol);

        int timeCol = urgent ? UiTheme.danger()
                : (totalSeconds > 0 && seconds <= 30) ? UiTheme.warning() : UiTheme.textPrimary();
        int inlineW = evRowW + font.width(timeStr) + font.width(slowStr);
        int tx = sepX + (timerW - inlineW) / 2;
        int textY = y + 7;
        if (evCount > 0) {
            tx = drawEventIconsOnly(g, tx, y + 7, alpha) + 5;
        }
        g.text(font, timeStr, tx, textY, UiAnim.scaleAlpha(timeCol, alpha), shadow);
        if (showSlow) {
            g.text(font, slowStr, tx + font.width(timeStr), textY, UiAnim.scaleAlpha(GOLD, alpha), shadow);
        }
        drawTimerBar(g, sepX + 5, y + h - 3, timerW - 10, timerCol, alpha);

        // Left summary section: compact 14px head + inline round/score + bottom 2px round segments
        int headX = x + 6;
        int headY = y + (h - headSize) / 2;
        drawAvatarStack(g, headIds, headX, headY, headSize, alpha);

        int infoX = headX + stackW + 6;
        int infoRight = sepX - 7;
        int infoW = Math.max(40, infoRight - infoX);

        int scoreW = font.width(totalTxt);
        int scoreX = infoRight - scoreW;
        UiDraw.icon(g, UiTheme.ICON.TROPHY, scoreX - 12, y + 6, 9, UiAnim.scaleAlpha(UiTheme.accent(), alpha));
        g.text(font, totalTxt, scoreX, textY, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha), shadow);

        if (isStreak) {
            UiDraw.icon(g, UiTheme.ICON.FLAG, infoX, y + 6, 9, UiAnim.scaleAlpha(UiTheme.accent(), alpha));
            g.text(font, leftMetric, infoX + 12, textY, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha), shadow);
        } else {
            g.text(font, leftMetric, infoX, textY, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha), shadow);

            int totalRounds = SoloRoundScreen.activeRoundCount();
            var results = SoloRoundScreen.roundResults();
            int gap = totalRounds > 7 ? 1 : 2;
            int pipW = Math.max(3, (infoW - Math.max(0, totalRounds - 1) * gap) / Math.max(1, totalRounds));
            int pipStep = pipW + gap;
            int pipY = y + h - 3;
            for (int i = 0; i < totalRounds; i++) {
                int px0 = infoX + i * pipStep;
                int px1 = (i == totalRounds - 1) ? infoRight : Math.min(infoRight, px0 + pipW);
                if (px1 <= px0) break;
                int pipCol;
                if (i < results.size()) {
                    pipCol = RoundReveal.tierColor(results.get(i).points(), results.get(i).hasGuess());
                } else if (i == results.size()) {
                    pipCol = timerCol;
                } else {
                    pipCol = UiTheme.borderSubtle();
                }
                g.fill(px0, pipY, px1, pipY + 1, UiAnim.scaleAlpha(pipCol, alpha));
            }
        }

        UiDraw.cornerTicks(g, x, y, totalW, h, 4, UiAnim.scaleAlpha(timerCol, 0.80f * alpha));
        return y + h;
    }

    private static List<java.util.UUID> collectStandardDockHeads(MpRoundSync mp) {
        java.util.UUID selfId = UiPlayerHeads.localPlayerId();
        List<java.util.UUID> ids = new ArrayList<>();
        if (selfId != null) ids.add(selfId);
        if (mp.multiplayer() && mp.coop()) {
            for (var entry : MpClientState.players()) {
                if (!entry.inMatch() || (selfId != null && selfId.equals(entry.id()))) continue;
                ids.add(entry.id());
                if (ids.size() >= 3) break;
            }
        }
        return ids;
    }

    /** Draws overlapping cascading skin heads (back-to-front so local player sits crisply in front). */
    private static void drawAvatarStack(GuiGraphicsExtractor g, List<java.util.UUID> ids, int x, int y, int headSize, float alpha) {
        if (ids.isEmpty()) return;
        int backSize = Math.max(10, headSize - 2);
        int step = Math.max(6, headSize - 6);
        for (int i = ids.size() - 1; i >= 1; i--) {
            java.util.UUID id = ids.get(i);
            int hx = x + i * step;
            int hy = y + 1;
            g.fill(hx - 1, hy - 1, hx + backSize + 1, hy + backSize + 1, UiAnim.scaleAlpha(UiTheme.bgWindow(), alpha));
            UiPlayerHeads.drawHead(g, id, hx, hy, backSize, 0, alpha);
        }
        if (ids.size() > 1) {
            g.fill(x - 1, y - 1, x + headSize + 1, y + headSize + 1, UiAnim.scaleAlpha(UiTheme.bgWindow(), alpha));
        }
        UiPlayerHeads.drawHead(g, ids.getFirst(), x, y, headSize, 0, alpha);
    }

    private static int timerAccent(boolean pressureActive) {
        if ((totalSeconds > 0 && seconds <= 10) || pressureActive) return UiTheme.danger();
        if (totalSeconds > 0 && seconds <= 30) return UiTheme.warning();
        return UiTheme.accent();
    }

    private static int activeEventIconCount() {
        return Integer.bitCount(activeRoundEventMask & SoloEvent.ALL_MASK);
    }

    private static int drawEventIconsOnly(GuiGraphicsExtractor g, int x, int y, float alpha) {
        int cur = x;
        int count = 0;
        if (SoloEvent.REAL_TIME.enabledIn(activeRoundEventMask)) {
            if (count++ > 0) cur += 3;
            UiDraw.icon(g, UiTheme.ICON.MOON, cur, y, 8, UiAnim.scaleAlpha(GOLD, alpha));
            cur += 8;
        }
        if (SoloEvent.REAL_WEATHER.enabledIn(activeRoundEventMask)) {
            if (count++ > 0) cur += 3;
            drawCloudIcon(g, cur, y + 1, UiAnim.scaleAlpha(SKY_WEATHER, alpha));
            cur += 8;
        }
        if (SoloEvent.DENSE_FOG.enabledIn(activeRoundEventMask)) {
            if (count++ > 0) cur += 3;
            drawFogIcon(g, cur, y + 1, UiAnim.scaleAlpha(0xFFB8C9DA, alpha));
            cur += 8;
        }
        if (SoloEvent.SHRINKING_ZONE.enabledIn(activeRoundEventMask)) {
            if (count++ > 0) cur += 3;
            drawZoneIcon(g, cur, y, UiAnim.scaleAlpha(0xFFE88A72, alpha));
            cur += 8;
        }
        if (SoloEvent.LOW_GRAVITY.enabledIn(activeRoundEventMask)) {
            if (count++ > 0) cur += 3;
            UiDraw.icon(g, UiTheme.ICON.ARROW_UP, cur, y, 8, UiAnim.scaleAlpha(0xFF9ED6FF, alpha));
            cur += 8;
        }
        if (SoloEvent.ZOMBIE_APOCALYPSE.enabledIn(activeRoundEventMask)) {
            if (count++ > 0) cur += 3;
            drawApocIcon(g, cur, y + 1, UiAnim.scaleAlpha(0xFFE06464, alpha));
            cur += 8;
        }
        return cur;
    }

    /** Crisp 8x6 pixel-art cloud icon for Real Weather. */
    private static void drawCloudIcon(GuiGraphicsExtractor g, int x, int y, int col) {
        g.fill(x + 2, y, x + 5, y + 1, col);
        g.fill(x + 1, y + 1, x + 6, y + 2, col);
        g.fill(x, y + 2, x + 8, y + 5, col);
        g.fill(x + 1, y + 5, x + 7, y + 6, col);
    }

    private static void drawFogIcon(GuiGraphicsExtractor g, int x, int y, int col) {
        g.fill(x + 1, y, x + 7, y + 1, col);
        g.fill(x, y + 2, x + 6, y + 3, col);
        g.fill(x + 2, y + 4, x + 8, y + 5, col);
    }

    private static void drawZoneIcon(GuiGraphicsExtractor g, int x, int y, int col) {
        g.fill(x, y, x + 8, y + 1, col);
        g.fill(x, y + 7, x + 8, y + 8, col);
        g.fill(x, y + 1, x + 1, y + 7, col);
        g.fill(x + 7, y + 1, x + 8, y + 7, col);
        g.fill(x + 3, y + 3, x + 5, y + 5, col);
    }

    private static void drawApocIcon(GuiGraphicsExtractor g, int x, int y, int col) {
        g.fill(x + 1, y, x + 7, y + 1, col);
        g.fill(x, y + 1, x + 8, y + 4, col);
        g.fill(x + 1, y + 2, x + 3, y + 3, 0xFF141820);
        g.fill(x + 5, y + 2, x + 7, y + 3, 0xFF141820);
        g.fill(x + 1, y + 4, x + 7, y + 6, col);
        g.fill(x + 2, y + 5, x + 3, y + 6, 0xFF141820);
        g.fill(x + 5, y + 5, x + 6, y + 6, 0xFF141820);
    }

    private static void drawTimerBar(GuiGraphicsExtractor g, int x, int y, int w, int accent, float alpha) {
        if (w <= 2) return;
        g.fill(x, y, x + w, y + 1, UiAnim.scaleAlpha(UiTheme.borderSubtle(), 0.70f * alpha));
        int fill = totalSeconds == 0 ? w : (w * Math.clamp(seconds, 0, totalSeconds) / Math.max(1, totalSeconds));
        if (fill > 0) {
            g.fill(x, y, x + fill, y + 1, UiAnim.scaleAlpha(accent, alpha));
        }
    }

    static void drawSegmentedHpBar(GuiGraphicsExtractor g, int x, int y, int w, int h, int hp, int trailHp, int maxHp,
                                   int col, boolean alignRight, float alpha) {
        if (w <= 4 || h <= 2) return;
        g.fill(x, y, x + w, y + h, UiAnim.scaleAlpha(UiTheme.borderSubtle(), 0.85f * alpha));
        int ix = x + 1;
        int iy = y + 1;
        int iw = w - 2;
        int ih = Math.max(2, h - 2);
        g.fill(ix, iy, ix + iw, iy + ih, UiAnim.scaleAlpha(UiTheme.bgInput(), alpha));

        int denom = Math.max(1, maxHp);
        int hpFill = Math.clamp(Math.round(iw * (hp / (float) denom)), 0, iw);
        int trailFill = Math.clamp(Math.round(iw * (Math.max(hp, trailHp) / (float) denom)), 0, iw);

        if (trailFill > hpFill) {
            int tx0 = alignRight ? (ix + iw - trailFill) : (ix + hpFill);
            int tx1 = alignRight ? (ix + iw - hpFill) : (ix + trailFill);
            g.fill(tx0, iy, tx1, iy + ih, UiAnim.scaleAlpha(0xFFF07078, alpha));
            if (ih >= 3) {
                g.fill(tx0, iy, tx1, iy + 1, UiAnim.scaleAlpha(0xFFFFB4BA, alpha));
            }
        }
        if (hpFill > 0) {
            int fx0 = alignRight ? (ix + iw - hpFill) : ix;
            int fx1 = alignRight ? (ix + iw) : (ix + hpFill);
            g.fill(fx0, iy, fx1, iy + ih, UiAnim.scaleAlpha(col, alpha));
            if (ih >= 3) {
                g.fill(fx0, iy, fx1, iy + 1, UiAnim.scaleAlpha(UiColors.mix(col, 0xFFFFFFFF, 0.28f), alpha));
                g.fill(fx0, iy + ih - 1, fx1, iy + ih, UiAnim.scaleAlpha(UiColors.mix(col, 0xFF000000, 0.22f), alpha));
            }
        }

        int segs = Math.clamp(maxHp / 1000, 4, 10);
        int divCol = UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.90f * alpha);
        for (int s = 1; s < segs; s++) {
            int dx = alignRight ? (ix + iw - iw * s / segs) : (ix + iw * s / segs);
            if (dx > ix && dx < ix + iw - 1) {
                g.fill(dx, iy, dx + 1, iy + ih, divCol);
            }
        }
    }

    private static void renderLobbyDockPill(GuiGraphicsExtractor g, Font font, String lang, int py, boolean lookingAtTable) {
        boolean isGuest = MpClientState.isJoinedPartyGuest();
        MatchConfig cfg = isGuest ? MpClientState.roster().inviteConfig() : SoloLobbyConfig.currentUnifiedConfig();

        String modeKey = switch (cfg.mode()) {
            case CLASSIC -> "earthgps.solo.mode.classic";
            case COUNTRY_STREAK -> "earthgps.solo.mp.mode_streak_short";
            case DUELS -> "earthgps.solo.mode.duels";
            case BULLSEYE -> "earthgps.solo.mode.bullseye";
            case LANDMARKS -> "earthgps.solo.mode.landmarks";
            case LANDMARK_STREAK -> "earthgps.solo.mp.mode_landmark_streak_short";
        };
        String modeStr = Component.translatable(modeKey).getString();
        String poolStr = Component.translatable("earthgps.solo.pool." + cfg.pool().name().toLowerCase(Locale.ROOT)).getString();
        String configStr = modeStr + " · " + poolStr;

        String statusStr = "";
        int statusCol = GOLD;
        if (!SoloRoundScreen.isArnisAvailable()) {
            statusStr = Component.translatable("earthgps.solo.lobby_hud.no_arnis").getString();
            statusCol = UiTheme.warning();
        } else if (MpClientState.isInActiveParty()) {
            statusStr = Component.translatable("earthgps.solo.lobby_hud.party", Math.max(1, MpClientState.squadSize())).getString();
            statusCol = UiTheme.accent();
        } else {
            PlayerProfile profile = ClientPlayerProfile.get();
            PlayerProfile.ModeStats stats = profile != null ? profile.modes.get(cfg.mode().name()) : null;
            if (stats != null) {
                if (cfg.mode().isStreakMode() && stats.bestStreak > 0) {
                    statusStr = "\u2605 " + stats.bestStreak;
                } else if (!cfg.mode().isStreakMode() && cfg.mode() != GameMode.DUELS && stats.bestMatchScore > 0) {
                    statusStr = "\u2605 " + SoloResultsView.format(stats.bestMatchScore, lang);
                }
            }
        }

        String keyStr = lookingAtTable
                ? Component.translatable("earthgps.solo.lobby_hud.rmb").getString()
                : ClientKeybinds.openHubKeyLabel().getString();
        String menuStr = Component.translatable("earthgps.solo.lobby_hud.menu").getString();

        int sepW = font.width(" · ");
        int cfgW = font.width(configStr);
        int statusW = statusStr.isEmpty() ? 0 : (sepW + font.width(statusStr));
        int keyW = Math.max(15, font.width(keyStr) + 12);
        int menuW = font.width(menuStr);

        int pw = 8 + 12 + 5 + cfgW + statusW + 8 + keyW + 5 + menuW + 8;
        int ph = 22;
        int px = (g.guiWidth() - pw) / 2;
        int accent = !SoloRoundScreen.isArnisAvailable() ? UiTheme.warning() : UiTheme.accent();

        UiDraw.hudPill(g, px, py, pw, ph, accent, 1.0f, -1.0f);
        UiDraw.icon(g, UiTheme.ICON.GLOBE, px + 8, py + 5, 12, accent);

        int cx = px + 25;
        g.text(font, configStr, cx, py + 7, UiTheme.textPrimary(), false);
        cx += cfgW;
        if (!statusStr.isEmpty()) {
            g.text(font, " · ", cx, py + 7, UiTheme.textDim(), false);
            cx += sepW;
            g.text(font, statusStr, cx, py + 7, statusCol, false);
            cx += font.width(statusStr);
        }
        cx += 8;
        cx += UiDraw.keycap(g, font, keyStr, cx, py + 4, 1.0f, lookingAtTable || !SoloRoundScreen.isArnisAvailable()) + 5;
        g.text(font, menuStr, cx, py + 7, lookingAtTable ? UiTheme.textPrimary() : UiTheme.textMuted(), false);
    }

    private static void renderChooseWorldModePill(GuiGraphicsExtractor g, Font font, int py, boolean lookingAtTable) {
        String title = "EarthGPS";
        String key = lookingAtTable
                ? Component.translatable("earthgps.solo.lobby_hud.rmb").getString()
                : ClientKeybinds.openHubKeyLabel().getString();
        String act = Component.translatable("earthgps.world_mode.hud_choose").getString();
        int keyW = Math.max(15, font.width(key) + 12);
        int pw = 8 + 12 + 5 + font.width(title) + 8 + keyW + 5 + font.width(act) + 8;
        int ph = 22;
        int px = (g.guiWidth() - pw) / 2;
        UiDraw.hudPill(g, px, py, pw, ph, UiTheme.accent(), 1.0f, -1.0f);
        UiDraw.icon(g, UiTheme.ICON.GLOBE, px + 8, py + 5, 12, UiTheme.accent());
        int cx = px + 25;
        g.text(font, title, cx, py + 7, UiTheme.textPrimary(), false);
        cx += font.width(title) + 8;
        cx += UiDraw.keycap(g, font, key, cx, py + 4, 1.0f, true) + 5;
        g.text(font, act, cx, py + 7, UiTheme.textMuted(), false);
    }

    private static void renderLobbyGeneratingPill(GuiGraphicsExtractor g, Font font, int py) {
        int pct = SoloResultsView.liveActivePercent();
        String txt = pct >= 0
                ? Component.translatable("earthgps.solo.mp.waiting_gen_pct", pct).getString()
                : Component.translatable("earthgps.solo.mp.waiting_gen").getString();
        String key = ClientKeybinds.openHubKeyLabel().getString();
        int keyW = Math.max(15, font.width(key) + 12);
        int pw = 8 + 12 + 5 + font.width(txt) + 7 + keyW + 7;
        int ph = 22;
        int px = (g.guiWidth() - pw) / 2;
        UiDraw.hudPill(g, px, py, pw, ph, UiTheme.accent(), 1.0f, pct >= 0 ? (pct / 100.0f) : -2.0f);
        UiDraw.icon(g, UiTheme.ICON.REFRESH, px + 8, py + 5, 12, UiTheme.accent());
        g.text(font, txt, px + 25, py + 7, UiTheme.textPrimary(), false);
        UiDraw.keycap(g, font, key, px + pw - 7 - keyW, py + 4, 1.0f, false);
    }

    private static void renderIncomingInvitePill(GuiGraphicsExtractor g, Font font, int py) {
        String initName = MpClientState.roster().initiatorName();
        String key = ClientKeybinds.openHubKeyLabel().getString();
        String label = Component.translatable("earthgps.solo.mp.hud_invite_pill", initName).getString();
        int keyW = Math.max(15, font.width(key) + 12);
        int pw = 8 + 12 + 5 + font.width(label) + 7 + keyW + 7;
        int ph = 22;
        int px = (g.guiWidth() - pw) / 2;
        UiDraw.hudPill(g, px, py, pw, ph, UiTheme.accent(), 1.0f, -1.0f);
        UiDraw.icon(g, UiTheme.ICON.STAR, px + 8, py + 5, 12, UiTheme.accent());
        g.text(font, label, px + 25, py + 7, UiTheme.textPrimary(), false);
        UiDraw.keycap(g, font, key, px + pw - 7 - keyW, py + 4, 1.0f, true);
    }

    private static void renderMpTransitionOverlay(GuiGraphicsExtractor g, Font font, MpRoundSync mp, long now) {
        int sw = g.guiWidth();
        int sh = g.guiHeight();
        int cx = sw / 2;
        int cy = sh / 2;

        Component roundComp = Component.translatable("earthgps.solo.mp.countdown_round", Math.max(1, mp.nextRoundNumber()));
        String multTag = (mp.duel() != null && mp.duel().active() && mp.duel().multiplier() > 1.01)
                ? (" · " + DuelRules.formatMultiplier(mp.duel().multiplier())) : "";
        String headTxt = roundComp.getString() + multTag;
        int hw = font.width(headTxt) + 30;
        int hx = cx - hw / 2;
        int hy = 14;
        int headAccent = (mp.duel() != null && mp.duel().active() && mp.duel().multiplier() > 1.01) ? GOLD : UiTheme.accent();
        UiDraw.hudPill(g, hx, hy, hw, 22, headAccent, 1.0f, -1.0f);
        UiDraw.icon(g, UiTheme.ICON.GLOBE, hx + 8, hy + 5, 12, headAccent);
        g.text(font, headTxt, hx + 24, hy + 7, UiTheme.textPrimary(), false);

        if (mp.interStage() == MpPayloads.STAGE_COUNTDOWN) {
            int sec = Math.max(1, mp.stageSecondsLeft());
            double sinceTick = MpClientState.countdownDigitNs() > 0L
                    ? Math.max(0.0, (now - MpClientState.countdownDigitNs()) / 1_000_000_000.0) : 1.0;
            double frac = Math.clamp(sinceTick, 0.0, 1.0);
            int numCy = cy;
            int pulseCol = sec <= 2 ? GOLD : UiTheme.accent();

            if (frac < 0.85) {
                RoundReveal.drawRadarRing(g, cx, numCy, frac / 0.85, pulseCol, 16.0, 62.0);
            }
            if (frac > 0.14 && frac < 0.95) {
                RoundReveal.drawRadarRing(g, cx, numCy, (frac - 0.14) / 0.81, UiTheme.textPrimary(), 14.0, 48.0);
            }

            float pop = (float) Math.exp(-sinceTick * 7.5);
            float scale = 3.4f + 1.2f * pop;
            String num = Integer.toString(sec);
            int numCol = sec == 1 ? GOLD : (sec == 2 ? UiColors.mix(GOLD, UiTheme.textPrimary(), 0.4f) : UiTheme.textPrimary());

            float glyphW = Math.max(1, font.width(num) - 1);
            float glyphH = 7.0f;
            g.pose().pushMatrix();
            g.pose().translate(cx - (glyphW * scale) * 0.5f, numCy - (glyphH * scale) * 0.5f);
            g.pose().scale(scale, scale);
            int outline = 0xCC090B10;
            g.text(font, num, -1, 0, outline, false);
            g.text(font, num, 1, 0, outline, false);
            g.text(font, num, 0, -1, outline, false);
            g.text(font, num, 0, 1, outline, false);
            g.text(font, num, 0, 0, numCol, false);
            g.pose().popMatrix();
        } else {
            int pct = SoloResultsView.liveActivePercent();
            Component waitComp = pct >= 0
                    ? Component.translatable("earthgps.solo.mp.waiting_gen_pct", pct)
                    : Component.translatable("earthgps.solo.mp.waiting_gen");
            int cardW = Math.max(150, font.width(waitComp) + 34);
            int cardH = 24;
            int cardX = cx - cardW / 2;
            int cardY = cy + 2;
            UiDraw.hudPill(g, cardX, cardY, cardW, cardH, UiTheme.accent(), 1.0f,
                    pct >= 0 ? (pct / 100.0f) : -2.0f);
            UiDraw.icon(g, UiTheme.ICON.REFRESH, cardX + 8, cardY + 6, 12, UiTheme.accent());
            g.text(font, waitComp, cardX + 24, cardY + 8, UiTheme.textPrimary(), false);
        }
    }

    private static int renderMpWaitingPill(GuiGraphicsExtractor g, Font font, int locked, int total, int py) {
        Component txt = Component.translatable("earthgps.solo.mp.hud_locked_inspect", locked, total);
        int pw = font.width(txt) + 30;
        int ph = 20;
        int px = (g.guiWidth() - pw) / 2;
        UiDraw.hudPill(g, px, py, pw, ph, UiTheme.success(), 1.0f, -1.0f);
        UiDraw.icon(g, UiTheme.ICON.CHECK, px + 8, py + 4, 12, UiTheme.success());
        g.text(font, txt, px + 23, py + 6, UiTheme.textPrimary(), false);
        return ph;
    }

    private static void renderInspectPill(GuiGraphicsExtractor g, Font font, int py) {
        String openKey = ClientKeybinds.openHubKeyLabel().getString();
        String resultsLbl = Component.translatable("earthgps.solo.inspect_hud_hint").getString();

        String statusLbl = "";
        int statusCol = UiTheme.textMuted();
        String actionKey = null;
        float progress = -1.0f;
        int accent = UiTheme.accent();
        SoloRoundPayloads.Preparation prep = SoloRoundScreen.activePreparation();

        if (SoloRoundScreen.hasNextRoundPending()) {
            if (prep == SoloRoundPayloads.Preparation.READY) {
                accent = UiTheme.success();
                statusCol = UiTheme.success();
                statusLbl = Component.translatable("earthgps.solo.inspect_prep_ready").getString();
                actionKey = "Enter";
            } else if (prep == SoloRoundPayloads.Preparation.FAILED) {
                accent = UiTheme.danger();
                statusCol = UiTheme.danger();
                statusLbl = Component.translatable("earthgps.solo.inspect_prep_failed").getString();
            } else {
                int pct = SoloResultsView.liveActivePercent();
                progress = pct >= 0 ? (pct / 100.0f) : -2.0f;
                statusCol = UiTheme.textMuted();
                statusLbl = pct >= 0
                        ? Component.translatable("earthgps.solo.inspect_prep_pct", pct).getString()
                        : Component.translatable("earthgps.solo.inspect_prep_wait").getString();
            }
        }

        int openKeyW = Math.max(15, font.width(openKey) + 12);
        int resW = font.width(resultsLbl);
        int sepW = statusLbl.isEmpty() ? 0 : font.width(" · ");
        int statusW = font.width(statusLbl);
        int actKeyW = actionKey != null ? (5 + Math.max(15, font.width(actionKey) + 12)) : 0;

        int pw = 8 + openKeyW + 5 + resW + sepW + statusW + actKeyW + 8;
        int ph = 22;
        int px = (g.guiWidth() - pw) / 2;

        UiDraw.hudPill(g, px, py, pw, ph, accent, 1.0f, progress);

        int cx = px + 8;
        cx += UiDraw.keycap(g, font, openKey, cx, py + 4, 1.0f, false) + 5;
        g.text(font, resultsLbl, cx, py + 7, UiTheme.textPrimary(), false);
        cx += resW;
        if (!statusLbl.isEmpty()) {
            g.text(font, " · ", cx, py + 7, UiTheme.textDim(), false);
            cx += sepW;
            g.text(font, statusLbl, cx, py + 7, statusCol, false);
            cx += statusW;
        }
        if (actionKey != null) {
            UiDraw.keycap(g, font, actionKey, cx + 5, py + 4, 1.0f, true);
        }
    }

    private static int renderExpandProgressPill(GuiGraphicsExtractor g, Font font, int py) {
        SoloRoundPayloads.ExpandDir dir = SoloRoundScreen.activeExpandDir();
        String dirName = Component.translatable("earthgps.solo.expand.dir." + dir.id()).getString();
        int pct = SoloResultsView.liveActivePercent();
        String txt = pct >= 0
                ? Component.translatable("earthgps.solo.expand.hud_pct", dirName, pct).getString()
                : Component.translatable("earthgps.solo.expand.hud_wait", dirName).getString();

        int pw = font.width(txt) + 32;
        int ph = 22;
        int px = (g.guiWidth() - pw) / 2;
        UiDraw.hudPill(g, px, py, pw, ph, GOLD, 1.0f, pct >= 0 ? (pct / 100.0f) : -2.0f);
        UiDraw.icon(g, UiTheme.ICON.MAP, px + 8, py + 5, 12, GOLD);
        g.text(font, txt, px + 24, py + 7, UiTheme.textPrimary(), false);
        return ph;
    }

    private static int renderExpandReadyPill(GuiGraphicsExtractor g, Font font, int py) {
        Component txt = Component.translatable("earthgps.solo.expand.hud_ready");
        int pw = font.width(txt) + 32;
        int ph = 20;
        int px = (g.guiWidth() - pw) / 2;
        UiDraw.hudPill(g, px, py, pw, ph, UiTheme.success(), 1.0f, -1.0f);
        UiDraw.icon(g, UiTheme.ICON.CHECK, px + 8, py + 4, 12, UiTheme.success());
        g.text(font, txt, px + 24, py + 6, UiTheme.textPrimary(), false);
        return ph;
    }

    private static void renderRoundTransition(GuiGraphicsExtractor g, Font font, long now, int dockBottom) {
        double elapsedMs = (now - transitionStartNs) / 1_000_000.0;
        double totalMs = transitionEventMask != 0 ? 2200.0 : 1700.0;
        if (elapsedMs >= totalMs) {
            transitionStartNs = 0L;
            return;
        }

        if (elapsedMs < 380.0) {
            float flash = (float) Math.pow(1.0 - elapsedMs / 380.0, 2.0);
            int accentFlash = UiTheme.accent();
            g.fill(0, 0, g.guiWidth(), g.guiHeight(), UiAnim.scaleAlpha(accentFlash, 0.18f * flash));
            int borderThick = Math.max(3, (int) Math.round(12.0 * flash));
            int edgeCol = UiAnim.scaleAlpha(accentFlash, 0.42f * flash);
            g.fill(0, 0, g.guiWidth(), borderThick, edgeCol);
            g.fill(0, g.guiHeight() - borderThick, g.guiWidth(), g.guiHeight(), edgeCol);
            g.fill(0, borderThick, borderThick, g.guiHeight() - borderThick, edgeCol);
            g.fill(g.guiWidth() - borderThick, borderThick, g.guiWidth(), g.guiHeight() - borderThick, edgeCol);
        }

        float badgeAlpha;
        if (elapsedMs < 200.0) badgeAlpha = (float) (elapsedMs / 200.0);
        else if (elapsedMs > totalMs - 400.0) badgeAlpha = (float) Math.max(0.0, 1.0 - (elapsedMs - (totalMs - 400.0)) / 400.0);
        else badgeAlpha = 1.0f;

        if (badgeAlpha <= 0.02f) return;
        String roundStr = (transitionDuel
                ? Component.translatable("earthgps.solo.mp.countdown_round", transitionRound)
                : transitionStreak
                ? Component.translatable("earthgps.solo.banner.streak_round", transitionRound)
                : Component.translatable("earthgps.solo.banner.round", transitionRound, transitionTotalRounds)).getString();

        String evStr = "";
        if (transitionEventMask != 0) {
            List<String> names = new ArrayList<>();
            for (SoloEvent ev : SoloEvent.values()) {
                if (ev.enabledIn(transitionEventMask)) {
                    names.add(Component.translatable("earthgps.solo.event." + ev.id()).getString());
                }
            }
            if (!names.isEmpty()) {
                evStr = String.join(" · ", names);
            }
        }

        int roundW = font.width(roundStr);
        int sepW = evStr.isEmpty() ? 0 : font.width(" · ");
        int evW = font.width(evStr);
        int pw = 8 + 12 + 5 + roundW + sepW + evW + 9;
        int ph = 22;
        int px = (g.guiWidth() - pw) / 2;
        int py = dockBottom + 6;
        int pillAccent = evStr.isEmpty() ? UiTheme.accent() : GOLD;

        UiDraw.hudPill(g, px, py, pw, ph, pillAccent, badgeAlpha, -1.0f);
        UiDraw.icon(g, transitionStreak ? UiTheme.ICON.FLAG : UiTheme.ICON.GLOBE,
                px + 8, py + 5, 12, UiAnim.scaleAlpha(UiTheme.accent(), badgeAlpha));
        int tx = px + 25;
        g.text(font, roundStr, tx, py + 7, UiAnim.scaleAlpha(UiTheme.textPrimary(), badgeAlpha), false);
        if (!evStr.isEmpty()) {
            tx += roundW;
            g.text(font, " · ", tx, py + 7, UiAnim.scaleAlpha(UiTheme.textDim(), badgeAlpha), false);
            g.text(font, evStr, tx + sepW, py + 7, UiAnim.scaleAlpha(GOLD, badgeAlpha), false);
        }
    }
}
