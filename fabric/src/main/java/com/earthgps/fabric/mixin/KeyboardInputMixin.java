package com.earthgps.fabric.mixin;

import com.earthgps.client.ui.ClientRoundHud;
import com.earthgps.client.ui.SoloArenaBorderRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends ClientInput {
    @Inject(method = "tick", at = @At("TAIL"))
    private void earthgps$filterMovement(CallbackInfo ci) {
        ClientRoundHud.onMovementInput(this, vec -> this.moveVector = vec);
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            SoloArenaBorderRenderer.onMovementInput(player, this, vec -> this.moveVector = vec);
        }
    }
}
