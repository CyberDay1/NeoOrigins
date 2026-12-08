package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.power.capability.PowerCapabilities;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Route B {@code origins:swimming}: while the {@code "forced_swimming"}
 * capability is active, the player can enter the swimming state in ANY medium
 * (lava, air) by sprinting, exactly as in water. Mirrors Apoli's
 * {@code SwimmingPower} mixin: force the swim pose from sprint state alone, and
 * make the player count as touching water exactly while swimming.
 *
 * <p>Up to 26.3 that second half was a write to {@code wasTouchingWater}, the
 * field behind {@code isInWater()}. 26.4 removed the field: {@code isInWater()}
 * asks the fluid tracker directly. So the forced value is kept here and
 * {@code isInWater()} returns it while the capability is on, the same value for
 * the same span of the tick (from {@code updateSwimming} to the next one). The
 * travel half that 26.3 got for free through {@code isInLiquid()} lives in
 * {@link LivingEntityForcedSwimmingMixin}.
 *
 * <p>The capability is condition-gated server-side (CompatPower.capabilities)
 * and synced to the local client, so both sides run the same physics with no
 * rubber-banding (the per-tick phase-gate check resyncs runtime flips).
 */
@Mixin(Entity.class)
public abstract class EntityForcedSwimmingMixin {

    /** True while the capability drives this entity's swim state. */
    @Unique private boolean neoorigins$forcedSwimming;
    /** What {@code isInWater()} answers while {@link #neoorigins$forcedSwimming} holds. */
    @Unique private boolean neoorigins$forcedTouchingWater;

    @Shadow public abstract void setSwimming(boolean swimming);
    @Shadow public abstract boolean isSwimming();
    @Shadow public abstract boolean isSprinting();
    @Shadow public abstract boolean isPassenger();

    @Inject(method = "updateSwimming", at = @At("HEAD"), cancellable = true)
    private void neoorigins$forcedSwimming(CallbackInfo ci) {
        if (!((Object) this instanceof Player player)
                || !PowerCapabilities.hasActive(player, "forced_swimming")) {
            this.neoorigins$forcedSwimming = false;
            return;
        }
        this.setSwimming(this.isSprinting() && !this.isPassenger());
        this.neoorigins$forcedTouchingWater = this.isSwimming();
        this.neoorigins$forcedSwimming = true;
        ci.cancel();
    }

    @Inject(method = "isInWater", at = @At("HEAD"), cancellable = true)
    private void neoorigins$forcedTouchingWater(CallbackInfoReturnable<Boolean> cir) {
        if (this.neoorigins$forcedSwimming) cir.setReturnValue(this.neoorigins$forcedTouchingWater);
    }
}
