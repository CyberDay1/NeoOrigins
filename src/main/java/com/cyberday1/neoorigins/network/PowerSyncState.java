package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.power.builtin.BreathInFluidPower;
import com.cyberday1.neoorigins.power.builtin.BreathOutOfFluidPower;
import com.cyberday1.neoorigins.power.builtin.PosePower;
import com.cyberday1.neoorigins.power.capability.IgnoreFluidCapabilities;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Per-session sync history and rules for changes visible to clients. */
final class PowerSyncState {
    private PowerSyncState() {}

    // Store only the last published values. A throttled change must stay pending.
    private record Sent(Set<String> tags, Optional<ResourceLocation> morph, int tick) {}

    private static final Map<UUID, Sent> LAST_SENT = new ConcurrentHashMap<>();

    static void remember(ServerPlayer player, Set<String> tags, Optional<ResourceLocation> morph) {
        LAST_SENT.put(player.getUUID(), new Sent(tags, morph, player.tickCount));
    }

    static void clearPhaseGate(UUID uuid) {
        LAST_SENT.remove(uuid);
    }

    static boolean shouldSync(ServerPlayer player, Set<String> tags, Optional<ResourceLocation> morph) {
        Sent previous = LAST_SENT.get(player.getUUID());
        if (previous == null) return true;
        if (previous.tags().equals(tags) && previous.morph().equals(morph)) return false;
        if (movementTagMoved(previous.tags(), tags)) return true;
        // The entity tick counter can restart on respawn. Never wait for the old counter.
        return player.tickCount < previous.tick()
            || player.tickCount - previous.tick() >= THROTTLED_RESYNC_TICKS;
    }

    /**
     * Fewest ticks between two throttled resyncs (a morph, or a client-read tag
     * outside {@link #MOVEMENT_TAGS}), so a flickering condition can't spam full
     * syncs. A change held back by it is still pending and lands on a later tick.
     */
    static final int THROTTLED_RESYNC_TICKS = 5;

    /**
     * Tags the client predicts its own movement from on both sides. A stale
     * client view of one rubber-bands the player (#109), so a flip resyncs on the
     * tick it happens, unthrottled.
     */
    private static final Set<String> MOVEMENT_TAGS = Set.of(
        "wall_phase", "no_physics", "wall_climb", com.cyberday1.neoorigins.util.WallGrip.HOLD,
        com.cyberday1.neoorigins.power.builtin.CobwebAffinityPower.WEB_CLIMB,
        "forced_swimming", "cobweb_selection_passthrough",
        PosePower.ForcedPose.SWIMMING.tag(), PosePower.ForcedPose.CROUCHING.tag(),
        PosePower.ForcedPose.STANDING.tag(),
        IgnoreFluidCapabilities.MARKER, IgnoreFluidCapabilities.PHYSICS_MARKER,
        com.cyberday1.neoorigins.power.builtin.PreventActionPower.PREVENT_SWIM,
        BreathInFluidPower.CAPABILITY_PREFIX + "water", BreathInFluidPower.CAPABILITY_PREFIX + "lava",
        "ignore_water", BreathOutOfFluidPower.DRAIN_CAPABILITY);

    /** Per-fluid {@code ignore_fluid} tags, which flip under a marker another power keeps set. */
    private static final List<String> MOVEMENT_PREFIXES = List.of(
        IgnoreFluidCapabilities.PREFIX, IgnoreFluidCapabilities.PHYSICS_PREFIX);

    /**
     * Every other tag the client reads from the synced set: glide, flight, fluid
     * walking, cobweb and slowdown handling, air control and mining speed; the
     * HUD-bar, vision, overlay and shader effects; and the tint and wings other
     * viewers render from the same sync. Each flip resyncs, throttled.
     */
    private static final Set<String> CLIENT_TAGS = Set.of(
        "natural_glide", "flight",
        com.cyberday1.neoorigins.power.builtin.ElytraFlightPower.CAP_RENDER_ELYTRA,
        com.cyberday1.neoorigins.power.builtin.ElytraFlightPower.CAP_RENDER_ELYTRA_ALWAYS,
        "walk_on_water", "walk_on_lava", "no_slowdown", "cobweb_affinity",
        com.cyberday1.neoorigins.power.builtin.LikeAirPower.CAPABILITY,
        com.cyberday1.neoorigins.power.builtin.UnderwaterMiningSpeedPower.CAPABILITY,
        "enhanced_vision", "lava_vision", "hide_hunger_bar", "hide_air_bar",
        BreathOutOfFluidPower.DRIES_OUT_CAPABILITY);

    /** Client-read tags that carry a payload after their prefix. */
    private static final List<String> CLIENT_PREFIXES = List.of(
        com.cyberday1.neoorigins.compat.MermodTailStyle.PREFIX,
        com.cyberday1.neoorigins.power.builtin.ElytraFlightPower.CAP_TEXTURE_PREFIX,
        com.cyberday1.neoorigins.power.builtin.LavaVisionPower.CAPABILITY_PREFIX,
        com.cyberday1.neoorigins.power.builtin.PhaseBlacklist.CAPABILITY_PREFIX,
        com.cyberday1.neoorigins.power.builtin.WraithPhasePower.OBSCURED_VISION_PREFIX,
        "overlay:", "shader:", "model_color:",
        com.cyberday1.neoorigins.power.builtin.BareHandToolPower.CAPABILITY_PREFIX,
        com.cyberday1.neoorigins.power.builtin.BreakSpeedModifierPower.CAPABILITY_PREFIX);

    /**
     * The subset of {@code capabilities} the client reads: the tags in
     * {@link #MOVEMENT_TAGS} and {@link #CLIENT_TAGS}, and those under their
     * prefixes. The per-tick resync fires when this set changes, so a tag the
     * client reads but this misses goes stale on the client after a gate flip.
     * Server-only tags are left out, so their flips cost nothing.
     */
    static Set<String> phaseGateSignature(Set<String> capabilities) {
        Set<String> held = null;
        for (String cap : capabilities) {
            if (!isMovementTag(cap) && !CLIENT_TAGS.contains(cap) && !hasPrefix(cap, CLIENT_PREFIXES)) continue;
            if (held == null) held = new HashSet<>();
            held.add(cap);
        }
        return held == null ? Set.of() : held;
    }

    private static boolean isMovementTag(String cap) {
        return MOVEMENT_TAGS.contains(cap) || hasPrefix(cap, MOVEMENT_PREFIXES);
    }

    private static boolean hasPrefix(String cap, List<String> prefixes) {
        for (String prefix : prefixes) {
            if (cap.startsWith(prefix)) return true;
        }
        return false;
    }

    /** True if a movement tag is in one signature but not the other. */
    static boolean movementTagMoved(Set<String> before, Set<String> after) {
        if (before == after) return false;
        for (String cap : after) {
            if (!before.contains(cap) && isMovementTag(cap)) return true;
        }
        for (String cap : before) {
            if (!after.contains(cap) && isMovementTag(cap)) return true;
        }
        return false;
    }
}
