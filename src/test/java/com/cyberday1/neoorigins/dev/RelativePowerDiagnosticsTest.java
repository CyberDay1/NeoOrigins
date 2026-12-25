package com.cyberday1.neoorigins.dev;

import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class RelativePowerDiagnosticsTest {
    @Test void fileRelativeToggleUsesTheNamespaceBeforeValidation() {
        var power = JsonParser.parseString("""
            {"type":"origins:active_self","entity_action":{"type":"origins:nothing"},
             "condition":{"type":"origins:power_active","power":"*:lightning_fox/thdischarge_switch"}}
            """).getAsJsonObject();
        var findings = new ArrayList<CompatTestHarness.Finding>();
        CompatTestHarness.processJson(ResourceLocation.parse("test:fox"), power, "fox", findings);
        assertEquals("test:lightning_fox/thdischarge_switch", power.getAsJsonObject("condition").get("power").getAsString());
        assertFalse(findings.stream().anyMatch(f -> f.detail() != null && f.detail().contains("wildcard")));
    }
}
