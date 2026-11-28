package com.cyberday1.neoorigins.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The sneak-hold rule, without the world: sneaking is required and each exclusion refuses. */
class WallGripTest {

    @Test
    void sneakingWithTheHoldTagHolds() {
        assertTrue(WallGrip.mayHold(true, false, false, false, true));
    }

    @Test
    void notSneakingNeverHolds() {
        assertFalse(WallGrip.mayHold(false, false, false, false, true));
    }

    @Test
    void flyingFallFlyingOrRidingRefuses() {
        assertFalse(WallGrip.mayHold(true, true, false, false, true), "creative flight");
        assertFalse(WallGrip.mayHold(true, false, true, false, true), "elytra");
        assertFalse(WallGrip.mayHold(true, false, false, true, true), "riding");
    }

    @Test
    void withoutTheHoldTagNothingHolds() {
        assertFalse(WallGrip.mayHold(true, false, false, false, false), "allow_holding:false");
    }

    @Test
    void reachStaysUnderTheServerFloatingCheck() {
        // ServerGamePacketListenerImpl counts a player as floating when the hitbox
        // inflated by 1/16 holds only air. A hold must never reach that far.
        assertTrue(WallGrip.REACH < 0.0625);
    }
}
