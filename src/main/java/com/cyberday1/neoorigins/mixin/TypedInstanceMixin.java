package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.compat.TypeTagPower;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.TypedInstance;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** On 26.x vanilla asks the individual entity about tags, including powder snow walking. */
@Mixin(TypedInstance.class)
public interface TypedInstanceMixin {
    @ModifyReturnValue(method = "is(Lnet/minecraft/tags/TagKey;)Z", at = @At("RETURN"))
    private boolean neoorigins$addPlayerTag(boolean vanilla, TagKey<?> tag) {
        return vanilla || (Object) this instanceof Player player && TypeTagPower.adds(player, tag);
    }
}
