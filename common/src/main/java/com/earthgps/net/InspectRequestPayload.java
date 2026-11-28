package com.earthgps.net;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record InspectRequestPayload(
        int requestId,
        int blockX,
        int blockY,
        int blockZ,
        boolean isSelf
) implements CustomPacketPayload {
    public static final Type<InspectRequestPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "inspect_request_v1"));

    public static final StreamCodec<FriendlyByteBuf, InspectRequestPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.requestId());
                buf.writeInt(p.blockX());
                buf.writeInt(p.blockY());
                buf.writeInt(p.blockZ());
                buf.writeBoolean(p.isSelf());
            },
            buf -> new InspectRequestPayload(
                    buf.readVarInt(),
                    buf.readInt(),
                    buf.readInt(),
                    buf.readInt(),
                    buf.readBoolean()
            )
    );

    @Override
    public Type<InspectRequestPayload> type() {
        return TYPE;
    }
}
