package com.cyberday1.neoorigins.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The protected swing-cooldown counter, so attack_target can hit at full strength and put it back. */
@Mixin(LivingEntity.class)
public interface LivingEntityAttackStrengthAccessor {

    @Accessor("attackStrengthTicker")
    int neoorigins$getAttackStrengthTicker();

    @Accessor("attackStrengthTicker")
    void neoorigins$setAttackStrengthTicker(int ticks);
}
