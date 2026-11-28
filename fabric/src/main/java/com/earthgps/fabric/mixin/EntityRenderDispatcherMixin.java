package com.earthgps.fabric.mixin;

import com.earthgps.client.MpClientState;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private <E extends Entity> void earthgps$hideOtherPlayers(
            E entity, Frustum frustum, double camX, double camY, double camZ, float partialTick,
            CallbackInfoReturnable<Boolean> cir) {
        if (entity instanceof Player player && MpClientState.shouldHideOtherPlayer(player)) {
            cir.setReturnValue(false);
        }
    }
}
