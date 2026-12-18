package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.compat.TypeTagPower;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Each call site tests the receiving entity's own type. The registry is shared by all players. */
@Mixin(Entity.class)
public abstract class EntityTagMixin {
    @WrapOperation(
        method = {"causeFallDamage", "dismountsUnderwater", "canControlVehicle",
                  "isInvulnerableTo", "deflection", "canFreeze"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityType;is(Lnet/minecraft/tags/TagKey;)Z"),
        expect = 6
    )
    private boolean neoorigins$checkEntityTag(EntityType<?> type, TagKey<EntityType<?>> tag, Operation<Boolean> original) {
        return original.call(type, tag) || (Object) this instanceof Player player
            && type == player.getType() && TypeTagPower.adds(player, tag);
    }
}
