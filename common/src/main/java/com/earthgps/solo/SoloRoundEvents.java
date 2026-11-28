package com.earthgps.solo;

import com.earthgps.game.MatchLobby;
import com.earthgps.http.OpenMeteoClient;
import com.earthgps.net.SoloRoundPayloads.SoloEvent;
import com.earthgps.util.ServerMc;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;

import java.time.Instant;
import java.util.List;
import java.util.Random;

public final class SoloRoundEvents {
    private static final int WEATHER_DURATION_TICKS = 120_000;
    private static final long APOCALYPSE_DUSK_TICKS = 13_200L;

    public record PreparedEvents(int activeMask, OpenMeteoClient.Snapshot meteo, boolean forceWinter, boolean postApocalyptic) {
        public static final PreparedEvents NONE = new PreparedEvents(0, null, false, false);

        public PreparedEvents(int activeMask, OpenMeteoClient.Snapshot meteo, boolean forceWinter) {
            this(activeMask, meteo, forceWinter, false);
        }
    }

    private SoloRoundEvents() {}

    public static int rollEvents(int enabledMask, long pointSeed) {
        return rollEvents(SoloEvent.chancesFromMask(enabledMask), pointSeed);
    }

    public static int rollEvents(List<Integer> chances, long pointSeed) {
        List<Integer> norm = SoloEvent.normalizeChances(chances);
        Random rng = new Random(pointSeed ^ 0x517CC1B727220A95L);
        int active = 0;
        for (SoloEvent event : SoloEvent.values()) {
            int chance = SoloEvent.chanceOf(norm, event);
            if (chance > 0 && rng.nextInt(100) < chance) {
                active |= event.bit();
            }
        }
        return active;
    }

    static PreparedEvents prepare(OpenMeteoClient meteoClient, List<Integer> chances, long pointSeed, double lat, double lon) {
        int rolled = rollEvents(chances, pointSeed);
        if (rolled == 0) return PreparedEvents.NONE;

        boolean needMeteo = SoloEvent.REAL_TIME.enabledIn(rolled) || SoloEvent.REAL_WEATHER.enabledIn(rolled);
        OpenMeteoClient.Snapshot snap = (needMeteo && meteoClient != null) ? meteoClient.fetch(lat, lon) : null;
        if (snap == null) {
            rolled &= ~(SoloEvent.REAL_TIME.bit() | SoloEvent.REAL_WEATHER.bit());
        }
        if (rolled == 0) return PreparedEvents.NONE;

        boolean winter = SoloEvent.REAL_WEATHER.enabledIn(rolled) && snap != null && snap.hasSnow();
        boolean postApoc = SoloEvent.ZOMBIE_APOCALYPSE.enabledIn(rolled);
        return new PreparedEvents(rolled, snap, winter, postApoc);
    }

    static boolean applyOnRoundStart(ServerLevel level, PreparedEvents prepared) {
        resetWorld(level);
        if (prepared == null || prepared.activeMask() == 0) {
            return false;
        }
        OpenMeteoClient.Snapshot snap = prepared.meteo();
        boolean nightLantern = false;
        boolean realTimeApplied = false;

        if (SoloEvent.REAL_TIME.enabledIn(prepared.activeMask()) && snap != null) {
            long localSec = Math.floorMod(Instant.now().getEpochSecond() + snap.utcOffsetSeconds(), 86_400L);
            int ticks = OpenMeteoClient.realTimeToMinecraftTicks(localSec / 60.0, snap.sunriseMin(), snap.sunsetMin());
            long current = ServerMc.dayTime(level);
            long dayBase = current - Math.floorMod(current, 24_000L);
            ServerMc.setDayTime(level, dayBase + ticks);
            nightLantern = ticks >= 12_200 && ticks <= 23_400;
            realTimeApplied = true;
        }

        if (SoloEvent.ZOMBIE_APOCALYPSE.enabledIn(prepared.activeMask())) {
            nightLantern = true;
            if (!realTimeApplied) {
                long current = ServerMc.dayTime(level);
                long dayBase = current - Math.floorMod(current, 24_000L);
                ServerMc.setDayTime(level, dayBase + APOCALYPSE_DUSK_TICKS);
            }
            if (level.getServer() != null) {
                level.getServer().setDifficulty(Difficulty.NORMAL, true);
            }
        }

        if (SoloEvent.REAL_WEATHER.enabledIn(prepared.activeMask()) && snap != null) {
            int mode = snap.weatherMode();
            if (mode == 2) {
                ServerMc.setWeather(level, 0, WEATHER_DURATION_TICKS, true, true);
                level.setRainLevel(1.0f);
                level.setThunderLevel(1.0f);
            } else if (mode == 1) {
                ServerMc.setWeather(level, 0, WEATHER_DURATION_TICKS, true, false);
                level.setRainLevel(1.0f);
                level.setThunderLevel(0.0f);
            }
        }
        return nightLantern;
    }

    static void resetWorld(ServerLevel level) {
        if (level == null) return;
        SoloApocalypseController.clearApocMobs(level);
        if (level.getServer() != null) {
            level.getServer().setDifficulty(Difficulty.PEACEFUL, true);
        }
        ServerMc.setDayTime(level, MatchLobby.LOBBY_TIME);
        ServerMc.setWeather(level, 0, 0, false, false);
        level.setRainLevel(0.0f);
        level.setThunderLevel(0.0f);
    }
}
