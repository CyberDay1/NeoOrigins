package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.power.capability.PowerCapabilities;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Travel half of {@code forced_swimming} (see {@link EntityForcedSwimmingMixin}).
 *
 * <p>On 26.3 a forced swimmer counted as touching water, and {@code isInLiquid()}
 * and the water-or-lava choice in {@code travelInFluid} both read that, so a
 * player swimming through air or lava moved with water physics: that is what
 * gives real swim-up and swim-down in lava. 26.4 reads the fluid tracker in both
 * places instead of {@code isInWater()}, so the two reads are bent back here,
 * only while the player is swimming under the capability.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityForcedSwimmingMixin {

    @WrapOperation(
        method = "shouldTravelInFluid",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isInLiquid()Z")
    )
    private boolean neoorigins$forcedSwimTravelsInFluid(LivingEntity self, Operation<Boolean> original) {
        return neoorigins$forcedSwimming(self) || original.call(self);
    }

    @WrapOperation(
        method = "travelInFluid",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isInLava()Z")
    )
    private boolean neoorigins$forcedSwimUsesWaterPhysics(LivingEntity self, Operation<Boolean> original) {
        return !neoorigins$forcedSwimming(self) && original.call(self);
    }

    @org.spongepowered.asm.mixin.Unique
    private static boolean neoorigins$forcedSwimming(LivingEntity self) {
        return self.isSwimming() && self instanceof Player player
            && PowerCapabilities.hasActive(player, "forced_swimming");
    }
}
