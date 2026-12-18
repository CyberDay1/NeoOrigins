package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.power.capability.PowerCapabilities;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Allows players with the {@code walk_on_water} or {@code walk_on_lava}
 * capabilities to stand on fluid surfaces, using the same mechanic vanilla
 * Striders use for walking on lava.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityWalkOnFluidMixin {

    @Inject(method = "canStandOnFluid", at = @At("HEAD"), cancellable = true, require = 0)
    private void neoorigins$walkOnFluid(FluidState fluidState, CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof Player player)) return;
        if (fluidState.isEmpty()) return;

        // Vanilla also calls this during travel. Returning true while the
        // player's feet are inside the fluid disables swimming, even if the
        // liquid block mixin added no collision shape.
        String capability;
        if (fluidState.is(FluidTags.WATER)) capability = "walk_on_water";
        else if (fluidState.is(FluidTags.LAVA)) capability = "walk_on_lava";
        else return;
        if (!PowerCapabilities.hasActive(player, capability)) return;

        FluidState feet = player.level().getFluidState(player.blockPosition());
        if (feet.getType().isSame(fluidState.getType())) return;
        cir.setReturnValue(true);
    }
}
