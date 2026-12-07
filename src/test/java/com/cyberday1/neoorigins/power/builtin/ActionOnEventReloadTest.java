package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.compat.action.EntityAction;
import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.cyberday1.neoorigins.service.EventPowerIndex.Event;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.Test;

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
