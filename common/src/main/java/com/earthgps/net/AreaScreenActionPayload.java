package com.earthgps.net;

import com.earthgps.platform.EarthGpsServices;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record AreaScreenActionPayload(String token, Action action, int arg1, int arg2) implements CustomPacketPayload {
    public enum Action {
        RESIZE,
        MOVE,
        MOVE_TO,
        RESET,
        CONFIRM,
        BACK,
        CLOSE,
        TOUCH
    }

    public static final Type<AreaScreenActionPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "area_screen_action"));

    public static final StreamCodec<FriendlyByteBuf, AreaScreenActionPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUtf(p.token(), 32);
                buf.writeVarInt(p.action().ordinal());
                buf.writeVarInt(p.arg1());
                buf.writeVarInt(p.arg2());
            },
            buf -> {
                String token = buf.readUtf(32);
                int ord = buf.readVarInt();
                Action[] values = Action.values();
                if (ord < 0 || ord >= values.length) {
                    throw new IllegalArgumentException("Invalid area screen action");
                }
                return new AreaScreenActionPayload(token, values[ord], buf.readVarInt(), buf.readVarInt());
            }
    );

    @Override
    public Type<AreaScreenActionPayload> type() {
        return TYPE;
    }
}
