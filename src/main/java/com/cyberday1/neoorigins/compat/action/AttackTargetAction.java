package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.mixin.LivingEntityAttackStrengthAccessor;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.cyberday1.neoorigins.service.BlockPlacementGuard;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * {@code neoorigins:attack_target}: the power's caster hits the target through vanilla's
 * {@code Player#attack}. The caster is always the holder, never the player an action runs on
 * for them, so a struck player never swings back. Routing table: docs/actions/targeted.md.
 */
final class AttackTargetAction {

    private AttackTargetAction() {}

    /** Casters with an attack_target on the stack. A hit's own on-hit powers cannot start another. */
    private static final ThreadLocal<Set<UUID>> SWINGING = ThreadLocal.withInitial(HashSet::new);

    static EntityAction entityAction(boolean useCooldown) {
        return subject -> {
            ServerPlayer caster = BlockPlacementGuard.holderOf(subject);
            strike(caster, target(caster, subject, ActionContextHolder.get()), useCooldown);
        };
    }

    static TargetAction targetAction(boolean useCooldown) {
        return (target, actor) -> {
            if (actor != null) strike(BlockPlacementGuard.holderOf(actor), target, useCooldown);
        };
    }

    /** Who {@code caster} hits when the action runs on {@code subject} under {@code ctx}. */
    static Entity target(ServerPlayer caster, ServerPlayer subject, Object ctx) {
        // Run on another player for the caster, that player is the target, unless it only
        // fired the caster's projectile.
        if (caster != subject && !(ctx instanceof EventPowerIndex.ProjectileHitContext hit
                && hit.projectile().getOwner() == subject)) {
            return subject;
        }
        if (ctx instanceof EventPowerIndex.HitDealtContext hit) return hit.target();
        return ActionParser.extractBientityTarget(ctx);
    }

    /** One swing by {@code caster}. False when nothing was attempted. */
    static boolean strike(ServerPlayer caster, Entity target, boolean useCooldown) {
        if (caster == null || target == null || target == caster) return false;
        if (!caster.isAlive() || caster.isSpectator() || !target.isAlive() || target.isRemoved()
                || target.level() != caster.level()) {
            return false;
        }
        Set<UUID> swinging = SWINGING.get();
        if (!swinging.add(caster.getUUID())) return false;
        try {
            if (useCooldown || !(caster instanceof LivingEntityAttackStrengthAccessor ticker)) {
                caster.attack(target);
            } else {
                int saved = ticker.neoorigins$getAttackStrengthTicker();
                ticker.neoorigins$setAttackStrengthTicker(
                    (int) Math.ceil(caster.getCurrentItemAttackStrengthDelay()) + 1);
                try {
                    caster.attack(target);
                } finally {
                    ticker.neoorigins$setAttackStrengthTicker(saved);
                }
            }
        } finally {
            swinging.remove(caster.getUUID());
        }
        return true;
    }
}
