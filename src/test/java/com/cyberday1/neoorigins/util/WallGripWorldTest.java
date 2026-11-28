package com.cyberday1.neoorigins.util;

import com.cyberday1.neoorigins.rig.HeadlessWorld;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which faces count as a wall for the sneak-hold, against real voxel shapes.
 * Boxes are player-sized (0.6 x 1.8) unless a test says otherwise; FLUSH is the
 * gap vanilla's collide leaves against a face.
 */
// hub: neoorigins/wall-climb-grip.md
class WallGripWorldTest {

    private static final double FLUSH = 1.0E-7;
    private static final double W = 0.6;
    private static final double H = 1.8;

    /** A stone column at block (0, 0..3, 0), so its faces are x=0, x=1, z=0, z=1. */
    private static HeadlessWorld column() {
        return new HeadlessWorld().fill(0, 0, 0, 0, 3, 0);
    }

    private static boolean touching(HeadlessWorld world, AABB box) {
        return WallGrip.faceTouching(world.level(), null, box);
    }

    @Test
    void aFlushWallOnEachSideTouches() {
        HeadlessWorld world = column();
        assertTrue(touching(world, new AABB(-W - FLUSH, 1, 0.2, -FLUSH, 1 + H, 0.8)), "wall to the east");
        assertTrue(touching(world, new AABB(1 + FLUSH, 1, 0.2, 1 + W + FLUSH, 1 + H, 0.8)), "wall to the west");
        assertTrue(touching(world, new AABB(0.2, 1, -W - FLUSH, 0.8, 1 + H, -FLUSH)), "wall to the south");
        assertTrue(touching(world, new AABB(0.2, 1, 1 + FLUSH, 0.8, 1 + H, 1 + W + FLUSH)), "wall to the north");
    }

    @Test
    void aGapPastTheReachDoesNotTouch() {
        double gap = WallGrip.REACH + 0.005;
        assertFalse(touching(column(), new AABB(-W - gap, 1, 0.2, -gap, 1 + H, 0.8)));
    }

    @Test
    void aFloorOrACeilingAloneIsNotAWall() {
        HeadlessWorld floor = new HeadlessWorld().fill(-2, 0, -2, 2, 0, 2);
        assertFalse(touching(floor, new AABB(0.2, 1, 0.2, 0.8, 1 + H, 0.8)), "standing on a floor");
        HeadlessWorld ceiling = new HeadlessWorld().fill(-2, 3, -2, 2, 3, 2);
        assertFalse(touching(ceiling, new AABB(0.2, 3 - H, 0.2, 0.8, 3, 0.8)), "head against a ceiling");
    }

    @Test
    void blocksWithNoCollisionShapeAreNotWalls() {
        AABB box = new AABB(1 - W - FLUSH, 1, 0.2, 1 - FLUSH, 1 + H, 0.8);
        assertFalse(touching(new HeadlessWorld(), box), "air");
        assertFalse(touching(new HeadlessWorld().place(1, 1, 0, Blocks.TORCH.defaultBlockState()), box), "torch");
        assertFalse(touching(new HeadlessWorld().place(1, 1, 0, Blocks.VINE.defaultBlockState()), box), "vine");
    }

    @Test
    void fencesAndPanesAreWalls() {
        // An unconnected fence post spans x 0.375..0.625 of its block, a pane post 0.4375..0.5625.
        HeadlessWorld fence = new HeadlessWorld().place(1, 1, 0, Blocks.OAK_FENCE.defaultBlockState());
        assertTrue(touching(fence, new AABB(1.375 - W - FLUSH, 1, 0.2, 1.375 - FLUSH, 1 + H, 0.8)), "fence");
        HeadlessWorld pane = new HeadlessWorld().place(1, 1, 0, Blocks.GLASS_PANE.defaultBlockState());
        assertTrue(touching(pane, new AABB(1.4375 - W - FLUSH, 1, 0.2, 1.4375 - FLUSH, 1 + H, 0.8)), "glass pane");
    }

    @Test
    void pastAnOuterCornerOrAtADiagonalDoesNotTouch() {
        HeadlessWorld world = column();
        assertFalse(touching(world, new AABB(-W - FLUSH, 1, 1.05, -FLUSH, 1 + H, 1.65)), "slid past the wall's end");
        assertFalse(touching(world, new AABB(-W, 1, -W, 0, 1 + H, 0)), "only a corner edge meets the column");
    }

    @Test
    void anInchlingSizedHitboxTouches() {
        double w = W * 0.25, h = H * 0.25;
        assertTrue(touching(column(), new AABB(-w - FLUSH, 1, 0.4, -FLUSH, 1 + h, 0.6)));
    }

    @Test
    void aboveTheTopOfAWallDoesNotHover() {
        HeadlessWorld lowWall = new HeadlessWorld().fill(0, 0, 0, 0, 0, 0);
        assertFalse(touching(lowWall, new AABB(-W - FLUSH, 1.2, 0.2, -FLUSH, 1.2 + H, 0.8)));
    }

    @Test
    void aPlayerThatWalkedIntoAWallStaysTouchingWithNoInput() {
        HeadlessWorld world = new HeadlessWorld().fill(-3, 0, -3, 3, 0, 3).fill(1, 1, -3, 1, 3, 3);
        HeadlessWorld.RigPlayer player = world.spawnAt(0.5, 1.0, 0.5);

        player.walk(0.6, 0.0);
        assertTrue(player.horizontalCollision, "the walk must be stopped by the wall, or this proves nothing");
        assertEquals(1.0, player.getBoundingBox().maxX, 1.0E-6, "collide leaves the hitbox flush");
        assertTrue(WallGrip.faceTouching(world.level(), player, player.getBoundingBox()));

        player.walk(0.0, 0.0);
        assertFalse(player.horizontalCollision, "with no input the next move does not collide");
        assertTrue(WallGrip.faceTouching(world.level(), player, player.getBoundingBox()),
            "so the hold must come from the face, not the collision flag");
    }
}
