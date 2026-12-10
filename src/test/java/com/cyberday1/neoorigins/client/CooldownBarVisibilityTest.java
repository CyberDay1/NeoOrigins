package com.cyberday1.neoorigins.client;

import org.junit.jupiter.api.Test;

import static com.cyberday1.neoorigins.client.ResourceBarVisibility.NOT_COOLDOWN;
import static com.cyberday1.neoorigins.client.ResourceBarVisibility.READY_AT_MAX;
import static com.cyberday1.neoorigins.client.ResourceBarVisibility.READY_AT_MIN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cooldown bars show only while cooling down, as Apoli draws them: never at
 * their ready end, spent or not. Resource bars keep the first-spend rule.
 */
class CooldownBarVisibilityTest {

    private static final float[] FRACTIONS = {0.0f, 0.25f, 0.999f, 1.0f};

    @Test
    void aBarReadyWhenFullHidesAtFullAndShowsBelowIt() {
        for (boolean spent : new boolean[] {false, true}) {
            assertFalse(ResourceBarVisibility.shouldDraw(false, 1.0f, spent, READY_AT_MAX), "ready, spent=" + spent);
            assertTrue(ResourceBarVisibility.shouldDraw(false, 0.0f, spent, READY_AT_MAX), "just used");
            assertTrue(ResourceBarVisibility.shouldDraw(false, 0.999f, spent, READY_AT_MAX), "one tick left");
        }
    }

    @Test
    void aBarReadyWhenEmptyHidesAtEmptyAndShowsAboveIt() {
        for (boolean spent : new boolean[] {false, true}) {
            assertFalse(ResourceBarVisibility.shouldDraw(false, 0.0f, spent, READY_AT_MIN), "ready, spent=" + spent);
            assertTrue(ResourceBarVisibility.shouldDraw(false, 1.0f, spent, READY_AT_MIN), "just armed");
            assertTrue(ResourceBarVisibility.shouldDraw(false, 0.25f, spent, READY_AT_MIN), "counting down");
        }
    }

    @Test
    void aResourceBarKeepsTheFirstSpendRule() {
        for (boolean always : new boolean[] {false, true}) {
            for (float f : FRACTIONS) {
                for (boolean spent : new boolean[] {false, true}) {
                    assertEquals(ResourceBarVisibility.shouldDraw(always, f, spent),
                        ResourceBarVisibility.shouldDraw(always, f, spent, NOT_COOLDOWN),
                        "always=" + always + " f=" + f + " spent=" + spent);
                }
            }
        }
    }
}
