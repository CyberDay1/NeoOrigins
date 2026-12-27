package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.compat.action.TargetActionParser;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Which powers a pack may grant to a mob. What they then do is covered on a live server. */
class LegacyMobPowersTest {
    private static final ResourceLocation PARENT = ResourceLocation.parse("test:fox");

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
        var powers = new HashMap<ResourceLocation, JsonObject>();
        var parents = new HashMap<ResourceLocation, ResourceLocation>();
        for (int i = 0; i < parts.length; i++) {
            var id = ResourceLocation.parse("test:fox_" + i);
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

    @Test void anUnknownPowerIsNotGranted() {
        parts();
        assertNull(TargetActionParser.parse(GRANT, "test"));
    }
}
