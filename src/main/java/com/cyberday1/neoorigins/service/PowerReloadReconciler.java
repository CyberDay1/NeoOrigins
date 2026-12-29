package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.data.PowerDataManager.Definitions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Moves online players onto the new origin memberships and power definitions.
 * A power still held through any layer, dynamic grant or API grant keeps its
 * state (resource values, toggles, cooldowns) if its definition did not change.
 */
public final class PowerReloadReconciler {

    private PowerReloadReconciler() {}

    private record LifecycleKey(UUID player, ResourceLocation power) {}
    private record LifecyclePass(Set<LifecycleKey> grants, Set<LifecycleKey> revokes) {}
    private static final ThreadLocal<LifecyclePass> PASS = new ThreadLocal<>();

    /** A parent may forward a hook or grant/revoke a child during reconciliation. Run each once. */
    public static boolean dispatchLifecycle(ServerPlayer player, ResourceLocation id, boolean grant) {
        LifecyclePass pass = PASS.get();
        return pass == null || (grant ? pass.grants() : pass.revokes()).add(new LifecycleKey(player.getUUID(), id));
    }

    private static Definitions before;
    private static Map<UUID, Set<ResourceLocation>> heldBefore;

    /** Called before a power reload replaces anything. Keeps the oldest pending snapshot. */
    public static synchronized void captureBeforeReload() {
        if (before != null) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getPlayerList().getPlayers().isEmpty()) return;
        Map<UUID, Set<ResourceLocation>> held = new HashMap<>();
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            held.put(sp.getUUID(), Set.copyOf(ActiveOriginService.activePowerIds(sp)));
        }
        before = PowerDataManager.INSTANCE.definitions();
        heldBefore = held;
    }

    /** Called once the reload has reached online players (datapack sync). */
    public static synchronized void afterReload(Collection<ServerPlayer> players) {
        if (before == null) return;
        try {
            Definitions after = PowerDataManager.INSTANCE.definitions();
            int total = 0;
            for (ServerPlayer sp : players) {
                Set<ResourceLocation> held = heldBefore.get(sp.getUUID());
                if (held == null) continue;
                int n = reconcile(sp, before, after, held, ActiveOriginService.activePowerIds(sp));
                if (n > 0) com.cyberday1.neoorigins.network.NeoOriginsNetwork.syncToPlayer(sp);
                total += n;
            }
            NeoOrigins.LOGGER.info("Reload: reconciled {} change(s) to held powers", total);
        } finally {
            before = null;
            heldBefore = null;
        }
    }

    /**
     * Revoke lost powers through the old generation and grant new ones through
     * the new generation. A definition change on its own rebinds the effect
     * without reporting a change of ownership.
     */
    public static int reconcile(ServerPlayer player, Definitions before, Definitions after,
                                Set<ResourceLocation> heldBefore, Set<ResourceLocation> heldNow) {
        Set<ResourceLocation> changedIds = new java.util.LinkedHashSet<>(heldBefore);
        changedIds.addAll(heldNow);
        changedIds.removeIf(id -> {
            PowerHolder<?> old = heldBefore.contains(id) ? before.holder(id) : null;
            PowerHolder<?> now = heldNow.contains(id) ? after.holder(id) : null;
            if (old == null || now == null) return old == now;
            return Objects.equals(before.fingerprint(id), after.fingerprint(id));
        });
        if (changedIds.isEmpty()) return 0;

        float maxHealthBefore = player.getMaxHealth();
        Set<ResourceLocation> actualBefore = Set.copyOf(ActiveOriginService.activePowerIds(player));
        LifecyclePass previous = PASS.get();
        PASS.set(new LifecyclePass(new java.util.HashSet<>(), new java.util.HashSet<>()));
        try {
            // Finish old effects before applying any new effects. Nested API revocations
            // must see the old definitions too, not just EmbeddedPower.holder().
            com.cyberday1.neoorigins.data.EmbeddedPowerLoading.withGeneration(before, () -> {
                for (ResourceLocation id : changedIds) {
                    if (!heldBefore.contains(id)) continue;
                    PowerHolder<?> old = before.holder(id);
                    if (old == null) continue;
                    if (heldNow.contains(id)) old.onRevoked(player);
                    else PowerGrantService.fireRevoked(player, id, old);
                }
            });
            for (ResourceLocation id : changedIds) {
                PowerHolder<?> now = after.holder(id);
                if (now == null || !heldNow.contains(id)) continue;
                // A parent's revoke may have ended its child grant. The parent's new
                // onGranted can recreate it; applying it again here would leak effects.
                if (actualBefore.contains(id) && !ActiveOriginService.activePowerIds(player).contains(id)) continue;
                if (heldBefore.contains(id)) now.onGranted(player);
                else PowerGrantService.fireGranted(player, id, now);
            }
        } finally {
            if (previous == null) PASS.remove(); else PASS.set(previous);
        }
        ActiveOriginService.invalidate(player.getUUID());
        PowerGrantService.reconcileHealth(player, maxHealthBefore);
        return changedIds.size();
    }
}
