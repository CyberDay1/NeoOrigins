package com.cyberday1.neoorigins.power.capability;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;

/** A surface belongs to one player in one collision query, never the cached block state. */
public final class FluidWalkingSurface {
    private FluidWalkingSurface() {}

    public static boolean supports(BlockGetter level, BlockPos pos, CollisionContext context, FluidState fluid) {
        if (fluid.isEmpty() || !(context instanceof EntityCollisionContext collision)
                || !(collision.getEntity() instanceof Player player)) return false;
        // A full-height floor only supports an approach from above. An occupied
        // cell or a cell lower in a column must stay open for swimming.
        if (!context.isAbove(Shapes.block(), pos, false)) return false;
        if (level.getFluidState(pos.above()).getType().isSame(fluid.getType())) return false;
        if (fluid.is(FluidTags.WATER)) {
            return !player.isUnderWater() && PowerCapabilities.hasActive(player, "walk_on_water");
        }
        return fluid.is(FluidTags.LAVA) && !player.isEyeInFluid(FluidTags.LAVA)
            && PowerCapabilities.hasActive(player, "walk_on_lava");
    }
}
