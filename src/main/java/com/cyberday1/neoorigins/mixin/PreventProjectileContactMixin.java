package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.compat.LegacyPrevention;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Projectile.class)
abstract class PreventProjectileContactMixin {
    @Inject(method = "canHitEntity", at = @At("HEAD"), cancellable = true)
    private void neoorigins$preventContact(Entity target, CallbackInfoReturnable<Boolean> cir) {
        if (LegacyPrevention.prevents(target, (Entity) (Object) this)) cir.setReturnValue(false);
    }
}
