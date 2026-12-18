package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.network.payload.ActivateClassPowerPayload;
import com.cyberday1.neoorigins.network.payload.ActivatePowerByKeyPayload;
import com.cyberday1.neoorigins.network.payload.ActivatePowerPayload;
import com.cyberday1.neoorigins.network.payload.AirJumpPayload;
import com.cyberday1.neoorigins.network.payload.EditorTogglePowerPayload;
import com.cyberday1.neoorigins.network.payload.SyncKeybindRegistryPayload;
import com.cyberday1.neoorigins.network.payload.ToggleNightVisionPayload;
import com.cyberday1.neoorigins.network.payload.VanillaKeyStatePayload;
import com.cyberday1.neoorigins.power.builtin.FlightPower;
import com.cyberday1.neoorigins.power.builtin.base.AbstractTogglePower;
import com.cyberday1.neoorigins.power.keybind.PowerKeybindRegistry;
import com.cyberday1.neoorigins.service.ActiveOriginService;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Server-side controls for abilities, named keys and the night vision switch. */
final class PowerInputHandlers {
    private PowerInputHandlers() {}

    /** Minimum ticks between two activations of the same slot from the same player (anti-spam). */
    private static final int SLOT_DEBOUNCE_TICKS = 5;

    /** Key: "uuid:slot" → server game-time tick that slot was last activated.
     *  Uses level game-time (monotonic, shared, never resets) — NOT
     *  {@code ServerPlayer.tickCount}, which resets to 0 on relog/respawn and
     *  would otherwise make {@code now - last} negative and silently swallow
     *  every activation for the rest of the session. */
    private static final Map<String, Long> LAST_ACTIVATE_TICK = new ConcurrentHashMap<>();

    /**
     * Flip the player's night-vision master switch. The client sends a bare
     * "flip it" request; every decision is made here so the server stays
     * authoritative.
     *
     * <p>The admin kill-switch wins outright: on a server with
     * {@code disable_night_vision} set, the key reports that night vision is off
     * and leaves the flag alone rather than pretending to enable something
     * {@link com.cyberday1.neoorigins.power.builtin.PersistentEffectPower} will
     * refuse to apply.
     *
     * <p>Ownership is checked next, and for the same reason. The flag is read by
     * {@code minecraft:night_vision} effect specs and by the client's
     * {@code enhanced_vision} boost, so on a kit with neither the key used to flip
     * a value nothing would ever read while reporting "Night vision on" in green.
     * Say so instead, and leave the flag where it was.
     *
     * <p>Turning OFF actively strips the effect: persistent effects are applied
     * with INFINITE_DURATION, so waiting for it to expire would wait forever.
     * Turning ON needs no counterpart — the power's next tick reapplies it.
     */
    static void handleToggleNightVision(
            ToggleNightVisionPayload payload,
            IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (com.cyberday1.neoorigins.config.ContentTogglesConfig.isNightVisionDisabled()) {
                sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("neoorigins.night_vision.disabled_by_server")
                    .withStyle(net.minecraft.ChatFormatting.RED), true);
                PlayerSync.sendNightVisionState(sp);
                return;
            }
            if (!com.cyberday1.neoorigins.power.builtin.PersistentEffectPower.grantsNightVision(
                    com.cyberday1.neoorigins.service.ActiveOriginService.allPowers(sp),
                    !com.cyberday1.neoorigins.config.ContentTogglesConfig.isEnhancedVisionDisabled())) {
                sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("neoorigins.night_vision.no_power")
                    .withStyle(net.minecraft.ChatFormatting.GRAY), true);
                PlayerSync.sendNightVisionState(sp);
                return;
            }
            PlayerOriginData data = sp.getData(OriginAttachments.originData());
            boolean nowEnabled = !data.isNightVisionEnabled();
            data.setNightVisionEnabled(nowEnabled);
            if (!nowEnabled) {
                com.cyberday1.neoorigins.power.builtin.PersistentEffectPower.clearOwnedNightVision(sp);
            }
            sp.displayClientMessage(net.minecraft.network.chat.Component.translatable(nowEnabled
                    ? "neoorigins.night_vision.on"
                    : "neoorigins.night_vision.off")
                .withStyle(nowEnabled ? net.minecraft.ChatFormatting.GREEN
                                      : net.minecraft.ChatFormatting.GRAY), true);
            PlayerSync.sendNightVisionState(sp);
        });
    }

    static void handleActivatePower(ActivatePowerPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;

            int slot = payload.slot();
            if (slot < 0 || slot >= 6) return;

            // Per-slot debounce — prevents key-spam without blocking adjacent
            // slots. Keyed on monotonic level game-time so it survives relog.
            long now = sp.level().getGameTime();
            String debounceKey = sp.getUUID() + ":" + slot;
            Long lastTick = LAST_ACTIVATE_TICK.get(debounceKey);
            if (lastTick != null && (now - lastTick) < SLOT_DEBOUNCE_TICKS) return;
            LAST_ACTIVATE_TICK.put(debounceKey, now);

            List<PowerHolder<?>> actives = ActiveOriginService.activePowers(sp);
            if (slot >= actives.size()) return;

            PowerHolder<?> holder = actives.get(slot);
            holder.onActivatedByKeypress(sp);
            AbilitySync.syncCooldownIfStarted(sp, holder, slot);
            if (PowerSnapshot.isToggleLike(holder)) {
                PowerSync.syncActivePowersToPlayer(sp);
            }
        });
    }

    static void handleActivateClassPower(ActivateClassPowerPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;

            PowerHolder<?> holder = AbilitySync.classPowerForKeypress(sp);
            if (holder == null) return;

            holder.onActivatedByKeypress(sp);
            AbilitySync.syncCooldownIfStarted(sp, holder, -1);
            if (PowerSnapshot.isToggleLike(holder)) {
                PowerSync.syncActivePowersToPlayer(sp);
            }
        });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void handleEditorTogglePower(EditorTogglePowerPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            ResourceLocation powerId = payload.powerId();

            // The player must actually have this power granted (via their current origins).
            PlayerOriginData data = sp.getData(OriginAttachments.originData());
            boolean granted = false;
            for (var entry : data.getOrigins().entrySet()) {
                Origin origin = OriginDataManager.INSTANCE.getOrigin(entry.getValue());
                if (origin != null && origin.powers().contains(powerId)) { granted = true; break; }
            }
            if (!granted) {
                NeoOrigins.LOGGER.warn("Player {} tried to editor-toggle power {} they don't have",
                    sp.getName().getString(), powerId);
                return;
            }

            PowerHolder<?> holder = PowerDataManager.INSTANCE.getPower(powerId);
            if (holder == null) return;
            if (!(holder.type() instanceof AbstractTogglePower<?>)) return;

            // A GUI click rather than a key press, but it is just as deliberate
            // and cannot repeat, so a suppression refusal is worth announcing.
            holder.onActivatedByKeypress(sp);
            PowerSync.syncActivePowersToPlayer(sp);
        });
    }

    static void handleAirJump(AirJumpPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (sp.onGround() || sp.isInWater() || sp.isPassenger() || sp.isSpectator()) return;
            if (sp.isFallFlying()) return;
            // Record the airborne jump press for compat key.jump-bound active_self
            // powers (e.g. double-jump). Done before the FlightPower gate so it
            // works for players who only have a key.jump compat power, not flight.
            com.cyberday1.neoorigins.compat.CompatPlayerState.recordJumpKey(sp);
            if (!FlightPower.isActive(sp)) return;
            sp.startFallFlying();
        });
    }

    static void handleVanillaKeyState(
            VanillaKeyStatePayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            com.cyberday1.neoorigins.compat.CompatPlayerState.setVanillaKeyState(
                sp, payload.useDown(), payload.attackDown());
        });
    }

    /** Per-(uuid:key) edge tracker — debounces continuous payload bursts so
     *  edge-detection powers don't fire every tick when the client also sends
     *  "still held" samples. Cleared on logout via {@link NeoOriginsNetwork#clearDebounce}. */
    private static final Map<String, Long> LAST_KEY_PRESS_TICK = new ConcurrentHashMap<>();

    /** Minimum game-ticks between two non-continuous fires of the same translation key. */
    private static final int KEY_PRESS_DEBOUNCE_TICKS = 5;

    static void handleActivatePowerByKey(ActivatePowerByKeyPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            String key = payload.translationKey();
            if (key == null || key.isEmpty()) return;
            if (!PowerKeybindRegistry.isDeclared(key)) {
                // A client that's out of sync (e.g. just before SyncKeybindRegistryPayload
                // lands after a /reload) can send a key we've already cleared. Drop silently.
                return;
            }

            // Continuous samples skip the debounce — they're supposed to arrive
            // every tick. Non-continuous (edge) presses use the debounce to
            // collapse double-clicks from key-bounce / packet duplication.
            if (!payload.held() || !PowerKeybindRegistry.isContinuous(key)) {
                long now = sp.level().getGameTime();
                String dKey = sp.getUUID() + ":" + key;
                Long last = LAST_KEY_PRESS_TICK.get(dKey);
                if (last != null && (now - last) < KEY_PRESS_DEBOUNCE_TICKS) return;
                LAST_KEY_PRESS_TICK.put(dKey, now);
            }

            PowerKeybindRegistry.dispatch(sp, key, payload.held());
        });
    }

    static void clearDebounce(UUID playerUuid) {
        String prefix = playerUuid + ":";
        LAST_ACTIVATE_TICK.keySet().removeIf(key -> key.startsWith(prefix));
        LAST_KEY_PRESS_TICK.keySet().removeIf(key -> key.startsWith(prefix));
    }
}
