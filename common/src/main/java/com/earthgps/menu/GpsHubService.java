package com.earthgps.menu;

import com.earthgps.EarthGpsContext;
import com.earthgps.arnis.ArnisGenSettings;
import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.game.MatchLobby;
import com.earthgps.geo.ClimateAtmosphere;
import com.earthgps.geo.CoordinateParser;
import com.earthgps.geo.DistanceCalculator;
import com.earthgps.geo.MercatorProjection;
import com.earthgps.geo.OfflineCountryLocator;
import com.earthgps.http.GeoCacheManager;
import com.earthgps.http.GeoHttpClient;
import com.earthgps.http.NominatimGeocoder;
import com.earthgps.http.OverpassService;
import com.earthgps.i18n.ModMessages;
import com.earthgps.net.AtmosphereSyncPayload;
import com.earthgps.net.HubActionPayload;
import com.earthgps.net.HubStatePayload;
import com.earthgps.net.HudSyncPayload;
import com.earthgps.net.SearchResultsPayload;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import com.earthgps.nav.RoutePath;
import com.earthgps.nav.RoutingService;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.util.ServerMc;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class GpsHubService {
    public static final int TAB_REMEMBERED = -1;
    public static final int TAB_NAVIGATE = 0;
    public static final int TAB_NEARBY = 1;
    public static final int TAB_BOOKMARKS = 2;
    public static final int TAB_GENERATE = 3;
    public static final int TAB_WORLD = 4;

    private final EarthGpsContext ctx;
    private final Map<String, String> resolvedZoneCities = new ConcurrentHashMap<>();
    private final Set<String> resolvingZoneCities = ConcurrentHashMap.newKeySet();

    public GpsHubService(EarthGpsContext ctx) {
        this.ctx = ctx;
    }

    public void openMenu(ServerPlayer player) {
        openMenu(player, TAB_REMEMBERED);
    }

    public void openMenu(ServerPlayer player, int initialTab) {
        MinecraftServer server = ServerMc.serverOf(player);
        if (server != null && (MatchLobby.contains(server.overworld()) || MatchLobby.isUndecided(server.overworld()))) return;
        if (supportsNativeHub(player)) {
            sendState(player, true, initialTab);
        }
    }

    public boolean supportsNativeHub(ServerPlayer player) {
        return EarthGpsServices.network().canSendToPlayer(player, HubStatePayload.TYPE);
    }

    public boolean openHubAndSearchAddress(ServerPlayer player, String rawQuery) {
        MinecraftServer server = ServerMc.serverOf(player);
        if (server != null && (MatchLobby.contains(server.overworld()) || MatchLobby.isUndecided(server.overworld()))) return false;
        if (!supportsNativeHub(player)
                || !EarthGpsServices.network().canSendToPlayer(player, SearchResultsPayload.TYPE)) {
            return false;
        }
        String query = rawQuery != null ? rawQuery.trim() : "";
        sendState(player, true, TAB_NAVIGATE);
        if (!query.isEmpty()) {
            EarthGpsServices.network().sendToPlayer(player, new SearchResultsPayload(
                    SearchResultsPayload.Kind.ADDRESS, query, List.of(), "", true));
            handleSearchAddress(player, query);
        }
        return true;
    }

    public void handleAction(ServerPlayer player, HubActionPayload payload) {
        if (player.hasDisconnected() || !player.isAlive()) return;
        MinecraftServer server = ServerMc.serverOf(player);
        if (server != null && MatchLobby.contains(server.overworld())) {
            if (payload.action() == HubActionPayload.Action.REFRESH_HUB) {
                ctx.soloRound().refreshLobbyStates(server);
            }
            return;
        }
        if (server != null && MatchLobby.isUndecided(server.overworld())) {
            return;
        }
        CommandSourceStack source = player.createCommandSourceStack();
        ModMessages msg = ctx.messages();
        String lang = msg.langOf(player);

        switch (payload.action()) {
            case OPEN_HUB -> openMenu(player, TAB_REMEMBERED);
            case REFRESH_HUB -> sendState(player, false, -1);
            case SEARCH_ADDRESS -> handleSearchAddress(player, payload.text());
            case SEARCH_NEARBY -> handleSearchNearby(player, payload.text(), payload.intArg());
            case ROUTE_COORDS -> {
                if (Double.isFinite(payload.lat()) && Double.isFinite(payload.lon())) {
                    ctx.navCommands().handleRouteCoords(source, payload.lat(), payload.lon(), payload.text());
                }
            }
            case TELEPORT_COORDS -> {
                if (!requireOp(player, lang)) return;
                if (Double.isFinite(payload.lat()) && Double.isFinite(payload.lon())) {
                    ctx.teleportHandler().handleCoordsTeleport(source, payload.lat(), payload.lon(), payload.text());
                }
            }
            case TPGEN_COORDS -> {
                if (!requireOp(player, lang)) return;
                if (Double.isFinite(payload.lat()) && Double.isFinite(payload.lon())) {
                    int span = payload.intArg() > 0 ? Math.clamp(payload.intArg(), 1, 9) : 1;
                    ctx.arnisCommands().handleTpGen(source, payload.lat(), payload.lon(), payload.text(), span);
                }
            }
            case SHOW_POS -> ctx.teleportHandler().handlePos(source);
            case RANDOM_LOCATION -> ctx.teleportHandler().handleRandomLocation(source);
            case CLEAR_ROUTE -> {
                boolean cleared = ctx.routingService().clearRoute(player);
                ServerNotifier.notifyOrChatPlayer(player, cleared ? Kind.INFO : Kind.WARNING, "route",
                        msg.text(lang,
                                cleared ? "earthgps.command.route.cleared" : "earthgps.command.route.none_active",
                                cleared ? ChatFormatting.GREEN : ChatFormatting.RED));
                sendState(player, false, -1);
            }
            case BOOKMARK_ADD -> {
                ctx.bookmarkCommands().handleAdd(source, payload.text());
                sendState(player, false, -1);
            }
            case BOOKMARK_ADD_AT -> {
                if (Double.isFinite(payload.lat()) && Double.isFinite(payload.lon())) {
                    ctx.bookmarkCommands().handleAddAt(source, payload.text(), payload.lat(), payload.lon());
                }
            }
            case BOOKMARK_REMOVE -> {
                ctx.bookmarkCommands().handleRemove(source, payload.text());
                sendState(player, false, -1);
            }
            case OPEN_EXPAND -> {
                if (!requireOp(player, lang)) return;
                ctx.arnisCommands().handleExpandMenuPrompt(source);
            }
            case OPEN_REGEN -> {
                if (!requireOp(player, lang)) return;
                ctx.arnisCommands().handleRegenMenuPrompt(source);
            }
            case ARNIS_CANCEL -> {
                if (!requireOp(player, lang)) return;
                ctx.arnisCommands().handleExpandCancel(source);
                sendState(player, false, -1);
            }
            case TOGGLE_HUD -> {
                ctx.streetHudService().toggleAutoHud(player.getUUID());
                syncHud(player, false);
                sendState(player, false, -1);
            }
            case TOGGLE_TRAIL -> {
                ctx.routingService().toggleLine(player.getUUID());
                syncHud(player, false);
                sendState(player, false, -1);
            }
            case UPDATE_GEN_SETTINGS -> {
                if (!requireOp(player, lang)) return;
                ArnisGenSettings updated = ArnisGenSettings.fromMask(payload.intArg());
                ArnisGenSettings.save(server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize(), updated);
                sendState(player, false, -1);
            }
            case BOOTSTRAP_WORLD -> {
                if (!requireOp(player, lang)) return;
                if (server.overworld().getMinY() > -2000) return;
                if (Double.isFinite(payload.lat()) && Double.isFinite(payload.lon())) {
                    int span = Math.clamp(payload.intArg(), 1, 9);
                    ctx.arnisService().generateAndTeleport(source, payload.lat(), payload.lon(), payload.text(), span);
                }
            }
            case WORLD_SET_TIME, WORLD_TOGGLE_TIME_LOCK, WORLD_TOGGLE_REAL_TIME,
                 WORLD_SET_WEATHER, WORLD_TOGGLE_WEATHER_LOCK, WORLD_TOGGLE_REAL_WEATHER,
                 WORLD_TOGGLE_MOB_SPAWN, WORLD_CLEAR_MOBS, WORLD_CYCLE_DIFFICULTY, WORLD_TOGGLE_FIRE_PROTECT,
                 WORLD_SET_FLY_SPEED, WORLD_TOGGLE_NIGHT_VISION -> {
                if (!requireOp(player, lang)) return;
                WorldControlsHandler.Outcome outcome =
                        WorldControlsHandler.handleAction(player, payload, ctx.realWorldSync(), msg, lang);
                if (outcome == WorldControlsHandler.Outcome.GLOBAL) {
                    broadcastState(server);
                } else if (outcome == WorldControlsHandler.Outcome.PERSONAL) {
                    sendState(player, false, -1);
                }
            }
        }
    }

    private void handleSearchAddress(ServerPlayer player, String rawQuery) {
        String query = rawQuery != null ? rawQuery.trim() : "";
        String lang = ctx.messages().langOf(player);
        if (query.isEmpty()) return;

        if (player.level().dimension() != Level.OVERWORLD) {
            sendSearchError(player, SearchResultsPayload.Kind.ADDRESS, query,
                    ctx.messages().raw(lang, "earthgps.command.no_config"));
            return;
        }
        MinecraftServer server = ServerMc.serverOf(player);
        WorldGeoConfig.WorldInfo info = ctx.worldConfig().getWorldInfo(server);

        double[] coords = CoordinateParser.parseLatLon(query);
        if (coords != null) {
            boolean inside = info != null && isInsideWorld(info, coords[0], coords[1]);
            double dist = -1.0;
            if (info != null) {
                MercatorProjection.GpsCoords here = info.toGpsAtWorld(player.getX(), player.getZ());
                dist = DistanceCalculator.calculateHaversine(here.lat(), here.lon(), coords[0], coords[1]);
            }
            String label = String.format(Locale.US, "%.5f, %.5f", coords[0], coords[1]);
            String sub = info == null ? "" : ctx.messages().raw(lang,
                    inside ? "earthgps.hub.search.in_world" : "earthgps.hub.search.outside_world");
            var entry = new SearchResultsPayload.Entry(label, sub, coords[0], coords[1], dist, "", inside);
            EarthGpsServices.network().sendToPlayer(player, new SearchResultsPayload(
                    SearchResultsPayload.Kind.ADDRESS, query, List.of(entry), "", false));
            return;
        }

        String viewbox = info != null ? info.getViewBoxParamForBlock(player.getX(), player.getZ()) : null;
        ctx.httpClient().runAsync(() -> {
            try {
                List<NominatimGeocoder.GeoResult> results = ctx.geocoder().geocode(query, viewbox, lang);
                server.execute(() -> {
                    if (player.hasDisconnected()) return;
                    if (results.isEmpty()) {
                        sendSearchError(player, SearchResultsPayload.Kind.ADDRESS, query,
                                ctx.messages().raw(lang, "earthgps.hub.search.none"));
                        return;
                    }
                    EarthGpsServices.network().sendToPlayer(player, new SearchResultsPayload(
                            SearchResultsPayload.Kind.ADDRESS, query, toAddressEntries(player, info, results), "", false));
                });
            } catch (Exception e) {
                String err = GeoHttpClient.safeErrorMessage(e);
                server.execute(() -> {
                    if (!player.hasDisconnected()) {
                        sendSearchError(player, SearchResultsPayload.Kind.ADDRESS, query, err);
                    }
                });
            }
        });
    }

    private void handleSearchNearby(ServerPlayer player, String rawQuery, int radius) {
        String query = rawQuery != null ? rawQuery.trim() : "";
        String lang = ctx.messages().langOf(player);
        if (query.isEmpty()) return;

        MinecraftServer server = ServerMc.serverOf(player);
        WorldGeoConfig.WorldInfo info = ctx.worldConfig().getWorldInfo(server);
        if (info == null || player.level().dimension() != Level.OVERWORLD) {
            sendSearchError(player, SearchResultsPayload.Kind.NEARBY, query,
                    ctx.messages().raw(lang, "earthgps.command.no_config"));
            return;
        }

        int effectiveRadius = Math.clamp(radius > 0 ? radius : 1000, OverpassService.MIN_RADIUS, OverpassService.MAX_RADIUS);
        MercatorProjection.GpsCoords here = info.toGpsAtWorld(player.getX(), player.getZ());

        ctx.httpClient().runAsync(() -> {
            try {
                List<OverpassService.NearbyPOI> pois = ctx.overpassService().findNearby(
                        here.lat(), here.lon(), query, effectiveRadius, 12, lang);
                server.execute(() -> {
                    if (player.hasDisconnected()) return;
                    if (pois.isEmpty()) {
                        sendSearchError(player, SearchResultsPayload.Kind.NEARBY, query,
                                ctx.messages().raw(lang, "earthgps.hub.search.none"));
                        return;
                    }
                    List<SearchResultsPayload.Entry> entries = new ArrayList<>(pois.size());
                    for (OverpassService.NearbyPOI poi : pois) {
                        boolean inside = isInsideWorld(info, poi.lat(), poi.lon());
                        entries.add(new SearchResultsPayload.Entry(
                                poi.name(), "", poi.lat(), poi.lon(),
                                poi.distanceMeters(), poi.compassKey(), inside));
                    }
                    EarthGpsServices.network().sendToPlayer(player, new SearchResultsPayload(
                            SearchResultsPayload.Kind.NEARBY, query, entries, "", false));
                });
            } catch (Exception e) {
                String err = GeoHttpClient.safeErrorMessage(e);
                server.execute(() -> {
                    if (!player.hasDisconnected()) {
                        sendSearchError(player, SearchResultsPayload.Kind.NEARBY, query, err);
                    }
                });
            }
        });
    }

    private List<SearchResultsPayload.Entry> toAddressEntries(
            ServerPlayer player,
            WorldGeoConfig.WorldInfo info,
            List<NominatimGeocoder.GeoResult> results
    ) {
        MercatorProjection.GpsCoords here = info != null ? info.toGpsAtWorld(player.getX(), player.getZ()) : null;
        List<SearchResultsPayload.Entry> list = new ArrayList<>(results.size());
        for (NominatimGeocoder.GeoResult r : results) {
            String title = (r.name() != null && !r.name().isBlank())
                    ? r.name() : r.displayName().split(",")[0].trim();
            String sub = r.displayName() != null ? r.displayName() : "";
            boolean inside = info != null && isInsideWorld(info, r.lat(), r.lon());
            double dist = here != null ? DistanceCalculator.calculateHaversine(here.lat(), here.lon(), r.lat(), r.lon()) : -1.0;
            list.add(new SearchResultsPayload.Entry(title, sub, r.lat(), r.lon(), dist, "", inside));
        }
        return list;
    }

    private static boolean isInsideWorld(WorldGeoConfig.WorldInfo info, double lat, double lon) {
        GeoZone zone = info.zoneForGps(lat, lon);
        if (zone == null) return false;
        MercatorProjection.BlockPos2D pos = zone.toWorldBlock(lat, lon);
        return zone.isInsideWorldBlocks(pos.x(), pos.z());
    }

    private void sendSearchError(ServerPlayer player, SearchResultsPayload.Kind kind, String query, String error) {
        EarthGpsServices.network().sendToPlayerIfSupported(player, new SearchResultsPayload(kind, query, List.of(), error, false));
    }

    public void broadcastState(MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            if (!online.hasDisconnected()) {
                sendState(online, false, -1);
            }
        }
    }

    private void sendState(ServerPlayer player, boolean openScreen, int initialTab) {
        if (!supportsNativeHub(player)) return;
        MinecraftServer server = ServerMc.serverOf(player);
        WorldGeoConfig.WorldInfo info = ctx.worldConfig().getWorldInfo(server);
        boolean hasWorld = info != null;
        double lat = 0.0;
        double lon = 0.0;
        String zoneName = "";
        String currentAddr = "";

        if (info != null) {
            GeoZone zone = info.zoneForBlock(player.getX(), player.getZ());
            MercatorProjection.GpsCoords gps = zone.toGps(player.getX(), player.getZ());
            lat = gps.lat();
            lon = gps.lon();
            zoneName = zone.name();
            GeoCacheManager.CacheLookup<NominatimGeocoder.ReverseResult> cached =
                    ctx.geocoder().getCachedReverse(lat, lon, ctx.messages().langOf(player));
            if (cached.hit() && cached.value() != null) {
                currentAddr = cached.value().shortLabel();
            }
        }

        String activeDest = ctx.routingService().activeRouteDestination(player.getUUID());
        List<HubStatePayload.BookmarkEntry> bookmarks = ctx.bookmarks().list(server, player.getUUID()).stream()
                .map(b -> new HubStatePayload.BookmarkEntry(b.name(), b.address(), b.x(), b.z(), b.lat(), b.lon()))
                .toList();

        ArnisGenSettings genSettings = ArnisGenSettings.load(
                server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize());
        boolean supportsBootstrap = server.overworld().getMinY() <= -2000;

        String lang = ctx.messages().langOf(player);
        GeoZone currentZone = info != null ? info.zoneForBlock(player.getX(), player.getZ()) : null;
        List<HubStatePayload.ZoneEntry> zoneEntries = info != null
                ? buildZoneEntries(player, info, currentZone, lang)
                : List.of();

        EarthGpsServices.network().sendToPlayer(player, new HubStatePayload(
                openScreen,
                initialTab,
                ServerMc.hasOp(player),
                hasWorld,
                supportsBootstrap,
                lat,
                lon,
                zoneName,
                currentAddr,
                activeDest != null ? activeDest : "",
                ctx.streetHudService().isAutoHudEnabled(player.getUUID()),
                ctx.routingService().isLineEnabled(player.getUUID()),
                ctx.arnisService().hasAnyWorkerAvailable(),
                ctx.arnisService().isBusy(),
                ctx.arnisService().availableWorkerCount(server),
                ctx.arnisService().queuedSnapshot().size(),
                genSettings,
                WorldControlsHandler.captureState(player, ctx.realWorldSync(), lang),
                bookmarks,
                zoneEntries
        ));
    }

    private List<HubStatePayload.ZoneEntry> buildZoneEntries(
            ServerPlayer player, WorldGeoConfig.WorldInfo info, GeoZone currentZone, String lang
    ) {
        int tileSize = Math.max(128, ctx.hostGenConfig().defaultTileSize());
        NominatimGeocoder.ReverseResult playerAddr = ctx.streetHudService().lastAddress(player.getUUID());
        List<HubStatePayload.ZoneEntry> result = new ArrayList<>(info.zones().size());
        for (GeoZone z : info.zones()) {
            double centerLat = z.originLat();
            double centerLon = z.originLon();
            int segments = 0;

            List<WorldGeoConfig.BlockBounds> bounds = z.localBounds();
            if (!bounds.isEmpty()) {
                int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
                int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
                int ox = z.gridOriginX(tileSize);
                int oz = z.gridOriginZ(tileSize);
                Set<Long> tiles = new HashSet<>();
                for (WorldGeoConfig.BlockBounds b : bounds) {
                    minX = Math.min(minX, b.minX());
                    maxX = Math.max(maxX, b.maxX());
                    minZ = Math.min(minZ, b.minZ());
                    maxZ = Math.max(maxZ, b.maxZ());
                    int minTx = Math.floorDiv(b.minX() - ox, tileSize);
                    int maxTx = Math.floorDiv(b.maxX() - ox, tileSize);
                    int minTz = Math.floorDiv(b.minZ() - oz, tileSize);
                    int maxTz = Math.floorDiv(b.maxZ() - oz, tileSize);
                    for (int tx = minTx; tx <= maxTx; tx++) {
                        for (int tz = minTz; tz <= maxTz; tz++) {
                            tiles.add(((long) tx << 32) | (tz & 0xFFFFFFFFL));
                        }
                    }
                }
                segments = Math.max(tiles.size(), bounds.size());

                int cx = (int) (((long) minX + maxX) / 2L);
                int cz = (int) (((long) minZ + maxZ) / 2L);
                if (!z.isInsideLocalBlocks(cx, cz, 0)) {
                    double bestDistSq = Double.MAX_VALUE;
                    for (WorldGeoConfig.BlockBounds b : bounds) {
                        int bx = (int) (((long) b.minX() + b.maxX()) / 2L);
                        int bz = (int) (((long) b.minZ() + b.maxZ()) / 2L);
                        double dSq = (double) (bx - cx) * (bx - cx) + (double) (bz - cz) * (bz - cz);
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            cx = bx;
                            cz = bz;
                        }
                    }
                }
                MercatorProjection.GpsCoords gps = z.toGps(cx + z.offsetX(), cz + z.offsetZ());
                centerLat = gps.lat();
                centerLon = gps.lon();
            }

            String displayName = resolveZoneCityName(player, z, currentZone, playerAddr, centerLat, centerLon, lang);
            result.add(new HubStatePayload.ZoneEntry(displayName, segments, centerLat, centerLon));
        }
        return result;
    }

    private String resolveZoneCityName(
            ServerPlayer player,
            GeoZone z,
            GeoZone currentZone,
            NominatimGeocoder.ReverseResult playerAddr,
            double centerLat,
            double centerLon,
            String lang
    ) {
        String key = z.id() + ":" + Math.round(centerLat * 100.0) + ":" + Math.round(centerLon * 100.0) + ":" + lang;
        String known = resolvedZoneCities.get(key);
        if (known != null && !known.isBlank()) {
            return known;
        }

        if (currentZone != null && currentZone.id() == z.id() && playerAddr != null) {
            String fromPlayer = extractCityLabel(playerAddr);
            if (!fromPlayer.isBlank()) {
                resolvedZoneCities.put(key, fromPlayer);
                return fromPlayer;
            }
        }

        GeoCacheManager.CacheLookup<NominatimGeocoder.ReverseResult> cached =
                ctx.geocoder().getCachedReverse(centerLat, centerLon, lang);
        if (cached.hit() && cached.value() != null) {
            String fromCache = extractCityLabel(cached.value());
            if (!fromCache.isBlank()) {
                resolvedZoneCities.put(key, fromCache);
                return fromCache;
            }
        }

        if (resolvingZoneCities.add(key)) {
            ctx.httpClient().runAsync(() -> {
                try {
                    NominatimGeocoder.ReverseResult res = ctx.geocoder().reverse(centerLat, centerLon, lang);
                    String city = extractCityLabel(res);
                    if (!city.isBlank()) {
                        resolvedZoneCities.put(key, city);
                        MinecraftServer server = ServerMc.serverOf(player);
                        if (server != null) server.execute(() -> {
                            if (!player.hasDisconnected()) {
                                sendState(player, false, -1);
                            }
                        });
                    }
                } catch (Exception ignored) {
                } finally {
                    resolvingZoneCities.remove(key);
                }
            });
        }

        String raw = z.name();
        if (z.id() == 0 && ("Main".equalsIgnoreCase(raw) || "Origin".equalsIgnoreCase(raw))) {
            return ctx.messages().raw(lang, "earthgps.hub.nav.zone_main");
        }
        return raw;
    }

    private static String extractCityLabel(NominatimGeocoder.ReverseResult res) {
        if (res == null) return "";
        if (res.city() != null && !res.city().isBlank()) return res.city();
        if (res.district() != null && !res.district().isBlank()) return res.district();
        return "";
    }

    public void syncHud(ServerPlayer player, boolean includePath) {
        if (player == null || player.hasDisconnected()) return;
        if (!EarthGpsServices.network().canSendToPlayer(player, HudSyncPayload.TYPE)) return;

        boolean streetsOn = ctx.streetHudService().isAutoHudEnabled(player.getUUID());
        boolean lineOn = ctx.routingService().isLineEnabled(player.getUUID());

        String primary = "";
        String secondary = "";
        NominatimGeocoder.ReverseResult addr = ctx.streetHudService().lastAddress(player.getUUID());
        if (addr != null) {
            if (addr.road() != null && !addr.road().isBlank()) {
                primary = addr.road();
                secondary = joinParts(addr.district(), addr.city());
            } else if (addr.district() != null && !addr.district().isBlank()) {
                primary = addr.district();
                secondary = addr.city() != null ? addr.city() : "";
            } else if (addr.city() != null) {
                primary = addr.city();
            }
        }

        RoutingService.ActiveRoute route = ctx.routingService().activeRoute(player.getUUID());
        boolean hasRoute = route != null;
        String dest = "";
        double remaining = 0.0;
        int currentIdx = 0;
        int[] pathXZ = new int[0];

        double worldScale = 1.0;
        WorldGeoConfig.WorldInfo info = ctx.worldConfig().getWorldInfo(ServerMc.serverOf(player));
        if (info != null) {
            GeoZone zone = info.zoneForBlock(player.getX(), player.getZ());
            if (zone != null && zone.scale() > 0.0) {
                worldScale = zone.scale();
            }
        }

        if (route != null) {
            dest = route.destName();
            currentIdx = route.path().currentIndex();
            if (info != null) {
                MercatorProjection.GpsCoords gps = info.toGpsAtWorld(player.getX(), player.getZ());
                remaining = route.remainingMeters(gps.lat(), gps.lon());
            } else {
                remaining = RoutePath.horizDist(player.getX(), player.getZ(), route.finalTarget());
            }
            if (includePath) {
                List<RoutePath.Waypoint> wps = route.path().waypoints();
                int count = Math.min(wps.size(), HudSyncPayload.MAX_PATH_POINTS);
                pathXZ = new int[count * 2];
                for (int i = 0; i < count; i++) {
                    pathXZ[i * 2] = wps.get(i).x();
                    pathXZ[i * 2 + 1] = wps.get(i).z();
                }
            }
        }

        EarthGpsServices.network().sendToPlayer(player, new HudSyncPayload(
                streetsOn, lineOn, worldScale, primary, secondary,
                hasRoute, dest, remaining, currentIdx, includePath && hasRoute, pathXZ
        ));
        if (!MatchLobby.contains(player.level()) && EarthGpsServices.network().canSendToPlayer(player, AtmosphereSyncPayload.TYPE)) {
            GeoZone activeZone = info != null ? info.zoneForBlock(player.getX(), player.getZ()) : null;
            if (activeZone != null && !MatchLobby.isUndecided(player.level())) {
                MercatorProjection.GpsCoords gps = activeZone.toGps(player.getX(), player.getZ());
                String cc = OfflineCountryLocator.lookupIso2(gps.lat(), gps.lon());
                ClimateAtmosphere.Profile profile = ClimateAtmosphere.classify(
                        gps.lat(), gps.lon(), cc, Double.NaN, false, Double.NaN, Double.NaN);
                EarthGpsServices.network().sendToPlayer(player, new AtmosphereSyncPayload(
                        true, ClimateAtmosphere.celestialTiltDegrees(gps.lat()), profile.ordinal()));
            } else {
                EarthGpsServices.network().sendToPlayer(player, AtmosphereSyncPayload.EMPTY);
            }
        }
    }

    private static String joinParts(String a, String b) {
        boolean hasA = a != null && !a.isBlank();
        boolean hasB = b != null && !b.isBlank() && !b.equalsIgnoreCase(a);
        if (hasA && hasB) return a + " · " + b;
        return hasA ? a : (hasB ? b : "");
    }

    private boolean requireOp(ServerPlayer player, String lang) {
        if (ServerMc.hasOp(player)) return true;
        ServerNotifier.notifyOrChatPlayer(player, Kind.ERROR, "perm",
                ctx.messages().text(lang, "earthgps.command.no_permission", ChatFormatting.RED));
        return false;
    }
}
