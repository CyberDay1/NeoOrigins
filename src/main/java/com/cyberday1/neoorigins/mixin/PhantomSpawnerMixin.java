package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.compat.InsomniaModifiers;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keep vanilla's clamp, random draw, difficulty and NeoForge event decisions intact. */
@Mixin(PhantomSpawner.class)
abstract class PhantomSpawnerMixin {
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/stats/ServerStatsCounter;getValue(Lnet/minecraft/stats/Stat;)I"))
    private int neoorigins$restSample(int ticks, @Local ServerPlayer player) {
        return InsomniaModifiers.ticks(player, ticks);
    }
}
