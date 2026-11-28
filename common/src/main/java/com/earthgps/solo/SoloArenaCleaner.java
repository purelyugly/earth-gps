package com.earthgps.solo;

import com.earthgps.platform.EarthGpsServices;
import com.earthgps.arnis.StagedEntitiesAndMapsImporter;
import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import com.earthgps.config.ZoneManifestStore;
import com.earthgps.game.MatchLobby;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Safely unregisters retired GeoGuessing Solo arenas and deletes their temporary
 * manifests and region files in a low-priority background thread once unloaded.
 */
public final class SoloArenaCleaner {
    private static final Pattern MCA_PATTERN = Pattern.compile("^r\\.(-?\\d+)\\.(-?\\d+)\\.mca$");

    private record PendingCleanup(int id, int minRx, int maxRx, int minRz, int maxRz) {}

    private final List<PendingCleanup> pending = new ArrayList<>();
    private final Set<Integer> retiredZoneIds = new HashSet<>();
    private final Set<Integer> sessionUsedZoneIds = new HashSet<>();
    private int tickCounter;

    public synchronized void markZoneAllocated(int zoneId) {
        if (zoneId > 0) sessionUsedZoneIds.add(zoneId);
    }

    public synchronized Set<Integer> busyOrPendingZoneIds() {
        Set<Integer> reserved = new HashSet<>(retiredZoneIds.size() + sessionUsedZoneIds.size());
        reserved.addAll(retiredZoneIds);
        reserved.addAll(sessionUsedZoneIds);
        return Set.copyOf(reserved);
    }

    public void cleanupOrphanedOnStart(MinecraftServer server, WorldGeoConfig worldConfig) {
        if (server == null) return;
        synchronized (this) {
            pending.clear();
            retiredZoneIds.clear();
            sessionUsedZoneIds.clear();
        }
        WorldGeoConfig.WorldInfo info = worldConfig.getWorldInfo(server);
        if (info != null) {
            Set<Integer> soloIds = new HashSet<>();
            for (GeoZone z : info.zones()) {
                if (z.id() > 0 && z.name().matches("Solo [0-9]+")) {
                    soloIds.add(z.id());
                }
            }
            if (!soloIds.isEmpty()) {
                Path worldDir = server.getWorldPath(LevelResource.ROOT);
                try {
                    ZoneManifestStore.removeZones(worldDir, soloIds);
                    WorldGeoConfig.WorldInfo reloaded = worldConfig.reload(server);
                    worldConfig.resetReservedZoneId(reloaded);
                } catch (IOException e) {
                    EarthGpsServices.LOGGER.warn("Failed unregistering orphaned solo zones {}: {}", soloIds, e.getMessage());
                }
            }
        }
        ServerLevel overworld = server.overworld();
        if (overworld != null && MatchLobby.contains(overworld)) {
            purgeStaleSoloFilesOnStart(server.getWorldPath(LevelResource.ROOT));
        }
    }

    private static void purgeStaleSoloFilesOnStart(Path worldDir) {
        if (worldDir == null) return;
        Path zonesRoot = worldDir.resolve(ZoneManifestStore.ZONES_DIR);
        if (Files.isDirectory(zonesRoot)) {
            try (Stream<Path> dirs = Files.list(zonesRoot)) {
                dirs.filter(p -> p.getFileName().toString().startsWith("zone_"))
                        .forEach(SoloArenaCleaner::deleteDirectoryQuietly);
            } catch (IOException ignored) {}
        }
        int deleted = 0;
        for (String sub : new String[]{"region", "entities", "poi"}) {
            Path dir = worldDir.resolve(sub);
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> files = Files.list(dir)) {
                for (Path p : files.toList()) {
                    Matcher m = MCA_PATTERN.matcher(p.getFileName().toString());
                    if (!m.matches()) continue;
                    int rx = Integer.parseInt(m.group(1));
                    int rz = Integer.parseInt(m.group(2));
                    if (Math.abs(rx) <= 2 && Math.abs(rz) <= 2) continue;
                    try {
                        if (Files.deleteIfExists(p)) deleted++;
                    } catch (IOException ignored) {}
                }
            } catch (IOException ignored) {}
        }
        if (deleted > 0) {
            EarthGpsServices.LOGGER.info("Purged {} stale GeoGuessing Solo region file(s) on startup", deleted);
        }
    }

    public synchronized void scheduleCleanup(MinecraftServer server, WorldGeoConfig worldConfig, List<GeoZone> zones) {
        if (server == null || zones == null || zones.isEmpty()) return;
        Set<Integer> ids = new HashSet<>();
        for (GeoZone z : zones) {
            if (z.id() <= 0) continue;
            StagedEntitiesAndMapsImporter.clearZoneEntities(server.overworld(), z);
            ids.add(z.id());
            retiredZoneIds.add(z.id());
            sessionUsedZoneIds.add(z.id());
            int minBlockX, maxBlockX, minBlockZ, maxBlockZ;
            if (!z.localBounds().isEmpty()) {
                int loX = Integer.MAX_VALUE, hiX = Integer.MIN_VALUE;
                int loZ = Integer.MAX_VALUE, hiZ = Integer.MIN_VALUE;
                for (WorldGeoConfig.BlockBounds b : z.localBounds()) {
                    loX = Math.min(loX, b.minX());
                    hiX = Math.max(hiX, b.maxX());
                    loZ = Math.min(loZ, b.minZ());
                    hiZ = Math.max(hiZ, b.maxZ());
                }
                minBlockX = z.offsetX() + loX - 1024;
                maxBlockX = z.offsetX() + hiX + 1024;
                minBlockZ = z.offsetZ() + loZ - 1024;
                maxBlockZ = z.offsetZ() + hiZ + 1024;
            } else {
                minBlockX = z.offsetX() - 1536;
                maxBlockX = z.offsetX() + 1536;
                minBlockZ = z.offsetZ() - 1536;
                maxBlockZ = z.offsetZ() + 1536;
            }
            int minRx = Math.floorDiv(minBlockX, 512);
            int maxRx = Math.floorDiv(maxBlockX, 512);
            int minRz = Math.floorDiv(minBlockZ, 512);
            int maxRz = Math.floorDiv(maxBlockZ, 512);
            pending.add(new PendingCleanup(z.id(), minRx, maxRx, minRz, maxRz));
        }
        if (ids.isEmpty()) return;

        Path worldDir = server.getWorldPath(LevelResource.ROOT);
        try {
            ZoneManifestStore.removeZones(worldDir, ids);
            WorldGeoConfig.WorldInfo reloaded = worldConfig.reload(server);
            worldConfig.resetReservedZoneId(reloaded);
        } catch (IOException e) {
            EarthGpsServices.LOGGER.warn("Failed unregistering retired solo zones {}: {}", ids, e.getMessage());
        }
    }

    public void tick(MinecraftServer server) {
        if (++tickCounter % 100 != 0) return;
        List<PendingCleanup> ready = new ArrayList<>();
        synchronized (this) {
            if (pending.isEmpty()) return;
            ServerLevel overworld = server.overworld();
            Iterator<PendingCleanup> it = pending.iterator();
            while (it.hasNext()) {
                PendingCleanup entry = it.next();
                if (!anyChunkLoaded(overworld, entry)) {
                    ready.add(entry);
                    it.remove();
                }
            }
        }
        if (ready.isEmpty()) return;

        Path worldDir = server.getWorldPath(LevelResource.ROOT);
        Thread cleaner = new Thread(() -> runBackgroundDelete(worldDir, ready), "earthgps-solo-cleaner");
        cleaner.setDaemon(true);
        cleaner.setPriority(Thread.MIN_PRIORITY);
        cleaner.start();
    }

    private void runBackgroundDelete(Path worldDir, List<PendingCleanup> batch) {
        List<Integer> fullyCleared = new ArrayList<>();
        try {
            for (PendingCleanup entry : batch) {
                Path zoneDir = worldDir.resolve(ZoneManifestStore.ZONES_DIR).resolve("zone_" + entry.id());
                deleteDirectoryQuietly(zoneDir);
                boolean allCleared = !Files.exists(zoneDir);
                for (String sub : new String[]{"region", "entities", "poi"}) {
                    Path dir = worldDir.resolve(sub);
                    for (int rx = entry.minRx(); rx <= entry.maxRx(); rx++) {
                        for (int rz = entry.minRz(); rz <= entry.maxRz(); rz++) {
                            // Never touch the protected MatchLobby region files around (0, 0).
                            if (Math.abs(rx) <= 2 && Math.abs(rz) <= 2) continue;
                            Path mca = dir.resolve("r." + rx + "." + rz + ".mca");
                            try {
                                Files.deleteIfExists(mca);
                            } catch (IOException ignored) {}
                            if (Files.exists(mca)) {
                                allCleared = false;
                            }
                        }
                    }
                }
                if (allCleared) {
                    fullyCleared.add(entry.id());
                }
            }
            EarthGpsServices.LOGGER.info("Cleaned {} retired GeoGuessing Solo arena(s) in background ({} fully unlinked)",
                    batch.size(), fullyCleared.size());
        } finally {
            synchronized (this) {
                for (Integer id : fullyCleared) {
                    retiredZoneIds.remove(id);
                }
            }
        }
    }

    private static boolean anyChunkLoaded(ServerLevel level, PendingCleanup entry) {
        for (int rx = entry.minRx(); rx <= entry.maxRx(); rx++) {
            for (int rz = entry.minRz(); rz <= entry.maxRz(); rz++) {
                int centerChunkX = (rx << 5) + 16;
                int centerChunkZ = (rz << 5) + 16;
                if (level.getChunkSource().getChunkNow(centerChunkX, centerChunkZ) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void deleteDirectoryQuietly(Path dir) {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
    }
}
