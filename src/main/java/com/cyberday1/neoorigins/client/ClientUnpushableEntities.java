package com.cyberday1.neoorigins.client;

import java.util.Collection;
import java.util.Set;

/** Entities that cannot push the local player. Holds no client classes, since shared mixins read it. */
public final class ClientUnpushableEntities {
    private static volatile Set<Integer> ids = Set.of();

    private ClientUnpushableEntities() {}

    public static void set(Collection<Integer> entityIds) {
        ids = Set.copyOf(entityIds);
    }

    public static boolean contains(int entityId) {
        return ids.contains(entityId);
    }
}
