package com.cyberday1.neoorigins.power.builtin.base;

import com.cyberday1.neoorigins.api.power.PowerConfiguration;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.api.power.PowerType;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.power.util.PowerUpkeep;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public abstract class AbstractTogglePower<C extends PowerConfiguration> extends PowerType<C>
        implements OffFlagToggle<C> {

    @Override
    public final boolean isActivePower() { return true; }

    /** A config with no toggle ({@link #hasToggle} false) takes no skill slot. */
    @Override
    public boolean isActivePower(C config) { return hasToggle(config); }

    @Override
    public final void onActivated(ServerPlayer player, C config) {
        // No key to switch it back on, so activate_power must not switch it off.
        if (!hasToggle(config)) return;
        PlayerOriginData data = player.getData(OriginAttachments.originData());
        String key = getToggleKey(config);
        String legacy = getLegacyToggleKey(config);
        boolean wasOff = data.isPowerToggledOff(key, legacy);

        if (wasOff) {
            data.setPowerToggledOff(key, legacy, false);
            onToggledOn(player, config);
            PowerUpkeep.announceToggle(player, PowerHolder.currentDispatchId(), true);
        } else {
            data.setPowerToggledOff(key, legacy, true);
            removeEffect(player, config);
            PowerUpkeep.announceToggle(player, PowerHolder.currentDispatchId(), false);
        }
        // Toggles count as activations in BOTH directions — the keypress always
        // does something. Listeners that care about direction can pair with a
        // power_active condition on the toggled power.
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatchPowerActivated(
            player, com.cyberday1.neoorigins.api.power.PowerHolder.currentDispatchId());
    }

    /**
     * Player and power ids whose top-level power_condition shut while the toggle
     * was on. removeEffect is not quiet for every toggle (phantom_form resyncs
     * abilities and zeroes fall distance), so it runs once, on the closing tick,
     * not on every shut one.
     */
    private static final java.util.Set<String> GATED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static String gateKey(ServerPlayer player) {
        return player.getUUID() + "|" + PowerHolder.currentDispatchId();
    }

    /**
     * A shut power_condition stops {@link #onTick}, which would leave whatever
     * tickEffect last applied in place. Take it off without touching the toggle
     * flag; the next open tick's tickEffect puts it back if the toggle is still on.
     */
    @Override
    public void onTickBlocked(ServerPlayer player, C config) {
        if (isToggledOff(player, config)) return;
        if (GATED.add(gateKey(player))) removeEffect(player, config);
    }

    @Override
    public final void onTick(ServerPlayer player, C config) {
        if (!GATED.isEmpty()) GATED.remove(gateKey(player));
        if (isToggledOff(player, config)) return;
        if (chargesUpkeep(config)) {
            ResourceLocation id = PowerHolder.currentDispatchId();
            PowerUpkeep.Verdict verdict = PowerUpkeep.tick(player, id, PowerUpkeep.forPower(id), hasToggle(config));
            switch (verdict) {
                case SHUT_OFF -> {
                    shutOffForUpkeep(player, config);
                    return;
                }
                // No toggle to switch off: the effect lapses until a charge is paid.
                case LAPSED -> {
                    removeEffect(player, config);
                    return;
                }
                case SUSPENDED -> { return; }
                default -> { }
            }
        }
        tickEffect(player, config);
    }

    /**
     * Whether this instance pays its authored upkeep. False for a config that
     * makes the power always-on (wraith_phase {@code always_on}): with no toggle
     * to switch off there is nothing a missed charge could do.
     */
    protected boolean chargesUpkeep(C config) { return true; }

    /** The player could not pay the upkeep: switch off as a keypress would. */
    private void shutOffForUpkeep(ServerPlayer player, C config) {
        setToggledOff(player, config, true);
        removeEffect(player, config);
        PowerUpkeep.announceShutOff(player);
    }

    @Override
    public void onRevoked(ServerPlayer player, C config) {
        if (!GATED.isEmpty()) GATED.remove(gateKey(player));
        PlayerOriginData data = player.getData(OriginAttachments.originData());
        data.setPowerToggledOff(getToggleKey(config), getLegacyToggleKey(config), false);
        PowerUpkeep.clearLapse(player, PowerHolder.currentDispatchId());
        removeEffect(player, config);
    }

    protected abstract void tickEffect(ServerPlayer player, C config);
    protected abstract void removeEffect(ServerPlayer player, C config);

    /**
     * Called once when the keybind flips the power from off → on (not on the
     * passive per-tick path and not when the power is first granted). Lets a
     * toggle deliver an immediate effect on activation — e.g. creative-flight
     * lifts the player off the ground so the keypress actually starts flight
     * instead of only arming the mayfly ability. Default: no-op.
     */
    protected void onToggledOn(ServerPlayer player, C config) {}

    public boolean isToggledOff(ServerPlayer player, C config) {
        return isToggledOff(player, config, PowerHolder.currentDispatchId());
    }

    /**
     * Toggle state for a named power, for callers that are not inside a
     * {@link PowerHolder} dispatch and so cannot rely on the ambient id. The HUD
     * sync reads holders directly, and without this it would resolve the legacy
     * key and report a stale answer once the player had actually toggled
     * anything.
     */
    public boolean isToggledOff(ServerPlayer player, C config, ResourceLocation id) {
        if (!hasToggle(config)) return false;
        PlayerOriginData data = player.getData(OriginAttachments.originData());
        return data.isPowerToggledOff(toggleKeyFor(id, config), getLegacyToggleKey(config));
    }

    /**
     * Writes the toggle flag. Split out from {@link #isToggledOff} only so both
     * halves of the state can be redirected together in a test double.
     */
    protected void setToggledOff(ServerPlayer player, C config, boolean off) {
        PlayerOriginData data = player.getData(OriginAttachments.originData());
        data.setPowerToggledOff(getToggleKey(config), getLegacyToggleKey(config), off);
    }

    /**
     * Forces this toggle off and tears its effect down, with none of the
     * keypress path's chat feedback or activation dispatch. Used by
     * {@code neoorigins:suppression}, which must not leave a player stranded
     * mid-transformation. Returns true if the toggle was on and is now off.
     */
    public boolean forceOff(ServerPlayer player, C config) {
        if (!hasToggle(config) || isToggledOff(player, config)) return false;
        setToggledOff(player, config, true);
        removeEffect(player, config);
        return true;
    }

    /**
     * Per-instance toggle key: the power's own resource id, so two powers of the
     * same type on one player keep independent toggle state.
     *
     * <p>This used to return {@code getClass().getName()} and nothing else, with
     * a note telling subclasses to override it with a config-derived
     * discriminator. No subclass ever did, so every pair of same-type toggles on
     * a player shared one flag: pressing the key on one silently flipped the
     * other. Deriving the key from the id instead fixes it for all of them at
     * once and cannot be forgotten by a new subclass, which is the same reason
     * {@link com.cyberday1.neoorigins.power.builtin.base.AbstractActivePower#getCooldownKey}
     * already works this way.
     */
    protected final String getToggleKey(C config) {
        return toggleKeyFor(PowerHolder.currentDispatchId(), config);
    }

    /** As {@link #getToggleKey}, for callers outside a {@link PowerHolder} dispatch. */
    protected final String toggleKeyFor(ResourceLocation id, C config) {
        return id != null ? id.toString() : getLegacyToggleKey(config);
    }

    /**
     * The pre-2.2.24 toggle key, read as a fallback so flags already in a save
     * survive the change. Subclasses that overrode the old key shape must
     * override this with the SAME formula they used before, or their players'
     * saved toggles will read as on after updating.
     */
    protected String getLegacyToggleKey(C config) {
        return getClass().getName();
    }

    @Override
    public final String legacyToggleKey(C config) { return getLegacyToggleKey(config); }

    /** False for a config authored with no toggle: always on, no key. */
    @Override
    public boolean hasToggle(C config) { return true; }
}
