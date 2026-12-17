package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.compat.ApoliLoot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

@Mixin(LootTable.class)
abstract class ApoliLootTableMixin {
    @Inject(method = "getRandomItemsRaw(Lnet/minecraft/world/level/storage/loot/LootContext;Ljava/util/function/Consumer;)V",
        at = @At("HEAD"), cancellable = true)
    private void neoorigins$replaceLoot(LootContext context, Consumer<ItemStack> output, CallbackInfo callback) {
        if (ApoliLoot.replace((LootTable) (Object) this, context, output)) callback.cancel();
    }
}
