package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.compat.LegacyPrevention;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
abstract class PreventEntityPushMixin {
    @Inject(method = "push(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
    private void neoorigins$preventPush(Entity other, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (LegacyPrevention.prevents(self, other) || LegacyPrevention.prevents(other, self)) ci.cancel();
    }
}
