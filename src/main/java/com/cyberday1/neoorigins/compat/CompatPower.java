package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.api.power.PowerConfiguration;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.api.power.PowerType;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * A single compiled power type used by Route B.
 * Each power is represented as a Config holding Consumer<ServerPlayer> lambdas
 * built at load time from the Origins JSON by OriginsCompatPowerLoader.
 *
 * The codec is never used for parsing — Route B powers are injected directly
 * into PowerDataManager via injectExternalPowers().
 */
public class CompatPower extends PowerType<CompatPower.Config> {

    public static final CompatPower INSTANCE = new CompatPower();

    /**
     * A legacy action with no tags has no work for movement queries or the sync
     * gate. Only the loader's own instance is known to behave this way. Addons
     * can override capabilities, supply a mutable set or observe a holder gate.
     */
    public static boolean canSkipCapabilityCheck(PowerHolder<?> holder) {
        return holder.type() == INSTANCE && holder.condition() == null
            && holder.config() instanceof Config config && config.capabilities() == null;
    }

    /** A restricted login may rebuild subscriptions, but must never run a grant reward. */
    public record EventRegistration(Consumer<ServerPlayer> gained,
                                    Consumer<ServerPlayer> register) implements Consumer<ServerPlayer> {
        @Override public void accept(ServerPlayer player) {
            if (gained != null) gained.accept(player);
            register.accept(player);
        }
    }

    public record Config(
        Consumer<ServerPlayer> onGranted,
        // Only the powers that store per-player state need this; see onLogin below.
        Consumer<ServerPlayer> onLogin,
        Consumer<ServerPlayer> onRevoked,
        Consumer<ServerPlayer> onTick,
        Consumer<ServerPlayer> onActivated,
        Consumer<ServerPlayer> onRespawn,
        Consumer<ServerPlayer> onHit,
        Consumer<ServerPlayer> onKill,
        Consumer<LivingIncomingDamageEvent> onIncomingDamage,
        BiConsumer<ServerPlayer, LivingEntity> onDealDamage,
        int cooldownTicks,
        // When true the power is activatable (has onActivated) but declines a
        // hotkey/skill slot — reachable only via the activate_power action.
        boolean hotkeyless,
        // Capability tags this power publishes to the client-predicted mixin
        // layer (see PowerType.capabilities), gated per-tick by
        // capabilityCondition when one is present. Null/empty = none.
        Set<String> capabilities,
        Predicate<ServerPlayer> capabilityCondition,
        BiConsumer<ServerPlayer, LivingIncomingDamageEvent> onOutgoingDamage
    ) implements PowerConfiguration {

        public Config(Consumer<ServerPlayer> onGranted, Consumer<ServerPlayer> onLogin,
                      Consumer<ServerPlayer> onRevoked, Consumer<ServerPlayer> onTick,
                      Consumer<ServerPlayer> onActivated, Consumer<ServerPlayer> onRespawn,
                      Consumer<ServerPlayer> onHit, Consumer<ServerPlayer> onKill,
                      Consumer<LivingIncomingDamageEvent> onIncomingDamage,
                      BiConsumer<ServerPlayer, LivingEntity> onDealDamage, int cooldownTicks,
                      boolean hotkeyless, Set<String> capabilities, Predicate<ServerPlayer> capabilityCondition) {
            this(onGranted, onLogin, onRevoked, onTick, onActivated, onRespawn, onHit, onKill,
                onIncomingDamage, onDealDamage, cooldownTicks, hotkeyless, capabilities, capabilityCondition, null);
        }

        public static Builder builder() { return new Builder(); }

        public static final class Builder {
            private Consumer<ServerPlayer> onGranted, onLogin, onRevoked, onTick, onActivated, onRespawn, onHit, onKill;
            private Consumer<ServerPlayer> registration;
            private Consumer<LivingIncomingDamageEvent> onIncomingDamage;
            private BiConsumer<ServerPlayer, LivingIncomingDamageEvent> onOutgoingDamage;
            private BiConsumer<ServerPlayer, LivingEntity> onDealDamage;
            private int cooldownTicks;
            private boolean hotkeyless;
            private Set<String> capabilities;
            private Predicate<ServerPlayer> capabilityCondition;

            public Builder registerEvents(Consumer<ServerPlayer> c) { registration = c; return this; }
            public Builder onGranted(Consumer<ServerPlayer> c)   { onGranted   = c; return this; }
            public Builder onLogin(Consumer<ServerPlayer> c)     { onLogin     = c; return this; }
            public Builder onRevoked(Consumer<ServerPlayer> c)   { onRevoked   = c; return this; }
            public Builder onTick(Consumer<ServerPlayer> c)      { onTick      = c; return this; }
            public Builder onActivated(Consumer<ServerPlayer> c) { onActivated = c; return this; }
            public Builder onRespawn(Consumer<ServerPlayer> c)   { onRespawn   = c; return this; }
            public Builder onHit(Consumer<ServerPlayer> c)       { onHit       = c; return this; }
            public Builder onKill(Consumer<ServerPlayer> c)      { onKill      = c; return this; }
            public Builder onIncomingDamage(Consumer<LivingIncomingDamageEvent> c) {
                onIncomingDamage = c; return this;
            }
            /** Fires when the holder DEALS damage to a living entity (actor=holder, target=victim). */
            public Builder onOutgoingDamage(BiConsumer<ServerPlayer, LivingIncomingDamageEvent> c) {
                onOutgoingDamage = c; return this;
            }

            public Builder onDealDamage(BiConsumer<ServerPlayer, LivingEntity> c) {
                onDealDamage = c; return this;
            }
            public Builder cooldownTicks(int ticks) { cooldownTicks = ticks; return this; }
            /** Mark this active power as having no hotkey — fired only via activate_power. */
            public Builder hotkeyless(boolean v) { hotkeyless = v; return this; }
            /**
             * Publish a capability tag to the client-predicted mixin layer,
             * optionally gated per-tick by a condition. A null condition means
             * the capability is always active while the power is held.
             */
            public Builder capability(String tag, Predicate<ServerPlayer> condition) {
                return capabilities(Set.of(tag), condition);
            }
            public Builder capabilities(Set<String> tags, Predicate<ServerPlayer> condition) {
                capabilities = Set.copyOf(tags);
                capabilityCondition = condition;
                return this;
            }

            public Config build() {
                Consumer<ServerPlayer> grant = registration == null ? onGranted : new EventRegistration(onGranted, registration);
                return new Config(grant, onLogin, onRevoked, onTick, onActivated, onRespawn,
                    onHit, onKill, onIncomingDamage, onDealDamage, cooldownTicks, hotkeyless,
                    capabilities, capabilityCondition, onOutgoingDamage);
            }
        }
    }

    @Override
    public Codec<Config> codec() {
        // Never called for Route B powers — they are injected directly, not codec-decoded.
        return MapCodec.unit(() -> new Config(null, null, null, null, null, null, null, null, null, null, 0, false, null, null)).codec();
    }

    /** Active only when this specific config has an onActivated consumer. */
    @Override
    public boolean isActivePower(Config config) {
        return config.onActivated() != null;
    }

    /**
     * Hotkey-less active powers ({@code "disable_hotkey": true}) stay active
     * (so {@code activate_power} can reach them) but decline a skill slot, so no
     * key press triggers them.
     */
    @Override
    public boolean occupiesHotkeySlot(Config config) {
        return config.onActivated() != null && !config.hotkeyless();
    }

    @Override
    public void onGranted(ServerPlayer player, Config config) {
        if (config.onGranted() != null) config.onGranted().accept(player);
    }

    /**
     * A login is not a fresh grant. {@link PowerType#onLogin} defaults to re-running
     * onGranted, which is right for a power that only (re)applies an effect and wrong
     * for one that seeds stored state: {@code origins:resource} sets the bar to its
     * {@code start_value} there, so a returning player's resource was wiped on every
     * relog. The powers that keep a value supply their own onLogin; everything else
     * keeps the re-grant default.
     */
    @Override
    public void onLogin(ServerPlayer player, Config config) {
        if (config.onLogin() != null) config.onLogin().accept(player);
        else onGranted(player, config);
    }

    @Override
    public void onRevoked(ServerPlayer player, Config config) {
        if (config.onRevoked() != null) config.onRevoked().accept(player);
    }

    @Override
    public void onTick(ServerPlayer player, Config config) {
        if (config.onTick() != null) config.onTick().accept(player);
    }

    @Override
    public void onActivated(ServerPlayer player, Config config) {
        if (config.onActivated() != null) {
            config.onActivated().accept(player);
            // Compat consumers gate internally (cooldown/resource checks live
            // inside the lambda) and expose no success signal, so this fires
            // per dispatched attempt — best available fidelity for Route B.
            com.cyberday1.neoorigins.service.EventPowerIndex.dispatchPowerActivated(
                player, com.cyberday1.neoorigins.api.power.PowerHolder.currentDispatchId());
        }
    }

    @Override
    public void onRespawn(ServerPlayer player, Config config) {
        if (config.onRespawn() != null) {
            config.onRespawn().accept(player);
        } else {
            // Fall back to onGranted so effects (attribute modifiers, state init, etc.)
            // are re-applied after death — matches base PowerType.onRespawn behaviour.
            onGranted(player, config);
        }
    }

    @Override
    public void onHit(ServerPlayer player, Config config, float amount) {
        if (config.onHit() != null) config.onHit().accept(player);
    }

    @Override
    public void onKill(ServerPlayer player, Config config, LivingEntity killed) {
        if (config.onKill() != null) config.onKill().accept(player);
    }

    /** Static capability set this config publishes (before per-tick gating). */
    @Override
    public Set<String> capabilities(Config config) {
        return config.capabilities() == null ? Set.of() : config.capabilities();
    }

    /**
     * Per-tick capability set: publishes the static set only when the optional
     * {@code capabilityCondition} passes for this player.
     */
    @Override
    public Set<String> capabilities(ServerPlayer player, Config config) {
        Set<String> caps = capabilities(config);
        if (caps.isEmpty()) return caps;
        if (config.capabilityCondition() != null && !config.capabilityCondition().test(player)) return Set.of();
        return caps;
    }
}
