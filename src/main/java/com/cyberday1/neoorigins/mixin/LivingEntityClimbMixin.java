package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.power.capability.PowerCapabilities;
import com.cyberday1.neoorigins.util.WallGrip;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes {@code LivingEntity.onClimbable()} return {@code true} for an airborne
 * {@code "wall_climb"} holder that is pushing into a wall, or sneaking while a wall
 * face touches it ({@link WallGrip}). Vanilla ladder physics then climbs, holds and
 * resets the fall in lockstep on both sides, with no server-side motion pushes.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityClimbMixin {

    @Inject(method = "onClimbable()Z", at = @At("HEAD"), cancellable = true)
    private void neoorigins$wallClimbCapability(CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        // cobweb_affinity with climb: a web is a ladder, on the ground or off it.
        if (PowerCapabilities.hasActive(self, com.cyberday1.neoorigins.power.builtin.CobwebAffinityPower.WEB_CLIMB)
                && overlapsCobweb(self)) {
            cir.setReturnValue(true);
            return;
        }
        if (self.onGround()) return;
        if (!PowerCapabilities.hasActive(self, "wall_climb")) return;
        // Collision is set only on a tick that pushes into the wall, so the
        // sneak-hold asks whether a wall face still touches instead.
        if (self.horizontalCollision || WallGrip.holds(self)) cir.setReturnValue(true);
    }

    /** True when any block the entity's hitbox overlaps is in {@code #neoorigins:cobwebs}. */
    private static boolean overlapsCobweb(LivingEntity self) {
        var box = self.getBoundingBox().deflate(1.0E-3);
        var min = net.minecraft.core.BlockPos.containing(box.minX, box.minY, box.minZ);
        var max = net.minecraft.core.BlockPos.containing(box.maxX, box.maxY, box.maxZ);
        for (var pos : net.minecraft.core.BlockPos.betweenClosed(min, max)) {
            if (self.level().getBlockState(pos).is(com.cyberday1.neoorigins.content.ModTags.COBWEBS)) return true;
        }
        return false;
    }
}
