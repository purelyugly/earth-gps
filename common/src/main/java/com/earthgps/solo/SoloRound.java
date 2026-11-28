package com.earthgps.solo;

import com.earthgps.EarthGpsContext;
import com.earthgps.arnis.WorldTileGrid;
import com.earthgps.command.TeleportHandler;
import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.game.MatchLobby;
import com.earthgps.geo.ClimateAtmosphere;
import com.earthgps.geo.DistanceCalculator;
import com.earthgps.geo.MercatorProjection.GpsCoords;
import com.earthgps.geo.OfflineCountryLocator;
import com.earthgps.http.NominatimGeocoder;
import com.earthgps.http.WeatherClient;
import com.earthgps.http.WikipediaService;
import com.earthgps.net.AtmosphereSyncPayload;
import com.earthgps.net.MpPayloads;
import com.earthgps.net.MpPayloads.DuelState;
import com.earthgps.net.MpPayloads.InviteReply;
import com.earthgps.net.MpPayloads.LivePin;
import com.earthgps.net.MpPayloads.LobbyAction;
import com.earthgps.net.MpPayloads.MapPing;
import com.earthgps.net.MpPayloads.MpRoundSync;
import com.earthgps.net.MpPayloads.PlayerStanding;
import com.earthgps.net.SoloRoundPayloads.ArenaBorder;
import com.earthgps.net.SoloRoundPayloads.Clock;
import com.earthgps.net.SoloRoundPayloads.ExpandDir;
import com.earthgps.net.SoloRoundPayloads.ExpandStatus;
import com.earthgps.net.SoloRoundPayloads.GameMode;
import com.earthgps.net.SoloRoundPayloads.Input;
import com.earthgps.net.SoloRoundPayloads.MatchConfig;
import com.earthgps.net.SoloRoundPayloads.MovementRule;
import com.earthgps.net.SoloRoundPayloads.Phase;
import com.earthgps.net.SoloRoundPayloads.Preparation;
import com.earthgps.net.SoloRoundPayloads.RoundResult;
import com.earthgps.net.SoloRoundPayloads.SoloEvent;
import com.earthgps.net.SoloRoundPayloads.State;
import com.earthgps.net.SoloShopPayloads;
import com.earthgps.net.SoloShopPayloads.ShopItem;
import com.earthgps.profile.PlayerProfile.ProfileSummary;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.util.ServerMc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Unified server session manager for Solo (1 player) and Multiplayer (Classic FFA & Friendly Co-op).
 */
public final class SoloRound {
    private static final int MP_RESULT_VIEW_TICKS = 7 * 20;
    private static final int MP_DUEL_RESULT_VIEW_TICKS = 8 * 20;
    private static final int MP_COUNTDOWN_TICKS = 5 * 20;
    private static final int MAX_WATER_REROLLS = 2;
    private static final TicketType SPAWN_TICKET = new TicketType(200L, TicketType.FLAG_LOADING);

    private final EarthGpsContext ctx;
    private final WeatherClient weatherClient;
    private final SoloArenaCleaner cleaner = new SoloArenaCleaner();
    private final SoloLanternLight lanternLight = new SoloLanternLight();
    private final SoloApocalypseController apocController = new SoloApocalypseController();
    private final MpLobbyManager mpLobby = new MpLobbyManager();
    private final List<GeoZone> matchArenas = new ArrayList<>();

    private final Map<UUID, PlayerMatchState> participants = new LinkedHashMap<>();
    private final Map<ExpandDir, WorldGeoConfig.BlockBounds> expandedWorldBounds = new EnumMap<>(ExpandDir.class);
    private final List<MapPing> mapPings = new ArrayList<>();
    private List<PlayerStanding> lastStandings = List.of();
    private final List<List<PlayerStanding>> roundStandingsHistory = new ArrayList<>();
    private UUID lastPartyLeaderId;

    private Phase phase = Phase.LOBBY;
    private int round;
    private int pendingZoneId;
    private Preparation preparation = Preparation.IDLE;
    private boolean advancing;
    private boolean resolving;
    private boolean finishing;
    private SoloMatch match;
    private int ticksLeft;
    private int unlimitedTicks;
    private boolean pressureActive;
    private int interStage = MpPayloads.STAGE_NORMAL;
    private int interStageTicks;
    private static final int SUMMARY_AUTO_RETURN_TICKS = 30 * 20;
    private int summaryAutoReturnTicks;

    private GpsCoords pendingTarget;
    private SoloLandmarkCatalog.Landmark pendingLandmark;
    private SoloLandmarkCatalog.Landmark activeLandmark;
    private WikipediaService.WikiSummary pendingWiki;
    private WikipediaService.WikiSummary activeWiki;
    private SoloRoundEvents.PreparedEvents pendingEvents = SoloRoundEvents.PreparedEvents.NONE;
    private SoloRoundEvents.PreparedEvents activeEvents = SoloRoundEvents.PreparedEvents.NONE;
    private SoloShopIntel.RoundIntel pendingIntel = SoloShopIntel.RoundIntel.EMPTY;
    private SoloShopIntel.RoundIntel activeIntel = SoloShopIntel.RoundIntel.EMPTY;
    private boolean nightLanternActive;
    private GpsCoords target;
    private GeoZone arena;
    private WorldGeoConfig.BlockBounds baseArenaWorldBounds;
    private BlockPos spawn;
    private float spawnYaw;
    private GeoZone inspectArena;
    private BlockPos inspectSpawn;
    private float inspectYaw;

    private UUID activeExpandPlayerId;
    private ExpandDir activeExpandDir = ExpandDir.NONE;
    private boolean expandQueued;
    private int expandInitialBoundsCount;
    private int expandSlowHalfTick;
    private int waterRerolls;
    private final SoloDuelSession duelSession = new SoloDuelSession();

    public SoloRound(EarthGpsContext ctx) {
        this.ctx = ctx;
        this.weatherClient = new WeatherClient(ctx::httpClient);
    }

    public void onServerStarted(MinecraftServer server) {
        reset();
        cleaner.cleanupOrphanedOnStart(server, ctx.worldConfig());
    }

    public void reset() {
        round = 0;
        mpLobby.reset();
        clearMatch();
    }

    private void clearMatch() {
        phase = Phase.LOBBY;
        preparation = Preparation.IDLE;
        advancing = false;
        resolving = false;
        finishing = false;
        pendingZoneId = 0;
        pendingTarget = null;
        pendingLandmark = null;
        activeLandmark = null;
        pendingWiki = null;
        activeWiki = null;
        pendingEvents = SoloRoundEvents.PreparedEvents.NONE;
        activeEvents = SoloRoundEvents.PreparedEvents.NONE;
        pendingIntel = SoloShopIntel.RoundIntel.EMPTY;
        activeIntel = SoloShopIntel.RoundIntel.EMPTY;
        nightLanternActive = false;
        match = null;
        ticksLeft = 0;
        unlimitedTicks = 0;
        pressureActive = false;
        interStage = MpPayloads.STAGE_NORMAL;
        interStageTicks = 0;
        target = null;
        arena = null;
        baseArenaWorldBounds = null;
        spawn = null;
        spawnYaw = 0.0f;
        inspectArena = null;
        inspectSpawn = null;
        inspectYaw = 0.0f;
        activeExpandPlayerId = null;
        activeExpandDir = ExpandDir.NONE;
        expandQueued = false;
        expandInitialBoundsCount = 0;
        expandSlowHalfTick = 0;
        waterRerolls = 0;
        participants.clear();
        expandedWorldBounds.clear();
        mapPings.clear();
        lastStandings = List.of();
        roundStandingsHistory.clear();
        matchArenas.clear();
        duelSession.clear();
    }

    private boolean isMultiplayer() { return participants.size() >= 2; }
    private boolean isBullseye() { return match != null && match.config().mode() == GameMode.BULLSEYE; }
    private boolean isDuel() { return match != null && match.config().mode() == GameMode.DUELS && isMultiplayer(); }
    private boolean isTeamDuel() { return isDuel() && match.config().duelTeams(); }
    private boolean isCoop() {
        return isMultiplayer() && match != null
                && (match.config().mode() == GameMode.BULLSEYE || (match.config().mode() != GameMode.DUELS && match.config().coop()));
    }
    private boolean shouldHideOpponents() {
        if (isBullseye()) return false;
        return isMultiplayer() && phase == Phase.EXPLORING && match != null && !match.config().showOpponents();
    }

    public void login(ServerPlayer player) {
        exitPlayerEffects(player);
        SoloRoundGear.restoreInventory(player);
        MatchLobby.enter(player);
        sendBorder(player, null, false, false);
        sendAtmosphere(player, false);
        sendShopSyncEmpty(player);
        send(player);
        sendMpSync(player);
        mpLobby.broadcastRoster(ServerMc.serverOf(player), participants);
    }

    public void leave(ServerPlayer player) {
        if (player == null) return;
        UUID id = player.getUUID();
        MinecraftServer server = ServerMc.serverOf(player);
        exitPlayerEffects(player);
        SoloRoundGear.restoreInventory(player);
        sendBorder(player, null, false, false);
        sendAtmosphere(player, false);
        sendShopSyncEmpty(player);
        if (participants.containsKey(id) && (phase == Phase.EXPLORING || phase == Phase.RESULT)) {
            MatchLobby.enter(player);
        }

        mpLobby.onPlayerLogout(id);
        PlayerMatchState removed = participants.remove(id);
        if (removed != null) {
            if (server != null) lanternLight.clearForPlayer(server, server.overworld(), id);
            if (id.equals(activeExpandPlayerId)) {
                ctx.arnisService().cancelActiveForSolo(server);
                activeExpandPlayerId = null;
                activeExpandDir = ExpandDir.NONE;
                expandQueued = false;
            }
            if (participants.isEmpty()) {
                resetWorldEnv(server);
                scheduleMatchCleanup(server);
                clearMatch();
            } else if (phase == Phase.EXPLORING && !finishing && allOnlineConfirmed(server)) {
                finishRound(server);
            } else {
                broadcastMatchState(server);
            }
        }
        if (server != null) {
            mpLobby.broadcastRoster(server, participants);
        }
    }

    public void handleProfileUpload(ServerPlayer player, ProfileSummary summary) {
        MinecraftServer server = ServerMc.serverOf(player);
        if (player == null || server == null || !MatchLobby.contains(player.level())) return;
        mpLobby.updateProfile(player, summary);
        mpLobby.broadcastRoster(server, participants);
    }

    public void handleLobbyAction(ServerPlayer player, LobbyAction action) {
        MinecraftServer server = ServerMc.serverOf(player);
        if (player == null || server == null || !MatchLobby.contains(player.level())) return;
        UUID id = player.getUUID();
        switch (action.action()) {
            case OPEN_PARTY -> {
                if ((phase == Phase.LOBBY || phase == Phase.SUMMARY) && !mpLobby.isInviteActive()) {
                    mpLobby.openParty(player, action.config() != null ? action.config() : MatchConfig.DEFAULT);
                    mpLobby.broadcastRoster(server, participants);
                }
            }
            case UPDATE_CONFIG -> {
                if (mpLobby.isInviteActive() && id.equals(mpLobby.initiatorId()) && action.config() != null) {
                    mpLobby.updateConfig(action.config());
                    mpLobby.broadcastRoster(server, participants);
                }
            }
            case LEAVE_PARTY -> {
                if (mpLobby.isInviteActive()) {
                    mpLobby.leaveParty(id);
                    mpLobby.broadcastRoster(server, participants);
                }
            }
            case INVITE_PLAYER -> {
                if (action.targetId() == null || action.targetId().equals(id)) break;
                if (!mpLobby.isInviteActive() && (phase == Phase.LOBBY || phase == Phase.SUMMARY)) {
                    mpLobby.openParty(player, action.config() != null ? action.config() : MatchConfig.DEFAULT);
                }
                if (mpLobby.isInviteActive() && id.equals(mpLobby.initiatorId())) {
                    if (action.config() != null) mpLobby.updateConfig(action.config());
                    mpLobby.invitePlayer(action.targetId());
                    mpLobby.broadcastRoster(server, participants);
                }
            }
            case KICK_PLAYER -> {
                if (mpLobby.isInviteActive() && id.equals(mpLobby.initiatorId()) && action.targetId() != null) {
                    mpLobby.kickPlayer(action.targetId());
                    mpLobby.broadcastRoster(server, participants);
                }
            }
            case TRANSFER_LEADER -> {
                if (mpLobby.isInviteActive() && id.equals(mpLobby.initiatorId()) && action.targetId() != null) {
                    mpLobby.transferLeader(server, action.targetId());
                    mpLobby.broadcastRoster(server, participants);
                }
            }
            case ACCEPT_INVITE -> {
                mpLobby.recordReply(id, InviteReply.ACCEPTED);
                mpLobby.broadcastRoster(server, participants);
            }
            case DECLINE_INVITE -> {
                mpLobby.recordReply(id, InviteReply.DECLINED);
                mpLobby.broadcastRoster(server, participants);
            }
            case START_PARTY -> {
                if (mpLobby.isInviteActive() && id.equals(mpLobby.initiatorId()) && mpLobby.canStartParty(server)) {
                    launchFromInvite(server);
                }
            }
            case CANCEL_INVITE -> {
                if (mpLobby.isInviteActive() && id.equals(mpLobby.initiatorId())) {
                    mpLobby.cancelInvite();
                    mpLobby.broadcastRoster(server, participants);
                }
            }
            case MAP_PING -> {
                PlayerMatchState ps = participants.get(id);
                if (phase == Phase.EXPLORING && (isCoop() || isDuel()) && ps != null
                        && Math.abs(action.lat()) <= 90 && Math.abs(action.lon()) <= 180) {
                    long now = System.currentTimeMillis();
                    mapPings.removeIf(p -> now - p.createdAtMs() > 5000L);
                    mapPings.add(new MapPing(id, ps.name, ps.color, action.lat(), action.lon(), now));
                    if (mapPings.size() > 12) mapPings.remove(0);
                    broadcastMpSync(server);
                }
            }
            case JOIN_TEAM_A, JOIN_TEAM_B -> {
                int targetTeam = action.action() == com.earthgps.net.MpPayloads.LobbyActionType.JOIN_TEAM_A ? 1 : 2;
                mpLobby.setTeam(id, targetTeam);
                mpLobby.broadcastRoster(server, participants);
            }
            case TELEPORT_TO_TEAMMATE -> {
                PlayerMatchState ps = participants.get(id);
                if (phase != Phase.EXPLORING || finishing || ps == null || ps.inspecting || !isCoop()
                        || match == null || match.config().movementRule() == MovementRule.NO_MOVE
                        || action.targetId() == null || action.targetId().equals(id)) {
                    break;
                }
                long now = System.currentTimeMillis();
                if (now - ps.lastTpTeammateMs < 3000L) break;
                PlayerMatchState targetPs = participants.get(action.targetId());
                ServerPlayer targetPlayer = server.getPlayerList().getPlayer(action.targetId());
                if (targetPs == null || targetPs.inspecting || targetPlayer == null || targetPlayer.hasDisconnected()) {
                    break;
                }
                ps.lastTpTeammateMs = now;
                ServerMc.teleport(player, server.overworld(),
                        targetPlayer.getX(), targetPlayer.getY(), targetPlayer.getZ(),
                        targetPlayer.getYRot(), targetPlayer.getXRot());
                player.setDeltaMovement(0, 0, 0);
                player.fallDistance = 0.0f;
                ps.pearlsAnchorX = targetPlayer.getX();
                ps.pearlsAnchorZ = targetPlayer.getZ();
                ServerMc.playPlayerSound(player, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.55f, 1.2f);
            }
        }
    }

    public void handle(ServerPlayer player, Input input) {
        MinecraftServer server = ServerMc.serverOf(player);
        if (player == null || server == null || !MatchLobby.contains(player.level())) return;
        PlayerMatchState ps = participants.get(player.getUUID());
        boolean inLobbyStart = (input.action() == com.earthgps.net.SoloRoundPayloads.Action.START
                && (phase == Phase.LOBBY || phase == Phase.SUMMARY));
        boolean alwaysAllowedExit = (input.action() == com.earthgps.net.SoloRoundPayloads.Action.LOBBY);
        if (!inLobbyStart && !alwaysAllowedExit && input.round() != round) return;

        switch (input.action()) {
            case START -> {
                if (phase == Phase.SUMMARY) {
                    // Only the party host/leader can trigger Rematch in multiplayer
                    if (isMultiplayer() && lastPartyLeaderId != null && !lastPartyLeaderId.equals(player.getUUID())) {
                        return;
                    }
                    List<ServerPlayer> rematchPlayers = mpLobby.isInviteActive()
                            ? mpLobby.collectAccepted(server)
                            : onlineParticipants(server);
                    Map<UUID, Integer> prevTeams = new HashMap<>();
                    for (ServerPlayer p : rematchPlayers) {
                        int t = mpLobby.isInviteActive() ? mpLobby.teamOf(p.getUUID()) : 0;
                        if (t == 0) {
                            PlayerMatchState s = participants.get(p.getUUID());
                            if (s != null) t = s.team;
                        }
                        if (t != 0) prevTeams.put(p.getUUID(), t);
                    }
                    mpLobby.cancelInvite();
                    if (rematchPlayers.size() >= 2) {
                        launchMatch(server, rematchPlayers, input.config(), prevTeams);
                    } else {
                        launchMatch(server, List.of(player), input.config());
                    }
                    mpLobby.broadcastRoster(server, participants);
                } else if (phase == Phase.LOBBY) {
                    if (mpLobby.isInviteActive()) {
                        if (player.getUUID().equals(mpLobby.initiatorId())) {
                            if (input.config() != null) mpLobby.updateConfig(input.config());
                            if (mpLobby.canStartParty(server)) {
                                launchFromInvite(server);
                            }
                        }
                        return;
                    }
                    // No active party -> launch Solo immediately even if other players are online in the world
                    MatchConfig soloCfg = input.config() == null ? MatchConfig.DEFAULT : input.config();
                    if (soloCfg.mode() == GameMode.DUELS) {
                        soloCfg = new MatchConfig(GameMode.CLASSIC, soloCfg.pool(), soloCfg.roundCount(),
                                soloCfg.roundSeconds(), soloCfg.arenaSize(), soloCfg.movementRule(),
                                soloCfg.eventMask(), soloCfg.seedCode(), soloCfg.coop(), soloCfg.showOpponents(),
                                soloCfg.pressureSeconds(), soloCfg.duelStartHp(), soloCfg.duelTeams(), soloCfg.eventChances(),
                                soloCfg.shopEnabled());
                    }
                    launchMatch(server, List.of(player), soloCfg);
                } else if ((phase == Phase.FAILED || phase == Phase.SPAWN_FAILED) && ps != null) {
                    phase = Phase.GENERATING;
                    requestAdvance(server);
                }
            }
            case MARK -> {
                if (phase == Phase.EXPLORING && ps != null && !ps.confirmed
                        && Math.abs(input.lat()) <= 90 && Math.abs(input.lon()) <= 180) {
                    ps.guess = new GpsCoords(input.lat(), input.lon());
                    ps.bullseyeTier = BullseyeRules.clampTier(input.bullseyeTier());
                    if (isCoop() || isTeamDuel()) broadcastMpSync(server);
                }
            }
            case CONFIRM -> {
                if (phase == Phase.EXPLORING && ps != null && !ps.confirmed && ps.guess != null && !finishing) {
                    ps.bullseyeTier = BullseyeRules.clampTier(input.bullseyeTier());
                    if (isBullseye() && target != null && match != null) {
                        double dist = DistanceCalculator.calculateHaversine(
                                ps.guess.lat(), ps.guess.lon(), target.lat(), target.lon());
                        ps.bullseyeState = dist <= BullseyeRules.radiusMeters(match.config().pool(), ps.bullseyeTier) ? 1 : -1;
                    }
                    handleConfirm(server, player, ps);
                }
            }
            case RETURN_TO_START -> {
                if (phase == Phase.EXPLORING && ps != null && !ps.inspecting) returnToStart(player, ps);
            }
            case INSPECT_ARENA -> {
                if (phase == Phase.RESULT && !isMultiplayer() && ps != null && inspectArena != null && inspectSpawn != null) {
                    enterInspectArena(player, ps, false);
                }
            }
            case EXPAND -> {
                if (ps != null) handleExpand(server, player, ps, input.expandDir());
            }
            case NEXT -> {
                if (phase == Phase.RESULT && !isMultiplayer() && ps != null && hasAnotherRound() && !advancing) {
                    stopInspecting(player, ps);
                    if (preparation != Preparation.READY) MatchLobby.enter(player);
                    requestAdvance(server);
                }
            }
            case SUMMARY -> {
                if (phase == Phase.RESULT && !isMultiplayer() && ps != null && !hasAnotherRound()) {
                    enterSummary(server);
                }
            }
            case LOBBY -> {
                if (phase == Phase.SUMMARY) {
                    if (isMultiplayer() && !mpLobby.isInviteActive()) {
                        restorePartyFromCurrentMatch(server, player);
                    }
                    if (!isMultiplayer() || participants.size() <= 1) {
                        returnAllToLobby(server);
                    } else if (ps != null) {
                        stopInspecting(player, ps);
                        exitPlayerEffects(player);
                        SoloRoundGear.restoreInventory(player);
                        sendBorder(player, null, false, false);
                        sendAtmosphere(player, false);
                        sendShopSyncEmpty(player);
                        MatchLobby.enter(player);
                        participants.remove(player.getUUID());
                        send(player);
                        sendMpSync(player);
                        if (participants.isEmpty()) {
                            scheduleMatchCleanup(server);
                            clearMatch();
                        }
                        mpLobby.broadcastRoster(server, participants);
                    } else {
                        sendAtmosphere(player, false);
                        sendShopSyncEmpty(player);
                        MatchLobby.enter(player);
                        send(player);
                        sendMpSync(player);
                        mpLobby.broadcastRoster(server, participants);
                    }
                } else if (ps == null || phase == Phase.LOBBY) {
                    // Fail-safe: guarantee client can NEVER remain stuck on a stale Summary/Result screen
                    exitPlayerEffects(player);
                    SoloRoundGear.restoreInventory(player);
                    sendBorder(player, null, false, false);
                    sendAtmosphere(player, false);
                    sendShopSyncEmpty(player);
                    MatchLobby.enter(player);
                    send(player);
                    sendMpSync(player);
                    mpLobby.broadcastRoster(server, participants);
                }
            }
            case ABANDON -> {
                if (ps != null && (phase == Phase.EXPLORING || phase == Phase.RESULT
                        || phase == Phase.GENERATING || phase == Phase.LOADING)) {
                    if (phase == Phase.GENERATING || phase == Phase.LOADING) {
                        boolean wasMp = isMultiplayer();
                        if (wasMp) restorePartyFromCurrentMatch(server, player);
                        abandonFullMatch(server);
                    } else if (!isMultiplayer()) {
                        abandonFullMatch(server);
                    } else {
                        exitPlayerEffects(player);
                        SoloRoundGear.restoreInventory(player);
                        sendBorder(player, null, false, false);
                        sendAtmosphere(player, false);
                        sendShopSyncEmpty(player);
                        MatchLobby.enter(player);
                        participants.remove(player.getUUID());
                        send(player);
                        sendMpSync(player);
                        if (participants.isEmpty()) {
                            abandonFullMatch(server);
                        } else if (phase == Phase.EXPLORING && !finishing && allOnlineConfirmed(server)) {
                            finishRound(server);
                        } else {
                            broadcastMatchState(server);
                        }
                        mpLobby.broadcastRoster(server, participants);
                    }
                }
            }
        }
    }

    private void restorePartyFromCurrentMatch(MinecraftServer server, ServerPlayer fallbackLeader) {
        List<ServerPlayer> online = onlineParticipants(server);
        if (online.size() < 2) return;
        ServerPlayer leader = null;
        if (lastPartyLeaderId != null) {
            for (ServerPlayer p : online) {
                if (lastPartyLeaderId.equals(p.getUUID())) {
                    leader = p;
                    break;
                }
            }
        }
        if (leader == null) leader = fallbackLeader != null ? fallbackLeader : online.getFirst();
        List<UUID> ids = new ArrayList<>(online.size());
        Map<UUID, Integer> teams = new HashMap<>();
        for (ServerPlayer p : online) {
            ids.add(p.getUUID());
            PlayerMatchState s = participants.get(p.getUUID());
            if (s != null && s.team != 0) teams.put(p.getUUID(), s.team);
        }
        MatchConfig cfg = match != null ? match.config() : MatchConfig.DEFAULT;
        mpLobby.restoreParty(leader, cfg, ids, teams);
    }

    private void launchFromInvite(MinecraftServer server) {
        if (!mpLobby.isInviteActive()) return;
        lastPartyLeaderId = mpLobby.initiatorId();
        MatchConfig cfg = mpLobby.inviteConfig();
        List<ServerPlayer> accepted = mpLobby.collectAccepted(server);
        Map<UUID, Integer> teams = new HashMap<>();
        for (ServerPlayer p : accepted) {
            teams.put(p.getUUID(), mpLobby.teamOf(p.getUUID()));
        }
        mpLobby.cancelInvite();
        if (!accepted.isEmpty()) {
            launchMatch(server, accepted, cfg, teams);
        }
        mpLobby.broadcastRoster(server, participants);
    }

    private void launchMatch(MinecraftServer server, List<ServerPlayer> players, MatchConfig rawConfig) {
        launchMatch(server, players, rawConfig, Map.of());
    }

    private void launchMatch(MinecraftServer server, List<ServerPlayer> players, MatchConfig rawConfig, Map<UUID, Integer> assignedTeams) {
        boolean wasSummary = (phase == Phase.SUMMARY);
        for (ServerPlayer p : onlineParticipants(server)) {
            PlayerMatchState ps = participants.get(p.getUUID());
            if (ps != null) stopInspecting(p, ps);
            exitPlayerEffects(p);
            SoloRoundGear.restoreInventory(p);
            sendBorder(p, null, false, false);
            if (wasSummary) MatchLobby.enter(p);
        }
        scheduleMatchCleanup(server);
        clearMatch();

        var history = SoloWorldHistory.get(server.overworld());
        var world = ctx.worldConfig().getWorldInfo(server);
        history.importLegacyZones(world == null ? List.of() : world.zones());
        boolean explicitSeed = SoloMatch.hasExplicitSeed(rawConfig);
        match = new SoloMatch(rawConfig, history.locations(), explicitSeed);

        int startPearls = SoloMatch.startingPearls(match.config());
        boolean duelMode = match.config().mode() == GameMode.DUELS && players.size() >= 2;
        int idx = 0;
        for (ServerPlayer p : players) {
            UUID id = p.getUUID();
            PlayerMatchState ps = new PlayerMatchState(id, ServerMc.playerName(p), mpLobby.colorOf(id), startPearls);
            if (duelMode) {
                int t = assignedTeams.getOrDefault(id, 0);
                ps.team = (t == 1 || t == 2) ? t : ((idx % 2 == 0) ? 1 : 2);
            }
            participants.put(id, ps);
            idx++;
        }
        if (duelMode) {
            duelSession.start(participants.values(), match.config().duelStartHp());
        }
        phase = Phase.GENERATING;
        requestAdvance(server);
        mpLobby.broadcastRoster(server, participants);
    }

    private static boolean isMultiplayerStartConfig(MatchConfig cfg, int onlinePlayers) {
        return onlinePlayers >= 2;
    }

    public boolean isApocalypseMob(Entity entity) {
        return SoloApocalypseController.isApocalypseMob(entity);
    }

    public boolean isApocalypseActive() {
        return activeEvents != null && SoloEvent.ZOMBIE_APOCALYPSE.enabledIn(activeEvents.activeMask());
    }

    private boolean isShrinkingZoneActive() {
        return activeEvents != null && SoloEvent.SHRINKING_ZONE.enabledIn(activeEvents.activeMask());
    }

    private boolean isLowGravityActive() {
        return activeEvents != null && SoloEvent.LOW_GRAVITY.enabledIn(activeEvents.activeMask());
    }

    public boolean shouldAllowDamage(ServerPlayer player, DamageSource source, float amount) {
        if (player == null || phase != Phase.EXPLORING || finishing || !isApocalypseActive()) {
            return false;
        }
        PlayerMatchState ps = participants.get(player.getUUID());
        if (ps == null || ps.confirmed || ps.inspecting) return false;
        if (source != null && source.getEntity() instanceof ServerPlayer) return false;

        float armorMult = 1.0f - Math.min(0.60f, player.getArmorValue() * 0.04f);
        float estDamage = Math.max(0.5f, amount * armorMult);
        if (estDamage >= player.getHealth()) {
            player.setHealth(player.getMaxHealth());
            player.clearFire();
            player.fallDistance = 0.0f;
            player.setDeltaMovement(0, 0, 0);
            player.getFoodData().setFoodLevel(20);
            ServerMc.playPlayerSound(player, SoundEvents.PLAYER_HURT, SoundSource.PLAYERS, 1.0f, 0.85f);
            ps.guess = null;
            MinecraftServer server = ServerMc.serverOf(player);
            if (server != null) {
                handleConfirm(server, player, ps);
            }
            return false;
        }
        return true;
    }

    private void handleConfirm(MinecraftServer server, ServerPlayer player, PlayerMatchState ps) {
        ps.confirmed = true;
        ps.confirmElapsedSeconds = currentElapsedSeconds();
        if (!isMultiplayer() || allOnlineConfirmed(server)) {
            finishRound(server);
            return;
        }
        boolean canTriggerPressure = !isTeamDuel() || teamAllOnlineConfirmed(server, ps.team);
        int pressure = match.config().pressureSeconds();
        if (canTriggerPressure && !pressureActive && pressure > 0) {
            pressureActive = true;
            int pTicks = pressure * 20;
            if (match.config().roundSeconds() == 0 || ticksLeft > pTicks) {
                ticksLeft = pTicks;
            }
            broadcastClock(server);
        }
        enterInspectArena(player, ps, true);
        broadcastMatchState(server);
        mpLobby.broadcastRoster(server, participants);
    }

    private boolean teamAllOnlineConfirmed(MinecraftServer server, int team) {
        if (team == 0) return false;
        boolean found = false;
        for (ServerPlayer p : onlineParticipants(server)) {
            PlayerMatchState ps = participants.get(p.getUUID());
            if (ps != null && ps.team == team) {
                found = true;
                if (!ps.confirmed) return false;
            }
        }
        return found;
    }

    public boolean onRightClickItem(ServerPlayer player, ItemStack stack) {
        if (player == null || stack == null || stack.isEmpty()) return false;
        PlayerMatchState ps = participants.get(player.getUUID());
        if (ps == null || ps.inspecting || phase != Phase.EXPLORING || spawn == null) return false;
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom == null || !custom.copyTag().getBooleanOr(SoloRoundGear.RETURN_COMPASS_TAG, false)) return false;
        if (!player.getCooldowns().isOnCooldown(stack)) {
            returnToStart(player, ps);
            player.getCooldowns().addCooldown(stack, 20);
            ServerMc.playPlayerSound(player, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.35f);
        }
        return true;
    }

    public boolean shouldCancelEnderPearl(ServerPlayer player, double px, double pz) {
        MinecraftServer server = ServerMc.serverOf(player);
        if (player == null || server == null || !MatchLobby.contains(server.overworld())) return false;
        PlayerMatchState ps = participants.get(player.getUUID());
        if (ps == null) return false;
        if (phase != Phase.EXPLORING || ps.inspecting || arena == null) {
            return true;
        }
        int tx = (int) Math.floor(px);
        int tz = (int) Math.floor(pz);
        if (!arena.isInsideWorldBlocks(tx, tz) || !ps.isWithinPlayBounds(px, pz)) {
            SoloRoundGear.refundOnePearl(player);
            return true;
        }
        ps.pearlsAnchorX = px;
        ps.pearlsAnchorZ = pz;
        player.fallDistance = 0.0f;
        return false;
    }

    private void requestAdvance(MinecraftServer server) {
        round++;
        advancing = true;
        interStage = MpPayloads.STAGE_NORMAL;
        interStageTicks = 0;
        if (preparation == Preparation.IDLE || preparation == Preparation.FAILED) queuePreparation();
        broadcastMatchState(server);
    }

    private void queuePreparation() {
        pendingZoneId = 0;
        pendingTarget = null;
        pendingLandmark = null;
        activeLandmark = null;
        pendingWiki = null;
        activeWiki = null;
        pendingEvents = SoloRoundEvents.PreparedEvents.NONE;
        pendingIntel = SoloShopIntel.RoundIntel.EMPTY;
        resolving = false;
        preparation = Preparation.GENERATING;
    }

    public void tick(MinecraftServer server) {
        MatchLobby.tick(server.overworld());
        if (phase == Phase.LOBBY && participants.values().stream().noneMatch(p -> p.inspecting)) {
            cleaner.tick(server);
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!MatchLobby.contains(player.level())) continue;
            PlayerMatchState ps = participants.get(player.getUUID());
            if (ps == null) {
                if (player.getY() < 52) MatchLobby.returnToSpawn(player);
                continue;
            }
            if (phase == Phase.EXPLORING && !finishing && spawn != null && arena != null) {
                if (ps.inspecting) tickInspect(player, ps);
                else tickParticipantArena(player, ps);
            } else if (ps.inspecting) {
                tickInspect(player, ps);
            } else if ((phase == Phase.RESULT || phase == Phase.SUMMARY) && inspectArena != null && inspectSpawn != null) {
                if (player.getY() < inspectSpawn.getY() - 64
                        || !inspectArena.isInsideWorldBlocks(player.getBlockX(), player.getBlockZ())) {
                    teleportToLanding(player, inspectSpawn, inspectYaw);
                }
            } else if (!finishing && player.getY() < 52) {
                MatchLobby.returnToSpawn(player);
            }
        }

        if (phase == Phase.EXPLORING && !finishing && spawn != null && arena != null) {
            tickSharedClock(server);
            apocController.tick(server, isApocalypseActive(), arena, participants, onlineParticipants(server));
            if (activeExpandPlayerId != null) {
                ServerPlayer expPlayer = server.getPlayerList().getPlayer(activeExpandPlayerId);
                PlayerMatchState expState = participants.get(activeExpandPlayerId);
                if (expPlayer == null || expState == null) {
                    activeExpandPlayerId = null;
                    activeExpandDir = ExpandDir.NONE;
                    expandQueued = false;
                } else if (expandQueued && !ctx.arnisService().isBusy()) {
                    tryLaunchPendingExpand(server, expPlayer, expState);
                } else if (!expandQueued && !ctx.arnisService().isBusy()) {
                    completeOrFailExpand(server, expPlayer, expState);
                }
            }
        }

        if (activeExpandPlayerId == null && preparation == Preparation.GENERATING && !ctx.arnisService().isBusy()) {
            ServerPlayer genPlayer = primaryGeneratorPlayer(server);
            if (genPlayer != null) checkPreparation(server, genPlayer);
        }
        if (advancing && preparation == Preparation.READY) {
            openArena(server);
        }

        // GeoGuessing inter-round sequence in Multiplayer:
        // Stage 1: 5s Result map & HP drain -> Stage 2: 5..4..3..2..1 countdown while flying -> Stage 3 (if still generating) -> Teleport
        if (phase == Phase.RESULT && isMultiplayer() && !advancing) {
            if (interStage == MpPayloads.STAGE_RESULT_VIEW) {
                if (interStageTicks > 0) {
                    interStageTicks--;
                    if (interStageTicks % 20 == 0) broadcastMpSync(server);
                }
                if (interStageTicks <= 0) {
                    if (!hasAnotherRound()) {
                        enterSummary(server);
                    } else {
                        interStage = MpPayloads.STAGE_COUNTDOWN;
                        interStageTicks = MP_COUNTDOWN_TICKS;
                        broadcastMpSync(server);
                    }
                }
            } else if (interStage == MpPayloads.STAGE_COUNTDOWN) {
                if (interStageTicks > 0) {
                    interStageTicks--;
                    if (interStageTicks % 20 == 0) broadcastMpSync(server);
                }
                if (interStageTicks <= 0) {
                    if (preparation == Preparation.READY || preparation == Preparation.FAILED) {
                        advanceFromResult(server);
                    } else {
                        interStage = MpPayloads.STAGE_WAITING_GEN;
                        broadcastMpSync(server);
                    }
                }
            } else if (interStage == MpPayloads.STAGE_WAITING_GEN) {
                if (preparation == Preparation.READY || preparation == Preparation.FAILED) {
                    advanceFromResult(server);
                }
            }
        }
        if (phase == Phase.SUMMARY && summaryAutoReturnTicks > 0) {
            summaryAutoReturnTicks--;
            if (summaryAutoReturnTicks <= 0) {
                returnAllToLobby(server);
            } else if (summaryAutoReturnTicks <= 15 * 20 && summaryAutoReturnTicks % 20 == 0) {
                Clock pkt = new Clock(summaryAutoReturnTicks / 20, 30, false);
                for (ServerPlayer p : onlineParticipants(server)) {
                    EarthGpsServices.network().sendToPlayerIfSupported(p, pkt);
                }
            }
        }
    }

    private void tickParticipantArena(ServerPlayer player, PlayerMatchState ps) {
        if (!MatchLobby.contains(player.level()) || player.getY() < spawn.getY() - 128) {
            returnToStart(player, ps);
        } else {
            if (isShrinkingZoneActive()) {
                updateShrinkingBounds(ps);
                if (player.tickCount % 5 == 0) {
                    sendBorder(player, ps, true, false);
                }
            }
            if (ps.hasPlayBounds) clampInsidePlayBounds(player, ps);
            MovementRule moveRule = match.config().movementRule();
            if (moveRule == MovementRule.PEARLS_ONLY || moveRule == MovementRule.NO_MOVE) {
                double dx = player.getX() - ps.pearlsAnchorX;
                double dz = player.getZ() - ps.pearlsAnchorZ;
                if (dx * dx + dz * dz > 0.35 * 0.35) {
                    ServerMc.teleport(player, ServerMc.serverOf(player).overworld(), ps.pearlsAnchorX, player.getY(), ps.pearlsAnchorZ,
                            player.getYRot(), player.getXRot());
                    player.setDeltaMovement(0, Math.min(0, player.getDeltaMovement().y), 0);
                }
            }
        }
        if (isApocalypseActive()) {
            var fd = player.getFoodData();
            if (fd.getFoodLevel() < 16 || (fd.getFoodLevel() > 16 && fd.getSaturationLevel() <= 0.0f)) {
                fd.setFoodLevel(16);
            }
        } else {
            player.getFoodData().setFoodLevel(20);
        }
        lanternLight.tick(player, lanternViewersFor(ServerMc.serverOf(player), player, ps), nightLanternActive);
    }

    private void updateShrinkingBounds(PlayerMatchState ps) {
        if (baseArenaWorldBounds == null || spawn == null) return;
        ps.recomputePlayBounds(baseArenaWorldBounds, expandedWorldBounds);
        if (!ps.hasPlayBounds) return;
        int totalSecs = match == null ? 0 : match.config().roundSeconds();
        double progress;
        if (totalSecs > 0) {
            progress = Math.clamp(1.0 - (double) ticksLeft / (totalSecs * 20.0), 0.0, 1.0);
        } else if (pressureActive) {
            int pSecs = Math.max(1, match.config().pressureSeconds());
            progress = Math.clamp(1.0 - (double) ticksLeft / (pSecs * 20.0), 0.0, 1.0);
        } else {
            progress = Math.clamp((double) unlimitedTicks / (180.0 * 20.0), 0.0, 1.0);
        }
        double fullW = ps.playMaxX - ps.playMinX;
        double fullD = ps.playMaxZ - ps.playMinZ;
        double minHalfX = Math.max(12.0, fullW * 0.12);
        double minHalfZ = Math.max(12.0, fullD * 0.12);
        double sx = Math.clamp(spawn.getX() + 0.5, ps.playMinX + 4.0, ps.playMaxX - 4.0);
        double sz = Math.clamp(spawn.getZ() + 0.5, ps.playMinZ + 4.0, ps.playMaxZ - 4.0);
        double targetMinX = Math.max(ps.playMinX, sx - minHalfX);
        double targetMaxX = Math.min(ps.playMaxX, sx + minHalfX);
        double targetMinZ = Math.max(ps.playMinZ, sz - minHalfZ);
        double targetMaxZ = Math.min(ps.playMaxZ, sz + minHalfZ);
        ps.playMinX = ps.playMinX + (targetMinX - ps.playMinX) * progress;
        ps.playMaxX = ps.playMaxX + (targetMaxX - ps.playMaxX) * progress;
        ps.playMinZ = ps.playMinZ + (targetMinZ - ps.playMinZ) * progress;
        ps.playMaxZ = ps.playMaxZ + (targetMaxZ - ps.playMaxZ) * progress;
        ps.hasPlayBounds = ps.playMaxX > ps.playMinX + 4.0 && ps.playMaxZ > ps.playMinZ + 4.0;
    }

    private List<ServerPlayer> lanternViewersFor(MinecraftServer server, ServerPlayer owner, PlayerMatchState ownerState) {
        if (server == null) return List.of(owner);
        if (!shouldHideOpponents()) return onlineParticipants(server);
        List<ServerPlayer> viewers = new ArrayList<>();
        for (ServerPlayer p : onlineParticipants(server)) {
            if (p.getUUID().equals(owner.getUUID())) {
                viewers.add(p);
                continue;
            }
            PlayerMatchState vs = participants.get(p.getUUID());
            if (vs == null) continue;
            boolean sameTeam = ownerState.team != 0 && vs.team == ownerState.team;
            if (sameTeam || vs.confirmed || vs.inspecting) {
                viewers.add(p);
            }
        }
        return viewers;
    }

    private void tickSharedClock(MinecraftServer server) {
        boolean expanding = activeExpandPlayerId != null;
        int totalSeconds = match.config().roundSeconds();
        if (totalSeconds == 0 && !pressureActive) {
            if (!expanding || (++expandSlowHalfTick & 1) == 0) unlimitedTicks++;
            if (unlimitedTicks % 20 == 0) broadcastClock(server);
            return;
        }
        if (ticksLeft % 20 == 0) broadcastClock(server);
        boolean stepTick = !expanding || (++expandSlowHalfTick & 1) == 0;
        if (stepTick) ticksLeft--;
        if (ticksLeft <= 0 && !finishing) finishRound(server);
    }

    private void broadcastClock(MinecraftServer server) {
        boolean expanding = activeExpandPlayerId != null;
        int totalSecs = match == null ? 0 : match.config().roundSeconds();
        int displayTotal = (totalSecs == 0 && pressureActive) ? match.config().pressureSeconds() : totalSecs;
        int displayLeft = (displayTotal == 0) ? 0 : Math.max(0, ticksLeft / 20);
        Clock pkt = new Clock(displayLeft, displayTotal, expanding);
        for (ServerPlayer p : onlineParticipants(server)) {
            EarthGpsServices.network().sendToPlayerIfSupported(p, pkt);
        }
    }

    private void tickInspect(ServerPlayer player, PlayerMatchState ps) {
        GeoZone z = phase == Phase.EXPLORING ? arena : inspectArena;
        BlockPos sp = phase == Phase.EXPLORING ? spawn : inspectSpawn;
        if (z == null || sp == null) {
            stopInspecting(player, ps);
            MatchLobby.enter(player);
            return;
        }
        if (player.getY() < sp.getY() - 64) {
            teleportToLanding(player, sp.above(4), inspectYaw);
        } else if (ps.hasPlayBounds) {
            clampInsidePlayBounds(player, ps);
        }
    }

    private void enterInspectArena(ServerPlayer player, PlayerMatchState ps, boolean autoAfterConfirm) {
        GeoZone z = autoAfterConfirm ? arena : inspectArena;
        BlockPos sp = autoAfterConfirm ? spawn : inspectSpawn;
        float yaw = autoAfterConfirm ? spawnYaw : inspectYaw;
        if (z == null || sp == null) return;
        ps.inspecting = true;
        if (!autoAfterConfirm) {
            WorldGeoConfig.BlockBounds full = unionWorldBounds(z);
            ps.recomputePlayBounds(full, Map.of());
        } else {
            SoloRoundGear.setMovementLocked(player, false);
        }
        MatchLobby.resetWorldBorder(ServerMc.serverOf(player).overworld());
        player.setGameMode(GameType.ADVENTURE);
        player.getAbilities().mayfly = true;
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        if (!autoAfterConfirm) {
            teleportToLanding(player, sp.above(4), yaw);
        } else {
            ServerMc.teleport(player, ServerMc.serverOf(player).overworld(), player.getX(), player.getY() + 1.5, player.getZ(), player.getYRot(), player.getXRot());
        }
        sendBorder(player, ps, true, false);
        sendAtmosphere(player, true);
        send(player);
    }

    private void stopInspecting(ServerPlayer player, PlayerMatchState ps) {
        if (!ps.inspecting) return;
        ps.inspecting = false;
        player.getAbilities().flying = false;
        player.getAbilities().mayfly = false;
        player.onUpdateAbilities();
        ps.hasPlayBounds = false;
        sendBorder(player, null, false, false);
        sendAtmosphere(player, false);
    }

    private void checkPreparation(MinecraftServer server, ServerPlayer genPlayer) {
        if (pendingTarget == null) {
            if (resolving || match == null) return;
            resolving = true;
            SoloLocationCatalog.Entry entry = match.entryFor(phase == Phase.EXPLORING);
            SoloLandmarkCatalog.Landmark landmark = match.landmarkFor(phase == Phase.EXPLORING);
            String prefLang = ctx.messages().langOf(genPlayer);
            long pointSeed = match.pointSeed(phase == Phase.EXPLORING);
            List<Integer> eventChances = match.config().eventChances();
            int expectedRound = round;
            SoloMatch activeMatch = match;
            ctx.httpClient().runAsync(() -> {
                GpsCoords resolved;
                WikipediaService.WikiSummary wiki = null;
                if (landmark != null) {
                    resolved = landmark.centerMidpoint();
                    wiki = ctx.wikipediaService().getSummary(landmark.wikiTitle(prefLang), prefLang);
                    if (wiki == null && !landmark.wikiEn().equals(landmark.wikiTitle(prefLang))) {
                        wiki = ctx.wikipediaService().getSummary(landmark.wikiEn(), prefLang);
                    }
                } else {
                    resolved = SoloLocationResolver.resolveStreetPoint(ctx.httpClient(), entry, pointSeed);
                }
                SoloRoundEvents.PreparedEvents preparedEvents = SoloRoundEvents.prepare(
                        weatherClient, eventChances, pointSeed, resolved.lat(), resolved.lon());
                String cc = landmark != null ? landmark.countryCode() : entry.countryCode();
                String cityEn = landmark != null ? landmark.cityEn() : entry.nameEn();
                String cityRu = landmark != null ? landmark.cityRu() : entry.nameRu();
                String countryEn = landmark != null ? landmark.countryEn() : entry.countryEn();
                String countryRu = landmark != null ? landmark.countryRu() : entry.countryRu();
                SoloShopIntel.RoundIntel preparedIntel = SoloShopIntel.prepare(
                        ctx.httpClient(), weatherClient, preparedEvents.meteo(),
                        resolved.lat(), resolved.lon(), cc, cityEn, cityRu, countryEn, countryRu,
                        preparedEvents.forceWinter());
                WikipediaService.WikiSummary finalWiki = wiki;
                server.execute(() -> {
                    resolving = false;
                    ServerPlayer activeGen = primaryGeneratorPlayer(server);
                    if (activeGen == null || match != activeMatch
                            || preparation != Preparation.GENERATING || round != expectedRound) {
                        return;
                    }
                    pendingTarget = resolved;
                    pendingLandmark = landmark;
                    pendingWiki = finalWiki;
                    pendingEvents = preparedEvents;
                    pendingIntel = preparedIntel;
                    int sizeBlocks = match.config().arenaSize().blocks();
                    SoloWorldHistory history = SoloWorldHistory.get(server.overworld());
                    pendingZoneId = ctx.arnisService().generateSoloArea(
                            activeGen, resolved.lat(), resolved.lon(), sizeBlocks,
                            cleaner.busyOrPendingZoneIds(), history.nextZoneId(),
                            preparedEvents.forceWinter(), preparedEvents.postApocalyptic());
                    if (pendingZoneId < 0) failPreparation(server, false);
                    else {
                        cleaner.markZoneAllocated(pendingZoneId);
                        history.recordAllocatedZoneId(pendingZoneId);
                    }
                });
            });
            return;
        }
        if (pendingZoneId <= 0) return;
        GeoZone readyZone = preparedArea(server);
        if (readyZone == null) {
            failPreparation(server, false);
        } else {
            if (matchArenas.stream().noneMatch(z -> z.id() == readyZone.id())) matchArenas.add(readyZone);
            preparation = Preparation.READY;
            if (phase == Phase.RESULT && !advancing) {
                for (ServerPlayer p : onlineParticipants(server)) {
                    ServerMc.playPlayerSound(p, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.45f, 1.25f);
                }
                broadcastMatchState(server);
            } else if (phase == Phase.EXPLORING && !advancing) {
                broadcastMatchState(server);
            }
        }
    }

    private GeoZone preparedArea(MinecraftServer server) {
        var info = ctx.worldConfig().getWorldInfo(server);
        return info == null ? null : info.zones().stream()
                .filter(zone -> zone.id() == pendingZoneId && !zone.localBounds().isEmpty())
                .findFirst().orElse(null);
    }

    private void failPreparation(MinecraftServer server, boolean spawnFailure) {
        if (spawnFailure && match != null) {
            match.replaceCurrentLocation(SoloWorldHistory.get(server.overworld()).locations());
        }
        preparation = Preparation.FAILED;
        advancing = false;
        pendingTarget = null;
        pendingLandmark = null;
        pendingWiki = null;
        pendingEvents = SoloRoundEvents.PreparedEvents.NONE;
        pendingIntel = SoloShopIntel.RoundIntel.EMPTY;
        pendingZoneId = 0;
        if (match != null && match.completed() == 0 && phase != Phase.EXPLORING) {
            phase = spawnFailure ? Phase.SPAWN_FAILED : Phase.FAILED;
        }
        broadcastMatchState(server);
    }

    private void openArena(MinecraftServer server) {
        arena = preparedArea(server);
        if (arena == null) {
            failPreparation(server, false);
            return;
        }
        GpsCoords planned = pendingTarget != null ? pendingTarget : match.generationTarget(false);
        activeLandmark = pendingLandmark;
        activeWiki = pendingWiki;
        activeEvents = pendingEvents != null ? pendingEvents : SoloRoundEvents.PreparedEvents.NONE;
        activeIntel = pendingIntel != null ? pendingIntel : SoloShopIntel.RoundIntel.EMPTY;
        GpsCoords spawnTarget = activeLandmark != null ? activeLandmark.spawnCoords() : planned;
        var point = arena.toWorldBlock(spawnTarget.lat(), spawnTarget.lon());
        var level = server.overworld();
        var chunks = level.getChunkSource();
        int centerCx = point.x() >> 4;
        int centerCz = point.z() >> 4;
        int requestedRound = round;
        int ticketId = Math.max(1, requestedRound);
        preparation = Preparation.LOADING;
        if (match.completed() == 0) phase = Phase.LOADING;
        broadcastMatchState(server);

        List<ChunkPos> loadedTickets = new ArrayList<>(9);
        List<CompletableFuture<?>> futures = new ArrayList<>(9);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                ChunkPos cp = new ChunkPos(centerCx + dx, centerCz + dz);
                chunks.addTicketWithRadius(SPAWN_TICKET, cp, 1);
                loadedTickets.add(cp);
                futures.add(chunks.getChunkFuture(cp.x(), cp.z(), ChunkStatus.FULL, true));
            }
        }

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).whenCompleteAsync((ignored, error) -> {
            try {
                if (participants.isEmpty() || round != requestedRound
                        || preparation != Preparation.LOADING || !advancing) {
                    return;
                }
                ChunkAccess center = chunks.getChunkNow(centerCx, centerCz);
                if (activeLandmark == null && error == null && center != null && waterRerolls < MAX_WATER_REROLLS
                        && SoloSpawnFinder.isMostlyWater(level, arena, point.x(), point.z())) {
                    waterRerolls++;
                    EarthGpsServices.LOGGER.warn("Generated round area {} is mostly water; auto-rerolling location ({}/{})",
                            pendingZoneId, waterRerolls, MAX_WATER_REROLLS);
                    match.replaceCurrentLocation(SoloWorldHistory.get(level).locations());
                    pendingZoneId = 0;
                    pendingTarget = null;
                    pendingLandmark = null;
                    pendingWiki = null;
                    pendingEvents = SoloRoundEvents.PreparedEvents.NONE;
                    preparation = Preparation.IDLE;
                    advancing = false;
                    requestAdvance(server);
                    return;
                }
                SoloSpawnFinder.SpawnSpot spot = error == null && center != null
                        ? SoloSpawnFinder.findStreetSpawn(level, arena, point.x(), point.z()) : null;
                BlockPos chosenPos = spot != null ? spot.pos() : null;
                if (chosenPos == null && activeLandmark != null && error == null && center != null) {
                    BlockPos dry = TeleportHandler.findDryLandingPos(level, point.x(), point.z());
                    if (dry != null && arena.isInsideWorldBlocks(dry.getX(), dry.getZ())) {
                        chosenPos = dry;
                    }
                }
                spawn = chosenPos;
                if (chosenPos != null && activeLandmark != null) {
                    var monumentBlock = arena.toWorldBlock(activeLandmark.lat(), activeLandmark.lon());
                    double dx = (monumentBlock.x() + 0.5) - (chosenPos.getX() + 0.5);
                    double dz = (monumentBlock.z() + 0.5) - (chosenPos.getZ() + 0.5);
                    spawnYaw = (dx * dx + dz * dz) > 0.25
                            ? (float) Math.toDegrees(Math.atan2(-dx, dz))
                            : (spot != null ? spot.yaw() : 0.0f);
                } else {
                    spawnYaw = spot != null ? spot.yaw() : 0.0f;
                }
                beginExploring(server);
            } finally {
                for (ChunkPos cp : loadedTickets) chunks.removeTicketWithRadius(SPAWN_TICKET, cp, 1);
            }
        }, server);
    }

    private void beginExploring(MinecraftServer server) {
        if (spawn == null || !arena.isInsideWorldBlocks(spawn.getX(), spawn.getZ())) {
            EarthGpsServices.LOGGER.warn("Could not find a road starting block in round area {}", pendingZoneId);
            failPreparation(server, true);
            return;
        }
        ServerLevel level = server.overworld();
        nightLanternActive = SoloRoundEvents.applyOnRoundStart(level, activeEvents);
        apocController.reset();
        syncTimeToClients(level);
        MatchLobby.resetWorldBorder(level);

        baseArenaWorldBounds = unionWorldBounds(arena);
        expandedWorldBounds.clear();
        activeExpandPlayerId = null;
        activeExpandDir = ExpandDir.NONE;
        expandQueued = false;
        expandInitialBoundsCount = 0;
        expandSlowHalfTick = 0;
        waterRerolls = 0;
        pressureActive = false;
        interStage = MpPayloads.STAGE_NORMAL;
        interStageTicks = 0;
        mapPings.clear();
        lastStandings = List.of();

        inspectArena = arena;
        inspectSpawn = spawn;
        inspectYaw = spawnYaw;
        target = activeLandmark != null
                ? activeLandmark.monumentCoords()
                : arena.toGps(spawn.getX() + 0.5, spawn.getZ() + 0.5);
        advancing = false;
        preparation = Preparation.IDLE;
        pendingZoneId = 0;
        pendingTarget = null;
        pendingLandmark = null;
        pendingWiki = null;
        pendingEvents = SoloRoundEvents.PreparedEvents.NONE;
        pendingIntel = SoloShopIntel.RoundIntel.EMPTY;

        int roundSecs = match.config().roundSeconds();
        ticksLeft = roundSecs * 20;
        unlimitedTicks = 0;
        SoloWorldHistory.get(level).visit(match.currentLocation());
        phase = Phase.EXPLORING;
        if (hasNextRoundAfterCurrent()) queuePreparation();

        boolean hideOpponents = shouldHideOpponents();
        boolean apoc = isApocalypseActive();
        boolean lowGrav = isLowGravityActive();
        boolean movementLocked = match.config().movementRule() == MovementRule.PEARLS_ONLY
                || match.config().movementRule() == MovementRule.NO_MOVE;
        int startTokens = (match.config().mode().isStreakMode() && match.config().movementRule() == MovementRule.NO_MOVE) ? 1 : 0;
        for (ServerPlayer player : onlineParticipants(server)) {
            PlayerMatchState ps = participants.get(player.getUUID());
            if (ps == null) continue;
            ps.resetForNewRound(spawn.getX() + 0.5, spawn.getZ() + 0.5, baseArenaWorldBounds, startTokens);
            SoloRoundGear.equipForRound(player, spawn, match.config().movementRule(), ps.remainingPearls, nightLanternActive, apoc);
            SoloRoundGear.setLowGravity(player, lowGrav, movementLocked);
            SoloRoundGear.setHiddenCollision(player, hideOpponents);
            SoloRoundGear.setWaypointHidden(player, hideOpponents && !isTeamDuel());
            teleportToLandingWithVfx(player, spawn, spawnYaw);
            sendBorder(player, ps, true, false);
            sendAtmosphere(player, true);
            sendShopSync(player, ps);
        }
        broadcastClock(server);
        broadcastMatchState(server);
        mpLobby.broadcastRoster(server, participants);
    }

    private void handleExpand(MinecraftServer server, ServerPlayer player, PlayerMatchState ps, ExpandDir dir) {
        if (phase != Phase.EXPLORING || finishing || ps.confirmed || arena == null || match == null) return;
        if (dir == null || dir == ExpandDir.NONE) return;
        if (!SoloMatch.supportsExpansion(match.config())) return;
        if (ps.expandStatus != ExpandStatus.IDLE) return;
        if (hasNextRoundAfterCurrent() && preparation != Preparation.READY && preparation != Preparation.FAILED) return;
        int totalSecs = match.config().roundSeconds();
        if ((totalSecs > 0 || pressureActive) && ticksLeft <= SoloMatch.EXPAND_MIN_REMAINING_SECONDS * 20) return;

        // Instant unlock if another participant already generated this direction earlier this round!
        if (expandedWorldBounds.containsKey(dir)) {
            if (match.config().mode().isStreakMode()
                    && !SoloRoundGear.consumePearls(player, SoloMatch.EXPAND_STREAK_PEARL_COST)) {
                return;
            }
            unlockExpandedDir(server, player, ps, dir);
            return;
        }

        if (activeExpandPlayerId != null || ctx.arnisService().isBusy()) return;
        if (match.config().mode().isStreakMode()
                && !SoloRoundGear.consumePearls(player, SoloMatch.EXPAND_STREAK_PEARL_COST)) {
            return;
        }

        activeExpandPlayerId = player.getUUID();
        activeExpandDir = dir;
        expandQueued = true;
        expandInitialBoundsCount = arena.localBounds().size();
        expandSlowHalfTick = 0;
        ps.expandStatus = ExpandStatus.GENERATING;
        ps.expandDir = dir;

        tryLaunchPendingExpand(server, player, ps);
        ServerMc.playPlayerSound(player, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.55f, 1.15f);
        sendBorder(player, ps, true, false);
        broadcastClock(server);
        sendShopSync(player, ps);
        send(player);
    }

    private void tryLaunchPendingExpand(MinecraftServer server, ServerPlayer player, PlayerMatchState ps) {
        if (arena == null || arena.localBounds().isEmpty() || activeExpandDir == ExpandDir.NONE) {
            failExpand(server, player, ps);
            return;
        }
        WorldGeoConfig.BlockBounds base = arena.localBounds().get(0);
        int w = base.maxX() - base.minX() + 1;
        int d = base.maxZ() - base.minZ() + 1;
        WorldTileGrid.TileRect nextRect = new WorldTileGrid.TileRect(
                base.minX() + activeExpandDir.dx() * w,
                base.maxX() + activeExpandDir.dx() * w,
                base.minZ() + activeExpandDir.dz() * d,
                base.maxZ() + activeExpandDir.dz() * d);
        if (ctx.arnisService().expandSoloArea(player, arena, nextRect, activeEvents.forceWinter(), activeEvents.postApocalyptic())) {
            expandQueued = false;
        } else if (!ctx.arnisService().isBusy()) {
            failExpand(server, player, ps);
        }
    }

    private void completeOrFailExpand(MinecraftServer server, ServerPlayer player, PlayerMatchState ps) {
        if (arena == null) {
            failExpand(server, player, ps);
            return;
        }
        var info = ctx.worldConfig().getWorldInfo(server);
        GeoZone updated = info == null ? null : info.zones().stream()
                .filter(z -> z.id() == arena.id()).findFirst().orElse(null);
        if (updated != null && updated.localBounds().size() > expandInitialBoundsCount) {
            arena = updated;
            inspectArena = updated;
            List<WorldGeoConfig.BlockBounds> wb = updated.worldBounds();
            WorldGeoConfig.BlockBounds newBounds = wb.get(wb.size() - 1);
            ExpandDir finishedDir = activeExpandDir;
            expandedWorldBounds.put(finishedDir, newBounds);
            activeExpandPlayerId = null;
            activeExpandDir = ExpandDir.NONE;
            expandQueued = false;
            unlockExpandedDir(server, player, ps, finishedDir);
            broadcastClock(server);
        } else {
            failExpand(server, player, ps);
        }
    }

    private void unlockExpandedDir(MinecraftServer server, ServerPlayer requester, PlayerMatchState ps, ExpandDir dir) {
        if (isCoop() || isTeamDuel()) {
            int reqTeam = ps.team;
            for (ServerPlayer p : onlineParticipants(server)) {
                PlayerMatchState s = participants.get(p.getUUID());
                if (s == null) continue;
                if (isTeamDuel() && s.team != reqTeam) continue;
                s.unlockedDirs.add(dir);
                s.recomputePlayBounds(baseArenaWorldBounds, expandedWorldBounds);
                s.expandStatus = ExpandStatus.DONE;
                s.expandDir = ExpandDir.NONE;
                ServerMc.playPlayerSound(p, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.45f, 1.25f);
                sendBorder(p, s, true, true);
                sendShopSync(p, s);
                send(p);
            }
        } else {
            ps.unlockedDirs.add(dir);
            ps.recomputePlayBounds(baseArenaWorldBounds, expandedWorldBounds);
            ps.expandStatus = ExpandStatus.DONE;
            ps.expandDir = ExpandDir.NONE;
            ServerMc.playPlayerSound(requester, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.45f, 1.25f);
            sendBorder(requester, ps, true, true);
            sendShopSync(requester, ps);
            send(requester);
        }
    }

    private void failExpand(MinecraftServer server, ServerPlayer player, PlayerMatchState ps) {
        if (match != null && match.config().mode().isStreakMode()) {
            for (int i = 0; i < SoloMatch.EXPAND_STREAK_PEARL_COST; i++) SoloRoundGear.refundOnePearl(player);
        }
        ps.expandStatus = ExpandStatus.IDLE;
        ps.expandDir = ExpandDir.NONE;
        activeExpandPlayerId = null;
        activeExpandDir = ExpandDir.NONE;
        expandQueued = false;
        sendBorder(player, ps, true, false);
        broadcastClock(server);
        sendShopSync(player, ps);
        send(player);
    }

    private void finishRound(MinecraftServer server) {
        if (finishing || match == null) return;
        finishing = true;
        int elapsed = currentElapsedSeconds();
        GpsCoords finalTarget = target;
        SoloMatch activeMatch = match;
        int activeRound = round;

        if (activeExpandPlayerId != null) {
            ctx.arnisService().cancelActiveForSolo(server);
            PlayerMatchState expState = participants.get(activeExpandPlayerId);
            if (expState != null && match.config().mode().isStreakMode()) {
                expState.remainingPearls = Math.min(SoloMatch.pearlCap(match.config()),
                        expState.remainingPearls + SoloMatch.EXPAND_STREAK_PEARL_COST);
            }
            activeExpandPlayerId = null;
            activeExpandDir = ExpandDir.NONE;
            expandQueued = false;
        }

        Map<UUID, GpsCoords> finalGuesses = new LinkedHashMap<>();
        Map<UUID, Integer> finalElapsed = new HashMap<>();
        Map<UUID, Boolean> finalExpanded = new HashMap<>();
        Map<UUID, String> finalLangs = new HashMap<>();
        Map<UUID, String> resolvedCc = new HashMap<>();
        Map<UUID, String> resolvedCountry = new HashMap<>();
        Map<UUID, String> resolvedCity = new HashMap<>();
        List<UUID> needNominatim = new ArrayList<>();

        boolean keepFlyingMp = isMultiplayer();
        for (PlayerMatchState ps : participants.values()) {
            ServerPlayer sp = server.getPlayerList().getPlayer(ps.id);
            String lang = sp != null ? ctx.messages().langOf(sp) : "en_us";
            finalLangs.put(ps.id, lang);
            finalGuesses.put(ps.id, ps.guess);
            finalElapsed.put(ps.id, ps.confirmed && ps.confirmElapsedSeconds > 0 ? ps.confirmElapsedSeconds : elapsed);
            finalExpanded.put(ps.id, ps.expandStatus == ExpandStatus.DONE);
            if (sp != null) {
                ps.remainingPearls = SoloRoundGear.countPearls(sp);
                SoloRoundGear.setMovementLocked(sp, false);
                SoloRoundGear.setLowGravity(sp, false, false);
                SoloRoundGear.setHiddenCollision(sp, false);
                SoloRoundGear.setWaypointHidden(sp, false);
                SoloRoundGear.restoreInventory(sp);
                sp.setGameMode(GameType.ADVENTURE);
                sp.setDeltaMovement(0, 0, 0);
                sp.fallDistance = 0;
                if (keepFlyingMp) {
                    ps.inspecting = true;
                    sp.getAbilities().mayfly = true;
                    sp.getAbilities().flying = true;
                    sp.onUpdateAbilities();
                    ps.recomputePlayBounds(unionWorldBounds(inspectArena), Map.of());
                    sendBorder(sp, ps, true, false);
                    sendAtmosphere(sp, true);
                    sendShopSyncEmpty(sp);
                } else {
                    ps.inspecting = false;
                    ps.hasPlayBounds = false;
                    sp.getAbilities().flying = false;
                    sp.getAbilities().mayfly = false;
                    sp.onUpdateAbilities();
                    sendBorder(sp, null, false, false);
                    sendAtmosphere(sp, false);
                    sendShopSyncEmpty(sp);
                }
            }
            ps.expandStatus = ExpandStatus.IDLE;
            ps.expandDir = ExpandDir.NONE;
            ps.readyNext = false;

            if (ps.guess != null) {
                String cc = OfflineCountryLocator.lookupIso2(ps.guess.lat(), ps.guess.lon());
                if (cc != null) {
                    resolvedCc.put(ps.id, cc);
                    resolvedCountry.put(ps.id, OfflineCountryLocator.localizedCountryName(cc, lang));
                }
                if (match.config().mode() == GameMode.LANDMARK_STREAK) {
                    double distMeters = DistanceCalculator.calculateHaversine(
                            ps.guess.lat(), ps.guess.lon(), finalTarget.lat(), finalTarget.lon());
                    if (distMeters > SoloMatch.LANDMARK_CITY_RADIUS_METERS) {
                        needNominatim.add(ps.id);
                    }
                } else if (cc == null && match.config().mode().isStreakMode()) {
                    needNominatim.add(ps.id);
                }
            }
        }

        resetWorldEnv(server);
        spawn = null;
        arena = null;

        if (!needNominatim.isEmpty()) {
            ctx.httpClient().runAsync(() -> {
                for (UUID id : needNominatim) {
                    GpsCoords g = finalGuesses.get(id);
                    if (g == null) continue;
                    NominatimGeocoder.ReverseResult rev = ctx.geocoder().reverse(g.lat(), g.lon(), finalLangs.get(id));
                    if (rev != null) {
                        resolvedCc.put(id, rev.countryCode() == null ? "" : rev.countryCode());
                        resolvedCountry.put(id, rev.country() == null ? "" : rev.country());
                        String revCity = rev.city() != null && !rev.city().isBlank()
                                ? rev.city()
                                : (rev.district() != null ? rev.district() : "");
                        resolvedCity.put(id, revCity);
                    }
                }
                server.execute(() -> {
                    if (match != activeMatch || round != activeRound) {
                        finishing = false;
                        return;
                    }
                    completeFinishRound(server, finalTarget, finalGuesses, finalElapsed, finalExpanded, finalLangs, resolvedCc, resolvedCountry, resolvedCity);
                });
            });
            return;
        }
        completeFinishRound(server, finalTarget, finalGuesses, finalElapsed, finalExpanded, finalLangs, resolvedCc, resolvedCountry, resolvedCity);
    }

    private void completeFinishRound(
            MinecraftServer server,
            GpsCoords finalTarget,
            Map<UUID, GpsCoords> finalGuesses,
            Map<UUID, Integer> finalElapsed,
            Map<UUID, Boolean> finalExpanded,
            Map<UUID, String> finalLangs,
            Map<UUID, String> resolvedCc,
            Map<UUID, String> resolvedCountry,
            Map<UUID, String> resolvedCity
    ) {
        finishing = false;
        int cap = SoloMatch.pearlCap(match.config());
        boolean streakMode = match.config().mode().isStreakMode();
        boolean duelMode = isDuel();
        boolean coopMode = isCoop();

        Map<UUID, RoundResult> perPlayer = new LinkedHashMap<>();
        UUID bestCoopId = null;
        RoundResult bestCoopResult = null;

        for (PlayerMatchState ps : participants.values()) {
            RoundResult res = match.evaluateCurrentRound(
                    finalTarget,
                    finalGuesses.get(ps.id),
                    finalElapsed.getOrDefault(ps.id, 1),
                    resolvedCc.getOrDefault(ps.id, ""),
                    resolvedCountry.getOrDefault(ps.id, ""),
                    finalLangs.getOrDefault(ps.id, "en_us"),
                    finalExpanded.getOrDefault(ps.id, false),
                    ps.purchasedShopMask,
                    ps.bullseyeTier,
                    activeWiki,
                    resolvedCity.getOrDefault(ps.id, ""));
            perPlayer.put(ps.id, res);
            if (bestCoopResult == null || isBetterResult(res, bestCoopResult, streakMode)) {
                bestCoopResult = res;
                bestCoopId = ps.id;
            }
        }

        // Advance SoloMatch round counter once using best/primary result
        RoundResult canonical = bestCoopResult != null ? bestCoopResult : perPlayer.values().iterator().next();
        boolean canonicalOk = match.recordResult(canonical);

        UUID bestTeamAId = null;
        UUID bestTeamBId = null;
        if (duelMode) {
            SoloDuelSession.TeamResolution duelRes = duelSession.resolveRound(
                    participants.values(), perPlayer, match.completed(), match.config().duelTeams());
            bestTeamAId = duelRes.bestTeamAId();
            bestTeamBId = duelRes.bestTeamBId();
            if (duelRes.matchWon()) {
                spawnVictoryVfx(server);
            }
        }

        for (PlayerMatchState ps : participants.values()) {
            RoundResult own = perPlayer.get(ps.id);
            RoundResult credited = coopMode ? canonical : own;
            ps.results.add(credited);
            ps.totalPoints += credited.points();
            if (streakMode) {
                boolean ok = credited.countryCorrect();
                if (ok) {
                    ps.streak++;
                    ps.streakBroken = false;
                    int earned = SoloMatch.streakRoundPearlReward(match.config().movementRule()) + (credited.bonusPearl() ? 1 : 0);
                    ps.remainingPearls = Math.min(cap, ps.remainingPearls + earned);
                } else {
                    ps.streakBroken = true;
                }
            } else if (credited.bonusPearl()) {
                ps.remainingPearls = Math.min(cap, ps.remainingPearls + 1);
            }
        }

        // Build sorted standings for reveal map & leaderboard
        List<PlayerStanding> standings = new ArrayList<>(participants.size());
        for (PlayerMatchState ps : participants.values()) {
            RoundResult own = perPlayer.get(ps.id);
            boolean bestPin = (coopMode && ps.id.equals(bestCoopId))
                    || (duelMode && (ps.id.equals(bestTeamAId) || ps.id.equals(bestTeamBId)));
            standings.add(new PlayerStanding(
                    ps.id, ps.name, ps.color,
                    own.hasGuess(), own.guessLat(), own.guessLon(), own.meters(),
                    own.points(), ps.totalPoints, ps.streak,
                    own.countryCorrect(), own.expanded(),
                    bestPin, ps.team, own.bullseyeRadiusMeters()));
        }
        standings.sort(Comparator.comparingInt((PlayerStanding s) -> streakMode ? s.streak() : s.totalPoints()).reversed()
                .thenComparing(Comparator.comparingInt(PlayerStanding::totalPoints).reversed())
                .thenComparing(Comparator.comparingInt(PlayerStanding::roundPoints).reversed()));
        lastStandings = List.copyOf(standings);
        roundStandingsHistory.add(lastStandings);

        boolean matchEnded = duelMode
                ? duelSession.hasWinner()
                : streakMode
                ? (coopMode ? !canonicalOk : participants.values().stream().allMatch(p -> p.streakBroken))
                : match.completed() >= match.config().roundCount();

        if (matchEnded) {
            if (!duelMode) recordWorldHistory(server, streakMode, coopMode);
        } else if (preparation == Preparation.IDLE) {
            queuePreparation();
        }

        if (duelMode && matchEnded) {
            enterSummary(server);
            return;
        }

        phase = Phase.RESULT;
        if (isMultiplayer()) {
            interStage = MpPayloads.STAGE_RESULT_VIEW;
            interStageTicks = duelMode ? MP_DUEL_RESULT_VIEW_TICKS : MP_RESULT_VIEW_TICKS;
        } else {
            interStage = MpPayloads.STAGE_NORMAL;
            interStageTicks = 0;
        }
        broadcastMatchState(server);
        mpLobby.broadcastRoster(server, participants);
    }

    private void recordWorldHistory(MinecraftServer server, boolean streakMode, boolean coopMode) {
        var hist = SoloWorldHistory.get(server.overworld());
        if (coopMode) {
            String teamLabel = participants.values().stream().map(p -> p.name).reduce((a, b) -> a + " + " + b).orElse("Co-op");
            if (teamLabel.length() > 30) teamLabel = teamLabel.substring(0, 29) + "…";
            PlayerMatchState any = participants.values().iterator().next();
            boolean rec = hist.finish(teamLabel, match.results(), match.totalDurationSeconds(),
                    match.config().mode(), match.config().pool(), streakMode ? any.streak : 0,
                    match.completed(), match.config().movementRule(), match.summaries());
            participants.values().forEach(p -> p.newRecord = rec);
        } else {
            PlayerMatchState top = participants.values().stream()
                    .max(Comparator.comparingInt((PlayerMatchState p) -> streakMode ? p.streak : p.totalPoints))
                    .orElse(null);
            if (top != null) {
                boolean rec = hist.finish(top.name, top.results, match.totalDurationSeconds(),
                        match.config().mode(), match.config().pool(), streakMode ? top.streak : 0,
                        match.completed(), match.config().movementRule(), match.summaries());
                top.newRecord = rec;
            }
        }
    }

    private void advanceFromResult(MinecraftServer server) {
        if (hasAnotherRound()) {
            for (ServerPlayer p : onlineParticipants(server)) {
                PlayerMatchState ps = participants.get(p.getUUID());
                if (ps != null) stopInspecting(p, ps);
                if (preparation != Preparation.READY) MatchLobby.enter(p);
            }
            requestAdvance(server);
        } else {
            enterSummary(server);
        }
    }

    private void enterSummary(MinecraftServer server) {
        for (ServerPlayer p : onlineParticipants(server)) {
            PlayerMatchState ps = participants.get(p.getUUID());
            if (ps != null) stopInspecting(p, ps);
            sendAtmosphere(p, false);
            sendShopSyncEmpty(p);
        }
        phase = Phase.SUMMARY;
        interStage = MpPayloads.STAGE_NORMAL;
        interStageTicks = 0;
        summaryAutoReturnTicks = SUMMARY_AUTO_RETURN_TICKS;
        Clock summaryClock = new Clock(30, 30, false);
        for (ServerPlayer p : onlineParticipants(server)) {
            EarthGpsServices.network().sendToPlayerIfSupported(p, summaryClock);
        }
        broadcastMatchState(server);
        mpLobby.broadcastRoster(server, participants);
    }

    private void returnAllToLobby(MinecraftServer server) {
        summaryAutoReturnTicks = 0;
        List<ServerPlayer> list = onlineParticipants(server);
        for (ServerPlayer p : list) {
            PlayerMatchState ps = participants.get(p.getUUID());
            if (ps != null) stopInspecting(p, ps);
            sendAtmosphere(p, false);
            sendShopSyncEmpty(p);
            MatchLobby.enter(p);
        }
        scheduleMatchCleanup(server);
        clearMatch();
        for (ServerPlayer p : list) {
            send(p);
            sendMpSync(p);
        }
        mpLobby.broadcastRoster(server, participants);
    }

    private void abandonFullMatch(MinecraftServer server) {
        if (activeExpandPlayerId != null) ctx.arnisService().cancelActiveForSolo(server);
        List<ServerPlayer> list = onlineParticipants(server);
        for (ServerPlayer p : list) {
            exitPlayerEffects(p);
            SoloRoundGear.restoreInventory(p);
            sendBorder(p, null, false, false);
            sendAtmosphere(p, false);
            sendShopSyncEmpty(p);
            MatchLobby.enter(p);
        }
        resetWorldEnv(server);
        scheduleMatchCleanup(server);
        round++;
        clearMatch();
        for (ServerPlayer p : list) {
            send(p);
            sendMpSync(p);
        }
        mpLobby.broadcastRoster(server, participants);
    }

    private static boolean isBetterResult(RoundResult a, RoundResult b, boolean streakMode) {
        if (streakMode && a.countryCorrect() != b.countryCorrect()) return a.countryCorrect();
        return a.points() > b.points();
    }

    private boolean allOnlineConfirmed(MinecraftServer server) {
        for (ServerPlayer p : onlineParticipants(server)) {
            PlayerMatchState ps = participants.get(p.getUUID());
            if (ps != null && !ps.confirmed) return false;
        }
        return true;
    }

    private boolean allOnlineReady(MinecraftServer server) {
        for (ServerPlayer p : onlineParticipants(server)) {
            PlayerMatchState ps = participants.get(p.getUUID());
            if (ps != null && !ps.readyNext) return false;
        }
        return true;
    }

    private int currentElapsedSeconds() {
        int totalSecs = match == null ? 0 : match.config().roundSeconds();
        if (totalSecs == 0) return Math.max(1, unlimitedTicks / 20);
        return Math.clamp((totalSecs * 20 - ticksLeft) / 20, 1, totalSecs);
    }

    private boolean hasNextRoundAfterCurrent() {
        if (match == null) return false;
        if (match.config().mode() == GameMode.DUELS) return !duelSession.hasWinner();
        if (match.config().mode().isStreakMode()) {
            return participants.values().stream().anyMatch(p -> !p.streakBroken);
        }
        return match.completed() + 1 < match.config().roundCount();
    }

    private boolean hasAnotherRound() {
        if (match == null) return false;
        if (match.config().mode() == GameMode.DUELS) return !duelSession.hasWinner();
        if (match.config().mode().isStreakMode()) {
            return isCoop()
                    ? participants.values().stream().findFirst().map(p -> !p.streakBroken).orElse(false)
                    : participants.values().stream().anyMatch(p -> !p.streakBroken);
        }
        return match.completed() < match.config().roundCount();
    }

    private List<ServerPlayer> onlineParticipants(MinecraftServer server) {
        if (server == null) return List.of();
        List<ServerPlayer> out = new ArrayList<>(participants.size());
        for (UUID id : participants.keySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null && !p.hasDisconnected()) out.add(p);
        }
        return out;
    }

    private ServerPlayer primaryGeneratorPlayer(MinecraftServer server) {
        List<ServerPlayer> online = onlineParticipants(server);
        if (online.isEmpty()) return null;
        for (ServerPlayer p : online) {
            if (ServerMc.isSingleplayerOwner(server, p)) return p;
        }
        return online.getFirst();
    }

    private void returnToStart(ServerPlayer player, PlayerMatchState ps) {
        var level = ServerMc.serverOf(player).overworld();
        SoloSpawnFinder.SpawnSpot found = SoloSpawnFinder.findStreetSpawn(level, arena, spawn.getX(), spawn.getZ());
        BlockPos landing = found != null ? found.pos() : TeleportHandler.findDryLandingPos(level, spawn.getX(), spawn.getZ());
        if (landing == null || !arena.isInsideWorldBlocks(landing.getX(), landing.getZ())) {
            landing = spawn;
            level.setBlockAndUpdate(spawn.below(), Blocks.COBBLESTONE.defaultBlockState());
            level.setBlockAndUpdate(spawn, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(spawn.above(), Blocks.AIR.defaultBlockState());
        }
        ps.pearlsAnchorX = landing.getX() + 0.5;
        ps.pearlsAnchorZ = landing.getZ() + 0.5;
        teleportToLanding(player, landing, activeLandmark != null ? spawnYaw : (found != null ? found.yaw() : spawnYaw));
    }

    private static void teleportToLanding(ServerPlayer player, BlockPos landing, float yaw) {
        ServerMc.teleport(player, ServerMc.serverOf(player).overworld(), landing.getX() + 0.5, landing.getY(), landing.getZ() + 0.5, yaw, 0.0f);
        player.setDeltaMovement(0, 0, 0);
        player.fallDistance = 0;
    }

    private static void teleportToLandingWithVfx(ServerPlayer player, BlockPos landing, float yaw) {
        teleportToLanding(player, landing, yaw);
        ServerLevel level = ServerMc.serverOf(player).overworld();
        double x = landing.getX() + 0.5;
        double y = landing.getY() + 1.0;
        double z = landing.getZ() + 0.5;
        level.sendParticles(player, ParticleTypes.PORTAL, true, false, x, y, z, 42, 0.55, 0.85, 0.55, 0.35);
        level.sendParticles(player, ParticleTypes.REVERSE_PORTAL, true, false, x, y, z, 22, 0.45, 0.65, 0.45, 0.06);
        level.sendParticles(player, ParticleTypes.END_ROD, true, false, x, y + 0.2, z, 8, 0.35, 0.45, 0.35, 0.03);
        ServerMc.playPlayerSound(player, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.55f, 1.15f);
    }

    private void spawnVictoryVfx(MinecraftServer server) {
        ServerLevel level = server.overworld();
        for (ServerPlayer p : onlineParticipants(server)) {
            PlayerMatchState ps = participants.get(p.getUUID());
            if (ps != null && ps.team == duelSession.winningTeam()) {
                level.sendParticles(p, ParticleTypes.TOTEM_OF_UNDYING, true, false, p.getX(), p.getY() + 1.1, p.getZ(), 45, 0.6, 0.8, 0.6, 0.25);
                ServerMc.playPlayerSound(p, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.65f, 1.05f);
            } else {
                ServerMc.playPlayerSound(p, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.55f, 0.85f);
            }
        }
    }

    private static WorldGeoConfig.BlockBounds unionWorldBounds(GeoZone zone) {
        if (zone == null) return null;
        List<WorldGeoConfig.BlockBounds> list = zone.worldBounds();
        if (list.isEmpty()) return null;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (WorldGeoConfig.BlockBounds b : list) {
            minX = Math.min(minX, b.minX());
            maxX = Math.max(maxX, b.maxX());
            minZ = Math.min(minZ, b.minZ());
            maxZ = Math.max(maxZ, b.maxZ());
        }
        return new WorldGeoConfig.BlockBounds(minX, maxX, minZ, maxZ);
    }

    private void clampInsidePlayBounds(ServerPlayer player, PlayerMatchState ps) {
        if (!ps.hasPlayBounds) return;
        double loX = ps.playMinX + 0.35, hiX = ps.playMaxX - 0.35;
        double loZ = ps.playMinZ + 0.35, hiZ = ps.playMaxZ - 0.35;
        if (loX > hiX || loZ > hiZ) return;
        double x = player.getX(), z = player.getZ();
        if (x < ps.playMinX - 0.40 || x > ps.playMaxX + 0.40 || z < ps.playMinZ - 0.40 || z > ps.playMaxZ + 0.40) {
            double cx = Math.clamp(x, loX, hiX), cz = Math.clamp(z, loZ, hiZ);
            ServerMc.teleport(player, ServerMc.serverOf(player).overworld(), cx, player.getY(), cz, player.getYRot(), player.getXRot());
            var vel = player.getDeltaMovement();
            double vx = (x < loX && vel.x < 0) || (x > hiX && vel.x > 0) ? 0.0 : vel.x;
            double vz = (z < loZ && vel.z < 0) || (z > hiZ && vel.z > 0) ? 0.0 : vel.z;
            player.setDeltaMovement(vx, vel.y, vz);
        }
    }

    private void sendBorder(ServerPlayer player, PlayerMatchState ps, boolean active, boolean justExpanded) {
        if (!EarthGpsServices.network().canSendToPlayer(player, ArenaBorder.TYPE)) return;
        if (active && ps != null && ps.hasPlayBounds) {
            double anchorY = spawn != null ? spawn.getY()
                    : (inspectSpawn != null ? inspectSpawn.getY() : player.getY());
            ExpandDir expDir = ps.expandStatus == ExpandStatus.GENERATING ? ps.expandDir : ExpandDir.NONE;
            EarthGpsServices.network().sendToPlayer(player,
                    new ArenaBorder(true, ps.playMinX, ps.playMaxX, ps.playMinZ, ps.playMaxZ, anchorY, expDir, justExpanded));
        } else {
            EarthGpsServices.network().sendToPlayer(player,
                    new ArenaBorder(false, 0.0, 0.0, 0.0, 0.0, 64.0, ExpandDir.NONE, false));
        }
    }

    public void handleShopBuy(ServerPlayer player, ShopItem item) {
        MinecraftServer server = ServerMc.serverOf(player);
        if (player == null || server == null || !MatchLobby.contains(player.level()) || item == null) return;
        if (phase != Phase.EXPLORING || finishing || arena == null || match == null) return;
        if (!match.config().shopEnabled()) return;
        PlayerMatchState ps = participants.get(player.getUUID());
        if (ps == null || ps.confirmed || item.isPurchased(ps.purchasedShopMask)) return;

        boolean streakMode = match.config().mode().isStreakMode();
        boolean usingTokens = streakMode && match.config().movementRule() == MovementRule.NO_MOVE;
        if (streakMode) {
            if (usingTokens) {
                if (ps.freeShopTokens < 1) return;
                ps.freeShopTokens--;
            } else {
                int cost = item.streakPearlCost();
                if (!SoloRoundGear.consumePearls(player, cost)) return;
                ps.remainingPearls = SoloRoundGear.countPearls(player);
            }
        }

        if (isCoop() || isTeamDuel()) {
            int reqTeam = ps.team;
            for (ServerPlayer p : onlineParticipants(server)) {
                PlayerMatchState s = participants.get(p.getUUID());
                if (s == null) continue;
                if (isTeamDuel() && s.team != reqTeam) continue;
                s.purchasedShopMask |= item.bit();
                ServerMc.playPlayerSound(p, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.55f, 1.25f);
                sendShopSync(p, s);
            }
        } else {
            ps.purchasedShopMask |= item.bit();
            ServerMc.playPlayerSound(player, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.55f, 1.25f);
            sendShopSync(player, ps);
        }
    }

    private void sendAtmosphere(ServerPlayer player, boolean active) {
        if (!EarthGpsServices.network().canSendToPlayer(player, AtmosphereSyncPayload.TYPE)) return;
        if (!active || target == null) {
            EarthGpsServices.network().sendToPlayer(player, AtmosphereSyncPayload.EMPTY);
            return;
        }
        ClimateAtmosphere.Profile profile = activeIntel != null ? activeIntel.climateProfile() : ClimateAtmosphere.Profile.NONE;
        EarthGpsServices.network().sendToPlayer(player, new AtmosphereSyncPayload(
                true, ClimateAtmosphere.celestialTiltDegrees(target.lat()), profile.ordinal()));
    }

    private void sendShopSyncEmpty(ServerPlayer player) {
        if (EarthGpsServices.network().canSendToPlayer(player, SoloShopPayloads.Sync.TYPE)) {
            EarthGpsServices.network().sendToPlayer(player, SoloShopPayloads.Sync.EMPTY);
        }
    }

    private void sendShopSync(ServerPlayer player, PlayerMatchState ps) {
        if (!EarthGpsServices.network().canSendToPlayer(player, SoloShopPayloads.Sync.TYPE)) return;
        if (match == null || !match.config().shopEnabled() || ps == null || phase != Phase.EXPLORING) {
            EarthGpsServices.network().sendToPlayer(player, SoloShopPayloads.Sync.EMPTY);
            return;
        }
        SoloShopIntel.RoundIntel intel = activeIntel != null ? activeIntel : SoloShopIntel.RoundIntel.EMPTY;
        int mask = ps.purchasedShopMask;
        boolean expanded = ps.expandStatus == ExpandStatus.DONE;
        int penaltyPct = SoloMatch.totalPenaltyPct(expanded, mask);
        boolean streakMode = match.config().mode().isStreakMode();
        boolean usingTokens = streakMode && match.config().movementRule() == MovementRule.NO_MOVE;
        int currency = streakMode ? (usingTokens ? ps.freeShopTokens : SoloRoundGear.countPearls(player)) : 0;

        boolean hasClimate = ShopItem.CLIMATE.isPurchased(mask);
        boolean hasRoads = ShopItem.ROADS.isPurchased(mask);
        boolean hasTz = ShopItem.TIMEZONE.isPurchased(mask);

        EarthGpsServices.network().sendToPlayer(player, new SoloShopPayloads.Sync(
                true,
                mask,
                penaltyPct,
                currency,
                usingTokens,
                hasClimate ? intel.elevationMeters() : 0,
                hasClimate ? intel.terrainKey() : "",
                hasClimate ? intel.tempC() : Integer.MIN_VALUE,
                hasClimate ? intel.climateProfile().key() : "",
                hasRoads && intel.leftHandTraffic(),
                hasRoads && intel.speedMph(),
                hasRoads ? intel.scriptKey() : "",
                hasRoads ? intel.plateStyleId() : "",
                hasRoads ? intel.sanitizedSigns() : List.of(),
                hasTz ? intel.utcOffsetSeconds() : 0,
                hasTz ? intel.tzCenterLon() : 0.0
        ));
    }

    private void exitPlayerEffects(ServerPlayer player) {
        SoloRoundGear.setMovementLocked(player, false);
        SoloRoundGear.setLowGravity(player, false, false);
        SoloRoundGear.setHiddenCollision(player, false);
        SoloRoundGear.setWaypointHidden(player, false);
        player.getAbilities().flying = false;
        player.getAbilities().mayfly = false;
        player.onUpdateAbilities();
    }

    private void resetWorldEnv(MinecraftServer server) {
        nightLanternActive = false;
        apocController.reset();
        if (server == null) return;
        SoloRoundGear.clearHiddenTeam(server);
        ServerLevel level = server.overworld();
        lanternLight.clear(level);
        SoloRoundEvents.resetWorld(level);
        syncTimeToClients(level);
        MatchLobby.resetWorldBorder(level);
    }

    private static void syncTimeToClients(ServerLevel level) {
        if (level == null || level.getServer() == null) return;
        level.getServer().getPlayerList().broadcastAll(
                level.clockManager().createFullSyncPacket(),
                level.dimension());
    }

    private void scheduleMatchCleanup(MinecraftServer server) {
        if (server == null || matchArenas.isEmpty()) return;
        cleaner.scheduleCleanup(server, ctx.worldConfig(), List.copyOf(matchArenas));
        matchArenas.clear();
    }

    private void broadcastMatchState(MinecraftServer server) {
        for (ServerPlayer p : onlineParticipants(server)) {
            send(p);
            sendMpSync(p);
        }
    }

    private void broadcastMpSync(MinecraftServer server) {
        for (ServerPlayer p : onlineParticipants(server)) {
            sendMpSync(p);
        }
    }

    public void refreshLobbyStates(MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.hasDisconnected() && MatchLobby.contains(p.level())) {
                send(p);
            }
        }
    }

    private void send(ServerPlayer player) {
        if (!EarthGpsServices.network().canSendToPlayer(player, State.TYPE)) return;
        PlayerMatchState ps = participants.get(player.getUUID());
        boolean inMatch = ps != null;
        EarthGpsServices.network().sendToPlayer(player, new State(
                inMatch ? phase : Phase.LOBBY,
                inMatch ? round : 0,
                inMatch ? List.copyOf(ps.results) : List.of(),
                inMatch ? preparation : Preparation.IDLE,
                inMatch && advancing,
                SoloWorldHistory.get(ServerMc.serverOf(player).overworld()).records(),
                inMatch && ps.newRecord,
                inMatch && match != null ? match.config() : MatchConfig.DEFAULT,
                inMatch ? ps.streak : 0,
                inMatch && ps.streakBroken,
                inMatch && activeEvents != null ? activeEvents.activeMask() : 0,
                inMatch && ps.inspecting,
                inMatch ? ps.expandStatus : ExpandStatus.IDLE,
                inMatch ? ps.expandDir : ExpandDir.NONE,
                ctx.hostGenConfig().isAvailable()));
    }

    private void sendMpSync(ServerPlayer player) {
        if (!EarthGpsServices.network().canSendToPlayer(player, MpRoundSync.TYPE)) return;
        PlayerMatchState ps = participants.get(player.getUUID());
        if (ps == null || !isMultiplayer()) {
            EarthGpsServices.network().sendToPlayer(player, MpRoundSync.EMPTY);
            return;
        }
        int lockedCount = (int) participants.values().stream().filter(p -> p.confirmed).count();
        boolean shareTeamInfo = isCoop() || isTeamDuel();
        List<LivePin> livePins = List.of();
        if (phase == Phase.EXPLORING && shareTeamInfo) {
            List<LivePin> pins = new ArrayList<>();
            boolean bullseye = isBullseye();
            for (PlayerMatchState other : participants.values()) {
                if (other.id.equals(ps.id) || other.guess == null) continue;
                if (isTeamDuel() && other.team != ps.team) continue;
                double radiusMeters = bullseye && match != null
                        ? BullseyeRules.radiusMeters(match.config().pool(), other.bullseyeTier) : 0.0;
                int bState = bullseye ? other.bullseyeState : 0;
                pins.add(new LivePin(other.id, other.name, other.color, other.guess.lat(), other.guess.lon(),
                        other.confirmed, radiusMeters, bState));
            }
            livePins = List.copyOf(pins);
        }
        long now = System.currentTimeMillis();
        List<MapPing> pings = (phase == Phase.EXPLORING && shareTeamInfo)
                ? mapPings.stream()
                        .filter(p -> now - p.createdAtMs() <= 5000L)
                        .filter(p -> {
                            if (!isTeamDuel()) return true;
                            PlayerMatchState sender = participants.get(p.senderId());
                            return sender != null && sender.team == ps.team;
                        }).toList()
                : List.of();
        int stageSecs = (phase == Phase.RESULT && interStageTicks > 0) ? (int) Math.ceil(interStageTicks / 20.0) : 0;
        int nextRoundNum = match == null ? 1 : (match.completed() + 1);

        DuelState duelState = DuelState.INACTIVE;
        if (isDuel()) {
            boolean useNextMult = phase == Phase.EXPLORING
                    || interStage == MpPayloads.STAGE_COUNTDOWN
                    || interStage == MpPayloads.STAGE_WAITING_GEN;
            MinecraftServer server = ServerMc.serverOf(player);
            duelState = duelSession.toState(
                    ps.team, useNextMult, nextRoundNum, match.config().duelTeams(),
                    teamAllOnlineConfirmed(server, 1),
                    teamAllOnlineConfirmed(server, 2));
        }

        EarthGpsServices.network().sendToPlayer(player, new MpRoundSync(
                true,
                isCoop(),
                shouldHideOpponents(),
                ps.confirmed,
                pressureActive,
                lockedCount,
                participants.size(),
                phase == Phase.RESULT ? interStage : MpPayloads.STAGE_NORMAL,
                stageSecs,
                nextRoundNum,
                lastPartyLeaderId,
                livePins,
                pings,
                (phase == Phase.RESULT || phase == Phase.SUMMARY) ? lastStandings : List.of(),
                phase == Phase.SUMMARY ? List.copyOf(roundStandingsHistory) : List.of(),
                duelState));
    }
}
