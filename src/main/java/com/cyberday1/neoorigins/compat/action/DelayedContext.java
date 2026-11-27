package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.compat.condition.ConditionParser;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import net.minecraft.world.entity.LivingEntity;

import java.util.UUID;

/**
 * The dispatch context a {@code delay} carries to its action (#158). Captured when the
 * delay is scheduled and reinstated around the action, so a delayed
 * {@code remove_from_set} or {@code target_action} still has the hit, kill or
 * interaction it was scheduled from.
 */
final class DelayedContext {

    private DelayedContext() {}

    /**
     * Stands in for a context whose target died or unloaded before the delay ran. No
     * reader recognises it, so the action sees no target, but {@code remove_from_set}
     * can still remove the UUID. {@code targetUuid} is null when the original context
     * gave the set verbs no target.
     */
    record DepartedTarget(UUID targetUuid) {}

    private record Captured(Object context, LivingEntity target, boolean targetWasAlive) {}

    /** The context active now, or null outside any dispatch. */
    static Object capture() {
        Object ctx = ActionContextHolder.get();
        if (ctx == null) return null;
        LivingEntity target = ConditionParser.extractTarget(ctx);
        return new Captured(ctx, target, target != null && target.isAlive());
    }

    /** Runs {@code action} under {@code captured}, then restores whatever was active before. */
    static void run(Object captured, Runnable action) {
        Object prev = ActionContextHolder.set(resolve(captured));
        try {
            action.run();
        } finally {
            ActionContextHolder.restore(prev);
        }
    }

    private static Object resolve(Object captured) {
        if (!(captured instanceof Captured c)) return null;
        LivingEntity t = c.target();
        // A kill's target is already dead when scheduled; it only departs once removed.
        if (t != null && (t.isRemoved() || (c.targetWasAlive() && !t.isAlive()))) {
            return new DepartedTarget(ActionParser.extractBientityTarget(c.context()) != null ? t.getUUID() : null);
        }
        return c.context();
    }
}
