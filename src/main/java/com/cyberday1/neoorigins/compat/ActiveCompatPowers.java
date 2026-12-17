package com.cyberday1.neoorigins.compat;

import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Server-thread registrations keyed by the granted ID. Login and respawn may repeat a grant. */
final class ActiveCompatPowers<T> {
    private final Map<UUID, Map<String, T>> active = new HashMap<>();

    CompatPower.Config bind(String id, T power) {
        return CompatPower.Config.builder()
            .onGranted(player -> active.computeIfAbsent(player.getUUID(), key -> new TreeMap<>()).put(id, power))
            .onRevoked(player -> {
                var powers = active.get(player.getUUID());
                if (powers != null && powers.remove(id, power) && powers.isEmpty()) remove(player.getUUID());
            }).build();
    }

    Collection<T> held(ServerPlayer player) {
        var powers = active.get(player.getUUID());
        return powers == null ? List.of() : powers.values();
    }

    boolean isEmpty() { return active.isEmpty(); }
    void clear() { active.clear(); }
    void remove(UUID id) { active.remove(id); }
}
