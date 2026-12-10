package com.cyberday1.neoorigins.client;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Whether a resource bar should be drawn, and the first-spend memory that
 * decision needs (#105).
 *
 * <p>Native bars hide when full (a NeoOrigins default, not Apoli's: Apoli
 * always draws resource bars, so an Apoli-format bar with hud_render sets
 * {@code alwaysShow}). 32 of the 33 shipped bars that hide also start at max,
 * so a new player saw nothing at all. A bar the player has never spent
 * therefore keeps rendering; once spent, hide-when-full resumes. Cooldown
 * bars show only while cooling down.
 *
 * <p>Deliberately free of Minecraft types so the rule is unit-testable.
 */
// hub: neoorigins/resource-bar-first-spend.md
public final class ResourceBarVisibility {

    /**
     * Resource keys seen below full since the last origins sync. Not persisted:
     * {@link ClientResourceState#clear()} resets it on every SyncOriginsPayload,
     * which the server sends on join, respawn and origin change.
     */
    private static final Set<String> SPENT = ConcurrentHashMap.newKeySet();

    /** {@code cooldownReady} of a resource bar: the spend rule below applies. */
    public static final int NOT_COOLDOWN = 0;
    /** A cooldown bar that is full when ready (an active power's hud_render bar). */
    public static final int READY_AT_MAX = 1;
    /** A cooldown bar that is empty when ready (origins:cooldown, an inverted active bar). */
    public static final int READY_AT_MIN = 2;

    private ResourceBarVisibility() {}

    /**
     * The draw rule. {@code alwaysShow} is the {@code hud_render.always_render}
     * opt-in and wins outright; otherwise a bar below full always draws, and a
     * full bar draws only while the resource is still unspent.
     */
    public static boolean shouldDraw(boolean alwaysShow, float fraction, boolean spent) {
        return alwaysShow || fraction < 1.0f || !spent;
    }

    /**
     * The draw rule with cooldown bars: as Apoli does, a cooldown bar shows only
     * while cooling down, so it hides whenever it sits at its ready end.
     */
    public static boolean shouldDraw(boolean alwaysShow, float fraction, boolean spent, int cooldownReady) {
        if (alwaysShow) return true;
        if (cooldownReady == READY_AT_MAX) return fraction < 1.0f;
        if (cooldownReady == READY_AT_MIN) return fraction > 0.0f;
        return shouldDraw(false, fraction, spent);
    }

    /** {@link #shouldDraw(boolean, float, boolean)} against the live spend memory. */
    public static boolean shouldDraw(String key, boolean alwaysShow, float fraction) {
        return shouldDraw(alwaysShow, fraction, hasBeenSpent(key));
    }

    /** {@link #shouldDraw(boolean, float, boolean, int)} against the live spend memory. */
    public static boolean shouldDraw(String key, boolean alwaysShow, float fraction, int cooldownReady) {
        return shouldDraw(alwaysShow, fraction, hasBeenSpent(key), cooldownReady);
    }

    /**
     * Records a synced value. Every path that lowers a resource syncs the new
     * value, so "seen below full" catches every spender without any power
     * implementation having to report one.
     */
    public static void observe(String key, float fraction) {
        if (fraction < 1.0f) SPENT.add(key);
    }

    public static boolean hasBeenSpent(String key) {
        return SPENT.contains(key);
    }

    /** Session reset. Keys are not pruned per-resource — a stale key costs a string. */
    public static void reset() {
        SPENT.clear();
    }
}
