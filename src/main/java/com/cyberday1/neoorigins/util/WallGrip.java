package com.cyberday1.neoorigins.util;

import com.cyberday1.neoorigins.power.capability.PowerCapabilities;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Sneak-hold for wall_climbing. Collision is only set on a tick that pushes into
 * the wall, so the hold asks the world instead: does a block face still touch the
 * hitbox? Stateless, so client and server compute the same answer.
 */
// hub: neoorigins/wall-climb-grip.md
public final class WallGrip {

    /** Emitted by a wall_climbing power with allow_holding on (the default). */
    public static final String HOLD = "wall_climb_hold";
    /** How far past the hitbox a face still counts as touching; under the server's 1/16 floating check. */
    public static final double REACH = 0.01;
    /** Trims the probe's top and bottom so a floor or ceiling never counts as a wall. */
    static final double VERTICAL_INSET = 1.0E-3;

    private WallGrip() {}

    /** The hold rule without the world. */
    public static boolean mayHold(boolean sneaking, boolean flying, boolean fallFlying,
                                  boolean passenger, boolean holdAllowed) {
        return sneaking && !flying && !fallFlying && !passenger && holdAllowed;
    }

    /** True when a sneaking wall-climber may hold and a wall face touches its hitbox. */
    public static boolean holds(LivingEntity entity) {
        if (!(entity instanceof Player player)) return false;
        if (!mayHold(player.isShiftKeyDown(), player.getAbilities().flying, player.isFallFlying(),
                     player.isPassenger(), PowerCapabilities.hasActive(player, HOLD))) return false;
        return faceTouching(player.level(), player, player.getBoundingBox());
    }

    /** True when a block's collision shape lies within {@link #REACH} of one of the box's four sides. */
    public static boolean faceTouching(CollisionGetter level, @Nullable Entity entity, AABB box) {
        double y0 = box.minY + VERTICAL_INSET, y1 = box.maxY - VERTICAL_INSET;
        return blocked(level, entity, new AABB(box.minX - REACH, y0, box.minZ, box.minX, y1, box.maxZ))
            || blocked(level, entity, new AABB(box.maxX, y0, box.minZ, box.maxX + REACH, y1, box.maxZ))
            || blocked(level, entity, new AABB(box.minX, y0, box.minZ - REACH, box.maxX, y1, box.minZ))
            || blocked(level, entity, new AABB(box.minX, y0, box.maxZ, box.maxX, y1, box.maxZ + REACH));
    }

    // getBlockCollisions rather than noBlockCollision: the headless rig stubs only this one.
    private static boolean blocked(CollisionGetter level, @Nullable Entity entity, AABB slab) {
        for (VoxelShape shape : level.getBlockCollisions(entity, slab)) {
            if (!shape.isEmpty()) return true;
        }
        return false;
    }
}
