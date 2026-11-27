package com.cyberday1.neoorigins.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The HUD editor's resize step. It snaps to the 25% grid, so a size the origin
 * editor's slider left between steps still moves one step each way, and a bar
 * stepped back to 100% is exactly 1.0, which drops its saved entry.
 */
class HudScaleStepTest {

    private static final float UP = HudScaleStep.STEP;
    private static final float DOWN = -HudScaleStep.STEP;

    @Test
    void stepsOnTheGrid() {
        assertEquals(1.25f, HudScaleStep.step(1.0f, UP));
        assertEquals(0.75f, HudScaleStep.step(1.0f, DOWN));
        assertEquals(1.0f, HudScaleStep.step(1.25f, DOWN));
    }

    @Test
    void holdsAtTheBounds() {
        assertEquals(2.0f, HudScaleStep.step(2.0f, UP));
        assertEquals(0.5f, HudScaleStep.step(0.5f, DOWN));
    }

    @Test
    void snapsASliderValueToTheGrid() {
        assertEquals(1.5f, HudScaleStep.step(1.37f, UP));
        assertEquals(1.25f, HudScaleStep.step(1.37f, DOWN));
        assertEquals(1.25f, HudScaleStep.step(1.13f, UP));
        assertEquals(1.0f, HudScaleStep.step(1.13f, DOWN));
    }

    /** A slider float a hair off the grid still moves a whole step, not 0.00001. */
    @Test
    void aHairOffTheGridStillMovesAStep() {
        assertEquals(1.0f, HudScaleStep.step(1.2500001f, DOWN));
        assertEquals(1.5f, HudScaleStep.step(1.2499999f, UP));
    }

    /** Every slider value from 0.50 to 2.00: each press moves the right way, at most a step, onto the grid. */
    @Test
    void everyStartingSizeMovesOneWayOntoTheGrid() {
        for (int c = 50; c <= 200; c++) {
            float current = c / 100f;
            float up = HudScaleStep.step(current, UP);
            float down = HudScaleStep.step(current, DOWN);
            assertTrue(up >= current && down <= current, "wrong direction from " + current + ": " + down + " / " + up);
            assertTrue(up > current || current >= HudScaleStep.MAX, "stuck going up from " + current);
            assertTrue(down < current || current <= HudScaleStep.MIN, "stuck going down from " + current);
            assertTrue(up - current <= HudScaleStep.STEP + 0.01f && current - down <= HudScaleStep.STEP + 0.01f,
                "more than a step from " + current + ": " + down + " / " + up);
            assertEquals(0f, up % HudScaleStep.STEP, "off the grid: " + up);
            assertEquals(0f, down % HudScaleStep.STEP, "off the grid: " + down);
        }
    }
}
