package com.earthgps.platform;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

public interface NetworkBridge {
    boolean canSendToServer(CustomPacketPayload.Type<?> type);

    boolean canSendToPlayer(ServerPlayer player, CustomPacketPayload.Type<?> type);

    void sendToServer(CustomPacketPayload payload);

    void sendToPlayer(ServerPlayer player, CustomPacketPayload payload);

    default void sendToServerIfSupported(CustomPacketPayload payload) {
        if (canSendToServer(payload.type())) {
            sendToServer(payload);
        }
    }

    default void sendToPlayerIfSupported(ServerPlayer player, CustomPacketPayload payload) {
        if (player != null && canSendToPlayer(player, payload.type())) {
            sendToPlayer(player, payload);
        }
    }

    interface PayloadRegistrar {
        <T extends CustomPacketPayload> void registerClientboundType(
                CustomPacketPayload.Type<T> type,
                StreamCodec<? super FriendlyByteBuf, T> codec);

        <T extends CustomPacketPayload> void registerServerbound(
                CustomPacketPayload.Type<T> type,
                StreamCodec<? super FriendlyByteBuf, T> codec,
                BiConsumer<T, ServerPlayer> handler);
    }

    interface ClientReceiverRegistrar {
        <T extends CustomPacketPayload> void registerClientboundHandler(
                CustomPacketPayload.Type<T> type,
                Consumer<T> handler);
    }
}
