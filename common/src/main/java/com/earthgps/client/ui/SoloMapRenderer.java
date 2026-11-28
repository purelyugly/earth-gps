package com.earthgps.client.ui;

import com.earthgps.i18n.LangBundle;
import com.earthgps.client.ClientShopState;
import com.earthgps.client.MpClientState;
import com.earthgps.geo.DistanceCalculator;
import com.earthgps.geo.OfflineCountryLocator;
import com.earthgps.http.OpenMeteoClient;
import com.earthgps.net.MpPayloads.LivePin;
import com.earthgps.net.MpPayloads.MapPing;
import com.earthgps.net.MpPayloads.PlayerStanding;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.Phase;
import com.earthgps.net.SoloRoundPayloads.RoundResult;
import com.earthgps.net.SoloRoundPayloads.State;
import com.earthgps.solo.BullseyeRules;
import com.earthgps.solo.SoloMatch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Renders the interactive GeoGuessing world map viewport: tiles, pins, non-overlapping labels,
 * sequential summary overview animation, floating tool cluster, dynamic km scale bar, and attribution.
 */
final class SoloMapRenderer {
    private static final LangBundle BUNDLE = new LangBundle();
    static String mapCopyright() { return ClientMapServices.current().tileAttributionUrl; }
    private static String mapAttribution() { return ClientMapServices.current().tileAttribution; }
    private static final int TOOL_SIZE = 18;
    private static final int TOOL_PAD = 1;
    static final double SUMMARY_SLOT_START_MS = 180.0;
    static final double SUMMARY_SLOT_STEP_MS = 480.0;

    enum Tool { ZOOM_IN, ZOOM_OUT, THEME, FIT }

    private int hoveredRound = -1;
    private double cachedCountryLat = Double.NaN;
    private double cachedCountryLon = Double.NaN;
    private String cachedCountryIso2 = null;

    int hoveredSummaryRound() {
        return hoveredRound;
    }

    void render(
            GuiGraphicsExtractor g, Font font, int mapX, int mapY, int mapW, int mapH,
            SoloMapCamera camera, State snapshot, RoundReveal reveal,
            boolean exploring, boolean marked, double guessLat, double guessLon,
            long pinPlacedNs, boolean isSummary, int selectedRound, double summaryElapsedMs,
            int mouseX, int mouseY, boolean allowHover, String lang
    ) {
        hoveredRound = -1;
        g.fill(mapX, mapY, mapX + mapW, mapY + mapH, UiTheme.bgInput());
        g.enableScissor(mapX + 1, mapY + 1, mapX + mapW - 1, mapY + mapH - 1);

        double worldPx = camera.worldPixels(mapW);
        double imgLeft = camera.imageLeft(mapX, mapW);
        double imgTop = camera.imageTop(mapY, mapW, mapH);
        double centerX = camera.viewCenterX(mapW);
        boolean wraps = camera.wraps();

        boolean fallbackVisible = OsmMapTiles.draw(g, mapX, mapY, mapW, mapH, imgLeft, imgTop, worldPx, wraps);
        if (fallbackVisible) {
            boolean darkMap = ClientUiConfig.darkMap();
            String hoveredCountryIso = null;
            if (exploring && allowHover && insideMap(mouseX, mouseY, mapX, mapY, mapW, mapH)
                    && !isOverAnyControl(mouseX, mouseY, mapX, mapY, mapW, mapH, false, font)) {
                double[] hovLatLon = camera.screenToLatLon(mouseX, mouseY, mapX, mapY, mapW, mapH);
                if (hovLatLon != null) {
                    hoveredCountryIso = OfflineCountryLocator.lookupIso2(hovLatLon[0], hovLatLon[1]);
                }
            }
            WorldMapLabels.draw(g, font, mapX, mapY, mapW, mapH, imgLeft, imgTop, worldPx, wraps,
                    darkMap, lang, hoveredCountryIso);
        }
        RoundResult result = displayedResult(snapshot, isSummary, selectedRound);

        if (result != null && reveal != null) {
            boolean bullseye = snapshot.config().mode() == GameMode.BULLSEYE;
            if (bullseye && result.hasGuess() && result.bullseyeRadiusMeters() > 0.0) {
                int cCol = reveal.answerVisible()
                        ? (result.points() > 0 ? UiTheme.success() : UiTheme.danger())
                        : UiTheme.accent();
                drawGeodesicCircle(g, camera, mapX, mapY, mapW, mapH,
                        result.guessLat(), result.guessLon(), result.bullseyeRadiusMeters(),
                        UiAnim.scaleAlpha(cCol, 0.16f), UiAnim.scaleAlpha(cCol, 0.88f));
            }
            if (snapshot.config().mode() == GameMode.LANDMARK_STREAK && reveal.answerVisible()) {
                int cCol = result.countryCorrect() ? UiTheme.success() : UiTheme.danger();
                drawGeodesicCircle(g, camera, mapX, mapY, mapW, mapH,
                        result.answerLat(), result.answerLon(), SoloMatch.LANDMARK_CITY_RADIUS_METERS,
                        UiAnim.scaleAlpha(cCol, 0.14f), UiAnim.scaleAlpha(cCol, 0.80f));
            }
            reveal.draw(g, font, mapX, mapY, mapW, mapH, imgLeft, imgTop, worldPx, centerX, lang);

            int gx = camera.mapX(result.guessLon(), mapX, mapW);
            int gy = camera.mapY(result.guessLat(), mapY, mapW, mapH);
            int ax = camera.mapX(result.answerLon(), mapX, mapW);
            int ay = camera.mapY(result.answerLat(), mapY, mapW, mapH) - reveal.markerLift();

            // Draw other participants' pins & lines in multiplayer reveal and per-round summary inspection
            if (reveal.answerVisible()) {
                drawMpRevealPins(g, font, mapX, mapY, mapW, mapH, camera, ax, ay, worldPx, isSummary ? selectedRound : -1);
            }

            UUID selfId = UiPlayerHeads.localPlayerId();
            Component selfName = Component.literal(UiPlayerHeads.localPlayerName(
                    Component.translatable("earthgps.solo.pin_guess").getString()));
            var mpSync = MpClientState.roundSync();
            int selfPinCol = (mpSync.duel() != null && mpSync.duel().active() && mpSync.duel().selfTeam() == 1)
                    ? SoloUnifiedLobbyView.TEAM_A_COLOR
                    : ((mpSync.duel() != null && mpSync.duel().active() && mpSync.duel().selfTeam() == 2)
                    ? SoloUnifiedLobbyView.TEAM_B_COLOR : UiTheme.accent());

            if (result.hasGuess()) {
                drawAvatarPin(g, gx, gy, selfId, selfPinCol, 1.0f);
            }
            if (reveal.answerVisible()) {
                int answerCol = bullseye
                        ? (result.points() > 0 ? UiTheme.success() : UiTheme.danger())
                        : RoundReveal.tierColor(result.points(), result.hasGuess());
                drawTeardropPin(g, ax, ay, answerCol, UiTheme.ICON.FLAG, 1.0f);
                drawSmartPairLabels(g, font, mapX, mapY, mapW, mapH,
                        result.hasGuess(), gx, gy, selfName, selfPinCol,
                        ax, ay, SoloResultsView.city(result), answerCol);
            } else if (result.hasGuess()) {
                drawSmartSingleLabel(g, font, mapX, mapY, mapW, mapH, gx, gy, selfName, selfPinCol);
            }
        } else if (isSummary) {
            drawOverviewRounds(g, font, mapX, mapY, mapW, mapH, camera, snapshot,
                    summaryElapsedMs, mouseX, mouseY, allowHover, lang);
        } else if (exploring) {
            if (ClientShopState.hasTimeZone()) {
                drawTimeZoneBand(g, font, mapX, mapY, mapW, mapH, camera,
                        ClientShopState.tzCenterLon(), ClientShopState.utcOffsetSeconds());
            }
            drawCoopLivePinsAndPings(g, font, mapX, mapY, mapW, mapH, camera);
            if (marked) {
                if (snapshot.config().mode() == GameMode.BULLSEYE) {
                    double rMeters = BullseyeRules.radiusMeters(snapshot.config().pool(), SoloRoundScreen.activeBullseyeTier());
                    var mpSync = MpClientState.roundSync();
                    int circleCol = UiTheme.accent();
                    if (mpSync.multiplayer() && mpSync.selfLockedIn()) {
                        circleCol = UiTheme.warning();
                    }
                    drawGeodesicCircle(g, camera, mapX, mapY, mapW, mapH,
                            guessLat, guessLon, rMeters,
                            UiAnim.scaleAlpha(circleCol, 0.14f), UiAnim.scaleAlpha(circleCol, 0.88f));
                }
                int px = camera.mapX(guessLon, mapX, mapW);
                int py = camera.mapY(guessLat, mapY, mapW, mapH);
                double sinceDrop = pinPlacedNs > 0 ? (System.nanoTime() - pinPlacedNs) / 1_000_000.0 : 500.0;
                double settle = Math.clamp(sinceDrop / 180.0, 0.0, 1.0);
                int lift = (int) Math.round(10.0 * (1.0 - settle) * (1.0 - settle));
                UUID selfId = UiPlayerHeads.localPlayerId();
                Component selfName = Component.literal(UiPlayerHeads.localPlayerName(
                        Component.translatable("earthgps.solo.pin_guess").getString()));
                drawAvatarPin(g, px, py - lift, selfId, UiTheme.accent(), 1.0f);
                drawSmartSingleLabel(g, font, mapX, mapY, mapW, mapH, px, py - lift, selfName, UiTheme.accent());
            }
        }

        renderTools(g, mapX, mapY, mapW, mouseX, mouseY, allowHover);
        if (isSummary && selectedRound >= 0) {
            renderBackToAllChip(g, font, mapX, mapY, mouseX, mouseY, allowHover);
        }
        int scaleW = renderScaleBar(g, font, mapX, mapY, mapW, mapH, camera, lang);
        renderAttributionPill(g, font, mapX, mapY, mapW, mapH, mouseX, mouseY, allowHover);
        if (exploring && marked) {
            renderPinInfoPill(g, font, mapX, mapY, mapW, mapH, snapshot.config(),
                    guessLat, guessLon, lang, scaleW, attributionWidth(font, mapW));
        }

        g.disableScissor();
        UiDraw.cutPanel(g, mapX, mapY, mapW, mapH, 0, UiTheme.borderOuter());
        UiDraw.cornerTicks(g, mapX, mapY, mapW, mapH, 5, UiAnim.scaleAlpha(UiTheme.accent(), 0.65f));
    }

    private void drawTimeZoneBand(GuiGraphicsExtractor g, Font font, int mapX, int mapY, int mapW, int mapH,
                                  SoloMapCamera camera, double centerLon, int utcOffsetSeconds) {
        double halfBandDeg = 9.5;
        double worldPx = camera.worldPixels(mapW);
        float ro = UiTheme.renderOpacity();
        int fillCol = UiAnim.scaleAlpha(SoloShopCardDraw.ACCENT_TIMEZONE, 0.14f * ro);
        int edgeCol = UiAnim.scaleAlpha(SoloShopCardDraw.ACCENT_TIMEZONE, 0.68f * ro);
        int[] shifts = camera.wraps() ? new int[]{-1, 0, 1} : new int[]{0};

        double x1Raw = camera.mapX(centerLon - halfBandDeg, mapX, mapW);
        double x2Raw = camera.mapX(centerLon + halfBandDeg, mapX, mapW);
        if (x2Raw < x1Raw) x2Raw += worldPx;

        String label = OpenMeteoClient.formatUtcOffset(utcOffsetSeconds);
        int pillW = font.width(label) + 10;

        for (int shift : shifts) {
            int bx1 = (int) Math.round(x1Raw + shift * worldPx);
            int bx2 = (int) Math.round(x2Raw + shift * worldPx);
            int cx1 = Math.max(mapX + 1, bx1);
            int cx2 = Math.min(mapX + mapW - 1, bx2);
            if (cx2 <= cx1) continue;
            g.fill(cx1, mapY + 1, cx2, mapY + mapH - 1, fillCol);
            if (bx1 >= mapX + 1 && bx1 < mapX + mapW - 1) {
                g.verticalLine(bx1, mapY + 1, mapY + mapH - 2, edgeCol);
            }
            if (bx2 >= mapX + 1 && bx2 < mapX + mapW - 1) {
                g.verticalLine(bx2, mapY + 1, mapY + mapH - 2, edgeCol);
            }
            int midX = (bx1 + bx2) / 2;
            int px = Math.clamp(midX - pillW / 2, mapX + 6, mapX + mapW - pillW - 6);
            int py = mapY + 6;
            UiDraw.cutPanel(g, px, py, pillW, 14,
                    UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.88f),
                    UiAnim.scaleAlpha(SoloShopCardDraw.ACCENT_TIMEZONE, 0.85f * ro));
            g.text(font, label, px + 5, py + 3, UiAnim.scaleAlpha(SoloShopCardDraw.ACCENT_TIMEZONE, ro), false);
        }
    }

    private void drawCoopLivePinsAndPings(GuiGraphicsExtractor g, Font font, int mapX, int mapY, int mapW, int mapH,
                                          SoloMapCamera camera) {
        var sync = MpClientState.roundSync();
        if (!sync.multiplayer()) return;
        for (LivePin lp : sync.livePins()) {
            int col = lp.bullseyeState() > 0 ? UiTheme.success()
                    : (lp.bullseyeState() < 0 ? UiTheme.danger() : lp.color());
            float alpha = lp.confirmed() ? 0.96f : 0.76f;
            if (lp.radiusMeters() > 0.0) {
                drawGeodesicCircle(g, camera, mapX, mapY, mapW, mapH,
                        lp.lat(), lp.lon(), lp.radiusMeters(),
                        UiAnim.scaleAlpha(col, lp.confirmed() ? 0.20f : 0.11f),
                        UiAnim.scaleAlpha(col, alpha));
            }
            int px = camera.mapX(lp.lon(), mapX, mapW);
            int py = camera.mapY(lp.lat(), mapY, mapW, mapH);
            drawAvatarPin(g, px, py, lp.playerId(), col, alpha);
            drawSmartSingleLabel(g, font, mapX, mapY, mapW, mapH, px, py, Component.literal(lp.playerName()), col);
        }
        long now = System.currentTimeMillis();
        for (MapPing ping : MpClientState.activePings()) {
            double age = (now - ping.createdAtMs()) / 4500.0;
            if (age < 0.0 || age > 1.0) continue;
            int px = camera.mapX(ping.lon(), mapX, mapW);
            int py = camera.mapY(ping.lat(), mapY, mapW, mapH);
            double wave1 = (age * 3.0) % 1.0;
            RoundReveal.drawRadarRing(g, px, py, wave1, ping.color(), 4.0, 26.0);
            RoundReveal.drawRadarRing(g, px, py, (wave1 + 0.5) % 1.0, ping.color(), 4.0, 26.0);
            g.fill(px - 2, py - 2, px + 3, py + 3, ping.color());
            if (age < 0.85) {
                drawSmartSingleLabel(g, font, mapX, mapY, mapW, mapH, px, py,
                        Component.literal(ping.senderName()), ping.color());
            }
        }
    }

    private void drawMpRevealPins(GuiGraphicsExtractor g, Font font, int mapX, int mapY, int mapW, int mapH,
                                  SoloMapCamera camera, int ax, int ay, double worldPx, int summaryRoundIndex) {
        var sync = MpClientState.roundSync();
        if (!sync.multiplayer()) return;
        List<PlayerStanding> list = summaryRoundIndex >= 0 ? sync.standingsForRound(summaryRoundIndex) : sync.standings();
        if (list.size() < 2) return;
        boolean duel = sync.duel() != null && sync.duel().active();
        Minecraft mc = Minecraft.getInstance();
        UUID selfId = mc.player != null ? mc.player.getUUID() : null;
        for (PlayerStanding st : list) {
            if (!st.hasGuess() || (selfId != null && selfId.equals(st.id()))) continue;
            int px = camera.mapX(st.guessLon(), mapX, mapW);
            int py = camera.mapY(st.guessLat(), mapY, mapW, mapH);
            double dx = ax - px;
            if (camera.wraps() && Math.abs(dx) > worldPx * 0.5) dx -= Math.copySign(worldPx, dx);
            int baseCol = duel && st.team() == 1 ? SoloUnifiedLobbyView.TEAM_A_COLOR
                    : (duel && st.team() == 2 ? SoloUnifiedLobbyView.TEAM_B_COLOR : st.color());
            int circleCol = st.bullseyeRadiusMeters() > 0.0
                    ? (st.roundPoints() > 0 ? UiTheme.success() : UiTheme.danger())
                    : baseCol;
            if (st.bullseyeRadiusMeters() > 0.0) {
                drawGeodesicCircle(g, camera, mapX, mapY, mapW, mapH,
                        st.guessLat(), st.guessLon(), st.bullseyeRadiusMeters(),
                        UiAnim.scaleAlpha(circleCol, 0.12f), UiAnim.scaleAlpha(circleCol, 0.85f));
            }
            RoundReveal.drawAnimatedArc(g, px, py, px + dx, ay, baseCol, 0.78f, 1.0, false);
            int pinCol = st.bullseyeRadiusMeters() > 0.0 ? circleCol : (st.bestTeamPin() ? 0xFFF4CC77 : baseCol);
            drawAvatarPin(g, px, py, st.id(), pinCol, 0.96f);
            drawSmartSingleLabel(g, font, mapX, mapY, mapW, mapH, px, py, Component.literal(st.name()), pinCol);
        }
    }

    private void drawOverviewRounds(GuiGraphicsExtractor g, Font font, int mapX, int mapY, int mapW, int mapH,
                                    SoloMapCamera camera, State snapshot, double summaryElapsedMs,
                                    int mouseX, int mouseY, boolean allowHover, String lang) {
        List<RoundResult> results = snapshot.results();
        boolean isStreak = snapshot.config().mode().isStreakMode();
        double worldPx = camera.worldPixels(mapW);

        // Hover hit detection on already-landed pins (both answer pins and guess pins)
        if (allowHover && insideMap(mouseX, mouseY, mapX, mapY, mapW, mapH)
                && !isOverAnyControl(mouseX, mouseY, mapX, mapY, mapW, mapH, false, font)) {
            double bestDist = 13.0;
            for (int i = 0; i < results.size(); i++) {
                double slotStart = SUMMARY_SLOT_START_MS + i * SUMMARY_SLOT_STEP_MS;
                double tTarget = Math.clamp((summaryElapsedMs - (slotStart + 360.0)) / 180.0, 0.0, 1.0);
                if (tTarget < 0.5) continue;
                RoundResult r = results.get(i);
                int px = camera.mapX(r.answerLon(), mapX, mapW);
                int py = camera.mapY(r.answerLat(), mapY, mapW, mapH);
                double d = Math.hypot(mouseX - px, mouseY - (py - 8));
                if (d < bestDist) {
                    bestDist = d;
                    hoveredRound = i;
                }
                if (r.hasGuess()) {
                    int gx = camera.mapX(r.guessLon(), mapX, mapW);
                    int gy = camera.mapY(r.guessLat(), mapY, mapW, mapH);
                    double dg = Math.hypot(mouseX - gx, mouseY - gy);
                    if (dg < bestDist) {
                        bestDist = dg;
                        hoveredRound = i;
                    }
                }
            }
        }

        // Pass 1: Player guess markers + animated flying geodesic arcs
        for (int i = 0; i < results.size(); i++) {
            RoundResult r = results.get(i);
            if (!r.hasGuess()) continue;
            double slotStart = SUMMARY_SLOT_START_MS + i * SUMMARY_SLOT_STEP_MS;
            double tGuess = Math.clamp((summaryElapsedMs - slotStart) / 140.0, 0.0, 1.0);
            if (tGuess <= 0.005) continue;

            double rawArc = Math.clamp((summaryElapsedMs - (slotStart + 70.0)) / 300.0, 0.0, 1.0);
            double tArc = rawArc * rawArc * (3.0 - 2.0 * rawArc);
            boolean isHov = hoveredRound == i;
            boolean dimmed = hoveredRound >= 0 && !isHov;
            float alpha = dimmed ? 0.25f : (isHov ? 0.98f : 0.72f);
            int col = isStreak ? (r.countryCorrect() ? UiTheme.success() : UiTheme.danger())
                    : RoundReveal.tierColor(r.points(), true);

            int gx = camera.mapX(r.guessLon(), mapX, mapW);
            int gy = camera.mapY(r.guessLat(), mapY, mapW, mapH);
            int ax = camera.mapX(r.answerLon(), mapX, mapW);
            int ay = camera.mapY(r.answerLat(), mapY, mapW, mapH);
            double dx = ax - gx;
            if (camera.wraps() && Math.abs(dx) > worldPx * 0.5) {
                dx -= Math.copySign(worldPx, dx);
            }

            if (tArc > 0.005) {
                RoundReveal.drawAnimatedArc(g, gx, gy, gx + dx, ay, col, alpha, tArc, tArc < 1.0);
            }
            drawSummaryGuessPin(g, gx, gy, UiTheme.accent(), (float) tGuess, isHov, dimmed);
        }

        // Pass 2: Target numbered pins + radar ripples
        for (int i = 0; i < results.size(); i++) {
            double slotStart = SUMMARY_SLOT_START_MS + i * SUMMARY_SLOT_STEP_MS;
            double sinceTarget = summaryElapsedMs - (slotStart + 360.0);
            double tTarget = Math.clamp(sinceTarget / 180.0, 0.0, 1.0);
            if (tTarget <= 0.005) continue;

            RoundResult r = results.get(i);
            int px = camera.mapX(r.answerLon(), mapX, mapW);
            int py = camera.mapY(r.answerLat(), mapY, mapW, mapH);
            int col = isStreak ? (r.countryCorrect() ? UiTheme.success() : UiTheme.danger())
                    : RoundReveal.tierColor(r.points(), r.hasGuess());
            boolean isHov = hoveredRound == i;
            boolean dimmed = hoveredRound >= 0 && !isHov;

            double ringT = sinceTarget / 520.0;
            if (ringT > 0.0 && ringT < 1.0) {
                RoundReveal.drawRadarRing(g, px, py, ringT, col, 4.0, 18.0);
            }
            int lift = (int) Math.round(10.0 * (1.0 - tTarget) * (1.0 - tTarget));
            float pinAlpha = dimmed ? 0.50f : (float) Math.clamp(tTarget * 1.35, 0.0, 1.0);
            drawNumberedPin(g, font, px, py - lift, i + 1, col, isHov, pinAlpha);
        }

        if (hoveredRound >= 0) {
            RoundResult hr = results.get(hoveredRound);
            int px = camera.mapX(hr.answerLon(), mapX, mapW);
            int py = camera.mapY(hr.answerLat(), mapY, mapW, mapH);
            int col = RoundReveal.tierColor(hr.points(), hr.hasGuess());
            String dist = hr.hasGuess() ? (" · " + DistanceCalculator.formatLocalized(hr.meters(), lang)) : "";
            Component label = Component.literal("#" + (hoveredRound + 1) + " ")
                    .append(SoloResultsView.city(hr))
                    .append(dist + " · " + hr.points());
            drawSmartSingleLabel(g, font, mapX, mapY, mapW, mapH, px, py, label, col);
        }
    }

    private static void drawSummaryGuessPin(GuiGraphicsExtractor g, int x, int y, int accent,
                                            float popT, boolean hovered, boolean dimmed) {
        float alpha = dimmed ? 0.35f : (float) Math.clamp(popT * 1.4f, 0.0, 1.0);
        int lift = (int) Math.round(6.0 * (1.0 - popT) * (1.0 - popT));
        int py = y - lift;
        int size = 8;
        int bx = x - size / 2;
        int by = py - size / 2;
        int rim = hovered ? UiTheme.textPrimary() : UiTheme.borderOuter();
        int fill = hovered ? UiTheme.bgButtonHover() : UiTheme.bgWindow();
        UiDraw.cutPanel(g, bx, by, size, size,
                UiAnim.scaleAlpha(fill, 0.96f * alpha),
                UiAnim.scaleAlpha(rim, alpha));
        g.fill(x - 1, py - 1, x + 1, py + 1, UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha));
    }

    /** Unified crisp tapered 5 -> 3 -> 1 px pin pointer stem shared across all map pins. */
    private static void drawPinStem(GuiGraphicsExtractor g, int x, int y, int halo, int rimAlpha) {
        g.fill(x - 2, y - 4, x + 3, y - 2, halo);
        g.fill(x - 1, y - 4, x + 2, y - 2, rimAlpha);
        g.fill(x - 1, y - 2, x + 2, y - 1, halo);
        g.fill(x, y - 2, x + 1, y, rimAlpha);
    }

    private static void drawAvatarPin(GuiGraphicsExtractor g, int x, int y, UUID playerId, int accent, float alpha) {
        int halo = UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.96f * alpha);
        int rim = UiAnim.scaleAlpha(accent, alpha);
        drawPinStem(g, x, y, halo, rim);

        int bx = x - 8;
        int by = y - 21;
        UiDraw.cutPanel(g, bx, by, 17, 17, halo, rim);
        UiPlayerHeads.drawHead(g, playerId, bx + 2, by + 2, 13, 0, alpha);
    }

    private static void drawTeardropPin(GuiGraphicsExtractor g, int x, int y, int accent, UiTheme.ICON icon, float alpha) {
        int halo = UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.96f * alpha);
        int fill = UiAnim.scaleAlpha(UiColors.mix(UiTheme.bgWindow(), accent, 0.28f), 0.96f * alpha);
        int rim = UiAnim.scaleAlpha(accent, alpha);
        int ink = UiAnim.scaleAlpha(UiTheme.textPrimary(), alpha);
        drawPinStem(g, x, y, halo, rim);

        int bx = x - 8;
        int by = y - 21;
        UiDraw.cutPanel(g, bx, by, 17, 17, halo, rim);
        UiDraw.cutPanel(g, bx + 1, by + 1, 15, 15, fill, 0);
        UiDraw.icon(g, icon, bx + 3, by + 3, 11, ink);
    }

    private static void drawNumberedPin(GuiGraphicsExtractor g, Font font, int x, int y, int number,
                                        int accent, boolean hovered, float alpha) {
        int w = 15;
        int h = 15;
        int bx = x - 7;
        int by = y - h - 4;
        int bg = hovered
                ? UiColors.mix(UiTheme.bgWindow(), accent, 0.38f)
                : UiColors.mix(UiTheme.bgWindow(), accent, 0.14f);
        int rim = hovered ? accent : UiAnim.scaleAlpha(accent, 0.78f);
        int halo = UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.96f * alpha);
        int rimAlpha = UiAnim.scaleAlpha(rim, alpha);
        drawPinStem(g, x, y, halo, rimAlpha);

        UiDraw.cutPanel(g, bx, by, w, h, UiAnim.scaleAlpha(bg, alpha), rimAlpha);
        String txt = Integer.toString(number);
        int glyphW = Math.max(1, font.width(txt) - 1);
        int textX = bx + (w - glyphW) / 2;
        int textY = by + (h - 7) / 2;
        g.text(font, txt, textX, textY,
                UiAnim.scaleAlpha(hovered ? UiTheme.textPrimary() : accent, alpha), false);
    }

    private static void drawSmartSingleLabel(GuiGraphicsExtractor g, Font font, int mapX, int mapY, int mapW, int mapH,
                                             int px, int py, Component text, int accent) {
        int[] box = placeLabelBox(font, text, px, py, mapX, mapY, mapW, mapH, null);
        drawPillLabel(g, font, box[0], box[1], box[2], box[3], text, accent);
    }

    private static void drawSmartPairLabels(GuiGraphicsExtractor g, Font font, int mapX, int mapY, int mapW, int mapH,
                                            boolean hasFirst, int x1, int y1, Component t1, int col1,
                                            int x2, int y2, Component t2, int col2) {
        int[] box2 = placeLabelBox(font, t2, x2, y2, mapX, mapY, mapW, mapH, null);
        drawPillLabel(g, font, box2[0], box2[1], box2[2], box2[3], t2, col2);
        if (hasFirst) {
            int[] box1 = placeLabelBox(font, t1, x1, y1, mapX, mapY, mapW, mapH, box2);
            drawPillLabel(g, font, box1[0], box1[1], box1[2], box1[3], t1, col1);
        }
    }

    private static int[] placeLabelBox(Font font, Component text, int px, int py,
                                       int mapX, int mapY, int mapW, int mapH, int[] avoid) {
        String s = text.getString();
        int maxTextW = Math.max(40, mapW - 44);
        String clipped = font.plainSubstrByWidth(s, maxTextW);
        int w = font.width(clipped) + 10;
        int h = 13;
        int minX = mapX + 6;
        int maxX = mapX + mapW - w - 6;
        int minY = mapY + 6;
        int maxY = mapY + mapH - h - 20;

        int[][] candidates = {
                {px + 12, py - 19},
                {px - w - 12, py - 19},
                {px - w / 2, py - 37},
                {px - w / 2, py + 5},
                {px + 12, py - 4},
                {px - w - 12, py - 4}
        };

        int toolX = toolPillX(mapX, mapW) - 2;
        int toolY = toolPillY(mapY) - 2;
        int toolW = TOOL_SIZE + TOOL_PAD * 2 + 4;
        int toolH = Tool.values().length * TOOL_SIZE + TOOL_PAD * 2 + 4;

        int bestX = Math.clamp(candidates[0][0], minX, maxX);
        int bestY = Math.clamp(candidates[0][1], minY, maxY);
        int bestScore = Integer.MAX_VALUE;
        for (int[] c : candidates) {
            int cx = Math.clamp(c[0], minX, maxX);
            int cy = Math.clamp(c[1], minY, maxY);
            int score = Math.abs(cx - c[0]) + Math.abs(cy - c[1]);
            if (avoid != null && rectsOverlap(cx - 2, cy - 2, w + 4, h + 4, avoid[0], avoid[1], avoid[2], avoid[3])) {
                score += 1000;
            }
            if (rectsOverlap(cx, cy, w, h, toolX, toolY, toolW, toolH)) {
                score += 800;
            }
            if (rectsOverlap(cx, cy, w, h, px - 10, py - 23, 20, 24)) {
                score += 500;
            }
            if (score < bestScore) {
                bestScore = score;
                bestX = cx;
                bestY = cy;
            }
        }
        return new int[]{bestX, bestY, w, h};
    }

    private static void drawPillLabel(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, Component text, int accent) {
        String clipped = font.plainSubstrByWidth(text.getString(), Math.max(8, w - 10));
        UiDraw.cutPanel(g, x, y, w, h, UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.94f), UiAnim.scaleAlpha(accent, 0.85f));
        g.text(font, clipped, x + 5, y + 3, UiTheme.textPrimary(), false);
    }

    private void renderTools(GuiGraphicsExtractor g, int mapX, int mapY, int mapW, int mouseX, int mouseY, boolean allowHover) {
        Tool[] tools = Tool.values();
        int px = toolPillX(mapX, mapW);
        int py = toolPillY(mapY);
        int pillW = TOOL_SIZE + TOOL_PAD * 2;
        int pillH = tools.length * TOOL_SIZE + TOOL_PAD * 2;
        boolean dark = ClientUiConfig.darkMap();

        UiDraw.cutPanel(g, px, py, pillW, pillH,
                UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.88f),
                UiAnim.scaleAlpha(UiTheme.borderOuter(), 0.82f));

        for (int i = 0; i < tools.length; i++) {
            int cx = px + TOOL_PAD;
            int cy = py + TOOL_PAD + i * TOOL_SIZE;
            if (i > 0) {
                g.horizontalLine(cx + 2, cx + TOOL_SIZE - 3, cy, UiAnim.scaleAlpha(UiTheme.borderSubtle(), 0.70f));
            }
            boolean hovered = allowHover && isOver(mouseX, mouseY, cx, cy, TOOL_SIZE, TOOL_SIZE);
            boolean pressed = hovered && UiCursor.isLeftMouseDown();
            if (hovered) {
                UiCursor.requestPointer();
                int accent = tools[i] == Tool.THEME ? UiTheme.warning() : UiTheme.accent();
                int cellBg = pressed
                        ? UiAnim.scaleAlpha(accent, 0.30f)
                        : UiAnim.scaleAlpha(UiTheme.textPrimary(), 0.13f);
                g.fill(cx + 1, cy + (i == 0 ? 1 : 1), cx + TOOL_SIZE - 1, cy + TOOL_SIZE - 1, cellBg);
            }
            UiTheme.ICON icon = switch (tools[i]) {
                case ZOOM_IN -> UiTheme.ICON.PLUS;
                case ZOOM_OUT -> UiTheme.ICON.MINUS;
                case THEME -> dark ? UiTheme.ICON.SUN : UiTheme.ICON.MOON;
                case FIT -> UiTheme.ICON.TARGET;
            };
            int idleCol = UiAnim.lerpArgb(UiTheme.textMuted(), UiTheme.textPrimary(), 0.55f);
            int iconCol = hovered
                    ? (tools[i] == Tool.THEME ? UiTheme.warning() : UiTheme.textPrimary())
                    : idleCol;
            UiDraw.icon(g, icon, cx + 3, cy + 3, 12, iconCol);
        }
    }

    private void renderBackToAllChip(GuiGraphicsExtractor g, Font font, int mapX, int mapY,
                                      int mouseX, int mouseY, boolean allowHover) {
        Component label = Component.translatable("earthgps.solo.map.all_rounds");
        int w = backChipWidth(font);
        int x = mapX + 6;
        int y = mapY + 6;
        boolean hovered = allowHover && isOver(mouseX, mouseY, x, y, w, TOOL_SIZE);
        boolean pressed = hovered && UiCursor.isLeftMouseDown();
        UiButtonPainter.inlineButton(g, x, y, w, TOOL_SIZE, UiTheme.accent(), hovered, pressed, true);
        int ink = hovered ? UiTheme.textPrimary() : UiTheme.textMuted();
        UiDraw.icon(g, UiTheme.ICON.BACK, x + 4, y + 3, 12, ink);
        g.text(font, label, x + 19, y + 5, ink, false);
    }

    private int renderScaleBar(GuiGraphicsExtractor g, Font font, int mapX, int mapY, int mapW, int mapH,
                               SoloMapCamera camera, String lang) {
        double mpp = camera.metersPerPixel(mapW, mapH);
        int maxBarPx = Math.min(80, Math.max(32, mapW / 5));
        double rawMeters = mpp * maxBarPx;
        double niceMeters = niceDistance(rawMeters);
        int barPx = Math.clamp((int) Math.round(niceMeters / mpp), 22, maxBarPx);
        String label = formatScaleLabel(niceMeters, lang);
        int pillW = Math.max(barPx + 12, font.width(label) + 12);
        int pillH = 16;
        int px = mapX + 6;
        int py = mapY + mapH - pillH - 6;
        if (pillW + attributionWidth(font, mapW) + 20 > mapW) {
            py -= attributionHeight(font, mapW) + 5;
        }
        UiDraw.cutPanel(g, px, py, pillW, pillH,
                UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.86f),
                UiAnim.scaleAlpha(UiTheme.borderOuter(), 0.78f));
        g.text(font, label, px + 6, py + 2, UiTheme.textPrimary(), false);
        int bx = px + 6;
        int by = py + 12;
        int lineCol = UiTheme.textMuted();
        g.horizontalLine(bx, bx + barPx - 1, by, lineCol);
        g.verticalLine(bx, by - 2, by, lineCol);
        g.verticalLine(bx + barPx - 1, by - 2, by, lineCol);
        return pillW;
    }

    private static void drawGeodesicCircle(GuiGraphicsExtractor g, SoloMapCamera camera,
                                           int mapX, int mapY, int mapW, int mapH,
                                           double lat, double lon, double radiusMeters,
                                           int fillCol, int strokeCol) {
        double worldPx = camera.worldPixels(mapW);
        double cosLat = Math.max(0.15, Math.cos(Math.toRadians(lat)));
        double radiusPx = worldPx * radiusMeters / (40_075_017.0 * cosLat);
        if (radiusPx < 2.0 || radiusPx > 4000.0) return;

        int cx = camera.mapX(lon, mapX, mapW);
        int cy = camera.mapY(lat, mapY, mapW, mapH);
        int rInt = (int) Math.round(radiusPx);
        int rFill = Math.min(rInt, Math.max(mapW, mapH));
        for (int dy = -rFill; dy <= rFill; dy++) {
            int sy = cy + dy;
            if (sy < mapY + 1 || sy >= mapY + mapH - 1) continue;
            int halfW = (int) Math.floor(Math.sqrt(Math.max(0.0, radiusPx * radiusPx - dy * (double) dy)));
            if (halfW <= 0) continue;
            int sx0 = Math.max(mapX + 1, cx - halfW);
            int sx1 = Math.min(mapX + mapW - 1, cx + halfW + 1);
            if (sx1 > sx0) {
                g.fill(sx0, sy, sx1, sy + 1, fillCol);
            }
        }
        int steps = Math.clamp((int) Math.round(radiusPx * 2.5), 24, 180);
        for (int i = 0; i < steps; i++) {
            double ang = (2.0 * Math.PI * i) / steps;
            int px = cx + (int) Math.round(Math.cos(ang) * radiusPx);
            int py = cy + (int) Math.round(Math.sin(ang) * radiusPx);
            if (px < mapX + 1 || px >= mapX + mapW - 1 || py < mapY + 1 || py >= mapY + mapH - 1) continue;
            g.fill(px, py, px + 2, py + 2, strokeCol);
        }
    }

    private void renderPinInfoPill(GuiGraphicsExtractor g, Font font, int mapX, int mapY, int mapW, int mapH,
                                   com.earthgps.net.SoloRoundPayloads.MatchConfig cfg,
                                   double guessLat, double guessLon, String lang,
                                   int leftReserveW, int rightReserveW) {
        int leftLimit = mapX + 6 + leftReserveW + 8;
        int rightLimit = mapX + mapW - 6 - rightReserveW - 8;
        int maxPillW = rightLimit - leftLimit;
        boolean stacked = maxPillW < 54;
        if (stacked) {
            leftLimit = mapX + 6;
            rightLimit = mapX + mapW - 6;
            maxPillW = rightLimit - leftLimit;
        }

        GameMode mode = cfg.mode();
        UiTheme.ICON icon;
        int iconCol;
        String text;
        if (mode == GameMode.BULLSEYE) {
            int tier = SoloRoundScreen.activeBullseyeTier();
            double rMeters = BullseyeRules.radiusMeters(cfg.pool(), tier);
            int pts = BullseyeRules.pointsForTier(tier);
            icon = UiTheme.ICON.TARGET;
            iconCol = UiTheme.accent();
            text = BullseyeRules.formatRadius(rMeters, lang) + " · " + SoloResultsView.format(pts, lang);
        } else if (mode.isStreakMode()) {
            if (guessLat != cachedCountryLat || guessLon != cachedCountryLon) {
                cachedCountryLat = guessLat;
                cachedCountryLon = guessLon;
                cachedCountryIso2 = OfflineCountryLocator.lookupIso2(guessLat, guessLon);
            }
            if (cachedCountryIso2 != null) {
                icon = UiTheme.ICON.FLAG;
                iconCol = UiTheme.accent();
                text = OfflineCountryLocator.localizedCountryName(cachedCountryIso2, lang);
            } else {
                icon = UiTheme.ICON.MAP_PIN;
                iconCol = UiTheme.warning();
                text = Component.translatable("earthgps.solo.map.no_country").getString();
            }
        } else {
            icon = UiTheme.ICON.MAP_PIN;
            iconCol = UiTheme.success();
            text = String.format(Locale.US, "%.3f°, %.3f°", guessLat, guessLon);
        }

        String clipped = font.plainSubstrByWidth(text, Math.max(24, maxPillW - 24));
        int pillW = Math.min(maxPillW, 24 + font.width(clipped));
        int pillH = 16;
        int px = mapX + (mapW - pillW) / 2;
        px = Math.clamp(px, leftLimit, rightLimit - pillW);
        int py = mapY + mapH - pillH - 6;
        if (stacked) py -= attributionHeight(font, mapW) + 26;

        UiDraw.cutPanel(g, px, py, pillW, pillH,
                UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.88f),
                UiAnim.scaleAlpha(UiTheme.borderOuter(), 0.82f));
        UiDraw.icon(g, icon, px + 5, py + 2, 12, iconCol);
        g.text(font, clipped, px + 19, py + 4, UiTheme.textPrimary(), false);
    }

    private void renderAttributionPill(GuiGraphicsExtractor g, Font font, int mapX, int mapY, int mapW, int mapH,
                                       int mouseX, int mouseY, boolean allowHover) {
        int w = attributionWidth(font, mapW);
        int h = attributionHeight(font, mapW);
        int x = attributionX(mapX, mapW, font);
        int y = attributionY(mapY, mapH, font, mapW);
        boolean hovered = allowHover && isOver(mouseX, mouseY, x, y, w, h);
        if (hovered) UiCursor.requestPointer();
        UiDraw.cutPanel(g, x, y, w, h,
                UiAnim.scaleAlpha(UiTheme.bgWindow(), hovered ? 0.94f : 0.78f),
                UiAnim.scaleAlpha(hovered ? UiTheme.borderHover() : UiTheme.borderSubtle(), 0.75f));
        int textY = y + 3;
        for (var line : font.split(Component.literal(mapAttribution()), Math.max(1, w - 10))) {
            g.text(font, line, x + 5, textY, hovered ? UiTheme.textPrimary() : UiTheme.textMuted(), false);
            textY += 10;
        }
    }

    Tool toolAt(double mx, double my, int mapX, int mapY, int mapW) {
        int cx = toolPillX(mapX, mapW) + TOOL_PAD;
        int topY = toolPillY(mapY) + TOOL_PAD;
        Tool[] tools = Tool.values();
        for (int i = 0; i < tools.length; i++) {
            if (isOver(mx, my, cx, topY + i * TOOL_SIZE, TOOL_SIZE, TOOL_SIZE)) {
                return tools[i];
            }
        }
        return null;
    }

    boolean isOverBackChip(double mx, double my, int mapX, int mapY, Font font) {
        return isOver(mx, my, mapX + 6, mapY + 6, backChipWidth(font), TOOL_SIZE);
    }

    boolean isOverAttribution(double mx, double my, int mapX, int mapY, int mapW, int mapH, Font font) {
        return isOver(mx, my, attributionX(mapX, mapW, font), attributionY(mapY, mapH, font, mapW),
                attributionWidth(font, mapW), attributionHeight(font, mapW));
    }

    boolean isOverAnyControl(double mx, double my, int mapX, int mapY, int mapW, int mapH,
                             boolean showBackChip, Font font) {
        return toolAt(mx, my, mapX, mapY, mapW) != null
                || (showBackChip && isOverBackChip(mx, my, mapX, mapY, font))
                || isOverAttribution(mx, my, mapX, mapY, mapW, mapH, font);
    }

    int summaryRoundAt(double mx, double my, int mapX, int mapY, int mapW, int mapH,
                       SoloMapCamera camera, List<RoundResult> results) {
        int best = -1;
        double bestDist = 13.0;
        for (int i = 0; i < results.size(); i++) {
            RoundResult r = results.get(i);
            int px = camera.mapX(r.answerLon(), mapX, mapW);
            int py = camera.mapY(r.answerLat(), mapY, mapW, mapH);
            double d = Math.hypot(mx - px, my - (py - 8));
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
            if (r.hasGuess()) {
                int gx = camera.mapX(r.guessLon(), mapX, mapW);
                int gy = camera.mapY(r.guessLat(), mapY, mapW, mapH);
                double dg = Math.hypot(mx - gx, my - gy);
                if (dg < bestDist) {
                    bestDist = dg;
                    best = i;
                }
            }
        }
        return best;
    }

    static Component toolTooltip(Tool tool) {
        return switch (tool) {
            case ZOOM_IN -> Component.translatable("earthgps.solo.map.zoom_in");
            case ZOOM_OUT -> Component.translatable("earthgps.solo.map.zoom_out");
            case THEME -> Component.translatable(ClientUiConfig.darkMap()
                    ? "earthgps.solo.map.theme_light" : "earthgps.solo.map.theme_dark");
            case FIT -> Component.translatable("earthgps.solo.map.fit");
        };
    }

    private static int toolPillX(int mapX, int mapW) { return mapX + mapW - (TOOL_SIZE + TOOL_PAD * 2) - 6; }
    private static int toolPillY(int mapY) { return mapY + 6; }
    private static int backChipWidth(Font font) {
        return 24 + font.width(Component.translatable("earthgps.solo.map.all_rounds"));
    }
    private static int attributionWidth(Font font, int mapW) { return Math.min(font.width(mapAttribution()) + 10, Math.max(11, mapW - 12)); }
    private static int attributionHeight(Font font, int mapW) {
        return font.split(Component.literal(mapAttribution()), Math.max(1, attributionWidth(font, mapW) - 10)).size() * 10 + 6;
    }
    private static int attributionX(int mapX, int mapW, Font font) { return mapX + mapW - attributionWidth(font, mapW) - 6; }
    private static int attributionY(int mapY, int mapH, Font font, int mapW) { return mapY + mapH - attributionHeight(font, mapW) - 6; }

    private static RoundResult displayedResult(State snapshot, boolean isSummary, int selectedRound) {
        if (snapshot.phase() == Phase.RESULT && !snapshot.results().isEmpty()) {
            return snapshot.results().getLast();
        }
        return isSummary && selectedRound >= 0 && selectedRound < snapshot.results().size()
                ? snapshot.results().get(selectedRound) : null;
    }

    private static boolean insideMap(double x, double y, int mapX, int mapY, int mapW, int mapH) {
        return x >= mapX && x < mapX + mapW && y >= mapY && y < mapY + mapH;
    }

    private static boolean isOver(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static boolean rectsOverlap(int x1, int y1, int w1, int h1, int x2, int y2, int w2, int h2) {
        return x1 < x2 + w2 && x1 + w1 > x2 && y1 < y2 + h2 && y1 + h1 > y2;
    }

    private static double niceDistance(double meters) {
        if (meters <= 10.0) return 10.0;
        double pow = Math.pow(10.0, Math.floor(Math.log10(meters)));
        double norm = meters / pow;
        double step = norm >= 5.0 ? 5.0 : norm >= 2.0 ? 2.0 : 1.0;
        return step * pow;
    }

    private static String formatScaleLabel(double meters, String lang) {
        String language = LangBundle.normalizeLang(lang);
        if (meters >= 1000.0) {
            int km = (int) Math.round(meters / 1000.0);
            return km + " " + BUNDLE.template(language, "earthgps.unit.km");
        }
        return ((int) Math.round(meters)) + " " + BUNDLE.template(language, "earthgps.unit.m");
    }
}
