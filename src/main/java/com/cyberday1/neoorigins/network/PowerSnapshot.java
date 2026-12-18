package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.compat.CompatPower;
import com.cyberday1.neoorigins.power.builtin.ConditionPassivePower;
import com.cyberday1.neoorigins.power.builtin.EntityModelPower;
import com.cyberday1.neoorigins.power.builtin.PersistentEffectPower;
import com.cyberday1.neoorigins.power.builtin.PosePower;
import com.cyberday1.neoorigins.power.builtin.base.AbstractTogglePower;
import com.cyberday1.neoorigins.power.morph.MorphSpec;
import com.cyberday1.neoorigins.service.ActiveOriginService;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * One synchronous send or gate check. Membership comes from gameplay's
 * tier-aware, dimension-filtered list, including dynamic and addon grants.
 * Never cache this snapshot across ticks: gates and toggles can change
 * independently of membership. A closed gate suppresses capabilities and
 * morphs, but the power and its toggle state still belong in the roster.
 */
final class PowerSnapshot {
    private final List<PowerHolder<?>> holders;
    private Set<String> capabilities;
    private BitSet disabled;
    private Map<ResourceLocation, Boolean> powers;
    private Optional<ResourceLocation> morphPower = Optional.empty();
    private EntityModelPower.Config morph;

    PowerSnapshot(ServerPlayer player) {
        // The ordered roster is immutable. A gate callback may change membership
        // for the next check, but must not alter the packet for this pass.
        holders = ActiveOriginService.allPowers(player);
        for (int i = 0; i < holders.size(); i++) {
            PowerHolder<?> holder = holders.get(i);
            if (CompatPower.canSkipCapabilityCheck(holder)) continue;
            if (isToggleLike(holder) && isToggleLikeOff(player, holder)) {
                if (disabled == null) disabled = new BitSet();
                disabled.set(i);
                continue;
            }
            if (!holder.isConditionSatisfied(player)) continue;
            var tags = holder.capabilities(player);
            if (!tags.isEmpty()) capabilities().addAll(tags);
            if (holder.type() instanceof EntityModelPower) {
                if (morphPower.isEmpty()) morphPower = Optional.of(holder.id());
                if (morph == null && holder.config() instanceof EntityModelPower.Config cfg) morph = cfg;
            }
        }
    }

    Optional<ResourceLocation> morphPower() {
        return morphPower;
    }

    Set<String> clientTags() {
        return capabilities == null ? Set.of() : PowerSync.phaseGateSignature(capabilities);
    }

    // Gate checks usually have no tags. Keep the mutable set for packet consumers.
    Set<String> capabilities() {
        if (capabilities == null) capabilities = new HashSet<>();
        return capabilities;
    }

    // Most gate checks never send a packet. Materialize the wire map only
    // on demand, without calling any toggle or addon condition a second time.
    Map<ResourceLocation, Boolean> powers() {
        if (powers == null) {
            powers = new HashMap<>();
            for (int i = 0; i < holders.size(); i++) {
                powers.put(holders.get(i).id(), disabled == null || !disabled.get(i));
            }
        }
        return powers;
    }

    // Resolve the first active model on the server only when sending it.
    Optional<MorphSpec> morphSpec() {
        return morph == null ? Optional.empty() : Optional.of(morph.resolve());
    }

    /**
     * True for powers whose keybind flips an on/off state the HUD should mirror:
     * {@link AbstractTogglePower} subclasses, plus {@code persistent_effect},
     * {@code condition_passive} and {@code pose} powers authored with
     * {@code "toggleable": true}.
     */
    static boolean isToggleLike(PowerHolder<?> holder) {
        if (holder.type() instanceof AbstractTogglePower<?>) return true;
        if (holder.type() instanceof PersistentEffectPower
                && holder.config() instanceof PersistentEffectPower.Config pc) {
            return pc.toggleable();
        }
        if (holder.type() instanceof ConditionPassivePower
                && holder.config() instanceof ConditionPassivePower.Config cc) {
            return cc.toggleable();
        }
        if (holder.type() instanceof PosePower
                && holder.config() instanceof PosePower.Config pp) {
            return pp.toggleable();
        }
        return false;
    }

    /** Current on/off state for a toggle-like power (true = currently switched off). */
    private static boolean isToggleLikeOff(ServerPlayer player, PowerHolder<?> holder) {
        if (holder.type() instanceof AbstractTogglePower<?>) {
            @SuppressWarnings({"unchecked", "rawtypes"})
            AbstractTogglePower tp = (AbstractTogglePower) holder.type();
            return tp.isToggledOff(player, holder.config(), holder.id());
        }
        if (holder.type() instanceof PersistentEffectPower pep
                && holder.config() instanceof PersistentEffectPower.Config pc) {
            return pep.isToggledOff(player, pc, holder.id());
        }
        if (holder.type() instanceof ConditionPassivePower cpp
                && holder.config() instanceof ConditionPassivePower.Config cc) {
            return cpp.isToggledOff(player, cc, holder.id());
        }
        if (holder.type() instanceof PosePower pp
                && holder.config() instanceof PosePower.Config pc) {
            return pp.isToggledOff(player, pc, holder.id());
        }
        return false;
    }
}
