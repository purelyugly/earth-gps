package com.earthgps.client.ui;

import com.earthgps.geo.DistanceCalculator;
import com.earthgps.geo.WebMercatorMap;
import com.earthgps.net.SoloRoundPayloads.RoundResult;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

final class RoundReveal {
    private static final int GOLD = 0xFFF4CC77;

    private final RoundResult result;
    private long started;
    private boolean playedDrop;
    private boolean playedScore;

    RoundReveal(RoundResult result, boolean animate) {
        this.result = result;
        if (!animate) {
            started = System.nanoTime() - 5_000_000_000L;
            playedDrop = true;
            playedScore = true;
        }
    }

    static int tierColor(int points, boolean hasGuess) {
        if (!hasGuess) return UiTheme.danger();
        if (points >= 4500) return UiTheme.withAlpha(GOLD, 255);
        if (points >= 3500) return UiTheme.success();
        if (points >= 2000) return UiTheme.accent();
        return UiTheme.warning();
    }

    private double elapsed() {
        return started == 0 ? 0.0 : (System.nanoTime() - started) / 1_000_000.0;
    }

    private int answerTime() {
        return result.hasGuess() ? 1050 : 320;
    }

    boolean answerVisible() {
        return elapsed() >= answerTime();
    }

    int markerLift() {
        double t = Math.clamp((elapsed() - answerTime()) / 260.0, 0.0, 1.0);
        double inv = 1.0 - t;
        return (int) Math.round(14.0 * inv * inv * inv);
    }

    private double scoreProgress() {
        return Math.clamp((elapsed() - answerTime() - 160.0) / 800.0, 0.0, 1.0);
    }

    int pointsShown() {
        double p = scoreProgress();
        return (int) Math.round(result.points() * (1.0 - Math.pow(1.0 - p, 3)));
    }

    Component caption(String language) {
        if (!answerVisible()) {
            return Component.translatable("earthgps.solo.revealing");
        }
        if (!result.hasGuess()) return Component.translatable("earthgps.solo.no_guess");
        return Component.translatable("earthgps.solo.score", pointsShown(),
                DistanceCalculator.formatLocalized(result.meters(), language));
    }

    void renderScoreBar(GuiGraphicsExtractor g, int x, int y, int width) {
        int col = tierColor(result.points(), result.hasGuess());
        UiDraw.cutPanel(g, x, y, width, 6, UiTheme.bgChip(), UiTheme.borderSubtle());
        int innerW = Math.max(0, width - 2);
        int fillW = Math.round(innerW * pointsShown() / 5000.0f);
        if (fillW > 0) {
            UiDraw.cutFill(g, x, y, width, 6, fillW, UiAnim.scaleAlpha(col, 0.85f), UiTheme.textPrimary());
        }
    }

    void draw(GuiGraphicsExtractor g, Font font, int mapX, int mapY, int mapW, int mapH,
              double left, double top, double width, double centerX, String lang) {
        if (started == 0) started = System.nanoTime();
        double answerX = WebMercatorMap.x(result.answerLon());
        double x = left + (answerX + Math.rint(centerX - answerX)) * width;
        double y = top + WebMercatorMap.y(result.answerLat()) * width;
        int accent = tierColor(result.points(), result.hasGuess());

        double primaryMidX = x;
        double primaryMidY = y;
        boolean hasPrimaryMid = false;

        if (result.hasGuess()) {
            double guessX = WebMercatorMap.x(result.guessLon());
            double startX = left + (guessX + Math.rint(centerX - guessX)) * width;
            double startY = top + WebMercatorMap.y(result.guessLat()) * width;
            double dx = x - startX;
            if (Math.abs(dx) > width / 2.0) dx -= Math.copySign(width, dx);
            double dy = y - startY;
            double travel = Math.clamp((elapsed() - 160.0) / 890.0, 0.0, 1.0);
            travel = travel * travel * (3.0 - 2.0 * travel);

            for (int wrap = -1; wrap <= 1; wrap++) {
                double copy = startX + width * wrap;
                if (Math.max(copy, copy + dx) >= left && Math.min(copy, copy + dx) <= left + width) {
                    drawDottedArc(g, copy, startY, copy + dx, y, accent, 1.0f, travel, travel < 1.0);
                    if (!hasPrimaryMid) {
                        double len = Math.hypot(dx, dy);
                        double lift = Math.min(28.0, len * 0.14);
                        primaryMidX = copy + dx * 0.5;
                        primaryMidY = startY + dy * 0.5 - lift;
                        hasPrimaryMid = true;
                    }
                }
            }
        }

        if (!answerVisible()) return;

        if (!playedDrop) {
            playedDrop = true;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.55f));
        }
        if (!playedScore && scoreProgress() >= 0.94) {
            playedScore = true;
            if (result.points() >= 4500) {
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.25f, 0.30f));
            } else if (result.points() >= 3500) {
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.15f, 0.28f));
            }
        }

        int cx = (int) Math.round(x);
        int cy = (int) Math.round(y);
        double sinceAnswer = elapsed() - answerTime();
        drawRadarRing(g, cx, cy, sinceAnswer / 750.0, accent, 6.0, 24.0);
        drawRadarRing(g, cx, cy, (sinceAnswer - 180.0) / 750.0, accent, 6.0, 32.0);

        if (result.hasGuess() && hasPrimaryMid && Math.hypot(x - (primaryMidX * 2 - x), y - primaryMidY) > 34) {
            float pillAlpha = (float) Math.clamp(sinceAnswer / 220.0, 0.0, 1.0);
            String distText = DistanceCalculator.formatLocalized(result.meters(), lang);
            int pw = font.width(distText) + 10;
            int ph = 13;
            int px = Math.clamp((int) Math.round(primaryMidX - pw / 2.0), mapX + 6, mapX + mapW - pw - 6);
            int py = Math.clamp((int) Math.round(primaryMidY - ph - 4), mapY + 6, mapY + mapH - ph - 20);
            UiDraw.cutPanel(g, px, py, pw, ph,
                    UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.92f * pillAlpha),
                    UiAnim.scaleAlpha(accent, 0.85f * pillAlpha));
            g.text(font, distText, px + 5, py + 3, UiAnim.scaleAlpha(UiTheme.textPrimary(), pillAlpha), false);
        }
    }

    static void drawStaticArc(GuiGraphicsExtractor g, double startX, double startY, double endX, double endY,
                              int color, float alpha) {
        drawDottedArc(g, startX, startY, endX, endY, color, alpha, 1.0, false);
    }

    static void drawAnimatedArc(GuiGraphicsExtractor g, double startX, double startY, double endX, double endY,
                                int color, float alpha, double progress, boolean showHead) {
        drawDottedArc(g, startX, startY, endX, endY, color, alpha, progress, showHead);
    }

    private static void drawDottedArc(GuiGraphicsExtractor g, double startX, double startY, double endX, double endY,
                                      int color, float alpha, double progress, boolean showHead) {
        if (progress <= 0.0 || alpha <= 0.01f) return;
        double dx = endX - startX;
        double dy = endY - startY;
        double length = Math.hypot(dx, dy);
        if (length < 3.0) return;

        double lift = Math.min(28.0, length * 0.14);
        int dots = Math.clamp((int) Math.round(length / 6.0), 4, 96);
        int coreCol = UiAnim.scaleAlpha(color, alpha);
        int haloCol = UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.88f * alpha);

        double headX = startX;
        double headY = startY;
        for (int i = 0; i <= dots; i++) {
            double t = (double) i / dots;
            if (t > progress) break;
            double px = startX + dx * t;
            double py = startY + dy * t - 4.0 * lift * t * (1.0 - t);
            headX = px;
            headY = py;

            int ix = (int) Math.round(px);
            int iy = (int) Math.round(py);
            float fade = showHead ? (float) Math.clamp((progress - t) * 8.0 + 0.35, 0.35, 1.0) : 1.0f;
            g.fill(ix - 1, iy - 1, ix + 2, iy + 2, UiAnim.scaleAlpha(haloCol, fade));
            g.fill(ix, iy, ix + 1, iy + 1, UiAnim.scaleAlpha(coreCol, fade));
        }

        if (showHead && progress < 1.0) {
            double hx = startX + dx * progress;
            double hy = startY + dy * progress - 4.0 * lift * progress * (1.0 - progress);
            int ihx = (int) Math.round(hx);
            int ihy = (int) Math.round(hy);
            g.fill(ihx - 2, ihy - 2, ihx + 3, ihy + 3, haloCol);
            g.fill(ihx - 1, ihy - 1, ihx + 2, ihy + 2, coreCol);
            g.fill(ihx, ihy, ihx + 1, ihy + 1, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha));
        } else if (showHead) {
            int ihx = (int) Math.round(headX);
            int ihy = (int) Math.round(headY);
            g.fill(ihx - 1, ihy - 1, ihx + 2, ihy + 2, coreCol);
        }
    }

    static void drawRadarRing(GuiGraphicsExtractor g, int cx, int cy, double rawT, int color,
                              double minR, double maxR) {
        if (rawT <= 0.0 || rawT >= 1.0) return;
        double ease = 1.0 - Math.pow(1.0 - rawT, 3);
        double radius = minR + (maxR - minR) * ease;
        float alpha = (float) Math.pow(1.0 - rawT, 1.4) * 0.85f;
        if (alpha < 0.02f) return;

        int ringCol = UiAnim.scaleAlpha(color, alpha);
        int haloCol = UiAnim.scaleAlpha(UiTheme.bgWindow(), alpha * 0.55f);
        int steps = Math.max(16, (int) Math.round(radius * 2.2));
        for (int i = 0; i < steps; i++) {
            double angle = (2.0 * Math.PI * i) / steps;
            int px = cx + (int) Math.round(Math.cos(angle) * radius);
            int py = cy + (int) Math.round(Math.sin(angle) * radius);
            g.fill(px - 1, py - 1, px + 2, py + 2, haloCol);
            g.fill(px, py, px + 1, py + 1, ringCol);
        }
    }
}
