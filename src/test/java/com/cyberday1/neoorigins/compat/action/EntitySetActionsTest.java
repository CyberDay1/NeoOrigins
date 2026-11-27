package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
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

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** The entity-set verbs (#158): {@code clear_set}. */
class EntitySetActionsTest {

    /** UUIDs of entities the server can find; sets drop any other UUID when written. */
    final Set<UUID> loaded = new HashSet<>();

    @AfterEach
    void clearContext() {
        ActionContextHolder.restore(null);
    }

    ServerPlayer player() {
        MinecraftServer server = Mockito.mock(MinecraftServer.class, Mockito.RETURNS_DEEP_STUBS);
        ServerLevel level = Mockito.mock(ServerLevel.class);
        when(level.getEntity(any(UUID.class))).thenAnswer(i ->
            loaded.contains((UUID) i.getArgument(0)) ? Mockito.mock(Entity.class) : null);
        when(server.getAllLevels()).thenReturn(List.of(level));
        return PlayerLifecycle.realPlayer(server);
    }

    LivingEntity mob() {
        LivingEntity mob = Mockito.mock(LivingEntity.class);
        UUID id = UUID.randomUUID();
        when(mob.getUUID()).thenReturn(id);
        when(mob.isAlive()).thenReturn(true);
        loaded.add(id);
        return mob;
    }

    static PlayerOriginData data(ServerPlayer sp) {
        return sp.getData(OriginAttachments.originData());
    }

    static void run(ServerPlayer sp, String json) {
        ActionParser.parse(JsonParser.parseString(json).getAsJsonObject(), "test").execute(sp);
    }

    static void runOn(ServerPlayer sp, LivingEntity target, String json) {
        Object prev = ActionContextHolder.set(new EventPowerIndex.EntityInteractContext(target));
        try { run(sp, json); }
        finally { ActionContextHolder.restore(prev); }
    }

    @Test
    void clearSetEmptiesOneSetWithNoTarget() {
        ServerPlayer sp = player();
        LivingEntity a = mob(), b = mob();
        runOn(sp, a, "{\"type\": \"neoorigins:add_to_set\", \"set\": \"test:marked\"}");
        runOn(sp, b, "{\"type\": \"neoorigins:add_to_set\", \"set\": \"test:marked\"}");
        runOn(sp, a, "{\"type\": \"neoorigins:add_to_set\", \"set\": \"test:other\"}");
        assertEquals(2, data(sp).getEntitySet("test:marked").size());

        run(sp, "{\"type\": \"neoorigins:clear_set\", \"set\": \"test:marked\"}");
        assertTrue(data(sp).getEntitySet("test:marked").isEmpty());
        assertEquals(Set.of(a.getUUID()), data(sp).getEntitySet("test:other"), "other sets are left alone");

        run(sp, "{\"type\": \"origins:clear_set\", \"set\": \"test:other\"}");
        assertTrue(data(sp).getEntitySet("test:other").isEmpty(), "any namespace reaches the verb");
        run(sp, "{\"type\": \"neoorigins:clear_set\"}");
        run(sp, "{\"type\": \"neoorigins:clear_set\", \"set\": \"test:never_made\"}");
    }
}
