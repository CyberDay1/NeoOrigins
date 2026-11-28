package com.cyberday1.neoorigins.compat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** origins:climbing's allow_holding reaches the translated wall_climbing power, with or without a gate. */
class OriginsClimbingTranslationTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static JsonObject translate(String json) {
        return OriginsPowerTranslator.translate(ResourceLocation.parse("compat:climb"),
            JsonParser.parseString(json).getAsJsonObject()).orElseThrow();
    }

    @Test
    void allowHoldingFalseSurvivesWithoutACondition() {
        JsonObject out = translate("{\"type\": \"origins:climbing\", \"allow_holding\": false}");
        assertEquals("neoorigins:wall_climbing", out.get("type").getAsString());
        assertFalse(out.get("allow_holding").getAsBoolean(), "it used to be dropped here");
        assertFalse(out.has("power_condition"));
    }

    @Test
    void allowHoldingReachesBothThePowerAndTheGate() {
        JsonObject out = translate("""
            { "type": "origins:climbing", "allow_holding": false,
              "condition": { "type": "origins:sneaking" } }
            """);
        assertFalse(out.get("allow_holding").getAsBoolean());
        JsonObject gate = out.getAsJsonObject("power_condition");
        assertEquals("neoorigins:climbing_gate", gate.get("type").getAsString());
        assertFalse(gate.get("allow_holding").getAsBoolean());
    }

    @Test
    void aBareClimbingPowerKeepsTheDefault() {
        JsonObject out = translate("{\"type\": \"origins:climbing\"}");
        assertFalse(out.has("allow_holding"), "absent means the power's own default, which holds");
        assertTrue(out.has("type"));
    }
}
