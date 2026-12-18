package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.compat.TypeTagPower;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.advancements.critereon.EntityPredicate;
import net.minecraft.advancements.critereon.EntityTypePredicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Preserve explicit type lists. Only named entity tags can gain per-player membership. */
@Mixin(EntityPredicate.class)
public abstract class EntityPredicateTagMixin {
    @WrapOperation(
        method = "matches(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/entity/Entity;)Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/advancements/critereon/EntityTypePredicate;matches(Lnet/minecraft/world/entity/EntityType;)Z")
    )
    private boolean neoorigins$matchTaggedPlayer(EntityTypePredicate predicate, EntityType<?> type,
            Operation<Boolean> original, ServerLevel level, Vec3 position, Entity target) {
        if (original.call(predicate, type)) return true;
        if (!(target instanceof Player player)) return false;
        var tag = predicate.types().unwrapKey();
        return tag.isPresent() && TypeTagPower.adds(player, tag.get());
    }
}
