package com.cyberday1.neoorigins.event;

import net.minecraft.world.entity.EntitySpawnReason;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A villager killed by a zombie near a ward used to crash the server or vanish (#190). */
class SpawnWardConversionTest {

    @Test
    void wardsStopSpawnsButNotConversions() {
        assertFalse(WorldPowerEvents.wardsApplyTo(EntitySpawnReason.CONVERSION));
        assertTrue(WorldPowerEvents.wardsApplyTo(EntitySpawnReason.NATURAL));
        assertTrue(WorldPowerEvents.wardsApplyTo(EntitySpawnReason.SPAWNER));
    }
}
