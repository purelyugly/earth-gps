package com.earthgps.config;

import com.earthgps.geo.DistanceCalculator;
import com.earthgps.geo.MercatorProjection;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class WorldGeoConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger(WorldGeoConfig.class);
    public static final String CUSTOM_CONFIG_FILE = "earthgps_config.json";
    public static final String ARNIS_MANIFEST_FILE = "arnis_one_world.json";

    public record BlockBounds(int minX, int maxX, int minZ, int maxZ) {
        public boolean contains(int x, int z, int margin) {
            return x >= (minX - margin) && x <= (maxX + margin)
                    && z >= (minZ - margin) && z <= (maxZ + margin);
        }
    }

    public record WorldInfo(List<GeoZone> zones) {
        public WorldInfo {
            if (zones == null || zones.isEmpty()) {
                throw new IllegalArgumentException("WorldInfo requires at least one GeoZone");
            }
            zones = List.copyOf(zones);
        }

        public GeoZone primaryZone() {
            return zones.get(0);
        }

        public MercatorProjection projection() {
            return primaryZone().projection();
        }

        public double originLat() {
            return primaryZone().originLat();
        }

        public double originLon() {
            return primaryZone().originLon();
        }

        public double scale() {
            return primaryZone().scale();
        }

        public boolean hasBounds() {
            for (GeoZone z : zones) {
                if (z.hasBounds()) return true;
            }
            return false;
        }

        public List<BlockBounds> blockBounds() {
            List<BlockBounds> all = new ArrayList<>();
            for (GeoZone z : zones) {
                all.addAll(z.worldBounds());
            }
            return List.copyOf(all);
        }

        public String getViewBoxParam() {
            return primaryZone().viewBoxParam();
        }

        public String getViewBoxParamForBlock(double worldX, double worldZ) {
            return zoneForBlock(worldX, worldZ).viewBoxParam();
        }

        public GeoZone zoneForBlock(double worldX, double worldZ) {
            GeoZone best = null;
            double bestDistSq = Double.MAX_VALUE;
            for (GeoZone z : zones) {
                if (!z.containsWorldSpan(worldX, worldZ)) continue;
                double dx = worldX - z.offsetX();
                double dz = worldZ - z.offsetZ();
                double dSq = dx * dx + dz * dz;
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    best = z;
                }
            }
            return best != null ? best : primaryZone();
        }

        public GeoZone zoneForGps(double lat, double lon) {
            GeoZone best = null;
            double bestMeters = Double.MAX_VALUE;
            for (GeoZone z : zones) {
                double dist = DistanceCalculator.calculateHaversine(lat, lon, z.originLat(), z.originLon());
                if (dist <= GeoZone.ZONE_MATCH_RADIUS_METERS && dist < bestMeters) {
                    bestMeters = dist;
                    best = z;
                }
            }
            return best;
        }

        public MercatorProjection.GpsCoords toGpsAtWorld(double worldX, double worldZ) {
            return zoneForBlock(worldX, worldZ).toGps(worldX, worldZ);
        }

        public boolean isInsideBlocks(int worldX, int worldZ) {
            return zoneForBlock(worldX, worldZ).isInsideWorldBlocks(worldX, worldZ);
        }

        public int nextZoneId() {
            int max = 0;
            for (GeoZone z : zones) {
                max = Math.max(max, z.id());
            }
            return max + 1;
        }
    }

    public static final int MAX_SOLO_ZONE_ID = 29 * 29 - 1;

    private record CacheSnapshot(Path worldDir, WorldInfo info) {}

    private volatile CacheSnapshot snapshot = null;
    private int reservedMaxZoneId = 0;

    public synchronized int allocateNextZoneId(WorldInfo info) {
        int fromInfo = info != null ? info.nextZoneId() : 1;
        int allocated = Math.max(fromInfo, reservedMaxZoneId + 1);
        reservedMaxZoneId = allocated;
        return allocated;
    }

    public synchronized int allocateNextUnusedZoneId(WorldInfo info, Set<Integer> inUse, int startFrom) {
        Set<Integer> used = new HashSet<>();
        if (info != null) {
            for (GeoZone z : info.zones()) {
                used.add(z.id());
            }
        }
        if (inUse != null) {
            used.addAll(inUse);
        }
        int start = (startFrom >= 1 && startFrom <= MAX_SOLO_ZONE_ID) ? startFrom : 1;
        for (int step = 0; step < MAX_SOLO_ZONE_ID; step++) {
            int candidate = ((start - 1 + step) % MAX_SOLO_ZONE_ID) + 1;
            if (!used.contains(candidate)) {
                reservedMaxZoneId = Math.max(reservedMaxZoneId, candidate);
                return candidate;
            }
        }
        return MAX_SOLO_ZONE_ID + 1;
    }

    public synchronized void resetReservedZoneId(WorldInfo info) {
        reservedMaxZoneId = info != null ? Math.max(0, info.nextZoneId() - 1) : 0;
    }

    public WorldInfo getWorldInfo(MinecraftServer server) {
        if (server == null) return null;
        return getWorldInfoAt(server.getWorldPath(LevelResource.ROOT));
    }

    public WorldInfo getWorldInfoAt(Path rawWorldDir) {
        if (rawWorldDir == null) return null;
        Path worldDir = rawWorldDir.toAbsolutePath().normalize();
        CacheSnapshot current = snapshot;
        if (current != null && worldDir.equals(current.worldDir())) {
            return current.info();
        }
        return loadForWorld(worldDir);
    }

    public synchronized WorldInfo reload(MinecraftServer server) {
        if (server == null) return null;
        return reloadAt(server.getWorldPath(LevelResource.ROOT));
    }

    public synchronized WorldInfo reloadAt(Path rawWorldDir) {
        if (rawWorldDir == null) return null;
        Path worldDir = rawWorldDir.toAbsolutePath().normalize();
        WorldInfo info = readFromDisk(worldDir);
        snapshot = new CacheSnapshot(worldDir, info);
        return info;
    }

    public synchronized void setCustomOrigin(MinecraftServer server, double lat, double lon, double scale) {
        setCustomOriginAt(server.getWorldPath(LevelResource.ROOT), lat, lon, scale);
    }

    public synchronized void setCustomOriginAt(Path rawWorldDir, double lat, double lon, double scale) {
        MercatorProjection proj = new MercatorProjection(lat, lon, scale);
        Path worldDir = rawWorldDir.toAbsolutePath().normalize();
        GeoZone primary = new GeoZone(0, "Origin", 0, 0, proj, lat - 0.3, lon - 0.3, lat + 0.3, lon + 0.3, List.of(), 0, 0, false);
        List<GeoZone> zones = new ArrayList<>();
        zones.add(primary);
        zones.addAll(ZoneManifestStore.loadExtraZones(worldDir));
        snapshot = new CacheSnapshot(worldDir, new WorldInfo(zones));
        try {
            Path customConfig = worldDir.resolve(CUSTOM_CONFIG_FILE);
            JsonObject json = new JsonObject();
            json.addProperty("origin_lat", lat);
            json.addProperty("origin_lon", lon);
            json.addProperty("scale", scale);

            try (Writer writer = Files.newBufferedWriter(customConfig, StandardCharsets.UTF_8)) {
                writer.write(json.toString());
            }
        } catch (Exception e) {
            LOGGER.error("Failed to save custom origin config to {}", worldDir, e);
        }
    }

    public synchronized WorldInfo mergeExistingZone(MinecraftServer server, GeoZone zone, Path stagedManifest) throws IOException {
        Path worldDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        Path targetManifest = ZoneManifestStore.manifestPathForZone(worldDir, zone.id());
        ZoneManifestStore.mergeOrWriteManifest(targetManifest, stagedManifest);
        return reloadAt(worldDir);
    }

    public synchronized WorldInfo mergeRootZone(MinecraftServer server, Path stagedManifest) throws IOException {
        Path worldDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        Path rootManifest = worldDir.resolve(ARNIS_MANIFEST_FILE);
        ZoneManifestStore.mergeOrWriteManifest(rootManifest, stagedManifest);
        return reloadAt(worldDir);
    }

    public synchronized WorldInfo registerNewZone(
            MinecraftServer server,
            int zoneId,
            String name,
            int offsetX,
            int offsetZ,
            Path stagedManifest
    ) throws IOException {
        Path worldDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        ZoneManifestStore.registerNewZone(worldDir, zoneId, name, offsetX, offsetZ, stagedManifest);
        return reloadAt(worldDir);
    }

    public synchronized void resetCache() {
        snapshot = null;
        reservedMaxZoneId = 0;
    }

    private synchronized WorldInfo loadForWorld(Path worldDir) {
        CacheSnapshot current = snapshot;
        if (current != null && worldDir.equals(current.worldDir())) {
            return current.info();
        }
        WorldInfo info = readFromDisk(worldDir);
        snapshot = new CacheSnapshot(worldDir, info);
        return info;
    }

    private WorldInfo readFromDisk(Path worldDir) {
        try {
            GeoZone primary = null;
            Path customConfig = worldDir.resolve(CUSTOM_CONFIG_FILE);
            if (Files.exists(customConfig)) {
                primary = loadCustomConfig(customConfig);
            } else {
                Path arnisManifest = worldDir.resolve(ARNIS_MANIFEST_FILE);
                if (Files.exists(arnisManifest)) {
                    primary = ZoneManifestStore.parseArnisManifest(arnisManifest, 0, "Main", 0, 0);
                }
            }
            List<GeoZone> zones = new ArrayList<>();
            if (primary != null) zones.add(primary);
            zones.addAll(ZoneManifestStore.loadExtraZones(worldDir));
            if (zones.isEmpty()) return null;
            LOGGER.info("Loaded EarthGPS world config: {} zone(s), {} total regions",
                    zones.size(), zones.stream().mapToInt(z -> z.localBounds().size()).sum());
            return new WorldInfo(zones);
        } catch (Exception e) {
            LOGGER.error("Failed to load EarthGPS world projection from {}", worldDir, e);
            return null;
        }
    }

    private GeoZone loadCustomConfig(Path customConfig) throws Exception {
        try (Reader reader = Files.newBufferedReader(customConfig, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!(parsed instanceof JsonObject json) || !ZoneManifestStore.hasNumbers(json, "origin_lat", "origin_lon")) {
                throw new IllegalArgumentException("Invalid custom config JSON: missing origin_lat/origin_lon");
            }
            double originLat = json.get("origin_lat").getAsDouble();
            double originLon = json.get("origin_lon").getAsDouble();
            double scale = ZoneManifestStore.hasNumbers(json, "scale") ? json.get("scale").getAsDouble() : 1.0;
            MercatorProjection proj = new MercatorProjection(originLat, originLon, scale);
            return new GeoZone(0, "Origin", 0, 0, proj, originLat - 0.3, originLon - 0.3, originLat + 0.3, originLon + 0.3, List.of(), 0, 0, false);
        }
    }
}
