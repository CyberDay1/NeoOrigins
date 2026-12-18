package com.cyberday1.neoorigins.network;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Short-lived input and editor limits. Handlers call these on the server thread.
 * Group by UUID so logout can discard all of one player's limits in one lookup.
 * Ability cooldowns live separately on the player attachment.
 */
final class NetworkRateLimits {
    private static final int INPUT_DELAY_TICKS = 5;
    private static final Map<UUID, NetworkRateLimits> SESSIONS = new ConcurrentHashMap<>();

    private final Map<Integer, Long> slots = new HashMap<>();
    private final Map<String, Long> keys = new HashMap<>();
    private final Map<String, Long> creatorActions = new HashMap<>();

    private NetworkRateLimits() {}

    static NetworkRateLimits forPlayer(UUID id) {
        return SESSIONS.computeIfAbsent(id, ignored -> new NetworkRateLimits());
    }

    static void clear(UUID id) {
        SESSIONS.remove(id);
    }

    // Use level game time for input. Entity tick counts restart on respawn.
    boolean allowSlot(int slot, long gameTime) {
        return allow(slots, slot, gameTime, INPUT_DELAY_TICKS);
    }

    boolean allowKey(String key, long gameTime) {
        return allow(keys, key, gameTime, INPUT_DELAY_TICKS);
    }

    boolean allowCreator(String action, long nowMs, long cooldownMs) {
        return allow(creatorActions, action, nowMs, cooldownMs);
    }

    private static <K> boolean allow(Map<K, Long> accepted, K key, long now, long delay) {
        Long last = accepted.get(key);
        if (last != null && now - last < delay) return false;
        accepted.put(key, now);
        return true;
    }
}
