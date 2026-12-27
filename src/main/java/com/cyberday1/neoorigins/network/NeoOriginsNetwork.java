package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.network.payload.ActivateClassPowerPayload;
import com.cyberday1.neoorigins.network.payload.ActivatePowerByKeyPayload;
import com.cyberday1.neoorigins.network.payload.ActivatePowerPayload;
import com.cyberday1.neoorigins.network.payload.AirJumpPayload;
import com.cyberday1.neoorigins.network.payload.ApplyCustomPackPayload;
import com.cyberday1.neoorigins.network.payload.ApplyMobPackPayload;
import com.cyberday1.neoorigins.network.payload.CancelOrbPayload;
import com.cyberday1.neoorigins.network.payload.ChooseOriginPayload;
import com.cyberday1.neoorigins.network.payload.CreatorResultPayload;
import com.cyberday1.neoorigins.network.payload.EditorTogglePowerPayload;
import com.cyberday1.neoorigins.network.payload.MorphEntityEventPayload;
import com.cyberday1.neoorigins.network.payload.OpenEditorScreenPayload;
import com.cyberday1.neoorigins.network.payload.OpenMobCreatorScreenPayload;
import com.cyberday1.neoorigins.network.payload.OpenOriginScreenPayload;
import com.cyberday1.neoorigins.network.payload.OriginTemplatesPayload;
import com.cyberday1.neoorigins.network.payload.PickerAbandonedPayload;
import com.cyberday1.neoorigins.network.payload.RemovePlayerPowersPayload;
import com.cyberday1.neoorigins.network.payload.RequestMobOriginEggPayload;
import com.cyberday1.neoorigins.network.payload.RequestOpenCreatorPayload;
import com.cyberday1.neoorigins.network.payload.RequestOpenMobCreatorPayload;
import com.cyberday1.neoorigins.network.payload.SaveCustomOriginPayload;
import com.cyberday1.neoorigins.network.payload.SaveMobOriginPayload;
import com.cyberday1.neoorigins.network.payload.SyncAbilitySlotsPayload;
import com.cyberday1.neoorigins.network.payload.SyncActivePowersPayload;
import com.cyberday1.neoorigins.network.payload.SyncActiveThemePayload;
import com.cyberday1.neoorigins.network.payload.SyncCooldownPayload;
import com.cyberday1.neoorigins.network.payload.SyncElytraFlightPayload;
import com.cyberday1.neoorigins.network.payload.SyncEvolutionConfigPayload;
import com.cyberday1.neoorigins.network.payload.SyncEvolutionProgressPayload;
import com.cyberday1.neoorigins.network.payload.SyncFoodNutritionPayload;
import com.cyberday1.neoorigins.network.payload.SyncGlowingEntitiesPayload;
import com.cyberday1.neoorigins.network.payload.SyncHiddenEntitiesPayload;
import com.cyberday1.neoorigins.network.payload.SyncUnpushableEntitiesPayload;
import com.cyberday1.neoorigins.network.payload.SyncInvisibilityArmorPayload;
import com.cyberday1.neoorigins.network.payload.SyncKeybindRegistryPayload;
import com.cyberday1.neoorigins.network.payload.SyncLayerUnlocksPayload;
import com.cyberday1.neoorigins.network.payload.SyncMobOriginPayload;
import com.cyberday1.neoorigins.network.payload.SyncMoisturePayload;
import com.cyberday1.neoorigins.network.payload.SyncNightVisionPayload;
import com.cyberday1.neoorigins.network.payload.SyncOriginClaimsPayload;
import com.cyberday1.neoorigins.network.payload.SyncOriginRegistryPayload;
import com.cyberday1.neoorigins.network.payload.SyncOriginsPayload;
import com.cyberday1.neoorigins.network.payload.SyncPlayerMorphPayload;
import com.cyberday1.neoorigins.network.payload.SyncPlayerPowersPayload;
import com.cyberday1.neoorigins.network.payload.SyncResourcePayload;
import com.cyberday1.neoorigins.network.payload.SyncResourcePreviewsPayload;
import com.cyberday1.neoorigins.network.payload.SyncResourceValuesPayload;
import com.cyberday1.neoorigins.network.payload.ToggleNightVisionPayload;
import com.cyberday1.neoorigins.network.payload.TriggerMorphAnimationPayload;
import com.cyberday1.neoorigins.network.payload.VanillaKeyStatePayload;
import com.cyberday1.neoorigins.service.ActiveOriginService;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Protocol registration and stable entry points for game events, addons and integrations.
 * Keep payload IDs, codecs and direction in one place. Handlers own the side-specific work.
 */
public class NeoOriginsNetwork {

    private static final String PROTOCOL_VERSION = "1";

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar(NeoOrigins.MOD_ID).versioned(PROTOCOL_VERSION);

        registrar.playToClient(SyncOriginRegistryPayload.TYPE, SyncOriginRegistryPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncRegistry);
        registrar.playToClient(SyncOriginsPayload.TYPE, SyncOriginsPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncOrigins);
        registrar.playToClient(SyncMobOriginPayload.TYPE, SyncMobOriginPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncMobOrigin);
        registrar.playToClient(OpenOriginScreenPayload.TYPE, OpenOriginScreenPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleOpenScreen);
        registrar.playToClient(SyncCooldownPayload.TYPE, SyncCooldownPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncCooldown);
        registrar.playToClient(SyncMoisturePayload.TYPE, SyncMoisturePayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncMoisture);
        registrar.playToClient(SyncResourcePayload.TYPE, SyncResourcePayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncResource);
        registrar.optional().playToClient(SyncResourcePreviewsPayload.TYPE, SyncResourcePreviewsPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncResourcePreviews);
        registrar.playToClient(SyncResourceValuesPayload.TYPE, SyncResourceValuesPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncResourceValues);
        registrar.playToClient(SyncEvolutionConfigPayload.TYPE, SyncEvolutionConfigPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncEvolutionConfig);
        registrar.playToClient(SyncEvolutionProgressPayload.TYPE, SyncEvolutionProgressPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncEvolutionProgress);
        registrar.playToClient(SyncActivePowersPayload.TYPE, SyncActivePowersPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncActivePowers);
        registrar.playToClient(SyncAbilitySlotsPayload.TYPE, SyncAbilitySlotsPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncAbilitySlots);
        registrar.playToClient(OpenEditorScreenPayload.TYPE, OpenEditorScreenPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleOpenEditorScreen);
        registrar.playToClient(OpenMobCreatorScreenPayload.TYPE, OpenMobCreatorScreenPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleOpenMobCreatorScreen);
        registrar.playToClient(CreatorResultPayload.TYPE, CreatorResultPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleCreatorResult);
        registrar.playToClient(OriginTemplatesPayload.TYPE, OriginTemplatesPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleOriginTemplates);
        registrar.playToClient(SyncActiveThemePayload.TYPE, SyncActiveThemePayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncActiveTheme);
        registrar.optional().playToClient(SyncLayerUnlocksPayload.TYPE, SyncLayerUnlocksPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncLayerUnlocks);
        registrar.playToClient(SyncPlayerMorphPayload.TYPE, SyncPlayerMorphPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncPlayerMorph);
        registrar.playToClient(TriggerMorphAnimationPayload.TYPE, TriggerMorphAnimationPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleTriggerMorphAnimation);
        registrar.playToClient(MorphEntityEventPayload.TYPE, MorphEntityEventPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleMorphEntityEvent);
        registrar.playToClient(SyncKeybindRegistryPayload.TYPE, SyncKeybindRegistryPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncKeybindRegistry);
        registrar.playToClient(SyncInvisibilityArmorPayload.TYPE, SyncInvisibilityArmorPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncInvisibilityArmor);
        registrar.playToClient(SyncElytraFlightPayload.TYPE, SyncElytraFlightPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncElytraFlight);
        registrar.optional().playToClient(SyncUnpushableEntitiesPayload.TYPE, SyncUnpushableEntitiesPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncUnpushableEntities);
        registrar.playToClient(SyncHiddenEntitiesPayload.TYPE, SyncHiddenEntitiesPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncHiddenEntities);
        registrar.playToClient(SyncGlowingEntitiesPayload.TYPE, SyncGlowingEntitiesPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncGlowingEntities);
        registrar.playToClient(SyncFoodNutritionPayload.TYPE, SyncFoodNutritionPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncFoodNutrition);
        registrar.playToClient(SyncPlayerPowersPayload.TYPE, SyncPlayerPowersPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncPlayerPowers);
        registrar.playToClient(RemovePlayerPowersPayload.TYPE, RemovePlayerPowersPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleRemovePlayerPowers);
        registrar.playToClient(SyncOriginClaimsPayload.TYPE, SyncOriginClaimsPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncOriginClaims);
        registrar.playToServer(ChooseOriginPayload.TYPE, ChooseOriginPayload.STREAM_CODEC,
            NeoOriginsNetwork::handleChooseOrigin);
        registrar.playToServer(ActivatePowerPayload.TYPE, ActivatePowerPayload.STREAM_CODEC,
            PowerInputHandlers::handleActivatePower);
        registrar.playToServer(AirJumpPayload.TYPE, AirJumpPayload.STREAM_CODEC,
            PowerInputHandlers::handleAirJump);
        registrar.playToServer(VanillaKeyStatePayload.TYPE, VanillaKeyStatePayload.STREAM_CODEC,
            PowerInputHandlers::handleVanillaKeyState);
        registrar.playToServer(ActivateClassPowerPayload.TYPE, ActivateClassPowerPayload.STREAM_CODEC,
            PowerInputHandlers::handleActivateClassPower);
        registrar.playToServer(ActivatePowerByKeyPayload.TYPE, ActivatePowerByKeyPayload.STREAM_CODEC,
            PowerInputHandlers::handleActivatePowerByKey);
        registrar.playToServer(EditorTogglePowerPayload.TYPE, EditorTogglePowerPayload.STREAM_CODEC,
            PowerInputHandlers::handleEditorTogglePower);
        registrar.playToServer(CancelOrbPayload.TYPE, CancelOrbPayload.STREAM_CODEC,
            OriginPicker::handleCancelOrb);
        registrar.playToServer(PickerAbandonedPayload.TYPE, PickerAbandonedPayload.STREAM_CODEC,
            OriginPicker::handlePickerAbandoned);
        registrar.playToServer(RequestOpenCreatorPayload.TYPE, RequestOpenCreatorPayload.STREAM_CODEC,
            CreatorPayloadHandlers::handleRequestOpenCreator);
        registrar.playToServer(SaveCustomOriginPayload.TYPE, SaveCustomOriginPayload.STREAM_CODEC,
            CreatorPayloadHandlers::handleSaveCustomOrigin);
        registrar.playToServer(ApplyCustomPackPayload.TYPE, ApplyCustomPackPayload.STREAM_CODEC,
            CreatorPayloadHandlers::handleApplyCustomPack);
        registrar.playToServer(RequestOpenMobCreatorPayload.TYPE, RequestOpenMobCreatorPayload.STREAM_CODEC,
            CreatorPayloadHandlers::handleRequestOpenMobCreator);
        registrar.playToServer(SaveMobOriginPayload.TYPE, SaveMobOriginPayload.STREAM_CODEC,
            CreatorPayloadHandlers::handleSaveMobOrigin);
        registrar.playToServer(ApplyMobPackPayload.TYPE, ApplyMobPackPayload.STREAM_CODEC,
            CreatorPayloadHandlers::handleApplyMobPack);
        registrar.playToServer(RequestMobOriginEggPayload.TYPE, RequestMobOriginEggPayload.STREAM_CODEC,
            CreatorPayloadHandlers::handleRequestMobOriginEgg);
        registrar.playToServer(ToggleNightVisionPayload.TYPE, ToggleNightVisionPayload.STREAM_CODEC,
            PowerInputHandlers::handleToggleNightVision);
        registrar.playToClient(SyncNightVisionPayload.TYPE, SyncNightVisionPayload.STREAM_CODEC,
            ClientPayloadHandlers::handleSyncNightVision);
    }

    /** Push the authoritative night-vision flag to its owning client. */
    public static void sendNightVisionState(ServerPlayer player) {
        PlayerSync.sendNightVisionState(player);
    }

    /** Tell players tracking {@code mob} which mob origin it now carries. */
    public static void syncMobOriginToTrackers(net.minecraft.world.entity.LivingEntity mob,
                                               Optional<Identifier> originId) {
        PlayerSync.syncMobOriginToTrackers(mob, originId);
    }

    /**
     * Push the datapack-declared active UI theme to one player. The sentinel
     * empty string means "no datapack declared a theme — fall back to default".
     */
    public static void syncActiveThemeToPlayer(ServerPlayer player) {
        PlayerSync.syncActiveThemeToPlayer(player);
    }

    /**
     * Lightweight live-progress packet sent on every kill. Carries only the
     * mutable (kills, tier) pair -- the static config travels via
     * {@link #syncEvolutionToPlayer(ServerPlayer)} on login and reload.
     */
    public static void syncEvolutionProgressToPlayer(ServerPlayer sp) {
        PlayerSync.syncEvolutionProgressToPlayer(sp);
    }

    /**
     * Sends the server's evolution config + player's current progress to the client.
     * Called on login and whenever evolution state changes.
     */
    public static void syncEvolutionToPlayer(ServerPlayer sp) {
        PlayerSync.syncEvolutionToPlayer(sp);
    }

    static Map<Identifier, Optional<Identifier>> apiGrantLayers(ServerPlayer player) {
        return PowerSync.apiGrantLayers(player);
    }

    /**
     * Shared open path for the 2.1 creator (command + keybind). Gate-checked by
     * the caller; syncs registry/state then asks the client to open the screen
     * via {@link OpenEditorScreenPayload} (the Screen-opcode trampoline lives in
     * {@code ClientOriginState}, see {@link ClientPayloadHandlers#handleOpenEditorScreen}).
     */
    public static void openCreatorFor(ServerPlayer sp) {
        CreatorPayloadHandlers.openCreatorFor(sp);
    }

    public static void openMobCreatorFor(ServerPlayer sp) {
        CreatorPayloadHandlers.openMobCreatorFor(sp);
    }

    // Keep the original selection entry point for integrations that look it up by name.
    private static void handleChooseOrigin(ChooseOriginPayload payload, IPayloadContext ctx) {
        OriginPicker.handleChooseOrigin(payload, ctx);
    }

    static PowerHolder<?> classPowerForKeypress(ServerPlayer player) {
        return AbilitySync.classPowerForKeypress(player);
    }

    /** Send the named-keybind registry snapshot to one player. */
    public static void syncKeybindRegistryToPlayer(ServerPlayer player) {
        PlayerSync.syncKeybindRegistryToPlayer(player);
    }

    /**
     * Sends a running cooldown on {@code powerId} to the ability HUD when the power
     * holds a skill slot or the class slot, with {@code totalTicks} as the bar's
     * length. trigger_cooldown calls this; slotless powers have no HUD cell.
     */
    public static void syncCooldownForPower(ServerPlayer sp, String powerId, int totalTicks) {
        AbilitySync.syncCooldownForPower(sp, powerId, totalTicks);
    }

    /** Clean up debounce entries for a player on logout. */
    public static void clearDebounce(UUID playerUuid) {
        NetworkRateLimits.clear(playerUuid);
    }

    /**
     * Send the player's full origin state to themselves: chosen origins + the
     * resolved active-powers map (granted powers + toggle state).
     *
     * Callers that only want one or the other can use {@link #syncOriginsOnlyToPlayer}
     * or {@link #syncActivePowersToPlayer} directly.
     */
    public static void syncToPlayer(ServerPlayer player) {
        PlayerSync.syncToPlayer(player);
    }

    /** Origins-map sync only; does not push active-powers. */
    public static void syncOriginsOnlyToPlayer(ServerPlayer player) {
        PlayerSync.syncOriginsOnlyToPlayer(player);
    }

    /**
     * Push the player's current set of granted powers + toggle state + active
     * capability tags to their client. Call after any change that affects the
     * active-powers map: origin change, toggle flip, dimension transition
     * (dimension restrictions filter the map).
     */
    public static void syncActivePowersToPlayer(ServerPlayer player) {
        PowerSync.syncActivePowersToPlayer(player);
    }

    /** All initial observer packets must describe the same evaluation of the tracked player's powers. */
    public static void sendTrackingStateTo(ServerPlayer observer, ServerPlayer tracked) {
        PowerSync.sendTrackingStateTo(observer, tracked);
    }

    /**
     * Send {@code tracked}'s full NeoOrigins state to a single observer who just
     * started tracking them, so a late-joining / newly-visible viewer's Figura
     * script sees current state instead of nothing. Recomputes the power set for
     * {@code tracked} (tier-aware, dimension-gated) via {@link PowerSnapshot}.
     */
    public static void sendPlayerPowersStateTo(ServerPlayer observer, ServerPlayer tracked) {
        PowerSync.sendPlayerPowersStateTo(observer, tracked);
    }

    /** Evict a player's Figura-facing state from a single observer's client store. */
    public static void clearPlayerPowersStateFor(ServerPlayer observer, UUID playerId) {
        PowerSync.clearPlayerPowersStateFor(observer, playerId);
    }

    /**
     * Push the player's keybind-slot ability roster (skill slots 0–5 + class
     * active -1) for the cooldown/ability HUD cluster. Slot order mirrors
     * {@link ActiveOriginService#activePowers} — the same list
     * {@link PowerInputHandlers#handleActivatePower} indexes into — so HUD slots, keybinds and
     * activations all agree.
     */
    public static void syncAbilitySlotsToPlayer(ServerPlayer player) {
        AbilitySync.syncAbilitySlotsToPlayer(player);
    }

    /**
     * Push the player's {@code modify_food_nutrition} overrides to their client so
     * the AppleSkin tooltip / held-food HUD can preview the value the origin will
     * actually receive instead of the item's vanilla one.
     *
     * <p>Collected through the same {@code ActiveOriginService.forEachOfType} walk
     * the server's eat path uses ({@code InteractionPowerEvents.onItemUseFinish}),
     * in the same order, so the client resolves against exactly the config set, and
     * the same last-match-wins ordering, that will be applied on eat.
     *
     * <p>Sent unconditionally, including when the list is empty: an empty payload
     * is what clears a previous origin's diet from the client after an origin
     * change. It is a couple of bytes and only rides origin/toggle/dimension
     * changes, not the tick loop. It is also sent regardless of whether the
     * receiving client runs AppleSkin, because the server can't see the client's
     * mod list, and a client without AppleSkin simply stores the values and never
     * reads them.
     *
     * <p>Known limit: {@code forEachOfType} applies each power's top-level condition
     * gate at the moment it runs, so a diet override conditioned on transient state
     * (in-water, night, ...) is snapshotted at sync time, while the eat path
     * re-evaluates it at eat time. A preview taken mid-flip could therefore be a
     * tick or two stale. Every shipped diet override is unconditional today, so this
     * is theoretical; if a conditional one ever ships, re-sync it on the condition
     * flip the way {@code resyncIfPhaseGateFlipped} does for phasing.
     */
    public static void syncFoodNutritionToPlayer(ServerPlayer player) {
        PowerSync.syncFoodNutritionToPlayer(player);
    }

    /**
     * Send {@code tracked}'s current morph state to a single observer who just
     * started tracking them (so a late-joining viewer sees an existing morph).
     */
    public static void sendMorphStateTo(ServerPlayer observer, ServerPlayer tracked) {
        PowerSync.sendMorphStateTo(observer, tracked);
    }

    /**
     * Broadcast a morph animation trigger to everyone who can see {@code player}.
     *
     * <p>No-ops without sending when the player isn't morphed: the server already
     * knows the answer from {@link com.cyberday1.neoorigins.power.morph.ServerMorphState},
     * so an un-morphed player costs a map lookup instead of a packet to every
     * tracker. Silent by design — a conditional power whose morph is currently off
     * would otherwise spam the log once per activation.
     */
    public static void sendMorphAnimation(ServerPlayer player, Optional<String> controller,
                                          String animation, boolean stop) {
        PowerSync.sendMorphAnimation(player, controller, animation, stop);
    }

    /** Broadcast a morph entity-event byte to everyone who can see {@code player}. */
    public static void sendMorphEntityEvent(ServerPlayer player, byte event) {
        PowerSync.sendMorphEntityEvent(player, event);
    }

    /**
     * Send {@code tracked}'s current invisibility armor-hide flag to a single
     * observer who just started tracking them (so a late-joining viewer hides the
     * armor of an already-invisible player). Only sent when the flag is set —
     * absence is the client default.
     */
    public static void sendInvisibilityArmorStateTo(ServerPlayer observer, ServerPlayer tracked) {
        PowerSync.sendInvisibilityArmorStateTo(observer, tracked);
    }

    static boolean rendersElytraFrom(Set<String> capabilities) {
        return PowerSync.rendersElytraFrom(capabilities);
    }

    static boolean alwaysRendersElytraFrom(Set<String> capabilities) {
        return PowerSync.alwaysRendersElytraFrom(capabilities);
    }

    static String elytraTextureFrom(Set<String> capabilities) {
        return PowerSync.elytraTextureFrom(capabilities);
    }

    /**
     * Send {@code tracked}'s current cosmetic wing state to a single observer
     * who just started tracking them (so a late-joining viewer sees an already-active
     * power's wings). Only sent when render is on — absence is the client default.
     */
    public static void sendElytraFlightStateTo(ServerPlayer observer, ServerPlayer tracked) {
        PowerSync.sendElytraFlightStateTo(observer, tracked);
    }

    static final int THROTTLED_RESYNC_TICKS = PowerSyncState.THROTTLED_RESYNC_TICKS;

    static Set<String> phaseGateSignature(Set<String> capabilities) {
        return PowerSyncState.phaseGateSignature(capabilities);
    }

    static boolean movementTagMoved(Set<String> before, Set<String> after) {
        return PowerSyncState.movementTagMoved(before, after);
    }

    /**
     * Per-tick guard: a top-level power condition can flip mid-session with no
     * origin/toggle/dimension trigger, and the full sync drops a gated power's
     * tags, so without this the client keeps acting on the set it was last sent.
     * A flipped movement tag resyncs at once (the runtime half of #109); any
     * other client-read tag, or a morph, resyncs at most once every
     * {@link #THROTTLED_RESYNC_TICKS}.
     */
    public static void resyncIfPhaseGateFlipped(ServerPlayer player) {
        PowerSync.resyncIfPhaseGateFlipped(player);
    }

    /** Drop the cached sync state when a player leaves. */
    public static void clearPhaseGate(UUID uuid) {
        PowerSyncState.clearPhaseGate(uuid);
    }

    /** Open the origin selection screen on the client. */
    public static void openSelectionScreen(ServerPlayer player, boolean isOrb) {
        OriginPicker.openSelectionScreen(player, isOrb);
    }

    /** Open the origin selection screen, optionally forcing re-selection of filled layers. */
    public static void openSelectionScreen(ServerPlayer player, boolean isOrb, boolean forceReselect) {
        OriginPicker.openSelectionScreen(player, isOrb, forceReselect);
    }

    /**
     * Open the origin selection screen scoped to an allowlist of layers. Empty
     * {@code scopedLayers} = unscoped (the normal picker walk).
     */
    public static void openSelectionScreen(ServerPlayer player, boolean isOrb, boolean forceReselect,
                                           List<Identifier> scopedLayers) {
        OriginPicker.openSelectionScreen(player, isOrb, forceReselect, scopedLayers);
    }

    /** An operator in creative mode is not held to unique-origin claims. */
    public static boolean bypassesUniqueLock(ServerPlayer player) {
        return OriginPicker.bypassesUniqueLock(player);
    }

    /**
     * Send the set of origins locked for {@code player} (claimed by someone else in a
     * unique-enforced layer) so the picker can grey them out. The player's own claims are
     * excluded so they can re-pick their current origin; an OP in creative bypasses the lock
     * entirely and receives an empty map.
     */
    public static void syncClaimsToPlayer(ServerPlayer player) {
        OriginPicker.syncClaimsToPlayer(player);
    }

    /** Re-sends every online player's lock view; call after any claim or release. */
    public static void syncClaimsToAll(net.minecraft.server.MinecraftServer server) {
        OriginPicker.syncClaimsToAll(server);
    }

    /** Display name of a claim owner: online name, then the server's name cache, else the UUID. */
    public static String ownerName(net.minecraft.server.MinecraftServer server, UUID id) {
        return OriginPicker.ownerName(server, id);
    }

    /**
     * The display entry the client caches for one power. Its skill-slot flag is
     * the server's, since a dedicated-server client cannot tell a native-hotkey
     * power from a slotted one.
     */
    public static com.cyberday1.neoorigins.client.ClientPowerCache.Entry clientPowerEntry(PowerHolder<?> holder) {
        return PlayerSync.clientPowerEntry(holder);
    }

    /** Sync the full origin/layer/power registry to a player so their client can render the GUI. */
    public static void syncRegistryToPlayer(ServerPlayer player) {
        PlayerSync.syncRegistryToPlayer(player);
    }

    /**
     * Reusable scoped layer-picker entry point (generalizes the former Orb-of-Class
     * flow). Clears the given {@code layers} (revoking their powers), marks selection
     * incomplete, and reopens the picker scoped to just those layers — so an
     * already-filled layer can be re-shown while every other layer stays chosen.
     *
     * <p>Unknown or hidden layers are skipped with a warning; if none remain valid
     * the method returns without opening a picker.
     *
     * <p>When {@code deferred} is true the destructive commit (XP charge + optional
     * class-orb consume) is deferred to the first successful pick via
     * {@link OriginPicker#commitLayerPicker}, and closing the picker is a free cancel that
     * restores the prior origins ({@link OriginPicker#handleCancelOrb}); {@code isOrb=true} on
     * the open routes ESC through {@link CancelOrbPayload}.
     * When {@code deferred} is false the {@code cost} is charged immediately and no
     * pending state is set (closing the picker leaves the layers empty — the normal
     * auto-default path handles e.g. class → nitwit).
     *
     * @param consumeItem if non-null, one of this item is removed from the player's
     *                    inventory when the pick commits (the Orb of Class passes
     *                    itself; the {@code open_layer_picker} action passes the held
     *                    item when {@code consume_item} is set). Null = consume nothing.
     * @param message     optional chat line shown to the player when the picker opens
     *                    (translation key or literal); null/blank = silent.
     */
    public static void beginLayerPicker(ServerPlayer sp, List<Identifier> layers,
                                        boolean deferred, int cost,
                                        net.minecraft.world.item.Item consumeItem, String message) {
        OriginPicker.beginLayerPicker(sp, layers, deferred, cost, consumeItem, message);
    }
}
