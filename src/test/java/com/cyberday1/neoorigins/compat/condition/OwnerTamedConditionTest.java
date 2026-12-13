package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.cyberday1.neoorigins.service.PetFixtures.cow;
import static com.cyberday1.neoorigins.service.PetFixtures.horse;
import static com.cyberday1.neoorigins.service.PetFixtures.tameMobPet;
import static com.cyberday1.neoorigins.service.PetFixtures.wolf;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Apoli's bientity owner and entity tamed, in every namespace and slot they compile in. */
class OwnerTamedConditionTest {

    private static final List<String> NAMESPACES = List.of("neoorigins:", "origins:", "apoli:");
    private final UUID me = UUID.randomUUID();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static JsonObject json(String s) { return JsonParser.parseString(s).getAsJsonObject(); }

    private ServerPlayer player(UUID id) {
        ServerPlayer p = mock(ServerPlayer.class);
        when(p.getUUID()).thenReturn(id);
        return p;
    }

    @Test
    void ownerIsTrueOnlyForTheActorsOwnPets() {
        ServerPlayer actor = player(me);
        for (String ns : NAMESPACES) {
            var owner = TargetConditionParser.parseBiEntity(json("{\"type\": \"" + ns + "owner\"}"), "test");
            assertNotNull(owner, ns);
            assertTrue(owner.test(actor, wolf(me, true)), ns);
            assertTrue(owner.test(actor, horse(me, true)), ns);
            assertTrue(owner.test(actor, tameMobPet(me)), ns);
            assertFalse(owner.test(actor, wolf(UUID.randomUUID(), true)), ns);
            assertFalse(owner.test(actor, cow()), ns);
            assertFalse(owner.test(actor, player(UUID.randomUUID())), ns);
        }
    }

    @Test
    void invertedOwnerSparesOwnPets() {
        var notMine = TargetConditionParser.parseBiEntity(
            json("{\"type\": \"origins:owner\", \"inverted\": true}"), "test");
        assertNotNull(notMine);
        assertFalse(notMine.test(player(me), wolf(me, true)));
        assertTrue(notMine.test(player(me), cow()));
    }

    @Test
    void ownerComposesWithTheOtherBientityVerbs() {
        var and = TargetConditionParser.parseBiEntity(json("""
            {"type": "origins:and", "conditions": [
              {"type": "origins:owner"},
              {"type": "origins:target_condition", "condition": {"type": "origins:tamed"}}]}"""), "test");
        assertNotNull(and);
        assertTrue(and.test(player(me), wolf(me, true)));
        assertFalse(and.test(player(me), cow()));
    }

    @Test
    void tamedReadsTheTargetInEveryNamespace() {
        ServerPlayer actor = player(me);
        for (String ns : NAMESPACES) {
            var tamed = TargetConditionParser.parse(json("{\"type\": \"" + ns + "tamed\"}"), "test");
            assertNotNull(tamed, ns);
            assertTrue(tamed.test(wolf(UUID.randomUUID(), true), actor), ns);
            assertTrue(tamed.test(horse(null, true), actor), ns);
            assertFalse(tamed.test(wolf(null, false), actor), ns);
            assertFalse(tamed.test(cow(), actor), ns);
        }
        var untamed = TargetConditionParser.parse(json("{\"type\": \"origins:tamed\", \"inverted\": true}"), "test");
        assertTrue(untamed.test(cow(), actor));
    }

    @Test
    void entityConditionOwnerReadsTheTargetAgainstTheActor() {
        var owner = TargetConditionParser.parse(json("{\"type\": \"neoorigins:owner\"}"), "test");
        assertNotNull(owner);
        assertTrue(owner.test(wolf(me, true), player(me)));
        assertFalse(owner.test(wolf(me, true), player(UUID.randomUUID())));
    }

    @Test
    void contextOwnerReadsTheEventTarget() {
        EntityCondition owner = ConditionParser.parse(json("{\"type\": \"origins:owner\"}"), "test");
        ServerPlayer actor = player(me);
        assertFalse(owner.test(actor), "no event target");
        Object prev = ActionContextHolder.set(new EventPowerIndex.EntityInteractContext(wolf(me, true)));
        try {
            assertTrue(owner.test(actor));
        } finally {
            ActionContextHolder.restore(prev);
        }
        prev = ActionContextHolder.set(new EventPowerIndex.EntityInteractContext(cow()));
        try {
            assertFalse(owner.test(actor));
        } finally {
            ActionContextHolder.restore(prev);
        }
    }

    @Test
    void aPlayerIsNeverTamed() {
        assertFalse(ConditionParser.parse(json("{\"type\": \"origins:tamed\"}"), "test").test(player(me)));
    }

    @Test
    void registeredAsBuiltIns() {
        for (String id : List.of("neoorigins:owner", "neoorigins:tamed")) {
            assertNotNull(BuiltinConditions.get(id), id);
            assertTrue(ConditionParser.KNOWN_TYPES.contains(id), id);
        }
    }
}
