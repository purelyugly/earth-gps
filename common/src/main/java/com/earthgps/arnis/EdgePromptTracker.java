package com.earthgps.arnis;

import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.i18n.ModMessages;
import com.earthgps.net.ArnisPayloads;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.util.ServerMc;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class EdgePromptTracker {
    private static final int CHECK_INTERVAL_TICKS = 40;
    private static final int EDGE_TRIGGER_DISTANCE_BLOCKS = 56;
    private static final long COOLDOWN_MS = 300_000L;

    private record PromptRecord(String tileKey, long timestampMs) {}

    private final WorldGeoConfig worldConfig;
    private final HostGenConfig hostConfig;
    private final ModMessages messages;
    private final Map<UUID, PromptRecord> lastPrompts = new ConcurrentHashMap<>();
    private int tickCounter = 0;

    EdgePromptTracker(WorldGeoConfig worldConfig, HostGenConfig hostConfig, ModMessages messages) {
        this.worldConfig = worldConfig;
        this.hostConfig = hostConfig;
        this.messages = messages;
    }

    void tick(MinecraftServer server, boolean generationBusy, boolean available) {
        tickCounter++;
        if (tickCounter % CHECK_INTERVAL_TICKS != 0) return;
        if (generationBusy || !available) return;

        WorldGeoConfig.WorldInfo info = worldConfig.getWorldInfo(server);
        if (info == null || !info.hasBounds()) return;

        long now = System.currentTimeMillis();
        int tileSize = hostConfig.defaultTileSize();

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.hasDisconnected() || player.level().dimension() != Level.OVERWORLD) continue;
            if (!ServerMc.hasOp(player)) continue;

            double wx = player.getX();
            double wz = player.getZ();
            GeoZone zone = info.zoneForBlock(wx, wz);
            if (!zone.hasBounds()) continue;

            double localX = wx - zone.offsetX();
            double localZ = wz - zone.offsetZ();
            if (!zone.isInsideLocalBlocks((int) Math.floor(localX), (int) Math.floor(localZ), 32)) {
                continue;
            }

            boolean nearEdge = false;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (!zone.isInsideLocalBlocks((int) Math.floor(localX) + dx * EDGE_TRIGGER_DISTANCE_BLOCKS,
                            (int) Math.floor(localZ) + dz * EDGE_TRIGGER_DISTANCE_BLOCKS, 0)) nearEdge = true;
                }
            }
            if (!nearEdge) continue;
            WorldTileGrid.TileRect current = WorldTileGrid.tileContaining((int) Math.floor(localX), (int) Math.floor(localZ), tileSize);
            String tileKey = zone.id() + ":" + current.minX() + ":" + current.minZ();
            PromptRecord prev = lastPrompts.get(player.getUUID());
            if (prev != null && (now - prev.timestampMs() < COOLDOWN_MS || tileKey.equals(prev.tileKey()))) {
                continue;
            }

            lastPrompts.put(player.getUUID(), new PromptRecord(tileKey, now));
            sendEdgePrompt(player);
        }
    }

    void clearPlayer(UUID uuid) {
        lastPrompts.remove(uuid);
    }

    void clearAll() {
        lastPrompts.clear();
        tickCounter = 0;
    }

    private void sendEdgePrompt(ServerPlayer player) {
        EarthGpsServices.network().sendToPlayerIfSupported(player, new ArnisPayloads.EdgePrompt());
    }
}
