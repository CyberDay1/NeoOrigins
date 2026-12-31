package com.cyberday1.neoorigins.event;

import com.cyberday1.neoorigins.config.GameplayConfig;
import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.data.OriginClaimsData;
import com.cyberday1.neoorigins.service.RandomOriginPool;
import com.cyberday1.neoorigins.service.OriginChangeService;
import com.cyberday1.neoorigins.config.GameplayConfig.RandomMode;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.compat.CompatPlayerState;
import com.cyberday1.neoorigins.compat.CompatTickScheduler;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.api.origin.OriginLayer;
import com.cyberday1.neoorigins.api.origin.OriginUpgrade;
import com.cyberday1.neoorigins.network.NeoOriginsNetwork;
import com.cyberday1.neoorigins.power.keybind.VanillaKeyMotion;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.cyberday1.neoorigins.service.MinionTracker;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementRequirements;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerWakeUpEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = NeoOrigins.MOD_ID)
public class PlayerLifecycleEvents {

    /** Grace period (in ticks) after login to retry the origin check if data wasn't loaded yet. */
    private static final int LOGIN_RETRY_TICKS = 100;
    private static final java.util.Map<java.util.UUID, Integer> pendingOriginCheck = new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * Players whose origin powers could not be derived at login because the
     * datapack-driven managers weren't loaded yet (UUID → ticks remaining).
     * Drained in the tick handler: once the managers can resolve the player's
     * persisted origin, we re-apply the full power set and re-sync. This is the
     * self-healing fallback for the relog/login data-load race.
     */
    private static final java.util.Map<java.util.UUID, Integer> pendingPowerReapply = new java.util.concurrent.ConcurrentHashMap<>();

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        repairCorruptedVitals(sp);
        purgeExpiredEntitySets(sp);

        // Retry origin check for players who logged in before data was loaded
        Integer remaining = pendingOriginCheck.get(sp.getUUID());
        if (remaining != null) {
            if (LayerDataManager.INSTANCE.getSortedLayers().isEmpty()) {
                if (remaining <= 0) {
                    pendingOriginCheck.remove(sp.getUUID());
                } else {
                    pendingOriginCheck.put(sp.getUUID(), remaining - 1);
                }
            } else {
                pendingOriginCheck.remove(sp.getUUID());
                checkAndPromptOrigin(sp);
            }
        }

        // Drain deferred power re-apply: the player logged in with a persisted
        // origin before the datapack managers were ready, so the power set
        // derived empty. Once the managers can resolve the origin, re-apply the
        // full set server-authoritatively and re-sync; otherwise count down and
        // give up after the grace window (managers genuinely have no such origin).
        Integer reapplyRemaining = pendingPowerReapply.get(sp.getUUID());
        if (reapplyRemaining != null) {
            if (!powerDataNotReady(sp)) {
                pendingPowerReapply.remove(sp.getUUID());
                ActiveOriginService.invalidate(sp.getUUID());
                com.cyberday1.neoorigins.service.EventPowerIndex.invalidate(sp.getUUID());
                applyLoginPowers(sp);
            } else if (reapplyRemaining <= 0) {
                pendingPowerReapply.remove(sp.getUUID());
            } else {
                pendingPowerReapply.put(sp.getUUID(), reapplyRemaining - 1);
            }
        }

        // Drain deferred re-sync after respawn
        Integer resyncRemaining = pendingResync.get(sp.getUUID());
        if (resyncRemaining != null) {
            if (resyncRemaining <= 0) {
                pendingResync.remove(sp.getUUID());
                NeoOriginsNetwork.syncToPlayer(sp);
            } else {
                pendingResync.put(sp.getUUID(), resyncRemaining - 1);
            }
        }

        // Drain deferred trinket re-equip: a Curios slot that wasn't writable at
        // respawn gets retried each tick until it is. Only once the grace window
        // is spent do we fall back to the inventory and then the ground, so a
        // slow-rebuilding slot handler no longer costs the player the item
        // keep_inventory promised to keep.
        var trinketRetry = pendingTrinketRestore.get(sp.getUUID());
        if (trinketRetry != null) {
            trinketRetry.entries.removeIf(t -> restoreTrinketSlot(sp, t));
            if (trinketRetry.entries.isEmpty()) {
                pendingTrinketRestore.remove(sp.getUUID());
            } else if (trinketRetry.ticksLeft <= 0) {
                flushPendingTrinkets(sp);
            } else {
                trinketRetry.ticksLeft--;
            }
        }

        com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.returnLost(sp);
        CompatTickScheduler.tick(sp);
        com.cyberday1.neoorigins.compat.LegacyPrevention.syncContacts(sp);
        MinionTracker.tick(sp);
        // Native active powers bound to a vanilla input key (e.g. key.jump
        // double-jump) are polled here from the server-side input state. Cheap
        // global guard skips the per-power lookup when no pack declares one.
        boolean pollVanillaNative =
            com.cyberday1.neoorigins.power.keybind.PowerKeybindRegistry.hasVanillaNative();
        // KubeJS power_tick: opt-in via hasListeners() — skip the per-power
        // closure allocation entirely when nothing's listening to the
        // high-frequency event.
        boolean fireKubePowerTick =
            com.cyberday1.neoorigins.compat.kubejs.KubeJSEventBridge.powerTickHasListeners();
        ActiveOriginService.forEach(sp, holder -> {
            holder.onTick(sp);
            if (pollVanillaNative) {
                com.cyberday1.neoorigins.power.keybind.PowerKeybindRegistry.pollVanillaNative(sp, holder);
            }
            if (fireKubePowerTick) {
                com.cyberday1.neoorigins.compat.kubejs.KubeJSEventBridge.firePowerTick(sp, holder.id());
            }
        });
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.TICK);
        // Re-sync active powers if a top-level power condition flipping this
        // tick added or dropped a capability the client reads (phasing, glide,
        // fluid walking, HUD and vision tags, wings) — no origin/toggle/dimension
        // trigger catches a runtime condition change. Cheap: only re-sends when
        // the client-read tag set actually changes.
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        // CLIMB fires each tick the player is on a climbable (ladder/vine).
        // Action powers gate further with their own conditions / cooldowns.
        if (sp.onClimbable()) {
            com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
                sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.CLIMB);
        }
    }

    /** Last-seen onGround state per player, for the creative-safe LAND detector below. */
    private static final java.util.Map<java.util.UUID, Boolean> lastOnGround =
        new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Creative-safe {@link com.cyberday1.neoorigins.service.EventPowerIndex.Event#LAND}
     * source. {@code LivingFallEvent} only fires when the player accrues fall
     * distance, which never happens in creative flight or when descending slowly,
     * so {@code action_on_event} powers keyed on {@code land} silently did nothing
     * outside survival. This watches {@code onGround} for a false→true rising edge
     * and dispatches LAND itself.
     *
     * <p>Runs on {@code PlayerTickEvent.Post} so its {@code tickCount} matches the
     * one {@code LivingFallEvent} observes; in survival LivingFallEvent fires first
     * and stamps the tick via {@link com.cyberday1.neoorigins.service.EventPowerIndex#markLandDispatched},
     * so this detector's same-tick dedup check skips it and LAND fires exactly once.
     * Context is null (the player is the subject); the cancellable fall-damage path
     * stays exclusive to the LivingFallEvent source.
     */
    @SubscribeEvent
    public static void onPlayerTickPost(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        VanillaKeyMotion.afterTravel(sp);
        var uuid = sp.getUUID();
        boolean onGround = sp.onGround();
        Boolean prev = lastOnGround.put(uuid, onGround);
        if (onGround && (prev == null || !prev)) {
            if (!com.cyberday1.neoorigins.service.EventPowerIndex.landDispatchedThisTick(uuid, sp.tickCount)) {
                com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
                    sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.LAND);
                com.cyberday1.neoorigins.service.EventPowerIndex.markLandDispatched(uuid, sp.tickCount);
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;

        repairCorruptedVitals(sp);

        // Drop any cache entry left under this UUID by a previous session. The
        // per-player power cache is keyed by UUID and its version tuple
        // (PlayerOriginData.version() is transient and resets to 0 on every
        // deserialize), so a quick relog could otherwise resolve against a stale
        // entry built during the prior session's disconnect window — leaving the
        // origin intact but the resolved power set empty/partial. The CacheEntry
        // identity guard already prevents the cross-session hit; this is the
        // belt-and-suspenders so the very first read this login rebuilds clean.
        ActiveOriginService.invalidate(sp.getUUID());
        com.cyberday1.neoorigins.service.EventPowerIndex.invalidate(sp.getUUID());
        com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.forget(sp.getUUID());

        // Server-authoritative (re)application of the full power set derived from
        // the persisted origin selection. This is the self-healing path: it runs
        // every join and is idempotent (onGranted/onLogin re-apply attribute
        // modifiers and re-register event handlers from a clean slate above), so
        // a player who lost powers to any prior race recovers them on next login.
        applyLoginPowers(sp);

        if (LayerDataManager.INSTANCE.getSortedLayers().isEmpty()) {
            // Data hasn't loaded yet — defer the origin check to tick handler
            pendingOriginCheck.put(sp.getUUID(), LOGIN_RETRY_TICKS);
        } else {
            checkAndPromptOrigin(sp);
        }

        // If the datapack-driven origin/power managers weren't fully loaded when
        // we derived the power set above, the resolved set could be empty even
        // though the player has a persisted origin. Schedule a re-apply+re-sync
        // that fires once the managers report content, so powers self-heal
        // without a manual relog. No-op when everything was already loaded.
        if (powerDataNotReady(sp)) {
            pendingPowerReapply.put(sp.getUUID(), LOGIN_RETRY_TICKS);
        }
    }

    /**
     * Re-derives and re-applies the player's full power set from their persisted
     * origin, server-authoritatively, then pushes the authoritative state to the
     * client. Safe to call repeatedly — power lifecycle re-application is
     * idempotent and the client mirror is fully replaced by the sync.
     */
    private static void applyLoginPowers(ServerPlayer sp) {
        // Global power sets (apoli:global): grant/reconcile before onLogin so the
        // freshly-granted powers receive their onLogin dispatch in the same pass.
        com.cyberday1.neoorigins.service.GlobalPowerService.reconcilePlayer(sp);

        com.cyberday1.neoorigins.service.KeylessToggleRelease.release(sp);

        // Before onLogin, which seeds any bar that has no stored value yet.
        com.cyberday1.neoorigins.compat.CompatAttachments.dropStaleResources(sp);

        ActiveOriginService.forEach(sp, holder -> holder.onLogin(sp));
        com.cyberday1.neoorigins.service.EventPowerIndex.restoreRestrictedHandlers(sp);

        // Clamp health to the (possibly changed) max — catches stale health
        // from modifier loss, evolution tier changes while offline, or attribute
        // reloads that reduced max_health below current health.
        if (sp.getHealth() > sp.getMaxHealth()) {
            sp.setHealth(sp.getMaxHealth());
        }

        NeoOriginsNetwork.syncRegistryToPlayer(sp);
        // Push the named-keybind registry BEFORE syncToPlayer: the latter sends
        // SyncOriginsPayload, and the client must already have its hotkey
        // assignments so named-hotkey actives aren't dead until a /reload (#99).
        NeoOriginsNetwork.syncKeybindRegistryToPlayer(sp);
        NeoOriginsNetwork.syncToPlayer(sp);
        NeoOriginsNetwork.syncClaimsToPlayer(sp);
        NeoOriginsNetwork.syncEvolutionToPlayer(sp);
        NeoOriginsNetwork.syncActiveThemeToPlayer(sp);
    }

    /**
     * True when the player has a persisted origin but the datapack-driven managers
     * can't yet resolve its powers (managers still empty at login). In that state
     * the derived power set would be empty, so we must defer a re-apply until the
     * datapack finishes loading rather than locking in an empty grant.
     */
    private static boolean powerDataNotReady(ServerPlayer sp) {
        PlayerOriginData data = sp.getData(OriginAttachments.originData());
        if (data.getOrigins().isEmpty()) return false; // nothing to re-derive
        for (var entry : data.getOrigins().entrySet()) {
            if (OriginDataManager.INSTANCE.getOrigin(entry.getValue()) != null) {
                return false; // at least one origin resolves — managers are up
            }
        }
        return true; // has stored origins but none resolve yet → managers not ready
    }

    private static void checkAndPromptOrigin(ServerPlayer sp) {
        PlayerOriginData data = sp.getData(OriginAttachments.originData());

        // Reconcile any previously deferred equipment on returning or legacy saves.
        if (data.isHadAllOrigins() || !data.getOrigins().isEmpty()) {
            // Only a completed selection can release pending equipment. A partial
            // first pick may have been interrupted between layers.
            if (!data.isHadAllOrigins() && OriginChangeService.needsChoice(sp)) {
                NeoOriginsNetwork.openSelectionScreen(sp, false);
            } else {
                OriginChangeService.completeSelection(sp);
            }
            return;
        }

        boolean needsOrigin = false;
        for (var layer : LayerDataManager.INSTANCE.getSortedLayers()) {
            if (!data.hasOriginForLayer(layer.id())) {
                NeoOrigins.LOGGER.debug("Player {} needs origin for layer {} (stored: {})",
                    sp.getName().getString(), layer.id(), data.getOrigins().keySet());
                needsOrigin = true;
                break;
            }
        }
        if (needsOrigin) {
            if (GameplayConfig.isSkipInitialSelection()) {
                // Skip the picker entirely: leave the player origin-less. Mark
                // selection "complete" so the first-pick invulnerability guard
                // releases and this check doesn't re-prompt on every relog. They
                // stay origin-less until granted one later (e.g. Orb of Origin).
                OriginChangeService.completeSelection(sp);
                NeoOrigins.LOGGER.info("Skipped initial origin selection for {} (skip_initial_selection)",
                    sp.getName().getString());
            } else if (GameplayConfig.isAutoHuman()) {
                assignAutoHuman(sp);
            } else if (GameplayConfig.getRandomMode() == RandomMode.FIRST_JOIN) {
                assignRandomOrigins(sp);
            } else {
                NeoOriginsNetwork.openSelectionScreen(sp, false);
            }
        }
    }

    /** Removes add_to_set entries whose time_limit has run out; the tick handler's step, callable without config. */
    public static void purgeExpiredEntitySets(ServerPlayer sp) {
        sp.getData(OriginAttachments.originData()).purgeExpiredEntitySets(sp);
    }

    private static void repairCorruptedVitals(ServerPlayer sp) {
        if (!Float.isFinite(sp.getHealth())) {
            NeoOrigins.LOGGER.warn(
                "Repairing corrupted Health on {} ({}): was {}, resetting to max",
                sp.getName().getString(), sp.getUUID(), sp.getHealth());
            sp.setHealth(sp.getMaxHealth());
        }
        if (!Float.isFinite(sp.getAbsorptionAmount())) {
            NeoOrigins.LOGGER.warn(
                "Repairing corrupted AbsorptionAmount on {} ({}): was {}, resetting to 0",
                sp.getName().getString(), sp.getUUID(), sp.getAbsorptionAmount());
            sp.setAbsorptionAmount(0.0f);
        }
    }

    /**
     * Re-push the config-filtered origin registry after a datapack reload
     * (and on login). {@code /reload} re-runs {@code OriginDataManager.apply()},
     * which repopulates the shared singleton with the *unfiltered* origin set
     * (config-disabled origins are intentionally kept so {@code /neoorigins set}
     * can still reference them). On an integrated server the selection screen
     * shares that singleton, so without a re-sync the disabled origins reappear
     * in the picker after {@code /reload}. NeoForge fires this for the single
     * joining player on login, or for every player on {@code /reload} —
     * {@link OnDatapackSyncEvent#getRelevantPlayers()} resolves the right set.
     */
    @SubscribeEvent
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        // Recipes may have changed (a reload, or inline recipes injected on this sync).
        com.cyberday1.neoorigins.compat.condition.HasIngredientCondition.clearCache();
        // A reload (no single joining player): move holders onto changed definitions first.
        if (event.getPlayer() == null) {
            com.cyberday1.neoorigins.service.PowerReloadReconciler.afterReload(event.getRelevantPlayers().toList());
            event.getRelevantPlayers().forEach(PlayerLifecycleEvents::dropUnheldEntitySlices);
        }
        event.getRelevantPlayers().forEach(sp -> {
            // Re-apply global power sets so a /reload that added or removed an
            // apoli:global set immediately grants/revokes for online players.
            com.cyberday1.neoorigins.service.GlobalPowerService.reconcilePlayer(sp);
            // The reload cleared native resource meta and backing; grant and login are the only other places they're set.
            com.cyberday1.neoorigins.power.builtin.ResourcePower.restoreAfterReload(sp);
            NeoOriginsNetwork.syncRegistryToPlayer(sp);
            NeoOriginsNetwork.syncKeybindRegistryToPlayer(sp);
            NeoOriginsNetwork.syncActiveThemeToPlayer(sp);
        });
    }

    /** Glow/hide slices of powers a reload took away; embedded children follow their parent. */
    private static void dropUnheldEntitySlices(ServerPlayer sp) {
        var held = ActiveOriginService.activePowerIds(sp);
        java.util.function.Predicate<net.minecraft.resources.Identifier> keep = id -> {
            if (held.contains(id)) return true;
            int split = id.getPath().indexOf(com.cyberday1.neoorigins.data.EmbeddedPowerLoading.SEGMENT);
            return split > 0 && held.contains(net.minecraft.resources.Identifier.fromNamespaceAndPath(
                id.getNamespace(), id.getPath().substring(0, split)));
        };
        com.cyberday1.neoorigins.power.builtin.EntityGlowPower.retainHeld(sp, keep);
        com.cyberday1.neoorigins.power.builtin.PreventEntityRenderPower.retainHeld(sp, keep);
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        // Only the open picker session ends. Its unconfirmed selections stayed equipped.
        if (sp.hasData(OriginAttachments.originData())) sp.getData(OriginAttachments.originData()).cancelPicker();
        var uuid = sp.getUUID();
        com.cyberday1.neoorigins.service.ProjectileActionRegistry.playerLeft(uuid);
        pendingOriginCheck.remove(uuid);
        pendingPowerReapply.remove(uuid);
        pendingResync.remove(uuid);
        // Not a plain remove: a pending trinket is an item the player still owns,
        // so settle it (slot, then inventory, then ground) before dropping the
        // bookkeeping. Logging out mid-retry must not delete it.
        flushPendingTrinkets(sp);
        lastOnGround.remove(uuid);
        NeoOriginsNetwork.clearPhaseGate(uuid);
        com.cyberday1.neoorigins.power.morph.ServerMorphState.remove(uuid);
        MorphHitboxEvents.forget(uuid);
        ForcedPoseEvents.forget(uuid);
        CompatTickScheduler.clearPlayer(uuid);
        com.cyberday1.neoorigins.compat.LegacyPrevention.clearPlayer(uuid);
        CompatPlayerState.removePlayer(uuid);
        NeoOriginsNetwork.clearDebounce(uuid);
        // Summoned minions are session-scoped and die with the logout, but tamed
        // pets get vanilla-pet persistence: they stay in the world (tame state
        // rides the persistent minion_owner attachment; their AI goals resolve
        // the owner lazily by UUID) and their tracker entries are kept so
        // max_tamed caps and death backlash stay correct across the relog.
        MinionTracker.clearAllExceptType(uuid,
            com.cyberday1.neoorigins.power.builtin.TameMobPower.tamedMobKey());
        com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.onPlayerLogout(sp);
        ActiveOriginService.invalidate(uuid);
        com.cyberday1.neoorigins.service.EventPowerIndex.invalidate(uuid);
        com.cyberday1.neoorigins.service.CombatTracker.forget(uuid);
        com.cyberday1.neoorigins.service.FirstPickGraceTracker.clear(uuid);
        // Abort any spawn_location biome search still running for this player —
        // there is nobody left to teleport, and the worker would otherwise burn
        // its full budget for nothing.
        com.cyberday1.neoorigins.service.AsyncSpawnLocator.cancel(uuid);
        com.cyberday1.neoorigins.power.builtin.ModelColorPower.clearPlayer(uuid);
        com.cyberday1.neoorigins.power.builtin.ResourcePower.clearPlayer(uuid);
        com.cyberday1.neoorigins.power.util.PowerUpkeep.clearPlayer(uuid);
        com.cyberday1.neoorigins.power.builtin.ShadowOrbPower.clearPlayer(uuid);
        com.cyberday1.neoorigins.power.builtin.StealthPower.clearPlayer(uuid);
        com.cyberday1.neoorigins.power.builtin.EntityGlowPower.clearPlayer(uuid);
        com.cyberday1.neoorigins.power.builtin.PreventEntityRenderPower.clearPlayer(uuid);
        InteractionPowerEvents.clearPlayer(uuid);
        com.cyberday1.neoorigins.power.builtin.ActionOnEventPower.clearTokens(uuid);
        com.cyberday1.neoorigins.power.builtin.KillLootDropsPower.clearTokens(uuid);
        com.cyberday1.neoorigins.power.builtin.BounceOnLandPower.clearPlayer(uuid);
        com.cyberday1.neoorigins.power.builtin.WraithPhasePower.clearPlayer(uuid);
        com.cyberday1.neoorigins.service.JumpActionRegistry.clearPlayer(uuid);
        com.cyberday1.neoorigins.compat.condition.DelayCondition.clearPlayer(uuid);
    }

    /** Send the current appearance and Figura state as soon as another player becomes visible. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer observer)) return;
        if (!(event.getTarget() instanceof ServerPlayer tracked)) return;
        NeoOriginsNetwork.sendTrackingStateTo(observer, tracked);
    }

    /**
     * When an observer stops tracking a player (they moved out of range / were
     * removed), evict that player's Figura-facing state from the observer's client
     * store so it can't go stale or leak. The observer re-receives current state
     * on the next StartTracking. Only the observer's own client is told — this is
     * a client-side eviction, so it rides a normal server→that-observer packet.
     */
    @SubscribeEvent
    public static void onStopTracking(PlayerEvent.StopTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer observer)) return;
        if (!(event.getTarget() instanceof ServerPlayer tracked)) return;
        NeoOriginsNetwork.clearPlayerPowersStateFor(observer, tracked.getUUID());
    }

    /**
     * Dimension restrictions filter the active-powers map, so any dimension
     * transition invalidates the client's mirror. Push a fresh sync.
     */
    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        NeoOriginsNetwork.syncActivePowersToPlayer(sp);
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.DIMENSION_CHANGE);
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        // Clear per-slot activation debounce — the new ServerPlayer's tickCount
        // resets to 0 on respawn, so any stored "last activate tick" from before
        // death would block all skill activations until the new tickCount caught
        // up (potentially tens of minutes).
        NeoOriginsNetwork.clearDebounce(sp.getUUID());
        // A respawned player starts with no delay-condition history.
        com.cyberday1.neoorigins.compat.condition.DelayCondition.clearPlayer(sp.getUUID());
        if (!event.isEndConquered() && GameplayConfig.getRandomMode() == RandomMode.EVERY_DEATH) {
            ActiveOriginService.revokeAllPowers(sp);
            PlayerOriginData data = sp.getData(OriginAttachments.originData());
            // The reroll gives these up, so their unique-layer claims must go too.
            var claims = OriginClaimsData.get(sp.level().getServer());
            data.getOrigins().forEach((layer, origin) -> {
                if (AdminConfig.isUniqueLayer(layer)) claims.releaseIfOwner(layer, origin, sp.getUUID());
            });
            data.clearForReroll();
            com.cyberday1.neoorigins.service.GlobalPowerService.reconcilePlayer(sp);
            assignRandomOrigins(sp);
            com.cyberday1.neoorigins.service.EventPowerIndex.restoreRestrictedHandlers(sp);
        } else {
            ActiveOriginService.forEach(sp, holder -> holder.onRespawn(sp));
            com.cyberday1.neoorigins.service.EventPowerIndex.restoreRestrictedHandlers(sp);
            NeoOriginsNetwork.syncToPlayer(sp);
            // Vanilla creates the respawned ServerPlayer with default (20) max_health
            // and fills it, THEN onRespawn re-applies the origin's max_health modifier
            // — which raises the max but never the current health. Without this the
            // player would respawn at 20/30 instead of full. Respawn is already a
            // full-heal moment in vanilla, so healing to the boosted max here matches
            // that and fills the bonus hearts.
            sp.setHealth(sp.getMaxHealth());
        }
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.RESPAWN);
        // modify_player_spawn — per-power respawn override. Runs before the
        // bed-less fallback and may also override the bed if override_bed=true.
        // First power that resolves a location wins; if none do, the origin's
        // own spawn_location is the fallback. Locating a biome-driven spawn is
        // far too expensive to do on the server thread, so the chain runs
        // asynchronously and applies the teleport on a later tick — see
        // OriginSpawnService.applyRespawnSpawnOverrides for the ordering
        // guarantee.
        if (!event.isEndConquered()) {
            com.cyberday1.neoorigins.service.OriginSpawnService.applyRespawnSpawnOverrides(sp);
        }

        // Re-equip trinkets kept via keep_inventory, into the exact slot they died
        // in. A slot that isn't writable yet is NOT failed over to the inventory
        // here: Curios rebuilds its slot counts on its own schedule after respawn,
        // so an unready slot is usually a timing miss rather than a real one, and
        // the inventory fallback drops the item outright once the inventory is
        // full. Defer instead and retry over a grace window.
        var trinkets = KEPT_TRINKETS.remove(sp.getUUID());
        if (trinkets != null) {
            var deferred = new java.util.ArrayList<KeptTrinket>();
            for (var t : trinkets) {
                if (!restoreTrinketSlot(sp, t)) deferred.add(t);
            }
            deferTrinkets(sp.getUUID(), deferred);
        }

        // Recall surviving tamed pets to the respawned tamer (vanilla-pet
        // semantics). Runs AFTER the spawn-override teleports above so the pets
        // arrive at the tamer's final respawn position, and rebinds their AI
        // goals — the follow/defend goals captured the OLD (now-dead)
        // ServerPlayer instance at tame time and would idle forever otherwise.
        // Gated on !isEndConquered: exiting the End also fires this event, but
        // the player didn't die there, so don't yank pets across the world.
        if (!event.isEndConquered()) {
            com.cyberday1.neoorigins.power.builtin.TameMobPower.recallTamedOnRespawn(sp);
        }


        // Deferred re-sync: the client may not be ready for packets at respawn time,
        // causing the HUD/info to show stale state until relog.
        pendingResync.put(sp.getUUID(), 2);
    }

    /** Players awaiting a deferred origin re-sync after respawn (UUID → ticks remaining). */
    private static final java.util.Map<java.util.UUID, Integer> pendingResync = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Applies datapack-defined origin upgrades when a player earns an advancement.
     * Each origin can declare {@code upgrades: [{advancement, origin, announcement}]}
     * in its JSON; when the referenced advancement fires and the player is currently
     * that origin on some layer, we swap them to the target origin on the same layer.
     *
     * <p>Runs every origin-layer the player currently has — so the same advancement
     * can drive different swaps on different layers (e.g. an origin evolution on the
     * origin layer and an unrelated class promotion on the class layer).
     *
     * <p>Listens to criterion grants rather than {@code AdvancementEarnEvent}, which
     * NeoForge fires only for advancements with a {@code display} block.
     */
    @SubscribeEvent
    public static void onAdvancementProgress(AdvancementEvent.AdvancementProgressEvent event) {
        if (event.getProgressType() != AdvancementEvent.AdvancementProgressEvent.ProgressType.GRANT) return;
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        if (!justCompleted(event.getAdvancement().value().requirements(),
                event.getAdvancementProgress(), event.getCriterionName())) return;
        Identifier earnedId = event.getAdvancement().id();

        // ADVANCEMENT_EARNED action — fires for every earned advancement so
        // action_on_event powers can react. Folded into this existing handler
        // (rather than a second subscriber) since earnedId is already resolved.
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(sp,
            com.cyberday1.neoorigins.service.EventPowerIndex.Event.ADVANCEMENT_EARNED,
            new com.cyberday1.neoorigins.service.EventPowerIndex.AdvancementContext(earnedId));

        PlayerOriginData data = sp.getData(OriginAttachments.originData());
        // Snapshot before iteration — applyOriginPowers mutates the data map.
        var snapshot = new java.util.ArrayList<>(data.getOrigins().entrySet());
        for (var entry : snapshot) {
            Identifier layerId = entry.getKey();
            Identifier currentOriginId = entry.getValue();
            Origin origin = OriginDataManager.INSTANCE.getOrigin(currentOriginId);
            if (origin == null) continue;

            for (OriginUpgrade upgrade : origin.upgrades()) {
                if (!earnedId.equals(upgrade.advancement())) continue;
                if (!OriginDataManager.INSTANCE.hasOrigin(upgrade.origin())) {
                    NeoOrigins.LOGGER.warn(
                        "Origin upgrade from {} references unknown target origin {} — skipping",
                        currentOriginId, upgrade.origin());
                    continue;
                }

                // An OriginChangedEvent listener may cancel or redirect the upgrade, and a
                // unique origin another player holds blocks it.
                var outcome = OriginChangeService.change(
                    sp, layerId, upgrade.origin(), OriginChangeService.Mode.NORMAL, true);
                if (outcome.origin() == null) {
                    NeoOrigins.LOGGER.info("Skipped {}'s upgrade on layer {} to {}: {}",
                        sp.getName().getString(), layerId, upgrade.origin(), outcome.result());
                    break;
                }

                announceUpgrade(sp, upgrade.announcement());

                NeoOrigins.LOGGER.info(
                    "Upgraded {}'s origin on layer {}: {} → {} (via advancement {})",
                    sp.getName().getString(), layerId, currentOriginId, upgrade.origin(), earnedId);
                // One upgrade per layer per advancement — if authors want chains,
                // they should use distinct advancements.
                break;
            }
        }
    }

    private static void assignAutoHuman(ServerPlayer sp) {
        PlayerOriginData data = sp.getData(OriginAttachments.originData());
        Identifier originLayer = Identifier.parse("neoorigins:origin");
        Identifier humanOrigin = Identifier.parse("neoorigins:human");

        if (!data.hasOriginForLayer(originLayer) && OriginDataManager.INSTANCE.hasOrigin(humanOrigin)
                && !claimBlocker(sp, originLayer).test(humanOrigin)) {
            OriginChangeService.change(
                sp, originLayer, humanOrigin, OriginChangeService.Mode.ADMIN, true);
            NeoOrigins.LOGGER.info("Auto-assigned human origin to {}", sp.getName().getString());
        }

        // Check if any remaining layers (class) still need selection. Only count a
        // layer that actually has a selectable origin — a layer whose entire option
        // list is config-disabled (e.g. every Class toggled off) can never be filled,
        // so treating it as pending would open a screen the client silently skips and
        // leave the player stuck in the first-pick invulnerability state forever
        // (issue #113). Mirrors the unfillable-layer handling in assignRandomOrigins.
        boolean needsMore = OriginChangeService.needsChoice(sp);
        if (needsMore) {
            NeoOriginsNetwork.openSelectionScreen(sp, false);
        } else {
            OriginChangeService.completeSelection(sp);
        }
    }

    /**
     * One random origin for {@code layer}: available under the layer's conditions,
     * {@code eligible}, and not in {@code exclude_random}. Null when none qualify.
     */
    static Identifier pickRandomOrigin(OriginLayer layer, java.util.Map<Identifier, Identifier> choices,
                                             java.util.function.Predicate<Identifier> eligible,
                                             java.util.function.IntUnaryOperator nextInt) {
        return RandomOriginPool.pick(
            RandomOriginPool.of(layer, layer.getAvailableOriginIds(choices), eligible.negate()), nextInt);
    }

    /** What the picker would list: loaded, not unchoosable, not disabled. */
    private static boolean isOffered(Identifier id) {
        Origin o = OriginDataManager.INSTANCE.getOrigin(id);
        return o != null && !o.unchoosable() && !ContentTogglesConfig.isOriginDisabled(id);
    }

    /** Automatic assignment can never authorize a transfer of someone else's claim. */
    private static java.util.function.Predicate<Identifier> claimBlocker(ServerPlayer sp, Identifier layerId) {
        if (!AdminConfig.isUniqueLayer(layerId)) return id -> false;
        OriginClaimsData claims = OriginClaimsData.get(sp.level().getServer());
        return id -> claims.isClaimedByOther(layerId, id, sp.getUUID());
    }

    private static void assignRandomOrigins(ServerPlayer sp) {
        PlayerOriginData data = sp.getData(OriginAttachments.originData());
        List<String> assigned = new ArrayList<>();

        for (OriginLayer layer : LayerDataManager.INSTANCE.getSortedLayers()) {
            Identifier layerId = layer.id();
            if (data.hasOriginForLayer(layerId)) continue;

            var heldByOther = claimBlocker(sp, layerId);
            Identifier picked = pickRandomOrigin(layer, data.getOrigins(),
                id -> isOffered(id) && !heldByOther.test(id), sp.getRandom()::nextInt);
            if (picked == null) continue;
            OriginChangeService.change(
                sp, layerId, picked, OriginChangeService.Mode.ADMIN, false);
            assigned.add(picked.toString());
        }

        OriginChangeService.completeSelection(sp);
        NeoOriginsNetwork.syncToPlayer(sp);
        NeoOriginsNetwork.syncClaimsToAll(sp.level().getServer());
        NeoOrigins.LOGGER.info("Randomly assigned origins to {}: {}",
            sp.getName().getString(), String.join(", ", assigned));
    }

    @SubscribeEvent
    public static void onPlayerWakeUp(PlayerWakeUpEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.WAKE_UP);
    }

    /** One inventory stack kept across death, with the slot it was taken from. */
    private record KeptStack(int slot, net.minecraft.world.item.ItemStack stack) {}

    /** Per-player stash for items kept across death via KeepInventoryPower. */
    private static final java.util.Map<java.util.UUID, java.util.List<KeptStack>> KEPT_STASH
        = new java.util.concurrent.ConcurrentHashMap<>();

    /** One Curios stack kept across death, with the slot to re-equip into. */
    record KeptTrinket(
        com.cyberday1.neoorigins.compat.condition.AccessoryInspector.Source source,
        String slotId, int index, net.minecraft.world.item.ItemStack stack) {}

    /** Per-player stash for trinket (Curios) items kept across death. */
    private static final java.util.Map<java.util.UUID, java.util.List<KeptTrinket>> KEPT_TRINKETS
        = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * How long a kept trinket may wait for its slot to become writable before we
     * give up and fall back. Three seconds is far longer than any handler needs to
     * rebuild its slots, and the cost of waiting is nothing — the stack is held in
     * the stash, not in the world.
     */
    private static final int TRINKET_RETRY_TICKS = 60;

    /** Kept trinkets whose slot wasn't writable yet, with the grace window left. */
    static final class PendingTrinkets {
        final java.util.List<KeptTrinket> entries;
        int ticksLeft;

        PendingTrinkets(java.util.List<KeptTrinket> entries, int ticksLeft) {
            this.entries = entries;
            this.ticksLeft = ticksLeft;
        }
    }

    /** Per-player trinkets awaiting a retry (drained in {@link #onPlayerTick}). */
    static final java.util.Map<java.util.UUID, PendingTrinkets> pendingTrinketRestore
        = new java.util.concurrent.ConcurrentHashMap<>();

    /** Re-equips a kept trinket into its original slot. True when it went back. */
    private static boolean restoreTrinketSlot(ServerPlayer sp, KeptTrinket t) {
        return com.cyberday1.neoorigins.compat.condition.AccessoryInspector.restoreSlot(
            sp, t.source(), t.slotId(), t.index(), t.stack());
    }

    /**
     * Queues trinkets whose slot wasn't writable yet for a retry.
     *
     * <p>Accumulates rather than replaces. Dying again inside the grace window is
     * ordinary (respawning into lava, or the void), and a plain {@code put} would
     * discard the first death's stash and destroy those items outright — the stash
     * is the only remaining reference to them.
     */
    static void deferTrinkets(java.util.UUID uuid, java.util.List<KeptTrinket> deferred) {
        if (deferred.isEmpty()) return;
        var existing = pendingTrinketRestore.get(uuid);
        if (existing == null) {
            pendingTrinketRestore.put(uuid, new PendingTrinkets(
                new java.util.ArrayList<>(deferred), TRINKET_RETRY_TICKS));
        } else {
            existing.entries.addAll(deferred);
            existing.ticksLeft = TRINKET_RETRY_TICKS;
        }
    }

    /**
     * Last resort once the grace window is spent, and on logout so nothing is lost
     * when the retry never got to finish: original slot, then the inventory, then
     * the ground.
     */
    private static void flushPendingTrinkets(ServerPlayer sp) {
        var pending = pendingTrinketRestore.remove(sp.getUUID());
        if (pending == null) return;
        for (var t : pending.entries) {
            if (restoreTrinketSlot(sp, t)) continue;
            if (!sp.getInventory().add(t.stack())) sp.drop(t.stack(), false);
        }
    }

    /**
     * Puts a stashed stack back in the slot it died in, if that slot is still free.
     *
     * <p>Restoring by slot rather than via {@code Inventory.add} matters twice over.
     * {@code add} only ever fills the main inventory (0-35), so armour (36-39) and the
     * offhand (40) came back as loose inventory items instead of staying equipped; and
     * once the inventory was full {@code add} failed outright and the item was dropped
     * on the ground, which is the opposite of what keep_inventory promises. The original
     * slot is free by construction here, because death emptied it.
     *
     * @return true when the stack was placed
     */
    static boolean restoreToOriginalSlot(net.minecraft.world.Container inv, int slot,
                                         net.minecraft.world.item.ItemStack stack) {
        if (inv == null || stack.isEmpty()) return false;
        if (slot < 0 || slot >= inv.getContainerSize()) return false;
        if (!inv.getItem(slot).isEmpty()) return false;
        inv.setItem(slot, stack);
        return true;
    }

    // Wait for the victim's death saves and the killer's cancel_event before
    // removing kept items from live slots or discarding the owner's summons.
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void onLivingDeath(net.neoforged.neoforge.event.entity.living.LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer sp)) return;
        // Only the open picker session ends. Its unconfirmed selections stayed equipped.
        if (sp.hasData(OriginAttachments.originData())) sp.getData(OriginAttachments.originData()).cancelPicker();
        var inv = sp.getInventory();
        var kept = new java.util.ArrayList<KeptStack>();
        // armor (36-39), offhand (40), main (0-35)
        int total = inv.getContainerSize();
        for (int i = 0; i < total; i++) {
            var stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            final int slotIdx = i;
            final var stackRef = stack;
            final boolean[] match = {false};
            ActiveOriginService.forEachOfType(sp, com.cyberday1.neoorigins.power.builtin.KeepInventoryPower.class, cfg -> {
                var cat = com.cyberday1.neoorigins.power.builtin.KeepInventoryPower.SlotCategory.forInventoryIndex(slotIdx);
                if (!com.cyberday1.neoorigins.power.builtin.KeepInventoryPower.matchesSlot(cfg, cat)) return;
                if (!com.cyberday1.neoorigins.power.builtin.KeepInventoryPower.matchesItem(cfg, stackRef)) return;
                match[0] = true;
            });
            if (match[0]) {
                kept.add(new KeptStack(i, stack.copy()));
                inv.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
            }
        }
        if (!kept.isEmpty()) KEPT_STASH.put(sp.getUUID(), kept);

        // Trinket slots (Curios) — keep_inventory must cover them too. Capture
        // matching equipped trinkets, copy them into the stash, and empty the
        // live slot so the mod doesn't drop it; restored on respawn.
        var keptTrinkets = new java.util.ArrayList<KeptTrinket>();
        for (var entry : com.cyberday1.neoorigins.compat.condition.AccessoryInspector.getEquippedEntries(sp)) {
            final boolean[] trinketMatch = {false};
            ActiveOriginService.forEachOfType(sp, com.cyberday1.neoorigins.power.builtin.KeepInventoryPower.class, cfg -> {
                if (!com.cyberday1.neoorigins.power.builtin.KeepInventoryPower.matchesAccessorySlot(cfg, entry.slotId())) return;
                if (!com.cyberday1.neoorigins.power.builtin.KeepInventoryPower.matchesItem(cfg, entry.stack())) return;
                trinketMatch[0] = true;
            });
            if (trinketMatch[0]) {
                keptTrinkets.add(new KeptTrinket(entry.source(), entry.slotId(), entry.index(), entry.stack().copy()));
                com.cyberday1.neoorigins.compat.condition.AccessoryInspector.clearSlot(
                    sp, entry.source(), entry.slotId(), entry.index());
            }
        }
        if (!keptTrinkets.isEmpty()) KEPT_TRINKETS.put(sp.getUUID(), keptTrinkets);

        // Kill tracked SUMMONED minions belonging to the dying summoner — they
        // shouldn't outlive their owner. Tamed pets (tame_mob / tame_target) are
        // exempt: vanilla-pet semantics, so they survive the tamer's death and
        // are recalled to the tamer on respawn (Discord report — pets used to be
        // discarded here alongside the summons). See onPlayerRespawn.
        MinionTracker.clearAllExceptType(sp.getUUID(),
            com.cyberday1.neoorigins.power.builtin.TameMobPower.tamedMobKey());
    }

    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        if (event.getOriginal() instanceof ServerPlayer old) {
            com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.onPlayerClone(old, sp);
        }
        if (!event.isWasDeath()) return;
        var stash = KEPT_STASH.remove(sp.getUUID());
        if (stash == null) return;
        var inv = sp.getInventory();
        for (var kept : stash) {
            if (restoreToOriginalSlot(inv, kept.slot(), kept.stack())) continue;
            if (!inv.add(kept.stack())) sp.drop(kept.stack(), false);
        }
    }

    /**
     * True when granting {@code criterion} is what completed the advancement. A grant to an
     * advancement that was already done (a spare criterion of an any-of) must not fire again.
     */
    static boolean justCompleted(AdvancementRequirements requirements, AdvancementProgress progress, String criterion) {
        if (!progress.isDone()) return false;
        return !requirements.test(name -> {
            if (name.equals(criterion)) return false;
            var p = progress.getCriterion(name);
            return p != null && p.isDone();
        });
    }

    /** Shows an upgrade's announcement to the audience the config picks; %s becomes the player's name. */
    static void announceUpgrade(ServerPlayer sp, String announcement) {
        if (announcement == null || announcement.isEmpty()) return;
        Component msg = Component.translatable(announcement, sp.getDisplayName());
        switch (GameplayConfig.upgradeAnnounceMode()) {
            case SERVER -> sp.level().getServer().getPlayerList().broadcastSystemMessage(msg, false);
            case PLAYER -> sp.sendSystemMessage(msg);
            case OFF -> {}
        }
    }
}
