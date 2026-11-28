package com.earthgps.neoforge.mixin;

import com.earthgps.client.MpClientState;
import com.mojang.datafixers.util.Either;
import net.minecraft.client.waypoints.ClientWaypointManager;
import net.minecraft.world.waypoints.TrackedWaypoint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

@Mixin(ClientWaypointManager.class)
public abstract class ClientWaypointManagerMixin {
    @Shadow
    private Map<Either<UUID, String>, TrackedWaypoint> waypoints;

    @Inject(method = "hasWaypoints", at = @At("HEAD"), cancellable = true)
    private void earthgps$filterHasWaypoints(CallbackInfoReturnable<Boolean> cir) {
        if (waypoints.isEmpty()) return;
        for (Either<UUID, String> key : waypoints.keySet()) {
            boolean hidden = key.left().map(MpClientState::shouldHidePlayerId).orElse(false);
            if (!hidden) return;
        }
        cir.setReturnValue(false);
    }

    @ModifyVariable(method = "forEachWaypoint", at = @At("HEAD"), argsOnly = true)
    private Consumer<TrackedWaypoint> earthgps$filterForEachWaypoint(Consumer<TrackedWaypoint> consumer) {
        return wp -> {
            boolean hidden = wp != null && wp.id().left().map(MpClientState::shouldHidePlayerId).orElse(false);
            if (!hidden) consumer.accept(wp);
        };
    }
}
