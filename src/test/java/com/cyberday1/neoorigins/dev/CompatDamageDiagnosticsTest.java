package com.cyberday1.neoorigins.dev;

import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CompatDamageDiagnosticsTest {
    private static List<CompatTestHarness.Finding> inspect(String type, String condition) {
        var power = JsonParser.parseString("""
            {"type":"origins:%s","damage_condition":%s}
            """.formatted(type, condition)).getAsJsonObject();
        var findings = new ArrayList<CompatTestHarness.Finding>();
        CompatTestHarness.processJson(ResourceLocation.parse("test:fox"), power, "fox", findings);
        return findings;
    }

    @Test void projectedAndCompiledFiltersAreRecognized() {
        var filter = """
            {"type":"origins:or","conditions":[{"type":"origins:name","name":"freeze"},{"type":"origins:fire"}]}
            """;
        var nativeResult = inspect("invulnerability", filter);
        assertEquals(CompatTestHarness.Result.PASS, nativeResult.getFirst().result());
        for (String type : List.of("action_when_damage_taken", "action_on_hit", "self_action_on_hit")) {
            var compiled = inspect(type, filter);
            assertEquals(List.of(CompatTestHarness.Result.SKIP),
                compiled.stream().map(CompatTestHarness.Finding::result).toList());
        }
    }

    @Test void unsupportedInvertedFilterStillWarns() {
        for (String type : List.of("invulnerability", "action_on_hit")) {
            var result = inspect(type, """
                {"type":"origins:unknown","inverted":true}
                """);
            assertEquals(CompatTestHarness.Result.WARN, result.getFirst().result());
            assertTrue(result.getFirst().detail().contains("damage_condition"));
        }
    }
}
