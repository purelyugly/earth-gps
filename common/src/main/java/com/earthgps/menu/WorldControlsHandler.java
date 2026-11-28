package com.earthgps.menu;

import com.earthgps.i18n.ModMessages;
import com.earthgps.nav.RealWorldSyncService;
import com.earthgps.net.HubActionPayload;
import com.earthgps.net.HubStatePayload;
import com.earthgps.net.ServerNotifier;
import com.earthgps.net.ToastNotifyPayload.Kind;
import com.earthgps.util.ServerMc;
import net.minecraft.ChatFormatting;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.gamerules.GameRules;

import java.util.ArrayList;
import java.util.List;

final class WorldControlsHandler {
    private static final float BASE_FLY_SPEED = 0.05f;
    private static final int WEATHER_TICKS = 120_000;

    enum Outcome {
        NONE,
        PERSONAL,
        GLOBAL
    }

    private WorldControlsHandler() {}

    static HubStatePayload.WorldControlState captureState(
            ServerPlayer player, RealWorldSyncService sync, String lang
    ) {
        ServerLevel overworld = ServerMc.serverOf(player).overworld();
        GameRules rules = overworld.getGameRules();
        int dayTime = (int) Math.floorMod(ServerMc.dayTime(overworld), 24_000L);
        boolean timeLocked = !rules.get(GameRules.ADVANCE_TIME);
        var weatherData = overworld.getWeatherData();
        int weather = weatherData.isThundering() ? 2 : weatherData.isRaining() ? 1 : 0;
        boolean weatherLocked = !rules.get(GameRules.ADVANCE_WEATHER);
        boolean realTime = sync.isRealTimeEnabled();
        boolean realWeather = sync.isRealWeatherEnabled();
        boolean farFromSource = sync.isFarFromSource(player);
        String summary = sync.formatSourceSummary(lang);
        boolean mobSpawning = rules.get(GameRules.SPAWN_MOBS);
        int difficulty = overworld.getDifficulty().getId();
        boolean fireProtected = rules.get(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER) <= 0;
        int flyTenths = Math.clamp(Math.round((player.getAbilities().getFlyingSpeed() / BASE_FLY_SPEED) * 10.0f), 10, 300);
        boolean nightVision = player.hasEffect(MobEffects.NIGHT_VISION);
        return new HubStatePayload.WorldControlState(
                dayTime, timeLocked, weather, weatherLocked,
                realTime, realWeather, farFromSource, summary,
                mobSpawning, difficulty, fireProtected, flyTenths, nightVision
        );
    }

    static Outcome handleAction(
            ServerPlayer player, HubActionPayload payload, RealWorldSyncService sync, ModMessages msg, String lang
    ) {
        MinecraftServer server = ServerMc.serverOf(player);
        ServerLevel overworld = server.overworld();
        GameRules rules = overworld.getGameRules();

        switch (payload.action()) {
            case WORLD_SET_TIME -> {
                sync.disableRealTime(server);
                long target = Math.floorMod(payload.intArg(), 24_000L);
                long current = ServerMc.dayTime(overworld);
                long dayBase = current - Math.floorMod(current, 24_000L);
                ServerMc.setDayTime(overworld, dayBase + target);
                return Outcome.GLOBAL;
            }
            case WORLD_TOGGLE_TIME_LOCK -> {
                if (sync.isRealTimeEnabled()) {
                    sync.disableRealTime(server);
                    rules.set(GameRules.ADVANCE_TIME, false, server);
                } else {
                    rules.set(GameRules.ADVANCE_TIME, !rules.get(GameRules.ADVANCE_TIME), server);
                }
                return Outcome.GLOBAL;
            }
            case WORLD_TOGGLE_REAL_TIME -> {
                return sync.toggleRealTime(player) ? Outcome.GLOBAL : Outcome.NONE;
            }
            case WORLD_SET_WEATHER -> {
                sync.disableRealWeather(server);
                int mode = payload.intArg();
                if (mode == 1) {
                    ServerMc.setWeather(overworld, 0, WEATHER_TICKS, true, false);
                } else if (mode == 2) {
                    ServerMc.setWeather(overworld, 0, WEATHER_TICKS, true, true);
                } else {
                    ServerMc.setWeather(overworld, WEATHER_TICKS, 0, false, false);
                }
                return Outcome.GLOBAL;
            }
            case WORLD_TOGGLE_WEATHER_LOCK -> {
                if (sync.isRealWeatherEnabled()) {
                    sync.disableRealWeather(server);
                    rules.set(GameRules.ADVANCE_WEATHER, false, server);
                } else {
                    rules.set(GameRules.ADVANCE_WEATHER, !rules.get(GameRules.ADVANCE_WEATHER), server);
                }
                return Outcome.GLOBAL;
            }
            case WORLD_TOGGLE_REAL_WEATHER -> {
                return sync.toggleRealWeather(player) ? Outcome.GLOBAL : Outcome.NONE;
            }
            case WORLD_TOGGLE_MOB_SPAWN -> {
                rules.set(GameRules.SPAWN_MOBS, !rules.get(GameRules.SPAWN_MOBS), server);
                return Outcome.GLOBAL;
            }
            case WORLD_CLEAR_MOBS -> {
                List<Mob> toRemove = new ArrayList<>();
                for (Entity e : overworld.getAllEntities()) {
                    if (e instanceof Mob mob && !mob.isRemoved()) {
                        toRemove.add(mob);
                    }
                }
                for (Mob mob : toRemove) {
                    mob.discard();
                }
                ServerNotifier.notifyOrChatPlayer(player, Kind.SUCCESS, "world",
                        msg.styled(lang, "earthgps.world_ctrl.mobs_cleared",
                                ChatFormatting.GRAY, ChatFormatting.WHITE, String.valueOf(toRemove.size())));
                return Outcome.GLOBAL;
            }
            case WORLD_CYCLE_DIFFICULTY -> {
                Difficulty cur = overworld.getDifficulty();
                Difficulty next = Difficulty.byId((cur.getId() + 1) % 4);
                server.setDifficulty(next, true);
                return Outcome.GLOBAL;
            }
            case WORLD_TOGGLE_FIRE_PROTECT -> {
                boolean currentlyProtected = rules.get(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER) <= 0;
                rules.set(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, currentlyProtected ? 128 : 0, server);
                return Outcome.GLOBAL;
            }
            case WORLD_SET_FLY_SPEED -> {
                int tenths = Math.clamp(payload.intArg(), 10, 300);
                player.getAbilities().setFlyingSpeed(BASE_FLY_SPEED * (tenths / 10.0f));
                player.onUpdateAbilities();
                return Outcome.PERSONAL;
            }
            case WORLD_TOGGLE_NIGHT_VISION -> {
                if (player.hasEffect(MobEffects.NIGHT_VISION)) {
                    player.removeEffect(MobEffects.NIGHT_VISION);
                } else {
                    player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, -1, 0, false, false, false));
                }
                return Outcome.PERSONAL;
            }
            default -> {
                return Outcome.NONE;
            }
        }
    }
}
