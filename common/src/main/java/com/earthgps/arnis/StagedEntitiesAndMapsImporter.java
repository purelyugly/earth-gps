package com.earthgps.arnis;

import com.earthgps.config.GeoZone;
import com.earthgps.config.WorldGeoConfig;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntitySpawnRequest;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.EntityStorage;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class StagedEntitiesAndMapsImporter {
    private static final Logger LOGGER = LoggerFactory.getLogger(StagedEntitiesAndMapsImporter.class);
    private static final Pattern MAP_FILE_PATTERN = Pattern.compile("^map_(\\d+)\\.dat$");
    private static final Pattern MODERN_MAP_FILE_PATTERN = Pattern.compile("^(\\d+)\\.dat$");

    private static final Field ENTITY_MANAGER_FIELD = findField(ServerLevel.class, "entityManager");
    private static final Field PERMANENT_STORAGE_FIELD = findField(PersistentEntitySectionManager.class, "permanentStorage");
    private static final Field SIMPLE_REGION_STORAGE_FIELD = findField(EntityStorage.class, "simpleRegionStorage");
    private static final Field EMPTY_CHUNKS_FIELD = findField(EntityStorage.class, "emptyChunks");
    // Tracks map IDs imported into DimensionDataStorage before Minecraft flushes map_*.dat to disk,
    // preventing subsequent rounds from overwriting a MapId still cached on connected clients.
    private static final Map<Path, Set<Integer>> SESSION_MAP_IDS = new ConcurrentHashMap<>();

    private StagedEntitiesAndMapsImporter() {}

    public static void clearSessionMapCache() {
        SESSION_MAP_IDS.clear();
    }

    private static Field findField(Class<?> cls, String name) {
        try {
            Field f = cls.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (Exception e) {
            LOGGER.warn("Unable to reflect {}.{}: {}", cls.getSimpleName(), name, e.getMessage());
            return null;
        }
    }

    static Map<Integer, Integer> importMaps(ServerLevel level, Path stagedDataDir) {
        Map<Integer, Integer> idRemap = new HashMap<>();
        if (level == null || stagedDataDir == null || !Files.isDirectory(stagedDataDir)) {
            return idRemap;
        }

        // Combine on-disk map_*.dat IDs with in-memory IDs imported earlier in this server session.
        Set<Integer> existingIds = scanExistingMapIds(level);
        Path worldKey = level.getServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        Set<Integer> sessionIds = SESSION_MAP_IDS.computeIfAbsent(worldKey, k -> ConcurrentHashMap.newKeySet());
        existingIds.addAll(sessionIds);
        int maxExistingId = 0;
        for (int id : existingIds) {
            if (id > maxExistingId) maxExistingId = id;
        }
        int nextFallbackId = Math.max(maxExistingId + 1, 1_500_000);

        int importedCount = 0;
        List<MapSource> sources = new ArrayList<>();
        collectMapSources(stagedDataDir, "map_*.dat", MAP_FILE_PATTERN, sources);
        collectMapSources(stagedDataDir.resolve("minecraft").resolve("maps"), "*.dat", MODERN_MAP_FILE_PATTERN, sources);

        for (MapSource src : sources) {
            int srcId = src.id();
            Path file = src.file();
            try {
                CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
                CompoundTag dataTag = root.getCompound("data").orElse(root);
                if (dataTag.getList("banners").isEmpty()) {
                    dataTag.put("banners", new ListTag());
                }
                if (dataTag.getList("frames").isEmpty()) {
                    dataTag.put("frames", new ListTag());
                }
                MapItemSavedData saved = MapItemSavedData.CODEC
                        .parse(level.registryAccess().createSerializationContext(NbtOps.INSTANCE), dataTag)
                        .getOrThrow();
                saved.setDirty();

                int targetId = srcId;
                if (existingIds.contains(srcId) || level.getMapData(new MapId(srcId)) != null) {
                    while (existingIds.contains(nextFallbackId)
                            || level.getMapData(new MapId(nextFallbackId)) != null) {
                        nextFallbackId++;
                    }
                    targetId = nextFallbackId++;
                    idRemap.put(srcId, targetId);
                }
                existingIds.add(targetId);
                sessionIds.add(targetId);
                level.setMapData(new MapId(targetId), saved);
                importedCount++;
            } catch (Exception e) {
                LOGGER.warn("Failed importing staged map {}: {}", file.getFileName(), e.getMessage());
            }
        }
        if (importedCount > 0) {
            LOGGER.info("Imported {} Arnis signage map(s) ({} remapped)", importedCount, idRemap.size());
        }
        return idRemap;
    }

    private record MapSource(int id, Path file) {}

    private static void collectMapSources(Path dir, String glob, Pattern pattern, List<MapSource> out) {
        if (dir == null || !Files.isDirectory(dir)) return;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, glob)) {
            for (Path file : stream) {
                Matcher m = pattern.matcher(file.getFileName().toString());
                if (!m.matches()) continue;
                try {
                    out.add(new MapSource(Integer.parseInt(m.group(1)), file));
                } catch (NumberFormatException ignored) {}
            }
        } catch (IOException e) {
            LOGGER.warn("Failed scanning staged map directory {}: {}", dir, e.getMessage());
        }
    }

    private static Set<Integer> scanExistingMapIds(ServerLevel level) {
        Set<Integer> ids = new HashSet<>();
        Path dataDir = level.getServer().getWorldPath(LevelResource.ROOT).resolve("data");
        scanMapIdsInDir(dataDir, "map_*.dat", MAP_FILE_PATTERN, ids);
        scanMapIdsInDir(dataDir.resolve("minecraft").resolve("maps"), "*.dat", MODERN_MAP_FILE_PATTERN, ids);
        return ids;
    }

    private static void scanMapIdsInDir(Path dir, String glob, Pattern pattern, Set<Integer> ids) {
        if (dir == null || !Files.isDirectory(dir)) return;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, glob)) {
            for (Path file : stream) {
                Matcher m = pattern.matcher(file.getFileName().toString());
                if (m.matches()) {
                    try {
                        ids.add(Integer.parseInt(m.group(1)));
                    } catch (NumberFormatException ignored) {}
                }
            }
        } catch (IOException ignored) {}
    }

    /**
     * Extracts and detaches chunk entities on a background prefetch thread during the initial .mca read,
     * avoiding a second disk + Zlib pass over thousands of chunks.
     */
    static List<CompoundTag> extractAndDetachEntities(CompoundTag chunkTag) {
        ListTag list = chunkTag.getList("entities").orElse(null);
        if (list != null) {
            chunkTag.remove("entities");
        } else {
            list = chunkTag.getList("Entities").orElse(null);
            if (list != null) {
                chunkTag.remove("Entities");
            }
        }
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        List<CompoundTag> extracted = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            list.getCompound(i).ifPresent(extracted::add);
        }
        return extracted;
    }

    static int importPreparedEntities(
            ServerLevel level,
            List<AnvilChunkImporter.StagedEntityChunk> entityChunks,
            int offsetX,
            int offsetZ,
            Map<Integer, Integer> mapIdRemap,
            boolean clearExisting
    ) {
        return importPreparedEntities(level, null, entityChunks, offsetX, offsetZ, mapIdRemap, clearExisting);
    }

    static int importPreparedEntities(
            ServerLevel level,
            AnvilChunkImporter.RegionPlan importedPlan,
            List<AnvilChunkImporter.StagedEntityChunk> entityChunks,
            int offsetX,
            int offsetZ,
            Map<Integer, Integer> mapIdRemap,
            boolean clearExisting
    ) {
        if (level == null) {
            return 0;
        }
        Map<Long, List<CompoundTag>> byLocalChunk = new LinkedHashMap<>();
        if (entityChunks != null) {
            for (AnvilChunkImporter.StagedEntityChunk ec : entityChunks) {
                if (ec.entities().isEmpty()) continue;
                long localKey = ChunkPos.pack(ec.localCx(), ec.localCz());
                byLocalChunk.computeIfAbsent(localKey, k -> new ArrayList<>()).addAll(ec.entities());
            }
        }
        Set<Long> targetLocalChunks = new LinkedHashSet<>(byLocalChunk.keySet());
        if (clearExisting && importedPlan != null) {
            for (AnvilChunkImporter.RegionSlice slice : importedPlan.slices()) {
                for (ChunkPos p : slice.localChunks()) {
                    targetLocalChunks.add(p.pack());
                }
            }
        }
        if (targetLocalChunks.isEmpty()) {
            return 0;
        }

        int chunkOffsetX = Math.floorDiv(offsetX, 16);
        int chunkOffsetZ = Math.floorDiv(offsetZ, 16);
        Set<Long> clearedChunks = clearExisting ? new HashSet<>() : null;
        EntityDiskWriter diskWriter = resolveDiskWriter(level);
        int dataVersion = SharedConstants.getCurrentVersion().dataVersion().version();

        int spawnedLive = 0;
        int writtenDisk = 0;

        for (long localKey : targetLocalChunks) {
            int localCx = ChunkPos.getX(localKey);
            int localCz = ChunkPos.getZ(localKey);
            int worldCx = localCx + chunkOffsetX;
            int worldCz = localCz + chunkOffsetZ;
            ChunkPos worldChunkPos = new ChunkPos(worldCx, worldCz);
            long chunkKey = worldChunkPos.pack();

            List<CompoundTag> newEntities = byLocalChunk.getOrDefault(localKey, List.of());
            boolean chunkLoaded = level.areEntitiesLoaded(chunkKey)
                    || level.getChunkSource().getChunkNow(worldCx, worldCz) != null;

            if (chunkLoaded || diskWriter == null) {
                if (clearedChunks != null && clearedChunks.add(chunkKey)) {
                    clearDecorativeEntities(level, worldCx << 4, worldCz << 4);
                }
                for (CompoundTag rawTag : newEntities) {
                    try {
                        CompoundTag eTag = rawTag.copy();
                        prepareEntityTag(eTag, offsetX, offsetZ, mapIdRemap);
                        Entity loaded = EntityType.loadEntityRecursive(
                                eTag, level, new EntitySpawnRequest(EntitySpawnReason.LOAD, true),
                                entity -> level.tryAddFreshEntityWithPassengers(entity) ? entity : null);
                        if (loaded != null) {
                            spawnedLive++;
                        }
                    } catch (Exception e) {
                        LOGGER.warn("Failed spawning Arnis entity in chunk {}: {}", worldChunkPos, e.getMessage());
                    }
                }
            } else if (!newEntities.isEmpty()) {
                // Write unloaded entity chunks directly to EntityStorage's async SimpleRegionStorage
                // without adding region tickets that force-load thousands of chunks into RAM.
                ListTag entitiesList = new ListTag();
                for (CompoundTag rawTag : newEntities) {
                    CompoundTag eTag = rawTag.copy();
                    prepareEntityTag(eTag, offsetX, offsetZ, mapIdRemap);
                    entitiesList.add(eTag);
                }
                CompoundTag chunkEntityTag = new CompoundTag();
                chunkEntityTag.putInt("DataVersion", dataVersion);
                chunkEntityTag.putIntArray("Position", new int[]{worldCx, worldCz});
                chunkEntityTag.put("Entities", entitiesList);
                diskWriter.writeUnloaded(worldChunkPos, chunkEntityTag);
                writtenDisk += entitiesList.size();
            } else if (clearExisting) {
                diskWriter.clearUnloaded(worldChunkPos);
            }
        }

        if (spawnedLive > 0 || writtenDisk > 0) {
            LOGGER.info("Imported {} Arnis entity/signage object(s) ({} live, {} unloaded to disk) across {} chunk(s)",
                    spawnedLive + writtenDisk, spawnedLive, writtenDisk, targetLocalChunks.size());
        }
        return spawnedLive + writtenDisk;
    }

    public static void clearZoneEntities(ServerLevel level, GeoZone zone) {
        if (level == null || zone == null) return;
        List<WorldGeoConfig.BlockBounds> bounds = zone.worldBounds();
        if (bounds.isEmpty()) return;

        EntityDiskWriter diskWriter = resolveDiskWriter(level);
        Set<Long> visited = new HashSet<>();
        for (WorldGeoConfig.BlockBounds b : bounds) {
            int minCx = Math.floorDiv(b.minX(), 16);
            int maxCx = Math.floorDiv(b.maxX(), 16);
            int minCz = Math.floorDiv(b.minZ(), 16);
            int maxCz = Math.floorDiv(b.maxZ(), 16);
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    ChunkPos pos = new ChunkPos(cx, cz);
                    long key = pos.pack();
                    if (!visited.add(key)) continue;
                    boolean loaded = level.areEntitiesLoaded(key)
                            || level.getChunkSource().getChunkNow(cx, cz) != null;
                    if (loaded || diskWriter == null) {
                        clearDecorativeEntities(level, cx << 4, cz << 4);
                    } else {
                        diskWriter.clearUnloaded(pos);
                    }
                }
            }
        }
    }

    private record EntityDiskWriter(SimpleRegionStorage storage, LongSet emptyChunks) {
        void writeUnloaded(ChunkPos pos, CompoundTag tag) {
            if (emptyChunks != null) {
                emptyChunks.remove(pos.pack());
            }
            storage.write(pos, tag);
        }

        void clearUnloaded(ChunkPos pos) {
            if (emptyChunks != null) {
                emptyChunks.add(pos.pack());
            }
            storage.write(pos, (CompoundTag) null);
        }
    }

    private static EntityDiskWriter resolveDiskWriter(ServerLevel level) {
        if (ENTITY_MANAGER_FIELD == null || PERMANENT_STORAGE_FIELD == null || SIMPLE_REGION_STORAGE_FIELD == null) {
            return null;
        }
        try {
            Object mgr = ENTITY_MANAGER_FIELD.get(level);
            if (!(mgr instanceof PersistentEntitySectionManager<?>)) return null;
            Object perm = PERMANENT_STORAGE_FIELD.get(mgr);
            if (!(perm instanceof EntityStorage es)) return null;
            Object srs = SIMPLE_REGION_STORAGE_FIELD.get(es);
            if (!(srs instanceof SimpleRegionStorage storage)) return null;
            LongSet empty = EMPTY_CHUNKS_FIELD != null && EMPTY_CHUNKS_FIELD.get(es) instanceof LongSet ls ? ls : null;
            return new EntityDiskWriter(storage, empty);
        } catch (Exception e) {
            LOGGER.warn("Failed resolving EntityStorage writer: {}", e.getMessage());
            return null;
        }
    }

    private static void clearDecorativeEntities(ServerLevel level, int minX, int minZ) {
        AABB box = new AABB(minX, level.getMinY(), minZ, minX + 16, level.getMaxY(), minZ + 16);
        List<Entity> existing = level.getEntities((Entity) null, box,
                e -> e instanceof HangingEntity || e instanceof Display);
        for (Entity e : existing) {
            e.discard();
        }
    }

    static void prepareEntityTag(CompoundTag tag, int offsetX, int offsetZ, Map<Integer, Integer> mapIdRemap) {
        tag.remove("UUID");
        if (offsetX != 0 || offsetZ != 0) {
            tag.getList("Pos").ifPresent(pos -> {
                if (pos.size() == 3) {
                    pos.set(0, DoubleTag.valueOf(pos.getDoubleOr(0, 0.0) + offsetX));
                    pos.set(2, DoubleTag.valueOf(pos.getDoubleOr(2, 0.0) + offsetZ));
                }
            });
            tag.getInt("TileX").ifPresent(x -> tag.putInt("TileX", x + offsetX));
            tag.getInt("TileZ").ifPresent(z -> tag.putInt("TileZ", z + offsetZ));
            tag.getIntArray("block_pos").ifPresentOrElse(bp -> {
                if (bp.length == 3) {
                    tag.putIntArray("block_pos", new int[]{bp[0] + offsetX, bp[1], bp[2] + offsetZ});
                }
            }, () -> tag.getList("block_pos").ifPresent(bp -> {
                if (bp.size() == 3) {
                    bp.set(0, IntTag.valueOf(bp.getIntOr(0, 0) + offsetX));
                    bp.set(2, IntTag.valueOf(bp.getIntOr(2, 0) + offsetZ));
                }
            }));
        }
        if (mapIdRemap != null && !mapIdRemap.isEmpty()) {
            tag.getCompound("Item").ifPresent(item -> {
                item.getCompound("components").ifPresent(comps -> {
                    for (String key : new String[]{"minecraft:map_id", "map_id"}) {
                        comps.getInt(key).ifPresent(id -> {
                            Integer mapped = mapIdRemap.get(id);
                            if (mapped != null) comps.putInt(key, mapped);
                        });
                    }
                });
                item.getCompound("tag").ifPresent(legacyTag ->
                        legacyTag.getInt("map").ifPresent(id -> {
                            Integer mapped = mapIdRemap.get(id);
                            if (mapped != null) legacyTag.putInt("map", mapped);
                        }));
            });
        }
    }
}
