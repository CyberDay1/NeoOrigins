package com.cyberday1.neoorigins.dev;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BranchCompatibilityTest {
    private static final String API = "Example public method find(Lnet/minecraft/resources/Identifier;)V";
    private static final String OLD = API.replace("Identifier", "ResourceLocation");

    @Test
    void normalizeOnlyNewSymbolsAfterTheLocalBinaryCheck() {
        var old = new BranchCompatibility("1.21.1");
        var modern = new BranchCompatibility("26.1");
        assertThrows(IllegalStateException.class, () -> CompatibilitySnapshot.api(old, Set.of(OLD), Set.of(API)));
        CompatibilitySnapshot.api(old, Set.of("base"), Set.of("base", OLD));
        CompatibilitySnapshot.api(modern, Set.of("base"), Set.of("base", API));
        assertTrue(BranchCompatibility.compare(List.of(old, modern)).isEmpty());
        modern.put("api.additions", API + "extra", "");
        assertTrue(BranchCompatibility.compare(List.of(old, modern)).getFirst().contains("api.additions added"));
    }

    @Test
    void onlyTheThreeVersionSpecificNetworkMethodsAreSeparated() {
        var old = new BranchCompatibility("1.21.1");
        var modern = new BranchCompatibility("26.4");
        String method = "NeoOriginsNetwork public static method ";
        CompatibilitySnapshot.network(old, method + "clientPowerEntry(I)V");
        CompatibilitySnapshot.network(modern, method + "clientPowerEntry()V");
        CompatibilitySnapshot.network(modern, method + "bypassesUniqueLock()Z");
        CompatibilitySnapshot.network(modern, method + "ownerName()V");
        CompatibilitySnapshot.network(old, OLD);
        CompatibilitySnapshot.network(modern, API);
        assertEquals(1, old.section("network.1.21.1").size());
        assertEquals(3, modern.section("network.26").size());
        assertEquals(old.section("network"), modern.section("network"));
        CompatibilitySnapshot.network(modern, method + "ownerNameExtra()V");
        assertEquals(1, BranchCompatibility.compare(List.of(old, modern)).size());
    }

    @Test
    void orderAndSampleCountsAreNoiseButCategoryAndFieldsMatter() {
        var first = new BranchCompatibility("26.2");
        var later = new BranchCompatibility("26.4");
        CompatibilitySnapshot.verbs(first, List.of("[action] (2)", "a", "b", "== CORPUS COVERAGE ==",
            "origins:a\tx1\trecognized=action\tfields={target}", "== POWER COVERAGE ==", "p\tfields={a}"));
        CompatibilitySnapshot.verbs(later, List.of("[action] (2)", "b", "a", "== CORPUS COVERAGE ==",
            "origins:a\tx3\trecognized=action\tfields={target}", "== POWER COVERAGE ==", "p\tfields={a}"));
        assertTrue(BranchCompatibility.compare(List.of(first, later)).isEmpty());
        later.section("verbs.action").remove("a");
        later.put("verbs.condition", "a", "");
        later.section("powers").put("p", "fields={other}");
        var errors = BranchCompatibility.compare(List.of(first, later));
        assertTrue(errors.stream().anyMatch(s -> s.contains("verbs.action missing a")));
        assertTrue(errors.stream().anyMatch(s -> s.contains("powers changed p")));
        assertThrows(IllegalArgumentException.class, () -> later.put("verbs.action", "b", ""));
    }

    @Test
    void scriptExceptionsDoNotHideMissingVanillaAliases() {
        String schema = """
            {"properties":{"type":{"pattern":"a|kubejs_callback|b"}},"oneOf":[
                {"properties":{"type":{"not":{"enum":["apoli:kubejs_callback","origins:give"]}}}}
            ]}
            """;
        var script = new BranchCompatibility("26.1");
        var plain = new BranchCompatibility("26.2");
        CompatibilitySnapshot.schema(script, "action", JsonParser.parseString(schema).getAsJsonObject());
        String basic = schema.replace("kubejs_callback|", "").replace("\"apoli:kubejs_callback\",", "");
        CompatibilitySnapshot.schema(plain, "action", JsonParser.parseString(basic).getAsJsonObject());
        assertEquals(script.section("schema.action"), plain.section("schema.action"));
        assertEquals(2, script.section("kubejs").size());
        var broken = new BranchCompatibility("26.4");
        CompatibilitySnapshot.schema(broken, "action", JsonParser.parseString(
            basic.replace("origins:give", "origins:heal")).getAsJsonObject());
        assertTrue(BranchCompatibility.compare(List.of(script, broken)).getFirst().contains("<fallback>"));
        assertThrows(IllegalArgumentException.class, () -> CompatibilitySnapshot.verbs(plain,
            List.of("[action] (1)", "neoorigins:kubejs_callback")));
    }

    @Test
    void typelessItemConditionAndDescriptionFieldsStayInTheContract() {
        String schema = """
            {"properties":{"type":{}},"oneOf":[
                {"not":{"required":["type"]},"properties":{"id":{"type":"string","description":"prose"}}},
                {"$comment":"power","properties":{"type":{"const":"power"},"description":{"type":"string"}}}
            ]}
            """;
        var a = new BranchCompatibility("1.21.1");
        var b = new BranchCompatibility("26.4");
        CompatibilitySnapshot.schema(a, "item_condition", JsonParser.parseString(schema).getAsJsonObject());
        CompatibilitySnapshot.schema(b, "item_condition", JsonParser.parseString(
            schema.replace("prose", "other")).getAsJsonObject());
        assertEquals(a.sections(), b.sections());
        var fields = a.section("schema.item_condition");
        assertTrue(fields.get("<typeless>").contains("\"id\""));
        assertTrue(fields.get("power").contains("\"description\""));
    }

    @Test
    void independentChecksCatchUniformDriftAndMissingSections() {
        var report = new BranchCompatibility("26.3");
        report.put("aliases", "origins:a", "neoorigins:b");
        var contract = new Properties();
        contract.putAll(report.fingerprints());
        assertTrue(report.verify(contract).isEmpty());
        report.section("aliases").put("origins:a", "neoorigins:c");
        assertFalse(report.verify(contract).isEmpty());
        report.sections().clear();
        assertFalse(report.verify(contract).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new BranchCompatibility("other"));
    }

    @Test
    void everyLaneUsesTheSameReviewedContract() {
        var script = new BranchCompatibility("1.21.1");
        var other = new BranchCompatibility("26.2");
        var contract = new Properties();
        script.put("kubejs", "example", "");
        contract.putAll(script.fingerprints());
        assertFalse(new BranchCompatibility("26.1").verify(contract).isEmpty());
        assertTrue(other.verify(contract).isEmpty());
        other.put("kubejs", "example", "");
        assertFalse(other.verify(contract).isEmpty());
    }

    @Test
    void rejectsMissingEmptyOrMislabeledReports(@TempDir Path dir) throws IOException {
        assertThrows(IOException.class, () -> BranchCompatibility.read(dir, "26.3"));
        Path file = dir.resolve("26.3.json");
        Files.writeString(file, "{\"lane\":\"26.3\",\"sections\":{}}");
        assertThrows(IllegalArgumentException.class, () -> BranchCompatibility.read(dir, "26.3"));
        Files.writeString(file, "{\"lane\":\"26.4\",\"sections\":{\"aliases\":{}}}");
        assertThrows(IllegalArgumentException.class, () -> BranchCompatibility.read(dir, "26.3"));
    }

    @Test
    void patchVersionsUseTheirDeclaredCompatibilityLane() {
        assertEquals("26.4", BranchCompatibility.laneFor("26.4.1"));
        assertEquals("26.4", BranchCompatibility.laneFor("26.4"));
        assertEquals("26.1", BranchCompatibility.laneFor("26.1.2"));
        assertEquals("26.4.10", BranchCompatibility.laneFor("26.4.10"));
    }
}
