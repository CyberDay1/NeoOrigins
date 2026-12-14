package com.cyberday1.neoorigins.compat.condition;

import net.minecraft.server.level.ServerPlayer;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@code neoorigins:delay}: debounces an inner condition on world game time.
 * Turns true once the inner condition has passed for {@code trueTicks}, and
 * stays true for {@code falseTicks} after the last tick it was armed.
 *
 * <p>State is per parsed instance per player UUID, so a datapack reload (which
 * re-parses) starts fresh. Instances register weakly so logout and respawn can
 * clear one player everywhere without keeping a stale instance alive.
 * Mutated on the server thread only, like {@code climbing_gate}.
 */
public final class DelayCondition implements EntityCondition {

    /** Every live instance, held weakly so a reload's old instances can be collected. */
    private static final Set<DelayCondition> LIVE =
        Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final long NONE = Long.MIN_VALUE;

    private final EntityCondition inner;
    private final int trueTicks;
    private final int falseTicks;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();

    DelayCondition(EntityCondition inner, int trueTicks, int falseTicks) {
        this.inner = inner;
        this.trueTicks = trueTicks;
        this.falseTicks = falseTicks;
        LIVE.add(this);
    }

    @Override
    public boolean test(ServerPlayer player) {
        State st = states.computeIfAbsent(player.getUUID(), k -> new State());
        long now = player.level().getGameTime();
        if (st.computing) return st.lastResult;        // self-reference via power_active
        if (st.lastTick == now) return st.lastResult;  // one answer per tick
        if (st.lastTick != NONE && now < st.lastTick) st.reset(); // time ran backwards
        boolean innerTrue;
        st.computing = true;
        try {
            innerTrue = inner.test(player);
        } finally {
            st.computing = false;
        }
        boolean result;
        if (innerTrue) {
            if (st.trueSince == NONE) st.trueSince = now;
            if (now - st.trueSince >= trueTicks) {
                st.lastArmed = now;
                result = true;
            } else {
                result = holding(st, now);
            }
        } else {
            st.trueSince = NONE;
            result = holding(st, now);
        }
        st.lastTick = now;
        st.lastResult = result;
        return result;
    }

    private boolean holding(State st, long now) {
        return st.lastArmed != NONE && now - st.lastArmed <= falseTicks;
    }

    /** Drops one player's state from every live instance (logout, respawn). */
    public static void clearPlayer(UUID uuid) {
        synchronized (LIVE) {
            for (DelayCondition d : LIVE) d.states.remove(uuid);
        }
    }

    /** Test hook: whether this instance holds state for the player. */
    boolean hasState(UUID uuid) {
        return states.containsKey(uuid);
    }

    private static final class State {
        long lastTick = NONE;
        long trueSince = NONE;
        long lastArmed = NONE;
        boolean lastResult;
        boolean computing;

        void reset() {
            lastTick = NONE;
            trueSince = NONE;
            lastArmed = NONE;
            lastResult = false;
        }
    }
}
