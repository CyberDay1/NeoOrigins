package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.network.payload.SyncAbilitySlotsPayload;
import com.cyberday1.neoorigins.network.payload.SyncCooldownPayload;
import com.cyberday1.neoorigins.power.builtin.base.AbstractActivePower;
import com.cyberday1.neoorigins.service.ActiveOriginService;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/** The slot roster, class binding and their matching cooldown updates. */
final class AbilitySync {
    private AbilitySync() {}

    /**
     * The one power the Class Skill key fires for this player, or {@code null} when
     * the class layer has no active power at all.
     *
     * <p>The class layer has exactly one slot, so the binding is decided entirely by
     * which holder {@link ActiveOriginService#activeClassPowers} puts first — the
     * origin's declared {@code powers} order, filtered to slot-occupying types. Split
     * out of the handler so the selection can be driven headlessly; the handler does
     * nothing else to choose.
     */
    // hub: neoorigins/class-skill-slot.md
    static PowerHolder<?> classPowerForKeypress(ServerPlayer player) {
        List<PowerHolder<?>> classActives = ActiveOriginService.activeClassPowers(player);
        return classActives.isEmpty() ? null : classActives.get(0);
    }

    static void syncCooldownForPower(ServerPlayer sp, String powerId, int totalTicks) {
        List<PowerHolder<?>> actives = ActiveOriginService.activePowers(sp);
        for (int i = 0; i < actives.size() && i < 6; i++) {
            if (actives.get(i).id().toString().equals(powerId)) {
                syncCooldownIfStarted(sp, actives.get(i), i, totalTicks);
                return;
            }
        }
        PowerHolder<?> classPower = classPowerForKeypress(sp);
        if (classPower != null && classPower.id().toString().equals(powerId)) {
            syncCooldownIfStarted(sp, classPower, -1, totalTicks);
        }
    }

    static void syncCooldownIfStarted(ServerPlayer sp, PowerHolder<?> holder, int slot) {
        syncCooldownIfStarted(sp, holder, slot, -1);
    }

    /** {@code totalOverride} below 0 uses the power's own cooldown length. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static void syncCooldownIfStarted(ServerPlayer sp, PowerHolder<?> holder, int slot, int totalOverride) {
        String key;
        int totalTicks;
        String icon = "";
        boolean countdown = false;

        if (holder.type() instanceof AbstractActivePower) {
            AbstractActivePower ap = (AbstractActivePower) holder.type();
            AbstractActivePower.Config cfg = (AbstractActivePower.Config) holder.config();
            // getCooldownKey's default reads currentDispatchId(). Out here that is
            // null, or another power's id when a revoke or trigger_cooldown runs
            // inside that power's dispatch (#177), so resolve it as this holder.
            key = holder.asDispatch(() -> ap.getCooldownKey(cfg));
            // Resolve dynamic cooldown (cooldown_resource) so the ring total
            // matches the live counter value, not just the fixed cooldownTicks().
            totalTicks = ap.resolveCooldown(sp, cfg);
            icon = cfg.cooldownIcon();
            countdown = cfg.cooldownCountdown();
        } else if (holder.type() instanceof com.cyberday1.neoorigins.compat.CompatPower
                && holder.config() instanceof com.cyberday1.neoorigins.compat.CompatPower.Config cc
                && cc.cooldownTicks() > 0) {
            // Route B compat powers store cooldowns keyed by power ID string.
            // (A reverse lookup through getPowers() missed them: they are injected.)
            key = holder.id().toString();
            totalTicks = cc.cooldownTicks();
        } else {
            return;
        }

        if (totalOverride >= 0) totalTicks = totalOverride;
        // A power whose hud_render draws its own cooldown bar would otherwise
        // show a second bar in the ability cluster, on the same row.
        if (com.cyberday1.neoorigins.compat.CompatAttachments.drawsOwnCooldownBar(sp, holder.id().toString())) return;
        PlayerOriginData data = sp.getData(OriginAttachments.originData());
        int remaining = data.remainingCooldown(key, sp.tickCount);
        if (remaining > 0) {
            PacketDistributor.sendToPlayer(sp, new SyncCooldownPayload(slot, totalTicks, remaining, icon, countdown));
        }
    }

    static void syncAbilitySlotsToPlayer(ServerPlayer player) {
        List<SyncAbilitySlotsPayload.Entry> entries = new ArrayList<>();
        List<PowerHolder<?>> actives = ActiveOriginService.activePowers(player);
        for (int i = 0; i < Math.min(actives.size(), 6); i++) {
            entries.add(abilitySlotEntry(i, actives.get(i)));
        }
        List<PowerHolder<?>> classActives = ActiveOriginService.activeClassPowers(player);
        if (!classActives.isEmpty()) {
            entries.add(abilitySlotEntry(-1, classActives.get(0)));
        }
        PacketDistributor.sendToPlayer(player, new SyncAbilitySlotsPayload(entries));
        // A full sync clears the client's cooldowns (handleSyncOrigins) and a roster
        // change can move a power to another slot; re-send the running ones (#177).
        for (int i = 0; i < Math.min(actives.size(), 6); i++) {
            syncCooldownIfStarted(player, actives.get(i), i);
        }
        if (!classActives.isEmpty()) {
            syncCooldownIfStarted(player, classActives.get(0), -1);
        }
    }

    private static SyncAbilitySlotsPayload.Entry abilitySlotEntry(int slot, PowerHolder<?> holder) {
        String icon = "";
        boolean alwaysShow = false;
        boolean countdown = false;
        if (holder.config() instanceof com.cyberday1.neoorigins.power.builtin.base.HudIconConfig hic) {
            icon = hic.cooldownIcon();
            alwaysShow = hic.alwaysShowIcon();
        }
        if (holder.config() instanceof AbstractActivePower.Config ac) {
            countdown = ac.cooldownCountdown();
        }
        boolean toggleable = PowerSnapshot.isToggleLike(holder);
        return new SyncAbilitySlotsPayload.Entry(slot, holder.id(), icon, toggleable, alwaysShow, countdown);
    }
}
