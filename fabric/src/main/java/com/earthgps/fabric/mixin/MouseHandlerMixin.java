package com.earthgps.fabric.mixin;

import com.earthgps.client.ui.ClientInspectOverlay;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void earthgps$onButton(long window, MouseButtonInfo buttonInfo, int action, CallbackInfo ci) {
        if (ClientInspectOverlay.onMouseButton(buttonInfo.button(), action)) {
            ci.cancel();
        }
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void earthgps$onScroll(long window, double xOffset, double yOffset, CallbackInfo ci) {
        if (ClientInspectOverlay.onMouseScroll(xOffset, yOffset)) {
            ci.cancel();
        }
    }
}
