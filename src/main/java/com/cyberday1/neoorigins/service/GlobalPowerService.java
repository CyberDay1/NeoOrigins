package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.data.GlobalPowerSetDataManager;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.network.NeoOriginsNetwork;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * Applies {@link com.cyberday1.neoorigins.api.global_power.GlobalPowerSet global
 * power sets} (Apoli {@code apoli:global} port) to players and mobs.
 *
 * <p><b>Players</b> — {@link #reconcilePlayer(ServerPlayer)} is idempotent: it
 * diffs the player's persisted global-grant ledger against the currently-matching
 * global powers, granting newly-added powers and revoking removed ones. It runs on
 * login and on datapack-sync ({@code /reload}). Granted powers flow through the
 * same dynamic-grant pipeline as the {@code grant_power} action, so they activate
 * via {@link ActiveOriginService}, persist across respawn, and survive reloads.
 *
 * <p><b>Mobs</b> — {@link #applyMobGlobalPowers(LivingEntity)} is one-shot at
 * spawn (FinalizeSpawn). Only powers whose type {@code appliesToMobs()} are
 * applied, via {@link PowerHolder#applyToMob}.
 */
public final class GlobalPowerService {

    private GlobalPowerService() {}

    /**
     * Bring the player's global-power grants in line with the loaded global power
     * sets. Newly-matching powers are granted (and fire {@code onGranted}); powers
     * no longer offered by any matching set are revoked (and fire {@code onRevoked},
     * unless still provided by an origin or API grant).
     */
    public static void reconcilePlayer(ServerPlayer player) {
        PlayerOriginData data = player.getData(OriginAttachments.originData());

        List<ResourceLocation> desired = GlobalPowerSetDataManager.INSTANCE.playerPowersOrdered();
        if (desired.isEmpty() && data.getGlobalGrantedPowers().isEmpty()) return;
        var desiredIds = new HashSet<>(desired);
        boolean changed = false;

        // Revoke powers the ledger owns but that are no longer desired.
        for (ResourceLocation powerId : new ArrayList<>(data.getGlobalGrantedPowers())) {
            if (desiredIds.contains(powerId)) continue;
            data.removeGlobalGrant(powerId);
            PowerGrantService.revokeDynamic(player, data, powerId);
            changed = true;
        }

        // Grant newly-desired powers (in order).
        for (ResourceLocation powerId : desired) {
            data.addGlobalGrant(powerId);
            var result = PowerGrantService.grantDynamic(player, data, powerId);
            if (result == PowerGrantService.DynamicGrantResult.UNKNOWN) {
                NeoOrigins.LOGGER.warn("[global-power] player set references unknown power '{}'", powerId);
            }
            changed |= result.added();
        }

        if (changed) {
            if (player.getHealth() > player.getMaxHealth()) {
                player.setHealth(player.getMaxHealth());
            }
            NeoOriginsNetwork.syncToPlayer(player);
        }
    }

    /**
     * Apply mob-applicable global powers to a freshly-spawned mob (FinalizeSpawn).
     * Only powers whose type {@code appliesToMobs()} are applied; everything else
     * is silently skipped, mirroring {@link MobOriginService}.
     */
    public static void applyMobGlobalPowers(LivingEntity mob) {
        List<ResourceLocation> powers =
            GlobalPowerSetDataManager.INSTANCE.mobPowersOrdered(mob.getType());
        if (powers.isEmpty()) return;
        for (ResourceLocation powerId : powers) {
            PowerHolder<?> holder = PowerDataManager.INSTANCE.getPower(powerId);
            if (holder == null || !holder.appliesToMobs()) continue;
            try {
                holder.applyToMob(mob);
            } catch (RuntimeException e) {
                NeoOrigins.LOGGER.error("[global-power] applyToMob failed for {} on {}",
                    powerId, mob.getType(), e);
            }
        }
    }
}
