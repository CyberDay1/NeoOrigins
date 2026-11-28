package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.service.BlockPlacementGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fire from a player-owned small fireball (Flame Breath) lands only where that player
 * could build. Vanilla checks mob griefing for mob owners only, and never makes a
 * player-owned small fireball itself, so only mod-spawned ones change.
 */
// hub: neoorigins/block-placement-guard.md
@Mixin(SmallFireball.class)
public abstract class SmallFireballPowerFireMixin {

    @WrapOperation(method = "onHitBlock(Lnet/minecraft/world/phys/BlockHitResult;)V",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean neoorigins$guardPlayerFire(Level level, BlockPos pos, BlockState state,
                                               Operation<Boolean> original,
                                               @Local(argsOnly = true) BlockHitResult hit) {
        if (((SmallFireball) (Object) this).getOwner() instanceof ServerPlayer owner
            && level instanceof ServerLevel sl) {
            return BlockPlacementGuard.place(owner, sl, pos, state, hit.getDirection(), Block.UPDATE_ALL)
                == BlockPlacementGuard.Result.CHANGED;
        }
        return original.call(level, pos, state);
    }
}
