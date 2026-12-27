package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.network.payload.CreatorResultPayload;
import com.cyberday1.neoorigins.network.payload.MorphEntityEventPayload;
import com.cyberday1.neoorigins.network.payload.OpenEditorScreenPayload;
import com.cyberday1.neoorigins.network.payload.OpenMobCreatorScreenPayload;
import com.cyberday1.neoorigins.network.payload.OpenOriginScreenPayload;
import com.cyberday1.neoorigins.network.payload.OriginTemplatesPayload;
import com.cyberday1.neoorigins.network.payload.RemovePlayerPowersPayload;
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
import com.cyberday1.neoorigins.network.payload.TriggerMorphAnimationPayload;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashMap;
import java.util.Map;

/**
 * Clientbound payloads. Registration also loads this class on a dedicated server.
 * Keep client-only types out of signatures and static initialization.
 */
final class ClientPayloadHandlers {
    private ClientPayloadHandlers() {}

    static void handleSyncNightVision(
            SyncNightVisionPayload payload,
            IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientNightVisionState.set(payload.enabled()));
    }

    static void handleSyncRegistry(SyncOriginRegistryPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            OriginDataManager.INSTANCE.setClientData(payload.origins());

            Map<ResourceLocation, com.cyberday1.neoorigins.api.origin.OriginLayer> layerMap = new HashMap<>();
            for (var layer : payload.sortedLayers()) layerMap.put(layer.id(), layer);
            LayerDataManager.INSTANCE.setClientData(layerMap, payload.sortedLayers());

            com.cyberday1.neoorigins.client.ClientPowerCache.set(payload.powers());
            com.cyberday1.neoorigins.compat.OriginsMultipleExpander.setClientData(
                payload.multipleExpansionMap(), payload.multipleDisplayMap());
        });
    }

    static void handleSyncMobOrigin(SyncMobOriginPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientMobOriginCache.set(
                payload.entityId(), payload.originId()));
    }

    static void handleSyncOrigins(SyncOriginsPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            com.cyberday1.neoorigins.client.ClientOriginState.setOrigins(
                payload.origins(), payload.hadAllOrigins());
            // Clear stale HUD state from a previous session/server — these static
            // fields survive across disconnect/reconnect within the same client JVM.
            // The server will re-send current values for any active resource/moisture
            // powers via their normal tick-sync paths.
            com.cyberday1.neoorigins.client.ClientMoistureState.clear();
            com.cyberday1.neoorigins.client.ClientResourceState.clear();
            com.cyberday1.neoorigins.client.ClientCooldownState.clear();
            // Ability-slot roster is re-pushed by syncAbilitySlotsToPlayer right
            // after this payload (syncToPlayer → syncActivePowersToPlayer).
            com.cyberday1.neoorigins.client.ClientAbilitySlots.clear();
            // Same for the diet overrides behind the AppleSkin food preview —
            // syncFoodNutritionToPlayer re-pushes them (empty list included)
            // immediately after this payload, via syncActivePowersToPlayer.
            com.cyberday1.neoorigins.client.ClientFoodNutrition.clear();
            // Do NOT clear HotkeyAssignments here. On login the server sends
            // SyncKeybindRegistryPayload BEFORE this payload (OnDatapackSyncEvent
            // fires before PlayerLoggedInEvent in PlayerList.placeNewPlayer, and
            // onPlayerLogin sends the keybind sync before syncToPlayer), so
            // clearing here wiped the just-applied assignments and left every
            // named-hotkey active power dead until a /reload — and every other
            // SyncOriginsPayload (origin change, respawn, dimension change) wiped
            // them again mid-session (#99). Cross-server staleness is handled by
            // the clear in NeoOriginsClientEvents.onClientPlayerLoggingOut, and
            // each registry payload replaces the assignment set wholesale anyway.
        });
    }

    static void handleOpenScreen(OpenOriginScreenPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientOriginState.handleSelectionRequest(payload));
    }

    static void handleSyncCooldown(SyncCooldownPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientCooldownState.set(payload.slot(), payload.totalTicks(), payload.remainingTicks(), payload.icon(), payload.countdown())
        );
    }

    static void handleSyncMoisture(SyncMoisturePayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientMoistureState.set(payload.moisture())
        );
    }

    static void handleSyncOriginClaims(SyncOriginClaimsPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientOriginClaims.applySync(payload.claims())
        );
    }

    static void handleSyncLayerUnlocks(SyncLayerUnlocksPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientOriginState.setLayerUnlocks(payload.passed()));
    }

    static void handleSyncResource(SyncResourcePayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientResourceState.apply(payload.resources())
        );
    }

    static void handleSyncResourcePreviews(SyncResourcePreviewsPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientResourceState.applyEditorPreviews(payload.bars().resources())
        );
    }

    static void handleSyncResourceValues(SyncResourceValuesPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientResourceState.applyValues(payload.values(), payload.maxes())
        );
    }

    static void handleSyncEvolutionConfig(SyncEvolutionConfigPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientEvolutionConfig.sync(
                payload.enabled(), payload.tier1Kills(), payload.tier2Kills(),
                payload.tier3Kills(), payload.messageInterval(),
                payload.currentKills(), payload.currentTier())
        );
    }

    static void handleSyncEvolutionProgress(SyncEvolutionProgressPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientEvolutionConfig.updateProgress(
                payload.kills(), payload.tier())
        );
    }

    static void handleSyncActivePowers(SyncActivePowersPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientActivePowers.set(
                payload.powers(), payload.capabilities(), payload.grantLayers())
        );
    }

    static void handleSyncAbilitySlots(SyncAbilitySlotsPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            com.cyberday1.neoorigins.client.ClientAbilitySlots.set(payload.slots());
            // Cooldowns are keyed by slot, and the server re-sends the running ones
            // right after this roster (syncAbilitySlotsToPlayer).
            com.cyberday1.neoorigins.client.ClientCooldownState.clear();
        });
    }

    static void handleSyncFoodNutrition(SyncFoodNutritionPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientFoodNutrition.set(payload.overrides())
        );
    }

    static void handleOpenEditorScreen(OpenEditorScreenPayload payload, IPayloadContext ctx) {
        // Defensive: payload is registered playToClient, but a malformed routing
        // shouldn't crash a dedicated server by classloading Minecraft. The
        // actual `new OriginEditorScreen(...)` lives in ClientOriginState so
        // its constant-pool reference to a Screen subclass stays out of this
        // common-side class — RuntimeDistCleaner walks NEW opcodes during
        // dedicated-server verification and rejects Screen if it's referenced
        // here directly.
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientOriginState.openEditorScreen()
        );
    }

    static void handleCreatorResult(
            CreatorResultPayload payload, IPayloadContext ctx) {
        // Registered playToClient; same dist-safety guard as handleOpenEditorScreen.
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientCreatorState.setResult(
                payload.ok(), payload.message())
        );
    }

    static void handleOriginTemplates(
            OriginTemplatesPayload payload, IPayloadContext ctx) {
        // Same dedicated-server dist-cleaner guard as handleOpenEditorScreen.
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientTemplateCache.setFromJson(payload.json())
        );
    }

    static void handleOpenMobCreatorScreen(
            OpenMobCreatorScreenPayload payload,
            IPayloadContext ctx) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientMobCreatorState.openMobCreatorScreen());
    }

    static void handleSyncPlayerPowers(SyncPlayerPowersPayload payload, IPayloadContext ctx) {
        // Dist-safety: registered playToClient, but a stray route shouldn't
        // classload the client-only store on a dedicated server.
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientPlayerPowers.set(
                payload.playerId(), payload.origins(), payload.powers(),
                payload.capabilities(), payload.evolutionTier()));
    }

    static void handleRemovePlayerPowers(RemovePlayerPowersPayload payload, IPayloadContext ctx) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientPlayerPowers.remove(payload.playerId()));
    }

    static void handleSyncPlayerMorph(SyncPlayerMorphPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientMorphState.set(
                payload.entityId(), payload.spec().orElse(null)));
    }

    static void handleTriggerMorphAnimation(
            TriggerMorphAnimationPayload payload,
            IPayloadContext ctx) {
        // Registered playToClient; the morph dummy and the animation bridges are
        // client-only, so the same dedicated-server dist-cleaner guard as
        // handleOpenEditorScreen keeps MorphActionClientHandler out of this common
        // class's resolved constant pool on a server.
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.MorphActionClientHandler.triggerAnimation(
                payload.entityId(), payload.controller().orElse(null),
                payload.animation(), payload.stop()));
    }

    static void handleMorphEntityEvent(
            MorphEntityEventPayload payload,
            IPayloadContext ctx) {
        // Same dedicated-server dist-cleaner guard as handleTriggerMorphAnimation.
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.MorphActionClientHandler.entityEvent(
                payload.entityId(), payload.event()));
    }

    static void handleSyncInvisibilityArmor(SyncInvisibilityArmorPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientInvisibilityArmorState.set(
                payload.entityId(), payload.hideArmor()));
    }

    /**
     * Replace the local hidden-entity set with the server's current verdict for
     * {@code neoorigins:prevent_entity_render}. Full replacement, not a delta —
     * see {@link SyncHiddenEntitiesPayload}.
     */
    /** Replace the local glowing-entity set for {@code neoorigins:entity_glow}. */
    static void handleSyncGlowingEntities(
            SyncGlowingEntitiesPayload payload,
            IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientGlowingEntities.set(payload.colorsById()));
    }

    static void handleSyncUnpushableEntities(
            com.cyberday1.neoorigins.network.payload.SyncUnpushableEntitiesPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientUnpushableEntities.set(payload.entityIds()));
    }

    static void handleSyncHiddenEntities(
            SyncHiddenEntitiesPayload payload,
            IPayloadContext ctx) {
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.ClientHiddenEntities.set(payload.entityIds()));
    }

    static void handleSyncElytraFlight(SyncElytraFlightPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ResourceLocation tex = null;
            if (!payload.texture().isBlank()) {
                tex = ResourceLocation.tryParse(payload.texture());
                if (tex == null) {
                    com.cyberday1.neoorigins.NeoOrigins.LOGGER.warn(
                        "[elytra_render] malformed texture_location '{}' — falling back to vanilla elytra texture",
                        payload.texture());
                }
            }
            com.cyberday1.neoorigins.client.ClientElytraFlightState.set(
                payload.entityId(), payload.render(), payload.always(), tex);
        });
    }

    static void handleSyncKeybindRegistry(SyncKeybindRegistryPayload payload, IPayloadContext ctx) {
        // Dist-safety: registered playToClient, but routing weirdness shouldn't
        // classload Minecraft on a dedicated-server JVM.
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        ctx.enqueueWork(() ->
            com.cyberday1.neoorigins.client.HotkeyAssignments.set(
                payload.declaredKeys(), payload.continuousFlags(), payload.powerToKey())
        );
    }

    static void handleSyncActiveTheme(SyncActiveThemePayload payload, IPayloadContext ctx) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        ctx.enqueueWork(() -> {
            String raw = payload.themeId();
            ResourceLocation id = (raw == null || raw.isEmpty()) ? null : ResourceLocation.tryParse(raw);
            com.cyberday1.neoorigins.client.theme.ActiveThemeRegistry.setServerDeclared(id);
        });
    }
}
