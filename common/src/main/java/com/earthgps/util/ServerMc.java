package com.earthgps.util;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.level.saveddata.WeatherData;
import net.minecraft.world.level.storage.LevelData;

import java.util.Set;

public final class ServerMc {
    private ServerMc() {}

    public static MinecraftServer serverOf(ServerPlayer player) {
        return player == null ? null : player.level().getServer();
    }

    public static boolean hasOp(ServerPlayer player) {
        if (player == null) return false;
        return player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
                || isSingleplayerOwner(serverOf(player), player);
    }

    public static boolean hasOp(CommandSourceStack source) {
        if (source == null) return false;
        if (source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) return true;
        return source.getEntity() instanceof ServerPlayer player
                && isSingleplayerOwner(source.getServer(), player);
    }

    public static boolean isSingleplayerOwner(MinecraftServer server, ServerPlayer player) {
        return server != null && player != null && server.isSingleplayerOwner(player.nameAndId());
    }

    public static String playerName(ServerPlayer player) {
        return player.getGameProfile().name();
    }

    public static void teleport(ServerPlayer player, ServerLevel level,
                                double x, double y, double z, float yaw, float pitch) {
        player.teleportTo(level, x, y, z, Set.of(), yaw, pitch, true);
    }

    public static void setDefaultSpawn(ServerLevel level, BlockPos pos, float yaw) {
        level.setRespawnData(LevelData.RespawnData.of(level.dimension(), pos, yaw, 0.0f));
    }

    public static void playPlayerSound(ServerPlayer player, SoundEvent sound,
                                       SoundSource source, float volume, float pitch) {
        if (player == null || player.connection == null) return;
        player.connection.send(new ClientboundSoundPacket(
                BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound),
                source,
                player.getX(), player.getY(), player.getZ(),
                volume, pitch,
                player.getRandom().nextLong()
        ));
    }

    public static Holder<WorldClock> overworldClock(ServerLevel level) {
        return level.dimensionType().defaultClock().orElseGet(() ->
                level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD));
    }

    public static long dayTime(ServerLevel level) {
        return level.clockManager().getInstance(overworldClock(level)).totalTicks();
    }

    public static void setDayTime(ServerLevel level, long totalTicks) {
        level.clockManager().setTotalTicks(overworldClock(level), totalTicks);
    }

    public static void setWeather(ServerLevel level, int clearTicks, int rainTicks,
                                  boolean raining, boolean thundering) {
        WeatherData weather = level.getWeatherData();
        weather.setClearWeatherTime(clearTicks);
        weather.setRainTime(rainTicks);
        weather.setThunderTime(rainTicks);
        weather.setRaining(raining);
        weather.setThundering(thundering);
    }
}
