package com.cyberday1.neoorigins.data;

import com.cyberday1.neoorigins.api.origin.OriginLayer;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.profiling.InactiveProfiler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * One unparseable origin id in a layer costs that entry, not the layer. A web
 * export with a path of {@code Wizard} used to empty the whole origin picker.
 */
class LayerInvalidMemberTest {

    private static final List<String> BAD = List.of(
        "neoorigins:Wizard", "neoorigins:wizard ", "neoorigins:naïve");

    private static Map<ResourceLocation, JsonObject> shipped;

    @BeforeAll
    static void boot() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        shipped = new HashMap<>();
        Path dir = RealDatapack.projectPath("src/main/resources/data/neoorigins/origins/origin_layers");
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String name = p.getFileName().toString().replace(".json", "");
                shipped.put(ResourceLocation.fromNamespaceAndPath("neoorigins", name),
                    JsonParser.parseString(Files.readString(p)).getAsJsonObject());
            }
        }
    }

    private static LayerDataManager load(Map<ResourceLocation, JsonObject> json) {
        Map<ResourceLocation, JsonObject> copy = new HashMap<>();
        json.forEach((k, v) -> copy.put(k, v.deepCopy()));
        LayerDataManager m = new LayerDataManager();
        m.apply(copy, null, InactiveProfiler.INSTANCE);
        return m;
    }

    @Test
    void aBadEntryFromAnAddonCostsOnlyThatEntry() {
        for (String layerPath : List.of("origin", "class")) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("neoorigins", layerPath);
            List<ResourceLocation> before = load(shipped).getLayer(id).getAvailableOriginIds();
            assertTrue(before.size() > 10, layerPath + " baseline too small: " + before.size());

            Map<ResourceLocation, JsonObject> withAddon = new HashMap<>(shipped);
            JsonObject merged = shipped.get(id).deepCopy();
            for (String bad : BAD) {
                // the web exporter's layer-extension shape, merged as prepare() merges it
                LayerDataManager.mergeOrigins(merged, JsonParser.parseString(
                    "{\"replace\":false,\"origins\":[\"" + bad + "\"]}").getAsJsonObject());
            }
            LayerDataManager.mergeOrigins(merged, JsonParser.parseString(
                "{\"origins\":[{\"origin\":\"Bad Id\",\"condition\":{}},\"neoorigins:fine_addon\"]}")
                .getAsJsonObject());
            withAddon.put(id, merged);

            OriginLayer layer = load(withAddon).getLayer(id);
            assertNotNull(layer, "layer " + id + " was dropped");
            List<ResourceLocation> after = layer.getAvailableOriginIds();
            assertTrue(after.containsAll(before), "lost shipped members of " + id);
            assertTrue(after.contains(ResourceLocation.fromNamespaceAndPath("neoorigins", "fine_addon")));
            assertEquals(before.size() + 1, after.size(), "only the valid addon entry should join");
        }
    }

    private static final String ELF = "{\"type\":\"origins:origin\",\"layer\":\"origins:origin\",\"origin\":\"mypack:elf\"}";
    private static final String BAD_LAYER = "{\"type\":\"origins:origin\",\"layer\":\"My Pack:origin\",\"origin\":\"mypack:elf\"}";
    private static final String BAD_ORIGIN = "{\"type\":\"origins:origin\",\"origin\":\"mypack:Elf\"}";

    /** The entry goes, the rest of the layer stays, and the gated origin never turns unconditional (#126). */
    @ParameterizedTest
    @ValueSource(strings = {
        BAD_LAYER,
        BAD_ORIGIN,
        "{\"type\":\"origins:origin\",\"layer\":[],\"origin\":\"mypack:elf\"}",
        "{\"type\":\"origins:and\",\"conditions\":[" + BAD_ORIGIN + "]}",
        "{\"type\":\"origins:and\",\"conditions\":[" + ELF + "," + BAD_LAYER + "]}",
        "{\"type\":\"origins:or\",\"conditions\":[" + BAD_ORIGIN + "," + ELF + "]}",
        "{\"type\":\"origins:or\",\"conditions\":[" + ELF + ",{\"type\":\"origins:and\",\"conditions\":[" + BAD_ORIGIN + "]}]}",
    })
    void aBadIdInAConditionCostsOnlyThatEntry(String condition) {
        OriginLayer layer = load(Map.of(SUBRACE, subraces(condition))).getLayer(SUBRACE);
        assertNotNull(layer, "the layer was dropped");
        assertEquals(List.of(id("mypack:plain"), id("mypack:wood_elf")), layer.getAvailableOriginIds());
        assertEquals(List.of(id("mypack:plain")), layer.getAvailableOriginIds(Map.of()),
            "the valid condition must still gate its own entry");

        // The client decodes a synced layer through the same codec.
        JsonObject synced = subraces(condition);
        synced.addProperty("id", SUBRACE.toString());
        OriginLayer client = OriginLayer.CODEC.parse(JsonOps.INSTANCE, synced)
            .resultOrPartial(err -> { }).orElseThrow();
        assertEquals(layer.origins(), client.origins());
    }

    @Test
    void validConditionsSurviveTheSyncRoundTrip() {
        OriginLayer layer = load(Map.of(SUBRACE, subraces(
            "{\"type\":\"origins:or\",\"conditions\":[" + ELF + "]}"))).getLayer(SUBRACE);
        assertEquals(3, layer.origins().size());
        var json = OriginLayer.CODEC.encodeStart(JsonOps.INSTANCE, layer).getOrThrow();
        assertEquals(layer.origins(), OriginLayer.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().origins());
    }

    private static final ResourceLocation SUBRACE = id("mypack:subrace");

    private static ResourceLocation id(String s) {
        return ResourceLocation.parse(s);
    }

    private static JsonObject subraces(String condition) {
        return JsonParser.parseString("{\"name\":\"Subrace\",\"origins\":[\"mypack:plain\","
            + "{\"origin\":\"mypack:gated\",\"condition\":" + condition + "},"
            + "{\"origin\":\"mypack:wood_elf\",\"condition\":" + ELF + "}]}").getAsJsonObject();
    }

    @Test
    void theShippedLayersStillLoadUnchanged() {
        LayerDataManager m = load(shipped);
        assertEquals(shipped.size(), m.getLayers().size());
        for (ResourceLocation id : shipped.keySet()) {
            assertFalse(m.getLayer(id).getAvailableOriginIds().isEmpty(), id + " empty");
        }
    }
}
