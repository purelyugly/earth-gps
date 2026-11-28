package com.earthgps.client.ui;

import com.earthgps.arnis.GenerationProgress;
import com.earthgps.client.ClientGenerationState;
import com.earthgps.game.MatchLobby;
import com.earthgps.i18n.LangBundle;
import com.earthgps.net.GenerationHudPayload;
import com.earthgps.platform.EarthGpsServices;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

import java.util.List;

public final class ClientGenerationHud {
    private static final LangBundle BUNDLE = new LangBundle();
    public static final Identifier LAYER_ID =
            Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "generation_hud");
    private static final int CARD_W = 216;
    private static final int CARD_H = 38;
    private static final int EDGE_CARD_H = 38;
    private static final int CARD_GAP = 4;
    private static final long EDGE_TOAST_NS = 9_000_000_000L;

    private static float visAlpha = 0.0f;
    private static long lastFrameNs = 0L;
    private static int lastAnchorY = 8;
    private static List<GenerationHudPayload.JobEntry> lastJobs = List.of();
    private static ClientPacketListener edgeConn = null;
    private static long edgePromptUntilNs = 0L;
    private static float edgeAlpha = 0.0f;

    private ClientGenerationHud() {}

    public static void showEdgePrompt() {
        edgeConn = Minecraft.getInstance().getConnection();
        edgePromptUntilNs = System.nanoTime() + EDGE_TOAST_NS;
    }

    public static boolean isEdgePromptActive() {
        return edgeConn != null
                && edgeConn == Minecraft.getInstance().getConnection()
                && System.nanoTime() < edgePromptUntilNs
                && !ClientGenerationState.hasActiveJobs();
    }

    public static void dismissEdgePrompt() {
        edgePromptUntilNs = 0L;
    }

    public static int nextAnchorY() {
        return lastAnchorY;
    }

    public static void renderHud(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        int baseAnchor = ClientNavigationHud.nextAnchorY();
        if (mc.gui.hud.isHidden() || mc.getDebugOverlay().showDebugScreen()) {
            lastAnchorY = baseAnchor;
            return;
        }
        if (mc.player == null || mc.level == null || mc.level.dimension() != Level.OVERWORLD
                || MatchLobby.contains(mc.level)) {
            lastAnchorY = baseAnchor;
            return;
        }

        if (edgeConn != mc.getConnection() || ClientGenerationState.hasActiveJobs()) {
            edgePromptUntilNs = 0L;
        }

        long now = System.nanoTime();
        float dt = UiAnim.deltaSeconds(now, lastFrameNs);
        lastFrameNs = now;

        List<GenerationHudPayload.JobEntry> live = ClientGenerationState.activeJobs();
        if (!live.isEmpty()) {
            lastJobs = live;
        }
        visAlpha = UiAnim.approach(visAlpha, !live.isEmpty() ? 1.0f : 0.0f, 12.0f, dt);
        edgeAlpha = UiAnim.approach(edgeAlpha, isEdgePromptActive() ? 1.0f : 0.0f, 10.0f, dt);

        boolean showJobs = visAlpha >= 0.02f && !lastJobs.isEmpty();
        boolean showEdge = edgeAlpha >= 0.02f;
        if (!showJobs && !showEdge) {
            if (live.isEmpty()) {
                lastJobs = List.of();
            }
            lastAnchorY = baseAnchor;
            return;
        }

        ClientUiConfig.HudCorner corner = ClientUiConfig.hudCorner();
        int screenW = g.guiWidth();
        Font font = mc.font;
        String lang = LangBundle.normalizeLang(mc.options.languageCode);

        int screenH = g.guiHeight();
        int cardWidth = Math.min(CARD_W, screenW - 16);
        if (screenH < CARD_H + 16 || cardWidth < 80) return;
        int curY = corner.isBottom()
                ? Math.clamp(baseAnchor, CARD_H + 8, screenH - 8)
                : Math.clamp(baseAnchor, 8, screenH - CARD_H - 8);
        if (showJobs) {
            for (GenerationHudPayload.JobEntry job : lastJobs) {
                int y = corner.isBottom() ? (curY - CARD_H) : curY;
                if (y < 8 || y + CARD_H > screenH - 8) break;
                int x = corner.isLeft() ? 8 : (screenW - cardWidth - 8);
                renderJobCard(g, font, lang, x, y, cardWidth, visAlpha, now, job);
                curY = corner.isBottom() ? (y - CARD_GAP) : (y + CARD_H + CARD_GAP);
            }
        } else if (live.isEmpty()) {
            lastJobs = List.of();
        }
        if (showEdge) {
            int y = corner.isBottom() ? (curY - EDGE_CARD_H) : curY;
            if (y >= 8 && y + EDGE_CARD_H <= screenH - 8) {
                int x = corner.isLeft() ? 8 : (screenW - cardWidth - 8);
                renderEdgePromptCard(g, font, lang, x, y, cardWidth, edgeAlpha, now);
                curY = corner.isBottom() ? (y - CARD_GAP) : (y + EDGE_CARD_H + CARD_GAP);
            }
        }
        lastAnchorY = curY;
    }

    private static void renderEdgePromptCard(
            GuiGraphicsExtractor g, Font font, String lang, int x, int y, int cardWidth,
            float animAlpha, long nowNs
    ) {
        float alpha = animAlpha * ClientUiConfig.hudOpacity();
        float bgAlpha = animAlpha * ClientUiConfig.hudBgOpacity();
        boolean shadow = UiDraw.hudTextShadow();

        UiDraw.hudCard(g, x, y, cardWidth, EDGE_CARD_H, animAlpha, UiTheme.accent(), UiTheme.borderOuter());
        UiDraw.icon(g, UiTheme.ICON.MAP, x + 8, y + 5, 12, UiAnim.scaleAlpha(UiTheme.accent(), alpha));
        String title = BUNDLE.format(lang, "earthgps.arnis.edge_prompt");
        g.text(font, font.plainSubstrByWidth(title, Math.max(0, cardWidth - 32)),
                x + 24, y + 7, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha), shadow);

        UiDraw.keyHint(g, font, x + 8, y + 19, alpha, true, "Enter", BUNDLE.format(lang, "earthgps.hub.world.expand"));

        int barX = x + 8;
        int barY = y + EDGE_CARD_H - 3;
        int barW = cardWidth - 16;
        int trackBg = (ClientUiConfig.hudShowBackground() && bgAlpha > 0.01f)
                ? UiAnim.scaleAlpha(UiTheme.bgInput(), bgAlpha)
                : UiAnim.scaleAlpha(UiTheme.borderSubtle(), alpha * 0.5f);
        g.fill(barX, barY, barX + barW, barY + 2, trackBg);
        double frac = isEdgePromptActive()
                ? Math.clamp((edgePromptUntilNs - nowNs) / (double) EDGE_TOAST_NS, 0.0, 1.0)
                : 0.0;
        int fillW = Math.clamp((int) Math.round(barW * frac), 0, barW);
        if (fillW > 0) {
            g.fill(barX, barY, barX + fillW, barY + 2, UiAnim.scaleAlpha(UiTheme.accent(), alpha));
        }
    }

    private static void renderJobCard(
            GuiGraphicsExtractor g, Font font, String lang, int x, int y, int cardWidth,
            float animAlpha, long nowNs, GenerationHudPayload.JobEntry job
    ) {
        float alpha = animAlpha * ClientUiConfig.hudOpacity();
        float bgAlpha = animAlpha * ClientUiConfig.hudBgOpacity();
        boolean shadow = UiDraw.hudTextShadow();

        UiDraw.hudCard(g, x, y, cardWidth, CARD_H, animAlpha, UiTheme.accent(), UiTheme.borderOuter());

        String timeText = GenerationProgress.time(job.elapsedSeconds());
        int timeW = font.width(timeText);
        int titleMaxW = cardWidth - 34 - timeW;
        UiDraw.icon(g, UiTheme.ICON.MAP, x + 8, y + 5, 12, UiAnim.scaleAlpha(UiTheme.accent(), alpha));
        String title = font.plainSubstrByWidth(job.label(), Math.max(0, titleMaxW));
        g.text(font, title, x + 24, y + 7, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha), shadow);
        g.text(font, timeText, x + cardWidth - 8 - timeW, y + 7, UiAnim.scaleAlpha(UiTheme.textDim(), alpha), shadow);

        String stageText = BUNDLE.format(lang, "earthgps.arnis.stage." + job.stageKey());
        String pctText = job.percent() >= 0 ? (job.percent() + "%") : "";
        int pctW = pctText.isEmpty() ? 0 : font.width(pctText);
        String clippedStage = font.plainSubstrByWidth(stageText, Math.max(0, cardWidth - 24 - pctW));
        g.text(font, clippedStage, x + 8, y + 19, UiAnim.scaleAlpha(UiTheme.textMuted(), alpha), shadow);
        if (!pctText.isEmpty()) {
            g.text(font, pctText, x + cardWidth - 8 - pctW, y + 19, UiAnim.scaleAlpha(UiTheme.accent(), alpha), shadow);
        }

        int barX = x + 8;
        int barY = y + 30;
        int barW = cardWidth - 16;
        int barH = 4;
        int trackBg = (ClientUiConfig.hudShowBackground() && bgAlpha > 0.01f)
                ? UiAnim.scaleAlpha(UiTheme.bgInput(), bgAlpha)
                : UiAnim.scaleAlpha(UiTheme.borderSubtle(), alpha * 0.5f);
        g.fill(barX, barY, barX + barW, barY + barH, trackBg);

        int fillCol = UiAnim.scaleAlpha(UiTheme.accent(), alpha);
        if (job.percent() >= 0) {
            int fillW = Math.clamp((int) Math.round(barW * (job.percent() / 100.0)), 0, barW);
            if (fillW > 0) {
                g.fill(barX, barY, barX + fillW, barY + barH, fillCol);
            }
        } else {
            double t = 0.5 - 0.5 * Math.cos((nowNs * 1.0e-9) * Math.PI * 1.4);
            int segW = Math.max(24, barW / 4);
            int segX = barX + (int) Math.round((barW - segW) * t);
            g.fill(segX, barY, segX + segW, barY + barH, fillCol);
        }
    }
}
