package com.earthgps.client.ui;

import com.earthgps.client.MpClientState;
import com.mojang.blaze3d.platform.InputConstants;
import com.earthgps.net.MpPayloads.InviteReply;
import com.earthgps.net.MpPayloads.LobbyActionType;
import com.earthgps.net.MpPayloads.PlayerRosterEntry;
import com.earthgps.net.MpPayloads.RosterSync;
import com.earthgps.net.SoloRoundPayloads;
import com.earthgps.net.SoloRoundPayloads.ArenaSize;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.LocationPool;
import com.earthgps.net.SoloRoundPayloads.MatchConfig;
import com.earthgps.net.SoloRoundPayloads.MovementRule;
import com.earthgps.net.SoloRoundPayloads.Score;
import com.earthgps.net.SoloRoundPayloads.SoloEvent;
import com.earthgps.net.SoloRoundPayloads.State;
import com.earthgps.solo.DuelRules;
import com.earthgps.solo.SoloLandmarkCatalog;
import com.earthgps.solo.SoloLocationCatalog;
import com.earthgps.solo.SoloMatch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Master–Detail Game Lobby:
 * - Conditional top Squad Strip (hidden when solo alone online; instant 1-click invite when friends are online).
 * - Left scalable scrollable Mode List (ready for 3..15+ game modes without cramping or truncation).
 * - Right expressive Hero Showcase card with live world-map banner, record badge, description,
 *   and only the 2–3 core everyday controls (Region, Timer, Rounds/HP, Format/Teams).
 *   Random Events & advanced modifiers live cleanly in the "More" modal.
 */
final class SoloUnifiedLobbyView {
    static final int TEAM_A_COLOR = 0xFF38BDF8;
    static final int TEAM_B_COLOR = 0xFFFB7185;
    private static final int GOLD = 0xFFF4CC77;
    private static final int[] TIMER_OPTIONS = {30, 60, 120, 180, 0};

    private enum CoreMode {
        CLASSIC, STREAK, DUELS, BULLSEYE;

        boolean matches(GameMode m) {
            return switch (this) {
                case CLASSIC -> m == GameMode.CLASSIC || m == GameMode.LANDMARKS;
                case STREAK -> m == GameMode.COUNTRY_STREAK || m == GameMode.LANDMARK_STREAK;
                case DUELS -> m == GameMode.DUELS;
                case BULLSEYE -> m == GameMode.BULLSEYE;
            };
        }

        GameMode defaultMode() {
            return switch (this) {
                case CLASSIC -> GameMode.CLASSIC;
                case STREAK -> GameMode.COUNTRY_STREAK;
                case DUELS -> GameMode.DUELS;
                case BULLSEYE -> GameMode.BULLSEYE;
            };
        }
    }

    private record HitZone(int x, int y, int w, int h, Runnable action, Component tooltip) {}

    private final List<HitZone> zones = new ArrayList<>();
    private final List<HitZone> railZones = new ArrayList<>();
    private final List<HitZone> popoverZones = new ArrayList<>();
    private boolean inviteDropdownOpen;
    private UUID selectedPlayerId;
    private Component hoveredTooltip;
    private Component railTooltip;
    private Runnable pendingPopoverDraw;

    private float modeScroll;
    private float modeTargetScroll;
    private float modeMaxScroll;
    private int[] modeListBounds;

    private float descScroll;
    private float descTargetScroll;
    private float descMaxScroll;
    private int[] descBounds;
    private GameMode lastDescMode;

    Component hoveredTooltip() {
        return hoveredTooltip;
    }

    Component railTooltip() {
        return railTooltip;
    }

    void closeDropdown() {
        inviteDropdownOpen = false;
        selectedPlayerId = null;
        pendingPopoverDraw = null;
        railTooltip = null;
        popoverZones.clear();
        railZones.clear();
    }

    boolean hasPopoverOpen() {
        return selectedPlayerId != null && pendingPopoverDraw != null;
    }

    void renderPopoverOverlay() {
        if (pendingPopoverDraw != null) {
            pendingPopoverDraw.run();
        }
    }

    void render(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, State snapshot,
                int mouseX, int mouseY, float dt, String lang, SoloRoundScreen host) {
        zones.clear();
        hoveredTooltip = null;
        modeListBounds = null;
        descBounds = null;

        RosterSync roster = MpClientState.roster();
        boolean inParty = MpClientState.isInActiveParty();
        boolean isGuest = MpClientState.isJoinedPartyGuest();
        boolean pendingSelf = MpClientState.isPendingInviteForSelf();
        boolean canEdit = !isGuest;
        boolean squadMulti = inParty && MpClientState.squadSize() >= 2;

        MatchConfig cfg = isGuest ? roster.inviteConfig() : SoloLobbyConfig.currentUnifiedConfig();

        int contentY = y;
        if (pendingSelf) {
            inviteDropdownOpen = false;
            selectedPlayerId = null;
            int stripH = 26;
            renderIncomingInviteStrip(g, font, x, y, w, stripH, roster, mouseX, mouseY);
            contentY = y + stripH + 8;
        }
        inviteDropdownOpen = selectedPlayerId != null;

        int contentH = Math.max(120, (y + h - 28) - contentY);
        int listW = Math.clamp(Math.round(w * 0.32f), 108, 130);
        int gap = 8;
        int detailX = x + listW + gap;
        int detailW = w - listW - gap;

        renderModeList(g, font, x, contentY, listW, contentH, cfg, squadMulti, canEdit, mouseX, mouseY, dt);
        renderHeroShowcase(g, font, detailX, contentY, detailW, contentH, snapshot, cfg,
                squadMulti, canEdit, inParty, pendingSelf, mouseX, mouseY, dt, lang, host);
    }

    void renderExternalPlayerRail(
            GuiGraphicsExtractor g, Font font, int panelRight, int panelBottom,
            int mouseX, int mouseY, SoloRoundScreen host
    ) {
        railZones.clear();
        popoverZones.clear();
        pendingPopoverDraw = null;
        railTooltip = null;

        RosterSync roster = MpClientState.roster();
        boolean inParty = MpClientState.isInActiveParty();
        boolean isLeader = MpClientState.isSelfInitiator();
        boolean isGuest = MpClientState.isJoinedPartyGuest();
        boolean pendingSelf = MpClientState.isPendingInviteForSelf();
        boolean show = inParty || MpClientState.hasMultiplePlayers();
        if (!show || pendingSelf) {
            selectedPlayerId = null;
            inviteDropdownOpen = false;
            return;
        }
        MatchConfig cfg = isGuest ? roster.inviteConfig() : SoloLobbyConfig.currentUnifiedConfig();
        renderFloatingPlayerRail(g, font, panelRight + 6, panelBottom, roster, inParty, isLeader, isGuest, cfg, mouseX, mouseY, host);
        inviteDropdownOpen = selectedPlayerId != null && pendingPopoverDraw != null;
    }

    private void renderModeList(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                MatchConfig cfg, boolean squadMulti, boolean canEdit,
                                int mouseX, int mouseY, float dt) {
        UiDraw.cutPanel(g, x, y, w, h, UiTheme.bgInput(), UiTheme.borderSubtle());
        modeListBounds = new int[]{x, y, w, h};

        CoreMode[] coreModes = CoreMode.values();
        int pad = 5;
        int rowH = 32;
        int rowGap = 4;
        int innerH = h - pad * 2;
        int totalH = coreModes.length * (rowH + rowGap) - rowGap;
        modeMaxScroll = Math.max(0f, totalH - innerH);
        modeTargetScroll = Math.clamp(modeTargetScroll, 0f, modeMaxScroll);
        modeScroll = UiAnim.approach(modeScroll, modeTargetScroll, 18.0f, dt);

        boolean hasScroll = modeMaxScroll > 0.5f;
        int cardW = w - pad * 2 - (hasScroll ? 5 : 0);
        int rx = x + pad;
        int ry = y + pad - Math.round(modeScroll);

        g.enableScissor(x + 2, y + 2, x + w - 2, y + h - 2);
        for (CoreMode core : coreModes) {
            boolean locked = (core == CoreMode.DUELS && !squadMulti);
            boolean selected = core.matches(cfg.mode());
            boolean landmarkActive = selected && cfg.mode().isLandmarkMode();
            boolean inView = ry + rowH > y + 2 && ry < y + h - 2;
            boolean hov = inView && !inviteDropdownOpen && over(mouseX, mouseY, rx, Math.max(ry, y + 2), cardW,
                    Math.min(ry + rowH, y + h - 2) - Math.max(ry, y + 2));
            if (hov && !locked && canEdit) UiCursor.requestPointer();
            if (hov && locked) hoveredTooltip = text("lobby.duel_locked_tip");

            int rowAccent = landmarkActive ? GOLD : UiTheme.accent();
            int bg = locked ? UiAnim.scaleAlpha(UiTheme.bgSection(), 0.45f)
                    : selected ? UiColors.mix(UiTheme.bgSection(), rowAccent, 0.16f)
                    : (hov && canEdit ? UiColors.mix(UiTheme.bgSection(), UiTheme.bgButtonHover(), 0.45f) : UiTheme.bgSection());
            int rim = locked ? UiAnim.scaleAlpha(UiTheme.borderSubtle(), 0.55f)
                    : selected ? rowAccent
                    : (hov && canEdit ? UiTheme.borderHover() : UiTheme.borderSubtle());
            UiDraw.cutPanel(g, rx, ry, cardW, rowH, bg, rim);
            if (selected && !locked) {
                UiDraw.leftAccentBar(g, rx, ry, rowH, rowAccent);
            }

            UiTheme.ICON icon = switch (core) {
                case CLASSIC -> landmarkActive ? UiTheme.ICON.BOOKMARK : UiTheme.ICON.GLOBE;
                case STREAK -> landmarkActive ? UiTheme.ICON.STAR : UiTheme.ICON.FLAG;
                case DUELS -> UiTheme.ICON.TARGET;
                case BULLSEYE -> UiTheme.ICON.COMPASS;
            };
            int iconCol = locked ? UiTheme.textDim() : (selected ? rowAccent : UiTheme.textMuted());
            UiDraw.icon(g, icon, rx + 7, ry + 5, 11, iconCol);

            Component title = switch (core) {
                case CLASSIC -> text("mode.classic");
                case STREAK -> text("mp.mode_streak_short");
                case DUELS -> text("mode.duels");
                case BULLSEYE -> text("mode.bullseye");
            };
            int rightPad = locked ? 16 : 6;
            int titleMax = Math.max(20, cardW - 22 - rightPad);
            g.text(font, font.plainSubstrByWidth(title.getString(), titleMax),
                    rx + 21, ry + 7,
                    locked ? UiTheme.textDim() : (selected ? UiTheme.textPrimary() : UiTheme.textMuted()), false);

            if (locked) {
                UiDraw.icon(g, UiTheme.ICON.LOCK, rx + cardW - 14, ry + 6, 9, UiTheme.textDim());
            }

            String sub = switch (core) {
                case CLASSIC -> landmarkActive
                        ? text("card.rounds_n", cfg.roundCount()).getString() + " · " + text("mode.landmarks").getString()
                        : text("card.rounds_n", cfg.roundCount()).getString();
                case STREAK -> landmarkActive
                        ? text("mode.landmarks").getString()
                        : text("card.streak_until_fail").getString();
                case DUELS -> text(cfg.duelTeams() ? "duel.format_teams" : "duel.format_1v1").getString();
                case BULLSEYE -> text("card.rounds_n", cfg.roundCount()).getString();
            };
            g.text(font, font.plainSubstrByWidth(sub, cardW - 14),
                    rx + 8, ry + 19, landmarkActive ? GOLD : UiTheme.textDim(), false);

            if (inView && !locked && canEdit) {
                int visTop = Math.max(ry, y + 2);
                int visBot = Math.min(ry + rowH, y + h - 2);
                zones.add(new HitZone(rx, visTop, cardW, Math.max(0, visBot - visTop), () -> {
                    clickSound(1.15f);
                    if (!core.matches(cfg.mode())) {
                        GameMode target = core.defaultMode();
                        SoloLobbyConfig.setMode(target);
                        if (target == GameMode.DUELS && cfg.pressureSeconds() == MatchConfig.DEFAULT_PRESSURE_SECONDS) {
                            SoloLobbyConfig.setPressureSeconds(DuelRules.DEFAULT_PRESSURE_SECONDS);
                        }
                        syncIfPartyLeader();
                    }
                }, null));
            }
            ry += rowH + rowGap;
        }
        g.disableScissor();

        if (hasScroll) {
            UiDraw.scrollbar(g, x + w - 4, y + 4, h - 8, modeScroll, (int) Math.ceil(modeMaxScroll), innerH);
        }
    }

    private void renderHeroShowcase(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, State snapshot,
                                    MatchConfig cfg, boolean squadMulti, boolean canEdit, boolean inParty,
                                    boolean compactHeight, int mouseX, int mouseY, float dt, String lang, SoloRoundScreen host) {
        UiDraw.cutPanel(g, x, y, w, h, UiTheme.bgSection(), UiTheme.borderOuter());

        GameMode mode = cfg.mode();
        boolean duelRowNeeded = squadMulti && mode == GameMode.DUELS;
        boolean hasVariantBar = CoreMode.CLASSIC.matches(mode) || CoreMode.STREAK.matches(mode);
        int heroAccent = mode.isLandmarkMode() ? GOLD : UiTheme.accent();
        int bannerH = 48;

        // 1. Expressive World-Map Hero Banner (fades smoothly with RenderSystem.enableBlend)
        int bLeft = x + 1;
        int bTop = y + 1;
        int bRight = x + w - 1;
        int bBot = bTop + bannerH;
        g.enableScissor(bLeft, bTop, bRight, bBot);
        Identifier worldTex = OsmTileCache.fallbackWorldTexture(true);
        float mapU = switch (mode) {
            case CLASSIC -> 610f;
            case COUNTRY_STREAK -> 1040f;
            case DUELS -> 830f;
            case BULLSEYE -> 710f;
            case LANDMARKS -> 540f;
            case LANDMARK_STREAK -> 960f;
        };
        float mapV = switch (mode) {
            case CLASSIC -> 320f;
            case COUNTRY_STREAK -> 350f;
            case DUELS -> 380f;
            case BULLSEYE -> 290f;
            case LANDMARKS -> 335f;
            case LANDMARK_STREAK -> 315f;
        };
        g.blit(RenderPipelines.GUI_TEXTURED, worldTex, bLeft, bTop, mapU, mapV, bRight - bLeft, bannerH,
                520, 220, 2048, 2048, UiAnim.scaleAlpha(0xFFFFFFFF, 0.58f * UiTheme.renderOpacity()));
        g.fill(bLeft, bTop, bRight, bBot, UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.42f));
        g.fill(bLeft, bBot - 22, bRight, bBot, UiAnim.scaleAlpha(UiTheme.bgSection(), 0.62f));
        g.disableScissor();
        g.horizontalLine(bLeft, bRight - 1, bBot, UiAnim.scaleAlpha(heroAccent, 0.72f));
        UiDraw.cornerTicks(g, x, y, w, h, 4, UiAnim.scaleAlpha(heroAccent, 0.78f));

        // Top-left mode icon chip inside banner
        int iconBoxY = y + (bannerH <= 48 ? 6 : 8);
        UiDraw.cutPanel(g, x + 10, iconBoxY, 18, 18,
                UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.88f), heroAccent);
        UiDraw.icon(g, modeIcon(mode), x + 13, iconBoxY + 3, 12, heroAccent);

        // Top-right banner slot: MP Format switcher (in party) or Solo personal best badge
        if (squadMulti) {
            if (mode == GameMode.BULLSEYE) {
                Component coopBadge = text("mp.card_coop_title");
                int bw = font.width(coopBadge) + 12;
                int fx = x + w - 10 - bw;
                int fy = y + (bannerH <= 48 ? 6 : 8);
                UiDraw.cutPanel(g, fx, fy, bw, 16,
                        UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.86f), UiAnim.scaleAlpha(heroAccent, 0.72f));
                g.text(font, coopBadge, fx + 6, fy + 4, heroAccent, false);
            } else {
                Component optA = mode == GameMode.DUELS ? text("duel.format_1v1") : text("mp.ffa_short");
                Component optB = mode == GameMode.DUELS ? text("duel.format_teams") : text("mp.card_coop_title");
                int wA = Math.max(40, font.width(optA) + 12);
                int wB = Math.max(46, font.width(optB) + 12);
                int fGap = 3;
                int totalFmtW = wA + fGap + wB;
                if (totalFmtW < w - 42) {
                    int fx = x + w - 10 - totalFmtW;
                    int fy = y + (bannerH <= 48 ? 6 : 8);
                    if (mode == GameMode.DUELS) {
                        renderTogglePill(g, font, fx, fy, wA, 16, optA, UiTheme.accent(), !cfg.duelTeams(), canEdit, null, () -> {
                            SoloLobbyConfig.setDuelTeams(false);
                            syncIfPartyLeader();
                        }, mouseX, mouseY);
                        renderTogglePill(g, font, fx + wA + fGap, fy, wB, 16, optB, UiTheme.accent(), cfg.duelTeams(), canEdit, null, () -> {
                            SoloLobbyConfig.setDuelTeams(true);
                            syncIfPartyLeader();
                        }, mouseX, mouseY);
                    } else {
                        renderTogglePill(g, font, fx, fy, wA, 16, optA, heroAccent, !cfg.coop(), canEdit, text("mp.card_ffa_desc"), () -> {
                            SoloLobbyConfig.setCoop(false);
                            syncIfPartyLeader();
                        }, mouseX, mouseY);
                        renderTogglePill(g, font, fx + wA + fGap, fy, wB, 16, optB, heroAccent, cfg.coop(), canEdit, text("mp.card_coop_desc"), () -> {
                            SoloLobbyConfig.setCoop(true);
                            syncIfPartyLeader();
                        }, mouseX, mouseY);
                    }
                }
            }
        } else {
            Score best = snapshot.records().stream()
                    .filter(s -> s.mode() == mode
                            && (mode.isStreakMode() || s.roundCount() == cfg.roundCount()))
                    .findFirst().orElse(null);
            if (best != null) {
                Component heroBadge = mode.isStreakMode()
                        ? text("streak.best", best.streak())
                        : text("lobby.best", SoloResultsView.format(best.points(), lang));
                int bw = font.width(heroBadge) + 10;
                if (bw < w - 44) {
                    int bx = x + w - 10 - bw;
                    int by = y + (bannerH <= 48 ? 6 : 8);
                    UiDraw.cutPanel(g, bx, by, bw, 16,
                            UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.86f), UiAnim.scaleAlpha(GOLD, 0.72f));
                    g.text(font, heroBadge, bx + 5, by + 4, GOLD, false);
                }
            }
        }

        // Bold mode title anchored cleanly at the bottom-left of the hero banner
        Component fullTitle = switch (mode) {
            case CLASSIC -> text("mode.classic");
            case COUNTRY_STREAK -> text("mode.country_streak");
            case DUELS -> text("mode.duels");
            case BULLSEYE -> text("mode.bullseye");
            case LANDMARKS -> text("mode.landmarks");
            case LANDMARK_STREAK -> text("mode.landmark_streak");
        };
        float titleScale = 1.25f;
        g.pose().pushMatrix();
        g.pose().translate(x + 10, bBot - 14);
        g.pose().scale(titleScale, titleScale);
        g.text(font, fullTitle, 0, 0, mode.isLandmarkMode() ? GOLD : UiTheme.textPrimary(), true);
        g.pose().popMatrix();

        // 2. Submode Segmented Bar (Classic / Landmarks or Country Streak / Landmark Streak) + Dynamic Description
        int pad = 10;
        int lx = x + pad;
        int iw = w - pad * 2;
        int colGap = 8;
        int colW = (iw - colGap) / 2;
        int rx = lx + colW + colGap;
        int rw = iw - colW - colGap;
        int labelGap = 12;
        int rowStep = duelRowNeeded ? 35 : 37;
        int controlsH = 6 + (duelRowNeeded ? 3 * rowStep + 18 : 2 * rowStep + labelGap + 18);

        int varY = bBot + 6;
        if (hasVariantBar) {
            boolean classicPair = CoreMode.CLASSIC.matches(mode);
            GameMode optAMode = classicPair ? GameMode.CLASSIC : GameMode.COUNTRY_STREAK;
            GameMode optBMode = classicPair ? GameMode.LANDMARKS : GameMode.LANDMARK_STREAK;
            Component optATitle = classicPair ? text("mode.classic") : text("mode.country_streak");
            Component optBTitle = classicPair ? text("mode.landmarks") : text("mode.landmark_streak");
            UiTheme.ICON iconA = classicPair ? UiTheme.ICON.GLOBE : UiTheme.ICON.FLAG;
            UiTheme.ICON iconB = classicPair ? UiTheme.ICON.BOOKMARK : UiTheme.ICON.STAR;
            int vw1 = (iw - 4) / 2;
            int vw2 = iw - 4 - vw1;
            renderVariantPill(g, font, lx, varY, vw1, 18, iconA, optATitle, UiTheme.accent(),
                    mode == optAMode, canEdit, () -> {
                        SoloLobbyConfig.setMode(optAMode);
                        syncIfPartyLeader();
                    }, mouseX, mouseY);
            renderVariantPill(g, font, lx + vw1 + 4, varY, vw2, 18, iconB, optBTitle, GOLD,
                    mode == optBMode, canEdit, () -> {
                        SoloLobbyConfig.setMode(optBMode);
                        syncIfPartyLeader();
                    }, mouseX, mouseY);
        }

        if (mode != lastDescMode) {
            descScroll = 0.0f;
            descTargetScroll = 0.0f;
            lastDescMode = mode;
        }
        Component desc = switch (mode) {
            case CLASSIC -> text("card.classic_desc");
            case COUNTRY_STREAK -> text("card.streak_desc");
            case DUELS -> text("card.duels_desc");
            case BULLSEYE -> text("card.bullseye_desc");
            case LANDMARKS -> text("card.landmarks_desc");
            case LANDMARK_STREAK -> text("card.landmark_streak_desc");
        };
        int dy = hasVariantBar ? (varY + 23) : (bBot + 6);
        int availDescH = Math.max(12, (y + h - 4) - dy - 5 - controlsH);
        var descLines = font.split(desc, iw);
        if (descLines.size() * 10 > availDescH) {
            descLines = font.split(desc, Math.max(40, iw - 6));
        }
        int totalDescH = Math.max(10, descLines.size() * 10);
        int descBoxH = Math.min(totalDescH, availDescH);
        descMaxScroll = Math.max(0.0f, totalDescH - descBoxH);
        descTargetScroll = Math.clamp(descTargetScroll, 0.0f, descMaxScroll);
        descScroll = UiAnim.approach(descScroll, descTargetScroll, 18.0f, dt);

        g.enableScissor(lx, dy, lx + iw, dy + descBoxH);
        int scrollPx = Math.round(descScroll);
        for (int i = 0; i < descLines.size(); i++) {
            int lineY = dy + i * 10 - scrollPx;
            if (lineY + 10 >= dy && lineY <= dy + descBoxH) {
                g.text(font, descLines.get(i), lx, lineY, UiTheme.textMuted(), false);
            }
        }
        g.disableScissor();
        if (descMaxScroll > 0.5f) {
            UiDraw.scrollbar(g, lx + iw - 3, dy, descBoxH, descScroll, (int) Math.ceil(descMaxScroll), descBoxH);
        }
        descBounds = new int[]{lx, dy, iw, descBoxH};
        int afterDescY = dy + descBoxH + 5;
        g.horizontalLine(lx, lx + iw - 1, afterDescY, UiTheme.borderSubtle());

        // 3. Clean 3x2 settings grid with generous label-to-control spacing (Events always last!)
        int r1 = afterDescY + 6;

        // Row 1: Region | Timer
        g.text(font, text("label.pool"), lx, r1, UiTheme.textDim(), false);
        int poolCount = mode.isLandmarkMode()
                ? SoloLandmarkCatalog.forPool(cfg.pool()).size()
                : SoloLocationCatalog.forPool(cfg.pool()).size();
        Component poolTip = Component.literal(SoloLobbyViews.poolDescription(cfg.pool()).getString()
                + " · " + text("modal.pool_count", poolCount).getString());
        renderCycler(g, font, lx, r1 + labelGap, colW, 18, SoloLobbyViews.poolLabel(cfg.pool()), canEdit, poolTip,
                () -> {
                    LocationPool[] vals = LocationPool.values();
                    SoloLobbyConfig.setPool(vals[(cfg.pool().ordinal() + vals.length - 1) % vals.length]);
                    syncIfPartyLeader();
                },
                () -> {
                    LocationPool[] vals = LocationPool.values();
                    SoloLobbyConfig.setPool(vals[(cfg.pool().ordinal() + 1) % vals.length]);
                    syncIfPartyLeader();
                }, mouseX, mouseY);

        g.text(font, text("label.timer"), rx, r1, UiTheme.textDim(), false);
        renderCycler(g, font, rx, r1 + labelGap, rw, 18, SoloLobbyViews.formatTimerLabel(cfg.roundSeconds()), canEdit, text("timer.tip"),
                () -> {
                    int idx = timerIndex(cfg.roundSeconds());
                    SoloLobbyConfig.setSeconds(TIMER_OPTIONS[(idx + TIMER_OPTIONS.length - 1) % TIMER_OPTIONS.length]);
                    syncIfPartyLeader();
                },
                () -> {
                    int idx = timerIndex(cfg.roundSeconds());
                    SoloLobbyConfig.setSeconds(TIMER_OPTIONS[(idx + 1) % TIMER_OPTIONS.length]);
                    syncIfPartyLeader();
                }, mouseX, mouseY);

        // Row 2: Mode param (Rounds / HP / Streak) | Map size (Small <-> Medium)
        int r2 = r1 + rowStep;
        if (r2 + labelGap + 18 <= y + h - 4) {
            if (mode == GameMode.CLASSIC || mode == GameMode.BULLSEYE || mode == GameMode.LANDMARKS) {
                g.text(font, text("label.rounds"), lx, r2, UiTheme.textDim(), false);
                renderCycler(g, font, lx, r2 + labelGap, colW, 18,
                        Component.literal(Integer.toString(cfg.roundCount())), canEdit, text("rounds.tip"),
                        () -> {
                            SoloLobbyConfig.setRounds(Math.max(SoloRoundPayloads.MIN_ROUNDS, cfg.roundCount() - 1));
                            syncIfPartyLeader();
                        },
                        () -> {
                            SoloLobbyConfig.setRounds(Math.min(SoloRoundPayloads.MAX_ROUNDS, cfg.roundCount() + 1));
                            syncIfPartyLeader();
                        }, mouseX, mouseY);
            } else if (mode == GameMode.DUELS) {
                g.text(font, text("duel.hp_header"), lx, r2, UiTheme.textDim(), false);
                int[] presets = DuelRules.HP_PRESETS;
                int pGap = 3;
                int pw = (colW - pGap * (presets.length - 1)) / presets.length;
                for (int i = 0; i < presets.length; i++) {
                    int hp = presets[i];
                    int bx = lx + i * (pw + pGap);
                    int bw = (i == presets.length - 1) ? (lx + colW - bx) : pw;
                    renderTogglePill(g, font, bx, r2 + labelGap, bw, 18, Component.literal((hp / 1000) + "k"),
                            UiTheme.accent(), cfg.duelStartHp() == hp, canEdit, null, () -> {
                                SoloLobbyConfig.setDuelStartHp(hp);
                                syncIfPartyLeader();
                            }, mouseX, mouseY);
                }
            } else {
                g.text(font, mode == GameMode.LANDMARK_STREAK ? text("mode.landmark_streak") : text("mode.country_streak"),
                        lx, r2, UiTheme.textDim(), false);
                UiDraw.cutPanel(g, lx, r2 + labelGap, colW, 18, UiTheme.bgInput(), UiTheme.borderSubtle());
                String s = font.plainSubstrByWidth(text("card.streak_until_fail").getString(), colW - 10);
                g.text(font, s, lx + (colW - font.width(s)) / 2, r2 + labelGap + 5, UiTheme.textMuted(), false);
            }

            g.text(font, text("label.size"), rx, r2, UiTheme.textDim(), false);
            ArenaSize[] sizes = ArenaSize.values();
            Runnable prevSize = () -> {
                SoloLobbyConfig.setSize(sizes[(cfg.arenaSize().ordinal() + sizes.length - 1) % sizes.length]);
                syncIfPartyLeader();
            };
            Runnable nextSize = () -> {
                SoloLobbyConfig.setSize(sizes[(cfg.arenaSize().ordinal() + 1) % sizes.length]);
                syncIfPartyLeader();
            };
            Component sizeVal = text("size." + cfg.arenaSize().name().toLowerCase(Locale.ROOT));
            renderCycler(g, font, rx, r2 + labelGap, rw, 18, sizeVal, canEdit, text("size.tip"),
                    prevSize, nextSize, mouseX, mouseY);
        }

        // Row 3: Movement (Free <-> Pearls <-> No Move) | Random Events (ALWAYS last item, centered text)
        int r3 = r2 + rowStep;
        if (r3 + labelGap + 18 <= y + h - 4) {
            g.text(font, text("label.movement"), lx, r3, UiTheme.textDim(), false);
            MovementRule[] rules = MovementRule.values();
            int curOrd = cfg.movementRule().ordinal();
            Runnable prevMove = () -> {
                SoloLobbyConfig.setMovement(rules[(curOrd + rules.length - 1) % rules.length]);
                syncIfPartyLeader();
            };
            Runnable nextMove = () -> {
                SoloLobbyConfig.setMovement(rules[(curOrd + 1) % rules.length]);
                syncIfPartyLeader();
            };
            int pearls = SoloMatch.startingPearls(cfg);
            Component moveTip = switch (cfg.movementRule()) {
                case PEARLS_ONLY -> text("movement.pearls_only_tip", pearls);
                case NO_MOVE -> text("movement.no_move_tip");
                case FREE -> text("movement.free_tip", pearls);
            };
            Component moveVal = text("movement." + cfg.movementRule().name().toLowerCase(Locale.ROOT));
            renderCycler(g, font, lx, r3 + labelGap, colW, 18, moveVal, canEdit, moveTip,
                    prevMove, nextMove, mouseX, mouseY);

            g.text(font, text("events.title"), rx, r3, UiTheme.textDim(), false);
            int evBtnY = r3 + labelGap;
            int evCount = Integer.bitCount(cfg.eventMask() & SoloEvent.ALL_MASK);
            Component evLbl = evCount == 0
                    ? text("events.off")
                    : text("events.partial", evCount, SoloEvent.values().length);
            boolean hasEv = evCount > 0;
            boolean hov = canEdit && !inviteDropdownOpen && over(mouseX, mouseY, rx, evBtnY, rw, 18);
            if (hov) {
                UiCursor.requestPointer();
                hoveredTooltip = text("events.expand_tip");
            }
            UiDraw.cutPanel(g, rx, evBtnY, rw, 18,
                    hasEv ? UiAnim.scaleAlpha(GOLD, 0.16f) : (hov ? UiTheme.bgButtonHover() : UiTheme.bgInput()),
                    hasEv ? UiAnim.scaleAlpha(GOLD, 0.72f) : (hov ? UiTheme.borderHover() : UiTheme.borderSubtle()));
            int iconSz = 10;
            int iconGap = 4;
            String evStr = font.plainSubstrByWidth(evLbl.getString(), Math.max(16, rw - iconSz - iconGap - 10));
            int totalW = iconSz + iconGap + font.width(evStr);
            int sx = rx + (rw - totalW) / 2;
            UiDraw.icon(g, UiTheme.ICON.STAR, sx, evBtnY + 4, iconSz, hasEv ? GOLD : UiTheme.textDim());
            g.text(font, evStr, sx + iconSz + iconGap, evBtnY + 5,
                    hasEv ? GOLD : UiTheme.textMuted(), false);
            if (canEdit) {
                zones.add(new HitZone(rx, evBtnY, rw, 18, () -> {
                    clickSound(1.1f);
                    Minecraft.getInstance().gui.setScreen(new SoloMatchConfigScreen(host));
                }, text("events.expand_tip")));
            }
        }

        // Row 4 (Duels in party only): Team A | Team B picker (clickable by both leader & guests!)
        int r4 = r3 + rowStep;
        if (duelRowNeeded && r4 + 18 <= y + h - 4) {
            int tGap = 6;
            int tw1 = (iw - tGap) / 2;
            int tw2 = iw - tGap - tw1;
            int selfTeam = MpClientState.teamOf(UiPlayerHeads.localPlayerId());
            renderTogglePill(g, font, lx, r4, tw1, 18, text("duel.team_a"),
                    TEAM_A_COLOR, selfTeam == 1, inParty, null,
                    () -> MpClientState.sendAction(LobbyActionType.JOIN_TEAM_A), mouseX, mouseY);
            renderTogglePill(g, font, lx + tw1 + tGap, r4, tw2, 18, text("duel.team_b"),
                    TEAM_B_COLOR, selfTeam == 2, inParty, null,
                    () -> MpClientState.sendAction(LobbyActionType.JOIN_TEAM_B), mouseX, mouseY);
        }
    }

    private void renderIncomingInviteStrip(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                           RosterSync roster, int mouseX, int mouseY) {
        UiDraw.cutPanel(g, x, y, w, h, UiAnim.scaleAlpha(UiTheme.accent(), 0.14f), UiTheme.accent());
        UiDraw.leftAccentBar(g, x, y, h, UiTheme.accent());
        UiPlayerHeads.drawHead(g, roster.initiatorId(), x + 7, y + 5, 16, UiTheme.accent());

        int decW = 18;
        int decX = x + w - 5 - decW;
        int accW = 18;
        int accX = decX - 4 - accW;

        boolean accHov = over(mouseX, mouseY, accX, y + 4, accW, 18);
        if (accHov) {
            UiCursor.requestPointer();
            hoveredTooltip = text("mp.invite_accept");
        }
        UiDraw.cutPanel(g, accX, y + 4, accW, 18,
                accHov ? UiAnim.scaleAlpha(UiTheme.success(), 0.30f) : UiAnim.scaleAlpha(UiTheme.success(), 0.18f),
                UiTheme.success());
        UiDraw.icon(g, UiTheme.ICON.CHECK, accX + 4, y + 8, 10,
                accHov ? UiTheme.textPrimary() : UiTheme.success());
        zones.add(new HitZone(accX, y + 4, accW, 18, () -> {
            clickSound(1.2f);
            MpClientState.sendAction(LobbyActionType.ACCEPT_INVITE);
        }, text("mp.invite_accept")));

        boolean decHov = over(mouseX, mouseY, decX, y + 4, decW, 18);
        if (decHov) {
            UiCursor.requestPointer();
            hoveredTooltip = text("mp.invite_decline");
        }
        UiDraw.cutPanel(g, decX, y + 4, decW, 18,
                decHov ? UiAnim.scaleAlpha(UiTheme.danger(), 0.28f) : UiTheme.bgInput(),
                decHov ? UiTheme.danger() : UiTheme.borderSubtle());
        UiDraw.icon(g, UiTheme.ICON.CLOSE, decX + 4, y + 8, 10, decHov ? UiTheme.danger() : UiTheme.textMuted());
        zones.add(new HitZone(decX, y + 4, decW, 18, () -> {
            clickSound(0.9f);
            MpClientState.sendAction(LobbyActionType.DECLINE_INVITE);
        }, text("mp.invite_decline")));

        String modeTag = shortModeLabel(roster.inviteConfig());
        String msg = text("mp.invite_incoming_inline", roster.initiatorName(), modeTag).getString();
        int maxTextW = Math.max(30, accX - (x + 28) - 6);
        g.text(font, font.plainSubstrByWidth(msg, maxTextW), x + 28, y + 9, UiTheme.textPrimary(), false);
    }

    private void renderFloatingPlayerRail(
            GuiGraphicsExtractor g, Font font, int railX, int dockBottom,
            RosterSync roster, boolean inParty, boolean isLeader, boolean isGuest,
            MatchConfig cfg, int mouseX, int mouseY, SoloRoundScreen host
    ) {
        UUID selfId = UiPlayerHeads.localPlayerId();
        boolean isDuel = cfg.mode() == GameMode.DUELS && inParty;

        List<PlayerRosterEntry> squadMembers = new ArrayList<>();
        List<PlayerRosterEntry> uninvited = new ArrayList<>();
        for (PlayerRosterEntry e : roster.players()) {
            boolean isSelf = selfId != null && selfId.equals(e.id());
            if (!inParty) {
                if (isSelf) squadMembers.add(e);
                else uninvited.add(e);
            } else if (e.inviteReply() == InviteReply.ACCEPTED || e.inviteReply() == InviteReply.PENDING
                    || e.id().equals(roster.initiatorId())) {
                squadMembers.add(e);
            } else {
                uninvited.add(e);
            }
        }
        if (squadMembers.isEmpty() && selfId != null) {
            squadMembers.add(new PlayerRosterEntry(selfId,
                    UiPlayerHeads.localPlayerName(text("player_fallback").getString()),
                    UiTheme.accent(), false, false, false, InviteReply.ACCEPTED, 0, null));
        }

        List<PlayerRosterEntry> ordered = new ArrayList<>(squadMembers.size() + uninvited.size());
        ordered.addAll(squadMembers);
        if (!isGuest) ordered.addAll(uninvited);

        if (ordered.isEmpty()) {
            selectedPlayerId = null;
            return;
        }

        int headSize = 20;
        int gap = 5;
        int pad = 5;
        int railW = headSize + pad * 2;
        int visibleCount = Math.min(ordered.size(), Math.max(1, (dockBottom - 16 - pad * 2 + gap) / (headSize + gap)));
        int railH = visibleCount * headSize + Math.max(0, visibleCount - 1) * gap + pad * 2;
        int railY = dockBottom - railH;

        // Same outer window frame as the main lobby menu
        UiDraw.cutPanel(g, railX, railY, railW, railH, UiTheme.bgWindow(), UiTheme.borderOuter());
        UiDraw.cornerTicks(g, railX, railY, railW, railH, 4, UiAnim.scaleAlpha(UiTheme.accent(), 0.72f));

        PlayerRosterEntry popoverEntry = null;
        int popoverAnchorY = 0;

        int headX = railX + pad;
        int curY = dockBottom - pad - headSize;

        for (int i = 0; i < visibleCount; i++) {
            PlayerRosterEntry m = ordered.get(i);
            boolean isSelf = selfId != null && selfId.equals(m.id());
            boolean isUninvited = uninvited.contains(m);
            boolean isPending = inParty && m.inviteReply() == InviteReply.PENDING;
            boolean isSelected = selectedPlayerId != null && selectedPlayerId.equals(m.id());

            int accentCol = isUninvited ? UiTheme.success()
                    : (isPending ? GOLD
                    : (isDuel && m.team() == 1 ? TEAM_A_COLOR
                    : (isDuel && m.team() == 2 ? TEAM_B_COLOR : UiTheme.accent())));

            boolean hov = over(mouseX, mouseY, headX, curY, headSize, headSize);
            if (hov) {
                UiCursor.requestPointer();
                String name = m.name().isBlank() ? text("player_fallback").getString() : m.name();
                railTooltip = Component.literal(name);
            }

            if (isSelected) {
                g.fill(headX - 1, curY - 1, headX + headSize + 1, curY + headSize + 1, UiTheme.accent());
            }
            UiPlayerHeads.drawHead(g, m.id(), headX, curY, headSize, accentCol, hov || isSelected ? 1.0f : 0.92f);
            if (isUninvited || isPending || (isDuel && m.team() != 0)) {
                g.fill(headX + headSize - 4, curY + headSize - 4, headX + headSize, curY + headSize, accentCol);
            }

            UUID pid = m.id();
            Runnable onClick = () -> {
                clickSound(1.15f);
                if (isSelf) {
                    selectedPlayerId = null;
                    host.openPlayerProfile(pid);
                } else {
                    selectedPlayerId = pid.equals(selectedPlayerId) ? null : pid;
                }
            };
            railZones.add(new HitZone(headX, curY, headSize, headSize, onClick, null));
            if (selectedPlayerId != null) {
                popoverZones.add(new HitZone(headX, curY, headSize, headSize, onClick, null));
            }

            if (isSelected) {
                popoverEntry = m;
                popoverAnchorY = curY;
            }
            curY -= (headSize + gap);
        }

        if (popoverEntry != null) {
            final PlayerRosterEntry targetEntry = popoverEntry;
            final int targetAnchorY = popoverAnchorY;
            final boolean targetUninvited = uninvited.contains(popoverEntry);
            pendingPopoverDraw = () -> renderPlayerPopover(g, railX, railW, targetAnchorY, headSize, targetEntry,
                    targetUninvited, inParty, isLeader, isGuest, mouseX, mouseY, host);
        } else if (selectedPlayerId != null) {
            selectedPlayerId = null;
        }
    }

    private void renderPlayerPopover(
            GuiGraphicsExtractor g, int railX, int railW, int anchorY, int headSize,
            PlayerRosterEntry target, boolean isUninvited, boolean inParty, boolean isLeader, boolean isGuest,
            int mouseX, int mouseY, SoloRoundScreen host
    ) {
        UUID pid = target.id();
        boolean isPending = inParty && target.inviteReply() == InviteReply.PENDING;
        boolean isAccepted = inParty && !isUninvited && !isPending;
        boolean canInvite = isUninvited && !isGuest;
        boolean canTransfer = isLeader && inParty && isAccepted;
        boolean canKick = isLeader && inParty && (isAccepted || isPending);

        int btnCount = 1 + (canInvite ? 1 : 0) + (canTransfer ? 1 : 0) + (canKick ? 1 : 0);
        int btnSize = 20;
        int btnGap = 4;
        int pad = 5;
        int rowW = btnCount * btnSize + Math.max(0, btnCount - 1) * btnGap;
        int popW = rowW + pad * 2;
        int popH = btnSize + pad * 2;

        int stemW = 4;
        boolean onRight = (railX + railW + stemW + popW <= g.guiWidth() - 6);
        int popX = onRight ? (railX + railW + stemW) : (railX - stemW - popW);
        int popY = Math.clamp(anchorY + (headSize - popH) / 2, 8, g.guiHeight() - popH - 8);

        // Opaque slate card background (same look as mode-settings card) + solid flush stem
        int cardBg = UiColors.mix(UiTheme.bgWindow(), 0xFF2A303A, 0.30f);
        UiDraw.cutPanel(g, popX, popY, popW, popH, cardBg, UiTheme.borderOuter());
        UiDraw.cornerTicks(g, popX, popY, popW, popH, 4, UiAnim.scaleAlpha(UiTheme.accent(), 0.78f));

        int stemY = Math.clamp(anchorY + headSize / 2 - 4, popY + 4, popY + popH - 12);
        int sx0 = onRight ? (railX + railW - 1) : (popX + popW - 1);
        int sx1 = onRight ? (popX + 1) : (railX + 1);
        g.fill(sx0, stemY, sx1, stemY + 8, cardBg);
        g.fill(sx0, stemY, sx1, stemY + 1, UiTheme.borderOuter());
        g.fill(sx0, stemY + 7, sx1, stemY + 8, UiTheme.borderOuter());

        int bx = popX + pad;
        int by = popY + pad;

        // Profile
        bx = drawPopoverIconBtn(g, bx, by, btnSize, UiTheme.ICON.STAR, UiTheme.accent(), false,
                text("mp.open_profile_tip"), mouseX, mouseY, () -> {
                    clickSound(1.15f);
                    selectedPlayerId = null;
                    host.openPlayerProfile(pid);
                }) + btnGap;

        if (canInvite) {
            bx = drawPopoverIconBtn(g, bx, by, btnSize, UiTheme.ICON.PLUS, UiTheme.success(), true,
                    text("mp.invite_btn"), mouseX, mouseY, () -> {
                        clickSound(1.25f);
                        selectedPlayerId = null;
                        MpClientState.sendTargetAction(LobbyActionType.INVITE_PLAYER, pid, SoloLobbyConfig.currentPartyConfig());
                    }) + btnGap;
        }
        if (canTransfer) {
            bx = drawPopoverIconBtn(g, bx, by, btnSize, UiTheme.ICON.TROPHY, GOLD, false,
                    text("mp.transfer_leader_tip"), mouseX, mouseY, () -> {
                        clickSound(1.15f);
                        selectedPlayerId = null;
                        MpClientState.sendTargetAction(LobbyActionType.TRANSFER_LEADER, pid);
                    }) + btnGap;
        }
        if (canKick) {
            drawPopoverIconBtn(g, bx, by, btnSize, UiTheme.ICON.CLOSE, UiTheme.danger(), false,
                    text("mp.kick_tip"), mouseX, mouseY, () -> {
                        clickSound(0.95f);
                        selectedPlayerId = null;
                        MpClientState.sendTargetAction(LobbyActionType.KICK_PLAYER, pid);
                    });
        }
    }

    private int drawPopoverIconBtn(
            GuiGraphicsExtractor g, int x, int y, int size, UiTheme.ICON icon, int accent, boolean tintedIdle,
            Component tip, int mouseX, int mouseY, Runnable action
    ) {
        boolean hov = over(mouseX, mouseY, x, y, size, size);
        if (hov) {
            UiCursor.requestPointer();
            railTooltip = tip;
        }
        int bg = hov ? UiAnim.scaleAlpha(accent, 0.26f)
                : (tintedIdle ? UiAnim.scaleAlpha(accent, 0.14f) : UiTheme.bgInput());
        int rim = hov ? accent : (tintedIdle ? UiAnim.scaleAlpha(accent, 0.72f) : UiTheme.borderSubtle());
        int iconCol = hov ? UiTheme.textPrimary() : (tintedIdle ? accent : UiTheme.textMuted());
        UiDraw.cutPanel(g, x, y, size, size, bg, rim);
        UiDraw.icon(g, icon, x + (size - 10) / 2, y + (size - 10) / 2, 10, iconCol);
        popoverZones.add(new HitZone(x, y, size, size, action, tip));
        return x + size;
    }

    private void renderCycler(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, Component value,
                              boolean enabled, Component tip, Runnable prev, Runnable next, int mouseX, int mouseY) {
        int arrowW = 15;
        boolean overAll = !inviteDropdownOpen && over(mouseX, mouseY, x, y, w, h);
        boolean overL = enabled && !inviteDropdownOpen && over(mouseX, mouseY, x, y, arrowW, h);
        boolean overR = enabled && !inviteDropdownOpen && over(mouseX, mouseY, x + w - arrowW, y, arrowW, h);
        if (enabled && overAll) UiCursor.requestPointer();
        if (overAll && tip != null) hoveredTooltip = tip;

        UiDraw.cutPanel(g, x, y, w, h,
                (enabled && overAll) ? UiTheme.bgButtonHover() : UiTheme.bgInput(),
                (enabled && overAll) ? UiTheme.borderHover() : UiTheme.borderSubtle());

        if (enabled) {
            UiDraw.icon(g, UiTheme.ICON.ARROW_LEFT, x + 4, y + 5, 8, overL ? UiTheme.accent() : UiTheme.textDim());
            UiDraw.icon(g, UiTheme.ICON.ARROW_RIGHT, x + w - 12, y + 5, 8, overR ? UiTheme.accent() : UiTheme.textDim());
            zones.add(new HitZone(x, y, arrowW, h, () -> { clickSound(1.05f); prev.run(); }, tip));
            zones.add(new HitZone(x + arrowW, y, w - arrowW, h, () -> { clickSound(1.15f); next.run(); }, tip));
        }

        int txtMax = Math.max(16, w - (enabled ? arrowW * 2 + 2 : 10));
        String s = font.plainSubstrByWidth(value.getString(), txtMax);
        g.text(font, s, x + (w - font.width(s)) / 2, y + 5,
                enabled ? UiTheme.textPrimary() : UiTheme.textMuted(), false);
    }

    private void renderVariantPill(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                   UiTheme.ICON icon, Component label, int col, boolean active,
                                   boolean enabled, Runnable onClick, int mouseX, int mouseY) {
        boolean hov = !inviteDropdownOpen && over(mouseX, mouseY, x, y, w, h);
        if (enabled && hov) UiCursor.requestPointer();

        int bg = active ? UiAnim.scaleAlpha(col, 0.20f)
                : ((enabled && hov) ? UiTheme.bgButtonHover() : UiTheme.bgInput());
        int rim = active ? col
                : ((enabled && hov) ? UiTheme.borderHover() : UiTheme.borderSubtle());
        UiDraw.cutPanel(g, x, y, w, h, bg, rim);

        int iconSize = 10;
        int iconGap = 4;
        String txt = font.plainSubstrByWidth(label.getString(), Math.max(12, w - iconSize - iconGap - 10));
        int totalW = iconSize + iconGap + font.width(txt);
        int sx = x + (w - totalW) / 2;
        int iconCol = active ? col : (hov && enabled ? UiTheme.textPrimary() : UiTheme.textDim());
        int txtCol = active ? UiTheme.textPrimary() : (hov && enabled ? UiTheme.textPrimary() : UiTheme.textMuted());
        UiDraw.icon(g, icon, sx, y + 4, iconSize, iconCol);
        g.text(font, txt, sx + iconSize + iconGap, y + 5, txtCol, false);

        if (enabled && onClick != null) {
            zones.add(new HitZone(x, y, w, h, () -> { clickSound(1.2f); onClick.run(); }, null));
        }
    }

    private void renderTogglePill(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, Component label,
                                  int col, boolean active, boolean enabled, Component tip,
                                  Runnable onClick, int mouseX, int mouseY) {
        boolean hov = !inviteDropdownOpen && over(mouseX, mouseY, x, y, w, h);
        if (enabled && hov) UiCursor.requestPointer();
        if (hov && tip != null) hoveredTooltip = tip;

        int bg = active ? UiAnim.scaleAlpha(col, 0.20f)
                : ((enabled && hov) ? UiTheme.bgButtonHover() : UiTheme.bgInput());
        int rim = active ? col
                : ((enabled && hov) ? UiTheme.borderHover() : UiTheme.borderSubtle());
        UiDraw.cutPanel(g, x, y, w, h, bg, rim);

        String txt = font.plainSubstrByWidth(label.getString(), Math.max(10, w - 8));
        g.text(font, txt, x + (w - font.width(txt)) / 2, y + 5,
                active ? UiTheme.textPrimary() : ((enabled && hov) ? UiTheme.textPrimary() : UiTheme.textMuted()), false);

        if (enabled && onClick != null) {
            zones.add(new HitZone(x, y, w, h, () -> { clickSound(1.15f); onClick.run(); }, tip));
        }
    }

    boolean mouseClickedExternalRail(double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (selectedPlayerId != null) {
            for (HitZone z : popoverZones) {
                if (over(mx, my, z.x, z.y, z.w, z.h)) {
                    z.action.run();
                    return true;
                }
            }
            inviteDropdownOpen = false;
            selectedPlayerId = null;
            pendingPopoverDraw = null;
            return true;
        }
        for (HitZone z : railZones) {
            if (over(mx, my, z.x, z.y, z.w, z.h)) {
                z.action.run();
                return true;
            }
        }
        return false;
    }

    boolean mouseClicked(double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        for (HitZone z : zones) {
            if (over(mx, my, z.x, z.y, z.w, z.h)) {
                z.action.run();
                return true;
            }
        }
        return false;
    }

    boolean mouseScrolled(double mx, double my, double scrollY) {
        if (descMaxScroll > 0.5f && descBounds != null
                && over(mx, my, descBounds[0], descBounds[1], descBounds[2], descBounds[3])) {
            descTargetScroll = Math.clamp(descTargetScroll - (float) (scrollY * 18.0), 0.0f, descMaxScroll);
            return true;
        }
        if (modeMaxScroll <= 0.5f || modeListBounds == null) return false;
        if (!over(mx, my, modeListBounds[0], modeListBounds[1], modeListBounds[2], modeListBounds[3])) return false;
        modeTargetScroll = Math.clamp(modeTargetScroll - (float) (scrollY * 22.0), 0.0f, modeMaxScroll);
        return true;
    }

    private static UiTheme.ICON modeIcon(GameMode mode) {
        return switch (mode) {
            case CLASSIC -> UiTheme.ICON.GLOBE;
            case COUNTRY_STREAK -> UiTheme.ICON.FLAG;
            case DUELS -> UiTheme.ICON.TARGET;
            case BULLSEYE -> UiTheme.ICON.COMPASS;
            case LANDMARKS -> UiTheme.ICON.BOOKMARK;
            case LANDMARK_STREAK -> UiTheme.ICON.STAR;
        };
    }

    private static Component modeTitle(GameMode mode) {
        return switch (mode) {
            case CLASSIC -> text("mode.classic");
            case COUNTRY_STREAK -> text("mp.mode_streak_short");
            case DUELS -> text("mode.duels");
            case BULLSEYE -> text("mode.bullseye");
            case LANDMARKS -> text("mode.landmarks");
            case LANDMARK_STREAK -> text("mp.mode_landmark_streak_short");
        };
    }

    private static void syncIfPartyLeader() {
        if (MpClientState.isSelfInitiator()) {
            MpClientState.sendConfigAction(LobbyActionType.UPDATE_CONFIG, SoloLobbyConfig.currentPartyConfig());
        }
    }

    private static int timerIndex(int secs) {
        for (int i = 0; i < TIMER_OPTIONS.length; i++) {
            if (TIMER_OPTIONS[i] == secs) return i;
        }
        return 3;
    }

    private static String shortModeLabel(MatchConfig cfg) {
        String base = modeTitle(cfg.mode()).getString();
        if (cfg.mode() == GameMode.DUELS) {
            return base + " · " + text(cfg.duelTeams() ? "duel.format_teams" : "duel.format_1v1").getString();
        }
        boolean isCoop = cfg.mode() == GameMode.BULLSEYE || cfg.coop();
        return base + " · " + text(isCoop ? "mp.card_coop_title" : "mp.ffa_short").getString();
    }

    private static boolean over(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static void clickSound(float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, pitch));
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("earthgps.solo." + key, args);
    }
}
