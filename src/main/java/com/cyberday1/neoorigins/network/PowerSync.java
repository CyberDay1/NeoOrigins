package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.network.payload.MorphEntityEventPayload;
import com.cyberday1.neoorigins.network.payload.RemovePlayerPowersPayload;
import com.cyberday1.neoorigins.network.payload.SyncActivePowersPayload;
import com.cyberday1.neoorigins.network.payload.SyncElytraFlightPayload;
import com.cyberday1.neoorigins.network.payload.SyncFoodNutritionPayload;
import com.cyberday1.neoorigins.network.payload.SyncInvisibilityArmorPayload;
import com.cyberday1.neoorigins.network.payload.SyncPlayerMorphPayload;
import com.cyberday1.neoorigins.network.payload.SyncPlayerPowersPayload;
import com.cyberday1.neoorigins.network.payload.TriggerMorphAnimationPayload;
import com.cyberday1.neoorigins.power.builtin.BreathInFluidPower;
import com.cyberday1.neoorigins.power.builtin.BreathOutOfFluidPower;
import com.cyberday1.neoorigins.power.builtin.PosePower;
import com.cyberday1.neoorigins.power.capability.IgnoreFluidCapabilities;
import com.cyberday1.neoorigins.power.morph.MorphSpec;
import com.cyberday1.neoorigins.service.ActiveOriginService;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Owner, tracking and initial observer sends share one live power evaluation per update. */
final class PowerSync {
    private PowerSync() {}

    /**
     * The layer each API-granted leaf power belongs to on the info screen: its grant's
     * layer, or empty when the grant names none. A layer-tied grant wins over an untied
     * grant of the same power.
     */
    static Map<ResourceLocation, Optional<ResourceLocation>> apiGrantLayers(ServerPlayer player) {
        Map<ResourceLocation, Optional<ResourceLocation>> out = new LinkedHashMap<>();
        for (var grant : player.getData(OriginAttachments.originData()).getPowerGrants()) {
            Optional<ResourceLocation> layer = Optional.ofNullable(grant.layer());
            for (ResourceLocation id : com.cyberday1.neoorigins.service.PowerGrantService.expand(grant.power())) {
                out.merge(id, layer, (a, b) -> a.isPresent() ? a : b);
            }
        }
        return out;
    }

    static void syncActivePowersToPlayer(ServerPlayer player) {
        syncActivePowersToPlayer(player, collectActivePowers(player));
    }

    private static void syncActivePowersToPlayer(ServerPlayer player, PowerSnapshot snapshot) {
        var powerMap = snapshot.powers();
        var capabilities = snapshot.capabilities();
        // Remember the client-read tags we just published so the per-tick
        // detector (resyncIfPhaseGateFlipped) re-sends only when a gate flip
        // actually moves one of them.
        LAST_CLIENT_CAPS.put(player.getUUID(), phaseGateSignature(capabilities));
        LAST_MORPH.put(player.getUUID(), snapshot.morphPower());
        LAST_SYNC_TICK.put(player.getUUID(), player.tickCount);
        PacketDistributor.sendToPlayer(player,
            new SyncActivePowersPayload(powerMap, capabilities, apiGrantLayers(player)));
        // Keep the HUD ability-slot roster in lockstep with the active-powers
        // map — same change triggers, same connection ordering.
        AbilitySync.syncAbilitySlotsToPlayer(player);
        // modify_food_nutrition config values, for the AppleSkin food preview.
        // The active-powers map above carries power ids only, not their config,
        // so the client can't work out what a held cod is worth without this.
        syncFoodNutritionToPlayer(player);
        // Morph state (entity_model power) must reach every client that can see
        // this player, not just the player themselves — broadcast it separately.
        broadcastMorphState(player, snapshot.morphSpec());
        // Same for the invisibility armor-hide flag (neoorigins:invisibility with
        // render_armor:false) — every viewer's armor-layer mixin needs it.
        broadcastInvisibilityArmor(player, hidesArmorWhenInvisible(powerMap));
        // Same for the cosmetic wings (render_elytra + optional texture, from any
        // flight power that asks) — every viewer's elytra render layer needs it.
        broadcastElytraFlight(player, capabilities);
        // Per-player, all-viewer state for the Figura soft-dep API: broadcast this
        // player's origins + powers + capabilities to every client that can see
        // them (and themselves), reusing the same powerMap/capabilities already
        // computed above so it stays in lockstep with the local-only sync.
        broadcastPlayerPowers(player, powerMap, capabilities);
    }

    /**
     * Broadcast a player's full NeoOrigins state (origins + powers + capabilities)
     * to every client tracking them AND the player themselves, for the Figura
     * soft-dep API. Reuses the already-collected {@code powerMap}/{@code capabilities}
     * from {@link #syncActivePowersToPlayer}. Reads the chosen-origins map straight
     * from the attachment (not filtered by dimension — origin selection is
     * dimension-agnostic; only the derived powers/caps are dimension-gated).
     */
    private static void broadcastPlayerPowers(ServerPlayer player,
                                              Map<ResourceLocation, Boolean> powerMap,
                                              Set<String> capabilities) {
        PlayerOriginData data = player.getData(OriginAttachments.originData());
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
            new SyncPlayerPowersPayload(player.getId(), player.getUUID(),
                new HashMap<>(data.getOrigins()), new HashMap<>(powerMap),
                new HashSet<>(capabilities), data.getEvolutionTier()));
    }

    static void sendTrackingStateTo(ServerPlayer observer, ServerPlayer tracked) {
        PowerSnapshot snapshot = collectActivePowers(tracked);
        sendMorphStateTo(observer, tracked, snapshot);
        sendInvisibilityArmorStateTo(observer, tracked, snapshot);
        sendElytraFlightStateTo(observer, tracked, snapshot);
        sendPlayerPowersStateTo(observer, tracked, snapshot);
    }

    static void sendPlayerPowersStateTo(ServerPlayer observer, ServerPlayer tracked) {
        sendPlayerPowersStateTo(observer, tracked, collectActivePowers(tracked));
    }

    private static void sendPlayerPowersStateTo(ServerPlayer observer, ServerPlayer tracked, PowerSnapshot snapshot) {
        PlayerOriginData data = tracked.getData(OriginAttachments.originData());
        PacketDistributor.sendToPlayer(observer,
            new SyncPlayerPowersPayload(tracked.getId(), tracked.getUUID(),
                new HashMap<>(data.getOrigins()), snapshot.powers(), snapshot.capabilities(),
                data.getEvolutionTier()));
    }

    static void clearPlayerPowersStateFor(ServerPlayer observer, UUID playerId) {
        PacketDistributor.sendToPlayer(observer, new RemovePlayerPowersPayload(playerId));
    }

    static void syncFoodNutritionToPlayer(ServerPlayer player) {
        List<SyncFoodNutritionPayload.Entry> entries = new ArrayList<>();
        ActiveOriginService.forEachOfType(player,
            com.cyberday1.neoorigins.power.builtin.ModifyFoodNutritionPower.class,
            config -> entries.add(SyncFoodNutritionPayload.Entry.of(config)));
        PacketDistributor.sendToPlayer(player, new SyncFoodNutritionPayload(List.copyOf(entries)));
    }

    /** Broadcast a player's morph state to all tracking clients and the player. */
    private static void broadcastMorphState(ServerPlayer player,
                                            Optional<MorphSpec> spec) {
        // The server keeps its own copy as well as sending one. Sounds are asked
        // for on both logical sides, and the server side has no packet to read
        // the answer out of; recording it here means it can never disagree with
        // what the clients were just told.
        com.cyberday1.neoorigins.power.morph.ServerMorphState.set(player.getUUID(), spec.orElse(null));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
            new SyncPlayerMorphPayload(player.getId(), spec));
    }

    static void sendMorphStateTo(ServerPlayer observer, ServerPlayer tracked) {
        sendMorphStateTo(observer, tracked, collectActivePowers(tracked));
    }

    private static void sendMorphStateTo(ServerPlayer observer, ServerPlayer tracked, PowerSnapshot snapshot) {
        Optional<MorphSpec> spec = snapshot.morphSpec();
        if (spec.isEmpty()) return;
        PacketDistributor.sendToPlayer(observer,
            new SyncPlayerMorphPayload(tracked.getId(), spec));
    }

    static void sendMorphAnimation(ServerPlayer player, Optional<String> controller,
                                   String animation, boolean stop) {
        if (!isMorphedWithModel(player)) return;
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
            new TriggerMorphAnimationPayload(
                player.getId(), controller, animation, stop));
    }

    static void sendMorphEntityEvent(ServerPlayer player, byte event) {
        if (!isMorphedWithModel(player)) return;
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
            new MorphEntityEventPayload(
                player.getId(), event));
    }

    /**
     * True if the server believes this player currently renders as a morph <em>model</em>.
     * A morph carrying only non-model tweaks has no dummy on any client, so there is
     * nothing for either verb to act on.
     */
    private static boolean isMorphedWithModel(ServerPlayer player) {
        if (player == null) return false;
        MorphSpec spec = com.cyberday1.neoorigins.power.morph.ServerMorphState.get(player.getUUID());
        return spec != null && spec.hasModel();
    }

    /**
     * True if any power the player currently has toggled ON is a
     * {@code neoorigins:invisibility} authored with {@code render_armor: false}.
     *
     * <p>Reads the power map rather than the capability set, and so deliberately
     * ignores each power's top-level {@code power_condition}. This flag is only
     * published on a sync trigger (login, origin change, toggle, dimension change),
     * so deriving it from the condition-gated capability set froze it at whatever
     * the condition happened to be at login — normally false. A conditioned
     * invisibility power therefore vanished the body while the armor and held item
     * stayed put for the rest of the session, which is the "render_armor is bugged"
     * report.
     *
     * <p>Publishing it ungated is correct, not a shortcut: the flag does not mean
     * "this player is invisible", it means "hide this player's armor WHEN they are
     * invisible". Both consumers ({@code HumanoidArmorLayerMixin} and
     * {@code ItemInHandLayerMixin}) already require a live {@code isInvisible()}
     * before they cancel anything, and invisibility itself rides the vanilla mob
     * effect, which {@code PowerHolder.onTick} already condition-gates and which
     * syncs to every client for free. That live check is what does the condition
     * gating — exactly the contract {@code InvisibilityPower} and both mixins were
     * already documented against.
     */
    private static boolean hidesArmorWhenInvisible(Map<ResourceLocation, Boolean> powerMap) {
        for (Map.Entry<ResourceLocation, Boolean> entry : powerMap.entrySet()) {
            if (!Boolean.TRUE.equals(entry.getValue())) continue;
            PowerHolder<?> holder = PowerDataManager.INSTANCE.getPower(entry.getKey());
            if (holder != null
                    && holder.type() instanceof com.cyberday1.neoorigins.power.builtin.InvisibilityPower
                    && holder.config() instanceof com.cyberday1.neoorigins.power.builtin.InvisibilityPower.Config cfg
                    && !cfg.renderArmor()) {
                return true;
            }
        }
        return false;
    }

    /** Broadcast a player's invisibility armor-hide flag to all tracking clients and the player. */
    private static void broadcastInvisibilityArmor(ServerPlayer player, boolean hideArmor) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
            new SyncInvisibilityArmorPayload(player.getId(), hideArmor));
    }

    static void sendInvisibilityArmorStateTo(ServerPlayer observer, ServerPlayer tracked) {
        sendInvisibilityArmorStateTo(observer, tracked, collectActivePowers(tracked));
    }

    private static void sendInvisibilityArmorStateTo(ServerPlayer observer, ServerPlayer tracked, PowerSnapshot snapshot) {
        if (!hidesArmorWhenInvisible(snapshot.powers())) return;
        PacketDistributor.sendToPlayer(observer,
            new SyncInvisibilityArmorPayload(tracked.getId(), true));
    }

    /**
     * True if the capability set carries the render-elytra tag, meaning some active
     * power asked for cosmetic wings. Any of {@code elytra_flight}, {@code natural_glide}
     * or {@code flight} can set it, and the tag deliberately does not record which one
     * did: the client only needs to know whether to draw. The caps were collected
     * with the top-level condition gate applied, so this stays in lockstep with the
     * power's actual active state.
     *
     * <p>Deliberately NOT published ungated the way {@link #hidesArmorWhenInvisible}
     * is. That flag only claims "hide the armor WHEN this player is invisible", and
     * both of its client consumers re-check {@code isInvisible()} live, so ungating
     * it costs nothing. Cosmetic wings have no equivalent second check: an ungated
     * flag would draw them whenever the power's condition was unmet.
     */
    static boolean rendersElytraFrom(Set<String> capabilities) {
        return capabilities.contains(
            com.cyberday1.neoorigins.power.builtin.ElytraFlightPower.CAP_RENDER_ELYTRA);
    }

    /**
     * True if the wings stay on whether or not the player is fall-flying —
     * {@code render_elytra: "always"} rather than the default {@code "flying"}. A
     * refinement of {@link #rendersElytraFrom}, which is also true in that case, so
     * this is only ever consulted once the wings are known to draw at all. The same
     * condition-gate reasoning applies: "always" means "whenever the power is active".
     */
    static boolean alwaysRendersElytraFrom(Set<String> capabilities) {
        return capabilities.contains(
            com.cyberday1.neoorigins.power.builtin.ElytraFlightPower.CAP_RENDER_ELYTRA_ALWAYS);
    }

    /**
     * Extract the custom elytra texture id encoded as
     * {@code elytra_texture:<id>} in the capability set, or {@code ""} for the
     * vanilla elytra texture. Only meaningful when {@link #rendersElytraFrom} is true.
     */
    static String elytraTextureFrom(Set<String> capabilities) {
        String prefix = com.cyberday1.neoorigins.power.builtin.ElytraFlightPower.CAP_TEXTURE_PREFIX;
        for (String cap : capabilities) {
            if (cap.startsWith(prefix)) {
                return cap.substring(prefix.length());
            }
        }
        return "";
    }

    /** Broadcast a player's cosmetic wing state to all tracking clients and the player. */
    private static void broadcastElytraFlight(ServerPlayer player, Set<String> capabilities) {
        boolean render = rendersElytraFrom(capabilities);
        boolean always = render && alwaysRendersElytraFrom(capabilities);
        String texture = render ? elytraTextureFrom(capabilities) : "";
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
            new SyncElytraFlightPayload(player.getId(), render, always, texture));
    }

    static void sendElytraFlightStateTo(ServerPlayer observer, ServerPlayer tracked) {
        sendElytraFlightStateTo(observer, tracked, collectActivePowers(tracked));
    }

    private static void sendElytraFlightStateTo(ServerPlayer observer, ServerPlayer tracked, PowerSnapshot snapshot) {
        if (!rendersElytraFrom(snapshot.capabilities())) return;
        PacketDistributor.sendToPlayer(observer,
            new SyncElytraFlightPayload(tracked.getId(), true,
                alwaysRendersElytraFrom(snapshot.capabilities()), elytraTextureFrom(snapshot.capabilities())));
    }

    private static PowerSnapshot collectActivePowers(ServerPlayer player) {
        return new PowerSnapshot(player);
    }

    /**
     * The client-read capability tags each player was last synced with, keyed by
     * UUID. Used by {@link #resyncIfPhaseGateFlipped} to catch a power_condition
     * or condition flip that added or dropped one of them without any of the
     * usual sync triggers (origin change / toggle / dimension) firing.
     */
    private static final Map<UUID, Set<String>> LAST_CLIENT_CAPS = new ConcurrentHashMap<>();

    /**
     * The entity_model power each player was last synced with. A conditioned
     * morph (issue #141) flips with no other sync trigger, so the per-tick check
     * watches it too.
     */
    private static final Map<UUID, Optional<ResourceLocation>> LAST_MORPH = new ConcurrentHashMap<>();

    /** The tick each player's last full active-powers sync went out on. */
    private static final Map<UUID, Integer> LAST_SYNC_TICK = new ConcurrentHashMap<>();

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

    static void resyncIfPhaseGateFlipped(ServerPlayer player) {
        PowerSnapshot snapshot = collectActivePowers(player);
        Set<String> held = snapshot.clientTags();
        Set<String> prev = LAST_CLIENT_CAPS.get(player.getUUID());
        if (prev != null && !movementTagMoved(prev, held)) {
            if (prev.equals(held)) {
                if (snapshot.morphPower().equals(LAST_MORPH.getOrDefault(player.getUUID(), Optional.empty()))) return;
            }
            Integer last = LAST_SYNC_TICK.get(player.getUUID());
            // tickCount restarts on respawn, so a count behind the last one is a new entity.
            if (last != null && player.tickCount >= last && player.tickCount - last < THROTTLED_RESYNC_TICKS) return;
        }
        // Full sync keeps HUD slots / morph / armor-hide in lockstep and also
        // updates LAST_CLIENT_CAPS.
        syncActivePowersToPlayer(player, snapshot);
    }

    static void clearPhaseGate(UUID uuid) {
        LAST_CLIENT_CAPS.remove(uuid);
        LAST_MORPH.remove(uuid);
        LAST_SYNC_TICK.remove(uuid);
    }
}
