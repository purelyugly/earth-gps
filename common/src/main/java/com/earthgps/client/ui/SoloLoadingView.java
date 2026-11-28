package com.earthgps.client.ui;

import com.earthgps.arnis.GenerationProgress;
import com.earthgps.geo.WebMercatorMap;
import com.earthgps.net.GenerationHudPayload;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.LocationPool;
import com.earthgps.net.SoloRoundPayloads.Phase;
import com.earthgps.net.SoloRoundPayloads.State;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

import java.util.Locale;

/**
 * Interactive expedition radar loading view for GeoGuessing match generation:
 * aspect-accurate regional world radar with hopping flight arcs and pulse locks,
 * 4-step generation chain, and clickable rotating geo-tips.
 */
final class SoloLoadingView {
    private static final int TIP_COUNT = 12;
    private static final double TIP_AUTO_SEC = 6.5;
    private static final double HOP_CYCLE_SEC = 3.2;
    private static final double FLIGHT_FRAC = 0.56;
    private static final double TEX_SIZE = 2048.0;

    private record RegionSpec(double minLon, double maxLon, double minLat, double maxLat, double[][] waypoints) {}

    private static final RegionSpec WORLD_SPEC = new RegionSpec(-155, 165, -48, 66, new double[][]{
            {48.86, 2.35}, {35.68, 139.69}, {40.71, -74.01}, {-23.55, -46.63},
            {-33.87, 151.21}, {30.04, 31.24}, {55.75, 37.62}, {19.43, -99.13},
            {1.35, 103.82}, {64.15, -21.94}, {-33.92, 18.42}, {37.57, 126.98}
    });
    private static final RegionSpec EUROPE_SPEC = new RegionSpec(-14, 42, 34, 65, new double[][]{
            {48.86, 2.35}, {50.08, 14.44}, {59.33, 18.07}, {38.72, -9.14},
            {41.90, 12.50}, {52.52, 13.40}, {37.98, 23.73}, {53.35, -6.26},
            {47.50, 19.04}, {60.17, 24.94}
    });
    private static final RegionSpec ASIA_SPEC = new RegionSpec(58, 152, -10, 56, new double[][]{
            {35.68, 139.69}, {37.57, 126.98}, {13.76, 100.50}, {28.61, 77.21},
            {1.35, 103.82}, {22.32, 114.17}, {41.30, 69.24}, {25.03, 121.57},
            {21.03, 105.85}, {43.24, 76.89}
    });
    private static final RegionSpec AMERICAS_SPEC = new RegionSpec(-132, -32, -46, 58, new double[][]{
            {40.71, -74.01}, {37.77, -122.42}, {19.43, -99.13}, {-23.55, -46.63},
            {-34.60, -58.38}, {49.28, -123.12}, {-12.05, -77.04}, {4.71, -74.07},
            {45.50, -73.57}, {-33.45, -70.67}
    });
    private static final RegionSpec CIS_SPEC = new RegionSpec(22, 138, 37, 66, new double[][]{
            {55.75, 37.62}, {59.93, 30.31}, {43.24, 76.89}, {53.90, 27.56},
            {41.72, 44.79}, {40.41, 49.87}, {55.01, 82.93}, {43.12, 131.89},
            {51.16, 71.47}, {41.30, 69.24}
    });

    private static int sharedTipIndex = (int) (Math.abs(System.nanoTime() / 1_000_000L) % TIP_COUNT);
    private static double sharedTipElapsedSec = 0.0;

    private final long startedNs = System.nanoTime();
    private long lastFrameNs = startedNs;
    private float smoothHeading = 0.0f;
    private boolean headingInitialized = false;
    private int[] tipCardRect;

    void render(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                State snapshot, int mouseX, int mouseY) {
        long nowNs = System.nanoTime();
        float dt = UiAnim.deltaSeconds(nowNs, lastFrameNs);
        lastFrameNs = nowNs;

        int contentH = Math.max(150, h - 28);
        int tipH = 48;
        int stepsH = 38;
        int gap = 7;
        int radarH = Math.max(76, contentH - tipH - stepsH - gap * 2);
        int tipY = y + radarH + gap + stepsH + gap;
        boolean tipHovered = mouseX >= x && mouseX < x + w && mouseY >= tipY && mouseY < tipY + tipH;

        if (!tipHovered) {
            sharedTipElapsedSec += dt;
            if (sharedTipElapsedSec >= TIP_AUTO_SEC) {
                sharedTipElapsedSec = 0.0;
                sharedTipIndex = (sharedTipIndex + 1) % TIP_COUNT;
            }
        }

        renderRadar(g, font, x, y, w, radarH, snapshot, (nowNs - startedNs) * 1.0e-9, dt);
        renderStepChain(g, font, x, y + radarH + gap, w, stepsH, snapshot);
        renderTipCard(g, font, x, tipY, w, tipH, tipHovered);
    }

    boolean mouseClicked(double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT || tipCardRect == null) return false;
        if (mx >= tipCardRect[0] && mx < tipCardRect[0] + tipCardRect[2]
                && my >= tipCardRect[1] && my < tipCardRect[1] + tipCardRect[3]) {
            sharedTipIndex = (sharedTipIndex + 1) % TIP_COUNT;
            sharedTipElapsedSec = 0.0;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
            return true;
        }
        return false;
    }

    private void renderRadar(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                             State snapshot, double tSec, float dt) {
        LocationPool pool = snapshot.config().pool();
        RegionSpec spec = regionFor(pool);

        UiDraw.cutPanel(g, x, y, w, h, UiTheme.bgInput(), UiTheme.borderOuter());

        int ix = x + 1;
        int iy = y + 1;
        int iw = w - 2;
        int ih = h - 2;

        // Aspect-matched Web Mercator crop of the 2048x2048 world map texture
        double uMin = WebMercatorMap.x(spec.minLon) * TEX_SIZE;
        double uMax = WebMercatorMap.x(spec.maxLon) * TEX_SIZE;
        double vMin = WebMercatorMap.y(spec.maxLat) * TEX_SIZE;
        double vMax = WebMercatorMap.y(spec.minLat) * TEX_SIZE;
        double uSpan = uMax - uMin;
        double vSpan = vMax - vMin;
        double targetAspect = iw / (double) Math.max(1, ih);
        if (uSpan / vSpan > targetAspect) {
            double desiredV = Math.min(TEX_SIZE, uSpan / targetAspect);
            double desiredU = desiredV * targetAspect;
            if (desiredU > TEX_SIZE) {
                desiredU = TEX_SIZE;
                desiredV = desiredU / targetAspect;
            }
            double uMid = (uMin + uMax) * 0.5;
            double vMid = (vMin + vMax) * 0.5;
            uMin = Math.clamp(uMid - desiredU * 0.5, 0.0, Math.max(0.0, TEX_SIZE - desiredU));
            vMin = Math.clamp(vMid - desiredV * 0.5, 0.0, Math.max(0.0, TEX_SIZE - desiredV));
            uSpan = desiredU;
            vSpan = desiredV;
        } else {
            double desiredU = Math.min(TEX_SIZE, vSpan * targetAspect);
            double desiredV = desiredU / targetAspect;
            if (desiredV > TEX_SIZE) {
                desiredV = TEX_SIZE;
                desiredU = desiredV * targetAspect;
            }
            double uMid = (uMin + uMax) * 0.5;
            double vMid = (vMin + vMax) * 0.5;
            uMin = Math.clamp(uMid - desiredU * 0.5, 0.0, Math.max(0.0, TEX_SIZE - desiredU));
            vMin = Math.clamp(vMid - desiredV * 0.5, 0.0, Math.max(0.0, TEX_SIZE - desiredV));
            uSpan = desiredU;
            vSpan = desiredV;
        }

        g.enableScissor(ix, iy, ix + iw, iy + ih);
        Identifier worldTex = OsmTileCache.fallbackWorldTexture(true);
        g.blit(RenderPipelines.GUI_TEXTURED, worldTex, ix, iy,
                (float) uMin, (float) vMin, iw, ih,
                Math.max(1, (int) Math.round(uSpan)), Math.max(1, (int) Math.round(vSpan)),
                2048, 2048, UiAnim.scaleAlpha(0xFFFFFFFF, 0.58f * UiTheme.renderOpacity()));
        g.fill(ix, iy, ix + iw, iy + ih, UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.40f));

        // Subtle meridian / parallel grid
        int gridCol = UiAnim.scaleAlpha(UiTheme.textPrimary(), 0.06f);
        int lonStep = (spec.maxLon - spec.minLon) > 100 ? 30 : 15;
        int latStep = (spec.maxLat - spec.minLat) > 60 ? 30 : 15;
        for (int lon = -180; lon <= 180; lon += lonStep) {
            int sx = projectX(lon, uMin, uSpan, ix, iw);
            if (sx > ix && sx < ix + iw - 1) g.verticalLine(sx, iy, iy + ih - 1, gridCol);
        }
        for (int lat = -60; lat <= 75; lat += latStep) {
            int sy = projectY(lat, vMin, vSpan, iy, ih);
            if (sy > iy && sy < iy + ih - 1) g.horizontalLine(ix, ix + iw - 1, sy, gridCol);
        }

        // Keep waypoint dots, flight arcs, and reticle cleanly clear of top compass strip & bottom telemetry pills
        int safeLeft = ix + 14;
        int safeRight = ix + iw - 14;
        int safeTop = iy + 20;
        int safeBot = Math.max(safeTop + 8, iy + ih - 26);

        // Hopping expedition scanner with geodesic arc + pulse rings
        double[][] pts = spec.waypoints;
        int hop = (int) Math.floor(tSec / HOP_CYCLE_SEC);
        double hopT = (tSec / HOP_CYCLE_SEC) - hop;
        int fromIdx = Math.floorMod(hop, pts.length);
        int toIdx = Math.floorMod(hop + 1, pts.length);
        double fromLat = pts[fromIdx][0], fromLon = pts[fromIdx][1];
        double toLat = pts[toIdx][0], toLon = pts[toIdx][1];

        int fx = Math.clamp(projectX(fromLon, uMin, uSpan, ix, iw), safeLeft, safeRight);
        int fy = Math.clamp(projectY(fromLat, vMin, vSpan, iy, ih), safeTop, safeBot);
        int tx = Math.clamp(projectX(toLon, uMin, uSpan, ix, iw), safeLeft, safeRight);
        int ty = Math.clamp(projectY(toLat, vMin, vSpan, iy, ih), safeTop, safeBot);

        // Faint trail dots on visited waypoints
        int dotCol = UiAnim.scaleAlpha(UiTheme.textMuted(), 0.35f);
        for (double[] wp : pts) {
            int wx = Math.clamp(projectX(wp[1], uMin, uSpan, ix, iw), safeLeft, safeRight);
            int wy = Math.clamp(projectY(wp[0], vMin, vSpan, iy, ih), safeTop, safeBot);
            g.fill(wx - 1, wy - 1, wx + 1, wy + 1, dotCol);
        }

        int accent = UiTheme.accent();
        double curLat, curLon;
        double rxD, ryD;
        if (hopT < FLIGHT_FRAC) {
            double raw = hopT / FLIGHT_FRAC;
            double ease = raw < 0.5 ? (4.0 * raw * raw * raw) : (1.0 - Math.pow(-2.0 * raw + 2.0, 3.0) * 0.5);
            RoundReveal.drawAnimatedArc(g, fx, fy, tx, ty, accent, 0.78f, ease, true);
            curLat = fromLat + (toLat - fromLat) * ease;
            curLon = fromLon + (toLon - fromLon) * ease;
            double dx = tx - fx;
            double dy = ty - fy;
            double dist = Math.hypot(dx, dy);
            double lift = Math.min(22.0, dist * 0.14) * Math.sin(ease * Math.PI);
            rxD = fx + dx * ease;
            ryD = fy + dy * ease - lift;
        } else {
            double lockT = (hopT - FLIGHT_FRAC) / (1.0 - FLIGHT_FRAC);
            float fade = (float) Math.max(0.0, 1.0 - lockT * 1.15);
            if (fade > 0.02f) {
                RoundReveal.drawAnimatedArc(g, fx, fy, tx, ty, accent, 0.65f * fade, 1.0, false);
            }
            RoundReveal.drawRadarRing(g, tx, ty, lockT, accent, 4.0, 22.0);
            if (lockT > 0.25) {
                RoundReveal.drawRadarRing(g, tx, ty, (lockT - 0.25) / 0.75, accent, 3.0, 15.0);
            }
            curLat = toLat;
            curLon = toLon;
            rxD = tx;
            ryD = ty;
        }
        int rx = Math.clamp((int) Math.round(rxD), safeLeft, safeRight);
        int ry = Math.clamp((int) Math.round(ryD), safeTop, safeBot);

        // Crisp scanner reticle
        int retCol = UiAnim.scaleAlpha(UiTheme.textPrimary(), 0.90f);
        g.horizontalLine(rx - 7, rx - 3, ry, retCol);
        g.horizontalLine(rx + 3, rx + 7, ry, retCol);
        g.verticalLine(rx, ry - 7, ry - 3, retCol);
        g.verticalLine(rx, ry + 3, ry + 7, retCol);
        g.fill(rx - 1, ry - 1, rx + 2, ry + 2, accent);

        // Top compass azimuth strip smoothly slewing toward current flight bearing (never snaps)
        g.fill(ix, iy, ix + iw, iy + 13, UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.56f));
        float targetHeading = (float) Math.toDegrees(Math.atan2(tx - fx, -(ty - fy)));
        if (!headingInitialized) {
            smoothHeading = targetHeading;
            headingInitialized = true;
        } else {
            float deltaDeg = ((targetHeading - smoothHeading + 540.0f) % 360.0f) - 180.0f;
            float factor = 1.0f - (float) Math.exp(-3.2 * Math.max(0.0, dt));
            smoothHeading += deltaDeg * factor;
        }
        UiDraw.compassStrip(g, font, ix + 8, iy + 1, iw - 16, smoothHeading, 0.85f);

        // Bottom-left coordinate telemetry pill
        String coordsStr = formatTelemetryCoords(curLat, curLon);
        int coordW = font.width(coordsStr) + 12;
        int pillY = iy + ih - 18;
        UiDraw.cutPanel(g, ix + 6, pillY, coordW, 13,
                UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.84f),
                UiAnim.scaleAlpha(UiTheme.borderOuter(), 0.72f));
        g.text(font, coordsStr, ix + 12, pillY + 3, UiTheme.textPrimary(), false);

        // Bottom-right pool + mode pill
        String poolMode = poolLabel(pool) + " · " + modeLabel(snapshot.config().mode());
        int pmW = Math.min(iw - coordW - 20, font.width(poolMode) + 12);
        if (pmW >= 36) {
            int pmX = ix + iw - 6 - pmW;
            UiDraw.cutPanel(g, pmX, pillY, pmW, 13,
                    UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.84f),
                    UiAnim.scaleAlpha(UiTheme.borderOuter(), 0.72f));
            g.text(font, font.plainSubstrByWidth(poolMode, pmW - 10), pmX + 6, pillY + 3, UiTheme.textMuted(), false);
        }

        g.disableScissor();
        UiDraw.cornerTicks(g, x, y, w, h, 5, UiAnim.scaleAlpha(accent, 0.80f));
    }

    private void renderStepChain(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, State snapshot) {
        GenerationHudPayload.JobEntry job = SoloRoundScreen.hasActiveJobForUi() ? SoloResultsView.liveActiveJob() : null;
        int pct = job != null ? job.percent() : -1;
        long elapsedSec = job != null ? job.elapsedSeconds() : Math.max(0L, (System.nanoTime() - startedNs) / 1_000_000_000L);
        int activeStep = resolveStep(snapshot.phase(), job);

        String pctStr = pct >= 0 ? (pct + "%") : "";
        String timeStr = GenerationProgress.time(elapsedSec);
        int timeW = font.width(timeStr);
        int pctW = pctStr.isEmpty() ? 0 : font.width(pctStr);
        int rightW = timeW + (pctW > 0 ? pctW + 8 : 0);

        // Top row: 4-step chain on left, % and elapsed time on right
        String[] stepKeys = {"point", "map", "blocks", "teleport"};
        int curX = x;
        int maxStepX = x + w - rightW - 8;
        for (int i = 0; i < stepKeys.length; i++) {
            boolean done = i < activeStep;
            boolean active = i == activeStep;
            int dotCol = done ? UiTheme.success() : (active ? UiTheme.accent() : UiTheme.borderSubtle());
            int txtCol = active ? UiTheme.textPrimary() : (done ? UiTheme.textMuted() : UiTheme.textDim());
            String lbl = text("loading.step." + stepKeys[i]).getString();
            int itemW = 7 + font.width(lbl);
            if (curX + itemW > maxStepX && i > 0) break;

            g.fill(curX, y + 4, curX + 4, y + 8, dotCol);
            g.text(font, lbl, curX + 7, y + 2, txtCol, false);
            curX += itemW;
            if (i < stepKeys.length - 1 && curX + 12 < maxStepX) {
                g.text(font, "›", curX + 4, y + 2, UiTheme.textDim(), false);
                curX += 11;
            }
        }

        if (!pctStr.isEmpty()) {
            g.text(font, pctStr, x + w - timeW - 8 - pctW, y + 2, UiTheme.accent(), false);
        }
        g.text(font, timeStr, x + w - timeW, y + 2, UiTheme.textDim(), false);

        // Progress bar
        int barY = y + 17;
        UiDraw.cutPanel(g, x, barY, w, 6, UiTheme.bgInput(), UiTheme.borderSubtle());
        int innerW = Math.max(0, w - 2);
        if (pct >= 0) {
            int fillW = Math.clamp(Math.round(innerW * (pct / 100.0f)), 0, innerW);
            if (fillW > 0) {
                UiDraw.cutFill(g, x, barY, w, 6, fillW, UiAnim.scaleAlpha(UiTheme.accent(), 0.85f), UiTheme.textPrimary());
            }
        } else {
            double osc = 0.5 - 0.5 * Math.cos(((System.nanoTime() - startedNs) * 1.0e-9) * Math.PI * 1.4);
            int segW = Math.max(28, innerW / 4);
            int sx = x + 1 + (int) Math.round((innerW - segW) * osc);
            g.fill(sx, barY + 1, sx + segW, barY + 5, UiTheme.accent());
        }

        // Subtle live technical subtitle underneath if job active
        Component stageComp = job != null
                ? Component.translatable("earthgps.arnis.stage." + job.stageKey())
                : text(snapshot.phase() == Phase.LOADING ? "loading" : "generating");
        g.text(font, font.plainSubstrByWidth(stageComp.getString(), w), x, y + 27, UiTheme.textDim(), false);
    }

    private void renderTipCard(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                               boolean hovered) {
        if (hovered) UiCursor.requestPointer();
        tipCardRect = new int[]{x, y, w, h};

        int bg = hovered ? UiTheme.bgButtonHover() : UiTheme.bgSection();
        int border = hovered ? UiTheme.borderHover() : UiTheme.borderSubtle();
        UiDraw.cutPanel(g, x, y, w, h, bg, border);
        UiDraw.leftAccentBar(g, x, y, h, UiAnim.scaleAlpha(UiTheme.accent(), hovered ? 0.95f : 0.65f));

        UiDraw.icon(g, UiTheme.ICON.COMPASS, x + 9, y + 6, 11, UiTheme.accent());
        String header = text("loading.tip_header", sharedTipIndex + 1, TIP_COUNT).getString();
        g.text(font, header, x + 24, y + 7, UiTheme.textMuted(), false);

        String nextLbl = text("loading.next_tip").getString();
        int nw = font.width(nextLbl);
        g.text(font, nextLbl, x + w - 9 - nw, y + 7, hovered ? UiTheme.textPrimary() : UiTheme.textDim(), false);

        Component tipComp = text("loading.tip_" + (sharedTipIndex + 1));
        var lines = font.split(tipComp, Math.max(80, w - 20));
        int ly = y + 21;
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            g.text(font, lines.get(i), x + 10, ly + i * 10, UiTheme.textPrimary(), false);
        }

        // Subtle 1px auto-advance progress hairline (pauses smoothly while hovering to read)
        int trackW = Math.max(0, w - 6);
        int fillW = (int) Math.round(trackW * Math.clamp(sharedTipElapsedSec / TIP_AUTO_SEC, 0.0, 1.0));
        if (fillW > 0) {
            g.fill(x + 3, y + h - 2, x + 3 + fillW, y + h - 1,
                    UiAnim.scaleAlpha(UiTheme.accent(), hovered ? 0.25f : 0.55f));
        }
    }

    private static int resolveStep(Phase phase, GenerationHudPayload.JobEntry job) {
        if (phase == Phase.LOADING) return 3;
        if (job == null) return 0;
        return switch (job.stageKey()) {
            case "preparing" -> 0;
            case "generating" -> job.percent() < 35 ? 1 : 2;
            case "packing", "transferring" -> 2;
            case "waiting", "applying", "syncing" -> 3;
            default -> 1;
        };
    }

    private static RegionSpec regionFor(LocationPool pool) {
        if (pool == null) return WORLD_SPEC;
        return switch (pool) {
            case EUROPE -> EUROPE_SPEC;
            case ASIA -> ASIA_SPEC;
            case AMERICAS -> AMERICAS_SPEC;
            case CIS -> CIS_SPEC;
            default -> WORLD_SPEC;
        };
    }

    private static int projectX(double lon, double uMin, double uSpan, int ix, int iw) {
        double u = WebMercatorMap.x(lon) * TEX_SIZE;
        return ix + (int) Math.round(((u - uMin) / uSpan) * iw);
    }

    private static int projectY(double lat, double vMin, double vSpan, int iy, int ih) {
        double v = WebMercatorMap.y(lat) * TEX_SIZE;
        return iy + (int) Math.round(((v - vMin) / vSpan) * ih);
    }

    private static String formatTelemetryCoords(double lat, double lon) {
        char ns = lat >= 0 ? 'N' : 'S';
        char ew = lon >= 0 ? 'E' : 'W';
        return String.format(Locale.US, "%05.2f° %c · %06.2f° %c", Math.abs(lat), ns, Math.abs(lon), ew);
    }

    private static String poolLabel(LocationPool pool) {
        return text("pool." + (pool == null ? "world" : pool.name().toLowerCase(Locale.ROOT))).getString();
    }

    private static String modeLabel(GameMode mode) {
        return switch (mode == null ? GameMode.CLASSIC : mode) {
            case CLASSIC -> text("mode.classic").getString();
            case COUNTRY_STREAK -> text("mp.mode_streak_short").getString();
            case DUELS -> text("mode.duels").getString();
            case BULLSEYE -> text("mode.bullseye").getString();
            case LANDMARKS -> text("mode.landmarks").getString();
            case LANDMARK_STREAK -> text("mp.mode_landmark_streak_short").getString();
        };
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("earthgps.solo." + key, args);
    }
}
