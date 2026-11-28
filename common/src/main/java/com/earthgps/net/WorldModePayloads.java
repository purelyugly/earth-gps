package com.earthgps.net;

import com.earthgps.game.EarthWorldMode;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public final class WorldModePayloads {
    private WorldModePayloads() {}

    public record Sync(EarthWorldMode mode, boolean canChoose, boolean openChooser) implements CustomPacketPayload {
        public static final Type<Sync> TYPE = new Type<>(Identifier.fromNamespaceAndPath("earthgps", "world_mode_sync_v1"));
        public static final StreamCodec<FriendlyByteBuf, Sync> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeEnum(p.mode == null ? EarthWorldMode.UNDECIDED : p.mode);
                    buf.writeBoolean(p.canChoose);
                    buf.writeBoolean(p.openChooser);
                },
                buf -> new Sync(buf.readEnum(EarthWorldMode.class), buf.readBoolean(), buf.readBoolean())
        );

        @Override
        public Type<Sync> type() { return TYPE; }
    }

    public record Select(EarthWorldMode mode) implements CustomPacketPayload {
        public static final Type<Select> TYPE = new Type<>(Identifier.fromNamespaceAndPath("earthgps", "world_mode_select_v1"));
        public static final StreamCodec<FriendlyByteBuf, Select> CODEC = StreamCodec.of(
                (buf, p) -> buf.writeEnum(p.mode == null ? EarthWorldMode.EXPLORE : p.mode),
                buf -> new Select(buf.readEnum(EarthWorldMode.class))
        );

        @Override
        public Type<Select> type() { return TYPE; }
    }
}
