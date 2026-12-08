package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.power.capability.IgnoreFluidCapabilities;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.level.material.Fluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

/**
 * Current-push part of {@code neoorigins:ignore_fluid} with {@code "mode": "physics"}.
 *
 * <p>On 26.4 {@code EntityFluidInteraction.update(Entity, Predicate<Fluid>)} tests
 * the entity's {@code isPushedByFluid(Fluid)} predicate once per fluid in the body
 * scan, and only accumulates current for a fluid that passes. Answering no for a
 * covered fluid drops the push while the scan still records the fluid's height, so
 * the fluid stays detected. 26.3 asked the same question per {@code FluidType} in
 * {@code applyCurrentTo}; the boolean {@code update} overload only delegates here.
 */
@Mixin(EntityFluidInteraction.class)
public abstract class EntityFluidInteractionIgnoreFluidPhysicsMixin {

    @WrapOperation(
        method = "update(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)Z",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/function/Predicate;test(Ljava/lang/Object;)Z"
        )
    )
    private boolean neoorigins$ignoreFluidPhysicsPush(Predicate<Object> predicate, Object fluid,
                                                      Operation<Boolean> original,
                                                      @Local(argsOnly = true) Entity entity) {
        if (fluid instanceof Fluid f && IgnoreFluidCapabilities.ignoresPhysics(entity, f)) return false;
        return original.call(predicate, fluid);
    }
}
