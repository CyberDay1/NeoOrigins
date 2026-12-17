package com.cyberday1.neoorigins.client;

import net.minecraft.resources.Identifier;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Mob origins sent by the server for currently tracked entities, keyed by network ID. */
public final class ClientMobOriginCache {

    private static final Map<Integer, Identifier> ORIGINS = new ConcurrentHashMap<>();

    private ClientMobOriginCache() {}

    public static void set(int entityId, Optional<Identifier> originId) {
        originId.ifPresentOrElse(id -> ORIGINS.put(entityId, id),
            () -> ORIGINS.remove(entityId));
    }

    public static Identifier get(int entityId) {
        return ORIGINS.get(entityId);
    }

    public static void remove(int entityId) { ORIGINS.remove(entityId); }

    public static void clear() { ORIGINS.clear(); }
}
