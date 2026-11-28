package com.earthgps.nav;

import com.earthgps.config.WorldGeoConfig;
import com.earthgps.geo.MercatorProjection;
import com.earthgps.http.GeoCacheManager;
import com.earthgps.http.GeoHttpClient;
import com.earthgps.http.NominatimGeocoder;
import com.earthgps.i18n.ModMessages;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public final class StreetHudService {
    private static final int STREET_CHECK_INTERVAL_TICKS = 20;
    private static final double MIN_MOVE_BLOCKS = 24.0;
    private static final long MIN_QUERY_INTERVAL_MS = 4500L;

    private static final class PlayerLocationState {
        double lastX = Double.NaN;
        double lastZ = Double.NaN;
        NominatimGeocoder.ReverseResult lastAddress = null;
        String lastStreetKey = "";
        long lastQueryTime = 0L;
        volatile boolean queryInFlight = false;
    }

    private final GeoHttpClient httpClient;
    private final WorldGeoConfig worldConfig;
    private final NominatimGeocoder geocoder;
    private final ModMessages messages;

    private final Map<UUID, PlayerLocationState> states = new ConcurrentHashMap<>();
    private final Set<UUID> autoHudPlayers = ConcurrentHashMap.newKeySet();
    private volatile Consumer<ServerPlayer> syncListener = p -> {};
    private int tickCounter = 0;

    public StreetHudService(
            GeoHttpClient httpClient,
            WorldGeoConfig worldConfig,
            NominatimGeocoder geocoder,
            ModMessages messages
    ) {
        this.httpClient = httpClient;
        this.worldConfig = worldConfig;
        this.geocoder = geocoder;
        this.messages = messages;
    }

    public void setSyncListener(Consumer<ServerPlayer> listener) {
        this.syncListener = listener != null ? listener : p -> {};
    }

    public boolean isAutoHudEnabled(UUID uuid) {
        return autoHudPlayers.contains(uuid);
    }

    public boolean toggleAutoHud(UUID uuid) {
        if (autoHudPlayers.remove(uuid)) {
            return false;
        }
        autoHudPlayers.add(uuid);
        PlayerLocationState state = states.get(uuid);
        if (state != null) {
            state.lastX = Double.NaN;
        }
        return true;
    }

    public NominatimGeocoder.ReverseResult lastAddress(UUID uuid) {
        PlayerLocationState state = states.get(uuid);
        return state != null ? state.lastAddress : null;
    }

    public void onPlayerLogout(UUID uuid) {
        states.remove(uuid);
        autoHudPlayers.remove(uuid);
    }

    public void clearAll() {
        states.clear();
        autoHudPlayers.clear();
        tickCounter = 0;
    }

    public void onServerTick(MinecraftServer server) {
        tickCounter++;
        if (tickCounter % STREET_CHECK_INTERVAL_TICKS != 0) return;

        WorldGeoConfig.WorldInfo info = worldConfig.getWorldInfo(server);
        if (info == null) return;

        long now = System.currentTimeMillis();

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.hasDisconnected() || player.level().dimension() != Level.OVERWORLD) continue;

            UUID uuid = player.getUUID();
            if (!isAutoHudEnabled(uuid)) continue;

            PlayerLocationState state = states.computeIfAbsent(uuid, k -> new PlayerLocationState());

            double px = player.getX();
            double pz = player.getZ();
            boolean firstCheck = Double.isNaN(state.lastX);
            double distMoved = firstCheck ? Double.MAX_VALUE : Math.hypot(px - state.lastX, pz - state.lastZ);

            if (distMoved < MIN_MOVE_BLOCKS || state.queryInFlight) continue;

            String lang = messages.langOf(player);
            MercatorProjection.GpsCoords gps = info.toGpsAtWorld(px, pz);
            GeoCacheManager.CacheLookup<NominatimGeocoder.ReverseResult> cached = geocoder.getCachedReverse(gps.lat(), gps.lon(), lang);
            if (cached.hit()) {
                state.lastX = px;
                state.lastZ = pz;
                if (cached.value() != null) {
                    applyStreetUpdate(player, state, cached.value());
                } else {
                    clearStreetState(player, state);
                }
                continue;
            }

            if (!geocoder.allowsAutomaticAddresses() || (now - state.lastQueryTime) < MIN_QUERY_INTERVAL_MS) continue;

            state.lastX = px;
            state.lastZ = pz;
            state.lastQueryTime = now;
            state.queryInFlight = true;

            httpClient.runAsync(() -> {
                try {
                    NominatimGeocoder.ReverseResult details = geocoder.reverse(gps.lat(), gps.lon(), lang);
                    server.execute(() -> {
                        if (player.hasDisconnected()) return;
                        if (details == null || details.shortLabel().isBlank()) {
                            clearStreetState(player, state);
                            return;
                        }
                        if (isAutoHudEnabled(uuid)) {
                            applyStreetUpdate(player, state, details);
                        }
                    });
                } finally {
                    state.queryInFlight = false;
                }
            });
        }
    }

    private void clearStreetState(ServerPlayer player, PlayerLocationState state) {
        boolean changed = !state.lastStreetKey.isEmpty();
        state.lastAddress = null;
        state.lastStreetKey = "";
        if (changed) {
            syncListener.accept(player);
        }
    }

    private void applyStreetUpdate(ServerPlayer player, PlayerLocationState state, NominatimGeocoder.ReverseResult details) {
        String label = details.shortLabel();
        if (label.isBlank() || label.equalsIgnoreCase(state.lastStreetKey)) {
            return;
        }
        state.lastStreetKey = label;
        state.lastAddress = details;
        syncListener.accept(player);
    }
}
