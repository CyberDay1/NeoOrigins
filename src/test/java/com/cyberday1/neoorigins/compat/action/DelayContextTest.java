package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.compat.CompatTickScheduler;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** {@code delay} carries the dispatch context it was scheduled under to its action (#158). */
class DelayContextTest {

    final Set<UUID> loaded = new HashSet<>();
    final List<ServerPlayer> players = new ArrayList<>();
    int tick = 100;

    @AfterEach
    void cleanup() {
        ActionContextHolder.restore(null);
        players.forEach(p -> CompatTickScheduler.clearPlayer(p.getUUID()));
    }

    ServerPlayer player() {
        MinecraftServer server = Mockito.mock(MinecraftServer.class, Mockito.RETURNS_DEEP_STUBS);
        ServerLevel level = Mockito.mock(ServerLevel.class);
        when(level.getEntity(any(UUID.class))).thenAnswer(i ->
            loaded.contains((UUID) i.getArgument(0)) ? Mockito.mock(Entity.class) : null);
        when(server.getAllLevels()).thenReturn(List.of(level));
        when(server.getTickCount()).thenAnswer(i -> tick);
        ServerPlayer sp = PlayerLifecycle.realPlayer(server);
        players.add(sp);
        return sp;
    }

    LivingEntity mob() {
        LivingEntity mob = Mockito.mock(LivingEntity.class);
        UUID id = UUID.randomUUID();
        when(mob.getUUID()).thenReturn(id);
        when(mob.isAlive()).thenReturn(true);
        loaded.add(id);
        return mob;
    }

    static void run(ServerPlayer sp, Object ctx, String json) {
        Object prev = ActionContextHolder.set(ctx);
        try { ActionParser.parse(JsonParser.parseString(json).getAsJsonObject(), "test").execute(sp); }
        finally { ActionContextHolder.restore(prev); }
    }

    static Set<UUID> set(ServerPlayer sp, String name) {
        return sp.getData(OriginAttachments.originData()).getEntitySet(name);
    }

    void advance(ServerPlayer sp, int ticks) {
        for (int i = 0; i < ticks; i++) {
            tick++;
            CompatTickScheduler.tick(sp);
        }
    }

    static String delay(int ticks, String action) {
        return "{\"type\": \"neoorigins:delay\", \"ticks\": " + ticks + ", \"action\": " + action + "}";
    }

    static String add(String set) {
        return "{\"type\": \"neoorigins:add_to_set\", \"set\": \"" + set + "\"}";
    }

    static String remove(String set) {
        return "{\"type\": \"neoorigins:remove_from_set\", \"set\": \"" + set + "\"}";
    }

    @Test
    void aDelayedRemoveFromSetReachesTheTarget() {
        ServerPlayer sp = player();
        LivingEntity mob = mob();
        var hit = new EventPowerIndex.EntityInteractContext(mob);
        run(sp, hit, "{\"type\": \"neoorigins:and\", \"actions\": [" + add("test:marked") + ", "
            + delay(40, remove("test:marked")) + "]}");
        assertEquals(Set.of(mob.getUUID()), set(sp, "test:marked"));
        advance(sp, 39);
        assertEquals(Set.of(mob.getUUID()), set(sp, "test:marked"));
        advance(sp, 1);
        assertTrue(set(sp, "test:marked").isEmpty(), "the remove ran with the hit's target");
        assertNull(ActionContextHolder.get(), "the context is popped after the action");
    }

    @Test
    void aTargetThatDiedReadsAsNoTargetButIsStillRemovedByUuid() {
        ServerPlayer sp = player();
        LivingEntity mob = mob();
        var hit = new EventPowerIndex.EntityInteractContext(mob);
        run(sp, hit, add("test:marked"));
        run(sp, hit, delay(10, "{\"type\": \"neoorigins:and\", \"actions\": ["
            + remove("test:marked") + ", " + add("test:after") + "]}"));
        when(mob.isAlive()).thenReturn(false);
        advance(sp, 10);
        assertTrue(set(sp, "test:marked").isEmpty(), "remove_from_set still has the UUID");
        assertTrue(set(sp, "test:after").isEmpty(), "add_to_set sees no target");
    }

    @Test
    void aKillTargetIsDeadAlreadyAndDepartsOnceRemoved() {
        ServerPlayer sp = player();
        LivingEntity killed = mob();
        when(killed.isAlive()).thenReturn(false);
        var kill = new EventPowerIndex.KillContext(killed);
        run(sp, kill, delay(5, add("test:kills")));
        advance(sp, 5);
        assertEquals(Set.of(killed.getUUID()), set(sp, "test:kills"), "dead but not yet removed still counts");

        run(sp, kill, delay(5, "{\"type\": \"neoorigins:and\", \"actions\": ["
            + remove("test:kills") + ", " + add("test:after") + "]}"));
        when(killed.isRemoved()).thenReturn(true);
        advance(sp, 5);
        assertTrue(set(sp, "test:kills").isEmpty());
        assertTrue(set(sp, "test:after").isEmpty());
    }

    @Test
    void nestedDelaysEachRestoreTheirContextAndLeakNone() {
        ServerPlayer sp = player();
        LivingEntity mob = mob(), bystander = mob();
        var hit = new EventPowerIndex.EntityInteractContext(mob);
        run(sp, hit, delay(2, "{\"type\": \"neoorigins:and\", \"actions\": ["
            + delay(3, add("test:inner")) + ", " + add("test:outer") + "]}"));
        run(sp, null, delay(1, add("test:none")));

        var other = new EventPowerIndex.EntityInteractContext(bystander);
        Object prev = ActionContextHolder.set(other);
        try {
            tick++;
            CompatTickScheduler.tick(sp);
            assertSame(other, ActionContextHolder.get(), "the surrounding context comes back");
        } finally {
            ActionContextHolder.restore(prev);
        }
        assertTrue(set(sp, "test:none").isEmpty(), "a delay scheduled outside a dispatch sees none");

        advance(sp, 1);
        assertEquals(Set.of(mob.getUUID()), set(sp, "test:outer"));
        assertTrue(set(sp, "test:inner").isEmpty());
        advance(sp, 3);
        assertEquals(Set.of(mob.getUUID()), set(sp, "test:inner"), "the inner delay kept the outer's context");
        assertNull(ActionContextHolder.get());
    }

    @Test
    void aNestedDelayKeepsADepartedTargetsUuid() {
        ServerPlayer sp = player();
        LivingEntity mob = mob();
        var hit = new EventPowerIndex.EntityInteractContext(mob);
        run(sp, hit, add("test:marked"));
        run(sp, hit, delay(1, delay(1, remove("test:marked"))));
        when(mob.isRemoved()).thenReturn(true);
        advance(sp, 2);
        assertFalse(set(sp, "test:marked").contains(mob.getUUID()));
    }
}
