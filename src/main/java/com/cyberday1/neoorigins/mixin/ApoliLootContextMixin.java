package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.compat.ApoliLoot;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

@Mixin(LootContext.class)
abstract class ApoliLootContextMixin {
    @Inject(method = "addDynamicDrops", at = @At("HEAD"), cancellable = true)
    private void neoorigins$originalLoot(ResourceLocation name, Consumer<ItemStack> output, CallbackInfo callback) {
        if (ApoliLoot.original(name, (LootContext) (Object) this, output)) callback.cancel();
    }
}
