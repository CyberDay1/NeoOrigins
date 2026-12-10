package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.compat.OriginsPowerTranslator;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A translated conditioned {@code origins:climbing} keeps climbing for at most
 * {@link ConditionParser#CLIMB_GATE_GRACE_TICKS} ticks after its condition
 * fails, instead of latching until the player lands.
 */
class ClimbingGateGraceTest {

    private static final int GRACE = ConditionParser.CLIMB_GATE_GRACE_TICKS;
    private static final String ON_FIRE = "\"condition\": {\"type\": \"origins:on_fire\"}";

    private final AtomicBoolean cond = new AtomicBoolean();
    private final AtomicBoolean onGround = new AtomicBoolean();
    private final AtomicBoolean sneak = new AtomicBoolean();
    private final AtomicLong time = new AtomicLong(100);
    private ServerPlayer player;

    @BeforeEach
    void setUp() {
        player = mock(ServerPlayer.class);
        ServerLevel level = mock(ServerLevel.class);
        UUID id = UUID.randomUUID();
        when(player.getUUID()).thenReturn(id);
        when(player.level()).thenReturn(level);
        when(level.getGameTime()).thenAnswer(i -> time.get());
        when(player.onGround()).thenAnswer(i -> onGround.get());
        when(player.isOnFire()).thenAnswer(i -> cond.get());
        when(player.isShiftKeyDown()).thenAnswer(i -> sneak.get());
        when(player.isCrouching()).thenAnswer(i -> sneak.get());
    }

    private EntityCondition gate(String originsJson) {
        JsonObject out = OriginsPowerTranslator.translate(ResourceLocation.parse("pack:climb"),
            JsonParser.parseString(originsJson).getAsJsonObject()).orElseThrow();
        return ConditionParser.parse(out.getAsJsonObject("power_condition"), "pack:climb");
    }

    private boolean tick(EntityCondition gate) {
        time.incrementAndGet();
        return gate.test(player);
    }

    @Test
    void graceRunsFiveTicksThenStops() {
        EntityCondition gate = gate("{\"type\":\"origins:climbing\"," + ON_FIRE + "}");
        assertEquals(5, GRACE);
        assertFalse(tick(gate), "condition false at start");
        cond.set(true);
        assertTrue(tick(gate), "condition true");
        cond.set(false);
        for (int t = 1; t <= GRACE; t++) {
            assertTrue(tick(gate), "grace tick " + t);
        }
        assertFalse(tick(gate), "tick " + (GRACE + 1) + " ends the climb");
        for (int t = GRACE + 2; t < 200; t++) tick(gate);
        assertFalse(tick(gate), "tick 200 still off");
    }

    @Test
    void conditionReturningRestartsClimb() {
        EntityCondition gate = gate("{\"type\":\"origins:climbing\"," + ON_FIRE + "}");
        cond.set(true);
        tick(gate);
        cond.set(false);
        for (int t = 0; t < 20; t++) tick(gate);
        cond.set(true);
        assertTrue(tick(gate));
        cond.set(false);
        assertTrue(tick(gate), "fresh grace window");
    }

    @Test
    void flickeringConditionStaysOn() {
        EntityCondition gate = gate("{\"type\":\"origins:climbing\"," + ON_FIRE + "}");
        for (int t = 0; t < 100; t++) {
            cond.set(t % 2 == 0);
            assertTrue(tick(gate), "flicker tick " + t);
        }
    }

    @Test
    void landingDuringGraceStops() {
        EntityCondition gate = gate("{\"type\":\"origins:climbing\"," + ON_FIRE + "}");
        cond.set(true);
        tick(gate);
        cond.set(false);
        assertTrue(tick(gate));
        onGround.set(true);
        assertFalse(tick(gate), "touchdown ends the grace");
        onGround.set(false);
        assertFalse(tick(gate), "airborne again inside the window does not re-latch");
    }

    @Test
    void allowHoldingFalseStopsAtOnce() {
        EntityCondition gate = gate("{\"type\":\"origins:climbing\",\"allow_holding\":false," + ON_FIRE + "}");
        cond.set(true);
        assertTrue(tick(gate));
        cond.set(false);
        assertFalse(tick(gate));
    }

    @Test
    void failingHoldConditionStopsAtOnce() {
        EntityCondition gate = gate("{\"type\":\"origins:climbing\"," + ON_FIRE
            + ",\"hold_condition\":{\"type\":\"origins:sneaking\"}}");
        sneak.set(true);
        cond.set(true);
        tick(gate);
        cond.set(false);
        assertTrue(tick(gate), "sneaking holds during grace");
        sneak.set(false);
        assertFalse(tick(gate), "hold_condition failing ends it");
    }
}
