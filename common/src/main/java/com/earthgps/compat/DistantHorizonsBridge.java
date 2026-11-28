package com.earthgps.compat;

import com.earthgps.game.MatchLobby;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;

/**
 * Optional reflection bridge to Distant Horizons' public API.
 * Keeps zero compile-time or runtime dependency on Distant Horizons while:
 * 1) suppressing DH's rough-surface void/water generator on EarthGPS worlds (including legacy saves), and
 * 2) pushing Arnis-imported chunks straight into DH's LOD repository so cities appear immediately at long range.
 */
public final class DistantHorizonsBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger(DistantHorizonsBridge.class);
    private static final Set<ServerLevel> REGISTERED_LEVELS =
            Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<>()));

    private static volatile Boolean available;
    private static volatile Method getServerLevelWrapper;
    private static volatile Method registerWorldGenOverride;
    private static volatile Method overwriteChunkDataAsync;
    private static volatile Field terrainRepoField;
    private static volatile Object apiChunksReturnType;

    private DistantHorizonsBridge() {}

    public static boolean isLoaded() {
        Boolean cached = available;
        if (cached != null) return cached;
        synchronized (DistantHorizonsBridge.class) {
            if (available != null) return available;
            try {
                Class<?> dhApi = Class.forName("com.seibel.distanthorizons.api.DhApi");
                Class<?> dhDelayed = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed");
                Class<?> serverWrapperCls = Class.forName("com.seibel.distanthorizons.common.wrappers.world.ServerLevelWrapper");
                Class<?> levelWrapperIface = Class.forName("com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper");
                Class<?> worldGenIface = Class.forName("com.seibel.distanthorizons.api.interfaces.override.worldGenerator.IDhApiWorldGenerator");
                Class<?> overrideRegIface = Class.forName("com.seibel.distanthorizons.api.interfaces.override.worldGenerator.IDhApiWorldGeneratorOverrideRegister");
                Class<?> terrainRepoIface = Class.forName("com.seibel.distanthorizons.api.interfaces.data.IDhApiTerrainDataRepo");
                Class<?> returnTypeEnum = Class.forName("com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGeneratorReturnType");

                getServerLevelWrapper = serverWrapperCls.getMethod("getWrapper", ServerLevel.class);
                registerWorldGenOverride = overrideRegIface.getMethod("registerWorldGeneratorOverride", levelWrapperIface, worldGenIface);
                overwriteChunkDataAsync = terrainRepoIface.getMethod("overwriteChunkDataAsync", levelWrapperIface, Object[].class);
                terrainRepoField = dhDelayed.getField("terrainRepo");
                apiChunksReturnType = Enum.valueOf(returnTypeEnum.asSubclass(Enum.class), "API_CHUNKS");

                // Ensure DhApi.worldGenOverrides exists
                dhApi.getField("worldGenOverrides").get(null);
                available = true;
            } catch (Throwable ignored) {
                available = false;
            }
            return available;
        }
    }

    public static void onOverworldStarted(ServerLevel overworld) {
        onLevelLoad(overworld);
    }

    public static void onLevelLoad(ServerLevel level) {
        if (level == null || !MatchLobby.isEarthWorld(level) || !isLoaded()) return;
        if (!REGISTERED_LEVELS.add(level)) return;
        try {
            Object levelWrapper = getServerLevelWrapper.invoke(null, level);
            if (levelWrapper == null) return;
            Class<?> dhApi = Class.forName("com.seibel.distanthorizons.api.DhApi");
            Object overrideReg = dhApi.getField("worldGenOverrides").get(null);
            if (overrideReg == null) return;

            Class<?> worldGenIface = Class.forName("com.seibel.distanthorizons.api.interfaces.override.worldGenerator.IDhApiWorldGenerator");
            Object noOpGen = Proxy.newProxyInstance(
                    DistantHorizonsBridge.class.getClassLoader(),
                    new Class<?>[]{worldGenIface},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getPriority" -> 500;
                        case "getSmallestDataDetailLevel", "getLargestDataDetailLevel" -> (byte) 0;
                        case "runApiValidation" -> false;
                        case "getReturnType" -> apiChunksReturnType;
                        case "generateChunks", "generateApiChunks", "generateLod" -> CompletableFuture.completedFuture(null);
                        case "preGeneratorTaskStart", "close" -> null;
                        case "toString" -> "EarthGpsNoOpDhWorldGenerator";
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> args != null && args.length == 1 && proxy == args[0];
                        default -> null;
                    }
            );
            registerWorldGenOverride.invoke(overrideReg, levelWrapper, noOpGen);
            restartWorldGenQueueIfRunning(levelWrapper);
            LOGGER.info("Registered Distant Horizons void-safe generator override for EarthGPS overworld");
        } catch (Throwable t) {
            LOGGER.debug("Failed registering Distant Horizons generator override: {}", t.toString());
        }
    }

    private static void restartWorldGenQueueIfRunning(Object levelWrapper) {
        try {
            Class<?> sharedApiCls = Class.forName("com.seibel.distanthorizons.core.api.internal.SharedApi");
            Object dhWorld = sharedApiCls.getMethod("getAbstractDhWorld").invoke(null);
            if (dhWorld == null) return;

            Class<?> iLevelWrapperCls = Class.forName("com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper");
            if (!iLevelWrapperCls.isInstance(levelWrapper)) return;

            Object dhLevel = dhWorld.getClass().getMethod("getLevel", iLevelWrapperCls).invoke(dhWorld, levelWrapper);
            if (dhLevel == null) return;

            Object serverside = dhLevel.getClass().getField("serverside").get(dhLevel);
            if (serverside == null) return;

            Object lodRequestModule = serverside.getClass().getField("lodRequestModule").get(serverside);
            if (lodRequestModule == null) return;

            boolean running = (Boolean) lodRequestModule.getClass().getMethod("isWorldGenRunning").invoke(lodRequestModule);
            if (!running) return;

            Object fullDataProvider = dhLevel.getClass().getMethod("getFullDataProvider").invoke(dhLevel);
            if (fullDataProvider == null) return;

            Class<?> genProviderCls = Class.forName("com.seibel.distanthorizons.core.file.fullDatafile.GeneratedFullDataSourceProvider");
            lodRequestModule.getClass().getMethod("stopWorldGen", genProviderCls).invoke(lodRequestModule, fullDataProvider);
        } catch (Throwable ignored) {
        }
    }

    public static void pushChunk(ServerLevel level, ChunkAccess chunk) {
        if (level == null || chunk == null || !isLoaded()) return;
        try {
            Object repo = terrainRepoField.get(null);
            if (repo == null) return;
            Object levelWrapper = getServerLevelWrapper.invoke(null, level);
            if (levelWrapper == null) return;
            overwriteChunkDataAsync.invoke(repo, levelWrapper, new Object[]{chunk, level});
        } catch (Throwable ignored) {
            // DH world might not be open yet during early startup; safe to ignore.
        }
    }
}
