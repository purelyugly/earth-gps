package com.earthgps.fabric;

import com.earthgps.EarthGpsContext;
import com.earthgps.compat.DistantHorizonsBridge;
import com.earthgps.game.EarthVoidChunkGenerator;
import com.earthgps.util.ServerMc;
import com.earthgps.game.MatchLobby;
import com.earthgps.platform.EarthGpsServices;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;

public final class EarthGpsFabricMod implements ModInitializer {
    private static volatile EarthGpsContext context;

    public static EarthGpsContext context() {
        return context;
    }

    @Override
    public void onInitialize() {
        EarthGpsServices.init(new FabricPlatformServices(), new FabricNetworkBridge());
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR,
                Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "void"),
                EarthVoidChunkGenerator.CODEC);
        EarthGpsContext ctx = new EarthGpsContext(EarthGpsServices.platform().configDir());
        context = ctx;
        Runtime.getRuntime().addShutdownHook(new Thread(ctx::close, "earthgps-shutdown"));

        FabricNetworkBridge.registerCommon(ctx);

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                ctx.gpsCommand().register(dispatcher));
        ServerLifecycleEvents.SERVER_STARTED.register(ctx::onServerStarted);
        ServerLevelEvents.LOAD.register((server, level) -> DistantHorizonsBridge.onLevelLoad(level));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> ctx.onServerStopping());
        ServerTickEvents.END_SERVER_TICK.register(ctx::onServerTick);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> ctx.onPlayerLogin(handler.getPlayer()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> ctx.onPlayerLogout(handler.getPlayer()));

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer player) {
                var server = ServerMc.serverOf(player);
                if (server != null && MatchLobby.contains(server.overworld())) {
                    return ctx.soloRound().shouldAllowDamage(player, source, amount);
                }
            }
            return true;
        });

        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (player instanceof ServerPlayer sp
                    && ctx.soloRound().onRightClickItem(sp, player.getItemInHand(hand))) {
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });

        UseBlockCallback.EVENT.register((player, level, hand, hitResult) -> {
            if (!level.isClientSide()
                    && MatchLobby.isActiveLobbyTable(level, hitResult.getBlockPos())) {
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
    }
}
