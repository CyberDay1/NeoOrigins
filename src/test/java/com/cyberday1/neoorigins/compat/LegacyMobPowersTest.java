package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.compat.action.TargetActionParser;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Which powers a pack may grant to a mob. What they then do is covered on a live server. */
class LegacyMobPowersTest {
    private static final Identifier PARENT = Identifier.parse("test:fox");

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach void forget() {
        LegacyMobPowers.load(Map.of(), Map.of());
    }

    private static JsonObject json(String s) { return JsonParser.parseString(s).getAsJsonObject(); }

    private static final JsonObject GRANT = json("{\"type\":\"origins:grant_power\",\"power\":\"test:fox\",\"source\":\"test:temp\"}");

    private static void parts(String... parts) {
        var powers = new HashMap<Identifier, JsonObject>();
        var parents = new HashMap<Identifier, Identifier>();
        for (int i = 0; i < parts.length; i++) {
            var id = Identifier.parse("test:fox_" + i);
            powers.put(id, json(parts[i]));
            parents.put(id, PARENT);
        }
        LegacyMobPowers.load(powers, parents);
    }

    private static final String TIMER = """
        {"type":"origins:resource","min":0,"max":1,"max_action":[
          {"type":"origins:delay","ticks":1,"action":{"type":"origins:execute_command","command":"/kill @s"}}]}""";
    private static final String TICK = """
        {"type":"origins:action_over_time","interval":1,"entity_action":{"type":"origins:if_else",
          "condition":{"type":"origins:any_of","conditions":[
            {"type":"origins:riding","inverted":true},
            {"type":"origins:passenger","compare_to":0,"comparison":">","bientity_condition":{"type":"origins:actor_condition",
              "condition":{"type":"origins:sneaking"}}}]},
          "if_action":{"type":"origins:change_resource","resource":"test:fox_0","change":1}}}""";

    @Test void nestedGrantsChooseTheLedgerForEachRecipient() {
        com.cyberday1.neoorigins.rig.RealDatapack.load();
        var actor = com.cyberday1.neoorigins.rig.PlayerLifecycle.realPlayer();
        var target = com.cyberday1.neoorigins.rig.PlayerLifecycle.realPlayer();
        // Both players are in the area, and sync publishes their entity IDs.
        actor.setId(7019);
        target.setId(7020);
        target.connection = org.mockito.Mockito.mock(net.minecraft.server.network.ServerGamePacketListenerImpl.class);
        var id = Identifier.parse("neoorigins:air_mage_mana");
        LegacyMobPowers.load(Map.of(id, json("""
            {"type":"origins:resource","min":0,"max":100,"start_value":20}""")), Map.of());
        var area = """
            {"type":"origins:area_of_effect","radius":8,"shape":"cube","ignore_friendly_fire":true,
             "include_source":true,"entity_action":{"type":"origins:and","actions":[
              {"type":"origins:%s","power_id":"neoorigins:air_mage_mana"}]}}""";
        var grant = com.cyberday1.neoorigins.compat.action.ActionParser.parse(
            json(area.formatted("grant_power")), "test:area");
        var revoke = com.cyberday1.neoorigins.compat.action.ActionParser.parse(
            json(area.formatted("revoke_power")), "test:area");
        LegacyMobPowers.loaded();
        actor.connection = org.mockito.Mockito.mock(net.minecraft.server.network.ServerGamePacketListenerImpl.class);
        var playerKey = com.cyberday1.neoorigins.attachment.OriginAttachments.originData();
        var mobKey = com.cyberday1.neoorigins.attachment.EntityAttachments.mobPowerData();
        var mob = org.mockito.Mockito.mock(net.minecraft.world.entity.LivingEntity.class);
        var state = new com.cyberday1.neoorigins.attachment.MobPowerData();
        org.mockito.Mockito.when(mob.getData(mobKey)).thenReturn(state);
        org.mockito.Mockito.when(mob.hasData(mobKey)).thenReturn(true);
        org.mockito.Mockito.when(mob.position()).thenReturn(actor.position());
        org.mockito.Mockito.when(actor.level().getEntitiesOfClass(
            org.mockito.Mockito.eq(net.minecraft.world.entity.LivingEntity.class),
            org.mockito.Mockito.any(net.minecraft.world.phys.AABB.class)))
            .thenReturn(java.util.List.of(actor, target, mob));
        boolean admin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        boolean toggles = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
        try {
            grant.execute(actor);
            for (var player : java.util.List.of(actor, target)) {
                assertTrue(player.getData(playerKey).hasDynamicGrant(id));
                assertFalse(player.getData(mobKey).powers.contains(id));
            }
            assertTrue(state.powers.contains(id));
            assertEquals(20, state.resources.get(id));
            assertEquals(actor.getUUID(), state.granter.orElseThrow());

            revoke.execute(actor);
            for (var player : java.util.List.of(actor, target)) {
                assertFalse(player.getData(playerKey).hasDynamicGrant(id));
                assertFalse(player.getData(mobKey).powers.contains(id));
            }
            assertFalse(state.powers.contains(id));
            assertFalse(state.resources.containsKey(id));
        } finally {
            org.mockito.Mockito.when(mob.isRemoved()).thenReturn(true);
            LegacyMobPowers.tick(actor.level().getServer());
            if (toggles) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
            if (admin) InMemoryConfig.unload(AdminConfig.SPEC);
        }
    }

    @Test void aMobCanHoldAPowerItCanFullyRun() {
        parts(TIMER, TICK, "{\"type\":\"origins:model_color\",\"alpha\":0.5}",
            "{\"type\":\"origins:invulnerability\",\"damage_condition\":{\"type\":\"origins:name\",\"name\":\"inWall\"}}");
        assertNotNull(TargetActionParser.parse(GRANT, "test"));
    }

    @Test void bothWaysOfPuttingARiderDownAreUnderstood() {
        String dismount = "{\"type\":\"origins:dismount\"}";
        for (String field : new String[] {"\"action\":" + dismount,
                "\"bientity_action\":{\"type\":\"origins:target_action\",\"action\":" + dismount + "}"}) {
            parts("{\"type\":\"origins:action_over_time\",\"entity_action\":{\"type\":\"origins:passenger_action\"," + field + "}}");
            assertNotNull(TargetActionParser.parse(GRANT, "test"), field);
        }
        parts("{\"type\":\"origins:action_over_time\",\"entity_action\":{\"type\":\"origins:passenger_action\",\"bientity_action\":{\"type\":\"origins:mount\"}}}");
        assertNull(TargetActionParser.parse(GRANT, "test"));
    }

    @Test void aPartThatCannotRunSkipsTheGrantAndWhatCameWithIt() {
        // Without its timer this would freeze a mob for good, so the freeze must not happen either.
        for (String part : new String[] {
                "{\"type\":\"origins:freeze\"}",
                "{\"type\":\"origins:action_over_time\",\"entity_action\":{\"type\":\"origins:feed\",\"food\":1,\"saturation\":1}}",
                "{\"type\":\"origins:action_over_time\",\"entity_action\":{\"type\":\"origins:nothing\"},\"condition\":{\"type\":\"origins:daytime\"}}"}) {
            parts(TIMER, part);
            assertNull(TargetActionParser.parse(GRANT, "test"), part);
            var and = json("{\"type\":\"origins:and\",\"actions\":[{\"type\":\"origins:execute_command\",\"command\":\"data merge entity @s {NoAI:1b}\"}]}");
            and.getAsJsonArray("actions").add(GRANT);
            assertNull(TargetActionParser.parse(and, "test"), part);
        }
    }

    /** A mob cannot swing, and the granter must not be made to swing at it. */
    @Test void aPowerThatAttacksIsNotGrantedToAMob() {
        for (String action : new String[] {"{\"type\":\"neoorigins:attack_target\"}",
                "{\"type\":\"origins:chance\",\"chance\":1,\"action\":{\"type\":\"origins:attack_target\"}}"}) {
            parts("{\"type\":\"origins:action_over_time\",\"interval\":20,\"entity_action\":" + action + "}");
            assertNull(TargetActionParser.parse(GRANT, "test"), action);
        }
    }

    @Test void anUnknownPowerIsNotGranted() {
        parts();
        assertNull(TargetActionParser.parse(GRANT, "test"));
    }
}
