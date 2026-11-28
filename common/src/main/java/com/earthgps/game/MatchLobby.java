package com.earthgps.game;

import com.earthgps.util.ServerMc;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;

public final class MatchLobby {
    private static final ResourceKey<DimensionType> EARTH_TYPE = ResourceKey.create(
            Registries.DIMENSION_TYPE, Identifier.fromNamespaceAndPath("earthgps", "overworld_tall"));
    public static final int FLOOR = LobbyStructure.FLOOR;
    public static final long LOBBY_TIME = 1200L;

    private static Level clientModeLevel;
    private static EarthWorldMode clientWorldMode = EarthWorldMode.UNDECIDED;
    private static boolean clientCanChooseMode;

    private MatchLobby() {}

    public static void setClientMode(Level level, EarthWorldMode mode, boolean canChoose) {
        clientModeLevel = level;
        clientWorldMode = mode == null ? EarthWorldMode.UNDECIDED : mode;
        clientCanChooseMode = canChoose;
    }

    public static void clearClientMode() {
        clientModeLevel = null;
        clientWorldMode = EarthWorldMode.UNDECIDED;
        clientCanChooseMode = false;
    }

    public static boolean clientCanChooseMode() {
        return clientCanChooseMode;
    }

    public static boolean isEarthWorld(Level level) {
        return level != null && level.dimension() == Level.OVERWORLD && level.dimensionTypeRegistration().is(EARTH_TYPE);
    }

    public static EarthWorldMode modeOf(Level level) {
        if (!isEarthWorld(level)) return EarthWorldMode.EXPLORE;
        if (level instanceof ServerLevel sl) {
            return EarthWorldModeData.get(sl).mode();
        }
        return clientModeLevel == level ? clientWorldMode : EarthWorldMode.UNDECIDED;
    }

    public static boolean contains(Level level) {
        return isEarthWorld(level) && modeOf(level) == EarthWorldMode.GAME;
    }

    public static boolean isUndecided(Level level) {
        return isEarthWorld(level) && modeOf(level) == EarthWorldMode.UNDECIDED;
    }

    public static boolean isExploreWorld(Level level) {
        return isEarthWorld(level) && modeOf(level) == EarthWorldMode.EXPLORE;
    }

    public static boolean hasLobbyPlatform(Level level) {
        return isEarthWorld(level)
                && level.getBlockState(new BlockPos(0, FLOOR + 1, 0)).is(Blocks.CARTOGRAPHY_TABLE);
    }

    public static boolean hasExploreLobby(Level level) {
        return (isExploreWorld(level) || isUndecided(level)) && hasLobbyPlatform(level);
    }

    public static boolean isActiveLobbyTable(Level level, BlockPos pos) {
        return isEarthWorld(level) && hasLobbyPlatform(level) && isLobbyTable(pos);
    }

    /** True when the block belongs to the central interactive Cartographer's Pedestal. */
    public static boolean isLobbyTable(BlockPos pos) {
        if (pos == null) return false;
        return Math.abs(pos.getX()) <= 1
                && Math.abs(pos.getZ()) <= 1
                && pos.getY() >= FLOOR
                && pos.getY() <= FLOOR + 2;
    }

    public static void applyDefaultSafetyRules(ServerLevel level) {
        var server = level.getServer();
        server.setDifficulty(Difficulty.PEACEFUL, true);
        var rules = level.getGameRules();
        rules.set(GameRules.SPAWN_MOBS, false, server);
        rules.set(GameRules.SPAWN_PATROLS, false, server);
        rules.set(GameRules.SPAWN_WANDERING_TRADERS, false, server);
        rules.set(GameRules.SPAWN_PHANTOMS, false, server);
        var loadedMobs = new ArrayList<Mob>();
        for (var entity : level.getAllEntities()) {
            if (entity instanceof Mob mob) loadedMobs.add(mob);
        }
        loadedMobs.forEach(Mob::discard);
    }

    public static void prepare(ServerLevel level) {
        if (!contains(level)) return;
        applyDefaultSafetyRules(level);
        var server = level.getServer();
        var rules = level.getGameRules();
        rules.set(GameRules.ADVANCE_TIME, false, server);
        rules.set(GameRules.ADVANCE_WEATHER, false, server);
        ServerMc.setDayTime(level, LOBBY_TIME);
        ServerMc.setWeather(level, 0, 0, false, false);
        level.setRainLevel(0);
        level.setThunderLevel(0);
        resetWorldBorder(level);

        LobbyStructure.build(level);
        LobbyGlobe.resetForPrepare(level);
        AABB lobbyBox = new AABB(-20, FLOOR - 12, -20, 20, FLOOR + 18, 20);
        level.getEntities((Entity) null, lobbyBox, e -> e instanceof ItemEntity).forEach(Entity::discard);
        ServerMc.setDefaultSpawn(level, new BlockPos(0, FLOOR + 1, 7), 180.0f);
    }

    public static void prepareExploreLobby(ServerLevel level) {
        if (!isEarthWorld(level) || contains(level)) return;
        LobbyStructure.build(level);
        LobbyGlobe.resetForPrepare(level);
        AABB lobbyBox = new AABB(-20, FLOOR - 12, -20, 20, FLOOR + 18, 20);
        level.getEntities((Entity) null, lobbyBox, e -> e instanceof ItemEntity).forEach(Entity::discard);
        ServerMc.setDefaultSpawn(level, new BlockPos(0, FLOOR + 1, 7), 180.0f);
    }

    public static void tick(ServerLevel level) {
        LobbyGlobe.tick(level);
    }

    public static void enter(ServerPlayer player) {
        player.setGameMode(GameType.ADVENTURE);
        returnToSpawn(player);
    }

    public static void returnToSpawn(ServerPlayer player) {
        ServerMc.teleport(player, ServerMc.serverOf(player).overworld(), 0.5, FLOOR + 1, 7.5, 180.0f, -5.0f);
        player.setDeltaMovement(0, 0, 0);
        player.fallDistance = 0;
    }

    public static void applyArenaWorldBorder(ServerLevel level, double centerX, double centerZ, double size) {
        if (level == null) return;
        var border = level.getWorldBorder();
        border.setCenter(centerX, centerZ);
        border.setSize(Math.max(16.0, size));
        border.setWarningBlocks(0);
        border.setWarningTime(0);
        border.setDamagePerBlock(0.0);
    }

    public static void resetWorldBorder(ServerLevel level) {
        if (level == null) return;
        var border = level.getWorldBorder();
        border.setCenter(0.0, 0.0);
        border.setSize(59_999_968.0);
        border.setWarningBlocks(5);
        border.setWarningTime(15);
        border.setDamagePerBlock(0.2);
    }
}
