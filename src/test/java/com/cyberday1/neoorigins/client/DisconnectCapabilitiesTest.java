package com.cyberday1.neoorigins.client;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DisconnectCapabilitiesTest {
    @Test
    void firstMovementInNextWorldCannotUsePreviousWorldPhasing() {
        var power = ResourceLocation.parse("test:ghost");
        try {
            ClientActivePowers.set(Map.of(power, true), Set.of("no_physics", "wall_phase", "phase_blocked:minecraft:stone"),
                Map.of(power, Optional.of(power)));
            assertTrue(ClientActivePowers.hasCapability("no_physics"));
            NeoOriginsClientEvents.onClientPlayerLoggingOut(null);
            assertFalse(ClientActivePowers.hasCapability("no_physics"));
            assertFalse(ClientActivePowers.hasCapability("wall_phase"));
            assertFalse(ClientActivePowers.hasPower(power));
            assertTrue(ClientActivePowers.grantLayers().isEmpty());
            assertTrue(ClientActivePowers.phaseBlockedBlocks().isEmpty());
            ClientActivePowers.set(Map.of(power, true), Set.of("wall_phase"));
            assertTrue(ClientActivePowers.hasCapability("wall_phase"));
        } finally {
            ClientActivePowers.clear();
        }
    }
}
