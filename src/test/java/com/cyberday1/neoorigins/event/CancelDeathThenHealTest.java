package com.cyberday1.neoorigins.event;

import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonParser;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A heal after cancel_event on death or kill lands, because the cancel lifts the entity to 1 HP first (#172). */
class CancelDeathThenHealTest {

    static final String CANCEL = "{\"type\": \"neoorigins:cancel_event\"}";
    static final String HEAL = "{\"type\": \"neoorigins:heal\", \"amount\": 10}";

    final List<ServerPlayer> players = new ArrayList<>();

    @AfterEach
    void cleanup() {
        players.forEach(p -> EventPowerIndex.clearAll(p.getUUID()));
    }

    ServerPlayer player() {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        players.add(sp);
        return sp;
    }

    static String and(String... actions) {
        return "{\"type\": \"neoorigins:and\", \"actions\": [" + String.join(", ", actions) + "]}";
    }

    static void on(ServerPlayer sp, EventPowerIndex.Event event, String json) {
        var action = ActionParser.parse(JsonParser.parseString(json).getAsJsonObject(), "test");
        EventPowerIndex.register(sp, event, (p, ctx) -> action.execute(p));
    }

    static LivingDeathEvent die(ServerPlayer victim, ServerPlayer killer) {
        victim.setHealth(0.0f);
        DamageSource source = Mockito.mock(DamageSource.class);
        Mockito.when(source.getEntity()).thenReturn(killer);
        var event = new LivingDeathEvent(victim, source);
        CombatPowerEvents.onLivingDeath(event);
        return event;
    }

    @Test
    void cancelThenHealOnDeathEndsAtElevenHealth() {
        ServerPlayer sp = player();
        on(sp, EventPowerIndex.Event.DEATH, and(CANCEL, HEAL));
        var event = die(sp, null);
        assertTrue(event.isCanceled());
        assertEquals(11.0f, sp.getHealth());
    }

    @Test
    void healBeforeCancelOnDeathIsLostAndLeavesOneHealth() {
        ServerPlayer sp = player();
        on(sp, EventPowerIndex.Event.DEATH, and(HEAL, CANCEL));
        var event = die(sp, null);
        assertTrue(event.isCanceled());
        assertEquals(1.0f, sp.getHealth());
    }

    @Test
    void deathWithoutCancelIsLeftAlone() {
        ServerPlayer sp = player();
        on(sp, EventPowerIndex.Event.DEATH, HEAL);
        var event = die(sp, null);
        assertFalse(event.isCanceled());
        assertEquals(0.0f, sp.getHealth());
    }

    @Test
    void cancelThenHealTheVictimOnKillEndsAtElevenHealth() {
        ServerPlayer killer = player();
        ServerPlayer victim = player();
        on(killer, EventPowerIndex.Event.KILL,
            and(CANCEL, "{\"type\": \"neoorigins:target_action\", \"action\": " + HEAL + "}"));
        var event = die(victim, killer);
        assertTrue(event.isCanceled());
        assertEquals(11.0f, victim.getHealth());
    }
}
