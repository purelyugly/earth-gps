package com.earthgps.net;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record HudSyncPayload(
        boolean streetsEnabled,
        boolean lineEnabled,
        double worldScale,
        String streetPrimary,
        String streetSecondary,
        boolean hasRoute,
        String routeDest,
        double routeRemainingMeters,
        int currentWaypointIndex,
        boolean pathIncluded,
        int[] pathXZ
) implements CustomPacketPayload {
    public static final int MAX_PATH_POINTS = 2048;

    public static final Type<HudSyncPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "hud_sync_v1"));

    public static final StreamCodec<FriendlyByteBuf, HudSyncPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBoolean(p.streetsEnabled());
                buf.writeBoolean(p.lineEnabled());
                buf.writeDouble(p.worldScale());
                buf.writeUtf(safe(p.streetPrimary(), 96), 96);
                buf.writeUtf(safe(p.streetSecondary(), 96), 96);
                buf.writeBoolean(p.hasRoute());
                buf.writeUtf(safe(p.routeDest(), 128), 128);
                buf.writeDouble(p.routeRemainingMeters());
                buf.writeVarInt(p.currentWaypointIndex());
                buf.writeBoolean(p.pathIncluded());
                if (p.pathIncluded() && p.pathXZ() != null) {
                    int pointCount = Math.min(p.pathXZ().length / 2, MAX_PATH_POINTS);
                    buf.writeVarInt(pointCount);
                    for (int i = 0; i < pointCount * 2; i++) {
                        buf.writeInt(p.pathXZ()[i]);
                    }
                }
            },
            buf -> {
                boolean streetsEnabled = buf.readBoolean();
                boolean lineEnabled = buf.readBoolean();
                double worldScale = buf.readDouble();
                String streetPrimary = buf.readUtf(96);
                String streetSecondary = buf.readUtf(96);
                boolean hasRoute = buf.readBoolean();
                String routeDest = buf.readUtf(128);
                double remaining = buf.readDouble();
                int wpIdx = buf.readVarInt();
                boolean pathIncluded = buf.readBoolean();
                int[] pathXZ = new int[0];
                if (pathIncluded) {
                    int pointCount = buf.readVarInt();
                    if (pointCount < 0 || pointCount > MAX_PATH_POINTS) {
                        throw new IllegalArgumentException("Invalid route path point count");
                    }
                    pathXZ = new int[pointCount * 2];
                    for (int i = 0; i < pathXZ.length; i++) {
                        pathXZ[i] = buf.readInt();
                    }
                }
                return new HudSyncPayload(
                        streetsEnabled, lineEnabled, worldScale, streetPrimary, streetSecondary,
                        hasRoute, routeDest, remaining, wpIdx, pathIncluded, pathXZ
                );
            }
    );

    @Override
    public Type<HudSyncPayload> type() {
        return TYPE;
    }

    private static String safe(String s, int maxLen) {
        if (s == null) return "";
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}
