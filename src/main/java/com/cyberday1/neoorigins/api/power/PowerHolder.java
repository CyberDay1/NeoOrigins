package com.cyberday1.neoorigins.api.power;

import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.cyberday1.neoorigins.effect.PowerSuppression;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

import java.util.Set;

/**
 * A resolved power instance: the type paired with its decoded configuration.
 * Used internally to avoid repeated deserialization.
 */
public final class PowerHolder<C extends PowerConfiguration> {
    private final ResourceLocation id;
    private final PowerType<C> type;
    private final C config;
    private final Component name;
    private final Component description;
    private final boolean hidden;
    private final EntityCondition condition;
    private final ConditionMode conditionMode;

    /** Condition mode for the top-level power condition gate. */
    public enum ConditionMode {
        /** Power is blocked when the condition is true (default). */
        DENY,
        /** Power only operates when the condition is true. */
        ALLOW
    }

    public PowerHolder(ResourceLocation id, PowerType<C> type, C config, Component name, Component description) {
        this(id, type, config, name, description, false, null, ConditionMode.DENY);
    }

    public PowerHolder(ResourceLocation id, PowerType<C> type, C config, Component name, Component description, boolean hidden) {
        this(id, type, config, name, description, hidden, null, ConditionMode.DENY);
    }

    public PowerHolder(ResourceLocation id, PowerType<C> type, C config, Component name, Component description,
                        boolean hidden, EntityCondition condition, ConditionMode conditionMode) {
        this.id = id;
        this.type = type;
        this.config = config;
        this.name = name;
        this.description = description;
        this.hidden = hidden;
        this.condition = condition;
        this.conditionMode = conditionMode;
    }

    public ResourceLocation id()      { return id; }
    public PowerType<C> type()        { return type; }
    public C config()                 { return config; }
    public Component name()           { return name; }
    public Component description()    { return description; }
    /** When true, this power is excluded from the origin info panel (purely-internal flags, glue powers under multiple, etc.). */
    public boolean hidden()           { return hidden; }
    /** Returns the top-level entity condition, or null if none. */
    public EntityCondition condition()       { return condition; }
    /** Returns the condition mode (DENY or ALLOW). */
    public ConditionMode conditionMode()     { return conditionMode; }

    /**
     * Returns true if the power's top-level condition allows the power to operate.
     * <ul>
     *   <li>No condition → always satisfied.</li>
     *   <li>DENY mode  → satisfied when condition is <b>false</b> (condition blocks the power when true).</li>
     *   <li>ALLOW mode → satisfied when condition is <b>true</b> (condition enables the power when true).</li>
     * </ul>
     */
    public boolean isConditionSatisfied(ServerPlayer player) {
        if (condition == null) return true;
        boolean result = condition.test(player);
        return conditionMode == ConditionMode.ALLOW ? result : !result;
    }

    /** Returns true if this power occupies a keybind slot (has active behaviour). */
    public boolean isActive()                              { return type.isActivePower(config); }
    public boolean occupiesHotkeySlot()                    { return type.occupiesHotkeySlot(config); }

    // Power dispatch is single-threaded on the server main thread, but ThreadLocal
    // is safer than a static field if anything ever dispatches off-thread (and the
    // overhead is negligible). PowerType subclasses that need to know which power
    // they're being invoked as can read PowerHolder.currentDispatchId().
    private static final ThreadLocal<PowerHolder<?>> CURRENT_DISPATCH = new ThreadLocal<>();

    public static ResourceLocation currentDispatchId() { PowerHolder<?> h = CURRENT_DISPATCH.get(); return h == null ? null : h.id; }

    /** The holder whose callback is running, or null outside one. Lets a type reach its own power_condition. */
    public static PowerHolder<?> currentDispatchHolder() { return CURRENT_DISPATCH.get(); }

    /** Runs {@code body} as this power, so a type method that reads {@link #currentDispatchId()} sees this id. */
    public <T> T asDispatch(java.util.function.Supplier<T> body) {
        PowerHolder<?> prev = CURRENT_DISPATCH.get();
        CURRENT_DISPATCH.set(this);
        try { return body.get(); }
        finally { CURRENT_DISPATCH.set(prev); }
    }

    /**
     * The capability tags this power is publishing for {@code player} right now.
     *
     * <p>Dispatch-wrapped like every other callback, because a player-aware
     * {@code capabilities} override is entitled to ask which power it is being
     * invoked as — a per-instance toggle key is read from exactly there. Callers
     * must go through this rather than {@code type().capabilities(player, config)},
     * which would leave {@link #currentDispatchId()} null and send such a type
     * looking for the wrong key.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Set<String> capabilities(ServerPlayer player) {
        PowerHolder<?> prev = CURRENT_DISPATCH.get();
        CURRENT_DISPATCH.set(this);
        try { return ((PowerType) type).capabilities(player, config); }
        finally { CURRENT_DISPATCH.set(prev); }
    }

    // Lifecycle methods that are NOT condition-gated (power is still owned):
    public void onGranted(ServerPlayer player)          { if (!com.cyberday1.neoorigins.service.PowerReloadReconciler.dispatchLifecycle(player, id, true)) return; PowerHolder<?> prev = CURRENT_DISPATCH.get(); CURRENT_DISPATCH.set(this); ServerPlayer priorHolder = com.cyberday1.neoorigins.service.BlockPlacementGuard.enterHolder(player); try { type.onGranted(player, config); } finally { com.cyberday1.neoorigins.service.BlockPlacementGuard.restoreHolder(priorHolder); CURRENT_DISPATCH.set(prev); } }
    public void onRevoked(ServerPlayer player)          { if (!com.cyberday1.neoorigins.service.PowerReloadReconciler.dispatchLifecycle(player, id, false)) return; PowerHolder<?> prev = CURRENT_DISPATCH.get(); CURRENT_DISPATCH.set(this); ServerPlayer priorHolder = com.cyberday1.neoorigins.service.BlockPlacementGuard.enterHolder(player); try { type.onRevoked(player, config); } finally { com.cyberday1.neoorigins.service.BlockPlacementGuard.restoreHolder(priorHolder); CURRENT_DISPATCH.set(prev); } }
    public void onLogin(ServerPlayer player)            { PowerHolder<?> prev = CURRENT_DISPATCH.get(); CURRENT_DISPATCH.set(this); try { type.onLogin(player, config);   } finally { CURRENT_DISPATCH.set(prev); } }
    public void onRespawn(ServerPlayer player)          { PowerHolder<?> prev = CURRENT_DISPATCH.get(); CURRENT_DISPATCH.set(this); try { type.onRespawn(player, config); } finally { CURRENT_DISPATCH.set(prev); } }

    // Mob-origin application — only meaningful when the type opts in via
    // appliesToMobs(); the caller (MobOriginService) checks that first.
    public boolean appliesToMobs()                      { return type.appliesToMobs(config); }
    public void applyToMob(LivingEntity mob)            { type.applyToMob(mob, config); }
    public void removeFromMob(LivingEntity mob)         { type.removeFromMob(mob, config); }

    // Condition-gated methods — skipped when the top-level condition is not satisfied:
    public void onTick(ServerPlayer player) {
        boolean open = isConditionSatisfied(player);
        PowerHolder<?> prev = CURRENT_DISPATCH.get();
        CURRENT_DISPATCH.set(this);
        try { if (open) type.onTick(player, config); else type.onTickBlocked(player, config); }
        finally { CURRENT_DISPATCH.set(prev); }
    }
    // Every activation path funnels through here — the keybind packet, the
    // activate_power action, and the compat loader's programmatic fire — so the
    // neoorigins:suppression gate sits here rather than in AbstractActivePower.
    // AbstractTogglePower extends PowerType directly and is NOT an
    // AbstractActivePower, so a guard down there would leave every toggle firing
    // normally while the player was supposedly suppressed.
    //
    // The refusal is the same either way; only the feedback differs. This
    // signature is the silent one on purpose: the activate_power action and the
    // every-tick continuous keybind poll both land here, and a new call site
    // added without thought should fail quietly rather than repaint the action
    // bar every tick. Call onActivatedByKeypress for a real, one-shot press.
    public void onActivated(ServerPlayer player)        { activate(player, false); }

    /**
     * Activation from a deliberate, edge-triggered player input — a key press or
     * a power-GUI click. Identical to {@link #onActivated} except that a
     * suppression refusal tells the player why.
     */
    public void onActivatedByKeypress(ServerPlayer player) { activate(player, true); }

    private void activate(ServerPlayer player, boolean announceRefusal) {
        if (!isConditionSatisfied(player)) return;
        if (PowerSuppression.refuseActivation(player, announceRefusal)) return;
        PowerHolder<?> prev = CURRENT_DISPATCH.get();
        CURRENT_DISPATCH.set(this);
        // A grant, revoke, activation, hit or kill can run inside another player's action; the
        // power acting is this player's, so its block changes check this player's rights.
        ServerPlayer priorHolder = com.cyberday1.neoorigins.service.BlockPlacementGuard.enterHolder(player);
        try { type.onActivated(player, config); } finally { com.cyberday1.neoorigins.service.BlockPlacementGuard.restoreHolder(priorHolder); CURRENT_DISPATCH.set(prev); }
    }

    public void onHit(ServerPlayer player, float amount){ if (!isConditionSatisfied(player)) return; PowerHolder<?> prev = CURRENT_DISPATCH.get(); CURRENT_DISPATCH.set(this); ServerPlayer priorHolder = com.cyberday1.neoorigins.service.BlockPlacementGuard.enterHolder(player); try { type.onHit(player, config, amount); } finally { com.cyberday1.neoorigins.service.BlockPlacementGuard.restoreHolder(priorHolder); CURRENT_DISPATCH.set(prev); } }
    public void onKill(ServerPlayer player, LivingEntity killed) { if (!isConditionSatisfied(player)) return; PowerHolder<?> prev = CURRENT_DISPATCH.get(); CURRENT_DISPATCH.set(this); ServerPlayer priorHolder = com.cyberday1.neoorigins.service.BlockPlacementGuard.enterHolder(player); try { type.onKill(player, config, killed); } finally { com.cyberday1.neoorigins.service.BlockPlacementGuard.restoreHolder(priorHolder); CURRENT_DISPATCH.set(prev); } }
}
