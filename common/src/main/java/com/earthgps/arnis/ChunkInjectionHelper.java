package com.earthgps.arnis;

import com.earthgps.compat.DistantHorizonsBridge;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.levelgen.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

final class ChunkInjectionHelper {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChunkInjectionHelper.class);
    private static final int LIGHT_ARRAY_LEN = 2048;
    private static final TicketType IMPORT_TICKET = new TicketType(200L, TicketType.FLAG_LOADING);
    private static final Field UPDATING_CHUNK_MAP_FIELD;
    private static final Field VISIBLE_CHUNK_MAP_FIELD;
    private static final Field PENDING_UNLOADS_FIELD;

    static {
        UPDATING_CHUNK_MAP_FIELD = findChunkMapField("updatingChunkMap");
        VISIBLE_CHUNK_MAP_FIELD = findChunkMapField("visibleChunkMap");
        PENDING_UNLOADS_FIELD = findChunkMapField("pendingUnloads");
    }

    private static final EnumSet<Heightmap.Types> ALL_HEIGHTMAPS = EnumSet.of(
            Heightmap.Types.WORLD_SURFACE,
            Heightmap.Types.OCEAN_FLOOR,
            Heightmap.Types.MOTION_BLOCKING,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES
    );

    private ChunkInjectionHelper() {}

    private static Field findChunkMapField(String name) {
        try {
            Field f = ChunkMap.class.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (Exception e) {
            LOGGER.warn("Unable to reflect ChunkMap.{}: {}", name, e.getMessage());
            return null;
        }
    }

    static void shiftChunkNbt(CompoundTag tag, int chunkOffsetX, int chunkOffsetZ, int blockOffsetX, int blockOffsetZ) {
        if (tag.getString("Status").isEmpty()) {
            tag.putString("Status", "minecraft:full");
        }
        if (chunkOffsetX == 0 && chunkOffsetZ == 0 && blockOffsetX == 0 && blockOffsetZ == 0) {
            return;
        }
        tag.getInt("xPos").ifPresent(x -> tag.putInt("xPos", x + chunkOffsetX));
        tag.getInt("zPos").ifPresent(z -> tag.putInt("zPos", z + chunkOffsetZ));
        tag.getList("block_entities").ifPresent(list -> {
            for (int i = 0; i < list.size(); i++) {
                list.getCompound(i).ifPresent(be -> {
                    be.getInt("x").ifPresent(x -> be.putInt("x", x + blockOffsetX));
                    be.getInt("z").ifPresent(z -> be.putInt("z", z + blockOffsetZ));
                });
            }
        });
        shiftTickList(tag, "block_ticks", blockOffsetX, blockOffsetZ);
        shiftTickList(tag, "fluid_ticks", blockOffsetX, blockOffsetZ);
    }

    private static void shiftTickList(CompoundTag tag, String key, int blockOffsetX, int blockOffsetZ) {
        tag.getList(key).ifPresent(ticks -> {
            for (int i = 0; i < ticks.size(); i++) {
                ticks.getCompound(i).ifPresent(t -> {
                    t.getInt("x").ifPresent(x -> t.putInt("x", x + blockOffsetX));
                    t.getInt("z").ifPresent(z -> t.putInt("z", z + blockOffsetZ));
                });
            }
        });
    }

    static LevelChunk getLoadedChunk(ServerLevel level, ChunkPos pos) {
        return level.getChunkSource().getChunkNow(pos.x(), pos.z());
    }

    static boolean isTrackedInMemory(ServerLevel level, ChunkPos pos) {
        long key = pos.pack();
        ChunkMap cm = level.getChunkSource().chunkMap;
        if (cm.getUpdatingChunkIfPresent(key) != null) {
            return true;
        }
        if ((UPDATING_CHUNK_MAP_FIELD != null && mapContainsKey(UPDATING_CHUNK_MAP_FIELD, cm, key))
                || (VISIBLE_CHUNK_MAP_FIELD != null && mapContainsKey(VISIBLE_CHUNK_MAP_FIELD, cm, key))
                || (PENDING_UNLOADS_FIELD != null && mapContainsKey(PENDING_UNLOADS_FIELD, cm, key))) {
            return true;
        }
        return level.getChunkSource().getChunk(pos.x(), pos.z(), ChunkStatus.EMPTY, false) != null;
    }

    private static boolean mapContainsKey(Field field, ChunkMap cm, long key) {
        try {
            Object val = field.get(cm);
            return val instanceof Long2ObjectMap<?> map && map.containsKey(key);
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * Stages an in-memory/unloading chunk for non-blocking promotion to FULL so its existing
     * ProtoChunk or pending unload cannot overwrite the imported NBT on disk.
     */
    static void stagePromotionTicket(ServerLevel level, ChunkPos pos, CompoundTag nbt) {
        level.getChunkSource().addTicketWithRadius(IMPORT_TICKET, pos, 0);
    }

    static CompletableFuture<Void> completePromotionAndInject(
            ServerLevel level, RegionStorageInfo storageInfo, ChunkPos pos, CompoundTag nbt
    ) {
        return level.getChunkSource().getChunkFuture(pos.x(), pos.z(), ChunkStatus.FULL, true)
                .thenComposeAsync(res -> {
                    ChunkAccess access = res != null ? res.orElse(null) : null;
                    LevelChunk lc = access instanceof LevelChunk full
                            ? full
                            : level.getChunkSource().getChunkNow(pos.x(), pos.z());
                    if (lc != null) {
                        return injectChunk(level, storageInfo, lc, nbt);
                    }
                    return writeUnloadedChunk(level, pos, nbt);
                }, level.getServer())
                .whenCompleteAsync((v, err) ->
                        level.getChunkSource().removeTicketWithRadius(IMPORT_TICKET, pos, 0),
                        level.getServer());
    }

    /**
     * Fast path for chunks completely absent from ChunkMap memory:
     * upgrades and writes the shifted Anvil NBT straight to Minecraft's async IOWorker.
     */
    static CompletableFuture<Void> writeUnloadedChunk(ServerLevel level, ChunkPos pos, CompoundTag nbt) {
        CompoundTag upgraded = level.getChunkSource().chunkMap.upgradeChunkTag(nbt, -1);
        return level.getChunkSource().chunkMap.write(pos, upgraded);
    }

    static CompletableFuture<Void> injectChunk(ServerLevel level, RegionStorageInfo storageInfo, LevelChunk dst, CompoundTag nbt) {
        ChunkPos pos = dst.getPos();
        CompoundTag upgraded = level.getChunkSource().chunkMap.upgradeChunkTag(nbt, -1);
        SerializableChunkData parsedData = SerializableChunkData.parse(
                level, PalettedContainerFactory.create(level.registryAccess()), upgraded);
        if (parsedData == null) {
            LOGGER.warn("Failed to parse staged chunk NBT at {}", pos);
            return CompletableFuture.completedFuture(null);
        }
        ChunkAccess parsed = parsedData.read(level, level.getPoiManager(), storageInfo, pos);

        dst.clearAllBlockEntities();

        LevelChunkSection[] srcSections = parsed.getSections();
        LevelChunkSection[] dstSections = dst.getSections();
        boolean[] wasAir = new boolean[dstSections.length];
        for (int i = 0; i < dstSections.length; i++) {
            wasAir[i] = dstSections[i].hasOnlyAir();
        }

        int count = Math.min(srcSections.length, dstSections.length);
        int highestSolidSecY = Integer.MIN_VALUE;
        for (int i = 0; i < count; i++) {
            dstSections[i] = srcSections[i];
            if (!dstSections[i].hasOnlyAir()) {
                highestSolidSecY = dst.getSectionYFromSectionIndex(i);
            }
        }

        upgraded.getList("block_entities").ifPresent(blockEntities -> {
            for (int i = 0; i < blockEntities.size(); i++) {
                blockEntities.getCompound(i).ifPresent(beTag -> {
                    BlockPos bePos = new BlockPos(beTag.getIntOr("x", 0), beTag.getIntOr("y", 0), beTag.getIntOr("z", 0));
                    BlockState state = dst.getBlockState(bePos);
                    BlockEntity be = BlockEntity.loadStatic(bePos, state, beTag, level.registryAccess());
                    if (be != null) {
                        dst.addAndRegisterBlockEntity(be);
                    }
                });
            }
        });

        Heightmap.primeHeightmaps(dst, ALL_HEIGHTMAPS);
        dst.initializeLightSources();

        ThreadedLevelLightEngine lightEngine = level.getChunkSource().getLightEngine();
        lightEngine.setLightEnabled(pos, true);
        lightEngine.retainData(pos, true);
        for (int i = 0; i < dstSections.length; i++) {
            boolean nowAir = dstSections[i].hasOnlyAir();
            if (wasAir[i] != nowAir) {
                int sectionY = dst.getSectionYFromSectionIndex(i);
                lightEngine.updateSectionStatus(SectionPos.of(pos.x(), sectionY, pos.z()), nowAir);
            }
        }

        boolean appliedBaked = applyBakedLightLayers(upgraded, pos, dst, dstSections, wasAir, highestSolidSecY, lightEngine);
        dst.setLightCorrect(appliedBaked);
        dst.markUnsaved();

        return lightEngine.lightChunk(dst, appliedBaked).thenRunAsync(() -> {
            broadcastToWatchers(level, dst);
            DistantHorizonsBridge.pushChunk(level, dst);
        }, level.getServer());
    }

    static void broadcastToWatchers(ServerLevel level, LevelChunk chunk) {
        List<ServerPlayer> watchers = level.getChunkSource().chunkMap.getPlayers(chunk.getPos(), false);
        if (watchers.isEmpty()) return;
        ClientboundLevelChunkWithLightPacket packet = new ClientboundLevelChunkWithLightPacket(
                chunk, level.getChunkSource().getLightEngine(), null, null);
        for (ServerPlayer player : watchers) {
            if (!player.hasDisconnected()) {
                player.connection.send(packet);
            }
        }
    }

    private static boolean applyBakedLightLayers(
            CompoundTag nbt, ChunkPos pos, LevelChunk dst, LevelChunkSection[] dstSections,
            boolean[] wasAir, int highestSolidSecY, ThreadedLevelLightEngine lightEngine
    ) {
        if (!nbt.getBooleanOr("isLightOn", false)) {
            return false;
        }
        ListTag list = nbt.getList("sections").orElse(null);
        if (list == null) {
            return false;
        }
        Map<Integer, CompoundTag> nbtSections = HashMap.newHashMap(list.size());
        for (int i = 0; i < list.size(); i++) {
            list.getCompound(i).ifPresent(sec ->
                    sec.getByte("Y").ifPresent(y -> nbtSections.put((int) y, sec)));
        }

        boolean anyApplied = false;
        for (int i = 0; i < dstSections.length; i++) {
            int secY = dst.getSectionYFromSectionIndex(i);
            CompoundTag secTag = nbtSections.get(secY);
            if (secTag != null) {
                SectionPos secPos = SectionPos.of(pos.x(), secY, pos.z());
                byte[] sky = secTag.getByteArray("SkyLight").orElse(null);
                byte[] block = secTag.getByteArray("BlockLight").orElse(null);
                if (sky != null && sky.length == LIGHT_ARRAY_LEN) {
                    lightEngine.queueSectionData(LightLayer.SKY, secPos, new DataLayer(sky));
                    anyApplied = true;
                }
                if (block != null && block.length == LIGHT_ARRAY_LEN) {
                    lightEngine.queueSectionData(LightLayer.BLOCK, secPos, new DataLayer(block));
                }
            } else if (!wasAir[i] || secY <= highestSolidSecY) {
                SectionPos secPos = SectionPos.of(pos.x(), secY, pos.z());
                if (secY <= highestSolidSecY) {
                    lightEngine.queueSectionData(LightLayer.SKY, secPos, new DataLayer(0));
                } else {
                    lightEngine.queueSectionData(LightLayer.SKY, secPos, new DataLayer(15));
                }
                if (!wasAir[i]) {
                    lightEngine.queueSectionData(LightLayer.BLOCK, secPos, new DataLayer(0));
                }
            }
        }
        return anyApplied;
    }
}
