package com.earthgps.client.ui;

import com.earthgps.net.MpPayloads.DuelState;
import com.earthgps.net.MpPayloads.PlayerStanding;
import com.earthgps.solo.DuelRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Cohesive Duel Clash & Knockout Finale sequence:
 * - Mid-match rounds (~2.5s): crisp VS showdown, diagonal strike slash + shockwave, segmented HP drain & damage math.
 * - Knockout Finale (~4.6s): final blow lands with impact SFX -> losing card dims down, winning card glides center
 *   under a falling golden crown with confetti/embers and the match outcome before fading directly into Summary.
 */
final class SoloDuelClashOverlay {
    private static final int GOLD = 0xFFF4CC77;
    private static final int EMERALD = 0xFF70C98B;
    private static final int CRIMSON = 0xFFF07078;
    private static final int WHITE = 0xFFF5F8FF;
    private static final int TEAM_A = SoloUnifiedLobbyView.TEAM_A_COLOR;
    private static final int TEAM_B = SoloUnifiedLobbyView.TEAM_B_COLOR;
    private static final int CARD_BG = 0xFF1A1E26;
    private static final int BACKDROP_COL = 0xE6080A0F;

    private record Spark(float ox, float oy, float vx, float vy, int size, int color, float delayMs) {}

    private final DuelState duel;
    private final int roundNumber;
    private final int ptsA;
    private final int ptsB;
    private final String lang;
    private final boolean finale;
    private final boolean selfWon;
    private final double durationMs;
    private final float intensity;
    private final int hurtTeam; // 0 = tie, 1 = Team A hurt, 2 = Team B hurt
    private final List<Spark> sparks = new ArrayList<>();
    private final List<Spark> finaleParticles = new ArrayList<>();

    private boolean dismissed;
    private boolean openSoundPlayed;
    private boolean hitSoundPlayed;
    private boolean finaleSoundPlayed;

    SoloDuelClashOverlay(DuelState duel, List<PlayerStanding> standings, int roundNumber, String lang, boolean finale) {
        this.duel = duel;
        this.roundNumber = Math.max(1, roundNumber);
        this.lang = lang;
        this.finale = finale && duel.winningTeam() != 0;
        this.selfWon = duel.winningTeam() != 0 && duel.winningTeam() == duel.selfTeam();

        int bestA = 0;
        int bestB = 0;
        if (standings != null) {
            for (PlayerStanding st : standings) {
                if (st.team() == 1) bestA = Math.max(bestA, st.roundPoints());
                else if (st.team() == 2) bestB = Math.max(bestB, st.roundPoints());
            }
        }
        this.ptsA = bestA;
        this.ptsB = bestB;

        int dmgA = duel.lastDamageA();
        int dmgB = duel.lastDamageB();
        if (dmgA > 0) this.hurtTeam = 1;
        else if (dmgB > 0) this.hurtTeam = 2;
        else this.hurtTeam = 0;

        int maxDmg = Math.max(dmgA, dmgB);
        this.durationMs = this.finale ? 4650.0 : (maxDmg > 0 ? 2550.0 : 1450.0);
        this.intensity = Math.clamp(maxDmg / 2500.0f, 0.25f, 1.0f);

        Random rng = new Random(System.nanoTime());
        if (maxDmg > 0) {
            int count = 20 + Math.round(30 * intensity);
            int[] palette = {CRIMSON, GOLD, WHITE, hurtTeam == 1 ? TEAM_A : TEAM_B};
            float dirBias = hurtTeam == 1 ? -1.0f : 1.0f;
            for (int i = 0; i < count; i++) {
                double ang = (rng.nextDouble() - 0.5) * Math.PI * 1.15;
                float spd = (68f + rng.nextFloat() * 165f) * (0.75f + 0.45f * intensity);
                float vx = (float) Math.cos(ang) * spd * dirBias + (rng.nextFloat() - 0.5f) * 55f;
                float vy = (float) Math.sin(ang) * spd - 48f * intensity;
                sparks.add(new Spark(
                        (rng.nextFloat() - 0.5f) * 18f,
                        (rng.nextFloat() - 0.5f) * 6f,
                        vx, vy,
                        rng.nextFloat() < 0.35f ? 3 : 2,
                        palette[i % palette.length],
                        rng.nextFloat() * 140f));
            }
        }
        if (this.finale) {
            if (selfWon) {
                int[] palette = {GOLD, EMERALD, 0xFFA78BFA, 0xFF38BDF8, 0xFFF472B6};
                for (int i = 0; i < 42; i++) {
                    double ang = (rng.nextDouble() * Math.PI * 1.4) - Math.PI * 1.2;
                    float spd = 75f + rng.nextFloat() * 145f;
                    finaleParticles.add(new Spark(
                            (rng.nextFloat() - 0.5f) * 36f,
                            (rng.nextFloat() - 0.5f) * 14f,
                            (float) Math.cos(ang) * spd,
                            (float) Math.sin(ang) * spd - 30f,
                            rng.nextBoolean() ? 3 : 2,
                            palette[i % palette.length],
                            rng.nextFloat() * 240f));
                }
            } else {
                int[] palette = {CRIMSON, 0xFFB91C1C, 0xFF991B1B, 0xFFFB7185};
                for (int i = 0; i < 26; i++) {
                    finaleParticles.add(new Spark(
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
    }

    boolean isActive(double elapsedMs) {
        return !dismissed && elapsedMs < durationMs;
    }

    void dismiss() {
        dismissed = true;
    }

    void render(GuiGraphicsExtractor g, Font font, int panelLeft, int panelTop, int panelW, int panelH, double elapsedMs) {
        if (!isActive(elapsedMs)) return;

        if (!openSoundPlayed) {
            openSoundPlayed = true;
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), 1.15f, 0.35f));
        }
        if (hurtTeam != 0 && !hitSoundPlayed && elapsedMs >= 560.0) {
            hitSoundPlayed = true;
            int dmg = hurtTeam == 1 ? duel.lastDamageA() : duel.lastDamageB();
            float pitch = Math.clamp(1.25f - 0.35f * intensity, 0.80f, 1.30f);
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.PLAYER_ATTACK_STRONG, pitch, 0.52f + 0.25f * intensity));
            if (dmg >= 1500 || finale) {
                Minecraft.getInstance().getSoundManager().play(
                        SimpleSoundInstance.forUI(SoundEvents.ANVIL_LAND, 1.12f, 0.35f));
            }
        }
        if (finale && !finaleSoundPlayed && elapsedMs >= 1950.0) {
            finaleSoundPlayed = true;
            if (selfWon) {
                Minecraft.getInstance().getSoundManager().play(
                        SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.05f, 0.50f));
            } else {
                Minecraft.getInstance().getSoundManager().play(
                        SimpleSoundInstance.forUI(SoundEvents.BEACON_DEACTIVATE, 0.80f, 0.45f));
            }
        }

        float fadeIn = (float) Math.clamp(elapsedMs / 240.0, 0.0, 1.0);
        float fadeOut = elapsedMs > (durationMs - 450.0)
                ? (float) Math.clamp((durationMs - elapsedMs) / 450.0, 0.0, 1.0) : 1.0f;
        float alpha = fadeIn * fadeOut;
        if (alpha <= 0.02f) return;

        int cx = panelLeft + panelW / 2;
        int cy = panelTop + panelH / 2;

        // Clean 90% matte backdrop so underlying map clutter never bleeds through
        g.fill(panelLeft + 1, panelTop + 1, panelLeft + panelW - 1, panelTop + panelH - 1,
                UiAnim.scaleAlpha(BACKDROP_COL, alpha));

        double morph = 0.0;
        if (finale && elapsedMs >= 1750.0) {
            double morphT = Math.clamp((elapsedMs - 1750.0) / 560.0, 0.0, 1.0);
            morph = 1.0 - Math.pow(1.0 - morphT, 3.0);
        }

        // Round and multiplier label
        Component roundBadge = Component.translatable("earthgps.solo.duel.round_result", roundNumber);
        String multStr = duel.multiplier() > 1.01 ? (" · " + DuelRules.formatMultiplier(duel.multiplier())) : "";
        String headTxt = roundBadge.getString() + multStr;
        int hw = font.width(headTxt) + 22;
        int hx = cx - hw / 2;
        int hy = Math.max(panelTop + 10, cy - 78);
        int headCol = duel.multiplier() > 1.01 ? GOLD : UiTheme.accent();
        float headAlpha = alpha * (float) (1.0 - 0.65 * morph);
        UiDraw.cutPanel(g, hx, hy, hw, 18,
                UiAnim.scaleAlpha(CARD_BG, headAlpha),
                UiAnim.scaleAlpha(headCol, 0.78f * headAlpha));
        g.text(font, headTxt, hx + (hw - font.width(headTxt)) / 2, hy + 5,
                UiAnim.scaleAlpha(duel.multiplier() > 1.01 ? GOLD : WHITE, headAlpha), false);

        // Centered stage geometry
        int stageW = Math.clamp(panelW - 44, 300, 412);
        int vsGap = 54;
        int cardW = (stageW - vsGap) / 2;
        int cardH = 64;
        int baseAX = cx - vsGap / 2 - cardW;
        int baseBX = cx + vsGap / 2;
        int baseY = cy - cardH / 2 + 4;

        // Hit-shake + border flash on losing card [560 .. 1150 ms]
        int shakeX = 0;
        int shakeY = 0;
        boolean flashHurt = false;
        if (hurtTeam != 0 && elapsedMs >= 560.0 && elapsedMs <= 1150.0) {
            double dtHit = elapsedMs - 560.0;
            float amp = (2.0f + 5.0f * intensity) * (float) Math.exp(-dtHit / 170.0);
            shakeX = Math.round((float) Math.sin(dtHit * 0.12) * amp);
            shakeY = Math.round((float) Math.cos(dtHit * 0.17) * amp * 0.55f);
            flashHurt = dtHit < 220.0;
        }

        double drainT = hurtTeam != 0 ? Math.clamp((elapsedMs - 560.0) / 1040.0, 0.0, 1.0) : 0.0;
        double drainEase = 1.0 - Math.pow(1.0 - drainT, 3.0);

        int ax = baseAX + (hurtTeam == 1 ? shakeX : 0);
        int ay = baseY + (hurtTeam == 1 ? shakeY : 0);
        int bx = baseBX + (hurtTeam == 2 ? shakeX : 0);
        int by = baseY + (hurtTeam == 2 ? shakeY : 0);

        float alphaA = alpha;
        float alphaB = alpha;
        int borderOverrideA = 0;
        int borderOverrideB = 0;
        int targetWinX = cx - cardW / 2;
        int targetWinY = cy - cardH / 2 - 22;

        if (finale && morph > 0.001) {
            if (duel.winningTeam() == 1) {
                ax = (int) Math.round(baseAX + (targetWinX - baseAX) * morph);
                ay = (int) Math.round(baseY + (targetWinY - baseY) * morph);
                by = baseY + (int) Math.round(18.0 * morph);
                alphaB = alpha * (1.0f - 0.72f * (float) morph);
                borderOverrideA = selfWon ? GOLD : CRIMSON;
                borderOverrideB = CRIMSON;
            } else {
                bx = (int) Math.round(baseBX + (targetWinX - baseBX) * morph);
                by = (int) Math.round(baseY + (targetWinY - baseY) * morph);
                ay = baseY + (int) Math.round(18.0 * morph);
                alphaA = alpha * (1.0f - 0.72f * (float) morph);
                borderOverrideB = selfWon ? GOLD : CRIMSON;
                borderOverrideA = CRIMSON;
            }
        }

        // Charge glow on attacker side just before impact [420 .. 620 ms]
        if (hurtTeam != 0 && elapsedMs >= 420.0 && elapsedMs <= 620.0) {
            float chFrac = (float) Math.sin(((elapsedMs - 420.0) / 200.0) * Math.PI);
            int attX = hurtTeam == 2 ? ax : bx;
            int attY = hurtTeam == 2 ? ay : by;
            int attCol = hurtTeam == 2 ? TEAM_A : TEAM_B;
            g.fill(attX - 2, attY - 2, attX + cardW + 2, attY + cardH + 2,
                    UiAnim.scaleAlpha(attCol, 0.24f * chFrac * alpha));
        }

        // Large Center VS crest + damage delta math (fades out cleanly during Act 2 morph)
        float vsAlpha = alpha * (float) (1.0 - morph);
        if (vsAlpha > 0.03f) {
            int vsBoxW = 34;
            int vsBoxH = 24;
            int vsBoxX = cx - vsBoxW / 2;
            int vsBoxY = baseY + (cardH - vsBoxH) / 2 - 4;
            UiDraw.cutPanel(g, vsBoxX, vsBoxY, vsBoxW, vsBoxH,
                    UiAnim.scaleAlpha(CARD_BG, vsAlpha), UiAnim.scaleAlpha(GOLD, 0.80f * vsAlpha));
            UiDraw.cornerTicks(g, vsBoxX, vsBoxY, vsBoxW, vsBoxH, 3, UiAnim.scaleAlpha(GOLD, 0.90f * vsAlpha));

            float vsScale = 1.95f;
            String vsTxt = "VS";
            float vsGw = Math.max(1, font.width(vsTxt) - 1);
            g.pose().pushMatrix();
            g.pose().translate(cx - (vsGw * vsScale) * 0.5f, (vsBoxY + vsBoxH * 0.5f) - (7.0f * vsScale) * 0.5f);
            g.pose().scale(vsScale, vsScale);
            int outCol = UiAnim.scaleAlpha(0xDD090B10, vsAlpha);
            g.text(font, vsTxt, -1, 0, outCol, false);
            g.text(font, vsTxt, 1, 0, outCol, false);
            g.text(font, vsTxt, 0, -1, outCol, false);
            g.text(font, vsTxt, 0, 1, outCol, false);
            g.text(font, vsTxt, 0, 0, UiAnim.scaleAlpha(GOLD, vsAlpha), false);
            g.pose().popMatrix();

            int diff = Math.abs(ptsA - ptsB);
            if (diff > 0) {
                String mathStr = "Δ " + SoloResultsView.format(diff, lang)
                        + (duel.multiplier() > 1.01 ? " " + DuelRules.formatMultiplier(duel.multiplier()) : "");
                int mw = font.width(mathStr) + 10;
                int my = vsBoxY + vsBoxH + 4;
                UiDraw.cutPanel(g, cx - mw / 2, my, mw, 14,
                        UiAnim.scaleAlpha(CARD_BG, vsAlpha), UiAnim.scaleAlpha(UiTheme.borderSubtle(), vsAlpha));
                g.text(font, mathStr, cx - font.width(mathStr) / 2, my + 3,
                        UiAnim.scaleAlpha(WHITE, 0.88f * vsAlpha), false);
            } else if (hurtTeam == 0) {
                Component tieComp = Component.translatable("earthgps.solo.duel.clash_tie");
                int tw = font.width(tieComp) + 14;
                UiDraw.cutPanel(g, cx - tw / 2, baseY + cardH + 10, tw, 16,
                        UiAnim.scaleAlpha(CARD_BG, vsAlpha), UiAnim.scaleAlpha(GOLD, 0.72f * vsAlpha));
                g.text(font, tieComp, cx - font.width(tieComp) / 2, baseY + cardH + 14,
                        UiAnim.scaleAlpha(GOLD, vsAlpha), false);
            }
        }

        String nameA = duel.labelA().isBlank() ? Component.translatable("earthgps.solo.duel.team_a").getString() : duel.labelA();
        String nameB = duel.labelB().isBlank() ? Component.translatable("earthgps.solo.duel.team_b").getString() : duel.labelB();

        // Draw loser first in finale so centered winner card renders crisply on top
        if (finale && morph > 0.001 && duel.winningTeam() == 1) {
            renderFighterCard(g, font, bx, by, cardW, cardH, duel.primaryIdB(), nameB, ptsB,
                    duel.prevHpB(), duel.hpB(), duel.maxHp(), duel.lastDamageB(), TEAM_B,
                    borderOverrideB, true, hurtTeam == 2 && flashHurt, hurtTeam == 2 ? drainEase : 1.0,
                    morph, elapsedMs, alphaB);
            renderFighterCard(g, font, ax, ay, cardW, cardH, duel.primaryIdA(), nameA, ptsA,
                    duel.prevHpA(), duel.hpA(), duel.maxHp(), duel.lastDamageA(), TEAM_A,
                    borderOverrideA, false, hurtTeam == 1 && flashHurt, hurtTeam == 1 ? drainEase : 1.0,
                    morph, elapsedMs, alphaA);
        } else {
            renderFighterCard(g, font, ax, ay, cardW, cardH, duel.primaryIdA(), nameA, ptsA,
                    duel.prevHpA(), duel.hpA(), duel.maxHp(), duel.lastDamageA(), TEAM_A,
                    borderOverrideA, false, hurtTeam == 1 && flashHurt, hurtTeam == 1 ? drainEase : 1.0,
                    morph, elapsedMs, alphaA);
            renderFighterCard(g, font, bx, by, cardW, cardH, duel.primaryIdB(), nameB, ptsB,
                    duel.prevHpB(), duel.hpB(), duel.maxHp(), duel.lastDamageB(), TEAM_B,
                    borderOverrideB, true, hurtTeam == 2 && flashHurt, hurtTeam == 2 ? drainEase : 1.0,
                    morph, elapsedMs, alphaB);
        }

        // Crisp diagonal energy slash + expanding shockwave ring across the hurt card [540 .. 980 ms]
        if (hurtTeam != 0 && elapsedMs >= 540.0 && elapsedMs <= 980.0) {
            int tx = (hurtTeam == 1 ? ax : bx) + cardW / 2;
            int ty = (hurtTeam == 1 ? ay : by) + cardH / 2;
            if (elapsedMs <= 740.0) {
                float slashFrac = (float) Math.clamp((elapsedMs - 540.0) / 140.0, 0.0, 1.0);
                float slashAlpha = (elapsedMs <= 620.0 ? 1.0f : (float) Math.clamp((740.0 - elapsedMs) / 120.0, 0.0, 1.0)) * alpha;
                int slashCol = hurtTeam == 2 ? TEAM_A : TEAM_B;
                drawDiagonalSlash(g, tx, ty, slashFrac, slashCol, slashAlpha);
            }
            if (elapsedMs >= 560.0) {
                double ringP = Math.clamp((elapsedMs - 560.0) / 400.0, 0.0, 1.0);
                RoundReveal.drawRadarRing(g, tx, ty, ringP, CRIMSON, 8.0, 54.0 * intensity);
                if (ringP > 0.16 && ringP < 0.92) {
                    RoundReveal.drawRadarRing(g, tx, ty, (ringP - 0.16) / 0.76, WHITE, 6.0, 38.0 * intensity);
                }
            }
        }

        // Sparks erupting directly from the draining edge of the hurt HP bar [>= 560 ms]
        if (hurtTeam != 0 && elapsedMs >= 560.0) {
            int barW = cardW - 18;
            int barX = (hurtTeam == 1 ? ax : bx) + 9;
            int curHp = hurtTeam == 1
                    ? (int) Math.round(duel.prevHpA() + (duel.hpA() - duel.prevHpA()) * drainEase)
                    : (int) Math.round(duel.prevHpB() + (duel.hpB() - duel.prevHpB()) * drainEase);
            int fillPx = Math.clamp(Math.round(barW * (curHp / (float) Math.max(1, duel.maxHp()))), 0, barW);
            int originX = hurtTeam == 1 ? (barX + fillPx) : (barX + barW - fillPx);
            int originY = (hurtTeam == 1 ? ay : by) + cardH - 12;
            for (Spark sp : sparks) {
                double pt = (elapsedMs - 560.0 - sp.delayMs) / 1000.0;
                if (pt <= 0.0) continue;
                int sx = Math.round(originX + sp.ox + sp.vx * (float) pt);
                int sy = Math.round(originY + sp.oy + sp.vy * (float) pt + 115.0f * (float) (pt * pt));
                float sAlpha = (float) Math.clamp(1.0 - pt / 1.15, 0.0, 1.0) * alpha;
                if (sAlpha > 0.02f) {
                    g.fill(sx, sy, sx + sp.size, sy + sp.size, UiAnim.scaleAlpha(sp.color, sAlpha));
                }
            }
        }

        // Act 2 Finale Overlay: dropping golden crown, confetti/embers, and Hero Victory / Defeat banner
        if (finale && morph > 0.35) {
            float finT = (float) Math.clamp((morph - 0.35) / 0.65, 0.0, 1.0);
            boolean winLeft = duel.winningTeam() == 1;
            int winCardX = winLeft ? ax : bx;
            int winCardY = winLeft ? ay : by;
            int winHeadX = winLeft ? (winCardX + 9) : (winCardX + cardW - 9 - 26);
            int winHeadY = winCardY + 9;
            int dropOffset = Math.round((1.0f - finT) * 14.0f);
            SoloCelebrationOverlay.drawPixelCrown(g, winHeadX + 13 - 8, winHeadY - 11 - dropOffset, alpha * finT);

            // Confetti / embers erupt at 1950ms
            if (elapsedMs >= 1950.0) {
                for (Spark sp : finaleParticles) {
                    double pt = (elapsedMs - 1950.0 - sp.delayMs) / 1000.0;
                    if (pt <= 0.0) continue;
                    float gravity = selfWon ? 165f : 32f;
                    int px = Math.round(cx + sp.ox + sp.vx * (float) pt);
                    int py = Math.round((cy - 10) + sp.oy + sp.vy * (float) pt + 0.5f * gravity * (float) (pt * pt));
                    if (px < panelLeft + 4 || px > panelLeft + panelW - 6 || py < panelTop + 4 || py > panelTop + panelH - 6) continue;
                    float pAlpha = (float) Math.clamp(1.0 - pt / 2.2, 0.0, 1.0) * alpha;
                    g.fill(px, py, px + sp.size, py + sp.size, UiAnim.scaleAlpha(sp.color, pAlpha));
                }
            }

            if (morph > 0.45) {
                float banAlpha = alpha * (float) Math.clamp((morph - 0.45) / 0.55, 0.0, 1.0);
                int heroCol = selfWon ? GOLD : CRIMSON;
                Component titleComp = Component.translatable(selfWon ? "earthgps.solo.mp.victory_hero" : "earthgps.solo.mp.defeat_hero");
                String titleStr = titleComp.getString().toUpperCase(Locale.ROOT);
                float spring = 1.0f + 0.24f * (float) Math.exp(-(elapsedMs - 2000.0) / 160.0)
                        * (elapsedMs > 2000.0 ? (float) Math.cos((elapsedMs - 2000.0) / 70.0) : 0.0f);
                float titleScale = 2.25f * Math.clamp(spring, 0.85f, 1.25f);
                float tgW = Math.max(1, font.width(titleStr) - 1);
                int titleY = cy + 28;

                g.pose().pushMatrix();
                g.pose().translate(cx - (tgW * titleScale) * 0.5f, titleY - (7.0f * titleScale) * 0.5f);
                g.pose().scale(titleScale, titleScale);
                int outline = UiAnim.scaleAlpha(0xDD090B10, banAlpha);
                g.text(font, titleStr, -1, 0, outline, false);
                g.text(font, titleStr, 1, 0, outline, false);
                g.text(font, titleStr, 0, -1, outline, false);
                g.text(font, titleStr, 0, 1, outline, false);
                g.text(font, titleStr, 0, 0, UiAnim.scaleAlpha(heroCol, banAlpha), false);
                g.pose().popMatrix();

                String hpSub = SoloResultsView.format(duel.hpA(), lang) + " — " + SoloResultsView.format(duel.hpB(), lang) + " HP";
                Component subComp;
                if (selfWon) {
                    subComp = Component.literal(hpSub);
                } else {
                    String winName = duel.winningTeam() == 1 ? nameA : nameB;
                    subComp = Component.translatable("earthgps.solo.mp.winner_sub", winName, hpSub);
                }
                int subW = font.width(subComp) + 18;
                UiDraw.cutPanel(g, cx - subW / 2, cy + 46, subW, 16,
                        UiAnim.scaleAlpha(CARD_BG, banAlpha), UiAnim.scaleAlpha(heroCol, 0.72f * banAlpha));
                g.text(font, subComp, cx - font.width(subComp) / 2, cy + 50,
                        UiAnim.scaleAlpha(WHITE, banAlpha), false);
            }
        }
    }

    private static void drawDiagonalSlash(GuiGraphicsExtractor g, int cx, int cy, float frac, int accentCol, float alpha) {
        int span = 26;
        int steps = Math.max(2, Math.round(span * 2 * frac));
        int core = UiAnim.scaleAlpha(WHITE, alpha);
        int glow = UiAnim.scaleAlpha(accentCol, 0.65f * alpha);
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) (span * 2);
            int px = Math.round((cx - span) + t * span * 2);
            int py = Math.round((cy + span * 0.65f) - t * span * 1.3f);
            g.fill(px - 2, py - 2, px + 3, py + 3, glow);
            g.fill(px - 1, py - 1, px + 2, py + 2, core);
        }
    }

    private void renderFighterCard(
            GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
            java.util.UUID headId, String name, int roundPts,
            int prevHp, int finalHp, int maxHp, int dmg, int accentCol,
            int borderOverride, boolean alignRight, boolean flashHurt, double drainEase,
            double morph, double elapsedMs, float alpha
    ) {
        int bg = flashHurt
                ? UiAnim.scaleAlpha(UiColors.mix(CARD_BG, CRIMSON, 0.34f), alpha)
                : UiAnim.scaleAlpha(CARD_BG, alpha);
        int rimCol = flashHurt ? CRIMSON : (borderOverride != 0 ? borderOverride : accentCol);
        int rim = UiAnim.scaleAlpha(rimCol, (flashHurt ? 1.0f : 0.85f) * alpha);
        UiDraw.cutPanel(g, x, y, w, h, bg, rim);
        UiDraw.cornerTicks(g, x, y, w, h, 4, rim);

        int pad = 9;
        int headSize = 26;
        int headX = alignRight ? (x + w - pad - headSize) : (x + pad);
        int headY = y + 9;
        g.fill(headX - 1, headY - 1, headX + headSize + 1, headY + headSize + 1,
                UiAnim.scaleAlpha(borderOverride != 0 ? borderOverride : accentCol, 0.72f * alpha));
        UiPlayerHeads.drawHead(g, headId, headX, headY, headSize, 0, alpha);

        int textLeft = alignRight ? (x + pad) : (headX + headSize + 8);
        int textRight = alignRight ? (headX - 8) : (x + w - pad);
        int textW = Math.max(24, textRight - textLeft);

        String clippedName = font.plainSubstrByWidth(name, textW);
        int nameX = alignRight ? (textRight - font.width(clippedName)) : textLeft;
        g.text(font, clippedName, nameX, y + 10, UiAnim.scaleAlpha(WHITE, alpha), false);

        String scoreStr = "+" + SoloResultsView.format(roundPts, lang);
        int scoreCol = dmg == 0 ? GOLD : EMERALD;
        int scoreX = alignRight ? (textRight - font.width(scoreStr)) : textLeft;
        g.text(font, scoreStr, scoreX, y + 22, UiAnim.scaleAlpha(scoreCol, alpha), false);

        int barX = x + pad;
        int barW = w - pad * 2;
        int barY = y + h - 15;
        int shownHp = (elapsedMs < 560.0 || dmg == 0)
                ? prevHp
                : (int) Math.round(prevHp + (finalHp - prevHp) * drainEase);

        ClientRoundHud.drawSegmentedHpBar(g, barX, barY, barW, 8, finalHp,
                (dmg > 0 && elapsedMs >= 560.0) ? shownHp : prevHp, maxHp, accentCol, alignRight, alpha);

        String hpStr = SoloResultsView.format(shownHp, lang) + " HP";
        int hpX = alignRight ? barX : (barX + barW - font.width(hpStr));
        g.text(font, hpStr, hpX, barY - 10, UiAnim.scaleAlpha(accentCol, alpha), false);

        // Floating damage popup above hurt card during Act 1
        float dmgAlpha = alpha * (float) (1.0 - morph);
        if (dmg > 0 && elapsedMs >= 560.0 && dmgAlpha > 0.03f) {
            double dmgT = Math.clamp((elapsedMs - 560.0) / 520.0, 0.0, 1.0);
            float pop = 1.0f + 0.30f * (float) Math.exp(-(elapsedMs - 560.0) / 140.0);
            float dScale = (1.30f + 0.45f * intensity) * pop;
            String dmgTxt = "-" + SoloResultsView.format(dmg, lang);
            int floatY = y - 10 - Math.round((float) dmgT * 6.0f);
            int dCx = x + w / 2;
            float dGw = Math.max(1, font.width(dmgTxt) - 1);

            g.pose().pushMatrix();
            g.pose().translate(dCx - (dGw * dScale) * 0.5f, floatY - (7.0f * dScale) * 0.5f);
            g.pose().scale(dScale, dScale);
            int outline = UiAnim.scaleAlpha(0xDD090B10, dmgAlpha);
            int dmgCol = UiAnim.scaleAlpha(dmg >= 1500 ? GOLD : CRIMSON, dmgAlpha);
            g.text(font, dmgTxt, -1, 0, outline, false);
            g.text(font, dmgTxt, 1, 0, outline, false);
            g.text(font, dmgTxt, 0, -1, outline, false);
            g.text(font, dmgTxt, 0, 1, outline, false);
            g.text(font, dmgTxt, 0, 0, dmgCol, false);
            g.pose().popMatrix();
        }
    }
}
