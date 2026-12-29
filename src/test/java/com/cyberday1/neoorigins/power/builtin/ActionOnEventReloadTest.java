package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.compat.action.EntityAction;
import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.cyberday1.neoorigins.service.EventPowerIndex.Event;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * #174: /reload decodes every power into a new {@code Config}, and a Config with
 * lambda fields is only equal to itself. Handlers registered before the reload
 * must still be found by the power's id: an origin switch after a reload left
 * the old handler firing, and a respawn stacked a second one.
 *
 * <p>Each "reload" here is a fresh holder for the same id, as the real loader
 * builds one: same JSON or same id, new Config object.
 */
class ActionOnEventReloadTest {

    private static final ActionOnEventPower TYPE = new ActionOnEventPower();

    private static ActionOnEventPower.Config config(String powerId, AtomicInteger fired, float factor) {
        return new ActionOnEventPower.Config(Event.BLOCK_BREAK, EntityCondition.alwaysTrue(),
            p -> fired.incrementAndGet(), base -> base * factor, Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
            0, 0, powerId, "neoorigins:action_on_event");
    }

    private static PowerHolder<ActionOnEventPower.Config> holder(String id, ActionOnEventPower.Config config) {
        return new PowerHolder<>(ResourceLocation.parse(id), TYPE, config, Component.empty(), Component.empty());
    }

    private static int actions(ServerPlayer sp) {
        return EventPowerIndex.handlerCount(sp, Event.BLOCK_BREAK);
    }

    private static float modified(ServerPlayer sp) {
        return EventPowerIndex.dispatchModifier(sp, Event.BLOCK_BREAK, null, 1f);
    }

    @Test
    void reloadedJsonDecodesToAnUnequalConfig() {
        String json = """
            { "event": "block_break", "modifier": { "operation": "multiplication", "value": 2.0 },
              "_power_id": "test:aoe_reload_decode" }
            """;
        var before = TYPE.codec().parse(JsonOps.INSTANCE, JsonParser.parseString(json)).getOrThrow();
        var after = TYPE.codec().parse(JsonOps.INSTANCE, JsonParser.parseString(json)).getOrThrow();
        assertNotEquals(before, after, "the premise: a re-decode is never equal, so Config cannot be the key");

        ServerPlayer sp = PlayerLifecycle.realPlayer();
        holder("test:aoe_reload_decode", before).onGranted(sp);
        assertEquals(2f, modified(sp), 1e-6f);
        holder("test:aoe_reload_decode", after).onRevoked(sp);
        assertEquals(1f, modified(sp), 1e-6f, "the pre-reload modifier outlived its revoke");
    }

    @Test
    void revokeAfterReloadRemovesTheHandler() {
        AtomicInteger fired = new AtomicInteger();
        String id = "test:aoe_reload_revoke";
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        holder(id, config(id, fired, 2f)).onGranted(sp);

        // Origin switch after an unchanged-definition reload: the revoke carries the new Config.
        holder(id, config(id, fired, 2f)).onRevoked(sp);

        assertEquals(0, actions(sp), "the action handler leaked past its revoke");
        assertEquals(1f, modified(sp), 1e-6f, "the modifier handler leaked past its revoke");
        EventPowerIndex.dispatch(sp, Event.BLOCK_BREAK, null);
        assertEquals(0, fired.get());
    }

    @Test
    void respawnAfterReloadKeepsOneHandler() {
        AtomicInteger fired = new AtomicInteger();
        String id = "test:aoe_reload_respawn";
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        holder(id, config(id, fired, 2f)).onGranted(sp);

        var reloaded = holder(id, config(id, fired, 2f));
        reloaded.onRespawn(sp);

        assertEquals(1, actions(sp), "the respawn re-grant stacked a second handler");
        assertEquals(2f, modified(sp), 1e-6f, "the modifier applied twice");
        EventPowerIndex.dispatch(sp, Event.BLOCK_BREAK, null);
        assertEquals(1, fired.get());

        reloaded.onRevoked(sp);
        assertEquals(0, actions(sp));
    }

    @Test
    void changedDefinitionSwapsToTheNewHandler() {
        AtomicInteger oldFired = new AtomicInteger();
        AtomicInteger newFired = new AtomicInteger();
        String id = "test:aoe_reload_changed";
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        var old = holder(id, config(id, oldFired, 2f));
        old.onGranted(sp);

        // PowerReloadReconciler: revoke under the old definition, then grant the new one.
        var changed = holder(id, config(id, newFired, 3f));
        old.onRevoked(sp);
        changed.onGranted(sp);

        assertEquals(1, actions(sp));
        assertEquals(3f, modified(sp), 1e-6f, "the old modifier survived, or the new one is missing");
        EventPowerIndex.dispatch(sp, Event.BLOCK_BREAK, null);
        assertEquals(0, oldFired.get(), "the old definition still fires");
        assertEquals(1, newFired.get());

        changed.onRevoked(sp);
        assertEquals(0, actions(sp));
    }

    @Test
    void anOriginOnlyReloadSwapsRegisteredActionsAndModifiers() {
        var a = new AtomicInteger();
        var b = new AtomicInteger();
        var old = holder("test:old", config("test:old", a, 2f));
        var next = holder("test:next", config("test:next", b, 3f));
        var sp = PlayerLifecycle.realPlayer();
        var defs = new com.cyberday1.neoorigins.data.PowerDataManager.Definitions(
            java.util.Map.of(old.id(), old, next.id(), next),
            java.util.Map.of(old.id(), new com.google.gson.JsonObject(), next.id(), new com.google.gson.JsonObject()),
            java.util.Map.of(), java.util.Map.of(), java.util.Map.of());
        old.onGranted(sp);
        try {
            com.cyberday1.neoorigins.service.PowerReloadReconciler.reconcile(sp, defs, defs,
                java.util.Set.of(old.id()), java.util.Set.of(next.id()));
            assertEquals(1, actions(sp));
            assertEquals(3f, modified(sp), 1e-6f);
            EventPowerIndex.dispatch(sp, Event.BLOCK_BREAK, null);
            assertEquals(0, a.get());
            assertEquals(1, b.get());
        } finally {
            old.onRevoked(sp);
            next.onRevoked(sp);
        }
    }

    @Test
    void subscriptionsFollowTravelRelogAndLiveRestrictionChanges() {
        String id = "test:travel";
        var fired = new AtomicInteger();
        var power = holder(id, config(id, fired, 3f));
        var sp = PlayerLifecycle.realPlayerHolding(id);
        var level = sp.level();
        var manager = PowerDataManager.INSTANCE;
        boolean loaded = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        var previous = AdminConfig.DIMENSION_RESTRICTIONS.get();
        manager.registerCodePower(power);
        try {
            AdminConfig.DIMENSION_RESTRICTIONS.set(java.util.List.of(id + " = minecraft:the_nether"));
            Mockito.when(level.dimension()).thenReturn(Level.OVERWORLD);
            login(sp);
            checkEvents(sp, fired, 1, 3f);
            Mockito.when(level.dimension()).thenReturn(Level.NETHER);
            checkEvents(sp, fired, 1, 1f);
            login(sp);
            checkEvents(sp, fired, 1, 1f);
            Mockito.when(level.dimension()).thenReturn(Level.OVERWORLD);
            checkEvents(sp, fired, 2, 3f);
            AdminConfig.DIMENSION_RESTRICTIONS.set(java.util.List.of(id + " = minecraft:overworld"));
            checkEvents(sp, fired, 2, 1f);
            AdminConfig.DIMENSION_RESTRICTIONS.set(java.util.List.of());
            checkEvents(sp, fired, 3, 3f);
            login(sp);
            checkEvents(sp, fired, 4, 3f);
            power.onRevoked(sp);
            assertEquals(0, actions(sp));
            assertEquals(1f, modified(sp));
        } finally {
            power.onRevoked(sp);
            EventPowerIndex.clearAll(sp.getUUID());
            ActiveOriginService.invalidate(sp.getUUID());
            manager.unregisterCodePower(power.id());
            AdminConfig.DIMENSION_RESTRICTIONS.set(previous);
            if (loaded) InMemoryConfig.unload(AdminConfig.SPEC);
        }
    }

    private static void login(ServerPlayer sp) {
        EventPowerIndex.clearAll(sp.getUUID());
        ActiveOriginService.forEach(sp, power -> power.onLogin(sp));
        EventPowerIndex.restoreRestrictedHandlers(sp);
    }

    private static void checkEvents(ServerPlayer sp, AtomicInteger fired, int count, float factor) {
        assertEquals(1, actions(sp));
        EventPowerIndex.dispatch(sp, Event.BLOCK_BREAK, null);
        assertEquals(count, fired.get());
        assertEquals(factor, modified(sp), 1e-6f);
    }

    @Test
    void restoringALegacyChoiceListenerDoesNotIssueAGrantReward() {
        var id = ResourceLocation.parse("test:legacy_travel");
        var grants = new AtomicInteger();
        var chosen = new AtomicInteger();
        var cfg = com.cyberday1.neoorigins.compat.CompatPower.Config.builder()
            .onGranted(p -> grants.incrementAndGet())
            .registerEvents(p -> EventPowerIndex.setChoiceHandler(p, id, (actor, ctx) -> chosen.incrementAndGet()))
            .onRevoked(p -> EventPowerIndex.setChoiceHandler(p, id, null)).build();
        var power = new PowerHolder<>(id, com.cyberday1.neoorigins.compat.CompatPower.INSTANCE, cfg,
            Component.empty(), Component.empty());
        var sp = PlayerLifecycle.realPlayerHolding(id.toString());
        boolean loaded = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        var previous = AdminConfig.DIMENSION_RESTRICTIONS.get();
        PowerDataManager.INSTANCE.registerCodePower(power);
        try {
            AdminConfig.DIMENSION_RESTRICTIONS.set(java.util.List.of(id + " = minecraft:the_nether"));
            Mockito.when(sp.level().dimension()).thenReturn(Level.NETHER);
            login(sp);
            EventPowerIndex.restoreRestrictedHandlers(sp);
            EventPowerIndex.dispatch(sp, Event.CHOSEN);
            assertEquals(0, chosen.get());
            assertEquals(0, grants.get());
            Mockito.when(sp.level().dimension()).thenReturn(Level.OVERWORLD);
            EventPowerIndex.dispatch(sp, Event.CHOSEN);
            assertEquals(1, chosen.get());
            power.onRevoked(sp);
            assertEquals(0, EventPowerIndex.handlerCount(sp, Event.CHOSEN));
        } finally {
            EventPowerIndex.clearAll(sp.getUUID());
            ActiveOriginService.invalidate(sp.getUUID());
            PowerDataManager.INSTANCE.unregisterCodePower(id);
            AdminConfig.DIMENSION_RESTRICTIONS.set(previous);
            if (loaded) InMemoryConfig.unload(AdminConfig.SPEC);
        }
    }

    @Test
    void powersWithoutAnInjectedIdStaySeparate() {
        AtomicInteger fired = new AtomicInteger();
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        var a = config(ActionOnEventPower.NO_POWER_ID, fired, 2f);
        var b = config(ActionOnEventPower.NO_POWER_ID, fired, 3f);
        TYPE.onGranted(sp, a);
        TYPE.onGranted(sp, b);
        assertEquals(2, actions(sp), "two id-less powers collided on the codec default id");

        TYPE.onRevoked(sp, a);
        assertEquals(1, actions(sp));
        assertEquals(3f, modified(sp), 1e-6f);
        TYPE.onRevoked(sp, b);
        assertEquals(0, actions(sp));
    }

    @Test
    void distinctIdsDoNotShareASlot() {
        AtomicInteger fired = new AtomicInteger();
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        var a = holder("test:aoe_multi_a", config("test:aoe_multi_a", fired, 2f));
        var b = holder("test:aoe_multi_b", config("test:aoe_multi_b", fired, 3f));
        a.onGranted(sp);
        b.onGranted(sp);
        assertEquals(2, actions(sp));
        assertEquals(6f, modified(sp), 1e-6f);
        a.onRevoked(sp);
        b.onRevoked(sp);
        assertEquals(0, actions(sp));
    }
}
