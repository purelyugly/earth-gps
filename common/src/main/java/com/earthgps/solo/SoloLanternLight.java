package com.earthgps.solo;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import com.earthgps.platform.EarthGpsServices;
import com.earthgps.util.ServerMc;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Per-player virtual night lantern illumination via ClientboundBlockUpdatePacket.
 * Sends light blocks strictly to authorized viewers (owner + visible teammates/spectators)
 * so hidden opponents never leak dynamic light in night rounds.
 */
final class SoloLanternLight {
    static final String LANTERN_TAG = "earthgps_solo_lantern";
    private static final int LIGHT_LEVEL = 13;
    private static final int UPDATE_INTERVAL_TICKS = 3;
    private static final BlockState LIGHT_STATE = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LIGHT_LEVEL);
    private static final List<String> DYNAMIC_LIGHT_MODS = List.of(
            "sodiumdynamiclights",
            "lambdynlights",
            "ryoamiclights",
            "dynamiclights",
            "lucent"
    );

    private static volatile Boolean clientModDetected;

    private static final class PlayerLight {
        BlockPos pos;
        int tickCounter;
        final Set<UUID> lastViewers = new HashSet<>();
    }

    private final Map<UUID, PlayerLight> lights = new HashMap<>();

    static boolean hasDynamicLightModInstalled() {
        Boolean cached = clientModDetected;
        if (cached != null) return cached;
        boolean found = false;
        try {
            for (String modId : DYNAMIC_LIGHT_MODS) {
                if (EarthGpsServices.platform().isModLoaded(modId)) {
                    found = true;
                    break;
                }
            }
        } catch (Throwable ignored) {
            found = false;
        }
        clientModDetected = found;
        return found;
    }

    void tick(ServerPlayer owner, Collection<ServerPlayer> allowedViewers, boolean roundNightLanternActive) {
        MinecraftServer server = ServerMc.serverOf(owner);
        if (owner == null || server == null) return;
        ServerLevel level = owner.level();
        UUID ownerId = owner.getUUID();
        if (!roundNightLanternActive || hasDynamicLightModInstalled() || !isHoldingSoloLantern(owner)) {
            clearForPlayer(server, level, ownerId);
            return;
        }
        PlayerLight state = lights.computeIfAbsent(ownerId, k -> new PlayerLight());
        if (++state.tickCounter < UPDATE_INTERVAL_TICKS) return;
        state.tickCounter = 0;

        BlockPos target = findCandidatePos(level, owner.blockPosition());
        if (target == null) {
            clearForPlayer(server, level, ownerId);
            return;
        }

        Set<UUID> currentViewerIds = new HashSet<>();
        for (ServerPlayer v : allowedViewers) {
            if (v != null && !v.hasDisconnected()) currentViewerIds.add(v.getUUID());
        }

        boolean posChanged = !target.equals(state.pos);
        if (state.pos != null) {
            ClientboundBlockUpdatePacket restoreOld = new ClientboundBlockUpdatePacket(level, state.pos);
            for (UUID oldVid : state.lastViewers) {
                if (posChanged || !currentViewerIds.contains(oldVid)) {
                    ServerPlayer v = server.getPlayerList().getPlayer(oldVid);
                    if (v != null && !v.hasDisconnected()) v.connection.send(restoreOld);
                }
            }
        }

        ClientboundBlockUpdatePacket setLight = new ClientboundBlockUpdatePacket(target, LIGHT_STATE);
        for (ServerPlayer v : allowedViewers) {
            if (v == null || v.hasDisconnected()) continue;
            if (posChanged || !state.lastViewers.contains(v.getUUID())) {
                v.connection.send(setLight);
            }
        }

        state.pos = target;
        state.lastViewers.clear();
        state.lastViewers.addAll(currentViewerIds);
    }

    void clearForPlayer(MinecraftServer server, ServerLevel level, UUID ownerId) {
        PlayerLight state = lights.remove(ownerId);
        if (state == null || state.pos == null || server == null || level == null) return;
        ClientboundBlockUpdatePacket restore = new ClientboundBlockUpdatePacket(level, state.pos);
        for (UUID vid : state.lastViewers) {
            ServerPlayer v = server.getPlayerList().getPlayer(vid);
            if (v != null && !v.hasDisconnected()) v.connection.send(restore);
        }
    }

    void clear(ServerLevel level) {
        if (level == null || level.getServer() == null) {
            lights.clear();
            return;
        }
        MinecraftServer server = level.getServer();
        for (UUID ownerId : List.copyOf(lights.keySet())) {
            clearForPlayer(server, level, ownerId);
        }
        lights.clear();
    }

    private BlockPos findCandidatePos(ServerLevel level, BlockPos feet) {
        BlockPos eye = feet.above();
        if (level.getBlockState(eye).isAir()) return eye;
        if (level.getBlockState(feet).isAir()) return feet;
        BlockPos aboveHead = feet.above(2);
        return level.getBlockState(aboveHead).isAir() ? aboveHead : null;
    }

    private static boolean isHoldingSoloLantern(ServerPlayer player) {
        return isSoloLantern(player.getOffhandItem()) || isSoloLantern(player.getMainHandItem());
    }

    static boolean isSoloLantern(ItemStack stack) {
        if (stack == null || !stack.is(Items.LANTERN)) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return false;
        return data.copyTag().getBooleanOr(LANTERN_TAG, false);
    }
}
