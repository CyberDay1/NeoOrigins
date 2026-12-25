package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.origin.OriginLayer;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.OriginClaimsData;
import com.cyberday1.neoorigins.network.payload.CancelOrbPayload;
import com.cyberday1.neoorigins.network.payload.ChooseOriginPayload;
import com.cyberday1.neoorigins.network.payload.OpenOriginScreenPayload;
import com.cyberday1.neoorigins.network.payload.PickerAbandonedPayload;
import com.cyberday1.neoorigins.network.payload.SyncOriginClaimsPayload;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.cyberday1.neoorigins.service.OriginChangeService;
import com.cyberday1.neoorigins.service.OriginLayerChoices;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Server-side origin selection, claim checks and deferred orb or layer commits. */
final class OriginPicker {
    private OriginPicker() {}

    /** Game-master gate, mirroring the REQUIRE_GM predicate every admin
     *  command uses on 26.1 ({@code ServerPlayer.hasPermissions(int)} does not
     *  exist on this mapping). GM-only — no creative bypass — matching
     *  {@code /neoorigins reset}/{@code set}. */
    private static final java.util.function.Predicate<net.minecraft.commands.CommandSourceStack> GM_PERMISSION =
        net.minecraft.commands.Commands.hasPermission(
            new net.minecraft.server.permissions.PermissionCheck.Require(
                net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER));

    static void handleCancelOrb(CancelOrbPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            PlayerOriginData data = sp.getData(OriginAttachments.originData());
            data.setPendingOrbCommit(false);

            // Scoped layer-picker cancel: the scoped layers were cleared up front,
            // so an uncommitted close must roll each back to its previous origin
            // (and re-grant its powers) rather than leave the player without them.
            // No orb was consumed and no XP was charged (deferred to first commit).
            if (data.isPendingLayerPickerCommit()) {
                for (var entry : data.getPendingLayerPickerPrev().entrySet()) {
                    Identifier layer = entry.getKey();
                    Identifier prev = entry.getValue();
                    if (prev != null && !data.hasOriginForLayer(layer)) {
                        data.setOrigin(layer, prev);
                        ActiveOriginService.applyOriginPowers(sp, layer, null, prev);
                    }
                }
                data.setHadAllOrigins(true);
                data.setPendingLayerPickerCommit(false);
                data.setPendingLayerPickerPrev(new HashMap<>());
                data.setPendingLayerPickerCost(0);
                data.setPendingLayerPickerConsumeItem(null);
                PlayerSync.syncToPlayer(sp);
            }
        });
    }

    static void handlePickerAbandoned(PickerAbandonedPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            PlayerOriginData data = sp.getData(OriginAttachments.originData());
            data.setPickerAbandoned(!data.isHadAllOrigins());
            // Abandoning the picker also ends any OP-granted re-selection.
            data.setPendingAdminReselect(false);
        });
    }

    static void handleChooseOrigin(ChooseOriginPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;

            Identifier layerId = payload.layer();
            Identifier originId = payload.origin();

            OriginLayer layer = LayerDataManager.INSTANCE.getLayer(layerId);
            if (layer == null) {
                NeoOrigins.LOGGER.warn("Player {} tried to choose origin for unknown layer {}", sp.getName().getString(), layerId);
                return;
            }

            PlayerOriginData data = sp.getData(OriginAttachments.originData());
            if (!layer.enabled() || (layer.hidden() && !data.hasScopedAdminReselect())
                    || (data.hasScopedAdminReselect() && !data.isPendingAdminReselect(layerId))
                    || (data.isPendingOrbCommit() && !com.cyberday1.neoorigins.content.OrbOfOriginItem.ORIGIN_LAYER.equals(layerId))) {
                NeoOrigins.LOGGER.warn("Player {} chose outside the requested layers: {}", sp.getName().getString(), layerId);
                return;
            }
            // Evaluate again at commit, even when the client saw an unlocked option earlier.
            if (!OriginLayerChoices.offered(layer, data.getOrigins(), check -> check.matches(sp)).contains(originId)) {
                NeoOrigins.LOGGER.warn("Player {} tried to choose origin {} not in layer {}", sp.getName().getString(), originId, layerId);
                reopenAfterRefusal(sp, data);
                return;
            }

            // Unique-origin enforcement. For layers configured as unique
            // (unique_origin_layers), an origin already claimed by another
            // player cannot be taken. An operator in creative mode bypasses
            // the lock (the admin override path). Checked BEFORE any orb is
            // consumed below so a rejected pick never wastes the player's orb.
            boolean uniqueLayer = AdminConfig.isUniqueLayer(layerId);
            boolean uniqueBypass = bypassesUniqueLock(sp);
            if (uniqueLayer && !uniqueBypass
                    && OriginClaimsData.get(sp.level().getServer()).isClaimedByOther(layerId, originId, sp.getUUID())) {
                sp.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                        "That origin has already been claimed by another player on this server.")
                    .withStyle(net.minecraft.ChatFormatting.RED));
                reopenAfterRefusal(sp, data);
                return;
            }

            // First commit after an orb-of-origin use: perform the deferred
            // destructive work now (revoke prior powers, reset flags, deduct
            // XP, consume one orb from inventory, bump orb-use counter).
            // Deferring to first-pick means closing the picker without picking
            // anything is a free cancel — the player keeps their orb and
            // origins.
            if (data.isPendingOrbCommit()) {
                // The orb re-picks only the origin layer, so release just that
                // layer's unique-origin claim (if any). Capture before the commit
                // clears it; the class/other layers keep their claims since the orb
                // no longer resets them.
                Identifier orbLayer =
                    com.cyberday1.neoorigins.content.OrbOfOriginItem.ORIGIN_LAYER;
                Identifier preOrbOrigin = data.getOrigin(orbLayer);
                commitOrbUse(sp, data);
                if (preOrbOrigin != null && AdminConfig.isUniqueLayer(orbLayer)) {
                    OriginClaimsData.get(sp.level().getServer())
                        .releaseIfOwner(orbLayer, preOrbOrigin, sp.getUUID());
                }
            }

            // First commit after a scoped layer-picker was opened (Orb of Class,
            // open_layer_picker action, /neoorigins gui <player> <layer>): the scoped
            // layers were cleared up front, so this fires on the first pick of any
            // of them. Charge the deferred XP cost and (for the Orb of Class)
            // consume one orb. Deferring to first pick means closing the picker is
            // a free cancel (handleCancelOrb restores the prior origins). The
            // reselection anti-cheat gate below tolerates this because the layer
            // was cleared, so oldOrigin is null.
            if (data.isPendingLayerPickerCommit()) {
                commitLayerPicker(sp, data);
            }

            // Any pick re-engages the player — a previous picker-abandon no
            // longer applies.
            data.setPickerAbandoned(false);

            Identifier oldOrigin = data.getOrigin(layerId);

            // Server-authoritative re-selection gate. Changing a layer that
            // already holds an origin (once the player has completed initial
            // selection) is only permitted via an Orb of Origin commit (the
            // paid path — handled just above, which clears the layer so
            // oldOrigin is null here), an OP-granted re-selection
            // (/neoorigins gui <player>, sets pendingAdminReselect on the target),
            // or a sender who is themselves OP. First-time selection
            // (oldOrigin == null) and the initial multi-layer walkthrough
            // (hadAllOrigins still false, incl. back-button re-picks) are
            // always allowed. Without this a non-OP player could reset their
            // origin for free via /neoorigins gui or a crafted ChooseOrigin packet.
            // Re-confirming the same origin still fires CHOSEN callbacks. This
            // needs the same permission as changing it, including on forms.
            boolean isReselection = oldOrigin != null && data.isHadAllOrigins();
            if (isReselection
                    && !data.isPendingOrbCommit()
                    && !data.isPendingAdminReselect(layerId)
                    && !GM_PERMISSION.test(sp.createCommandSourceStack())) {
                NeoOrigins.LOGGER.warn(
                    "Player {} attempted unauthorized origin re-selection in layer {} ({} -> {}); rejected",
                    sp.getName().getString(), layerId, oldOrigin, originId);
                return;
            }

            // Event, data, claims and this layer's powers; the handler syncs once below.
            var outcome = OriginChangeService.change(sp, layerId, originId, OriginChangeService.Mode.NORMAL, false);
            if (outcome.origin() == null) {
                if (data.hasScopedAdminReselect()) reopenAfterRefusal(sp, data);
                return;
            }
            data.consumeScopedAdminReselect(layerId);
            final Identifier chosenOrigin = outcome.origin();
            // CHOSEN runs the origin's entity_action_chosen callbacks
            // (action_on_callback). During the initial multi-layer walkthrough
            // this is DEFERRED until every layer is picked (fired in the
            // firstTimeAllFilled block below) — a CHOSEN action that relocates
            // the player across dimensions (e.g. a "tp into a pocket dimension"
            // setup) would otherwise tear down the client selection screen via
            // the vanilla respawn screen-swap before the remaining layers (class,
            // etc.) were ever shown, stranding the player with an incomplete
            // pick. This mirrors the spawn_location teleport gate below. Re-picks
            // after completion (admin /neoorigins gui, Orb of Origin — hadAllOrigins
            // already true) still fire immediately.
            if (data.isHadAllOrigins()) {
                com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
                    sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.CHOSEN, chosenOrigin);
            }
            // KubeJS: originChosen is UI-specific (first pick via the picker).
            // originChanged is fired from inside applyOriginPowers so admin /set,
            // /reset, and cascade invalidation all cover it.
            if (oldOrigin == null) {
                com.cyberday1.neoorigins.compat.kubejs.KubeJSEventBridge.fireOriginChosen(
                    sp, layerId, chosenOrigin);
            }

            // Cascade invalidation: if the player changed a parent layer,
            // sub-layer choices whose conditions no longer pass must be cleared.
            final Map<Identifier, Identifier> cascadeChoices = data.getOrigins();
            for (var otherLayer : LayerDataManager.INSTANCE.getSortedLayers()) {
                if (otherLayer.order() <= layer.order()) continue;
                if (!data.hasOriginForLayer(otherLayer.id())) continue;
                Identifier chosenInOther = data.getOrigin(otherLayer.id());
                boolean stillValid = otherLayer.origins().stream()
                    .anyMatch(co -> co.origin().equals(chosenInOther)
                        && co.isAvailable(cascadeChoices, check -> check.matches(sp)));
                if (!stillValid) {
                    ActiveOriginService.applyOriginPowers(sp, otherLayer.id(), chosenInOther, null);
                    data.removeOrigin(otherLayer.id());
                }
            }

            // Mark complete once every layer the picker would actually show
            // has a selection. Condition-aware: skip layers where no origin
            // passes the current choices (conditioned sub-layers for a
            // different parent race, etc.). Must match
            // OriginSelectionPresenter.skipEmptyLayers logic.
            boolean allFilled = true;
            for (var l : LayerDataManager.INSTANCE.getSortedLayers()) {
                if (l.hidden() || data.hasOriginForLayer(l.id())) continue;
                var offered = OriginLayerChoices.offered(l, data.getOrigins(), check -> check.matches(sp));
                if (offered.isEmpty()) continue;
                // The parent's callbacks may have already assigned the default form.
                // Otherwise apply a sole auto-choice through normal claims and events.
                if (!data.isHadAllOrigins() && l.order() > layer.order() && OriginLayerChoices.automatic(l, offered)) {
                    OriginChangeService.change(sp, l.id(), offered.getFirst(), OriginChangeService.Mode.NORMAL, false);
                    if (data.hasOriginForLayer(l.id())) continue;
                }
                allFilled = false;
            }
            // First-pick teleport gate: only fire spawn_location teleport on the
            // pick that *first* completes every layer. Re-picks (via /neoorigins gui)
            // and back-button replays must not trigger another teleport — the
            // player asked to change origin, not respawn at the new origin's
            // spawn_location. Capture before setHadAllOrigins flips the flag.
            boolean firstTimeAllFilled = allFilled && !data.isHadAllOrigins();
            if (allFilled) {
                data.setHadAllOrigins(true);
                // Unscoped grants end with the walk. A scoped grant is instead
                // consumed one layer at a time on a successful choice above.
                if (!data.hasScopedAdminReselect()) data.setPendingAdminReselect(false);
                // Fire any StartingEquipmentPower grants that were deferred during
                // the picker walk-through. The power's onGranted gates on
                // hadAllOrigins to prevent back-button dupes (issue #22).
                com.cyberday1.neoorigins.power.builtin.StartingEquipmentPower.grantAllPending(sp);
            }

            PlayerSync.syncToPlayer(sp);

            // Teleport to the origin's spawn_location, if any — but only once
            // the player has finished picking on every layer for the first time.
            // Firing after the first layer's selection would yank them out of
            // the picker mid-flow (before they've chosen a class, etc.); firing
            // on re-picks would relocate the player against their wishes.
            if (firstTimeAllFilled) {
                com.cyberday1.neoorigins.service.OriginSpawnService.teleportToPrimaryOriginSpawn(sp);

                // Now that every layer is chosen, fire the deferred CHOSEN events
                // for each picked origin in layer order. The per-pick dispatch in
                // the walk-through is suppressed (gated on isHadAllOrigins above)
                // because an origin's entity_action_chosen may tear down the
                // picker mid-flow — e.g. Seer's callback teleports the player to a
                // pocket dimension, which closes the client screen before the
                // class layer can show (the "class skip" bug). Deferring to here
                // lets the player finish every layer first.
                for (var l : LayerDataManager.INSTANCE.getSortedLayers()) {
                    Identifier chosen = data.getOrigin(l.id());
                    if (chosen != null) {
                        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
                            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.CHOSEN, chosen);
                    }
                }
            }

            // Grant a brief invulnerability grace once the initial pick completes
            // (initial on-join flow only — orb re-picks never qualify).
            if (firstTimeAllFilled && data.getOrbUseCount() == 0) {
                com.cyberday1.neoorigins.service.FirstPickGraceTracker.grant(sp, 100); // 5s @ 20tps
            }
        });
    }

    static void openSelectionScreen(ServerPlayer player, boolean isOrb) {
        openSelectionScreen(player, isOrb, false);
    }

    static void openSelectionScreen(ServerPlayer player, boolean isOrb, boolean forceReselect) {
        openSelectionScreen(player, isOrb, forceReselect, List.of());
    }

    static void openSelectionScreen(ServerPlayer player, boolean isOrb, boolean forceReselect,
                                    List<Identifier> scopedLayers) {
        PlayerSync.syncLayerUnlocks(player);
        syncClaimsToPlayer(player);
        PacketDistributor.sendToPlayer(player, new OpenOriginScreenPayload(isOrb, forceReselect,
            scopedLayers == null ? List.of() : scopedLayers));
    }

    static boolean bypassesUniqueLock(ServerPlayer player) {
        return player.isCreative() && player.permissions().hasPermission(
            net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
    }

    static void syncClaimsToPlayer(ServerPlayer player) {
        Map<Identifier, Map<Identifier, String>> locked = new HashMap<>();
        if (!bypassesUniqueLock(player)) {
            var server = player.level().getServer();
            OriginClaimsData claimsData = OriginClaimsData.get(server);
            claimsData.view().forEach((layer, byOrigin) -> {
                if (!AdminConfig.isUniqueLayer(layer)) return;
                byOrigin.forEach((origin, owner) -> {
                    if (owner.equals(player.getUUID())) return;
                    locked.computeIfAbsent(layer, k -> new HashMap<>())
                          .put(origin, ownerName(server, owner));
                });
            });
        }
        PacketDistributor.sendToPlayer(player, new SyncOriginClaimsPayload(locked));
    }

    static void syncClaimsToAll(net.minecraft.server.MinecraftServer server) {
        if (server == null || AdminConfig.UNIQUE_ORIGIN_LAYERS.get().isEmpty()) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) syncClaimsToPlayer(p);
    }

    /**
     * The client advanced past a pick the server then refused, and believes it holds
     * the origin. Correct its state and reopen the walk it was in, so the player is
     * not left with an empty layer and no picker.
     */
    private static void reopenAfterRefusal(ServerPlayer sp, PlayerOriginData data) {
        PlayerSync.syncToPlayer(sp);
        if (data.isPendingOrbCommit()) {
            openSelectionScreen(sp, true, true,
                List.of(com.cyberday1.neoorigins.content.OrbOfOriginItem.ORIGIN_LAYER));
        } else if (data.hasScopedAdminReselect()) {
            var remaining = LayerDataManager.INSTANCE.getSortedLayers().stream().map(OriginLayer::id)
                .filter(data::isPendingAdminReselect).toList();
            openSelectionScreen(sp, false, true, remaining);
        } else {
            // A deferred layer picker keeps its free cancel; its layers are already cleared.
            openSelectionScreen(sp, data.isPendingLayerPickerCommit(), false);
        }
    }

    static String ownerName(net.minecraft.server.MinecraftServer server, UUID id) {
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getGameProfile().name();
        var services = server.services();
        var cache = services != null ? services.nameToIdCache() : null;
        return cache != null
            ? cache.get(id).map(net.minecraft.server.players.NameAndId::name).orElse(id.toString())
            : id.toString();
    }

    /**
     * Perform the deferred orb-of-origin commit: revoke the ORIGIN layer's powers,
     * clear only that layer, deduct XP, shrink one orb from the player's inventory,
     * and bump the orb-use counter. Called from the first ChooseOrigin after an orb
     * is used — the orb's use() only stages the intent, so closing the picker
     * without picking is a free cancel.
     *
     * <p>Scoped to {@link com.cyberday1.neoorigins.content.OrbOfOriginItem#ORIGIN_LAYER}
     * (issue #113): the Orb of Origin no longer resets the Class (or any other)
     * layer — that is the Orb of Class's job. Class/global powers stay granted; a
     * class whose conditions depend on the origin is cleaned up by the cascade
     * invalidation in {@link #handleChooseOrigin}. The equipment-grant ledger is
     * intentionally NOT cleared: wiping it would let {@code grantAllPending} re-issue
     * the untouched class's starting equipment (a dupe), while the new origin's
     * grant carries a fresh grantId and is issued normally.
     */
    private static void commitOrbUse(ServerPlayer sp, PlayerOriginData data) {
        int cost = com.cyberday1.neoorigins.content.OrbOfOriginItem.computeCost(data.getOrbUseCount());

        Identifier originLayer = com.cyberday1.neoorigins.content.OrbOfOriginItem.ORIGIN_LAYER;
        Identifier prevOrigin = data.getOrigin(originLayer);
        if (prevOrigin != null) {
            ActiveOriginService.applyOriginPowers(sp, originLayer, prevOrigin, null);
        }
        data.removeOrigin(originLayer);
        data.setHadAllOrigins(false);

        if (!sp.isCreative() && cost > 0) {
            sp.giveExperienceLevels(-cost);
        }
        if (!sp.isCreative()) {
            shrinkOrbFromInventory(sp);
        }
        data.incrementOrbUseCount();
        data.resetEvolution();
        data.setPendingOrbCommit(false);
    }

    private static void shrinkOrbFromInventory(ServerPlayer sp) {
        var inv = sp.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            var s = inv.getItem(i);
            if (!s.isEmpty()
                && s.getItem() instanceof com.cyberday1.neoorigins.content.OrbOfOriginItem) {
                s.shrink(1);
                return;
            }
        }
    }

    static void beginLayerPicker(ServerPlayer sp, List<Identifier> layers,
                                 boolean deferred, int cost,
                                 net.minecraft.world.item.Item consumeItem, String message) {
        PlayerOriginData data = sp.getData(OriginAttachments.originData());

        // Resolve/validate: keep only known, non-hidden layers (preserving order).
        List<Identifier> valid = new ArrayList<>();
        for (Identifier id : layers) {
            var layer = LayerDataManager.INSTANCE.getLayer(id);
            if (layer == null) {
                NeoOrigins.LOGGER.warn("[LayerPicker] unknown layer '{}' — skipped", id);
                continue;
            }
            if (layer.hidden()) {
                NeoOrigins.LOGGER.warn("[LayerPicker] layer '{}' is hidden — skipped", id);
                continue;
            }
            valid.add(id);
        }
        if (valid.isEmpty()) return;
        data.setPendingAdminReselect(false);

        // Clear each scoped layer (revoking its powers) and remember the prior
        // origin of layers that HAD one, so a cancelled pick can roll them back.
        Map<Identifier, Identifier> prevMap = new HashMap<>();
        for (Identifier layer : valid) {
            Identifier prev = data.getOrigin(layer);
            if (prev != null) {
                ActiveOriginService.applyOriginPowers(sp, layer, prev, null);
                prevMap.put(layer, prev);
            }
            data.removeOrigin(layer);
        }
        // Selection is no longer complete until the scoped layers are re-picked.
        data.setHadAllOrigins(false);

        if (deferred) {
            data.setPendingLayerPickerCommit(true);
            data.setPendingLayerPickerPrev(prevMap);
            data.setPendingLayerPickerCost(cost);
            data.setPendingLayerPickerConsumeItem(consumeItem);
        } else if (!sp.isCreative() && cost > 0) {
            // Immediate: charge now; no pending state (close = leave layers empty).
            sp.giveExperienceLevels(-cost);
        }

        PlayerSync.syncToPlayer(sp);
        // isOrb=deferred so the deferred variant gets ESC=free-cancel routed through
        // CancelOrbPayload; the immediate variant is a plain scoped picker.
        // forceReselect=false — the scoped allowlist drives the walk regardless.
        openSelectionScreen(sp, deferred, false, valid);

        // Optional author-supplied prompt, shown once the picker is open. Translatable
        // so a plain string renders as-is while a translation key resolves.
        if (message != null && !message.isBlank()) {
            sp.sendSystemMessage(net.minecraft.network.chat.Component.translatable(message));
        }
    }

    /**
     * Commit a deferred scoped layer-picker on the first successful pick: charge the
     * stored XP cost and, when the Orb of Class opened it, consume one orb. Clears
     * all pending layer-picker state so this fires exactly once.
     */
    private static void commitLayerPicker(ServerPlayer sp, PlayerOriginData data) {
        int cost = data.getPendingLayerPickerCost();
        if (!sp.isCreative() && cost > 0) {
            sp.giveExperienceLevels(-cost);
        }
        net.minecraft.world.item.Item consumeItem = data.getPendingLayerPickerConsumeItem();
        if (consumeItem != null && consumeItem != net.minecraft.world.item.Items.AIR && !sp.isCreative()) {
            shrinkItemFromInventory(sp, consumeItem);
        }
        data.setPendingLayerPickerCommit(false);
        data.setPendingLayerPickerPrev(new HashMap<>());
        data.setPendingLayerPickerCost(0);
        data.setPendingLayerPickerConsumeItem(null);
    }

    /** Remove one of {@code item} from the player's inventory (first match). */
    private static void shrinkItemFromInventory(ServerPlayer sp, net.minecraft.world.item.Item item) {
        var inv = sp.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            var s = inv.getItem(i);
            if (!s.isEmpty() && s.getItem() == item) {
                s.shrink(1);
                return;
            }
        }
    }
}
