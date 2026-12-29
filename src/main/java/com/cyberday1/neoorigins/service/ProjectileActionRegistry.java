package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.compat.action.EntityAction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Session-scoped registry of deferred actions keyed by projectile UUID.
 *
 * <p>When a {@code neoorigins:spawn_projectile} action fires with an
 * {@code on_hit_action} configured, the action is stored here against the
 * spawned projectile's UUID. On {@link net.neoforged.neoforge.event.entity.ProjectileImpactEvent}
 * the registered action is drained and invoked with an impact-position override
 * installed in {@link ActionContextHolder}.
 *
 * <p>Entries are drained on impact. A periodic cleanup sweeps entries older
 * than {@link #EXPIRY_TICKS} so long-lived / never-hit projectiles don't
 * pin actions in memory forever.
 */
public final class ProjectileActionRegistry {

    /** Max projectile lifetime we track — 60 seconds. Anything uncollected after that is orphaned. */
    private static final long EXPIRY_TICKS = 20L * 60L;

    private record Pending(EntityAction action, long registeredAtTick, UUID owner, UUID holder) {}

    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();

    private ProjectileActionRegistry() {}

    /** Both launch paths use the same server clock. Failed spawns cannot leave a callback. */
    public static boolean spawn(ServerLevel level, Entity entity, ServerPlayer owner, EntityAction action) {
        if (!level.addFreshEntity(entity) || entity.isRemoved()) return false;
        if (action != null && owner != null && entity instanceof Projectile) {
            UUID holder = BlockPlacementGuard.holderOf(owner).getUUID();
            PENDING.put(entity.getUUID(), new Pending(action, level.getServer().getTickCount(),
                owner.getUUID(), holder));
        }
        return true;
    }

    /** Register an already spawned projectile with a server-relative timestamp. */
    public static void register(UUID projectileUuid, EntityAction action, long serverTick) {
        PENDING.put(projectileUuid, new Pending(action, serverTick, null, null));
    }

    /** Drain and return the action registered for {@code projectileUuid}, if any. */
    public static EntityAction drain(UUID projectileUuid) {
        Pending p = PENDING.remove(projectileUuid);
        if (p == null) return null;
        if (p.holder == null || p.holder.equals(p.owner)) return p.action;
        // A delegated launch must still use the original holder's permissions. Store only
        // its UUID while the shot is in flight and skip the effect if the holder went away.
        return actor -> {
            var server = actor.level().getServer();
            ServerPlayer holder = server == null ? null : server.getPlayerList().getPlayer(p.holder);
            if (holder != null) BlockPlacementGuard.onBehalfOf(holder, () -> p.action.execute(actor));
        };
    }

    /**
     * Evict entries older than {@link #EXPIRY_TICKS}. Called periodically from
     * the server-tick loop — no-op if the map is empty.
     */
    public static void sweep(long currentTick) {
        if (PENDING.isEmpty()) return;
        // The server's 32-bit tick counter can wrap during a long-running session.
        PENDING.values().removeIf(p -> Integer.toUnsignedLong((int) (currentTick - p.registeredAtTick)) >= EXPIRY_TICKS);
    }

    public static void tick(int serverTick) {
        if (serverTick % 20 == 0) sweep(serverTick);
    }

    public static void discard(UUID projectile) {
        PENDING.remove(projectile);
    }

    public static void playerLeft(UUID player) {
        PENDING.values().removeIf(p -> player.equals(p.owner) || player.equals(p.holder));
    }

    public static void clear() {
        PENDING.clear();
    }

    /** For diagnostics. */
    public static int size() { return PENDING.size(); }
}
