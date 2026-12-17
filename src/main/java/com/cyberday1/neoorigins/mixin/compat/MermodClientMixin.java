package com.cyberday1.neoorigins.mixin.compat;

import com.cyberday1.neoorigins.client.MermodTailBridge;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Mermod owns necklace precedence, water and visibility checks, models and animation. */
@Pseudo
@Mixin(targets = "io.github.thatpreston.mermod.MermodClient", remap = false)
abstract class MermodClientMixin {
    @Inject(method = "getTailStyle(Lnet/minecraft/world/entity/player/Player;)Lio/github/thatpreston/mermod/client/render/TailStyle;",
        at = @At("RETURN"), cancellable = true, require = 0)
    private static void neoorigins$style(Player player, CallbackInfoReturnable<Object> callback) {
        if (callback.getReturnValue() != null) return;
        Object style = MermodTailBridge.style(player.getUUID());
        if (style != null) callback.setReturnValue(style);
    }

    @Inject(method = "hasTailStyle(Lnet/minecraft/world/entity/player/Player;)Z",
        at = @At("RETURN"), cancellable = true, require = 0)
    private static void neoorigins$hasStyle(Player player, CallbackInfoReturnable<Boolean> callback) {
        if (!callback.getReturnValueZ() && MermodTailBridge.style(player.getUUID()) != null) {
            callback.setReturnValue(true);
        }
    }
}
