package com.earthgps.client.ui;

import com.earthgps.client.MpClientState;
import com.earthgps.net.MpPayloads.DuelState;
import com.earthgps.net.MpPayloads.MpRoundSync;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.State;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Dramatic match-end Victory / Defeat / Co-op celebration splash overlay over the Summary screen.
 * Plays confetti or embers + animated crest with winner avatar for ~2.5s; clicking anywhere skips immediately.
 */
final class SoloCelebrationOverlay {
    private static final int GOLD = 0xFFF4CC77;
    private static final int EMERALD = 0xFF70C98B;
    private static final int CRIMSON = 0xFFF07078;
    private static final double DURATION_MS = 2500.0;

    private enum Kind { NONE, VICTORY, DEFEAT, COOP }

    private record Particle(float ox, float oy, float vx, float vy, int size, int color, float delayMs) {}

    private final Kind kind;
    private final Component title;
    private final Component subtitle;
    private final UUID winnerId;
    private final List<UUID> otherIds;
    private final boolean showCrown;
    private final int accent;
    private final List<Particle> particles = new ArrayList<>();
    private boolean dismissed;
    private boolean soundPlayed;

    SoloCelebrationOverlay(State state, String lang) {
        MpRoundSync mp = MpClientState.roundSync();
        boolean isDuel = state.config().mode() == GameMode.DUELS && mp.duel() != null && mp.duel().active();
        UUID selfId = UiPlayerHeads.localPlayerId();

        if (isDuel) {
            DuelState d = mp.duel();
            boolean won = d.winningTeam() != 0 && d.winningTeam() == d.selfTeam();
            this.kind = won ? Kind.VICTORY : Kind.DEFEAT;
            this.accent = won ? EMERALD : CRIMSON;
            this.title = Component.translatable(won ? "earthgps.solo.mp.victory_hero" : "earthgps.solo.mp.defeat_hero");
            String hpSub = SoloResultsView.format(d.hpA(), lang) + " — " + SoloResultsView.format(d.hpB(), lang) + " HP";
            if (!won) {
                String winnerName = d.winningTeam() == 1 ? d.labelA() : d.labelB();
                this.subtitle = winnerName.isBlank()
                        ? Component.literal(hpSub)
                        : Component.translatable("earthgps.solo.mp.winner_sub", winnerName, hpSub);
            } else {
                this.subtitle = Component.literal(hpSub);
            }
            UUID winHead = d.winningTeam() == 1 ? d.primaryIdA() : d.primaryIdB();
            UUID loseHead = d.winningTeam() == 1 ? d.primaryIdB() : d.primaryIdA();
            this.winnerId = winHead != null ? winHead : selfId;
            this.otherIds = (loseHead != null && !loseHead.equals(this.winnerId)) ? List.of(loseHead) : List.of();
            this.showCrown = true;
        } else if (mp.multiplayer() && mp.coop()) {
            this.kind = Kind.COOP;
            this.accent = GOLD;
            this.title = Component.translatable("earthgps.solo.mp.coop_hero");
            this.subtitle = Component.literal(SoloResultsView.format(state.total(), lang));
            this.winnerId = selfId;
            List<UUID> team = new ArrayList<>();
            for (var st : mp.standings()) {
                if (selfId != null && selfId.equals(st.id())) continue;
                team.add(st.id());
                if (team.size() >= 2) break;
            }
            this.otherIds = List.copyOf(team);
            this.showCrown = false;
        } else if (mp.multiplayer() && !mp.standings().isEmpty()) {
            var top = mp.standings().getFirst();
            int place = 1;
            for (int i = 0; i < mp.standings().size(); i++) {
                if (selfId != null && selfId.equals(mp.standings().get(i).id())) {
                    place = i + 1;
                    break;
                }
            }
            boolean won = (place == 1);
            this.kind = won ? Kind.VICTORY : Kind.DEFEAT;
            this.accent = won ? GOLD : CRIMSON;
            this.title = Component.translatable(won ? "earthgps.solo.mp.victory_hero" : "earthgps.solo.mp.defeat_hero");
            String pts = SoloResultsView.format(state.total(), lang);
            if (won) {
                this.subtitle = Component.translatable("earthgps.solo.mp.ffa_place", place, pts);
            } else {
                String winName = top.name().isBlank()
                        ? Component.translatable("earthgps.solo.player_fallback").getString()
                        : top.name();
                this.subtitle = Component.translatable("earthgps.solo.mp.ffa_defeat_sub", winName, place, pts);
            }
            this.winnerId = top.id();
            List<UUID> runners = new ArrayList<>();
            for (int i = 1; i < mp.standings().size() && runners.size() < 2; i++) {
                UUID rid = mp.standings().get(i).id();
                if (rid != null && !rid.equals(this.winnerId)) runners.add(rid);
            }
            this.otherIds = List.copyOf(runners);
            this.showCrown = true;
        } else if (state.newRecord()) {
            this.kind = Kind.VICTORY;
            this.accent = GOLD;
            this.title = Component.translatable("earthgps.solo.new_record");
            this.subtitle = Component.literal(SoloResultsView.format(state.total(), lang));
            this.winnerId = selfId;
            this.otherIds = List.of();
            this.showCrown = true;
        } else {
            this.kind = Kind.NONE;
            this.accent = GOLD;
            this.title = Component.empty();
            this.subtitle = Component.empty();
            this.winnerId = null;
            this.otherIds = List.of();
            this.showCrown = false;
            this.dismissed = true;
            return;
        }

        Random rng = new Random(System.nanoTime());
        if (kind == Kind.VICTORY || kind == Kind.COOP) {
            int[] palette = {GOLD, EMERALD, 0xFFA78BFA, 0xFF38BDF8, 0xFFF472B6};
            for (int i = 0; i < 42; i++) {
                double ang = (rng.nextDouble() * Math.PI * 1.4) - Math.PI * 1.2;
                float spd = 75f + rng.nextFloat() * 145f;
                particles.add(new Particle(
                        (rng.nextFloat() - 0.5f) * 36f,
                        (rng.nextFloat() - 0.5f) * 14f,
                        (float) Math.cos(ang) * spd,
                        (float) Math.sin(ang) * spd - 30f,
                        rng.nextBoolean() ? 3 : 2,
                        palette[i % palette.length],
                        rng.nextFloat() * 240f));
            }
        } else if (kind == Kind.DEFEAT) {
            int[] palette = {CRIMSON, 0xFFB91C1C, 0xFF991B1B, 0xFFFB7185};
            for (int i = 0; i < 26; i++) {
                particles.add(new Particle(
                        (rng.nextFloat() - 0.5f) * 240f,
                        -65f - rng.nextFloat() * 40f,
                        (rng.nextFloat() - 0.5f) * 22f,
                        42f + rng.nextFloat() * 55f,
                        rng.nextBoolean() ? 3 : 2,
                        palette[i % palette.length],
                        rng.nextFloat() * 320f));
            }
        }
    }

    boolean isActive(double elapsedMs) {
        return !dismissed && kind != Kind.NONE && elapsedMs < DURATION_MS;
    }

    void dismiss() {
        dismissed = true;
    }

    void render(GuiGraphicsExtractor g, Font font, int panelLeft, int panelTop, int panelW, int panelH, double elapsedMs) {
        if (!isActive(elapsedMs)) return;

        if (!soundPlayed) {
            soundPlayed = true;
            if (kind == Kind.VICTORY || kind == Kind.COOP) {
                Minecraft.getInstance().getSoundManager().play(
                        SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.05f, 0.50f));
            } else {
                Minecraft.getInstance().getSoundManager().play(
                        SimpleSoundInstance.forUI(SoundEvents.BEACON_DEACTIVATE, 0.80f, 0.45f));
            }
        }

        float fadeIn = (float) Math.clamp(elapsedMs / 240.0, 0.0, 1.0);
        float fadeOut = elapsedMs > (DURATION_MS - 520.0)
                ? (float) Math.clamp((DURATION_MS - elapsedMs) / 520.0, 0.0, 1.0) : 1.0f;
        float alpha = fadeIn * fadeOut;
        if (alpha <= 0.02f) return;

        int cx = panelLeft + panelW / 2;
        int cy = panelTop + panelH / 2;

        // Soft dramatic panel backdrop + colored edge aura
        g.fill(panelLeft + 1, panelTop + 1, panelLeft + panelW - 1, panelTop + panelH - 1,
                UiAnim.scaleAlpha(0xA6080A0E, alpha));
        int glowBorder = UiAnim.scaleAlpha(accent, 0.42f * alpha);
        g.fill(panelLeft + 1, panelTop + 1, panelLeft + panelW - 1, panelTop + 4, glowBorder);
        g.fill(panelLeft + 1, panelTop + panelH - 4, panelLeft + panelW - 1, panelTop + panelH - 1, glowBorder);

        // Expanding celebratory radar rings
        double ringT = Math.clamp(elapsedMs / 950.0, 0.0, 1.0);
        if (ringT < 1.0) {
            RoundReveal.drawRadarRing(g, cx, cy - 8, ringT, accent, 22.0, 118.0);
        }
        if (elapsedMs > 180.0 && elapsedMs < 1150.0) {
            RoundReveal.drawRadarRing(g, cx, cy - 8, (elapsedMs - 180.0) / 970.0, GOLD, 18.0, 96.0);
        }

        // Animated 2D confetti / embers
        for (Particle p : particles) {
            double pt = (elapsedMs - p.delayMs) / 1000.0;
            if (pt <= 0.0) continue;
            float gravity = kind == Kind.DEFEAT ? 32f : 165f;
            int px = Math.round(cx + p.ox + p.vx * (float) pt);
            int py = Math.round(cy + p.oy + p.vy * (float) pt + 0.5f * gravity * (float) (pt * pt));
            if (px < panelLeft + 4 || px > panelLeft + panelW - 6 || py < panelTop + 4 || py > panelTop + panelH - 6) continue;
            float pAlpha = (float) Math.clamp(1.0 - pt / 2.2, 0.0, 1.0) * alpha;
            g.fill(px, py, px + p.size, py + p.size, UiAnim.scaleAlpha(p.color, pAlpha));
        }

        // Spring-popping podium avatar crest (winner larger in center with golden crown; runners-up smaller beside)
        double popT = Math.clamp(elapsedMs / 360.0, 0.0, 1.0);
        float spring = 1.0f + 0.32f * (float) Math.exp(-elapsedMs / 160.0) * (float) Math.cos(elapsedMs / 70.0);
        if (winnerId != null) {
            int winSize = 26;
            int subSize = 18;
            int winX = cx - winSize / 2;
            int winY = cy - 46;
            int subY = winY + (winSize - subSize);

            // Runner-up(s) flanking left/right without crown
            if (!otherIds.isEmpty()) {
                int rx = winX + winSize + 7;
                g.fill(rx - 1, subY - 1, rx + subSize + 1, subY + subSize + 1, UiAnim.scaleAlpha(0xFF141820, 0.90f * alpha));
                UiPlayerHeads.drawHead(g, otherIds.get(0), rx, subY, subSize, 0, 0.85f * alpha);
            }
            if (otherIds.size() >= 2) {
                int lx = winX - 7 - subSize;
                g.fill(lx - 1, subY - 1, lx + subSize + 1, subY + subSize + 1, UiAnim.scaleAlpha(0xFF141820, 0.90f * alpha));
                UiPlayerHeads.drawHead(g, otherIds.get(1), lx, subY, subSize, 0, 0.85f * alpha);
            }

            // Winner head with golden border + stylized pixel-art crown
            int frameCol = showCrown ? GOLD : UiTheme.accent();
            g.fill(winX - 2, winY - 2, winX + winSize + 2, winY + winSize + 2, UiAnim.scaleAlpha(0xFF0E1118, 0.92f * alpha));
            g.fill(winX - 1, winY - 1, winX + winSize + 1, winY + winSize + 1, UiAnim.scaleAlpha(frameCol, 0.88f * alpha));
            UiPlayerHeads.drawHead(g, winnerId, winX, winY, winSize, 0, alpha);
            if (showCrown) {
                drawPixelCrown(g, cx - 8, winY - 11, alpha);
            }
        }

        // Bold outlined result title
        String titleStr = title.getString().toUpperCase(java.util.Locale.ROOT);
        float titleScale = 2.45f * Math.max(0.85f, spring);
        int titleY = cy + 2;
        g.pose().pushMatrix();
        g.pose().translate(cx, titleY);
        g.pose().scale(titleScale, titleScale);
        int tw = font.width(titleStr);
        int tx = -tw / 2;
        int ty = -font.lineHeight / 2;
        int outline = UiAnim.scaleAlpha(0xDD090B10, alpha);
        g.text(font, titleStr, tx - 1, ty, outline, false);
        g.text(font, titleStr, tx + 1, ty, outline, false);
        g.text(font, titleStr, tx, ty - 1, outline, false);
        g.text(font, titleStr, tx, ty + 1, outline, false);
        g.text(font, titleStr, tx, ty, UiAnim.scaleAlpha(accent, alpha), false);
        g.pose().popMatrix();

        // Subtitle pill
        if (!subtitle.getString().isBlank() && popT > 0.25) {
            int subW = font.width(subtitle) + 18;
            UiDraw.cutPanel(g, cx - subW / 2, cy + 20, subW, 16,
                    UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.88f * alpha),
                    UiAnim.scaleAlpha(accent, 0.70f * alpha));
            g.text(font, subtitle, cx - font.width(subtitle) / 2, cy + 24,
                    UiAnim.scaleAlpha(0xFFF3F6FC, alpha), false);
        }
    }

    /** Stylized 16x9 pixel-art golden crown with ruby/emerald gems. */
    static void drawPixelCrown(GuiGraphicsExtractor g, int x, int y, float alpha) {
        int outline = UiAnim.scaleAlpha(0xFF1A140A, alpha);
        int gold = UiAnim.scaleAlpha(GOLD, alpha);
        int bright = UiAnim.scaleAlpha(0xFFFFE9A6, alpha);
        int shade = UiAnim.scaleAlpha(0xFFD09C38, alpha);
        int ruby = UiAnim.scaleAlpha(0xFFF06070, alpha);

        // Dark backing silhouette
        g.fill(x + 1, y + 7, x + 15, y + 9, outline);
        g.fill(x, y + 2, x + 3, y + 8, outline);
        g.fill(x + 6, y, x + 10, y + 8, outline);
        g.fill(x + 13, y + 2, x + 16, y + 8, outline);
        g.fill(x + 2, y + 4, x + 14, y + 8, outline);

        // Golden body & 3 spikes
        g.fill(x + 1, y + 3, x + 3, y + 7, gold);
        g.fill(x + 7, y + 1, x + 9, y + 7, bright);
        g.fill(x + 13, y + 3, x + 15, y + 7, gold);
        g.fill(x + 2, y + 5, x + 14, y + 7, gold);
        g.fill(x + 2, y + 7, x + 14, y + 8, shade);

        // Center ruby & side highlights
        g.fill(x + 7, y + 5, x + 9, y + 7, ruby);
        g.fill(x + 1, y + 2, x + 2, y + 3, bright);
        g.fill(x + 14, y + 2, x + 15, y + 3, bright);
    }
}
