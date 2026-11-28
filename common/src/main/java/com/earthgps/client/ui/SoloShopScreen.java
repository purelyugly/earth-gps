package com.earthgps.client.ui;

import com.earthgps.client.ClientAtmosphere;
import com.earthgps.client.ClientKeybinds;
import com.earthgps.client.ClientShopState;
import com.earthgps.http.OpenMeteoClient;
import com.earthgps.net.SoloRoundPayloads.ExpandDir;
import com.earthgps.net.SoloRoundPayloads.ExpandStatus;
import com.earthgps.net.SoloRoundPayloads.MatchConfig;
import com.earthgps.net.SoloRoundPayloads.State;
import com.earthgps.net.SoloShopPayloads.Buy;
import com.earthgps.net.SoloShopPayloads.ShopItem;
import com.earthgps.net.SoloShopPayloads.Sync;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.solo.SoloMatch;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Master-Detail GeoGuessing Field Intel & Territory Expansion Shop screen.
 */
final class SoloShopScreen extends AnimatedScreen {
    private static final int HEADER_H = 30;
    private static final int FOOTER_H = 30;
    private static final int OUTER_PAD = 10;
    private static final int RAIL_GAP = 8;

    private enum Entry {
        EXPAND(SoloShopCardDraw.ACCENT_EXPAND, UiTheme.ICON.MAP, "expand"),
        CLIMATE(SoloShopCardDraw.ACCENT_CLIMATE, UiTheme.ICON.SUN, "climate"),
        ROADS(SoloShopCardDraw.ACCENT_ROADS, UiTheme.ICON.BUS, "roads"),
        TIMEZONE(SoloShopCardDraw.ACCENT_TIMEZONE, UiTheme.ICON.CLOCK, "tz");

        final int accent;
        final UiTheme.ICON icon;
        final String key;

        Entry(int accent, UiTheme.ICON icon, String key) {
            this.accent = accent;
            this.icon = icon;
            this.key = key;
        }
    }

    private record HitZone(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final SoloRoundScreen parent;
    private final UiMotionStore motion = new UiMotionStore();
    private final List<FlatButton> flatButtons = new ArrayList<>();
    private final List<HitZone> navZones = new ArrayList<>();

    private Entry selectedEntry = Entry.EXPAND;
    private ExpandDir selectedDir = ExpandDir.NORTH;
    private boolean dirPicked = false;

    private float railScroll;
    private float railTargetScroll;
    private float railMaxScroll;

    private int left, top, panelW, panelH;
    private int railX, railY, railW, railH;
    private int detX, detY, detW, detH;

    private FlatButton activeActionBtn;

    SoloShopScreen(SoloRoundScreen parent) {
        super(txt("title"));
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void renderUnderlay(GuiGraphicsExtractor g, float partialTick, float visibility) {
        UiBlur.renderMenuBlur(g, parent != null ? 1.0f : visibility);
    }

    @Override
    public void tick() {
        super.tick();
        if (!SoloRoundScreen.isExploring() || !ClientShopState.isShopEnabled()) {
            onClose();
        }
    }

    void refreshFromState() {
        rebuildWidgets();
    }

    @Override
    protected void init() {
        flatButtons.clear();
        activeActionBtn = null;

        if (minecraft.player != null && !dirPicked) {
            selectedDir = cardinalFromYaw(minecraft.player.getYRot());
        }

        panelW = Math.min(448, width - 16);
        panelH = Math.min(286, height - 16);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;

        int contentY = top + HEADER_H + 8;
        int contentH = panelH - HEADER_H - FOOTER_H - 16;
        railW = Math.clamp(Math.round(panelW * 0.34f), 144, 164);
        railX = left + OUTER_PAD;
        railY = contentY;
        railH = contentH;

        detX = railX + railW + RAIL_GAP;
        detY = contentY;
        detW = panelW - OUTER_PAD * 2 - railW - RAIL_GAP;
        detH = contentH;

        addFlat(new FlatButton(left + panelW - 22, top + 7, 16, 16, Component.empty(), this::onClose)
                .icon(UiTheme.ICON.CLOSE, 10)
                .hoverNote(Component.translatable("earthgps.area_menu.cancel")));

        initDetailControls();

        int footerBtnY = top + panelH - FOOTER_H + 5;
        String mapKey = ClientKeybinds.openHubKeyLabel().getString();
        Component mapBtnTxt = txt("btn_map", mapKey);
        int mapW = Math.max(88, font.width(mapBtnTxt) + 24);
        addFlat(new FlatButton(left + OUTER_PAD, footerBtnY, mapW, 20, mapBtnTxt, this::openRoundMap)
                .icon(UiTheme.ICON.MAP, 11).accent(UiTheme::accent));
    }

    private void initDetailControls() {
        State st = SoloRoundScreen.activeState();
        Sync sync = ClientShopState.sync();
        int btnX = detX + 10;
        int btnW = detW - 20;
        int btnY = detY + detH - 30;

        switch (selectedEntry) {
            case EXPAND -> {
                if (!SoloMatch.supportsExpansion(st.config()) || st.expandStatus() != ExpandStatus.IDLE) return;
                int cell = 26;
                int gap = 3;
                int padX = detX + 14;
                int padY = detY + 42;
                addDirBtn(ExpandDir.NORTH, padX + cell + gap, padY, UiTheme.ICON.ARROW_UP);
                addDirBtn(ExpandDir.WEST, padX, padY + cell + gap, UiTheme.ICON.ARROW_LEFT);
                addDirBtn(ExpandDir.EAST, padX + (cell + gap) * 2, padY + cell + gap, UiTheme.ICON.ARROW_RIGHT);
                addDirBtn(ExpandDir.SOUTH, padX + cell + gap, padY + (cell + gap) * 2, UiTheme.ICON.ARROW_DOWN);

                boolean canBuy = SoloRoundScreen.canExpandNow();
                Component buyLbl = txt("btn_buy", expandCostBadge(st.config()));
                activeActionBtn = addFlat(new FlatButton(btnX, btnY, btnW, 20, buyLbl, () -> {
                    if (!SoloRoundScreen.canExpandNow()) return;
                    minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.1f));
                    SoloRoundScreen.sendExpandFromShop(selectedDir);
                    onClose();
                }).icon(UiTheme.ICON.COINS, 11).accent(SoloShopCardDraw.ACCENT_EXPAND).primary(canBuy));
                activeActionBtn.active = canBuy;
                activeActionBtn.hoverNote(SoloRoundScreen.expandStatusTip());
            }
            case CLIMATE -> initIntelBuy(ShopItem.CLIMATE, btnX, btnY, btnW);
            case ROADS -> initIntelBuy(ShopItem.ROADS, btnX, btnY, btnW);
            case TIMEZONE -> {
                if (ShopItem.TIMEZONE.isPurchased(sync.purchasedMask())) {
                    addFlat(new FlatButton(btnX, btnY, btnW, 20, txt("tz_open_map"), this::openRoundMap)
                            .icon(UiTheme.ICON.GLOBE, 11).accent(SoloShopCardDraw.ACCENT_TIMEZONE));
                } else {
                    initIntelBuy(ShopItem.TIMEZONE, btnX, btnY, btnW);
                }
            }
        }
    }

    private void addDirBtn(ExpandDir dir, int x, int y, UiTheme.ICON icon) {
        boolean sel = selectedDir == dir;
        FlatButton btn = addFlat(new FlatButton(x, y, 26, 26, Component.empty(), () -> {
            selectedDir = dir;
            dirPicked = true;
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.25f));
            rebuildWidgets();
        }).icon(icon, 11).selected(sel).showAccentBar(false).accent(SoloShopCardDraw.ACCENT_EXPAND));
        btn.hoverNote(Component.translatable("earthgps.solo.expand.dir." + dir.id()));
    }

    private void initIntelBuy(ShopItem item, int x, int y, int w) {
        Sync sync = ClientShopState.sync();
        if (item.isPurchased(sync.purchasedMask())) return;
        boolean affordable = canAfford(item);
        Component lbl = txt("btn_buy", costLabel(item));
        activeActionBtn = addFlat(new FlatButton(x, y, w, 20, lbl, () -> sendBuy(item))
                .icon(UiTheme.ICON.COINS, 11)
                .accent(SoloShopCardDraw.accentFor(item))
                .primary(affordable));
        activeActionBtn.active = affordable;
        if (!affordable) activeActionBtn.hoverNote(txt("insufficient"));
    }

    private void sendBuy(ShopItem item) {
        if (!canAfford(item)) return;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
        EarthGpsServices.network().sendToServerIfSupported(new Buy(item));
    }

    private void openRoundMap() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
        SoloRoundScreen.open(minecraft);
    }

    private FlatButton addFlat(FlatButton btn) {
        btn.motion(motion.button("shop:" + (btn.getX() - left) + ":" + (btn.getY() - top)));
        flatButtons.add(btn);
        addRenderableWidget(btn);
        return btn;
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        boolean shadow = UiDraw.menuTextShadow();
        State st = SoloRoundScreen.activeState();
        Sync sync = ClientShopState.sync();

        UiDraw.window(g, left, top, panelW, panelH, HEADER_H);
        UiDraw.cornerTicks(g, left, top, panelW, panelH, 5, UiAnim.scaleAlpha(UiTheme.accent(), 0.72f));
        if (ClientUiConfig.menuShowBorder()) {
            g.horizontalLine(left + 1, left + panelW - 2, top + panelH - FOOTER_H, UiTheme.borderSubtle());
        }

        // Header
        UiDraw.icon(g, UiTheme.ICON.CART, left + 10, top + 8, 14, UiTheme.accent());
        String headTitle = txt("title").getString();
        String headSub = " · " + txt("subtitle").getString();
        g.text(font, headTitle, left + 28, top + 11, UiTheme.textPrimary(), shadow);
        int titleEnd = left + 28 + font.width(headTitle);

        int hoveredPenalty = hoveredPenaltyPreview(mouseX, mouseY);
        int hoveredPearls = hoveredStreakCostPreview(mouseX, mouseY);
        renderHeaderEconomy(g, titleEnd, headSub, st, sync, hoveredPenalty, hoveredPearls, shadow);

        renderCatalogRail(g, mouseX, mouseY, st, sync);
        renderDetailPanel(g, st, sync);

        for (FlatButton btn : flatButtons) {
            btn.extractRenderState(g, mouseX, mouseY, partialTick);
        }

        String footNote = st.config().mode().isStreakMode()
                ? txt("footer_streak").getString()
                : txt("footer_penalty", SoloMatch.MAX_SHOP_PENALTY_PCT).getString();
        int maxFootW = Math.max(40, panelW - 140);
        String clippedFoot = font.plainSubstrByWidth(footNote, maxFootW);
        g.text(font, clippedFoot, left + panelW - OUTER_PAD - font.width(clippedFoot),
                top + panelH - 19, UiTheme.textDim(), false);

        for (FlatButton btn : flatButtons) {
            if (btn.containsPoint(mouseX, mouseY) && btn.hoverNote() != null) {
                g.setTooltipForNextFrame(font, btn.hoverNote(), mouseX, mouseY);
                break;
            }
        }
    }

    private void renderCatalogRail(GuiGraphicsExtractor g, int mx, int my, State st, Sync sync) {
        navZones.clear();
        UiDraw.cutPanel(g, railX, railY, railW, railH, UiTheme.bgInput(), UiTheme.borderSubtle());

        Entry[] entries = Entry.values();
        int pad = 5;
        int rowH = 32;
        int rowGap = 4;
        int innerH = railH - pad * 2;
        int totalH = entries.length * (rowH + rowGap) - rowGap;
        railMaxScroll = Math.max(0f, totalH - innerH);
        railTargetScroll = Math.clamp(railTargetScroll, 0f, railMaxScroll);
        railScroll += (railTargetScroll - railScroll) * 0.35f;

        boolean hasScroll = railMaxScroll > 0.5f;
        int rowW = railW - pad * 2 - (hasScroll ? 5 : 0);
        int rx = railX + pad;
        int ry = railY + pad - Math.round(railScroll);
        boolean inRail = inside(mx, my, railX, railY, railW, railH);

        g.enableScissor(railX + 1, railY + 1, railX + railW - 1, railY + railH - 1);
        for (Entry e : entries) {
            boolean owned = isOwned(e, st, sync);
            boolean hov = inRail && inside(mx, my, rx, ry, rowW, rowH);
            if (hov) UiCursor.requestPointer();

            SoloShopCardDraw.drawNavRow(g, font, rx, ry, rowW, rowH, e.accent, e.icon,
                    txt(e.key + ".title").getString(), selectedEntry == e, owned, hov);

            int visTop = Math.max(railY + 1, ry);
            int visBot = Math.min(railY + railH - 1, ry + rowH);
            if (visBot > visTop) {
                final Entry target = e;
                navZones.add(new HitZone(rx, visTop, rowW, visBot - visTop, () -> {
                    if (selectedEntry != target) {
                        selectedEntry = target;
                        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.2f));
                        rebuildWidgets();
                    }
                }));
            }
            ry += rowH + rowGap;
        }
        g.disableScissor();

        if (hasScroll) {
            UiDraw.scrollbar(g, railX + railW - 4, railY + 4, railH - 8, railScroll, (int) Math.ceil(railMaxScroll), innerH);
        }
    }

    private void renderDetailPanel(GuiGraphicsExtractor g, State st, Sync sync) {
        boolean owned = isOwned(selectedEntry, st, sync);
        String badge = detailBadge(selectedEntry, st, sync, owned);
        SoloShopCardDraw.drawDetailContainer(g, font, detX, detY, detW, detH,
                selectedEntry.accent, selectedEntry.icon,
                txt(selectedEntry.key + ".title").getString(), badge, owned);

        int ix = detX + 10;
        int iy = detY + 36;
        int iw = detW - 20;

        switch (selectedEntry) {
            case EXPAND -> renderExpandDetail(g, st, ix, iy, iw);
            case CLIMATE -> renderClimateDetail(g, sync, ix, iy, iw);
            case ROADS -> renderRoadsDetail(g, sync, ix, iy, iw);
            case TIMEZONE -> renderTimeZoneDetail(g, sync, ix, iy, iw);
        }
    }

    private void renderExpandDetail(GuiGraphicsExtractor g, State st, int ix, int iy, int iw) {
        if (!SoloMatch.supportsExpansion(st.config())) {
            drawWrapped(g, txt("expand.unsupported").getString(), ix, iy + 4, iw, UiTheme.textDim());
            return;
        }
        if (st.expandStatus() == ExpandStatus.DONE) {
            drawWrapped(g, txt("expand.used").getString(), ix, iy + 4, iw, UiTheme.success());
            return;
        }
        if (st.expandStatus() == ExpandStatus.GENERATING) {
            drawWrapped(g, txt("expand.generating").getString(), ix, iy + 4, iw, UiTheme.accent());
            return;
        }

        // Visual 3x3 arena tile center cell between the N/S/E/W buttons
        int cell = 26;
        int gap = 3;
        int padX = detX + 14;
        int padY = detY + 42;
        int cx = padX + cell + gap;
        int cy = padY + cell + gap;
        UiDraw.cutPanel(g, cx, cy, cell, cell,
                UiAnim.scaleAlpha(SoloShopCardDraw.ACCENT_EXPAND, 0.16f),
                UiAnim.scaleAlpha(SoloShopCardDraw.ACCENT_EXPAND, 0.65f));
        UiDraw.icon(g, UiTheme.ICON.MAP_PIN, cx + 7, cy + 7, 12, SoloShopCardDraw.ACCENT_EXPAND);

        // Subtle corner grid cells to frame the 3x3 arena schematic
        int ghostBg = UiAnim.scaleAlpha(UiTheme.bgInput(), 0.45f);
        int ghostRim = UiAnim.scaleAlpha(UiTheme.borderSubtle(), 0.45f);
        UiDraw.cutPanel(g, padX, padY, cell, cell, ghostBg, ghostRim);
        UiDraw.cutPanel(g, padX + (cell + gap) * 2, padY, cell, cell, ghostBg, ghostRim);
        UiDraw.cutPanel(g, padX, padY + (cell + gap) * 2, cell, cell, ghostBg, ghostRim);
        UiDraw.cutPanel(g, padX + (cell + gap) * 2, padY + (cell + gap) * 2, cell, cell, ghostBg, ghostRim);

        // Structured specs right of the 3x3 schematic
        int sx = padX + cell * 3 + gap * 2 + 10;
        int sw = (detX + detW - 10) - sx;
        int stepBlocks = st.config().arenaSize().blocks();
        String dirName = Component.translatable("earthgps.solo.expand.dir." + selectedDir.id()).getString();

        SoloShopCardDraw.drawDataRow(g, font, sx, padY, sw, SoloShopCardDraw.ACCENT_EXPAND,
                txt("expand.lbl_dir").getString(), dirName);
        SoloShopCardDraw.drawDataRow(g, font, sx, padY + 22, sw, SoloShopCardDraw.ACCENT_EXPAND,
                txt("expand.lbl_area").getString(), "+" + stepBlocks + "m");
        SoloShopCardDraw.drawDataRow(g, font, sx, padY + 44, sw, SoloShopCardDraw.ACCENT_EXPAND,
                txt("expand.lbl_timer").getString(), txt("expand.timer_slow").getString());

        String statusText = SoloRoundScreen.canExpandNow()
                ? txt("expand.ready_sub").getString()
                : SoloRoundScreen.expandStatusTip().getString();
        int statusCol = SoloRoundScreen.canExpandNow() ? UiTheme.success() : UiTheme.warning();
        drawWrapped(g, statusText, sx, padY + 67, sw, statusCol);
    }

    private void renderClimateDetail(GuiGraphicsExtractor g, Sync sync, int ix, int iy, int iw) {
        if (!ShopItem.CLIMATE.isPurchased(sync.purchasedMask())) {
            drawWrapped(g, txt("climate.desc").getString(), ix, iy + 4, iw, UiTheme.textMuted());
            return;
        }

        int accent = SoloShopCardDraw.ACCENT_CLIMATE;
        String elevStr = txt("climate.elev", sync.elevationMeters()).getString();
        String terrKey = sync.terrainKey().isBlank() ? "plains" : sync.terrainKey();
        String terrStr = txt("terrain." + terrKey).getString();
        String tempStr = sync.tempC() == Integer.MIN_VALUE
                ? "—"
                : ((sync.tempC() > 0 ? "+" : "") + sync.tempC() + "°C");
        String profKey = sync.climateKey().isBlank() ? ClientAtmosphere.activeProfile().key() : sync.climateKey();
        String profLabel = Component.translatable("earthgps.climate." + profKey).getString();
        String hemiKey = Math.abs(ClientAtmosphere.celestialTiltDegrees()) < 5.0f
                ? "hemi_equator_short"
                : (ClientAtmosphere.celestialTiltDegrees() > 0.0f ? "hemi_north_short" : "hemi_south_short");

        SoloShopCardDraw.drawDataRow(g, font, ix, iy, iw, accent, txt("climate.lbl_elev").getString(), elevStr);
        SoloShopCardDraw.drawDataRow(g, font, ix, iy + 22, iw, accent, txt("climate.lbl_terrain").getString(), terrStr);
        SoloShopCardDraw.drawDataRow(g, font, ix, iy + 44, iw, UiTheme.warning(), txt("climate.lbl_temp").getString(), tempStr);
        SoloShopCardDraw.drawDataRow(g, font, ix, iy + 66, iw, accent, txt("climate.lbl_zone").getString(), profLabel);
        SoloShopCardDraw.drawDataRow(g, font, ix, iy + 88, iw, accent, txt("climate.lbl_sky").getString(), txt(hemiKey).getString());
    }

    private void renderRoadsDetail(GuiGraphicsExtractor g, Sync sync, int ix, int iy, int iw) {
        if (!ShopItem.ROADS.isPurchased(sync.purchasedMask())) {
            drawWrapped(g, txt("roads.desc").getString(), ix, iy + 4, iw, UiTheme.textMuted());
            return;
        }

        int accent = SoloShopCardDraw.ACCENT_ROADS;
        String driveStr = txt(sync.leftHandTraffic() ? "roads.lht" : "roads.rht").getString();
        String speedStr = sync.speedMph() ? "mph" : "km/h";
        String scriptStr = txt("script." + (sync.scriptKey().isBlank() ? "latin" : sync.scriptKey())).getString();
        String plateKey = sync.plateStyleId().isBlank() ? "white_std" : sync.plateStyleId();
        String plateName = txt("plate." + plateKey).getString();

        SoloShopCardDraw.drawDataRow(g, font, ix, iy, iw, accent, txt("roads.lbl_traffic").getString(), driveStr + " · " + speedStr);
        SoloShopCardDraw.drawDataRow(g, font, ix, iy + 22, iw, accent, txt("roads.lbl_script").getString(), scriptStr);

        // License plate row with miniature visual plate + clear label
        int py = iy + 44;
        UiDraw.cutPanel(g, ix, py, iw, 18, UiTheme.bgInput(), UiTheme.borderSubtle());
        UiDraw.leftAccentBar(g, ix, py, 18, accent);
        g.text(font, txt("roads.lbl_plate"), ix + 8, py + 5, UiTheme.textMuted(), false);
        int nameW = font.width(plateName);
        int nameX = ix + iw - 8 - nameW;
        g.text(font, plateName, nameX, py + 5, UiTheme.textPrimary(), false);
        int plateX = nameX - 32;
        if (plateX > ix + font.width(txt("roads.lbl_plate")) + 14) {
            SoloShopCardDraw.drawMiniPlate(g, plateX, py + 3, plateKey);
        }

        // Nearby OSM signs box
        int sy = iy + 68;
        int sh = Math.max(36, (detY + detH - 10) - sy);
        UiDraw.cutPanel(g, ix, sy, iw, sh, UiTheme.bgInput(), UiTheme.borderSubtle());
        g.text(font, txt("roads.lbl_signs"), ix + 8, sy + 5, UiTheme.textDim(), false);
        List<String> signs = sync.signs();
        if (signs.isEmpty()) {
            drawWrapped(g, txt("roads.no_signs").getString(), ix + 8, sy + 17, iw - 16, UiTheme.textMuted());
        } else {
            int ly = sy + 17;
            for (String sign : signs) {
                if (ly + 9 > sy + sh - 3) break;
                g.text(font, font.plainSubstrByWidth("• «" + sign + "»", iw - 16), ix + 8, ly, UiTheme.textPrimary(), false);
                ly += 11;
            }
        }
    }

    private void renderTimeZoneDetail(GuiGraphicsExtractor g, Sync sync, int ix, int iy, int iw) {
        if (!ShopItem.TIMEZONE.isPurchased(sync.purchasedMask())) {
            drawWrapped(g, txt("tz.desc").getString(), ix, iy + 4, iw, UiTheme.textMuted());
            return;
        }

        String utcStr = OpenMeteoClient.formatUtcOffset(sync.utcOffsetSeconds());
        int uw = SoloShopCardDraw.drawChip(g, font, ix, iy, SoloShopCardDraw.ACCENT_TIMEZONE, utcStr);
        g.text(font, font.plainSubstrByWidth(txt("tz.band_active").getString(), Math.max(30, iw - uw - 8)),
                ix + uw + 8, iy + 4, UiTheme.textMuted(), false);

        SoloShopCardDraw.drawTimeZoneRuler(g, ix, iy + 24, iw, sync.utcOffsetSeconds(), SoloShopCardDraw.ACCENT_TIMEZONE);
        drawWrapped(g, txt("tz.desc").getString(), ix, iy + 50, iw, UiTheme.textDim());
    }

    private void renderHeaderEconomy(
            GuiGraphicsExtractor g, int titleEnd, String headSub,
            State st, Sync sync, int hoveredPenalty, int hoveredCost, boolean shadow
    ) {
        String lang = minecraft.options.languageCode;
        String econTxt;
        int econCol;
        if (st.config().mode().isStreakMode()) {
            int cur = sync.streakCurrency();
            String unit = txt(sync.usingTokens() ? "unit_tokens" : "unit_pearls", cur).getString();
            if (hoveredCost > 0) {
                econTxt = unit + " → " + Math.max(0, cur - hoveredCost);
                econCol = cur >= hoveredCost ? UiTheme.warning() : UiTheme.danger();
            } else {
                econTxt = unit;
                econCol = UiTheme.accent();
            }
        } else {
            int curPct = sync.penaltyPct();
            int curMax = (int) Math.round(5000.0 * (100 - curPct) / 100.0);
            if (hoveredPenalty > 0) {
                int nextPct = Math.min(SoloMatch.MAX_SHOP_PENALTY_PCT, curPct + hoveredPenalty);
                int nextMax = (int) Math.round(5000.0 * (100 - nextPct) / 100.0);
                econTxt = SoloResultsView.format(curMax, lang) + " → " + SoloResultsView.format(nextMax, lang)
                        + " (-" + hoveredPenalty + "%)";
                econCol = UiTheme.warning();
            } else if (curPct > 0) {
                econTxt = String.format(Locale.US, "×%.2f · %s", (100 - curPct) / 100.0, SoloResultsView.format(curMax, lang));
                econCol = UiTheme.warning();
            } else {
                econTxt = "×1.00 · " + SoloResultsView.format(curMax, lang);
                econCol = UiTheme.success();
            }
        }

        int econW = font.width(econTxt) + 12;
        int ex = left + panelW - 28 - econW;
        UiDraw.cutPanel(g, ex, top + 7, econW, 16, UiTheme.bgInput(), UiAnim.scaleAlpha(econCol, 0.55f));
        g.text(font, econTxt, ex + 6, top + 11, econCol, false);

        int subMaxW = ex - titleEnd - 6;
        if (subMaxW > 40) {
            g.text(font, font.plainSubstrByWidth(headSub, subMaxW), titleEnd, top + 11, UiTheme.textMuted(), shadow);
        }
    }

    private void drawWrapped(GuiGraphicsExtractor g, String text, int x, int y, int maxW, int color) {
        int ly = y;
        for (var line : font.split(Component.literal(text), Math.max(40, maxW))) {
            g.text(font, line, x, ly, color, false);
            ly += 11;
        }
    }

    private boolean isOwned(Entry e, State st, Sync sync) {
        return switch (e) {
            case EXPAND -> st.expandStatus() == ExpandStatus.DONE;
            case CLIMATE -> ShopItem.CLIMATE.isPurchased(sync.purchasedMask());
            case ROADS -> ShopItem.ROADS.isPurchased(sync.purchasedMask());
            case TIMEZONE -> ShopItem.TIMEZONE.isPurchased(sync.purchasedMask());
        };
    }

    private String detailBadge(Entry e, State st, Sync sync, boolean owned) {
        if (owned) return txt("owned").getString();
        if (e == Entry.EXPAND && st.expandStatus() == ExpandStatus.GENERATING) return "...";
        return rowCostBadge(e, st, sync);
    }

    private String rowCostBadge(Entry e, State st, Sync sync) {
        return switch (e) {
            case EXPAND -> expandCostBadge(st.config());
            case CLIMATE -> costLabel(ShopItem.CLIMATE);
            case ROADS -> costLabel(ShopItem.ROADS);
            case TIMEZONE -> costLabel(ShopItem.TIMEZONE);
        };
    }

    private String costLabel(ShopItem item) {
        State st = SoloRoundScreen.activeState();
        Sync sync = ClientShopState.sync();
        if (st.config().mode().isStreakMode()) {
            int cost = sync.usingTokens() ? 1 : item.streakPearlCost();
            return txt(sync.usingTokens() ? "cost_tokens" : "cost_pearls", cost).getString();
        }
        return "-" + item.penaltyPct() + "%";
    }

    private String expandCostBadge(MatchConfig cfg) {
        if (cfg.mode().isStreakMode()) {
            return txt("cost_pearls", SoloMatch.EXPAND_STREAK_PEARL_COST).getString();
        }
        return "-" + SoloMatch.EXPAND_PENALTY_PCT + "%";
    }

    private boolean canAfford(ShopItem item) {
        State st = SoloRoundScreen.activeState();
        Sync sync = ClientShopState.sync();
        if (!sync.shopEnabled() || item.isPurchased(sync.purchasedMask())) return false;
        if (st.config().mode().isStreakMode()) {
            int cost = sync.usingTokens() ? 1 : item.streakPearlCost();
            return sync.streakCurrency() >= cost;
        }
        return true;
    }

    private int hoveredPenaltyPreview(int mx, int my) {
        if (SoloRoundScreen.activeState().config().mode().isStreakMode()) return 0;
        if (activeActionBtn == null || !activeActionBtn.active || !activeActionBtn.containsPoint(mx, my)) return 0;
        return switch (selectedEntry) {
            case EXPAND -> SoloMatch.EXPAND_PENALTY_PCT;
            case CLIMATE -> ShopItem.CLIMATE.penaltyPct();
            case ROADS -> ShopItem.ROADS.penaltyPct();
            case TIMEZONE -> ShopItem.TIMEZONE.isPurchased(ClientShopState.sync().purchasedMask()) ? 0 : ShopItem.TIMEZONE.penaltyPct();
        };
    }

    private int hoveredStreakCostPreview(int mx, int my) {
        if (!SoloRoundScreen.activeState().config().mode().isStreakMode()) return 0;
        if (activeActionBtn == null || !activeActionBtn.active || !activeActionBtn.containsPoint(mx, my)) return 0;
        boolean tokens = ClientShopState.sync().usingTokens();
        return switch (selectedEntry) {
            case EXPAND -> SoloMatch.EXPAND_STREAK_PEARL_COST;
            case CLIMATE -> tokens ? 1 : ShopItem.CLIMATE.streakPearlCost();
            case ROADS -> tokens ? 1 : ShopItem.ROADS.streakPearlCost();
            case TIMEZONE -> ShopItem.TIMEZONE.isPurchased(ClientShopState.sync().purchasedMask())
                    ? 0 : (tokens ? 1 : ShopItem.TIMEZONE.streakPearlCost());
        };
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isClosing()) return true;
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            for (HitZone hz : navZones) {
                if (hz.contains(event.x(), event.y())) {
                    hz.action.run();
                    return true;
                }
            }
        }
        for (FlatButton btn : flatButtons) {
            if (btn.mouseClicked(event, doubleClick)) return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (isClosing()) return true;
        if (railMaxScroll > 0.5f && inside((int) mouseX, (int) mouseY, railX, railY, railW, railH)) {
            railTargetScroll = Math.clamp(railTargetScroll - (float) (scrollY * 18.0), 0.0f, railMaxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (isClosing()) return true;
        if (event.key() == InputConstants.KEY_ESCAPE || ClientKeybinds.isOpenShopKey(event)) {
            onClose();
            return true;
        }
        if (ClientKeybinds.isOpenHubKey(event)) {
            openRoundMap();
            return true;
        }
        return super.keyPressed(event);
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static ExpandDir cardinalFromYaw(float yaw) {
        float y = ((yaw % 360.0f) + 360.0f) % 360.0f;
        if (y >= 45.0f && y < 135.0f) return ExpandDir.WEST;
        if (y >= 135.0f && y < 225.0f) return ExpandDir.NORTH;
        if (y >= 225.0f && y < 315.0f) return ExpandDir.EAST;
        return ExpandDir.SOUTH;
    }

    private static Component txt(String key, Object... args) {
        return Component.translatable("earthgps.solo.shop." + key, args);
    }
}
