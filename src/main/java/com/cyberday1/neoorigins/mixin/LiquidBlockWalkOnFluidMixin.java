package com.cyberday1.neoorigins.mixin;

import com.cyberday1.neoorigins.power.capability.FluidWalkingSurface;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes fluid surfaces walkable for players with the {@code walk_on_water} /
 * {@code walk_on_lava} capabilities.
 *
 * <p>Vanilla already supports standing on fluids (Striders, via
 * {@code LivingEntity.canStandOnFluid}), but {@code LiquidBlock.getCollisionShape}
 * only hands back a solid surface for <em>source</em> blocks ({@code LEVEL == 0}),
 * and only a half-block {@code STABLE_SHAPE} at that. That means flowing lava —
 * almost everything you get from a poured bucket — is never walkable (you drop
 * straight through), and even on a source block you'd sink knee-deep and bob.
 *
 * <p>This injection mirrors vanilla's "topmost block of the fluid column" surface
 * check but drops the source-only requirement and returns a <em>full</em> block
 * shape, so the player stands cleanly on top of any fluid level — feet clear of
 * the fluid (so normal jumping works) and no sink/bob.
 *
 * <p>Runs first via {@code @At("HEAD")}, short-circuiting vanilla's own
 * {@code canStandOnFluid} path.
 */
@Mixin(LiquidBlock.class)
public abstract class LiquidBlockWalkOnFluidMixin {

    @Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true)
    private void neoorigins$walkOnFluidCollision(BlockState state, BlockGetter level, BlockPos pos,
                                                 CollisionContext context,
                                                 CallbackInfoReturnable<VoxelShape> cir) {
        if (FluidWalkingSurface.supports(level, pos, context, state.getFluidState())) {
            cir.setReturnValue(Shapes.block());
        }
    }
}
