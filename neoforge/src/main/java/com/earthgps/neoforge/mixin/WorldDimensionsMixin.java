package com.earthgps.neoforge.mixin;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WorldDimensions.class)
public abstract class WorldDimensionsMixin {
    @Unique
    private static final ResourceKey<DimensionType> EARTHGPS_SOLO_LOBBY = ResourceKey.create(
            Registries.DIMENSION_TYPE, Identifier.fromNamespaceAndPath("earthgps", "solo_lobby"));
    @Unique
    private static final ResourceKey<DimensionType> EARTHGPS_OVERWORLD_TALL = ResourceKey.create(
            Registries.DIMENSION_TYPE, Identifier.fromNamespaceAndPath("earthgps", "overworld_tall"));

    @Inject(method = "isStableOverworld", at = @At("HEAD"), cancellable = true)
    private static void earthgps$treatEarthGpsOverworldAsStable(LevelStem dimension, CallbackInfoReturnable<Boolean> cir) {
        Holder<DimensionType> type = dimension.type();
        if (type.is(EARTHGPS_SOLO_LOBBY) || type.is(EARTHGPS_OVERWORLD_TALL)) {
            cir.setReturnValue(true);
        }
    }
}
