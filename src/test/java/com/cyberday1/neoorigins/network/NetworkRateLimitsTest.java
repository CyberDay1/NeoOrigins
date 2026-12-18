package com.cyberday1.neoorigins.network;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkRateLimitsTest {
    @Test
    void duplicatePacketsDoNotExtendTheWindowOrBlockOtherInputs() {
        UUID id = UUID.randomUUID();
        try {
            NetworkRateLimits limits = NetworkRateLimits.forPlayer(id);
            assertTrue(limits.allowSlot(0, 100));
            assertTrue(limits.allowSlot(1, 100));
            assertFalse(limits.allowSlot(0, 104));
            assertTrue(limits.allowSlot(0, 105));
            assertTrue(limits.allowCreator("save", 100, 1500));
            assertTrue(limits.allowCreator("apply", 100, 3000));
            assertFalse(limits.allowCreator("save", 1599, 1500));
            assertTrue(limits.allowCreator("save", 1600, 1500));
            assertFalse(limits.allowCreator("apply", 1600, 3000));
        } finally {
            NeoOriginsNetwork.clearDebounce(id);
        }
    }

    @Test
    void logoutDropsEveryLimitForJustOnePlayer() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        try {
            for (UUID id : java.util.List.of(first, second)) {
                NetworkRateLimits limits = NetworkRateLimits.forPlayer(id);
                assertTrue(limits.allowSlot(0, 100));
                assertTrue(limits.allowKey("key.test", 100));
                assertTrue(limits.allowCreator("save", 100, 1500));
            }
            NeoOriginsNetwork.clearDebounce(first);
            NeoOriginsNetwork.clearDebounce(first);
            NetworkRateLimits fresh = NetworkRateLimits.forPlayer(first);
            assertTrue(fresh.allowSlot(0, 101));
            assertTrue(fresh.allowKey("key.test", 101));
            assertTrue(fresh.allowCreator("save", 101, 1500));

            NetworkRateLimits other = NetworkRateLimits.forPlayer(second);
            assertFalse(other.allowSlot(0, 101));
            assertFalse(other.allowKey("key.test", 101));
            assertFalse(other.allowCreator("save", 101, 1500));
        } finally {
            NeoOriginsNetwork.clearDebounce(first);
            NeoOriginsNetwork.clearDebounce(second);
        }
    }
}
