package com.earthgps.net;

import com.earthgps.arnis.ArnisGenSettings;
import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

public record HubStatePayload(
        boolean openScreen,
        int initialTab,
        boolean isOp,
        boolean hasWorldConfig,
        boolean supportsBootstrap,
        double lat,
        double lon,
        String zoneName,
        String currentAddress,
        String activeRouteDest,
        boolean autoHudEnabled,
        boolean trailEnabled,
        boolean arnisAvailable,
        boolean arnisBusy,
        int workerCount,
        int queueSize,
        ArnisGenSettings genSettings,
        WorldControlState worldControls,
        List<BookmarkEntry> bookmarks,
        List<ZoneEntry> zones
) implements CustomPacketPayload {
    public static final int MAX_BOOKMARKS = 128;
    public static final int MAX_ZONES = 64;

    public record BookmarkEntry(String name, String address, int x, int z, double lat, double lon) {}

    public record ZoneEntry(String name, int segments, double centerLat, double centerLon) {}

    public record WorldControlState(
            int dayTime,
            boolean timeLocked,
            int weather,
            boolean weatherLocked,
            boolean realTime,
            boolean realWeather,
            boolean farFromSyncSource,
            String syncSourceSummary,
            boolean mobSpawning,
            int difficulty,
            boolean fireProtected,
            int flySpeedTenths,
            boolean nightVision
    ) {
        public static final WorldControlState DEFAULT =
                new WorldControlState(6000, false, 0, false, false, false, false, "", true, 2, false, 10, false);

        public void writeToBuf(FriendlyByteBuf buf) {
            buf.writeVarInt(dayTime);
            buf.writeBoolean(timeLocked);
            buf.writeVarInt(weather);
            buf.writeBoolean(weatherLocked);
            buf.writeBoolean(realTime);
            buf.writeBoolean(realWeather);
            buf.writeBoolean(farFromSyncSource);
            buf.writeUtf(safe(syncSourceSummary, 96), 96);
            buf.writeBoolean(mobSpawning);
            buf.writeVarInt(difficulty);
            buf.writeBoolean(fireProtected);
            buf.writeVarInt(flySpeedTenths);
            buf.writeBoolean(nightVision);
        }

        public static WorldControlState readFromBuf(FriendlyByteBuf buf) {
            return new WorldControlState(
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readUtf(96),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readBoolean()
            );
        }
    }

    public HubStatePayload {
        genSettings = genSettings != null ? genSettings : ArnisGenSettings.DEFAULT;
        worldControls = worldControls != null ? worldControls : WorldControlState.DEFAULT;
        bookmarks = bookmarks != null ? List.copyOf(bookmarks) : List.of();
        zones = zones != null ? List.copyOf(zones) : List.of();
    }

    public static final Type<HubStatePayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "hub_state_v4"));

    public static final StreamCodec<FriendlyByteBuf, HubStatePayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBoolean(p.openScreen());
                buf.writeVarInt(p.initialTab());
                buf.writeBoolean(p.isOp());
                buf.writeBoolean(p.hasWorldConfig());
                buf.writeBoolean(p.supportsBootstrap());
                buf.writeDouble(p.lat());
                buf.writeDouble(p.lon());
                buf.writeUtf(safe(p.zoneName(), 64), 64);
                buf.writeUtf(safe(p.currentAddress(), 128), 128);
                buf.writeUtf(safe(p.activeRouteDest(), 128), 128);
                buf.writeBoolean(p.autoHudEnabled());
                buf.writeBoolean(p.trailEnabled());
                buf.writeBoolean(p.arnisAvailable());
                buf.writeBoolean(p.arnisBusy());
                buf.writeVarInt(p.workerCount());
                buf.writeVarInt(p.queueSize());
                p.genSettings().writeToBuf(buf);
                p.worldControls().writeToBuf(buf);
                int count = Math.min(p.bookmarks().size(), MAX_BOOKMARKS);
                buf.writeVarInt(count);
                for (int i = 0; i < count; i++) {
                    BookmarkEntry b = p.bookmarks().get(i);
                    buf.writeUtf(safe(b.name(), 48), 48);
                    buf.writeUtf(safe(b.address(), 128), 128);
                    buf.writeInt(b.x());
                    buf.writeInt(b.z());
                    buf.writeDouble(b.lat());
                    buf.writeDouble(b.lon());
                }
                int zCount = Math.min(p.zones().size(), MAX_ZONES);
                buf.writeVarInt(zCount);
                for (int i = 0; i < zCount; i++) {
                    ZoneEntry z = p.zones().get(i);
                    buf.writeUtf(safe(z.name(), 64), 64);
                    buf.writeVarInt(Math.max(0, z.segments()));
                    buf.writeDouble(z.centerLat());
                    buf.writeDouble(z.centerLon());
                }
            },
            buf -> {
                boolean openScreen = buf.readBoolean();
                int initialTab = buf.readVarInt();
                boolean isOp = buf.readBoolean();
                boolean hasWorldConfig = buf.readBoolean();
                boolean supportsBootstrap = buf.readBoolean();
                double lat = buf.readDouble();
                double lon = buf.readDouble();
                String zoneName = buf.readUtf(64);
                String currentAddress = buf.readUtf(128);
                String activeRouteDest = buf.readUtf(128);
                boolean autoHudEnabled = buf.readBoolean();
                boolean trailEnabled = buf.readBoolean();
                boolean arnisAvailable = buf.readBoolean();
                boolean arnisBusy = buf.readBoolean();
                int workerCount = buf.readVarInt();
                int queueSize = buf.readVarInt();
                ArnisGenSettings genSettings = ArnisGenSettings.readFromBuf(buf);
                WorldControlState worldControls = WorldControlState.readFromBuf(buf);
                int count = buf.readVarInt();
                if (count < 0 || count > MAX_BOOKMARKS) {
                    throw new IllegalArgumentException("Invalid bookmark count");
                }
                List<BookmarkEntry> bookmarks = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    bookmarks.add(new BookmarkEntry(
                            buf.readUtf(48),
                            buf.readUtf(128),
                            buf.readInt(),
                            buf.readInt(),
                            buf.readDouble(),
                            buf.readDouble()
                    ));
                }
                int zCount = buf.readVarInt();
                if (zCount < 0 || zCount > MAX_ZONES) {
                    throw new IllegalArgumentException("Invalid zone count");
                }
                List<ZoneEntry> zones = new ArrayList<>(zCount);
                for (int i = 0; i < zCount; i++) {
                    zones.add(new ZoneEntry(
                            buf.readUtf(64),
                            buf.readVarInt(),
                            buf.readDouble(),
                            buf.readDouble()
                    ));
                }
                return new HubStatePayload(
                        openScreen, initialTab, isOp, hasWorldConfig, supportsBootstrap, lat, lon, zoneName, currentAddress,
                        activeRouteDest, autoHudEnabled, trailEnabled, arnisAvailable, arnisBusy,
                        workerCount, queueSize, genSettings, worldControls, bookmarks, zones
                );
            }
    );

    @Override
    public Type<HubStatePayload> type() {
        return TYPE;
    }

    private static String safe(String s, int maxLen) {
        if (s == null) return "";
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}
