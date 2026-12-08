package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.power.capability.IgnoreFluidCapabilities;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * LivingEntity part of {@code neoorigins:ignore_fluid} with {@code "mode": "physics"}
 * (see {@link EntityIgnoreFluidPhysicsMixin} for the rest).
 *
 * <ul>
 *   <li>{@code travel} takes its fluid branch only when {@code shouldTravelInFluid}
 *       holds. Answering no while the player is in a covered fluid sends them
 *       down the air branch: land speed and gravity, no buoyancy, no drag. That
 *       is what lets them sink to the bottom and walk.</li>
 *   <li>{@code aiStep} swims upward through {@code jumpInLiquid} when jump is held
 *       in fluid deeper than the jump threshold. For a covered fluid that becomes
 *       an ordinary jump off the bottom, or nothing while off the ground. 26.4
 *       hands {@code jumpInLiquid} every fluid deep enough at once, so the covered
 *       ones are filtered out and the rest still swim the player up.</li>
 * </ul>
 *
 * <p>{@code isAffectedByFluids()} itself is left alone: {@code aiStep} also
 * gates the plain ground jump on it, so overriding it would stop the player
 * jumping at all.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityIgnoreFluidPhysicsMixin {

    @Shadow private int noJumpDelay;

    @Shadow public abstract void jumpFromGround();

    @Inject(method = "shouldTravelInFluid", at = @At("HEAD"), cancellable = true)
    private void neoorigins$ignoreFluidPhysicsTravel(FluidState fluidState,
                                                     CallbackInfoReturnable<Boolean> cir) {
        if (IgnoreFluidCapabilities.inPhysicsIgnoredFluid((LivingEntity) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @WrapOperation(
        method = "aiStep",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;jumpInLiquid(Ljava/util/List;)V"
        )
    )
    private void neoorigins$ignoreFluidPhysicsJump(LivingEntity self, List<Holder<Fluid>> fluids,
                                                   Operation<Void> original) {
        List<Holder<Fluid>> kept = null;
        for (int i = 0; i < fluids.size(); i++) {
            if (IgnoreFluidCapabilities.ignoresPhysics(self, fluids.get(i).value())) {
                if (kept == null) kept = new ArrayList<>(fluids.subList(0, i));
            } else if (kept != null) {
                kept.add(fluids.get(i));
            }
        }
        if (kept == null) {
            original.call(self, fluids);
            return;
        }
        if (!kept.isEmpty()) {
            original.call(self, kept);
            return;
        }
        if (self.onGround() && this.noJumpDelay == 0) {
            this.jumpFromGround();
            this.noJumpDelay = 10;
        }
    }
}
