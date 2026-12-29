package com.cyberday1.neoorigins.network;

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
        PowerSnapshot snapshot = new PowerSnapshot(player);
        publish(player, snapshot, snapshot.clientTags());
    }

    static void resyncIfPhaseGateFlipped(ServerPlayer player) {
        PowerSnapshot snapshot = new PowerSnapshot(player);
        Set<String> tags = snapshot.clientTags();
        if (PowerSyncState.shouldSync(player, tags, snapshot.morphPower())) {
            publish(player, snapshot, tags);
        }
    }

    // Both paths reuse the gate evaluation and filtered tags from this tick.
    private static void publish(ServerPlayer player, PowerSnapshot snapshot, Set<String> tags) {
        var powerMap = snapshot.powers();
        var capabilities = snapshot.capabilities();
        PowerSyncState.remember(player, tags, snapshot.morphPower());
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
        // The owner has a separate power packet. Do not share its mutable collections.
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
            playerPowers(player, new HashMap<>(powerMap), new HashSet<>(capabilities)));
    }

    private static SyncPlayerPowersPayload playerPowers(ServerPlayer player,
            Map<ResourceLocation, Boolean> powers, Set<String> capabilities) {
        PlayerOriginData data = player.getData(OriginAttachments.originData());
        return new SyncPlayerPowersPayload(player.getId(), player.getUUID(),
            new HashMap<>(data.getOrigins()), powers, capabilities, data.getEvolutionTier());
    }

    // Tracking can resume after any number of off-screen changes. Send explicit clears too.
    static void sendTrackingStateTo(ServerPlayer observer, ServerPlayer tracked) {
        PowerSnapshot snapshot = new PowerSnapshot(tracked);
        sendMorphStateTo(observer, tracked, snapshot);
        sendInvisibilityArmorStateTo(observer, tracked, snapshot);
        sendElytraFlightStateTo(observer, tracked, snapshot);
        sendPlayerPowersStateTo(observer, tracked, snapshot);
    }

    static void sendPlayerPowersStateTo(ServerPlayer observer, ServerPlayer tracked) {
        sendPlayerPowersStateTo(observer, tracked, new PowerSnapshot(tracked));
    }

    private static void sendPlayerPowersStateTo(ServerPlayer observer, ServerPlayer tracked, PowerSnapshot snapshot) {
        PacketDistributor.sendToPlayer(observer,
            playerPowers(tracked, snapshot.powers(), snapshot.capabilities()));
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
        sendMorphStateTo(observer, tracked, new PowerSnapshot(tracked));
    }

    private static void sendMorphStateTo(ServerPlayer observer, ServerPlayer tracked, PowerSnapshot snapshot) {
        Optional<MorphSpec> spec = snapshot.morphSpec();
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
        sendInvisibilityArmorStateTo(observer, tracked, new PowerSnapshot(tracked));
    }

    private static void sendInvisibilityArmorStateTo(ServerPlayer observer, ServerPlayer tracked, PowerSnapshot snapshot) {
        PacketDistributor.sendToPlayer(observer,
            new SyncInvisibilityArmorPayload(tracked.getId(), hidesArmorWhenInvisible(snapshot.powers())));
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
        // Existing viewers need an explicit reset when wings disappear.
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
            elytraFlight(player, capabilities, rendersElytraFrom(capabilities)));
    }

    private static SyncElytraFlightPayload elytraFlight(ServerPlayer player, Set<String> capabilities, boolean render) {
        return new SyncElytraFlightPayload(player.getId(), render,
            render && alwaysRendersElytraFrom(capabilities), render ? elytraTextureFrom(capabilities) : "");
    }

    static void sendElytraFlightStateTo(ServerPlayer observer, ServerPlayer tracked) {
        sendElytraFlightStateTo(observer, tracked, new PowerSnapshot(tracked));
    }

    private static void sendElytraFlightStateTo(ServerPlayer observer, ServerPlayer tracked, PowerSnapshot snapshot) {
        var capabilities = snapshot.capabilities();
        PacketDistributor.sendToPlayer(observer, elytraFlight(tracked, capabilities, rendersElytraFrom(capabilities)));
    }
}
