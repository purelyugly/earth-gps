package com.earthgps.neoforge.mixin;

import com.earthgps.client.ClientAtmosphere;
import com.earthgps.client.ui.SoloRoundScreen;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FogRenderer.class)
public abstract class FogRendererMixin {
    @Shadow
    private FogType getFogType(Camera camera) {
        throw new AssertionError();
    }

    @Inject(method = "computeFogColor", at = @At("RETURN"))
    private void earthgps$tintFogColor(
            Camera camera,
            float partialTick,
            ClientLevel level,
            int renderDistanceInChunks,
            float darkenWorldAmount,
            Vector4f fogColor,
            CallbackInfo ci
    ) {
        if (getFogType(camera) == FogType.NONE) {
            ClientAtmosphere.applyFogColor(fogColor, level);
        }
    }

    @Inject(method = "setupFog", at = @At("RETURN"))
    private void earthgps$applyDenseFog(
            Camera camera,
            int renderDistanceInChunks,
            DeltaTracker deltaTracker,
            float darkenWorldAmount,
            ClientLevel level,
            CallbackInfoReturnable<FogData> cir
    ) {
        FogData fog = cir.getReturnValue();
        if (fog == null) return;
        if (SoloRoundScreen.isDenseFogActive()) {
            fog.environmentalStart = Math.min(fog.environmentalStart, 2.0F);
            fog.environmentalEnd = Math.min(fog.environmentalEnd, 32.0F);
            fog.renderDistanceStart = Math.min(fog.renderDistanceStart, 16.0F);
            fog.renderDistanceEnd = Math.min(fog.renderDistanceEnd, 32.0F);
            fog.skyEnd = Math.min(fog.skyEnd, 32.0F);
            fog.cloudEnd = Math.min(fog.cloudEnd, 32.0F);
        } else if (getFogType(camera) == FogType.NONE) {
            ClientAtmosphere.applyFogDistance(fog, level);
        }
    }
}
