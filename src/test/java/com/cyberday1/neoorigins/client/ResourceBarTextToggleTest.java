package com.cyberday1.neoorigins.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A bar's own Name / Count toggle against the client-wide switch: with no
 * toggle the switch decides, and a toggle wins over it either way, so names
 * off everywhere but on for stamina shows only stamina's (Deano 12-11).
 */
class ResourceBarTextToggleTest {

    @Test
    void noToggleFollowsTheSwitch() {
        assertTrue(ResourceHudPositions.textShown(null, true));
        assertFalse(ResourceHudPositions.textShown(null, false));
    }

    @Test
    void aToggleWinsOverTheSwitchBothWays() {
        assertTrue(ResourceHudPositions.textShown(true, false), "on for this bar, off everywhere else");
        assertFalse(ResourceHudPositions.textShown(false, true), "off for this bar, on everywhere else");
        assertTrue(ResourceHudPositions.textShown(true, true));
        assertFalse(ResourceHudPositions.textShown(false, false));
    }

    @Test
    void aClickFlipsWhatTheBarShowsAndBackToTheSwitchDropsTheEntry() {
        assertEquals(Boolean.FALSE, ResourceHudPositions.flipped(null, true));
        assertEquals(Boolean.TRUE, ResourceHudPositions.flipped(null, false));
        assertNull(ResourceHudPositions.flipped(false, true), "back on, as the switch says");
        assertNull(ResourceHudPositions.flipped(true, false), "back off, as the switch says");
        // An entry that agrees with the switch (from a hand-edited file) still flips what shows.
        assertEquals(Boolean.FALSE, ResourceHudPositions.flipped(true, true));
        assertEquals(Boolean.TRUE, ResourceHudPositions.flipped(false, false));
    }
}
