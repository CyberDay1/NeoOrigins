package com.cyberday1.neoorigins.event;

import net.minecraft.world.entity.MobSpawnType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A villager killed by a zombie near a ward used to crash the server or vanish (#190). */
class SpawnWardConversionTest {

    @Test
    void wardsStopSpawnsButNotConversions() {
        assertFalse(WorldPowerEvents.wardsApplyTo(MobSpawnType.CONVERSION));
        assertTrue(WorldPowerEvents.wardsApplyTo(MobSpawnType.NATURAL));
        assertTrue(WorldPowerEvents.wardsApplyTo(MobSpawnType.SPAWNER));
    }
}
