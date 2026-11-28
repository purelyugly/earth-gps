package com.earthgps.client.ui;

import com.earthgps.client.ClientArnisSetup;
import com.earthgps.client.ClientGenerationState;
import com.earthgps.client.ClientKeybinds;
import com.earthgps.client.ClientPlayerProfile;
import com.earthgps.client.ClientShopState;
import com.earthgps.client.MpClientState;
import com.earthgps.game.MatchLobby;
import com.earthgps.geo.MapResultFrame;
import com.earthgps.geo.WebMercatorMap;
import com.earthgps.i18n.LangBundle;
import com.earthgps.net.MpPayloads.InviteReply;
import com.earthgps.net.MpPayloads.LobbyActionType;
import com.earthgps.net.SoloRoundPayloads;
import com.earthgps.net.SoloRoundPayloads.Action;
import com.earthgps.net.SoloRoundPayloads.ArenaSize;
import com.earthgps.net.SoloRoundPayloads.ExpandDir;
import com.earthgps.net.SoloRoundPayloads.ExpandStatus;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.Input;
import com.earthgps.net.SoloRoundPayloads.LocationPool;
import com.earthgps.net.SoloRoundPayloads.MatchConfig;
import com.earthgps.net.SoloRoundPayloads.MovementRule;
import com.earthgps.net.SoloRoundPayloads.Phase;
import com.earthgps.net.SoloRoundPayloads.Preparation;
import com.earthgps.net.SoloRoundPayloads.RoundResult;
import com.earthgps.net.SoloRoundPayloads.SoloEvent;
import com.earthgps.net.SoloRoundPayloads.State;
import com.earthgps.solo.BullseyeRules;
import com.earthgps.solo.SoloMatch;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import com.earthgps.platform.EarthGpsServices;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class SoloRoundScreen extends AnimatedScreen {
    private static final LangBundle BUNDLE = new LangBundle();
    private static final State INITIAL = new State(Phase.LOBBY, 0, List.of(), Preparation.IDLE, false, List.of(), false);
    private static final int SIDEBAR_W = 114;
    private static final int HEADER_H = 28;
    private static final int FOOTER_H = 32;
    private static final int DRAWER_PAD = 6;

    private static Level level;
    private static State state = INITIAL;
    private static boolean marked;
    private static double lat;
    private static double lon;
    private static long pinPlacedNs;
    private static int bullseyeTier = BullseyeRules.DEFAULT_TIER;
    private static RoundReveal currentReveal;

    private static String recordedMatchKey = "";
    private static int recordedRoundCount = 0;
    private static boolean recordedMatchEnd = false;

    private enum Tab { GAME, PROFILE, RECORDS, RULES, SETTINGS }

    private final InterfaceSettings settings = new InterfaceSettings();
    private final SoloProfileView profileView = new SoloProfileView();
    private final SoloUnifiedLobbyView unifiedLobby = new SoloUnifiedLobbyView();
    private final SoloLoadingView loadingView = new SoloLoadingView();
    private final SoloRecordsView recordsView = new SoloRecordsView();
    private final UiMotionStore motion = new UiMotionStore();
    private final SoloMapCamera camera = new SoloMapCamera();
    private final SoloMapRenderer mapRenderer = new SoloMapRenderer();
    private final List<FlatButton> flatButtons = new ArrayList<>();
    private final List<Renderable> allRenderables = new ArrayList<>();
    private final Set<Renderable> drawerWidgets = new HashSet<>();

    private State snapshot;
    private Tab tab = Tab.GAME;
    private java.util.UUID inspectedPlayerId;
    private int[] inspectedBackRect;
    private boolean drawer;
    private float drawerOpen;
    private int[] sidebarProfileRect;
    private float summaryScroll;
    private float summaryTargetScroll;
    private float summaryMaxScroll;
    private int[] summaryListBounds;
    private final List<int[]> summaryRowRects = new ArrayList<>();
    private int rulesScroll;
    private int rulesMaxScroll;
    private int bodyX, bodyY, bodyW, bodyH;
    private long lastFrame;
    private RoundReveal reveal;
    private SoloCelebrationOverlay celebration;
    private SoloDuelClashOverlay duelClash;
    private int selectedRound = -1;
    private int summaryLobbyRightX;
    private int summaryReplayLeftX;
    private final long openedAt = System.nanoTime();
    private int summarySoundRound = -1;
    private boolean confirmAbandon;
    private long seedCopiedUntilNs;
    private FlatButton confirm;
    private FlatButton shopBtn;
    private FlatButton nextRoundBtn;
    private int left, top, panelWidth, panelHeight;
    private int mapX, mapY, mapWidth, mapHeight, railWidth;
    private boolean viewInitialized;
    private String dropNotice = "";
    private static boolean celebrationPlayedForSummary = false;
    private static int lastDuelClashRound = -1;

    private int dropNoticeColor = UiTheme.textMuted();
    private int dropNoticeTicks = 0;

    private SoloRoundScreen() {
        super(label("title"));
        SoloLobbyConfig.ensureLoaded();
        snapshot = state;
        settings.setRebuildCallback(this::rebuildWidgets);
        settings.enableArnisSection(
                this::handleArnisInstallResult,
                () -> dropNotice,
                () -> UiAnim.scaleAlpha(dropNoticeColor, UiTheme.renderOpacity()));
        reveal = currentReveal;
    }

    public static void onMpStateUpdated() {
        SoloLobbyConfig.fallbackFromDuelsIfSolo();
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof SoloRoundScreen screen && !screen.isClosing()) {
            screen.rebuildWidgets();
        }
    }

    public static void onShopStateUpdated() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof SoloShopScreen shop && !shop.isClosing()) {
            shop.refreshFromState();
        }
    }

    public static void updateLevel(Level current) {
        if (level == current) return;
        level = current;
        state = INITIAL;
        marked = false;
        pinPlacedNs = 0L;
        bullseyeTier = BullseyeRules.DEFAULT_TIER;
        currentReveal = null;
        recordedMatchKey = "";
        recordedRoundCount = 0;
        recordedMatchEnd = false;
        celebrationPlayedForSummary = false;
        lastDuelClashRound = -1;
    }

    public static void receive(State incoming) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !MatchLobby.contains(mc.level)) return;
        updateLevel(mc.level);
        recordProfileProgress(incoming);
        boolean retainedResult = incoming.phase() == Phase.RESULT && state.phase() == Phase.RESULT
                && incoming.results().size() == state.results().size();
        Phase prevPhase = state.phase();
        int prevRound = state.round();
        boolean prevInspecting = state.inspecting();
        boolean retainedExploring = incoming.phase() == Phase.EXPLORING && prevPhase == Phase.EXPLORING
                && incoming.round() == prevRound;
        boolean retainedNonMap = incoming.phase() == prevPhase
                && (incoming.phase() == Phase.LOBBY || incoming.phase() == Phase.FAILED || incoming.phase() == Phase.SPAWN_FAILED);
        state = incoming;
        if (incoming.phase() != Phase.SUMMARY) {
            celebrationPlayedForSummary = false;
        }
        if (incoming.phase() == Phase.LOBBY) {
            lastDuelClashRound = -1;
        }
        if (retainedResult) {
            if (!prevInspecting && incoming.inspecting() && mc.gui.screen() instanceof SoloRoundScreen) {
                mc.gui.setScreen(null);
            } else if (mc.gui.screen() instanceof SoloRoundScreen screen) {
                screen.refreshResult();
            }
            return;
        }
        if (retainedExploring) {
            if (!prevInspecting && incoming.inspecting() && mc.gui.screen() instanceof SoloRoundScreen) {
                mc.gui.setScreen(null);
            } else if (mc.gui.screen() instanceof SoloRoundScreen screen) {
                screen.refreshResult();
            }
            return;
        }
        if (retainedNonMap && mc.gui.screen() instanceof SoloRoundScreen screen) {
            screen.refreshResult();
            return;
        }
        currentReveal = incoming.phase() == Phase.RESULT && !incoming.results().isEmpty()
                ? new RoundReveal(incoming.results().getLast(), true) : null;
        marked = false;
        pinPlacedNs = 0L;
        bullseyeTier = BullseyeRules.DEFAULT_TIER;
        if (incoming.phase() == Phase.EXPLORING) {
            if (prevPhase != Phase.EXPLORING || prevRound != incoming.round()) {
                ClientRoundHud.onRoundEntered(incoming.results().size() + 1, incoming.config().roundCount(),
                        incoming.config().mode(), incoming.activeEventsMask());
            }
            ClientRoundHud.receive(incoming.config().roundSeconds(), incoming.config().roundSeconds());
            if (mc.gui.screen() instanceof SoloRoundScreen) mc.gui.setScreen(null);
        } else if (incoming.phase() == Phase.RESULT || incoming.phase() == Phase.SUMMARY
                || incoming.phase() == Phase.FAILED || incoming.phase() == Phase.SPAWN_FAILED
                || mc.gui.screen() instanceof SoloRoundScreen) {
            open(mc);
        }
    }

    private void refreshResult() {
        snapshot = state;
        rebuildWidgets();
    }

    private static void recordProfileProgress(State incoming) {
        if (incoming.phase() == Phase.LOBBY
                || (incoming.phase() == Phase.GENERATING && incoming.results().isEmpty())) {
            recordedMatchKey = "";
            recordedRoundCount = 0;
            recordedMatchEnd = false;
            return;
        }
        String key = incoming.config().seedCode() + ":" + incoming.config().mode().name() + ":" + incoming.config().pool().name();
        if (!key.equals(recordedMatchKey) && incoming.results().size() <= 1) {
            recordedMatchKey = key;
            recordedRoundCount = 0;
            recordedMatchEnd = false;
        }
        if (incoming.results().size() < recordedRoundCount) {
            recordedRoundCount = 0;
            recordedMatchEnd = false;
        }
        if ((incoming.phase() == Phase.RESULT || incoming.phase() == Phase.SUMMARY)
                && incoming.results().size() > recordedRoundCount) {
            for (int i = recordedRoundCount; i < incoming.results().size(); i++) {
                ClientPlayerProfile.recordRound(incoming.config().mode(), incoming.results().get(i));
            }
            recordedRoundCount = incoming.results().size();
        }
        if (incoming.phase() == Phase.SUMMARY && !recordedMatchEnd && !incoming.results().isEmpty()) {
            String outcome = "SOLO";
            var mp = MpClientState.roundSync();
            if (mp.multiplayer()) {
                if (mp.duel() != null && mp.duel().active() && mp.duel().winningTeam() != 0) {
                    outcome = (mp.duel().winningTeam() == mp.duel().selfTeam()) ? "WIN" : "LOSS";
                } else if (mp.coop()) {
                    outcome = "COOP";
                } else if (!mp.standings().isEmpty() && Minecraft.getInstance().player != null) {
                    var selfId = Minecraft.getInstance().player.getUUID();
                    outcome = selfId.equals(mp.standings().getFirst().id()) ? "WIN" : "LOSS";
                }
            }
            ClientPlayerProfile.recordMatchEnd(
                    incoming.config().mode(),
                    incoming.config().pool(),
                    incoming.results().size(),
                    incoming.total(),
                    incoming.streak(),
                    outcome);
            recordedMatchEnd = true;
        }
    }

    public static boolean isExploring() {
        return level != null && level == Minecraft.getInstance().level && state.phase() == Phase.EXPLORING;
    }

    static State activeState() {
        return state;
    }

    public static void openShop(Minecraft mc, SoloRoundScreen parent) {
        mc.gui.setScreen(new SoloShopScreen(parent));
    }

    public static boolean isDenseFogActive() {
        return isExploring() && SoloEvent.DENSE_FOG.enabledIn(state.activeEventsMask());
    }

    static boolean isPearlsOnlyLocked() {
        return isExploring() && (state.config().movementRule() == MovementRule.PEARLS_ONLY
                || state.config().movementRule() == MovementRule.NO_MOVE);
    }

    static int activeBullseyeTier() {
        return bullseyeTier;
    }

    public static boolean isInspecting() {
        return level != null && level == Minecraft.getInstance().level
                && state.phase() == Phase.RESULT && state.inspecting();
    }

    static boolean isInLobby() {
        return level != null && level == Minecraft.getInstance().level
                && (state.phase() == Phase.LOBBY || state.phase() == Phase.FAILED || state.phase() == Phase.SPAWN_FAILED);
    }

    static boolean isGeneratingInLobby() {
        return level != null && level == Minecraft.getInstance().level
                && (state.phase() == Phase.GENERATING || state.phase() == Phase.LOADING);
    }

    static boolean isArnisAvailable() {
        return state.arnisAvailable();
    }

    static Preparation activePreparation() { return state.preparation(); }

    static boolean hasNextRoundPending() {
        if (state.phase() != Phase.RESULT) return false;
        return state.config().mode().isStreakMode()
                ? !state.streakBroken()
                : state.results().size() < state.config().roundCount();
    }

    public static boolean canQuickAdvanceFromInspect() {
        return isInspecting() && hasNextRoundPending() && !state.advancing()
                && state.preparation() == Preparation.READY;
    }

    public static void quickAdvanceFromInspect() {
        if (EarthGpsServices.network().canSendToServer(Input.TYPE)) {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
            EarthGpsServices.network().sendToServer(new Input(Action.NEXT, state.round(), lat, lon, MatchConfig.DEFAULT));
        }
    }

    static boolean hasMarkedPin() { return marked; }
    static boolean hasActiveJobForUi() { return !ClientGenerationState.activeJobs().isEmpty(); }
    static int activeRound() { return state.results().size() + 1; }
    static int activeRoundCount() { return state.config().roundCount(); }
    static int total() { return state.total(); }
    static List<RoundResult> roundResults() { return state.results(); }
    static GameMode activeMode() { return state.config().mode(); }
    static int activeStreak() { return state.streak(); }
    static ExpandStatus activeExpandStatus() { return state.expandStatus(); }
    static ExpandDir activeExpandDir() { return state.expandDir(); }

    static int clientPearlCount() {
        var player = Minecraft.getInstance().player;
        if (player == null) return 0;
        var inv = player.getInventory();
        int count = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(Items.ENDER_PEARL)) count += st.getCount();
        }
        return count;
    }

    public static void open(Minecraft mc) {
        mc.gui.setScreen(new SoloRoundScreen());
    }

    public static void openPlayerProfileGlobal(Minecraft mc, java.util.UUID playerId) {
        SoloRoundScreen screen = new SoloRoundScreen();
        mc.gui.setScreen(screen);
        screen.openPlayerProfile(playerId);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void tick() {
        super.tick();
        if (dropNoticeTicks > 0 && --dropNoticeTicks == 0) {
            dropNotice = "";
        }
        if (minecraft.gui.screen() != this || isClosing()) return;
        if (snapshot.phase() != state.phase()) {
            if (state.phase() == Phase.EXPLORING) minecraft.gui.setScreen(null);
            else open(minecraft);
        } else if ((snapshot.phase() == Phase.RESULT || snapshot.phase() == Phase.EXPLORING
                || snapshot.phase() == Phase.LOBBY || snapshot.phase() == Phase.FAILED || snapshot.phase() == Phase.SPAWN_FAILED)
                && !snapshot.equals(state)) {
            refreshResult();
        } else if (snapshot.phase() == Phase.EXPLORING && shopBtn != null) {
            if (snapshot.config().shopEnabled() && waitingNextRoundBeforeExpand()) {
                shopBtn.hoverNote(expandButtonTip());
            }
        } else if (seedCopiedUntilNs > 0L && System.nanoTime() >= seedCopiedUntilNs) {
            seedCopiedUntilNs = 0L;
            rebuildWidgets();
        }
    }

    @Override
    protected void init() {
        flatButtons.clear();
        allRenderables.clear();
        drawerWidgets.clear();
        confirm = null;
        shopBtn = null;
        nextRoundBtn = null;
        summaryLobbyRightX = 0;
        summaryReplayLeftX = 0;

        if (hasMap()) {
            panelWidth = Math.clamp((int) Math.round(width * 0.88), Math.min(460, width - 16), Math.min(720, width - 16));
            panelHeight = Math.clamp((int) Math.round(height * 0.86), Math.min(280, height - 16), Math.min(430, height - 16));
            left = (width - panelWidth) / 2;
            top = (height - panelHeight) / 2;
            railWidth = snapshot.phase() != Phase.EXPLORING && panelWidth >= 460
                    ? Math.clamp((int) Math.round(panelWidth * 0.30), 178, 210) : 0;
            mapX = left + 6;
            mapY = top + HEADER_H + 6;
            mapWidth = panelWidth - 12 - (railWidth > 0 ? railWidth + 6 : 0);
            mapHeight = panelHeight - HEADER_H - FOOTER_H - 12;

            initMapView(false);

            addTopButton(new FlatButton(left + 4, top + 4, 20, 20, Component.empty(), () -> setDrawer(!drawer))
                    .burgerGlyph(true).quiet(true).accent(UiTheme::accent).hoverNote(label("menu")), false);
            addTopButton(new FlatButton(left + panelWidth - 22, top + 6, 16, 16, Component.empty(), this::onClose)
                    .icon(UiTheme.ICON.CLOSE, 10).hoverNote(Component.translatable("earthgps.area_menu.cancel")), false);

            if ((snapshot.phase() == Phase.RESULT || snapshot.phase() == Phase.SUMMARY)
                    && !snapshot.config().seedCode().isBlank()) {
                initHeaderSeedButton();
            }
        } else {
            panelWidth = Math.min(390, width - 16);
            panelHeight = Math.min(336, height - 16);
            left = (width - panelWidth) / 2;
            top = (height - panelHeight) / 2;
            railWidth = 0;
            bodyX = left + 10;
            bodyY = top + HEADER_H + 10;
            bodyW = panelWidth - 20;
            bodyH = panelHeight - HEADER_H - 20;

            addTopButton(new FlatButton(left + 4, top + 4, 20, 20, Component.empty(), () -> setDrawer(!drawer))
                    .burgerGlyph(true).quiet(true).accent(UiTheme::accent).hoverNote(label("menu")), false);
            addTopButton(new FlatButton(left + panelWidth - 22, top + 6, 16, 16, Component.empty(), this::onClose)
                    .icon(UiTheme.ICON.CLOSE, 10).hoverNote(Component.translatable("earthgps.area_menu.cancel")), false);

            if (tab == Tab.SETTINGS) {
                settings.init(bodyX, bodyY, bodyW, bodyH);
            }
        }

        if (drawerOpen > 0.05f) {
            initMenu();
        }
        if (!hasMap() && tab != Tab.GAME) {
            return;
        }

        int footerBtnY = hasMap() ? (top + panelHeight - FOOTER_H + 6) : (bodyY + bodyH - 22);
        switch (snapshot.phase()) {
            case EXPLORING -> {
                var mp = MpClientState.roundSync();
                boolean selfLocked = mp.multiplayer() && mp.selfLockedIn();
                if (!selfLocked) {
                    int leftLimit = left + 6;
                    if (snapshot.config().shopEnabled()) {
                        Component shopLbl = label("shop.btn", ClientKeybinds.openShopKeyLabel().getString());
                        int shopW = Math.max(92, font.width(shopLbl) + 24);
                        shopBtn = addFooterButton(left + 6, footerBtnY, shopW, "shop.btn",
                                UiTheme.ICON.CART, UiTheme.accent(),
                                () -> minecraft.gui.setScreen(new SoloShopScreen(this)), false);
                        shopBtn.setMessage(shopLbl);
                        shopBtn.hoverNote(label("shop.btn_tip"));
                        leftLimit += shopW + 6;
                    }

                    String confirmKey = marked ? "confirm" : "confirm_hint";
                    int confirmW = Math.max(124, Math.max(font.width(label("confirm")), font.width(label("confirm_hint"))) + 28);
                    int confirmX = left + panelWidth - 6 - confirmW;
                    confirm = addFooterButton(confirmX, footerBtnY, confirmW,
                            confirmKey, marked ? UiTheme.ICON.CHECK : UiTheme.ICON.MAP_PIN,
                            marked ? UiTheme.success() : 0, () -> {
                                send(Action.CONFIRM);
                                confirm.active = false;
                            }, marked);
                    confirm.active = marked;

                    if (snapshot.config().mode() == GameMode.BULLSEYE) {
                        int availW = confirmX - 6 - leftLimit;
                        int pillGap = 3;
                        int pillW = Math.clamp((availW - pillGap * (BullseyeRules.TIER_COUNT - 1)) / BullseyeRules.TIER_COUNT, 42, 68);
                        int totalPillsW = pillW * BullseyeRules.TIER_COUNT + pillGap * (BullseyeRules.TIER_COUNT - 1);
                        if (totalPillsW <= availW) {
                            int px = leftLimit + Math.max(0, (availW - totalPillsW) / 2);
                            for (int t = 0; t < BullseyeRules.TIER_COUNT; t++) {
                                final int tier = t;
                                double rMeters = BullseyeRules.radiusMeters(snapshot.config().pool(), tier);
                                String rLbl = BullseyeRules.formatRadius(rMeters, lang());
                                Component tip = label("bullseye.tier_tip", rLbl,
                                        SoloResultsView.format(BullseyeRules.pointsForTier(tier), lang()));
                                FlatButton tierBtn = new FlatButton(px + t * (pillW + pillGap), footerBtnY, pillW, 20,
                                        Component.literal(rLbl), () -> {
                                            bullseyeTier = tier;
                                            rebuildWidgets();
                                            if (marked) send(Action.MARK);
                                        }).toggle(bullseyeTier == tier, UiTheme::accent).hoverNote(tip);
                                tierBtn.motion(motion.button("bullseye_tier:" + t));
                                flatButtons.add(tierBtn);
                                addRenderableWidget(tierBtn);
                            }
                        }
                    }
                }

                if (mp.multiplayer() && mp.coop() && snapshot.config().movementRule() != MovementRule.NO_MOVE) {
                    java.util.UUID selfId = UiPlayerHeads.localPlayerId();
                    int tpX = mapX + 6;
                    int tpY = mapY + 6;
                    for (var mate : MpClientState.roster().players()) {
                        if (!mate.inMatch() || (selfId != null && selfId.equals(mate.id()))) continue;
                        Component tpLbl = label("bullseye.tp_teammate", mate.name());
                        int tpW = Math.min(132, Math.max(54, font.width(tpLbl) + 20));
                        if (tpX + tpW > mapX + mapWidth - 40) break;
                        final java.util.UUID targetId = mate.id();
                        FlatButton tpBtn = new FlatButton(tpX, tpY, tpW, 18, tpLbl, () -> {
                            MpClientState.sendTargetAction(LobbyActionType.TELEPORT_TO_TEAMMATE, targetId);
                            minecraft.gui.setScreen(null);
                        }).icon(UiTheme.ICON.COMPASS, 10)
                                .accent(() -> mate.color())
                                .hoverNote(label("bullseye.tp_tip"));
                        tpBtn.motion(motion.button("tp:" + targetId));
                        flatButtons.add(tpBtn);
                        addRenderableWidget(tpBtn);
                        tpX += tpW + 4;
                    }
                }
            }
            case RESULT -> {
                var mp = MpClientState.roundSync();
                boolean isStreak = snapshot.config().mode().isStreakMode();
                boolean endMatch = isStreak
                        ? snapshot.streakBroken()
                        : snapshot.results().size() == snapshot.config().roundCount();

                if (!mp.multiplayer()) {
                    String rightKey = endMatch
                            ? (isStreak ? "streak.summary_btn" : "view_summary")
                            : (snapshot.preparation() == Preparation.FAILED ? "retry_next" : "next_round");
                    int rightW = Math.max(106, font.width(label(rightKey)) + 30);
                    int rightX = left + panelWidth - 6 - rightW;

                    int inspectW = Math.min(128, Math.max(88, font.width(label("inspect_city")) + 26));
                    if (left + 6 + inspectW + 6 <= rightX) {
                        addFooterButton(left + 6, footerBtnY, inspectW, "inspect_city", UiTheme.ICON.GLOBE, 0, () -> {
                            send(Action.INSPECT_ARENA);
                            minecraft.gui.setScreen(null);
                        }, false);
                    }

                    if (endMatch) {
                        addFooterButton(rightX, footerBtnY, rightW, rightKey,
                                isStreak ? UiTheme.ICON.FLAG : UiTheme.ICON.TROPHY, UiTheme.accent(),
                                () -> send(Action.SUMMARY), true);
                    } else {
                        int prepW = Math.max(rightW, font.width(label("prep.btn_pct", 100)) + 28);
                        int btnW = Math.min(panelWidth - 12 - inspectW - 6, prepW);
                        int btnX = left + panelWidth - 6 - btnW;
                        UiTheme.ICON icon = snapshot.preparation() == Preparation.FAILED ? UiTheme.ICON.REFRESH : UiTheme.ICON.PLAY;
                        nextRoundBtn = addFooterButton(btnX, footerBtnY, btnW, rightKey,
                                icon, UiTheme.accent(), () -> send(Action.NEXT), true);
                        syncNextRoundButton();
                    }
                }
            }
            case SUMMARY -> {
                initRoundPicker();
                int lobbyW = Math.max(96, font.width(label("lobby")) + 32);
                addFooterButton(left + 6, footerBtnY, lobbyW, "lobby", UiTheme.ICON.HOME, 0,
                        () -> send(Action.LOBBY), false);
                summaryLobbyRightX = left + 6 + lobbyW;
                if (MpClientState.isMatchLeader()) {
                    int replayW = Math.max(120, font.width(label("replay")) + 32);
                    summaryReplayLeftX = left + panelWidth - 6 - replayW;
                    addFooterButton(summaryReplayLeftX, footerBtnY, replayW, "replay",
                            UiTheme.ICON.PLAY, UiTheme.accent(), this::replaySameSettings, true);
                } else {
                    summaryReplayLeftX = left + panelWidth - 6;
                }
            }
            case GENERATING, LOADING -> {
                int half = (bodyW - 8) / 2;
                addFooterButton(bodyX, footerBtnY, half, "explore", UiTheme.ICON.BACK, 0, this::onClose, false);
                addFooterButton(bodyX + half + 8, footerBtnY, half, "cancel_loading", UiTheme.ICON.CLOSE,
                        0, () -> send(Action.ABANDON), false);
            }
            case FAILED, SPAWN_FAILED -> {
                if (snapshot.phase() == Phase.FAILED && !snapshot.arnisAvailable()) {
                    initArnisSetupButtons(footerBtnY);
                } else {
                    int half = (bodyW - 8) / 2;
                    addFooterButton(bodyX, footerBtnY, half, "explore", UiTheme.ICON.BACK, 0, this::onClose, false);
                    addFooterButton(bodyX + half + 8, footerBtnY, half, "retry", UiTheme.ICON.REFRESH, UiTheme.accent(),
                            () -> send(Action.START), true);
                }
            }
            case LOBBY -> {
                if (!snapshot.arnisAvailable()) {
                    initArnisSetupButtons(footerBtnY);
                } else {
                    initLobbyControls(footerBtnY);
                }
            }
        }
    }

    private void initHeaderSeedButton() {
        boolean copied = seedCopiedUntilNs > 0L && System.nanoTime() < seedCopiedUntilNs;
        String seed = snapshot.config().seedCode();
        Component txt = copied ? label("seed.copied") : label("seed.label", seed);
        int w = Math.min(180, font.width(txt) + 28);
        int x = left + panelWidth - 30 - w;
        FlatButton btn = new FlatButton(x, top + 4, w, 20, txt, () -> {
            minecraft.keyboardHandler.setClipboard(seed);
            seedCopiedUntilNs = System.nanoTime() + 1_800_000_000L;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.25f));
            rebuildWidgets();
        }).icon(copied ? UiTheme.ICON.CHECK : UiTheme.ICON.SHUFFLE, 12)
                .accent(copied ? UiTheme.success() : UiTheme.accent())
                .hoverNote(label("seed.copy_tip"));
        addTopButton(btn, false);
    }

    private void initArnisSetupButtons(int footerBtnY) {
        int gap = 6;
        int btnW = (bodyW - gap * 3) / 4;
        int lastW = bodyW - (btnW + gap) * 3;
        addArnisActionButton(bodyX, footerBtnY, btnW, "hub.world.folder", "hub.world.folder_hint",
                UiTheme.ICON.MAP, 0, ClientArnisSetup::openLocalFolder, false);
        addArnisActionButton(bodyX + btnW + gap, footerBtnY, btnW, "hub.world.browse", "hub.world.browse_hint",
                UiTheme.ICON.TOOLS, 0, () -> ClientArnisSetup.browseAndSelectExecutable(this::handleArnisInstallResult), false);
        addArnisActionButton(bodyX + (btnW + gap) * 2, footerBtnY, btnW, "hub.world.download", "hub.world.download_hint",
                UiTheme.ICON.ARROW_DOWN, UiTheme.accent(), ClientArnisSetup::openDownloadPage, true);
        addArnisActionButton(bodyX + (btnW + gap) * 3, footerBtnY, lastW, "hub.world.check", null,
                UiTheme.ICON.REFRESH, 0, ClientArnisSetup::triggerRecheck, false);
    }

    private void addArnisActionButton(int x, int y, int w, String labelKey, String tipKey,
                                      UiTheme.ICON icon, int accentColor, Runnable press, boolean primary) {
        FlatButton b = new FlatButton(x, y, w, 20, Component.translatable("earthgps." + labelKey), press)
                .primary(primary)
                .icon(icon, 12);
        if (accentColor != 0) b.accent(accentColor);
        if (tipKey != null) b.hoverNote(Component.translatable("earthgps." + tipKey));
        b.motion(motion.button("arnis:" + labelKey + ":" + x + ":" + y));
        flatButtons.add(b);
        addRenderableWidget(b);
    }

    private void handleArnisInstallResult(ClientArnisSetup.DropInstallResult res) {
        if (res == null) return;
        String l = lang();
        dropNotice = res.version().isBlank()
                ? BUNDLE.format(l, res.messageKey())
                : BUNDLE.format(l, res.messageKey(), res.version());
        dropNoticeColor = res.ok() ? UiTheme.success() : UiTheme.warning();
        dropNoticeTicks = 140;
        rebuildWidgets();
    }

    @Override
    public void onFilesDrop(List<Path> packs) {
        if (packs == null || packs.isEmpty() || isClosing()) return;
        dropNotice = BUNDLE.format(lang(), "earthgps.bootstrap.drop_installing");
        dropNoticeColor = UiTheme.accent();
        dropNoticeTicks = 200;
        ClientArnisSetup.installDroppedFiles(packs, this::handleArnisInstallResult);
    }

    private void initLobbyControls(int footerBtnY) {
        int gap = 8;
        if (MpClientState.isJoinedPartyGuest()) {
            addFooterButton(bodyX, footerBtnY, bodyW, "mp.leave_party", UiTheme.ICON.CLOSE, UiTheme.danger(),
                    () -> MpClientState.sendAction(LobbyActionType.LEAVE_PARTY), false);
            return;
        }
        int modCount = countActiveExtraModifiers(SoloLobbyConfig.currentUnifiedConfig());
        int moreW = Math.min(126, Math.max(88, font.width(label("more_rules")) + 28 + (modCount > 0 ? 18 : 0)));
        int startW = bodyW - moreW - gap;
        FlatButton moreBtn = addFooterButton(bodyX, footerBtnY, moreW, "more_rules", UiTheme.ICON.TOOLS, 0,
                () -> minecraft.gui.setScreen(new SoloMatchConfigScreen(this)), false)
                .hoverNote(label("more_rules.tip"));
        if (modCount > 0) {
            moreBtn.rightBadge(Component.literal(Integer.toString(modCount)), () -> 0xFFF4CC77);
        }
        FlatButton startBtn = addFooterButton(bodyX + moreW + gap, footerBtnY, startW, "start",
                UiTheme.ICON.PLAY, UiTheme.accent(), this::startConfiguredMatch, true);
        if (MpClientState.isSelfInitiator()) {
            String blockReason = MpClientState.startBlockReasonKey();
            startBtn.active = (blockReason == null);
            if (blockReason != null) {
                startBtn.hoverNote(label(blockReason));
            }
        }
    }

    private static int countActiveExtraModifiers(MatchConfig cfg) {
        int c = Integer.bitCount(cfg.eventMask() & SoloEvent.ALL_MASK);
        if (cfg.seedCode() != null && !cfg.seedCode().isBlank()) c++;
        return c;
    }

    void startConfiguredMatch() {
        SoloLobbyConfig.persist();
        sendWithConfig(Action.START, SoloLobbyConfig.currentUnifiedConfig());
    }

    void openPlayerProfile(java.util.UUID playerId) {
        java.util.UUID selfId = UiPlayerHeads.localPlayerId();
        if (playerId == null || (selfId != null && selfId.equals(playerId))) {
            inspectedPlayerId = null;
        } else {
            inspectedPlayerId = playerId;
        }
        tab = Tab.PROFILE;
        drawer = false;
        profileView.resetScroll();
        rebuildWidgets();
    }

    private void replaySameSettings() {
        MatchConfig prev = snapshot.config();
        sendWithConfig(Action.START, new MatchConfig(
                prev.mode(), prev.pool(), prev.roundCount(), prev.roundSeconds(),
                prev.arenaSize(), prev.movementRule(), prev.eventMask(), "",
                prev.coop(), prev.showOpponents(), prev.pressureSeconds(),
                prev.duelStartHp(), prev.duelTeams(), prev.eventChances(), prev.shopEnabled()));
    }

    private void handleAbandonPress() {
        if (!confirmAbandon) {
            confirmAbandon = true;
            rebuildWidgets();
            return;
        }
        confirmAbandon = false;
        drawer = false;
        send(Action.ABANDON);
    }

    private void initMapView(boolean instant) {
        if (viewInitialized) return;
        if (isSummary() && selectedRound < 0) {
            double latSpread = snapshot.results().stream()
                    .mapToDouble(r -> Math.abs(WebMercatorMap.y(r.answerLat()) - 0.5))
                    .max().orElse(0.5);
            camera.frameWorld(mapWidth, mapHeight, latSpread);
            viewInitialized = true;
            return;
        }
        RoundResult result = displayedResult();
        if (result != null) {
            MapResultFrame frame = MapResultFrame.fit(mapWidth, mapHeight,
                    result.answerLat(), result.answerLon(), result.hasGuess(), result.guessLat(), result.guessLon());
            camera.flyTo(frame, mapWidth, mapHeight, instant);
            viewInitialized = true;
        }
    }

    private void initRoundPicker() {
        if (railWidth <= 0) {
            int count = snapshot.results().size() + 1;
            int y = mapY + mapHeight - 22;
            for (int i = 0; i < count; i++) {
                int idx = i - 1;
                int x = mapX + mapWidth * i / count;
                int w = mapWidth * (i + 1) / count - mapWidth * i / count - (i == count - 1 ? 0 : 3);
                RoundResult r = i == 0 ? null : snapshot.results().get(idx);
                Component title = r == null ? label("all_rounds") : Component.literal(i + " · " + r.points());
                int tierCol = r == null ? UiTheme.accent() : RoundReveal.tierColor(r.points(), r.hasGuess());
                FlatButton b = new FlatButton(x, y, w, 18, title, () -> selectRound(idx))
                        .accent(tierCol).selected(idx == selectedRound).showAccentBar(false);
                addTopButton(b, false);
            }
            return;
        }

        int railX = mapX + mapWidth + 6;
        int summaryCardH = SoloResultsView.summaryCardHeight(mapHeight);
        int startY = mapY + summaryCardH + 6;
        int allH = 18;
        int listW = railWidth - 16;

        FlatButton allBtn = new FlatButton(railX + 8, startY, listW, allH, label("all_rounds"), () -> selectRound(-1))
                .icon(UiTheme.ICON.GLOBE, 12).accent(UiTheme::accent).selected(selectedRound < 0).showAccentBar(false);
        addTopButton(allBtn, false);
    }

    private void renderSummaryRoundList(GuiGraphicsExtractor g, int mouseX, int mouseY, float dt) {
        summaryListBounds = null;
        summaryRowRects.clear();
        if (!isSummary() || railWidth <= 0) return;

        int count = snapshot.results().size();
        int railX = mapX + mapWidth + 6;
        int summaryCardH = SoloResultsView.summaryCardHeight(mapHeight);
        int listX = railX + 8;
        int listY = mapY + summaryCardH + 6 + 18 + 5;
        int listW = railWidth - 16;
        int listH = Math.max(0, (mapY + mapHeight - 6) - listY);
        if (listH < 16 || count == 0) return;

        int rowH = 22;
        int rowGap = 4;
        int totalH = count * (rowH + rowGap) - rowGap;
        summaryMaxScroll = Math.max(0f, totalH - listH);
        summaryTargetScroll = Math.clamp(summaryTargetScroll, 0f, summaryMaxScroll);
        summaryScroll = UiAnim.approach(summaryScroll, summaryTargetScroll, 18.0f, dt);

        boolean hasScroll = summaryMaxScroll > 0.5f;
        int cardW = hasScroll ? (listW - 6) : listW;
        boolean allowHover = !drawer && drawerOpen < 0.05f
                && mouseX >= listX && mouseX < listX + cardW && mouseY >= listY && mouseY < listY + listH;
        boolean isStreak = snapshot.config().mode().isStreakMode();

        summaryListBounds = new int[]{listX, listY, listW, listH};
        int cy = listY - Math.round(summaryScroll);

        g.enableScissor(listX, listY, listX + listW, listY + listH);
        for (int i = 0; i < count; i++) {
            RoundResult r = snapshot.results().get(i);
            int tierCol = isStreak
                    ? (r.countryCorrect() ? UiTheme.success() : UiTheme.danger())
                    : RoundReveal.tierColor(r.points(), r.hasGuess());
            boolean sel = (i == selectedRound);
            boolean hov = allowHover && mouseY >= cy && mouseY < cy + rowH;
            if (hov) UiCursor.requestPointer();

            int bg = sel ? UiAnim.scaleAlpha(tierCol, 0.20f)
                    : (hov ? UiTheme.bgButtonHover() : UiTheme.bgInput());
            int rim = sel ? tierCol : (hov ? UiTheme.borderHover() : UiTheme.borderSubtle());
            UiDraw.cutPanel(g, listX, cy, cardW, rowH, bg, rim);
            if (sel) UiDraw.leftAccentBar(g, listX, cy, rowH, tierCol);

            String ptsStr = SoloResultsView.format(r.points(), lang());
            int ptsW = font.width(ptsStr);
            int ptsX = listX + cardW - 6 - ptsW;
            g.text(font, ptsStr, ptsX, cy + 7, tierCol, false);

            String labelTxt = (i + 1) + ". " + SoloResultsView.city(r).getString();
            int nameX = listX + (sel ? 8 : 6);
            int nameMaxW = Math.max(20, ptsX - nameX - 5);
            g.text(font, font.plainSubstrByWidth(labelTxt, nameMaxW), nameX, cy + 7,
                    (sel || hov) ? UiTheme.textPrimary() : UiTheme.textMuted(), false);

            int visTop = Math.max(cy, listY);
            int visBot = Math.min(cy + rowH, listY + listH);
            summaryRowRects.add(new int[]{listX, visTop, cardW, Math.max(0, visBot - visTop)});
            cy += rowH + rowGap;
        }
        g.disableScissor();

        if (hasScroll) {
            UiDraw.scrollbar(g, listX + listW - 3, listY + 1, listH - 2, summaryScroll, (int) Math.ceil(summaryMaxScroll), listH);
        }
    }

    private void selectRound(int index) {
        selectedRound = index;
        reveal = index < 0 ? null : new RoundReveal(snapshot.results().get(index), false);
        camera.reset();
        viewInitialized = false;
        rebuildWidgets();
    }

    private void initMenu() {
        int dx = drawerX();
        int dy = drawerY();
        int tabX = dx + 7;
        int tabTopY = dy + 8;
        if (hasMap()) {
            int dw = drawerFullWidth();
            int dh = drawerHeight();
            bodyX = dx + SIDEBAR_W + 10;
            bodyY = dy + 10;
            bodyW = dx + dw - bodyX - 10;
            bodyH = dh - 20;
        }
        int idx = 0;
        addTab(Tab.GAME, "game", UiTheme.ICON.GLOBE, idx++, tabX, tabTopY);
        addTab(Tab.RECORDS, "records", UiTheme.ICON.TROPHY, idx++, tabX, tabTopY);
        addTab(Tab.RULES, "rules_title", UiTheme.ICON.BOOK, idx++, tabX, tabTopY);
        addTab(Tab.SETTINGS, "nav.settings", UiTheme.ICON.TOOLS, idx, tabX, tabTopY);
        if (hasMap() && (snapshot.phase() == Phase.EXPLORING || snapshot.phase() == Phase.RESULT)) {
            int giveUpY = dy + drawerHeight() - 32 - 26;
            if (giveUpY >= tabTopY + 4 * 24 + 4) {
                String giveUpKey = confirmAbandon ? "give_up_confirm" : "give_up";
                FlatButton giveUpBtn = new FlatButton(tabX, giveUpY, SIDEBAR_W - 14, 20,
                        label(giveUpKey), this::handleAbandonPress)
                        .icon(UiTheme.ICON.CLOSE, 12)
                        .quiet(false)
                        .primary(true)
                        .alignLeft(true)
                        .accent(UiTheme.danger())
                        .selected(confirmAbandon)
                        .showAccentBar(false);
                addTopButton(giveUpBtn, true);
            }
        }
        if (hasMap() && tab == Tab.SETTINGS) settings.init(bodyX, bodyY, bodyW, bodyH);
    }

    private void addTab(Tab value, String key, UiTheme.ICON icon, int index, int tabX, int tabTopY) {
        FlatButton button = new FlatButton(tabX, tabTopY + index * 24, SIDEBAR_W - 14, 20,
                label(key), () -> {
                    if (hasMap() && value == Tab.GAME) {
                        setDrawer(false);
                    } else {
                        tab = value;
                        inspectedPlayerId = null;
                        unifiedLobby.closeDropdown();
                        profileView.resetScroll();
                        recordsView.resetScroll();
                        if (!hasMap()) {
                            drawer = false;
                        }
                        rebuildWidgets();
                    }
                }).icon(icon, 12).quiet(true).alignLeft(true).accent(UiTheme::accent)
                .selected(tab == value).showAccentBar(false);
        addTopButton(button, true);
    }

    private void setDrawer(boolean visible) {
        drawer = visible;
        if (!visible) {
            confirmAbandon = false;
        }
        if (hasMap()) {
            tab = Tab.GAME;
        }
        if (visible) {
            unifiedLobby.closeDropdown();
        }
        rebuildWidgets();
    }

    @Override
    protected <T extends net.minecraft.client.gui.components.events.GuiEventListener & Renderable & net.minecraft.client.gui.narration.NarratableEntry> T addRenderableWidget(T widget) {
        allRenderables.add(widget);
        return super.addRenderableWidget(widget);
    }

    private FlatButton addTopButton(FlatButton b, boolean isDrawer) {
        b.motion(motion.button("top:" + (b.getX() - left) + ":" + (b.getY() - top)));
        flatButtons.add(b);
        if (isDrawer) drawerWidgets.add(b);
        return addRenderableWidget(b);
    }

    private FlatButton addFooterButton(int x, int y, int w, String key, UiTheme.ICON icon,
                                       int accentColor, Runnable press, boolean primary) {
        FlatButton b = new FlatButton(x, y, w, 20, label(key), press).primary(primary);
        if (icon != null) b.icon(icon, 12);
        if (accentColor != 0) b.accent(accentColor);
        b.motion(motion.button("act:" + key + ":" + x + ":" + y));
        flatButtons.add(b);
        return addRenderableWidget(b);
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        float dt = UiAnim.deltaSeconds(now, lastFrame);
        lastFrame = now;

        float targetDrawer = drawer ? 1.0f : 0.0f;
        boolean hadDrawerWidgets = drawerOpen > 0.05f;
        drawerOpen = UiAnim.approach(drawerOpen, targetDrawer, 16.0f, dt);
        boolean hasDrawerWidgetsNow = drawerOpen > 0.05f;
        if (hadDrawerWidgets != hasDrawerWidgetsNow) {
            rebuildWidgets();
        }

        UiDraw.window(g, left, top, panelWidth, panelHeight, HEADER_H);
        renderHeader(g);

        int nonDrawerMx = drawerOpen > 0.25f ? -1000 : mouseX;
        int nonDrawerMy = drawerOpen > 0.25f ? -1000 : mouseY;

        if (hasMap()) {
            camera.update(dt, mapWidth, mapHeight, snapshot.phase() == Phase.EXPLORING);
            if (ClientUiConfig.menuShowBorder()) {
                g.horizontalLine(left + 1, left + panelWidth - 2, top + panelHeight - FOOTER_H, UiTheme.borderSubtle());
            }

            double summaryElapsedMs = (now - openedAt) / 1_000_000.0;
            if (isSummary() && selectedRound < 0) {
                tickSummarySounds(summaryElapsedMs);
            }

            boolean mapHovered = !drawer && !isClosing() && insideMap(mouseX, mouseY);
            mapRenderer.render(g, font, mapX, mapY, mapWidth, mapHeight, camera, snapshot, reveal,
                    snapshot.phase() == Phase.EXPLORING, marked, lat, lon, pinPlacedNs,
                    isSummary(), selectedRound, summaryElapsedMs, mouseX, mouseY, mapHovered, lang());

            if (railWidth > 0) {
                renderResultsRail(g, summaryElapsedMs, mouseX, mouseY, dt);
            } else {
                renderCompactStatus(g);
            }
            if (snapshot.phase() == Phase.RESULT && nextRoundBtn != null) {
                syncNextRoundButton();
            }

            for (Renderable renderable : this.allRenderables) {
                if (!drawerWidgets.contains(renderable)) {
                    boolean isHeaderBtn = renderable instanceof FlatButton fb && fb.getY() < top + HEADER_H;
                    renderable.extractRenderState(g, isHeaderBtn ? mouseX : nonDrawerMx, isHeaderBtn ? mouseY : nonDrawerMy, partialTick);
                }
            }

            if (drawerOpen > 0.01f) {
                renderAnimatedDrawer(g, mouseX, mouseY, partialTick, dt);
            }
            if (isSummary() && !drawer) {
                int retSecs = ClientRoundHud.summaryReturnSecondsLeft();
                if (retSecs > 0 && summaryLobbyRightX > 0) {
                    String retTxt = label("summary.auto_lobby", retSecs).getString();
                    int rx = summaryLobbyRightX + 8;
                    int ry = top + panelHeight - FOOTER_H + 12;
                    int maxW = Math.max(0, summaryReplayLeftX - rx - 8);
                    if (maxW > 20) {
                        g.text(font, font.plainSubstrByWidth(retTxt, maxW), rx, ry, UiTheme.textMuted(), false);
                    }
                }
            }
            if (snapshot.phase() == Phase.RESULT && !drawer && snapshot.config().mode() == GameMode.DUELS) {
                var d = MpClientState.roundSync().duel();
                if (d != null && d.active()) {
                    if (duelClash == null && lastDuelClashRound != snapshot.round()) {
                        lastDuelClashRound = snapshot.round();
                        duelClash = new SoloDuelClashOverlay(d, MpClientState.roundSync().standings(),
                                snapshot.results().size(), lang(), false);
                    }
                    if (duelClash != null && duelClash.isActive(summaryElapsedMs)) {
                        duelClash.render(g, font, left, top + HEADER_H, panelWidth, panelHeight - HEADER_H, summaryElapsedMs);
                    }
                }
            }
            if (isSummary() && selectedRound < 0 && !drawer) {
                var mp = MpClientState.roundSync();
                boolean duelFinale = snapshot.config().mode() == GameMode.DUELS
                        && mp.duel() != null && mp.duel().active() && mp.duel().winningTeam() != 0;
                if (duelFinale) {
                    if (duelClash == null && !celebrationPlayedForSummary) {
                        celebrationPlayedForSummary = true;
                        duelClash = new SoloDuelClashOverlay(mp.duel(), mp.standings(),
                                snapshot.results().size(), lang(), true);
                    }
                    if (duelClash != null && duelClash.isActive(summaryElapsedMs)) {
                        duelClash.render(g, font, left, top + HEADER_H, panelWidth, panelHeight - HEADER_H, summaryElapsedMs);
                    }
                } else {
                    if (celebration == null && !celebrationPlayedForSummary) {
                        celebrationPlayedForSummary = true;
                        celebration = new SoloCelebrationOverlay(snapshot, lang());
                    }
                    if (celebration != null) {
                        celebration.render(g, font, left, top + HEADER_H, panelWidth, panelHeight - HEADER_H, summaryElapsedMs);
                    }
                }
            }
        } else {
            renderTabBody(g, nonDrawerMx, nonDrawerMy, dt);
            if (!drawer) {
                unifiedLobby.renderExternalPlayerRail(g, font, left + panelWidth, top + panelHeight, nonDrawerMx, nonDrawerMy, this);
            } else {
                unifiedLobby.closeDropdown();
            }
            boolean popOpen = !drawer && unifiedLobby.hasPopoverOpen();
            for (Renderable renderable : this.allRenderables) {
                if (!drawerWidgets.contains(renderable)) {
                    boolean isHeaderBtn = renderable instanceof FlatButton fb && fb.getY() < top + HEADER_H;
                    int rmx = isHeaderBtn ? mouseX : (popOpen ? -1000 : nonDrawerMx);
                    int rmy = isHeaderBtn ? mouseY : (popOpen ? -1000 : nonDrawerMy);
                    renderable.extractRenderState(g, rmx, rmy, partialTick);
                }
            }
            if (popOpen) {
                unifiedLobby.renderPopoverOverlay();
            }
            if (drawerOpen > 0.01f) {
                renderAnimatedDrawer(g, mouseX, mouseY, partialTick, dt);
            }
        }

        updateCursorAndTooltips(g, mouseX, mouseY);
    }

    private void tickSummarySounds(double summaryElapsedMs) {
        int count = snapshot.results().size();
        for (int i = 0; i < count; i++) {
            if (summarySoundRound >= i) continue;
            double targetMs = SoloMapRenderer.SUMMARY_SLOT_START_MS + i * SoloMapRenderer.SUMMARY_SLOT_STEP_MS + 360.0;
            if (summaryElapsedMs >= targetMs) {
                summarySoundRound = i;
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
                        SoundEvents.UI_BUTTON_CLICK, 1.35f + i * 0.06f));
                if (i == count - 1 && snapshot.newRecord()) {
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
                            SoundEvents.PLAYER_LEVELUP, 1.20f, 0.28f));
                }
            }
        }
    }

    private void renderHeader(GuiGraphicsExtractor g) {
        UiTheme.ICON titleIcon = switch (snapshot.phase()) {
            case SUMMARY -> UiTheme.ICON.TROPHY;
            case RESULT -> UiTheme.ICON.FLAG;
            case EXPLORING -> UiTheme.ICON.MAP_PIN;
            default -> switch (tab) {
                case RECORDS -> UiTheme.ICON.TROPHY;
                case RULES -> UiTheme.ICON.BOOK;
                case SETTINGS -> UiTheme.ICON.TOOLS;
                case PROFILE -> UiTheme.ICON.STAR;
                case GAME -> UiTheme.ICON.GLOBE;
            };
        };
        boolean isStreak = snapshot.config().mode().isStreakMode();
        boolean isDuel = snapshot.config().mode() == GameMode.DUELS;
        Component heading = switch (snapshot.phase()) {
            case SUMMARY -> label(isDuel ? "duel.summary_title" : (isStreak ? "streak.summary_title" : "summary"));
            case RESULT -> isDuel
                    ? label("duel.round_result", snapshot.results().size())
                    : isStreak
                    ? label("streak.round_result", snapshot.results().size())
                    : label("round_result", snapshot.results().size(), snapshot.config().roundCount());
            case EXPLORING -> label("guess");
            default -> switch (tab) {
                case RECORDS -> label("records");
                case RULES -> label("rules_title");
                case SETTINGS -> label("nav.settings");
                case PROFILE -> label("profile");
                case GAME -> title;
            };
        };
        int iconX = left + 28;
        UiDraw.icon(g, titleIcon, iconX, top + 8, 12, UiTheme.accent());
        int titleX = iconX + 16;

        int rightReserve = 30;
        if (snapshot.phase() == Phase.EXPLORING) {
            int sec = ClientRoundHud.secondsLeft();
            int totalSec = ClientRoundHud.totalDurationSeconds();
            int clockCol = (totalSec > 0 && sec <= 10) ? UiTheme.danger()
                    : (totalSec > 0 && sec <= 30) ? UiTheme.warning() : UiTheme.accent();
            String timeStr = ClientRoundHud.formattedTime();
            int clockPillW = font.width(timeStr) + 30;
            int clockPillX = left + panelWidth - 30 - clockPillW;
            UiDraw.cutPanel(g, clockPillX, top + 5, clockPillW, 18, UiTheme.bgInput(),
                    UiAnim.scaleAlpha(clockCol, 0.72f));
            UiDraw.icon(g, UiTheme.ICON.CLOCK, clockPillX + 7, top + 8, 12, clockCol);
            g.text(font, timeStr, clockPillX + 22, top + 10, UiTheme.textPrimary(), false);

            String roundTag = isStreak
                    ? label("streak.hud", activeStreak()).getString()
                    : isDuel
                    ? label("duel.hud_round", activeRound()).getString()
                    : (activeRound() + "/" + snapshot.config().roundCount() + " · " + SoloResultsView.format(total(), lang()));
            int scorePillW = font.width(roundTag) + 30;
            int scorePillX = clockPillX - scorePillW - 6;
            if (scorePillX > titleX + 80) {
                UiDraw.cutPanel(g, scorePillX, top + 5, scorePillW, 18, UiTheme.bgInput(), UiTheme.borderSubtle());
                UiDraw.icon(g, isStreak ? UiTheme.ICON.FLAG : UiTheme.ICON.TROPHY, scorePillX + 7, top + 8, 12, UiTheme.accent());
                g.text(font, roundTag, scorePillX + 22, top + 10, UiTheme.textMuted(), false);
                rightReserve = left + panelWidth - scorePillX + 8;
            } else {
                rightReserve = left + panelWidth - clockPillX + 8;
            }
        } else if ((snapshot.phase() == Phase.RESULT || snapshot.phase() == Phase.SUMMARY)
                && !snapshot.config().seedCode().isBlank()) {
            rightReserve = 216;
        }

        int maxTitleW = Math.max(40, panelWidth - (titleX - left) - rightReserve);
        String clipped = font.plainSubstrByWidth(heading.getString(), maxTitleW);
        g.text(font, clipped, titleX, top + 10, UiTheme.textPrimary(), UiDraw.menuTextShadow());
    }

    private void syncNextRoundButton() {
        if (nextRoundBtn == null) return;
        Preparation prep = snapshot.preparation();
        if (prep == Preparation.GENERATING || prep == Preparation.LOADING) {
            int pct = SoloResultsView.liveActivePercent();
            nextRoundBtn.setMessage(pct >= 0 ? label("prep.btn_pct", pct) : label("prep.btn_wait"));
            nextRoundBtn.icon(UiTheme.ICON.REFRESH, 12);
            nextRoundBtn.progress(pct >= 0 ? (pct / 100.0f) : -2.0f);
            nextRoundBtn.active = false;
        } else if (prep == Preparation.FAILED) {
            nextRoundBtn.setMessage(label("retry_next"));
            nextRoundBtn.icon(UiTheme.ICON.REFRESH, 12);
            nextRoundBtn.progress(-1.0f);
            nextRoundBtn.active = canAdvanceResult();
        } else {
            nextRoundBtn.setMessage(label("next_round"));
            nextRoundBtn.icon(UiTheme.ICON.PLAY, 12);
            nextRoundBtn.progress(-1.0f);
            nextRoundBtn.active = canAdvanceResult();
        }
    }

    private void renderResultsRail(GuiGraphicsExtractor g, double summaryElapsedMs, int mouseX, int mouseY, float dt) {
        int rx = mapX + mapWidth + 6;
        int ry = mapY;
        String language = lang();
        if (isSummary()) {
            SoloResultsView.summary(g, font, rx, ry, railWidth, mapHeight, snapshot, language, summaryElapsedMs);
            renderSummaryRoundList(g, mouseX, mouseY, dt);
        } else {
            SoloResultsView.round(g, font, rx, ry, railWidth, mapHeight, snapshot, reveal, language, mouseX, mouseY, dt);
        }
    }

    private void renderCompactStatus(GuiGraphicsExtractor g) {
        if (snapshot.phase() == Phase.EXPLORING) return;
        int y = top + panelHeight - FOOTER_H + 11;
        Component cap = reveal == null ? label("summary_hint") : reveal.caption(lang());
        String s = font.plainSubstrByWidth(cap.getString(), Math.max(40, panelWidth - 260));
        g.text(font, s, left + 96, y, UiTheme.textPrimary(), false);
    }

    private void renderAnimatedDrawer(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick, float dt) {
        int dx = drawerX();
        int dy = drawerY();
        int fullW = drawerFullWidth();
        int dh = drawerHeight();
        int curW = Math.clamp(Math.round(fullW * drawerOpen), 4, fullW);

        g.fill(left + 1, top + HEADER_H + 1, left + panelWidth - 1, top + panelHeight - 1,
                UiAnim.scaleAlpha(0x8A000000, drawerOpen));

        g.enableScissor(dx, dy, dx + curW, dy + dh);
        int bg = UiAnim.scaleAlpha(UiTheme.bgWindow(), 0.98f);
        UiDraw.cutPanel(g, dx, dy, fullW, dh, bg, UiTheme.borderOuter());
        renderSidebarProfileChip(g, dx + 7, dy + dh - 32, SIDEBAR_W - 14, mouseX, mouseY);
        if (hasMap() && tab != Tab.GAME) {
            g.verticalLine(dx + SIDEBAR_W, dy + 2, dy + dh - 3, UiTheme.borderSubtle());
            renderTabBody(g, mouseX, mouseY, dt);
        }
        for (Renderable renderable : this.allRenderables) {
            if (drawerWidgets.contains(renderable)) {
                renderable.extractRenderState(g, mouseX, mouseY, partialTick);
            }
        }
        g.disableScissor();
    }

    private void renderSidebarProfileChip(GuiGraphicsExtractor g, int x, int y, int w, int mouseX, int mouseY) {
        sidebarProfileRect = null;
        int minTop = drawerY() + 8 + 4 * 24 + 6;
        if (y < minTop) return;
        int h = 24;
        boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        boolean active = tab == Tab.PROFILE && inspectedPlayerId == null;
        if (hovered) UiCursor.requestPointer();
        int bg = active ? UiAnim.scaleAlpha(UiTheme.accent(), 0.16f)
                : (hovered ? UiTheme.bgButtonHover() : UiTheme.bgInput());
        int rim = active ? UiTheme.accent() : (hovered ? UiTheme.borderHover() : UiTheme.borderSubtle());
        UiDraw.cutPanel(g, x, y, w, h, bg, rim);
        UiPlayerHeads.drawHead(g, UiPlayerHeads.localPlayerId(), x + 4, y + 4, 16, 0);
        String name = UiPlayerHeads.localPlayerName(label("player_fallback").getString());
        g.text(font, font.plainSubstrByWidth(name, Math.max(20, w - 28)), x + 24, y + 8,
                (active || hovered) ? UiTheme.textPrimary() : UiTheme.textMuted(), false);
        sidebarProfileRect = new int[]{x, y, w, h};
    }

    private void renderTabBody(GuiGraphicsExtractor g, int mouseX, int mouseY, float dt) {
        inspectedBackRect = null;
        switch (tab) {
            case PROFILE -> {
                if (inspectedPlayerId != null) {
                    var found = MpClientState.players().stream()
                            .filter(p -> inspectedPlayerId.equals(p.id())).findFirst().orElse(null);
                    if (found != null) {
                        renderInspectedTeammateProfile(g, bodyX, bodyY, bodyW, bodyH, found, mouseX, mouseY);
                        return;
                    }
                    inspectedPlayerId = null;
                }
                profileView.render(g, font, bodyX, bodyY, bodyW, bodyH, lang(), mouseX, mouseY, dt);
            }
            case RECORDS -> recordsView.render(g, font, bodyX, bodyY, bodyW, bodyH, snapshot, lang(), mouseX, mouseY, dt);
            case RULES -> rulesMaxScroll = SoloLobbyViews.renderRules(g, font, bodyX, bodyY, bodyW, bodyH, rulesScroll);
            case SETTINGS -> settings.render(font, g, bodyX, bodyY, bodyW, bodyH, mouseX, mouseY, dt);
            case GAME -> {
                if (!hasMap()) {
                    int noticeCol = UiAnim.scaleAlpha(dropNoticeColor, UiTheme.renderOpacity());
                    switch (snapshot.phase()) {
                        case LOBBY -> {
                            if (!snapshot.arnisAvailable()) {
                                SoloLobbyViews.renderArnisSetup(g, font, bodyX, bodyY, bodyW, bodyH, dropNotice, noticeCol);
                            } else {
                                unifiedLobby.render(g, font, bodyX, bodyY, bodyW, bodyH, snapshot, mouseX, mouseY, dt, lang(), this);
                            }
                        }
                        case GENERATING, LOADING -> loadingView.render(g, font, bodyX, bodyY, bodyW, bodyH, snapshot, mouseX, mouseY);
                        default -> SoloLobbyViews.renderFailed(g, font, bodyX, bodyY, bodyW, bodyH, snapshot, dropNotice, noticeCol);
                    }
                }
            }
        }
    }

    private void renderInspectedTeammateProfile(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                                com.earthgps.net.MpPayloads.PlayerRosterEntry entry, int mouseX, int mouseY) {
        Component backLbl = label("game");
        int backW = Math.min(82, font.width(backLbl) + 22);
        boolean backHov = mouseX >= x && mouseX < x + backW && mouseY >= y + 1 && mouseY < y + 18;
        if (backHov) UiCursor.requestPointer();
        UiDraw.cutPanel(g, x, y + 1, backW, 17,
                backHov ? UiTheme.bgButtonHover() : UiTheme.bgInput(),
                backHov ? UiTheme.borderHover() : UiTheme.borderSubtle());
        UiDraw.icon(g, UiTheme.ICON.BACK, x + 5, y + 4, 10, backHov ? UiTheme.textPrimary() : UiTheme.textMuted());
        g.text(font, font.plainSubstrByWidth(backLbl.getString(), backW - 20),
                x + 17, y + 6, backHov ? UiTheme.textPrimary() : UiTheme.textMuted(), false);
        inspectedBackRect = new int[]{x, y + 1, backW, 17};

        UiPlayerHeads.drawHead(g, entry.id(), x + backW + 8, y + 3, 12, entry.color());
        g.text(font, font.plainSubstrByWidth(entry.name(), Math.max(30, w - backW - 26)),
                x + backW + 25, y + 6, UiTheme.textPrimary(), false);

        int bodyTop = y + 23;
        int bh = Math.max(0, y + h - bodyTop);
        var entity = minecraft.level != null ? minecraft.level.getPlayerByUUID(entry.id()) : null;
        if (entry.profile() == null || (entry.profile().roundsPlayed() == 0 && entry.profile().matchesPlayed() == 0)) {
            UiDraw.cutPanel(g, x, bodyTop, w, Math.min(92, bh), UiTheme.bgInput(), UiTheme.borderSubtle());
            Component msg = label("mp.player_no_stats");
            g.text(font, msg, x + (w - font.width(msg)) / 2, bodyTop + 36, UiTheme.textMuted(), false);
            return;
        }
        SoloProfileView.renderSummaryCard(g, font, x, bodyTop, w, bh, entry.profile(), entity, lang(), mouseX, mouseY);
    }

    private void updateCursorAndTooltips(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (isClosing()) return;
        boolean allowMapHover = hasMap() && !drawer && drawerOpen < 0.05f && insideMap(mouseX, mouseY);
        if (allowMapHover) {
            SoloMapRenderer.Tool tool = mapRenderer.toolAt(mouseX, mouseY, mapX, mapY, mapWidth);
            boolean overBack = isSummary() && selectedRound >= 0 && mapRenderer.isOverBackChip(mouseX, mouseY, mapX, mapY, font);
            if (tool != null || overBack || mapRenderer.hoveredSummaryRound() >= 0
                    || mapRenderer.isOverAttribution(mouseX, mouseY, mapX, mapY, mapWidth, mapHeight, font)) {
                UiCursor.requestPointer();
            } else if (camera.isDraggingGesture()) {
                UiCursor.requestPointer();
            } else if (snapshot.phase() == Phase.EXPLORING) {
                UiCursor.requestCrosshair();
            }

            if (tool != null) {
                g.setTooltipForNextFrame(font, SoloMapRenderer.toolTooltip(tool), mouseX, mouseY);
                return;
            }
        }

        if (!hasMap() && !drawer && drawerOpen < 0.25f) {
            if (unifiedLobby.railTooltip() != null) {
                g.setTooltipForNextFrame(font, unifiedLobby.railTooltip(), mouseX, mouseY);
                return;
            }
            if (tab == Tab.GAME && snapshot.phase() == Phase.LOBBY
                    && snapshot.arnisAvailable() && unifiedLobby.hoveredTooltip() != null) {
                g.setTooltipForNextFrame(font, unifiedLobby.hoveredTooltip(), mouseX, mouseY);
                return;
            }
        }
        if (menuSettings()) {
            Component settingsTip = settings.hoveredTooltip(mouseX, mouseY);
            if (settingsTip != null) {
                g.setTooltipForNextFrame(font, settingsTip, mouseX, mouseY);
                return;
            }
        }

        for (FlatButton btn : flatButtons) {
            if (drawerWidgets.contains(btn) && drawerOpen < 0.5f) continue;
            boolean isHeaderBtn = btn.getY() < top + HEADER_H;
            if (!drawerWidgets.contains(btn) && !isHeaderBtn && drawerOpen > 0.25f) continue;
            if (btn.containsPoint(mouseX, mouseY) && btn.hoverNote() != null) {
                g.setTooltipForNextFrame(font, btn.hoverNote(), mouseX, mouseY);
                break;
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isClosing()) return true;
        double x = event.x();
        double y = event.y();
        int button = event.button();
        if ((snapshot.phase() == Phase.RESULT || isSummary()) && duelClash != null
                && duelClash.isActive((System.nanoTime() - openedAt) / 1_000_000.0)) {
            duelClash.dismiss();
            return true;
        }
        if (isSummary() && selectedRound < 0 && celebration != null
                && celebration.isActive((System.nanoTime() - openedAt) / 1_000_000.0)) {
            celebration.dismiss();
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT && drawer && sidebarProfileRect != null
                && x >= sidebarProfileRect[0] && x < sidebarProfileRect[0] + sidebarProfileRect[2]
                && y >= sidebarProfileRect[1] && y < sidebarProfileRect[1] + sidebarProfileRect[3]) {
            tab = Tab.PROFILE;
            inspectedPlayerId = null;
            profileView.resetScroll();
            if (!hasMap()) drawer = false;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
            rebuildWidgets();
            return true;
        }
        if (drawer) {
            if (hasMap()) {
                if (button == InputConstants.MOUSE_BUTTON_LEFT && tab == Tab.PROFILE && inspectedBackRect != null
                        && x >= inspectedBackRect[0] && x < inspectedBackRect[0] + inspectedBackRect[2]
                        && y >= inspectedBackRect[1] && y < inspectedBackRect[1] + inspectedBackRect[3]) {
                    inspectedPlayerId = null;
                    tab = Tab.GAME;
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.05f));
                    rebuildWidgets();
                    return true;
                }
                if (tab == Tab.PROFILE && inspectedPlayerId == null && profileView.mouseClicked(x, y, button)) return true;
                if (tab == Tab.RECORDS && recordsView.mouseClicked(x, y, button)) return true;
                if (menuSettings() && settings.mouseClicked(x, y, button)) return true;
            }
            if (button == InputConstants.MOUSE_BUTTON_LEFT && !coveredByDrawer(x, y) && x >= left && x < left + panelWidth && y >= top + HEADER_H) {
                setDrawer(false);
                return true;
            }
            return super.mouseClicked(event, doubleClick);
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT && !hasMap() && !drawer) {
            if (unifiedLobby.mouseClickedExternalRail(x, y, button)) {
                rebuildWidgets();
                return true;
            }
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT && tab == Tab.PROFILE && inspectedBackRect != null
                && x >= inspectedBackRect[0] && x < inspectedBackRect[0] + inspectedBackRect[2]
                && y >= inspectedBackRect[1] && y < inspectedBackRect[1] + inspectedBackRect[3]) {
            inspectedPlayerId = null;
            tab = Tab.GAME;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.05f));
            rebuildWidgets();
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT && !hasMap() && tab == Tab.GAME
                && snapshot.phase() == Phase.LOBBY && snapshot.arnisAvailable()) {
            if (unifiedLobby.mouseClicked(x, y, button)) {
                rebuildWidgets();
                return true;
            }
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT && !hasMap() && tab == Tab.GAME
                && (snapshot.phase() == Phase.GENERATING || snapshot.phase() == Phase.LOADING)) {
            if (loadingView.mouseClicked(x, y, button)) {
                return true;
            }
        }
        if (tab == Tab.PROFILE && inspectedPlayerId == null && bodyInteractive() && profileView.mouseClicked(x, y, button)) {
            return true;
        }
        if (tab == Tab.RECORDS && bodyInteractive() && recordsView.mouseClicked(x, y, button)) {
            return true;
        }
        if (menuSettings() && settings.mouseClicked(x, y, button)) {
            return true;
        }

        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }

        if (confirmAbandon) {
            confirmAbandon = false;
            rebuildWidgets();
        }

        if (button == InputConstants.MOUSE_BUTTON_LEFT && isSummary() && !drawer && summaryListBounds != null
                && x >= summaryListBounds[0] && x < summaryListBounds[0] + summaryListBounds[2]
                && y >= summaryListBounds[1] && y < summaryListBounds[1] + summaryListBounds[3]) {
            for (int i = 0; i < summaryRowRects.size(); i++) {
                int[] r = summaryRowRects.get(i);
                if (r[3] > 0 && x >= r[0] && x < r[0] + r[2] && y >= r[1] && y < r[1] + r[3]) {
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15f));
                    selectRound(i);
                    return true;
                }
            }
        }

        if (button == InputConstants.MOUSE_BUTTON_LEFT && snapshot.phase() == Phase.RESULT && !drawer && railWidth > 0) {
            if (SoloResultsView.mouseClicked(x, y, button, this)) {
                return true;
            }
        }

        if (hasMap() && insideMap(x, y)) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                if (mapRenderer.isOverAttribution(x, y, mapX, mapY, mapWidth, mapHeight, font)) {
                    ConfirmLinkScreen.confirmLinkNow(this, URI.create(SoloMapRenderer.mapCopyright()));
                    return true;
                }
                if (isSummary() && selectedRound >= 0 && mapRenderer.isOverBackChip(x, y, mapX, mapY, font)) {
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
                    selectRound(-1);
                    return true;
                }
                SoloMapRenderer.Tool tool = mapRenderer.toolAt(x, y, mapX, mapY, mapWidth);
                if (tool != null) {
                    handleMapTool(tool);
                    return true;
                }
            }
            if (button == InputConstants.MOUSE_BUTTON_LEFT || button == InputConstants.MOUSE_BUTTON_RIGHT) {
                camera.onMouseDown(button);
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (isClosing()) return true;
        double x = event.x();
        double y = event.y();
        int button = event.button();
        if (menuSettings() && settings.mouseDragged(x, y, button, dx, dy)) return true;
        if (hasMap() && !drawer && camera.onMouseDrag(button, dx, dy, mapWidth, mapHeight)) {
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (isClosing()) return true;
        double x = event.x();
        double y = event.y();
        int button = event.button();
        if (menuSettings() && settings.mouseReleased(x, y, button)) return true;

        if (hasMap() && !drawer) {
            SoloMapCamera.UpAction up = camera.onMouseUp(x, y, button, insideMap(x, y), System.nanoTime());
            if (up == SoloMapCamera.UpAction.DOUBLE_CLICK) {
                if (!mapRenderer.isOverAnyControl(x, y, mapX, mapY, mapWidth, mapHeight, isSummary() && selectedRound >= 0, font)) {
                    camera.zoomStep(2.0, x, y, mapX, mapY, mapWidth, mapHeight, snapshot.phase() == Phase.EXPLORING);
                    return true;
                }
            } else if (up == SoloMapCamera.UpAction.CLICK) {
                if (isSummary() && selectedRound < 0) {
                    int idx = mapRenderer.summaryRoundAt(x, y, mapX, mapY, mapWidth, mapHeight, camera, snapshot.results());
                    if (idx >= 0) {
                        selectRound(idx);
                        return true;
                    }
                } else if (snapshot.phase() == Phase.EXPLORING && insideMap(x, y)) {
                    double[] ll = camera.screenToLatLon(x, y, mapX, mapY, mapWidth, mapHeight);
                    if (ll != null) {
                        var mp = MpClientState.roundSync();
                        boolean canPing = mp.multiplayer() && (mp.coop() || (mp.duel() != null && mp.duel().active()));
                        if (canPing && Minecraft.getInstance().hasControlDown()) {
                            MpClientState.sendAction(LobbyActionType.MAP_PING, ll[0], ll[1]);
                            return true;
                        }
                        if (mp.multiplayer() && mp.selfLockedIn()) {
                            if (canPing) {
                                MpClientState.sendAction(LobbyActionType.MAP_PING, ll[0], ll[1]);
                            }
                            return true;
                        }
                        boolean wasMarked = marked;
                        lat = ll[0];
                        lon = ll[1];
                        marked = true;
                        pinPlacedNs = System.nanoTime();
                        if (!wasMarked) {
                            rebuildWidgets();
                        } else if (confirm != null) {
                            confirm.active = true;
                        }
                        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
                                SoundEvents.UI_BUTTON_CLICK.value(), 1.35f, 0.35f));
                        send(Action.MARK);
                    }
                    return true;
                }
            }
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (isClosing()) return true;
        if (!hasMap() && drawer) return true;
        if (tab == Tab.GAME && !hasMap() && snapshot.phase() == Phase.LOBBY && unifiedLobby.mouseScrolled(x, y, scrollY)) return true;
        if (tab == Tab.PROFILE && inspectedPlayerId == null && bodyInteractive() && profileView.mouseScrolled(x, y, scrollY)) return true;
        if (tab == Tab.RECORDS && bodyInteractive() && recordsView.mouseScrolled(x, y, scrollY)) return true;
        if (menuSettings() && settings.mouseScrolled(x, y, scrollY)) return true;
        if (tab == Tab.RULES && bodyInteractive() && x >= bodyX && x < bodyX + bodyW && y >= bodyY && y < bodyY + bodyH) {
            rulesScroll = Math.clamp(rulesScroll - (int) Math.round(scrollY * 24), 0, rulesMaxScroll);
            return true;
        }
        if (isSummary() && !drawer && summaryMaxScroll > 0.5f && summaryListBounds != null
                && x >= summaryListBounds[0] && x < summaryListBounds[0] + summaryListBounds[2]
                && y >= summaryListBounds[1] && y < summaryListBounds[1] + summaryListBounds[3]) {
            summaryTargetScroll = Math.clamp(summaryTargetScroll - (float) (scrollY * 24.0), 0.0f, summaryMaxScroll);
            return true;
        }
        if (snapshot.phase() == Phase.RESULT && !drawer && railWidth > 0 && SoloResultsView.mouseScrolled(x, y, scrollY)) {
            return true;
        }
        if (hasMap() && !drawer && insideMap(x, y)) {
            camera.zoomStep(Math.pow(1.45, scrollY), x, y, mapX, mapY, mapWidth, mapHeight, snapshot.phase() == Phase.EXPLORING);
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (isClosing()) return true;
        int key = event.key();
        if (drawer && key == InputConstants.KEY_ESCAPE) {
            setDrawer(false);
            return true;
        }
        if (!drawer && snapshot.phase() == Phase.EXPLORING && snapshot.config().shopEnabled()
                && !(MpClientState.roundSync().multiplayer() && MpClientState.roundSync().selfLockedIn())
                && ClientKeybinds.isOpenShopKey(event)) {
            openShop(minecraft, this);
            return true;
        }
        if (menuSettings() && settings.keyPressed(key, event.keycode(), event.modifiers())) return true;
        if (!drawer && (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER
                || (key == InputConstants.KEY_SPACE && snapshot.phase() == Phase.EXPLORING))) {
            if (snapshot.phase() == Phase.EXPLORING && marked
                    && !(MpClientState.roundSync().multiplayer() && MpClientState.roundSync().selfLockedIn())) {
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
                send(Action.CONFIRM);
                if (confirm != null) confirm.active = false;
                return true;
            }
            if (snapshot.phase() == Phase.RESULT) {
                if (MpClientState.roundSync().multiplayer()) {
                    return true;
                }
                boolean isStreak = snapshot.config().mode().isStreakMode();
                boolean endMatch = isStreak ? snapshot.streakBroken() : snapshot.results().size() == snapshot.config().roundCount();
                if (endMatch) {
                    send(Action.SUMMARY);
                    return true;
                } else if (canAdvanceResult()) {
                    send(Action.NEXT);
                    return true;
                }
            }
        }
        return super.keyPressed(event);
    }

    private void handleMapTool(SoloMapRenderer.Tool tool) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
        double cx = mapX + mapWidth * 0.5;
        double cy = mapY + mapHeight * 0.5;
        boolean exploring = snapshot.phase() == Phase.EXPLORING;
        switch (tool) {
            case ZOOM_IN -> camera.zoomStep(1.75, cx, cy, mapX, mapY, mapWidth, mapHeight, exploring);
            case ZOOM_OUT -> camera.zoomStep(1.0 / 1.75, cx, cy, mapX, mapY, mapWidth, mapHeight, exploring);
            case THEME -> ClientUiConfig.setDarkMap(!ClientUiConfig.darkMap());
            case FIT -> {
                if (exploring && marked) {
                    camera.focusPoint(lat, lon, mapWidth, mapHeight, 6.0);
                } else if (exploring) {
                    camera.reset();
                } else {
                    camera.reset();
                    viewInitialized = false;
                    initMapView(false);
                }
            }
        }
    }

    private int drawerX() { return left + DRAWER_PAD; }
    private int drawerY() { return top + HEADER_H + DRAWER_PAD; }
    private int drawerHeight() { return panelHeight - HEADER_H - DRAWER_PAD * 2; }
    private int drawerFullWidth() {
        if (!hasMap()) return SIDEBAR_W;
        return tab == Tab.GAME ? SIDEBAR_W : Math.min(396, panelWidth - 20);
    }

    private boolean bodyInteractive() { return !hasMap() ? !drawer : drawer; }
    private boolean menuSettings() { return tab == Tab.SETTINGS && bodyInteractive(); }
    private boolean coveredByDrawer(double x, double y) {
        return drawer && x >= drawerX() && x < drawerX() + drawerFullWidth()
                && y >= drawerY() && y < drawerY() + drawerHeight();
    }
    private boolean isSummary() { return snapshot.phase() == Phase.SUMMARY; }
    private boolean canAdvanceResult() {
        return !snapshot.advancing()
                && (snapshot.preparation() == Preparation.READY || snapshot.preparation() == Preparation.FAILED);
    }
    private boolean hasMap() { return snapshot.phase() == Phase.EXPLORING || snapshot.phase() == Phase.RESULT || isSummary(); }

    private RoundResult displayedResult() {
        if (snapshot.phase() == Phase.RESULT && !snapshot.results().isEmpty()) return snapshot.results().getLast();
        return isSummary() && selectedRound >= 0 ? snapshot.results().get(selectedRound) : null;
    }

    private boolean insideMap(double x, double y) {
        return hasMap() && x >= mapX && x < mapX + mapWidth && y >= mapY && y < mapY + mapHeight;
    }

    private String lang() {
        return com.earthgps.i18n.LangBundle.normalizeLang(minecraft.options.languageCode);
    }

    private static boolean hasNextRoundAfterCurrentStatic() {
        if (state.config().mode() == GameMode.DUELS) return true;
        return state.config().mode().isStreakMode()
                ? !state.streakBroken()
                : state.results().size() + 1 < state.config().roundCount();
    }

    private static boolean waitingNextRoundBeforeExpand() {
        return hasNextRoundAfterCurrentStatic()
                && state.preparation() != Preparation.READY
                && state.preparation() != Preparation.FAILED;
    }

    static boolean canExpandNow() {
        if (!SoloMatch.supportsExpansion(state.config())) return false;
        if (state.expandStatus() != ExpandStatus.IDLE) return false;
        if (waitingNextRoundBeforeExpand()) return false;
        int total = ClientRoundHud.totalDurationSeconds();
        if (total > 0 && ClientRoundHud.secondsLeft() <= SoloMatch.EXPAND_MIN_REMAINING_SECONDS) return false;
        return !state.config().mode().isStreakMode()
                || clientPearlCount() >= SoloMatch.EXPAND_STREAK_PEARL_COST;
    }

    static Component expandStatusTip() {
        if (state.expandStatus() == ExpandStatus.GENERATING) return label("expand.tip_generating");
        if (state.expandStatus() == ExpandStatus.DONE) return label("expand.tip_used");
        if (waitingNextRoundBeforeExpand()) {
            int pct = SoloResultsView.liveActivePercent();
            return pct >= 0 ? label("expand.tip_wait_next_pct", pct) : label("expand.tip_wait_next");
        }
        int total = ClientRoundHud.totalDurationSeconds();
        if (total > 0 && ClientRoundHud.secondsLeft() <= SoloMatch.EXPAND_MIN_REMAINING_SECONDS) {
            return label("expand.tip_time");
        }
        if (state.config().mode().isStreakMode()
                && clientPearlCount() < SoloMatch.EXPAND_STREAK_PEARL_COST) {
            return label("expand.tip_pearls");
        }
        return label(state.config().mode().isStreakMode()
                ? "expand.tip_streak" : "expand.tip_classic");
    }

    private Component expandButtonTip() {
        return expandStatusTip();
    }

    static void sendExpandFromShop(ExpandDir dir) {
        EarthGpsServices.network().sendToServerIfSupported(new Input(Action.EXPAND, state.round(), lat, lon, MatchConfig.DEFAULT, dir));
    }

    private void send(Action action) {
        sendWithConfig(action, MatchConfig.DEFAULT);
    }

    private void sendWithConfig(Action action, MatchConfig config) {
        EarthGpsServices.network().sendToServerIfSupported(
                new Input(action, snapshot.round(), lat, lon, config, ExpandDir.NONE, bullseyeTier));
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("earthgps.solo." + key, args);
    }
}
