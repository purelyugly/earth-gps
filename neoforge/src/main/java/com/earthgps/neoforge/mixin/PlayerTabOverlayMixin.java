package com.earthgps.neoforge.mixin;

import com.earthgps.client.ui.ClientGeoTabOverlay;
import com.earthgps.client.ui.GeoTabScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void earthgps$renderGeoTab(
            GuiGraphicsExtractor guiGraphics,
            int width,
            Scoreboard scoreboard,
            Objective objective,
            CallbackInfo ci
    ) {
        if (!ClientGeoTabOverlay.shouldReplaceVanillaTab()) return;
        if (!(Minecraft.getInstance().gui.screen() instanceof GeoTabScreen)) {
            ClientGeoTabOverlay.renderPassive(guiGraphics, width, guiGraphics.guiHeight());
        }
        ci.cancel();
    }
}
