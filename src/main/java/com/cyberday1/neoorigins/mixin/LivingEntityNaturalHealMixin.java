package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.event.WorldPowerEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Keeps natural regeneration under the MOD_NATURAL_REGEN chain on 26.4.
 *
 * <p>Up to 26.3, {@code FoodData.tick} healed through {@code heal}, which fires
 * NeoForge's {@code LivingHealEvent}, and {@link WorldPowerEvents#onLivingHeal}
 * scaled it there ({@code modify_healing}, natural-regen modifiers). 26.4 food
 * regen calls the new {@code healNaturally}, which sets health directly and fires
 * no event on NeoForge 26.4.0.0-beta, so those powers stopped touching natural
 * regen. This applies the same chain on the way in. A heal scaled to zero or
 * below is skipped by {@code healNaturally}'s own {@code heal > 0} check.
 *
 * <p>If NeoForge starts firing {@code LivingHealEvent} from {@code healNaturally},
 * delete this mixin, or the chain runs twice.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityNaturalHealMixin {

    @ModifyVariable(method = "healNaturally", at = @At("HEAD"), argsOnly = true)
    private float neoorigins$scaleNaturalHeal(float heal) {
        if ((Object) this instanceof ServerPlayer sp) return WorldPowerEvents.scaleHeal(sp, heal);
        return heal;
    }
}
