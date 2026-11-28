package com.earthgps.net;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record AtmosphereSyncPayload(
        boolean active,
        float celestialTiltDeg,
        int profileOrdinal
) implements CustomPacketPayload {
    public static final AtmosphereSyncPayload EMPTY = new AtmosphereSyncPayload(false, 0.0f, 0);

    public static final Type<AtmosphereSyncPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "atmosphere_sync_v1"));

    public static final StreamCodec<FriendlyByteBuf, AtmosphereSyncPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBoolean(p.active);
                buf.writeFloat(p.celestialTiltDeg);
                buf.writeVarInt(p.profileOrdinal);
            },
            buf -> new AtmosphereSyncPayload(buf.readBoolean(), buf.readFloat(), buf.readVarInt())
    );

    @Override
    public Type<AtmosphereSyncPayload> type() {
        return TYPE;
    }
}
