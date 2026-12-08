package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.power.capability.PowerCapabilities;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

/**
 * Suppresses water-current pushing for players with the {@code ignore_water}
 * capability (emitted by {@link com.cyberday1.neoorigins.power.builtin.IgnoreWaterPower}).
 *
 * <p>On 26.4 the per-fluid push question moved into the body scan:
 * {@code EntityFluidInteraction.update(Entity, Predicate<Fluid>)} tests the entity's
 * {@code isPushedByFluid(Fluid)} predicate once per fluid before it starts
 * accumulating that fluid's current, and {@code applyCurrentsTo} only adds what
 * was accumulated. Answering no for water there drops the push while the scan
 * still records the water's height. 26.3 asked the same question in
 * {@code applyCurrentTo}. It used to inject into {@code Entity.isPushedByFluid()},
 * which {@code Player} overrides without calling super, so it never reached a
 * player. Common mixin, both logical sides from the synced tag: the client
 * predicts its own movement.
 *
 * <p>Movement speed in water is handled separately via a
 * {@code water_movement_efficiency} attribute modifier on the power itself.
 */
@Mixin(EntityFluidInteraction.class)
public abstract class EntityIgnoreWaterMixin {

    @WrapOperation(
        method = "update(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)Z",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/function/Predicate;test(Ljava/lang/Object;)Z"
        )
    )
    private boolean neoorigins$ignoreWaterPushing(Predicate<Object> predicate, Object fluid,
                                                  Operation<Boolean> original,
                                                  @Local(argsOnly = true) Entity entity) {
        if (fluid == Fluids.WATER && entity instanceof Player player
                && PowerCapabilities.hasActive(player, "ignore_water")) {
            return false;
        }
        return original.call(predicate, fluid);
    }
}
