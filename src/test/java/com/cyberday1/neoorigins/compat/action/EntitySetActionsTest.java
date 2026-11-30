package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.event.PlayerLifecycleEvents;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** The entity-set verbs (#158): {@code clear_set} and {@code add_to_set}'s {@code time_limit}. */
class EntitySetActionsTest {

    /** UUIDs of entities the server can find; sets drop any other UUID when written. */
    final Set<UUID> loaded = new HashSet<>();
    /** Overworld game time, the clock time_limit counts in. */
    long clock = 1000;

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
        when(server.overworld().getGameTime()).thenAnswer(i -> clock);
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

    static boolean inSet(ServerPlayer sp, LivingEntity target, String set) {
        Object prev = ActionContextHolder.set(new EventPowerIndex.EntityInteractContext(target));
        try {
            return com.cyberday1.neoorigins.compat.condition.ConditionParser.parse(JsonParser.parseString(
                "{\"type\": \"neoorigins:in_set\", \"set\": \"" + set + "\"}").getAsJsonObject(), "test").test(sp);
        } finally { ActionContextHolder.restore(prev); }
    }

    static final String TAG_FOR_20 = "{\"type\": \"neoorigins:add_to_set\", \"set\": \"test:marked\", \"time_limit\": 20}";
    static final String TAG = "{\"type\": \"neoorigins:add_to_set\", \"set\": \"test:marked\"}";

    @Test
    void aTimedEntryLapsesWithNoFurtherWrite() {
        ServerPlayer sp = player();
        LivingEntity mob = mob();
        runOn(sp, mob, TAG_FOR_20);
        clock += 19;
        assertTrue(inSet(sp, mob, "test:marked"));
        clock += 1;
        assertFalse(inSet(sp, mob, "test:marked"), "in_set reads the timer, even before the tick purge");
        PlayerLifecycleEvents.purgeExpiredEntitySets(sp);
        assertTrue(data(sp).getEntitySet("test:marked").isEmpty(), "the player tick removes it with no further write");
    }

    @Test
    void aWriteBeforeTheTickPurgeAlsoSweepsAnExpiredEntry() {
        ServerPlayer sp = player();
        LivingEntity mob = mob(), other = mob();
        runOn(sp, mob, TAG_FOR_20);
        clock += 20;
        runOn(sp, other, TAG);
        assertEquals(Set.of(other.getUUID()), data(sp).getEntitySet("test:marked"));
    }

    /** One compound field of the saved player data, empty when it was not written. */
    static CompoundTag saved(ServerPlayer sp, String field) {
        Tag nbt = PlayerOriginData.CODEC.encodeStart(NbtOps.INSTANCE, data(sp)).getOrThrow();
        return ((CompoundTag) nbt).get(field) instanceof CompoundTag c ? c : new CompoundTag();
    }

    @Test
    void theTickPurgeRemovesExpiredEntriesFromTheSavedData() {
        ServerPlayer sp = player();
        LivingEntity timed = mob(), kept = mob(), fading = mob();
        runOn(sp, timed, TAG_FOR_20);
        runOn(sp, kept, TAG);
        runOn(sp, fading, "{\"type\": \"neoorigins:add_to_set\", \"set\": \"test:fading\", \"time_limit\": 20}");
        int before = data(sp).version();

        clock += 19;
        PlayerLifecycleEvents.purgeExpiredEntitySets(sp);
        assertEquals(before, data(sp).version(), "nothing expired, nothing changed");
        assertEquals(2, ((ListTag) saved(sp, "entity_sets").get("test:marked")).size());
        assertTrue(saved(sp, "entity_sets").contains("test:fading"));
        assertTrue(saved(sp, "entity_set_expiry").contains("test:fading"));

        clock += 1;
        PlayerLifecycleEvents.purgeExpiredEntitySets(sp);
        int after = data(sp).version();
        assertTrue(after > before, "a removal bumps the version");
        assertEquals(List.of(StringTag.valueOf(kept.getUUID().toString())),
            List.copyOf((ListTag) saved(sp, "entity_sets").get("test:marked")), "the untimed member stays");
        assertFalse(saved(sp, "entity_sets").contains("test:fading"), "a set left empty is dropped");
        assertTrue(saved(sp, "entity_set_expiry").isEmpty(), "no expired timer is saved");

        PlayerLifecycleEvents.purgeExpiredEntitySets(sp);
        assertEquals(after, data(sp).version(), "a purge with no timers changes nothing");
    }

    @Test
    void reAddingRefreshesTheTimerOrMakesTheEntryPermanent() {
        ServerPlayer sp = player();
        LivingEntity mob = mob();
        runOn(sp, mob, TAG_FOR_20);
        clock += 15;
        runOn(sp, mob, TAG_FOR_20);
        clock += 15;
        assertTrue(inSet(sp, mob, "test:marked"), "the second add restarted the 20 ticks");
        clock += 5;
        assertFalse(inSet(sp, mob, "test:marked"));

        runOn(sp, mob, TAG_FOR_20);
        runOn(sp, mob, TAG);
        clock += 100_000;
        assertTrue(inSet(sp, mob, "test:marked"), "an add without time_limit makes it permanent");

        runOn(sp, mob, TAG_FOR_20);
        runOn(sp, mob, "{\"type\": \"neoorigins:add_to_set\", \"set\": \"test:marked\", \"time_limit\": 0}");
        clock += 100_000;
        assertTrue(inSet(sp, mob, "test:marked"), "a time_limit below 1 is no limit");
    }

    @Test
    void afterRemoveOrClearATimedAddRunsOnItsOwnTimer() {
        ServerPlayer sp = player();
        LivingEntity mob = mob();
        for (String reset : List.of(
                "{\"type\": \"neoorigins:remove_from_set\", \"set\": \"test:marked\"}",
                "{\"type\": \"neoorigins:clear_set\", \"set\": \"test:marked\"}")) {
            runOn(sp, mob, TAG_FOR_20);
            runOn(sp, mob, reset);
            assertFalse(inSet(sp, mob, "test:marked"));
            clock += 10;
            runOn(sp, mob, TAG);
            clock += 100;
            assertTrue(inSet(sp, mob, "test:marked"), "no timer is left behind for a permanent re-add");
            runOn(sp, mob, TAG_FOR_20);
            clock += 19;
            assertTrue(inSet(sp, mob, "test:marked"));
            clock += 1;
            assertFalse(inSet(sp, mob, "test:marked"));
            run(sp, "{\"type\": \"neoorigins:clear_set\", \"set\": \"test:marked\"}");
        }
    }

    @Test
    void theTimerSurvivesSaveAndLoad() {
        ServerPlayer sp = player();
        LivingEntity timed = mob(), kept = mob();
        runOn(sp, timed, TAG_FOR_20);
        runOn(sp, kept, TAG);
        Tag saved = PlayerOriginData.CODEC.encodeStart(NbtOps.INSTANCE, data(sp)).getOrThrow();

        ServerPlayer relogged = player();
        relogged.setData(OriginAttachments.originData(), PlayerOriginData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow());
        clock += 19;
        assertTrue(inSet(relogged, timed, "test:marked"));
        clock += 1;
        assertFalse(inSet(relogged, timed, "test:marked"), "the expiry time was saved, not reset");
        assertTrue(inSet(relogged, kept, "test:marked"));
    }

    @Test
    void aSaveFromBeforeTimersLoadsAsPermanentEntries() {
        UUID old = UUID.randomUUID();
        loaded.add(old);
        CompoundTag tag = new CompoundTag();
        CompoundTag sets = new CompoundTag();
        ListTag ids = new ListTag();
        ids.add(StringTag.valueOf(old.toString()));
        sets.put("test:marked", ids);
        tag.put("entity_sets", sets);
        PlayerOriginData loadedData = PlayerOriginData.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();

        ServerPlayer sp = player();
        sp.setData(OriginAttachments.originData(), loadedData);
        LivingEntity timed = mob();
        runOn(sp, timed, TAG_FOR_20);
        clock += 100_000;
        LivingEntity oldMob = Mockito.mock(LivingEntity.class);
        when(oldMob.getUUID()).thenReturn(old);
        assertTrue(inSet(sp, oldMob, "test:marked"), "an entry saved without a timer is permanent");
        assertFalse(inSet(sp, timed, "test:marked"));
    }

    @Test
    void anOriginsAddToSetWithATimeLimitExpires() {
        ServerPlayer sp = player();
        LivingEntity mob = mob();
        BiEntityActionParser.parse(JsonParser.parseString(
            "{\"type\": \"origins:add_to_set\", \"set\": \"test:marked\", \"time_limit\": 20}").getAsJsonObject(),
            "test").execute(sp, mob);
        assertTrue(inSet(sp, mob, "test:marked"));
        clock += 20;
        assertFalse(inSet(sp, mob, "test:marked"));
    }

    /** The bientity_action of the docs' worked example, as action_on_hit runs a wrapper. */
    @Test
    void theDocsExampleMarksTheTargetForTenSeconds() {
        ServerPlayer sp = player();
        LivingEntity mob = mob();
        BiEntityActionParser.parse(JsonParser.parseString("""
            {"type": "neoorigins:actor_action",
             "action": {"type": "neoorigins:add_to_set", "set": "mypack:marked", "time_limit": 200}}
            """).getAsJsonObject(), "test").execute(sp, mob);
        clock += 199;
        assertTrue(inSet(sp, mob, "mypack:marked"));
        clock += 1;
        assertFalse(inSet(sp, mob, "mypack:marked"));
    }
}
