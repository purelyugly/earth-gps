package com.earthgps;

import com.earthgps.config.ExternalServiceConfig;

import com.earthgps.arnis.AnvilChunkImporter;
import com.earthgps.arnis.AreaPreviewService;
import com.earthgps.arnis.ArnisGenerationService;
import com.earthgps.arnis.StagedEntitiesAndMapsImporter;
import com.earthgps.arnis.ClientArnisWorker;
import com.earthgps.arnis.HostGenConfig;
import com.earthgps.bookmark.BookmarkManager;
import com.earthgps.command.ArnisCommands;
import com.earthgps.command.BookmarkCommands;
import com.earthgps.command.ChatFormatter;
import com.earthgps.command.CommandGuard;
import com.earthgps.command.GpsCommand;
import com.earthgps.command.GpsNavCommands;
import com.earthgps.command.TeleportHandler;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.geo.RandomLocationService;
import com.earthgps.http.GeoCacheManager;
import com.earthgps.http.GeoHttpClient;
import com.earthgps.http.NominatimGeocoder;
import com.earthgps.http.OverpassService;
import com.earthgps.http.WikipediaService;
import com.earthgps.i18n.ModMessages;
import com.earthgps.menu.GpsHubService;
import com.earthgps.menu.InspectService;
import com.earthgps.nav.RealWorldSyncService;
import com.earthgps.nav.RoutingService;
import com.earthgps.nav.StreetHudService;
import com.earthgps.game.EarthWorldMode;
import com.earthgps.game.EarthWorldModeData;
import com.earthgps.game.LobbyGlobe;
import com.earthgps.game.MatchLobby;
import com.earthgps.net.WorldModePayloads;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.solo.SoloRound;
import com.earthgps.util.ServerMc;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;

import java.nio.file.Path;

public final class EarthGpsContext implements AutoCloseable {
    private final SoloRound soloRound;

    public SoloRound soloRound() { return soloRound; }
    private final ModMessages messages;
    private final ChatFormatter chatFormatter;
    private final GeoHttpClient httpClient;
    private final GeoCacheManager cacheManager;
    private final WorldGeoConfig worldConfig;
    private final BookmarkManager bookmarks;
    private final RandomLocationService randomLocations;
    private final NominatimGeocoder geocoder;
    private final OverpassService overpassService;
    private final WikipediaService wikipediaService;
    private final RoutingService routingService;
    private final StreetHudService streetHudService;
    private final RealWorldSyncService realWorldSync;
    private final CommandGuard commandGuard;
    private final HostGenConfig hostGenConfig;
    private final ClientArnisWorker clientWorker;
    private final AnvilChunkImporter chunkImporter;
    private final ArnisGenerationService arnisService;
    private final AreaPreviewService areaPreviews;
    private final GpsHubService hubService;
    private final InspectService inspectService;
    private final TeleportHandler teleportHandler;
    private final BookmarkCommands bookmarkCommands;
    private final ArnisCommands arnisCommands;
    private final GpsNavCommands navCommands;
    private final GpsCommand gpsCommand;

    public EarthGpsContext(Path configDir) {
        this.messages = new ModMessages();
        this.chatFormatter = new ChatFormatter(messages);
        this.httpClient = new GeoHttpClient(new ExternalServiceConfig(configDir));
        this.cacheManager = new GeoCacheManager(configDir, httpClient.cacheScheduler());
        this.worldConfig = new WorldGeoConfig();
        this.bookmarks = new BookmarkManager();
        this.randomLocations = new RandomLocationService();
        this.geocoder = new NominatimGeocoder(httpClient, cacheManager);
        this.overpassService = new OverpassService(httpClient, cacheManager, geocoder);
        this.wikipediaService = new WikipediaService(httpClient, cacheManager);
        this.routingService = new RoutingService(httpClient, worldConfig, messages);
        this.streetHudService = new StreetHudService(httpClient, worldConfig, geocoder, messages);
        this.realWorldSync = new RealWorldSyncService(httpClient, worldConfig, geocoder, messages);
        this.commandGuard = new CommandGuard(this);
        this.hostGenConfig = new HostGenConfig(configDir);
        this.clientWorker = new ClientArnisWorker(hostGenConfig);
        this.chunkImporter = new AnvilChunkImporter();
        this.arnisService = new ArnisGenerationService(this, hostGenConfig, chunkImporter);
        this.areaPreviews = new AreaPreviewService(this);
        this.hubService = new GpsHubService(this);
        this.inspectService = new InspectService(this);
        this.routingService.setSyncListener(hubService::syncHud);
        this.streetHudService.setSyncListener(p -> hubService.syncHud(p, false));
        this.realWorldSync.setOnStateChanged(hubService::broadcastState);
        this.teleportHandler = new TeleportHandler(this);
        this.bookmarkCommands = new BookmarkCommands(this);
        this.arnisCommands = new ArnisCommands(this);
        this.navCommands = new GpsNavCommands(this);
        this.gpsCommand = new GpsCommand(this);
        this.soloRound = new SoloRound(this);
    }

    public ModMessages messages() { return messages; }
    public ChatFormatter chatFormatter() { return chatFormatter; }
    public GeoHttpClient httpClient() { return httpClient; }
    public GeoCacheManager cacheManager() { return cacheManager; }
    public WorldGeoConfig worldConfig() { return worldConfig; }
    public BookmarkManager bookmarks() { return bookmarks; }
    public RandomLocationService randomLocations() { return randomLocations; }
    public NominatimGeocoder geocoder() { return geocoder; }
    public OverpassService overpassService() { return overpassService; }
    public WikipediaService wikipediaService() { return wikipediaService; }
    public RoutingService routingService() { return routingService; }
    public StreetHudService streetHudService() { return streetHudService; }
    public RealWorldSyncService realWorldSync() { return realWorldSync; }
    public CommandGuard commandGuard() { return commandGuard; }
    public HostGenConfig hostGenConfig() { return hostGenConfig; }
    public ClientArnisWorker clientWorker() { return clientWorker; }
    public ArnisGenerationService arnisService() { return arnisService; }
    public AreaPreviewService areaPreviews() { return areaPreviews; }
    public GpsHubService hubService() { return hubService; }
    public InspectService inspectService() { return inspectService; }
    public TeleportHandler teleportHandler() { return teleportHandler; }
    public BookmarkCommands bookmarkCommands() { return bookmarkCommands; }
    public ArnisCommands arnisCommands() { return arnisCommands; }
    public GpsNavCommands navCommands() { return navCommands; }
    public GpsCommand gpsCommand() { return gpsCommand; }

    public void onServerStarted(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        worldConfig.reload(server);
        if (MatchLobby.isEarthWorld(overworld)) {
            com.earthgps.compat.DistantHorizonsBridge.onOverworldStarted(overworld);
            EarthWorldModeData data = EarthWorldModeData.get(overworld);
            if (!data.defaultsApplied()) {
                MatchLobby.applyDefaultSafetyRules(overworld);
                data.markDefaultsApplied();
            }
            if (data.mode() == EarthWorldMode.UNDECIDED && worldConfig.getWorldInfo(server) != null) {
                data.setMode(EarthWorldMode.EXPLORE);
            }
            switch (data.mode()) {
                case GAME -> {
                    soloRound.onServerStarted(server);
                    MatchLobby.prepare(overworld);
                }
                case UNDECIDED -> {
                    soloRound.reset();
                    MatchLobby.prepareExploreLobby(overworld);
                }
                case EXPLORE -> {
                    soloRound.reset();
                    if (!MatchLobby.hasLobbyPlatform(overworld)) {
                        MatchLobby.prepareExploreLobby(overworld);
                    }
                    realWorldSync.onServerStarted(server);
                }
            }
        } else {
            soloRound.onServerStarted(server);
            realWorldSync.onServerStarted(server);
        }
    }

    public void onServerStopping() {
        LobbyGlobe.clear(null);
        StagedEntitiesAndMapsImporter.clearSessionMapCache();
        areaPreviews.clear();
        arnisService.onServerStopping();
        routingService.clearAll();
        streetHudService.clearAll();
        realWorldSync.clearState();
        worldConfig.resetCache();
        bookmarks.clearCache();
        cacheManager.save();
    }

    public void onPlayerLogin(ServerPlayer player) {
        MinecraftServer server = ServerMc.serverOf(player);
        if (server == null) return;
        ServerLevel overworld = server.overworld();
        EarthWorldMode mode = MatchLobby.isEarthWorld(overworld)
                ? EarthWorldModeData.get(overworld).mode()
                : EarthWorldMode.EXPLORE;
        EarthGpsServices.network().sendToPlayerIfSupported(player,
                new WorldModePayloads.Sync(mode, ServerMc.hasOp(player), mode == EarthWorldMode.UNDECIDED));

        if (mode == EarthWorldMode.GAME) {
            soloRound.login(player);
            arnisService.onPlayerLogin(player);
            return;
        }
        if (mode == EarthWorldMode.UNDECIDED) {
            if (!MatchLobby.hasLobbyPlatform(overworld)) {
                MatchLobby.prepareExploreLobby(overworld);
            }
            player.setGameMode(GameType.ADVENTURE);
            MatchLobby.returnToSpawn(player);
            arnisService.onPlayerLogin(player);
            return;
        }
        if (MatchLobby.isExploreWorld(overworld) && !player.isCreative() && !player.isSpectator()) {
            player.setGameMode(GameType.CREATIVE);
        }
        ensureExploreLobby(player);
        arnisService.onPlayerLogin(player);
        hubService.syncHud(player, true);
    }

    private void ensureExploreLobby(ServerPlayer player) {
        MinecraftServer server = ServerMc.serverOf(player);
        if (player == null || server == null || player.level().dimension() != Level.OVERWORLD) return;
        if (worldConfig.getWorldInfo(server) != null) return;
        ServerLevel overworld = server.overworld();
        if (!MatchLobby.isExploreWorld(overworld)) return;

        if (!MatchLobby.hasLobbyPlatform(overworld)) {
            MatchLobby.prepareExploreLobby(overworld);
        }
        MatchLobby.returnToSpawn(player);
    }

    public void handleWorldModeSelect(ServerPlayer player, EarthWorldMode chosen) {
        if (player == null || player.hasDisconnected() || !ServerMc.hasOp(player)) return;
        if (chosen != EarthWorldMode.EXPLORE && chosen != EarthWorldMode.GAME) return;
        MinecraftServer server = ServerMc.serverOf(player);
        if (server == null) return;
        ServerLevel overworld = server.overworld();
        if (!MatchLobby.isEarthWorld(overworld)) return;
        EarthWorldModeData data = EarthWorldModeData.get(overworld);
        if (data.mode() != EarthWorldMode.UNDECIDED) return;

        data.setMode(chosen);
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            EarthGpsServices.network().sendToPlayerIfSupported(online,
                    new WorldModePayloads.Sync(chosen, ServerMc.hasOp(online), false));
            server.getCommands().sendCommands(online);
        }

        if (chosen == EarthWorldMode.GAME) {
            MatchLobby.prepare(overworld);
            soloRound.onServerStarted(server);
            for (ServerPlayer online : server.getPlayerList().getPlayers()) {
                soloRound.login(online);
            }
        } else {
            realWorldSync.onServerStarted(server);
            LobbyGlobe.tick(overworld, LobbyGlobe.Mode.EXPLORE);
            for (ServerPlayer online : server.getPlayerList().getPlayers()) {
                if (!online.isCreative() && !online.isSpectator()) {
                    online.setGameMode(GameType.CREATIVE);
                }
                hubService.syncHud(online, true);
            }
            hubService.openMenu(player);
        }
    }

    public void onPlayerLogout(ServerPlayer player) {
        soloRound.leave(player);
        areaPreviews.remove(player.getUUID());
        arnisService.onPlayerLogout(player);
        routingService.onPlayerLogout(player);
        streetHudService.onPlayerLogout(player.getUUID());
    }

    public void onServerTick(MinecraftServer server) {
        arnisService.onServerTick(server);
        ServerLevel overworld = server.overworld();
        if (MatchLobby.contains(overworld)) {
            soloRound.tick(server);
            return;
        }
        if (MatchLobby.isUndecided(overworld)) {
            LobbyGlobe.tick(overworld, LobbyGlobe.Mode.UNDECIDED);
            keepPlayersOnLobbyPlatform(server, overworld, false);
            return;
        }
        if (MatchLobby.isExploreWorld(overworld)) {
            LobbyGlobe.tick(overworld, LobbyGlobe.Mode.EXPLORE);
            keepPlayersOnLobbyPlatform(server, overworld, true);
        }
        routingService.onServerTick(server);
        streetHudService.onServerTick(server);
        realWorldSync.onServerTick(server);
    }

    private static void keepPlayersOnLobbyPlatform(MinecraftServer server, ServerLevel overworld, boolean lobbyRadiusOnly) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level() != overworld || player.getY() >= 52) continue;
            if (!lobbyRadiusOnly || Math.hypot(player.getX(), player.getZ()) <= 40.0) {
                MatchLobby.returnToSpawn(player);
            }
        }
    }

    @Override
    public void close() {
        clientWorker.close();
        arnisService.close();
        cacheManager.save();
        httpClient.close();
    }
}
