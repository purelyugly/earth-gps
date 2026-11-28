package com.earthgps.fabric.mixin;

import com.earthgps.fabric.EarthGpsFabricMod;
import com.earthgps.game.MatchLobby;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    @Inject(method = "addEntity", at = @At("HEAD"), cancellable = true)
    private void earthgps$blockLobbyMobs(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (entity instanceof Mob && MatchLobby.contains((ServerLevel) (Object) this)) {
            var ctx = EarthGpsFabricMod.context();
            if (ctx == null || !ctx.soloRound().isApocalypseMob(entity)) {
                cir.setReturnValue(false);
            }
        }
    }
}
