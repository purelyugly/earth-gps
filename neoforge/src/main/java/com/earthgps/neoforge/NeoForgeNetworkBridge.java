package com.earthgps.neoforge;

import com.earthgps.EarthGpsContext;
import com.earthgps.client.EarthGpsClientNetworking;
import com.earthgps.net.EarthGpsNetworking;
import com.earthgps.platform.NetworkBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class NeoForgeNetworkBridge implements NetworkBridge {
    @Override
    public boolean canSendToServer(CustomPacketPayload.Type<?> type) {
        var conn = Minecraft.getInstance().getConnection();
        return conn != null && NetworkRegistry.hasChannel(conn, type.id());
    }

    @Override
    public boolean canSendToPlayer(ServerPlayer player, CustomPacketPayload.Type<?> type) {
        return player != null && player.connection != null
                && NetworkRegistry.hasChannel(player.connection, type.id());
    }

    @Override
    public void sendToServer(CustomPacketPayload payload) {
        ClientPacketDistributor.sendToServer(payload);
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
    }

    @SuppressWarnings("unchecked")
    public static void registerAll(RegisterPayloadHandlersEvent event, EarthGpsContext ctx) {
        Map<CustomPacketPayload.Type<?>, Consumer<?>> clientHandlers = new HashMap<>();
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            EarthGpsClientNetworking.registerReceivers(new ClientReceiverRegistrar() {
                @Override
                public <T extends CustomPacketPayload> void registerClientboundHandler(
                        CustomPacketPayload.Type<T> type, Consumer<T> handler) {
                    clientHandlers.put(type, handler);
                }
            }, ctx);
        }

        var registrar = event.registrar("1").optional();
        EarthGpsNetworking.registerPayloads(new PayloadRegistrar() {
            @Override
            public <T extends CustomPacketPayload> void registerClientboundType(
                    CustomPacketPayload.Type<T> type,
                    StreamCodec<? super FriendlyByteBuf, T> codec) {
                Consumer<T> handler = (Consumer<T>) clientHandlers.get(type);
                registrar.playToClient(type, (StreamCodec<FriendlyByteBuf, T>) codec, (payload, context) -> {
                    if (handler != null) {
                        context.enqueueWork(() -> handler.accept(payload));
                    }
                });
            }

            @Override
            public <T extends CustomPacketPayload> void registerServerbound(
                    CustomPacketPayload.Type<T> type,
                    StreamCodec<? super FriendlyByteBuf, T> codec,
                    BiConsumer<T, ServerPlayer> handler) {
                registrar.playToServer(type, (StreamCodec<FriendlyByteBuf, T>) codec, (payload, context) -> {
                    if (context.player() instanceof ServerPlayer player) {
                        context.enqueueWork(() -> handler.accept(payload, player));
                    }
                });
            }
        }, ctx);
    }
}
