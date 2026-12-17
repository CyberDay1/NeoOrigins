package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.compat.modifier.ModifierParser;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CompatibilityReloadTest {
    private static JsonObject json(String source) { return JsonParser.parseString(source).getAsJsonObject(); }
    private static Identifier id(String name) { return Identifier.parse("example:" + name); }

    @Test
    void flatAttributesUseExistingTranslatorAndKeepMetadata() {
        for (String ns : List.of("origins", "apace", "apoli", "apugli")) {
            JsonObject body = json("""
                {"type":"%s:attribute_modifier","hidden":true,"operation":"add_value",
                 "attribute":"minecraft:generic.jump_strength","amount":0.06}
                """.formatted(ns));
            OriginsFormatDetector.normalizePowerType(body);
            var out = OriginsPowerTranslator.translate(id("legs"), body).orElseThrow();
            assertEquals("neoorigins:attribute_modifier", out.get("type").getAsString());
            assertEquals(0.06, out.get("amount").getAsDouble());
            assertTrue(out.get("hidden").getAsBoolean());
        }
        assertFalse(OriginsPowerTranslator.ROUTE_A_TYPES.contains("other:attribute_modifier"));
        assertFalse(OriginsPowerTranslator.ROUTE_A_TYPES.contains("neoorigins:attribute_modifier"));
        assertEquals(7f, ModifierParser.parse(json("""
            {"operation":"add_value","value":4}
            """), "armor").apply(3f));
    }

    private static boolean singleZero(JsonObject body) {
        try {
            return InsomniaModifiers.zeroOnly(InsomniaModifiers.parse(body));
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    @Test
    void onlyGuaranteedZeroInsomniaCanDenyASpawn() {
        var single = json("""
            {"operation":"multiply_base_additive","value":-1.0}
            """);
        var body = new JsonObject();
        body.add("modifier", single);
        assertTrue(singleZero(body));
        body.add("modifier", JsonParser.parseString("[" + single + "]"));
        assertTrue(singleZero(body));
        body.add("modifiers", single);
        assertFalse(singleZero(body));
        body.remove("modifier");
        single.addProperty("value", -0.5);
        assertFalse(singleZero(body));
        single.addProperty("value", -1);
        single.addProperty("resource", "other:charge");
        assertFalse(singleZero(body));
        single.remove("resource");
        single.addProperty("operation", "addition");
        assertFalse(singleZero(body));
        body.add("modifiers", JsonParser.parseString("[{},{}]"));
        assertFalse(singleZero(body));
    }

    @Test
    void reportReconcilesAttemptsAgainstFinalRegistryAndStackChildren() {
        CompatReport r = new CompatReport();
        r.skip(id("fallback"), "route A declined");
        r.pass(id("fallback"));
        r.pass(id("gear"));
        r.pass(id("bad"));
        r.fail(id("bad"), "invalid amount");
        r.gated(id("cold"), "[optional]");
        r.reference(id("origin"), id("cold"));
        r.reference(id("origin"), id("bad"));
        r.reference(id("other"), id("bad"));
        r.hidden(id("other"));
        var result = r.finish(Set.of(id("fallback"), id("stack")), Map.of(id("gear"), List.of(id("stack"))));
        assertTrue(result.summary().contains("2 translated, 1 loaded after fallback, 1 unloaded, 1 gated by mods, 1 distinct missing"));
        assertTrue(result.lines().contains("[UNLOADED] example:bad invalid amount"));
        assertFalse(result.lines().stream().anyMatch(s -> s.contains("gear") || s.contains("-> example:cold")));
        assertEquals(2, result.lines().stream().filter(s -> s.startsWith("[MISSING]")).count());
        assertTrue(new CompatReport().finish(Set.of(), Map.of()).lines().isEmpty());
    }

    @Test
    void virtualTableIsNeverPromotedToAnUnboundRegistryKey() {
        String table = """
            {"pools":[{"entries":[{"type":"minecraft:loot_table","name":"apoli:replaced_loot_table"}]}]}
            """;
        for (String key : List.of("name", "value")) {
            String result = LegacyDataShapeRewriter.rewrite("loot_table/fishing.json", table.replace("name", key));
            assertTrue(result.contains("minecraft:dynamic"));
            assertTrue(result.contains("neoorigins:apoli_original"));
            assertFalse(result.contains("apoli:replaced_loot_table"));
            assertNull(LegacyDataShapeRewriter.rewrite("loot_table/fishing.json", result));
        }
    }

    @Test
    void renameOnlyOrdinaryTableReferencesInOlderLootPools() {
        String table = """
            {"pools":[{"entries":[{"type":"minecraft:loot_table","name":"example:drop"},
            {"type":"minecraft:item","name":"minecraft:stone"},
            {"type":"loot_table","name":"example:old","value":"example:new"}]}]}
            """;
        var out = json(LegacyDataShapeRewriter.rewrite("loot_tables/drops.json", table))
            .getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries");
        assertEquals("example:drop", out.get(0).getAsJsonObject().get("value").getAsString());
        assertTrue(out.get(1).getAsJsonObject().has("name"));
        assertEquals("example:new", out.get(2).getAsJsonObject().get("value").getAsString());
    }

    @Test
    void onlyUntypedLegacyLootIndexesAreSkipped() {
        assertTrue(LegacyFolderPackResources.isLegacyLootIndex(() -> bytes("""
            {"replace":false,"entries":["neoorigins:kill_loot_drops"]}
            """)));
        assertFalse(LegacyFolderPackResources.isLegacyLootIndex(() -> bytes("""
            {"type":"custom:loot","entries":[]}
            """)));
        assertFalse(LegacyFolderPackResources.isLegacyLootIndex(() -> bytes("{")));
    }

    private static java.io.InputStream bytes(String json) {
        return new java.io.ByteArrayInputStream(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
