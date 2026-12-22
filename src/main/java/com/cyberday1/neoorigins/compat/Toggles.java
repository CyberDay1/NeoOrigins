package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.power.builtin.TogglePower;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

/**
 * Single entry point for reading and writing per-player toggle states.
 *
 * <p>Toggle state is stored in {@link CompatAttachments#toggleState()}
 * keyed by power id (e.g. {@code "mypack:my_toggle"}). The map is sparse —
 * powers that have never been flipped don't have an entry. {@link #isOn}
 * resolves the configured {@code default} from the registered
 * {@link TogglePower} when no entry exists, so JSON-declared
 * {@code "default": true} actually means "on until flipped off."
 *
 * <p>Pack authors don't see this class directly — they use:
 * <ul>
 *   <li>{@code origins:power_active { power: "..." }} — read</li>
 *   <li>{@code neoorigins:toggle { power: "...", value?: bool }} — write</li>
 * </ul>
 * Internal callers (mixins, custom power types) can use this facade instead
 * of going through the attachment manually.
 */
public final class Toggles {

    private Toggles() {}

    /** Current value, falling back to the registered TogglePower's {@code default} if unset. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static boolean isOn(Player player, String powerId) {
        // Resolve pre-2.2.8 slash-form synthetic sub-power ids to their canonical
        // underscore ids so toggles inside an origins:multiple keep resolving.
        powerId = CompatAttachments.resolveLegacySyntheticId(powerId);
        // Off-flag toggles (AbstractTogglePower, toggleable persistent_effect, etc.)
        // store their state in PlayerOriginData, not CompatAttachments.
        ResourceLocation id;
        try {
            id = ResourceLocation.parse(powerId);
        } catch (Exception e) {
            return false;
        }
        var holder = PowerDataManager.INSTANCE.getPower(id);
        // A keyless one (hasToggle false) is never off, so it reads on too.
        if (holder != null && player instanceof net.minecraft.server.level.ServerPlayer sp
                && holder.type() instanceof com.cyberday1.neoorigins.power.builtin.base.OffFlagToggle) {
            var toggle = (com.cyberday1.neoorigins.power.builtin.base.OffFlagToggle) holder.type();
            return !toggle.isToggledOff(sp, holder.config(), holder.id());
        }
        // Fall back to compat TogglePower facade
        boolean def = resolveDefault(powerId);
        return player.getData(CompatAttachments.toggleState()).isActive(powerId, def);
    }

    /** True when the holder's type keeps an off-flag toggle and its config actually has one. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static boolean isOffFlagToggle(com.cyberday1.neoorigins.api.power.PowerHolder<?> holder) {
        return holder.type() instanceof com.cyberday1.neoorigins.power.builtin.base.OffFlagToggle toggle
            && toggle.hasToggle(holder.config());
    }

    /**
     * Multiple expansion resolves sibling ids before dispatch. A raw addon action can still
     * contain a selector. Only a unique stored match is safe without a parent.
     */
    public static void applyAction(Player player, String powerId, Boolean value) {
        if (powerId.startsWith("*:*_")) {
            String suffix = powerId.substring(3);
            String match = null;
            for (String id : player.getData(CompatAttachments.toggleState()).getStates().keySet()) {
                if (id.indexOf('*') >= 0 || !id.endsWith(suffix)) continue;
                if (match != null) return;
                match = id;
            }
            if (match == null) return;
            powerId = match;
        }
        if (value == null) flip(player, powerId);
        else setOn(player, powerId, value);
    }

    /** Force the toggle to a specific value. */
    public static void setOn(Player player, String powerId, boolean value) {
        player.getData(CompatAttachments.toggleState()).set(CompatAttachments.resolveLegacySyntheticId(powerId), value);
    }

    /** Flip the current value (resolving the default first if no entry exists) and return the new value. */
    public static boolean flip(Player player, String powerId) {
        boolean cur = isOn(player, powerId);
        setOn(player, powerId, !cur);
        return !cur;
    }

    /**
     * Resolve the configured default by looking up the registered power.
     * Falls back to {@code false} for non-toggle powers or unknown ids.
     */
    private static boolean resolveDefault(String powerId) {
        if (powerId == null || powerId.isBlank()) return false;
        ResourceLocation id;
        try {
            id = ResourceLocation.parse(powerId);
        } catch (Exception e) {
            return false;
        }
        var holder = PowerDataManager.INSTANCE.getPower(id);
        if (holder == null) return false;
        if (holder.type() instanceof TogglePower
            && holder.config() instanceof TogglePower.Config cfg) {
            return cfg.defaultValue();
        }
        return false;
    }
}
