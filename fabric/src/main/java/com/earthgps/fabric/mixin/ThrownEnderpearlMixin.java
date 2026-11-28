package com.earthgps.fabric.mixin;

import com.earthgps.EarthGpsContext;
import com.earthgps.fabric.EarthGpsFabricMod;
import com.earthgps.game.MatchLobby;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ThrownEnderpearl.class)
public abstract class ThrownEnderpearlMixin {
    @Inject(method = "onHit", at = @At("HEAD"), cancellable = true)
    private void earthgps$cancelOutOfBoundsPearl(HitResult hitResult, CallbackInfo ci) {
        ThrownEnderpearl self = (ThrownEnderpearl) (Object) this;
        if (self.level() instanceof ServerLevel level && !self.isRemoved()
                && MatchLobby.contains(level)
                && self.getOwner() instanceof ServerPlayer player) {
            Vec3 pos = self.oldPosition();
            EarthGpsContext ctx = EarthGpsFabricMod.context();
            if (ctx != null && ctx.soloRound().shouldCancelEnderPearl(player, pos.x, pos.z)) {
                self.discard();
                ci.cancel();
            }
        }
    }
}
