package com.earthgps.nav;

import com.earthgps.config.WorldGeoConfig;
import com.earthgps.geo.DistanceCalculator;
import com.earthgps.geo.MercatorProjection;
import com.earthgps.http.GeoCacheManager;
import com.earthgps.http.GeoHttpClient;
import com.earthgps.http.NominatimGeocoder;
import com.earthgps.http.OpenMeteoClient;
import com.earthgps.i18n.ModMessages;
import com.earthgps.util.ServerMc;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public final class RealWorldSyncService {
    private static final Logger LOGGER = LoggerFactory.getLogger(RealWorldSyncService.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String STATE_FILE = "earthgps_world_sync.json";
    private static final double SWITCH_CITY_METERS = 10_000.0;
    private static final int TIME_APPLY_INTERVAL_TICKS = 300;      // 15 s
    private static final int WEATHER_REFRESH_INTERVAL_TICKS = 12_000; // 10 min
    private static final int WEATHER_TICKS = 120_000;

    private static final class DiskState {
        boolean realTimeEnabled = false;
        boolean realWeatherEnabled = false;
        boolean hasSource = false;
        double sourceLat = 0.0;
        double sourceLon = 0.0;
        String sourceCity = "";
        int utcOffsetSeconds = 0;
        int sunriseMin = 360;
        int sunsetMin = 1080;
        int weatherMode = 0;
        boolean hasTemperature = false;
        double temperatureC = 0.0;
    }

    private final GeoHttpClient httpClient;
    private final WorldGeoConfig worldConfig;
    private final NominatimGeocoder geocoder;
    private final OpenMeteoClient meteo;
    private final ModMessages messages;
    private final AtomicInteger fetchSeq = new AtomicInteger(0);

    private Consumer<MinecraftServer> onStateChanged;

    private boolean realTimeEnabled = false;
    private boolean realWeatherEnabled = false;
    private boolean hasSource = false;
    private double sourceLat = 0.0;
    private double sourceLon = 0.0;
    private String sourceCity = "";
    private int utcOffsetSeconds = 0;
    private int sunriseMin = 360;
    private int sunsetMin = 1080;
    private int weatherMode = 0;
    private double temperatureC = Double.NaN;
    private boolean hasData = false;
    private boolean fetching = false;

    private int timeTickCounter = 0;
    private int refreshTickCounter = 0;

    public RealWorldSyncService(
            GeoHttpClient httpClient,
            WorldGeoConfig worldConfig,
            NominatimGeocoder geocoder,
            ModMessages messages
    ) {
        this.httpClient = httpClient;
        this.worldConfig = worldConfig;
        this.geocoder = geocoder;
        this.meteo = new OpenMeteoClient(httpClient);
        this.messages = messages;
    }

    public void setOnStateChanged(Consumer<MinecraftServer> listener) {
        this.onStateChanged = listener;
    }

    public boolean isRealTimeEnabled() {
        return realTimeEnabled;
    }

    public boolean isRealWeatherEnabled() {
        return realWeatherEnabled;
    }

    public void onServerStarted(MinecraftServer server) {
        load(server);
        timeTickCounter = 0;
        refreshTickCounter = 0;
        if ((realTimeEnabled || realWeatherEnabled) && hasSource) {
            if (realTimeEnabled && hasData) {
                applyRealTime(server);
            }
            if (realWeatherEnabled && hasData) {
                applyRealWeather(server);
            }
            triggerAsyncRefresh(server, "ru", false);
        }
    }

    public void clearState() {
        fetchSeq.incrementAndGet();
        realTimeEnabled = false;
        realWeatherEnabled = false;
        hasSource = false;
        sourceLat = 0.0;
        sourceLon = 0.0;
        sourceCity = "";
        utcOffsetSeconds = 0;
        sunriseMin = 360;
        sunsetMin = 1080;
        weatherMode = 0;
        temperatureC = Double.NaN;
        hasData = false;
        fetching = false;
        timeTickCounter = 0;
        refreshTickCounter = 0;
    }

    public void onServerTick(MinecraftServer server) {
        if (!realTimeEnabled && !realWeatherEnabled) return;
        if (!hasSource) return;

        if (realTimeEnabled && hasData && ++timeTickCounter >= TIME_APPLY_INTERVAL_TICKS) {
            timeTickCounter = 0;
            applyRealTime(server);
        }
        if (++refreshTickCounter >= WEATHER_REFRESH_INTERVAL_TICKS) {
            refreshTickCounter = 0;
            triggerAsyncRefresh(server, "ru", false);
        }
    }

    public boolean toggleRealTime(ServerPlayer player) {
        return toggleMode(player, true);
    }

    public boolean toggleRealWeather(ServerPlayer player) {
        return toggleMode(player, false);
    }

    public void disableRealTime(MinecraftServer server) {
        if (!realTimeEnabled) return;
        realTimeEnabled = false;
        server.overworld().getGameRules().set(GameRules.ADVANCE_TIME, true, server);
        save(server);
    }

    public void disableRealWeather(MinecraftServer server) {
        if (!realWeatherEnabled) return;
        realWeatherEnabled = false;
        server.overworld().getGameRules().set(GameRules.ADVANCE_WEATHER, true, server);
        save(server);
    }

    public boolean isFarFromSource(ServerPlayer player) {
        if (!hasSource || (!realTimeEnabled && !realWeatherEnabled)) return false;
        WorldGeoConfig.WorldInfo info = worldConfig.getWorldInfo(ServerMc.serverOf(player));
        if (info == null) return false;
        MercatorProjection.GpsCoords gps = info.toGpsAtWorld(player.getX(), player.getZ());
        return DistanceCalculator.calculateHaversine(sourceLat, sourceLon, gps.lat(), gps.lon()) > SWITCH_CITY_METERS;
    }

    public String formatSourceSummary(String lang) {
        if (!realTimeEnabled && !realWeatherEnabled) return "";
        if (!hasData && fetching) {
            return messages.raw(lang, "earthgps.world_ctrl.sync_loading");
        }
        String city = !sourceCity.isBlank()
                ? sourceCity
                : String.format(Locale.US, "%.2f, %.2f", sourceLat, sourceLon);
        String utc = OpenMeteoClient.formatUtcOffset(utcOffsetSeconds);
        String clock = OpenMeteoClient.formatLocalClock(Instant.now().getEpochSecond(), utcOffsetSeconds);
        StringBuilder sb = new StringBuilder();
        sb.append(city).append(" · ").append(utc).append(" · ").append(clock);
        if (Double.isFinite(temperatureC)) {
            int rounded = (int) Math.round(temperatureC);
            sb.append(" · ").append(rounded > 0 ? "+" : "").append(rounded).append("°C");
        }
        return sb.toString();
    }

    private boolean toggleMode(ServerPlayer player, boolean isTime) {
        MinecraftServer server = ServerMc.serverOf(player);
        WorldGeoConfig.WorldInfo info = worldConfig.getWorldInfo(server);
        if (info == null) return false;

        MercatorProjection.GpsCoords gps = info.toGpsAtWorld(player.getX(), player.getZ());
        boolean currentlyOn = isTime ? realTimeEnabled : realWeatherEnabled;
        boolean differentPlace = hasSource
                && DistanceCalculator.calculateHaversine(sourceLat, sourceLon, gps.lat(), gps.lon()) > SWITCH_CITY_METERS;

        ServerLevel overworld = server.overworld();
        GameRules rules = overworld.getGameRules();

        if (currentlyOn && !differentPlace) {
            if (isTime) {
                realTimeEnabled = false;
                rules.set(GameRules.ADVANCE_TIME, true, server);
            } else {
                realWeatherEnabled = false;
                rules.set(GameRules.ADVANCE_WEATHER, true, server);
            }
            save(server);
            return true;
        }

        if (isTime) {
            realTimeEnabled = true;
            rules.set(GameRules.ADVANCE_TIME, false, server);
        } else {
            realWeatherEnabled = true;
            rules.set(GameRules.ADVANCE_WEATHER, false, server);
        }

        boolean needsLocationSwitch = !hasSource || differentPlace || !hasData;
        String lang = messages.langOf(player);
        if (needsLocationSwitch) {
            sourceLat = gps.lat();
            sourceLon = gps.lon();
            hasSource = true;
            hasData = false;
            sourceCity = lookupCachedCity(sourceLat, sourceLon, lang);
            save(server);
            triggerAsyncRefresh(server, lang, true);
        } else {
            if (isTime) {
                applyRealTime(server);
            } else {
                applyRealWeather(server);
            }
            save(server);
        }
        return true;
    }

    private void triggerAsyncRefresh(MinecraftServer server, String lang, boolean resolveCity) {
        if (!hasSource) return;
        int seq = fetchSeq.incrementAndGet();
        double lat = sourceLat;
        double lon = sourceLon;
        boolean needCity = resolveCity || sourceCity.isBlank();
        fetching = true;

        httpClient.runAsync(() -> {
            OpenMeteoClient.Snapshot snap = meteo.fetch(lat, lon);
            String city = null;
            if (needCity) {
                try {
                    NominatimGeocoder.ReverseResult rev = geocoder.reverseAutomatically(lat, lon, lang);
                    if (rev != null) {
                        city = pickCityLabel(rev);
                    }
                } catch (Exception ignored) {
                }
            }
            if ((city == null || city.isBlank()) && snap != null && snap.timezone() != null) {
                city = cityFromTimezone(snap.timezone());
            }

            String finalCity = city;
            server.execute(() -> {
                if (seq != fetchSeq.get()) return;
                fetching = false;
                if (snap != null) {
                    utcOffsetSeconds = snap.utcOffsetSeconds();
                    sunriseMin = snap.sunriseMin();
                    sunsetMin = snap.sunsetMin();
                    weatherMode = snap.weatherMode();
                    temperatureC = snap.temperatureC();
                    hasData = true;
                    if (finalCity != null && !finalCity.isBlank()) {
                        sourceCity = finalCity;
                    }
                    if (realTimeEnabled) {
                        applyRealTime(server);
                    }
                    if (realWeatherEnabled) {
                        applyRealWeather(server);
                    }
                    save(server);
                }
                if (onStateChanged != null) {
                    onStateChanged.accept(server);
                }
            });
        });
    }

    private void applyRealTime(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        overworld.getGameRules().set(GameRules.ADVANCE_TIME, false, server);
        long localSec = Math.floorMod(Instant.now().getEpochSecond() + utcOffsetSeconds, 86_400L);
        double localMin = localSec / 60.0;
        int ticks = OpenMeteoClient.realTimeToMinecraftTicks(localMin, sunriseMin, sunsetMin);
        long current = ServerMc.dayTime(overworld);
        long dayBase = current - Math.floorMod(current, 24_000L);
        ServerMc.setDayTime(overworld, dayBase + ticks);
    }

    private void applyRealWeather(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        overworld.getGameRules().set(GameRules.ADVANCE_WEATHER, false, server);
        if (weatherMode == 2) {
            ServerMc.setWeather(overworld, 0, WEATHER_TICKS, true, true);
        } else if (weatherMode == 1) {
            ServerMc.setWeather(overworld, 0, WEATHER_TICKS, true, false);
        } else {
            ServerMc.setWeather(overworld, WEATHER_TICKS, 0, false, false);
        }
    }

    private String lookupCachedCity(double lat, double lon, String lang) {
        GeoCacheManager.CacheLookup<NominatimGeocoder.ReverseResult> cached =
                geocoder.getCachedReverse(lat, lon, lang);
        if (cached.hit() && cached.value() != null) {
            String picked = pickCityLabel(cached.value());
            if (!picked.isBlank()) return picked;
        }
        return "";
    }

    private static String pickCityLabel(NominatimGeocoder.ReverseResult rev) {
        if (rev.city() != null && !rev.city().isBlank()) return rev.city();
        if (rev.district() != null && !rev.district().isBlank()) return rev.district();
        return rev.shortLabel() != null ? rev.shortLabel() : "";
    }

    private static String cityFromTimezone(String tz) {
        int slash = tz.lastIndexOf('/');
        if (slash < 0 || slash >= tz.length() - 1) return "";
        return tz.substring(slash + 1).replace('_', ' ');
    }

    private void load(MinecraftServer server) {
        clearState();
        Path file = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().resolve(STATE_FILE);
        if (!Files.isRegularFile(file)) return;
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            DiskState d = GSON.fromJson(r, DiskState.class);
            if (d == null) return;
            this.realTimeEnabled = d.realTimeEnabled;
            this.realWeatherEnabled = d.realWeatherEnabled;
            this.hasSource = d.hasSource;
            this.sourceLat = d.sourceLat;
            this.sourceLon = d.sourceLon;
            this.sourceCity = d.sourceCity != null ? d.sourceCity : "";
            this.utcOffsetSeconds = d.utcOffsetSeconds;
            this.sunriseMin = d.sunriseMin;
            this.sunsetMin = d.sunsetMin;
            this.weatherMode = Math.clamp(d.weatherMode, 0, 2);
            this.temperatureC = d.hasTemperature ? d.temperatureC : Double.NaN;
            this.hasData = d.hasSource && (d.sunriseMin > 0 || d.sunsetMin > 0);
        } catch (Exception e) {
            LOGGER.warn("Failed reading {}: {}", file, e.getMessage());
        }
    }

    private void save(MinecraftServer server) {
        Path worldDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        Path file = worldDir.resolve(STATE_FILE);
        Path tmp = file.resolveSibling(STATE_FILE + ".tmp");
        try {
            Files.createDirectories(worldDir);
            DiskState d = new DiskState();
            d.realTimeEnabled = realTimeEnabled;
            d.realWeatherEnabled = realWeatherEnabled;
            d.hasSource = hasSource;
            d.sourceLat = sourceLat;
            d.sourceLon = sourceLon;
            d.sourceCity = sourceCity;
            d.utcOffsetSeconds = utcOffsetSeconds;
            d.sunriseMin = sunriseMin;
            d.sunsetMin = sunsetMin;
            d.weatherMode = weatherMode;
            d.hasTemperature = Double.isFinite(temperatureC);
            d.temperatureC = d.hasTemperature ? temperatureC : 0.0;
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(d, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOGGER.warn("Failed saving {}: {}", file, e.getMessage());
            try { Files.deleteIfExists(tmp); } catch (Exception ignored) {}
        }
    }
}
