package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.api.event.PowerGrantedEvent;
import com.cyberday1.neoorigins.api.event.PowerRevokedEvent;
import com.cyberday1.neoorigins.api.power.GrantPowerResult;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.attachment.PlayerOriginData.PowerGrant;
import com.cyberday1.neoorigins.compat.OriginsMultipleExpander;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.network.NeoOriginsNetwork;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Java API grants are kept per source so two addons never
 * clobber each other. A power is granted ({@code onGranted}) when the first holder of any kind
 * appears and revoked when the last one goes; origins, dynamic grants and every API source count.
 */
public final class PowerGrantService {

    private PowerGrantService() {}

    public static GrantPowerResult grant(ServerPlayer player, ResourceLocation power, ResourceLocation source,
                                         @Nullable ResourceLocation layer) {
        List<ResourceLocation> leaves = expand(power);
        if (!hasDefinition(leaves)) {
            return GrantPowerResult.UNKNOWN_POWER;
        }
        PlayerOriginData data = player.getData(OriginAttachments.originData());
        var existing = data.getPowerGrant(power, source);
        if (existing.isPresent() && java.util.Objects.equals(existing.get().layer(), layer)) {
            return GrantPowerResult.ALREADY_GRANTED;
        }
        Set<ResourceLocation> before = ActiveOriginService.activePowerIds(player);
        data.addPowerGrant(new PowerGrant(power, source, layer));
        float maxHealthBefore = player.getMaxHealth();
        for (ResourceLocation id : leaves) {
            if (!before.contains(id)) fireGranted(player, id);
        }
        finish(player, maxHealthBefore);
        return existing.isPresent() ? GrantPowerResult.UPDATED : GrantPowerResult.GRANTED;
    }

    private static boolean hasDefinition(List<ResourceLocation> leaves) {
        for (var id : leaves) {
            if (PowerDataManager.INSTANCE.getPower(id) != null) return true;
        }
        return false;
    }

    public static boolean revoke(ServerPlayer player, ResourceLocation power, ResourceLocation source) {
        PlayerOriginData data = player.getData(OriginAttachments.originData());
        var grant = data.getPowerGrant(power, source);
        if (grant.isEmpty()) return false;
        removeAndRevoke(player, List.of(grant.get()));
        return true;
    }

    /** Revokes {@code source}'s grants whose power matches {@code filter}. @return how many were removed. */
    public static int revokeMatching(ServerPlayer player, ResourceLocation source, Predicate<PowerHolder<?>> filter) {
        PlayerOriginData data = player.getData(OriginAttachments.originData());
        List<PowerGrant> matching = new ArrayList<>();
        for (PowerGrant g : data.getPowerGrants()) {
            if (!g.source().equals(source)) continue;
            for (ResourceLocation id : expand(g.power())) {
                PowerHolder<?> holder = PowerDataManager.INSTANCE.getPower(id);
                if (holder != null && filter.test(holder)) {
                    matching.add(g);
                    break;
                }
            }
        }
        if (!matching.isEmpty()) removeAndRevoke(player, matching);
        return matching.size();
    }

    public static Set<ResourceLocation> granted(ServerPlayer player, ResourceLocation source) {
        Set<ResourceLocation> ids = new LinkedHashSet<>();
        for (PowerGrant g : player.getData(OriginAttachments.originData()).getPowerGrants()) {
            if (g.source().equals(source)) ids.add(g.power());
        }
        return ids;
    }

    private static void removeAndRevoke(ServerPlayer player, Collection<PowerGrant> grants) {
        PlayerOriginData data = player.getData(OriginAttachments.originData());
        Set<ResourceLocation> before = ActiveOriginService.activePowerIds(player);
        data.removePowerGrants(grants::contains);
        Set<ResourceLocation> after = ActiveOriginService.activePowerIds(player);
        float maxHealthBefore = player.getMaxHealth();
        Set<ResourceLocation> done = new HashSet<>();
        for (PowerGrant g : grants) {
            for (ResourceLocation id : expand(g.power())) {
                if (before.contains(id) && !after.contains(id) && done.add(id)) fireRevoked(player, id);
            }
        }
        finish(player, maxHealthBefore);
    }

    /** The registered holder ids behind a power id: itself, or a {@code multiple}'s leaf sub-powers. */
    public static List<ResourceLocation> expand(ResourceLocation power) {
        var map = OriginsMultipleExpander.MULTIPLE_EXPANSION_MAP;
        if (!map.containsKey(power)) return List.of(power);
        List<ResourceLocation> leaves = new ArrayList<>();
        Set<ResourceLocation> visited = new HashSet<>();
        ArrayDeque<ResourceLocation> pending = new ArrayDeque<>(map.get(power));
        while (!pending.isEmpty()) {
            ResourceLocation id = pending.pop();
            if (!visited.add(id)) continue;
            List<ResourceLocation> children = map.get(id);
            if (children != null) pending.addAll(children);
            else leaves.add(id);
        }
        return leaves;
    }

    /** The leaf power ids the player's API grants hold right now. */
    public static Set<ResourceLocation> grantedLeafIds(PlayerOriginData data) {
        Set<ResourceLocation> ids = new LinkedHashSet<>();
        addGrantedLeafIds(data, ids);
        return ids;
    }

    /** Merge into the caller's working set without building a second set of leaf IDs. */
    static void addGrantedLeafIds(PlayerOriginData data, Set<ResourceLocation> ids) {
        var grants = data.getPowerGrants();
        if (grants.isEmpty()) return;
        // Ordinary grants are already leaves. Expand each multiple only once,
        // even if several addons share it. Keep first-grant order for callers.
        Set<ResourceLocation> expanded = null;
        for (var grant : grants) {
            var power = grant.power();
            if (!OriginsMultipleExpander.MULTIPLE_EXPANSION_MAP.containsKey(power)) {
                ids.add(power);
            } else {
                if (expanded == null) expanded = new HashSet<>();
                if (expanded.add(power)) ids.addAll(expand(power));
            }
        }
    }

    /** True when an API grant holds {@code powerId} (a leaf id). */
    public static boolean isGranted(PlayerOriginData data, ResourceLocation powerId) {
        for (var grant : data.getPowerGrants()) {
            if (expand(grant.power()).contains(powerId)) return true;
        }
        return false;
    }

    /** Both /power has and the power condition accept the id itself or any leaf of a multiple. */
    public static boolean holdsPower(PlayerOriginData data, ResourceLocation power) {
        if (holdsId(data, power)) return true;
        if (!OriginsMultipleExpander.MULTIPLE_EXPANSION_MAP.containsKey(power)) return false;
        for (ResourceLocation leaf : expand(power)) {
            if (holdsId(data, leaf)) return true;
        }
        return false;
    }

    private static boolean holdsId(PlayerOriginData data, ResourceLocation id) {
        return data.hasDynamicGrant(id) || data.hasGlobalGrant(id) || ActiveOriginService.originGrants(data, id);
    }

    // Actions, /power and global sets share one dynamic flag per id. These paths
    // post the NeoForge event only. Each caller keeps its own sync policy.
    public enum DynamicGrantResult {
        UNKNOWN, UNCHANGED, SHARED, APPLIED;

        public boolean added() {
            return this == SHARED || this == APPLIED;
        }
    }

    public static DynamicGrantResult grantDynamic(ServerPlayer player, PlayerOriginData data, ResourceLocation id) {
        PowerHolder<?> holder = PowerDataManager.INSTANCE.getPower(id);
        if (holder == null) return DynamicGrantResult.UNKNOWN;
        if (!data.addDynamicGrant(id)) return DynamicGrantResult.UNCHANGED;
        if (ActiveOriginService.originGrants(data, id)) return DynamicGrantResult.SHARED;
        notifyGranted(player, holder);
        return DynamicGrantResult.APPLIED;
    }

    /** Clear even a stale flag. Only a removed grant with a definition needs a client sync. */
    public static boolean revokeDynamic(ServerPlayer player, PlayerOriginData data, ResourceLocation id) {
        if (!data.removeDynamicGrant(id)) return false;
        PowerHolder<?> holder = PowerDataManager.INSTANCE.getPower(id);
        if (holder == null) return false;
        if (!ActiveOriginService.originGrants(data, id)) notifyRevoked(player, holder);
        return true;
    }

    private static void notifyGranted(ServerPlayer player, PowerHolder<?> holder) {
        holder.onGranted(player);
        NeoForge.EVENT_BUS.post(new PowerGrantedEvent(player, holder));
    }

    static void fireGranted(ServerPlayer player, ResourceLocation id) {
        PowerHolder<?> holder = PowerDataManager.INSTANCE.getPower(id);
        if (holder != null) fireGranted(player, id, holder);
    }

    static void fireGranted(ServerPlayer player, ResourceLocation id, PowerHolder<?> holder) {
        notifyGranted(player, holder);
        EventPowerIndex.dispatch(player, EventPowerIndex.Event.GAINED, id);
        com.cyberday1.neoorigins.compat.kubejs.KubeJSEventBridge.firePowerGranted(player, id);
    }

    private static void notifyRevoked(ServerPlayer player, PowerHolder<?> holder) {
        holder.onRevoked(player);
        NeoForge.EVENT_BUS.post(new PowerRevokedEvent(player, holder));
    }

    static void fireRevoked(ServerPlayer player, ResourceLocation id) {
        PowerHolder<?> holder = PowerDataManager.INSTANCE.getPower(id);
        if (holder == null) return;
        fireRevoked(player, id, holder);
    }

    static void fireRevoked(ServerPlayer player, ResourceLocation id, PowerHolder<?> holder) {
        notifyRevoked(player, holder);
        EventPowerIndex.dispatch(player, EventPowerIndex.Event.LOST, id);
        com.cyberday1.neoorigins.compat.kubejs.KubeJSEventBridge.firePowerRevoked(player, id);
    }

    /** Fill only newly gained hearts so a lateral change cannot heal existing damage. */
    static void reconcileHealth(ServerPlayer player, float maxHealthBefore) {
        float after = player.getMaxHealth();
        if (after > maxHealthBefore) {
            player.setHealth(Math.min(player.getHealth() + (after - maxHealthBefore), after));
        } else if (player.getHealth() > after) {
            player.setHealth(after);
        }
    }

    private static void finish(ServerPlayer player, float maxHealthBefore) {
        reconcileHealth(player, maxHealthBefore);
        NeoOriginsNetwork.syncToPlayer(player);
    }
}
