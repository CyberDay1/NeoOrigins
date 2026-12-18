package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.power.capability.FluidWalkingSurface;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Aquatic plants and waterlogged blocks bypass LiquidBlock's shape method. */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateWalkOnFluidMixin {
    @ModifyReturnValue(
        method = "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
        at = @At("RETURN")
    )
    private VoxelShape neoorigins$waterloggedSurface(VoxelShape original, BlockGetter level,
                                                      BlockPos pos, CollisionContext context) {
        // Block initialization also queries shapes, before registry tags are bound.
        if (original == Shapes.block() || !(context instanceof EntityCollisionContext collision)
                || !(collision.getEntity() instanceof Player)) return original;
        var state = (BlockState) (Object) this;
        var fluid = state.getFluidState();
        if (fluid.isEmpty() || state.getBlock() instanceof LiquidBlock || !fluid.is(FluidTags.WATER)
                || !FluidWalkingSurface.supports(level, pos, context, fluid)) return original;
        // A fence or wall may extend higher than the water. Preserve all of it.
        return original.isEmpty() ? Shapes.block() : Shapes.or(original, Shapes.block());
    }
}
