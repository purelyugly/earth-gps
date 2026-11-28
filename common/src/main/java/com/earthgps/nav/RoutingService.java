package com.earthgps.nav;

import java.net.URI;

import net.minecraft.network.chat.ClickEvent;

import net.minecraft.network.chat.Component;

import com.earthgps.config.ExternalServiceConfig;

import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.geo.DistanceCalculator;
import com.earthgps.geo.MercatorProjection;
import com.earthgps.http.GeoHttpClient;
import com.earthgps.i18n.ModMessages;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import com.earthgps.util.ServerMc;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

public final class RoutingService {
    private static final double WAYPOINT_MIN_SPACING_BLOCKS = 4.0;
    private static final double ARRIVAL_RADIUS = 15.0;

    public static final class ActiveRoute {
        private final RoutePath path;
        private final String providerCredit;
        private final String providerUrl;
        private BlockPos lastCompassTarget;

        public ActiveRoute(RoutePath path, String providerCredit, String providerUrl) {
            this.path = path;
            this.providerCredit = providerCredit;
            this.providerUrl = providerUrl;
        }

        public String destName() {
            return path.destName();
        }

        public double totalDistance() {
            return path.totalDistance();
        }

        public BlockPos currentTarget() {
            RoutePath.Waypoint wp = path.currentTarget();
            return new BlockPos(wp.x(), 64, wp.z());
        }

        public RoutePath.Waypoint finalTarget() {
            return path.finalTarget();
        }

        public boolean advanceIfReached(double px, double pz) {
            return path.advanceIfReached(px, pz);
        }

        public double remainingMeters(double playerLat, double playerLon) {
            return path.remainingMeters(playerLat, playerLon);
        }

        public RoutePath path() {
            return path;
        }
    }

    private final GeoHttpClient httpClient;
    private final WorldGeoConfig worldConfig;
    private final ModMessages messages;
    private record CachedRoute(JsonObject route, long expires) {}
    private final Map<String, CachedRoute> routeCache = new ConcurrentHashMap<>();

    private final Map<UUID, ActiveRoute> activeRoutes = new ConcurrentHashMap<>();
    private final Set<UUID> lineDisabledPlayers = ConcurrentHashMap.newKeySet();
    private volatile BiConsumer<ServerPlayer, Boolean> syncListener = (p, full) -> {};
    private int tickCounter = 0;

    public RoutingService(
            GeoHttpClient httpClient,
            WorldGeoConfig worldConfig,
            ModMessages messages
    ) {
        this.httpClient = httpClient;
        this.worldConfig = worldConfig;
        this.messages = messages;
    }

    public void setSyncListener(BiConsumer<ServerPlayer, Boolean> listener) {
        this.syncListener = listener != null ? listener : (p, full) -> {};
    }

    public boolean isLineEnabled(UUID playerId) {
        return !lineDisabledPlayers.contains(playerId);
    }

    public boolean toggleLine(UUID playerId) {
        if (lineDisabledPlayers.remove(playerId)) {
            return true;
        }
        lineDisabledPlayers.add(playerId);
        return false;
    }

    public ActiveRoute activeRoute(UUID playerUuid) {
        return activeRoutes.get(playerUuid);
    }

    public ActiveRoute calculateRoute(
            GeoZone zone,
            double startLat, double startLon,
            double destLat, double destLon,
            String destName
    ) throws Exception {
        if (zone == null) return null;

        var provider = httpClient.services().current();
        String url = ExternalServiceConfig.trailingSlash(provider.routingUrl)
                + String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson",
                startLon, startLat, destLon, destLat);
        JsonObject primary = fetchRoute(url);
        if (primary == null) return null;
        double totalDistance = primary.has("distance") && !primary.get("distance").isJsonNull()
                ? primary.get("distance").getAsDouble()
                : DistanceCalculator.calculateHaversine(startLat, startLon, destLat, destLon);
        List<RoutePath.Waypoint> waypoints = parseWaypoints(primary, zone, startLat, startLon, destLat, destLon);
        return new ActiveRoute(new RoutePath(destName, waypoints, totalDistance), provider.routingAttribution, provider.routingAttributionUrl);
    }

    private synchronized JsonObject fetchRoute(String url) throws Exception {
        CachedRoute cached = routeCache.get(url);
        if (cached != null && cached.expires() > System.currentTimeMillis()) return cached.route();
        HttpResponse<String> response = httpClient.getRoute(url);
        if (response.statusCode() != 200) {
            throw new RuntimeException("OSRM Routing API status HTTP " + response.statusCode());
        }

        JsonElement parsed = JsonParser.parseString(response.body());
        if (!(parsed instanceof JsonObject root)) return null;

        JsonElement codeEl = root.get("code");
        if (codeEl == null || codeEl.isJsonNull() || !"Ok".equalsIgnoreCase(codeEl.getAsString())) {
            return null;
        }

        if (!(root.get("routes") instanceof JsonArray routes) || routes.isEmpty()) return null;
        if (!(routes.get(0) instanceof JsonObject primary)) return null;

        routeCache.entrySet().removeIf(entry -> entry.getValue().expires() <= System.currentTimeMillis());
        if (routeCache.size() >= 256) routeCache.remove(routeCache.keySet().iterator().next());
        routeCache.put(url, new CachedRoute(primary, System.currentTimeMillis() + Duration.ofMinutes(10).toMillis()));
        return primary;
    }

    private static List<RoutePath.Waypoint> parseWaypoints(
            JsonObject routeObj,
            GeoZone zone,
            double startLat,
            double startLon,
            double destLat,
            double destLon
    ) {
        List<RoutePath.Waypoint> waypoints = new ArrayList<>();
        RoutePath.Waypoint prev = null;

        MercatorProjection.BlockPos2D finalMc = zone.toWorldBlock(destLat, destLon);
        RoutePath.Waypoint finalWp = new RoutePath.Waypoint(finalMc.x(), finalMc.z(), destLat, destLon);

        if (routeObj.get("geometry") instanceof JsonObject geom
                && geom.get("coordinates") instanceof JsonArray coords) {
            for (int i = 0; i < coords.size(); i++) {
                if (!(coords.get(i) instanceof JsonArray pair) || pair.size() < 2) continue;

                double lon = pair.get(0).getAsDouble();
                double lat = pair.get(1).getAsDouble();
                MercatorProjection.BlockPos2D mc = zone.toWorldBlock(lat, lon);
                RoutePath.Waypoint wp = new RoutePath.Waypoint(mc.x(), mc.z(), lat, lon);

                if (prev == null || Math.hypot(wp.x() - prev.x(), wp.z() - prev.z()) >= WAYPOINT_MIN_SPACING_BLOCKS) {
                    waypoints.add(wp);
                    prev = wp;
                }
            }
        }

        if (waypoints.isEmpty()
                || waypoints.get(waypoints.size() - 1).x() != finalWp.x()
                || waypoints.get(waypoints.size() - 1).z() != finalWp.z()) {
            waypoints.add(finalWp);
        }
        return waypoints;
    }

    public void startRoute(ServerPlayer player, ActiveRoute route) {
        if (player == null || player.hasDisconnected()) return;
        activeRoutes.put(player.getUUID(), route);
        route.lastCompassTarget = route.currentTarget();
        syncListener.accept(player, true);
        player.sendSystemMessage(Component.literal(route.providerCredit + " · © OpenStreetMap contributors")
                .withStyle(style -> style.withColor(ChatFormatting.GRAY)
                        .withClickEvent(new ClickEvent.OpenUrl(URI.create(route.providerUrl))))
                .append(Component.literal(" · "))
                .append(Component.literal(messages.raw(messages.langOf(player), "earthgps.sources.map_fix"))
                        .withStyle(style -> style.withColor(ChatFormatting.AQUA)
                                .withClickEvent(new ClickEvent.OpenUrl(URI.create(ExternalServiceConfig.MAP_FIX))))));
    }

    public boolean clearRoute(ServerPlayer player) {
        if (activeRoutes.remove(player.getUUID()) != null) {
            syncListener.accept(player, true);
            return true;
        }
        return false;
    }

    public void onPlayerLogout(ServerPlayer player) {
        if (player == null) return;
        activeRoutes.remove(player.getUUID());
        lineDisabledPlayers.remove(player.getUUID());
    }

    public void clearAll() {
        activeRoutes.clear();
        routeCache.clear();
        lineDisabledPlayers.clear();
        tickCounter = 0;
    }

    public boolean hasActiveRoute(UUID playerUuid) {
        return activeRoutes.containsKey(playerUuid);
    }

    public String activeRouteDestination(UUID playerUuid) {
        ActiveRoute route = activeRoutes.get(playerUuid);
        return route != null ? route.destName() : null;
    }

    public void onServerTick(MinecraftServer server) {
        if (activeRoutes.isEmpty()) return;

        tickCounter++;
        if (tickCounter % 10 != 0) return;

        WorldGeoConfig.WorldInfo worldInfo = worldConfig.getWorldInfo(server);
        List<UUID> arrivedPlayers = new ArrayList<>();

        for (Map.Entry<UUID, ActiveRoute> entry : activeRoutes.entrySet()) {
            UUID uuid = entry.getKey();
            ActiveRoute route = entry.getValue();

            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player == null || player.hasDisconnected() || player.level().dimension() != Level.OVERWORLD) continue;

            String lang = messages.langOf(player);
            Vec3 playerPos = player.position();
            double distToFinal = RoutePath.horizDist(playerPos.x, playerPos.z, route.finalTarget());

            if (distToFinal < ARRIVAL_RADIUS) {
                arrivedPlayers.add(uuid);
                ServerNotifier.notifyOrChatPlayer(player, Kind.SUCCESS, "route",
                        messages.raw(lang, "earthgps.toast.route.arrived"), route.destName(), 3600,
                        messages.styled(lang, "earthgps.route.arrived",
                                ChatFormatting.GOLD, ChatFormatting.WHITE, route.destName()));
                ServerMc.playPlayerSound(player, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1.0f, 1.2f);
                continue;
            }

            boolean waypointAdvanced = route.advanceIfReached(playerPos.x, playerPos.z);
            BlockPos target = route.currentTarget();
            if (waypointAdvanced || !target.equals(route.lastCompassTarget)) {
                route.lastCompassTarget = target;
            }
            if (waypointAdvanced || tickCounter % 20 == 0) {
                syncListener.accept(player, false);
            }
        }

        for (UUID id : arrivedPlayers) {
            activeRoutes.remove(id);
            ServerPlayer arrived = server.getPlayerList().getPlayer(id);
            if (arrived != null && !arrived.hasDisconnected()) {
                syncListener.accept(arrived, true);
            }
        }
    }
}
