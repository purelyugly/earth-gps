package com.earthgps.fabric;

import com.earthgps.EarthGpsContext;
import com.earthgps.client.EarthGpsClientNetworking;
import com.earthgps.net.EarthGpsNetworking;
import com.earthgps.platform.NetworkBridge;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class FabricNetworkBridge implements NetworkBridge {
    @Override
    public boolean canSendToServer(CustomPacketPayload.Type<?> type) {
        return ClientPlayNetworking.canSend(type);
    }

    @Override
    public boolean canSendToPlayer(ServerPlayer player, CustomPacketPayload.Type<?> type) {
        return player != null && ServerPlayNetworking.canSend(player, type);
    }

    @Override
    public void sendToServer(CustomPacketPayload payload) {
        ClientPlayNetworking.send(payload);
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        ServerPlayNetworking.send(player, payload);
    }

    @SuppressWarnings("unchecked")
    public static void registerCommon(EarthGpsContext ctx) {
        EarthGpsNetworking.registerPayloads(new PayloadRegistrar() {
            @Override
            public <T extends CustomPacketPayload> void registerClientboundType(
                    CustomPacketPayload.Type<T> type,
                    StreamCodec<? super FriendlyByteBuf, T> codec) {
                PayloadTypeRegistry.clientboundPlay().register(type, (StreamCodec<FriendlyByteBuf, T>) codec);
            }

            @Override
            public <T extends CustomPacketPayload> void registerServerbound(
                    CustomPacketPayload.Type<T> type,
                    StreamCodec<? super FriendlyByteBuf, T> codec,
                    BiConsumer<T, ServerPlayer> handler) {
                PayloadTypeRegistry.serverboundPlay().register(type, (StreamCodec<FriendlyByteBuf, T>) codec);
                ServerPlayNetworking.registerGlobalReceiver(type, (payload, context) ->
                        context.server().execute(() -> handler.accept(payload, context.player())));
            }
        }, ctx);
    }

    public static void registerClient(EarthGpsContext ctx) {
        EarthGpsClientNetworking.registerReceivers(new ClientReceiverRegistrar() {
            @Override
            public <T extends CustomPacketPayload> void registerClientboundHandler(
                    CustomPacketPayload.Type<T> type,
                    Consumer<T> handler) {
                ClientPlayNetworking.registerGlobalReceiver(type, (payload, context) ->
                        context.client().execute(() -> handler.accept(payload)));
            }
        }, ctx);
    }
}
