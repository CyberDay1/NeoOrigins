package com.cyberday1.neoorigins.mixin.compat;

import com.cyberday1.neoorigins.compat.jade.JadeLootLookup;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.HolderLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Older Jade captures a bootstrap lookup without loot tables. Fixed builds use a different signature. */
@Pseudo
@Mixin(targets = "snownee.jade.addon.harvest.LootTableMineableCollector", remap = false)
abstract class JadeLootCollectorMixin {
    @WrapMethod(method = "onTagsUpdated(Lnet/minecraft/core/HolderLookup$Provider;Z)V", require = 0)
    private static void neoorigins$collectShearableBlocks(HolderLookup.Provider supplied, boolean clientPacket,
                                                         Operation<Void> original) {
        var lookup = JadeLootLookup.forCollector(supplied, clientPacket);
        if (lookup != null) original.call(lookup, clientPacket);
    }
}
