package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.compat.TypeTagPower;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.PowderSnowBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 1.21.1 tests the shared entity type directly. Keep vanilla boot and descent checks intact. */
@Mixin(PowderSnowBlock.class)
public abstract class PowderSnowBlockMixin {
    @Inject(method = "canEntityWalkOnPowderSnow", at = @At("RETURN"), cancellable = true)
    private static void neoorigins$walkOnSnow(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() && entity instanceof Player player
                && TypeTagPower.adds(player, EntityTypeTags.POWDER_SNOW_WALKABLE_MOBS)) {
            cir.setReturnValue(true);
        }
    }
}
