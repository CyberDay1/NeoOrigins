package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.network.payload.ApplyCustomPackPayload;
import com.cyberday1.neoorigins.network.payload.ApplyMobPackPayload;
import com.cyberday1.neoorigins.network.payload.CreatorResultPayload;
import com.cyberday1.neoorigins.network.payload.OpenEditorScreenPayload;
import com.cyberday1.neoorigins.network.payload.OpenMobCreatorScreenPayload;
import com.cyberday1.neoorigins.network.payload.OriginTemplatesPayload;
import com.cyberday1.neoorigins.network.payload.RequestMobOriginEggPayload;
import com.cyberday1.neoorigins.network.payload.RequestOpenCreatorPayload;
import com.cyberday1.neoorigins.network.payload.RequestOpenMobCreatorPayload;
import com.cyberday1.neoorigins.network.payload.SaveCustomOriginPayload;
import com.cyberday1.neoorigins.network.payload.SaveMobOriginPayload;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Player and mob editors share permission checks, write limits and one reload in flight. */
final class CreatorPayloadHandlers {
    private CreatorPayloadHandlers() {}

    /** Key: "uuid:action" → last epoch-ms a creator Save/Apply was accepted.
     *  Throttles the expensive creator write/reload payloads (a malicious or
     *  modified client can send them in a tight loop; the legitimate UX is a
     *  human clicking a button). Swept on logout in {@link NeoOriginsNetwork#clearDebounce}. */
    private static final Map<String, Long> LAST_CREATOR_ACTION = new ConcurrentHashMap<>();

    private static final long SAVE_COOLDOWN_MS  = 1_500L;

    private static final long APPLY_COOLDOWN_MS = 3_000L;

    /** A datapack reload re-syncs every player and stalls the server thread —
     *  never run two concurrently, regardless of how many Apply packets land. */
    private static final AtomicBoolean RELOAD_IN_FLIGHT =
        new AtomicBoolean(false);

    static void openCreatorFor(ServerPlayer sp) {
        PlayerSync.syncRegistryToPlayer(sp);
        PlayerSync.syncToPlayer(sp);
        // Ship the template bundle BEFORE OpenEditorScreenPayload so the
        // picker's first render has data — payloads inside a single tick are
        // ordered, so the client receives them in this order.
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
            new OriginTemplatesPayload(
                com.cyberday1.neoorigins.service.OriginTemplates.toJson(
                    com.cyberday1.neoorigins.service.OriginTemplates.collect())));
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp, new OpenEditorScreenPayload());
    }

    private static void sendCreatorResult(ServerPlayer sp, boolean ok, String message) {
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
            new CreatorResultPayload(ok, message));
    }

    /** True (and replies with a notice) if {@code sp} performed {@code action}
     *  more recently than {@code cooldownMs} ago — caller should abort. */
    private static boolean creatorRateLimited(ServerPlayer sp, String action, long cooldownMs) {
        String key = sp.getUUID() + ":" + action;
        long now = System.currentTimeMillis();
        Long last = LAST_CREATOR_ACTION.get(key);
        if (last != null && now - last < cooldownMs) {
            sendCreatorResult(sp, false, "Slow down — please wait a moment before you "
                + action + " again.");
            return true;
        }
        LAST_CREATOR_ACTION.put(key, now);
        return false;
    }

    /** Throwable message that is never literally {@code "null"}. */
    private static String msgOf(Throwable t) {
        String m = t.getMessage();
        return m != null ? m : t.getClass().getSimpleName();
    }

    static void handleRequestOpenCreator(
            RequestOpenCreatorPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (!com.cyberday1.neoorigins.service.CreatorAccess.canUse(sp)) {
                // DEBUG, not WARN. Unlike the save/apply denials below — which are
                // only reachable from inside the creator screen, so a denial there
                // means a forged packet — this request is sent straight from a
                // keybind, one packet per press. A player who has the creator key
                // bound to a key they use in normal play was filling the server log
                // with operator-facing warnings just by playing.
                NeoOrigins.LOGGER.debug("Player {} requested the creator without permission",
                    sp.getName().getString());
                sendCreatorResult(sp, false, "You don't have permission to use the origin creator.");
                return;
            }
            openCreatorFor(sp);
        });
    }

    static void handleSaveCustomOrigin(
            SaveCustomOriginPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (!com.cyberday1.neoorigins.service.CreatorAccess.canUse(sp)) {
                NeoOrigins.LOGGER.warn("Player {} tried to save a custom origin without permission",
                    sp.getName().getString());
                sendCreatorResult(sp, false, "You don't have permission to use the origin creator.");
                return;
            }
            if (creatorRateLimited(sp, "save", SAVE_COOLDOWN_MS)) return;
            com.cyberday1.neoorigins.screen.creator.model.OriginDraft draft;
            try {
                draft = com.cyberday1.neoorigins.service.OriginDraftJson.fromJson(payload.draftJson());
            } catch (IllegalArgumentException e) {
                sendCreatorResult(sp, false, "Invalid draft: " + e.getMessage());
                return;
            }
            // validate + write are wrapped so any unexpected failure (e.g. a
            // packaging error surfacing as UncheckedIOException from the schema
            // load inside the validator) still sends a result — otherwise the
            // exception escapes enqueueWork and the player's button looks dead.
            try {
                var validation = com.cyberday1.neoorigins.service.CreatorValidator.validate(
                    sp.level().getServer().registryAccess(), draft);
                if (!validation.ok()) {
                    NeoOrigins.LOGGER.warn("Player {} submitted an invalid custom origin: {}",
                        sp.getName().getString(), validation.message());
                    sendCreatorResult(sp, false, "Invalid: " + validation.message());
                    return;
                }
                var result = com.cyberday1.neoorigins.service.CustomPackWriter.write(sp.level().getServer(), draft);
                sendCreatorResult(sp, result.ok(), result.ok()
                    ? "Saved " + result.paths().size() + " file(s). Press Apply to reload."
                    : "Save failed: " + result.error());
            } catch (RuntimeException e) {
                NeoOrigins.LOGGER.error("[creator] save failed unexpectedly for {}",
                    sp.getName().getString(), e);
                sendCreatorResult(sp, false, "Save failed: " + msgOf(e));
            }
        });
    }

    static void handleApplyCustomPack(
            ApplyCustomPackPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (!com.cyberday1.neoorigins.service.CreatorAccess.canUse(sp)) {
                NeoOrigins.LOGGER.warn("Player {} tried to apply the custom pack without permission",
                    sp.getName().getString());
                sendCreatorResult(sp, false, "You don't have permission to use the origin creator.");
                return;
            }
            if (creatorRateLimited(sp, "apply", APPLY_COOLDOWN_MS)) return;
            if (!RELOAD_IN_FLIGHT.compareAndSet(false, true)) {
                sendCreatorResult(sp, false, "A datapack reload is already in progress — please wait.");
                return;
            }
            java.util.concurrent.CompletableFuture<Void> fut;
            try {
                fut = com.cyberday1.neoorigins.service.CustomPackReloadService.reload(sp.level().getServer());
            } catch (RuntimeException e) {
                RELOAD_IN_FLIGHT.set(false);
                NeoOrigins.LOGGER.error("[creator] reload failed to start", e);
                sendCreatorResult(sp, false, "Reload failed: " + msgOf(e));
                return;
            }
            // Result must go back on the server thread (the future may complete
            // on a reload-worker / common-pool thread).
            fut.whenCompleteAsync((v, err) -> {
                RELOAD_IN_FLIGHT.set(false);
                sendCreatorResult(sp, err == null,
                    err == null ? "Datapack reloaded — custom origins are live."
                                 : "Reload failed: " + msgOf(err));
            }, sp.level().getServer());
        });
    }

    static void openMobCreatorFor(ServerPlayer sp) {
        PlayerSync.syncRegistryToPlayer(sp);
        PlayerSync.syncToPlayer(sp);
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
            new OpenMobCreatorScreenPayload());
    }

    static void handleRequestOpenMobCreator(
            RequestOpenMobCreatorPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (!com.cyberday1.neoorigins.service.CreatorAccess.canUse(sp)) {
                // DEBUG for the same reason as handleRequestOpenCreator above:
                // keybind-triggered, one packet per press, not operator-actionable.
                NeoOrigins.LOGGER.debug("Player {} requested the mob creator without permission",
                    sp.getName().getString());
                sendCreatorResult(sp, false, "You don't have permission to use the mob origin creator.");
                return;
            }
            openMobCreatorFor(sp);
        });
    }

    static void handleSaveMobOrigin(
            SaveMobOriginPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (!com.cyberday1.neoorigins.service.CreatorAccess.canUse(sp)) {
                sendCreatorResult(sp, false, "You don't have permission to use the mob origin creator.");
                return;
            }
            if (creatorRateLimited(sp, "save_mob", SAVE_COOLDOWN_MS)) return;
            com.cyberday1.neoorigins.screen.mobcreator.model.MobOriginDraft draft;
            try {
                draft = com.cyberday1.neoorigins.service.MobOriginDraftJson.fromJson(payload.draftJson());
            } catch (IllegalArgumentException e) {
                sendCreatorResult(sp, false, "Invalid draft: " + e.getMessage());
                return;
            }
            try {
                var validation = com.cyberday1.neoorigins.service.MobCreatorValidator.validate(draft);
                if (!validation.ok()) {
                    NeoOrigins.LOGGER.warn("Player {} submitted an invalid mob origin: {}",
                        sp.getName().getString(), validation.message());
                    sendCreatorResult(sp, false, "Invalid: " + validation.message());
                    return;
                }
                var result = com.cyberday1.neoorigins.service.CustomPackWriter.write(
                    sp.level().getServer(), draft);
                sendCreatorResult(sp, result.ok(), result.ok()
                    ? "Saved " + result.paths().size() + " file(s). Press Apply to reload."
                    : "Save failed: " + result.error());
            } catch (RuntimeException e) {
                NeoOrigins.LOGGER.error("[creator] mob save failed unexpectedly for {}",
                    sp.getName().getString(), e);
                sendCreatorResult(sp, false, "Save failed: " + msgOf(e));
            }
        });
    }

    static void handleApplyMobPack(
            ApplyMobPackPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (!com.cyberday1.neoorigins.service.CreatorAccess.canUse(sp)) {
                sendCreatorResult(sp, false, "You don't have permission to use the mob origin creator.");
                return;
            }
            if (creatorRateLimited(sp, "apply_mob", APPLY_COOLDOWN_MS)) return;
            if (!RELOAD_IN_FLIGHT.compareAndSet(false, true)) {
                sendCreatorResult(sp, false, "A datapack reload is already in progress — please wait.");
                return;
            }
            java.util.concurrent.CompletableFuture<Void> fut;
            try {
                fut = com.cyberday1.neoorigins.service.CustomPackReloadService.reload(sp.level().getServer());
            } catch (RuntimeException e) {
                RELOAD_IN_FLIGHT.set(false);
                NeoOrigins.LOGGER.error("[creator] mob reload failed to start", e);
                sendCreatorResult(sp, false, "Reload failed: " + msgOf(e));
                return;
            }
            fut.whenCompleteAsync((v, err) -> {
                RELOAD_IN_FLIGHT.set(false);
                sendCreatorResult(sp, err == null,
                    err == null ? "Datapack reloaded — custom mob origins are live."
                                 : "Reload failed: " + msgOf(err));
            }, sp.level().getServer());
        });
    }

    static void handleRequestMobOriginEgg(
            RequestMobOriginEggPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (!com.cyberday1.neoorigins.service.CreatorAccess.canUse(sp)) {
                sendCreatorResult(sp, false, "You don't have permission to mint mob-origin spawn eggs.");
                return;
            }
            Identifier originId = Identifier.tryParse(payload.originId());
            if (originId == null) {
                sendCreatorResult(sp, false, "Bad origin id."); return;
            }
            Identifier override = payload.entityTypeOverride().isBlank() ? null
                : Identifier.tryParse(payload.entityTypeOverride());
            int count = Math.max(1, Math.min(64, payload.count()));
            var result = com.cyberday1.neoorigins.service.MobOriginSpawnEggService
                .buildEgg(originId, override, count);
            if (!result.ok()) {
                sendCreatorResult(sp, false, result.error());
                return;
            }
            if (!sp.getInventory().add(result.stack())) sp.drop(result.stack(), false, net.minecraft.util.Prediction.SERVER_ONLY);
            sendCreatorResult(sp, true, "Gave " + count + " × " + originId + " spawn egg.");
        });
    }

    static void clearDebounce(UUID playerUuid) {
        String prefix = playerUuid + ":";
        LAST_CREATOR_ACTION.keySet().removeIf(key -> key.startsWith(prefix));
    }
}
