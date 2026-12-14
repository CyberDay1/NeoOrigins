package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.compat.CompatPolicy;
import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.compat.action.EntityAction;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** {@code neoorigins:delay}: on/off debounce on world game time (Deano 12-13). */
class DelayConditionTest {

    private final AtomicLong time = new AtomicLong(100);
    private final AtomicBoolean fireA = new AtomicBoolean();
    private final AtomicBoolean fireB = new AtomicBoolean();
    private ServerPlayer a;
    private ServerPlayer b;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void setUp() {
        a = player(fireA);
        b = player(fireB);
    }

    private ServerPlayer player(AtomicBoolean fire) {
        ServerPlayer p = mock(ServerPlayer.class);
        ServerLevel level = mock(ServerLevel.class);
        when(p.getUUID()).thenReturn(UUID.randomUUID());
        when(p.level()).thenReturn(level);
        when(level.getGameTime()).thenAnswer(i -> time.get());
        when(p.isOnFire()).thenAnswer(i -> fire.get());
        return p;
    }

    private static JsonObject json(int on, int off) {
        return JsonParser.parseString("{\"type\":\"neoorigins:delay\","
            + "\"condition\":{\"type\":\"origins:on_fire\"},"
            + "\"delay_true_ticks\":" + on + ",\"delay_false_ticks\":" + off + "}").getAsJsonObject();
    }

    private static EntityCondition delay(int on, int off) {
        return ConditionParser.parse(json(on, off), "test:delay");
    }

    /** Advances one tick, sets the inner condition, and evaluates. */
    private boolean tick(EntityCondition c, boolean inner) {
        time.incrementAndGet();
        fireA.set(inner);
        return c.test(a);
    }

    @Test
    void zeroZeroIsAPlainPassThrough() {
        EntityCondition c = delay(0, 0);
        assertFalse(c instanceof DelayCondition, "0/0 keeps no state");
        for (int t = 0; t < 10; t++) {
            boolean in = t % 3 == 0;
            assertEquals(in, tick(c, in), "tick " + t);
        }
    }

    @Test
    void offDelayHoldsForExactlyDelayFalseTicks() {
        EntityCondition c = delay(0, 20);
        assertFalse(tick(c, false), "never armed: nothing to hold");
        assertTrue(tick(c, true), "armed at once");
        for (int t = 1; t <= 20; t++) assertTrue(tick(c, false), "held, tick " + t);
        assertFalse(tick(c, false), "drops on tick 21");
    }

    @Test
    void onDelayWaitsExactlyDelayTrueTicks() {
        EntityCondition c = delay(10, 0);
        for (int t = 0; t < 10; t++) assertFalse(tick(c, true), "waiting, tick " + t);
        assertTrue(tick(c, true), "true after 10 ticks");
        assertFalse(tick(c, false), "no off-delay");
    }

    @Test
    void aFalseObservationResetsTheOnDelay() {
        EntityCondition c = delay(10, 0);
        for (int t = 0; t < 6; t++) tick(c, true);
        assertFalse(tick(c, false));
        for (int t = 0; t < 10; t++) assertFalse(tick(c, true), "restarted, tick " + t);
        assertTrue(tick(c, true));
    }

    @Test
    void theHoldOutlastsAnUnfinishedOnDelay() {
        EntityCondition c = delay(5, 20);
        for (int t = 0; t <= 5; t++) tick(c, true);
        assertTrue(tick(c, false), "held after arming");
        assertTrue(tick(c, true), "a fresh on-delay does not cut the hold short");
    }

    @Test
    void sparseChecksMeasureGameTimeNotCalls() {
        EntityCondition c = delay(10, 0);
        fireA.set(true);
        assertFalse(c.test(a));
        time.addAndGet(10);
        assertTrue(c.test(a), "one check 10 ticks later completes the on-delay");
    }

    @Test
    void evaluationsInOneTickAgree() {
        EntityCondition c = delay(0, 3);
        assertTrue(tick(c, true));
        fireA.set(false);
        assertTrue(c.test(a), "same tick, same answer");
        EntityCondition on = delay(2, 0);
        tick(on, true);
        tick(on, true);
        assertTrue(tick(on, true));
        fireA.set(false);
        assertTrue(on.test(a), "a mid-tick flip waits for the next tick");
        time.incrementAndGet();
        assertFalse(on.test(a));
    }

    @Test
    void invertedFlipsTheWrapperOutput() {
        JsonObject j = json(0, 5);
        j.addProperty("inverted", true);
        EntityCondition c = ConditionParser.parse(j, "test:delay");
        assertTrue(tick(c, false));
        assertFalse(tick(c, true));
        for (int t = 1; t <= 5; t++) assertFalse(tick(c, false), "held (inverted), tick " + t);
        assertTrue(tick(c, false));
    }

    @Test
    void playersDoNotShareState() {
        EntityCondition c = delay(0, 20);
        time.incrementAndGet();
        fireA.set(true);
        fireB.set(false);
        assertTrue(c.test(a));
        assertFalse(c.test(b));
        time.incrementAndGet();
        fireA.set(false);
        assertTrue(c.test(a), "a holds");
        assertFalse(c.test(b), "b was never armed");
    }

    @Test
    void wrapperInstancesDoNotShareState() {
        EntityCondition first = delay(0, 20);
        EntityCondition second = delay(0, 20);
        assertTrue(tick(first, true));
        assertTrue(tick(first, false));
        assertFalse(second.test(a), "the second wrapper never saw the inner pass");
    }

    @Test
    void clearPlayerDropsStateInEveryInstance() {
        DelayCondition c = assertInstanceOf(DelayCondition.class, delay(0, 20));
        DelayCondition d = assertInstanceOf(DelayCondition.class, delay(0, 20));
        tick(c, true);
        d.test(a);
        c.test(b);
        DelayCondition.clearPlayer(a.getUUID());
        assertFalse(c.hasState(a.getUUID()));
        assertFalse(d.hasState(a.getUUID()));
        assertTrue(c.hasState(b.getUUID()), "other players keep theirs");
        assertFalse(tick(c, false), "no hold survives the clear");
    }

    @Test
    void theRealLogoutHandlerClearsIt() {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        when(sp.level().getGameTime()).thenAnswer(i -> time.get());
        DelayCondition c = assertInstanceOf(DelayCondition.class, ConditionParser.parse(
            JsonParser.parseString("{\"type\":\"neoorigins:delay\",\"condition\":{\"type\":\"neoorigins:sneaking\"},"
                + "\"delay_false_ticks\":20}").getAsJsonObject(), "test:delay"));
        sp.setShiftKeyDown(true);
        assertTrue(c.test(sp));
        assertTrue(c.hasState(sp.getUUID()));
        PlayerLifecycle.logout(sp);
        assertFalse(c.hasState(sp.getUUID()));
    }

    @Test
    void aReloadedOutInstanceIsNotPinned() throws InterruptedException {
        EntityCondition c = delay(0, 20);
        tick(c, true);
        WeakReference<EntityCondition> ref = new WeakReference<>(c);
        c = null;
        for (int i = 0; i < 50 && ref.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(ref.get(), "the live-instance registry kept a dropped wrapper alive");
        DelayCondition.clearPlayer(a.getUUID()); // still safe with collected entries
    }

    @Test
    void negativeTicksClampToZero() {
        EntityCondition c = delay(-5, -3);
        assertFalse(c instanceof DelayCondition, "-5/-3 is 0/0");
        assertTrue(tick(c, true));
        assertFalse(tick(c, false));
    }

    @Test
    void aMissingConditionFailsClosed() {
        CompatPolicy.resetFailClosedCount();
        EntityCondition c = ConditionParser.parse(
            JsonParser.parseString("{\"type\":\"neoorigins:delay\",\"delay_false_ticks\":5}").getAsJsonObject(), "test:delay");
        assertEquals(1, CompatPolicy.failClosedCount());
        assertFalse(tick(c, true));
    }

    @Test
    void itNestsInAndOrNot() {
        CompatPolicy.resetFailClosedCount();
        String d = json(0, 5).toString();
        EntityCondition and = ConditionParser.parse(JsonParser.parseString(
            "{\"type\":\"origins:and\",\"conditions\":[" + d + ",{\"type\":\"origins:constant\",\"value\":true}]}").getAsJsonObject(), "t");
        EntityCondition or = ConditionParser.parse(JsonParser.parseString(
            "{\"type\":\"apoli:or\",\"conditions\":[" + d + "]}").getAsJsonObject(), "t");
        EntityCondition not = ConditionParser.parse(JsonParser.parseString(
            "{\"type\":\"neoorigins:not\",\"condition\":" + d + "}").getAsJsonObject(), "t");
        assertEquals(0, CompatPolicy.failClosedCount());
        time.incrementAndGet();
        fireA.set(true);
        assertTrue(and.test(a));
        assertTrue(or.test(a));
        assertFalse(not.test(a));
        time.addAndGet(5);
        fireA.set(false);
        assertTrue(and.test(a), "and: still held at +5");
        assertTrue(or.test(a));
        assertFalse(not.test(a));
        time.incrementAndGet();
        assertFalse(and.test(a));
        assertFalse(or.test(a));
        assertTrue(not.test(a));
    }

    @Test
    void itGatesAnIfElseAction() {
        EntityAction act = ActionParser.parse(JsonParser.parseString(
            "{\"type\":\"neoorigins:if_else\",\"condition\":" + json(3, 0)
                + ",\"if_action\":{\"type\":\"neoorigins:extinguish\"}}").getAsJsonObject(), "t");
        assertNotNull(act);
        fireA.set(true);
        for (int t = 0; t < 3; t++) {
            time.incrementAndGet();
            act.execute(a);
        }
        verify(a, never()).clearFire();
        time.incrementAndGet();
        act.execute(a);
        verify(a).clearFire();
    }
}
