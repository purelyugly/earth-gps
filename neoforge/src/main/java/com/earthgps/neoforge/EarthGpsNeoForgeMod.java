package com.earthgps.neoforge;

import com.earthgps.EarthGpsContext;
import com.earthgps.compat.DistantHorizonsBridge;
import com.earthgps.game.EarthVoidChunkGenerator;
import com.earthgps.util.ServerMc;
import com.earthgps.game.MatchLobby;
import com.earthgps.platform.EarthGpsServices;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;

@Mod(EarthGpsServices.MOD_ID)
public class EarthGpsNeoForgeMod {
    public static final Logger LOGGER = LogUtils.getLogger();

    private final EarthGpsContext ctx;

    public EarthGpsNeoForgeMod(IEventBus modEventBus) {
        LOGGER.info("[EarthGPS] Mod initialized!");
        EarthGpsServices.init(new NeoForgePlatformServices(), new NeoForgeNetworkBridge());
        this.ctx = new EarthGpsContext(EarthGpsServices.platform().configDir());
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            NeoForgeClientBootstrap.register(modEventBus, ctx);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(ctx::close, "earthgps-shutdown"));

        modEventBus.addListener(this::onRegisterPayloads);
        modEventBus.addListener(this::onRegisterRegistries);
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(this::onLevelLoad);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
        NeoForge.EVENT_BUS.addListener(this::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(this::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        NeoForge.EVENT_BUS.addListener(this::onDamage);
        NeoForge.EVENT_BUS.addListener(this::onEntityJoin);
        NeoForge.EVENT_BUS.addListener(this::onRightClickItem);
        NeoForge.EVENT_BUS.addListener(this::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(this::onEnderPearl);
    }

    private void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        NeoForgeNetworkBridge.registerAll(event, ctx);
    }

    private void onRegisterRegistries(RegisterEvent event) {
        event.register(Registries.CHUNK_GENERATOR, helper ->
                helper.register(Identifier.fromNamespaceAndPath(EarthGpsServices.MOD_ID, "void"),
                        EarthVoidChunkGenerator.CODEC));
    }

    private void onDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var server = ServerMc.serverOf(player);
            if (server != null && MatchLobby.contains(server.overworld())) {
                if (!ctx.soloRound().shouldAllowDamage(player, event.getSource(), event.getAmount())) {
                    event.setCanceled(true);
                }
            }
        }
    }

    private void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && MatchLobby.contains(level)
                && event.getEntity() instanceof Mob mob
                && !ctx.soloRound().isApocalypseMob(mob)) {
            event.setCanceled(true);
        }
    }

    private void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() instanceof ServerPlayer player
                && ctx.soloRound().onRightClickItem(player, event.getItemStack())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    private void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide()
                && MatchLobby.isActiveLobbyTable(event.getLevel(), event.getPos())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    private void onEnderPearl(EntityTeleportEvent.EnderPearl event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var server = ServerMc.serverOf(player);
        if (server == null || !MatchLobby.contains(server.overworld())) return;
        event.setAttackDamage(0.0f);
        if (ctx.soloRound().shouldCancelEnderPearl(player, event.getTargetX(), event.getTargetZ())) {
            event.setCanceled(true);
        }
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        LOGGER.info("[EarthGPS] Registering /gps commands...");
        ctx.gpsCommand().register(event.getDispatcher());
    }

    private void onServerStarted(ServerStartedEvent event) {
        ctx.onServerStarted(event.getServer());
    }

    private void onLevelLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            DistantHorizonsBridge.onLevelLoad(serverLevel);
        }
    }

    private void onServerStopping(ServerStoppingEvent event) {
        ctx.onServerStopping();
    }

    private void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ctx.onPlayerLogin(player);
        }
    }

    private void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ctx.onPlayerLogout(player);
        }
    }

    private void onServerTick(ServerTickEvent.Post event) {
        ctx.onServerTick(event.getServer());
    }
}
