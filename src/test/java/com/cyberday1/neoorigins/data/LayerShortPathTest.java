package com.cyberday1.neoorigins.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.InactiveProfiler;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Layer files under the short {@code data/<ns>/origin_layers/} path load for every namespace (#126). */
class LayerShortPathTest {

    private static final String NATIVE = "origins/origin_layers";
    private static final String SHORT = "origin_layers";

    @Test
    void aNeooriginsLayerFileUnderTheShortPathMergesIntoTheMainLayer() {
        assertEquals(JsonParser.parseString("[\"neoorigins:human\", \"mypack:elf\"]"),
            originLayer("neoorigins:origin_layers/origin.json"));
    }

    /** The path that always worked, as the control. */
    @Test
    void anOriginsLayerFileUnderTheShortPathStillMerges() {
        assertEquals(JsonParser.parseString("[\"neoorigins:human\", \"mypack:elf\"]"),
            originLayer("origins:origin_layers/origin.json"));
    }

    @Test
    void additionsKeepTheExactPickerAndOnlyAppendMembers() {
        ResourceManager rm = Mockito.mock(ResourceManager.class);
        var base = "{\"origins\":[\"neoorigins:human\"],\"name\":\"Profession\",\"order\":8,\"standalone\":true}";
        Mockito.when(rm.listResourceStacks(Mockito.eq(SHORT), Mockito.any())).thenReturn(Map.of(
            Identifier.parse("example:origin_layers/profession.json"), List.of(file(base)),
            Identifier.parse("other:origin_layers/profession.json"), List.of(file(base)),
            Identifier.parse("neoorigins:origin_layers/class.json"), List.of(file(base)),
            Identifier.parse("example:origin_layers/class.json"), List.of(file(base))));
        var extra = """
            {"origins":["neoorigins:human","bad ID",{}, "demo:smith"],"replace":true,"order":99}
            """;
        Mockito.when(rm.listResourceStacks(Mockito.eq("origins/layer_additions"), Mockito.any())).thenReturn(Map.of(
            Identifier.parse("example:origins/layer_additions/profession.json"), List.of(file(extra), file(extra)),
            Identifier.parse("example:origins/layer_additions/class.json"), List.of(file(extra)),
            Identifier.parse("neoorigins:origins/layer_additions/class.json"), List.of(file("{\"origins\":[\"demo:knight\"]}")),
            Identifier.parse("lost:origins/layer_additions/class.json"), List.of(file(extra))));
        var layers = new LayerDataManager().prepare(rm, InactiveProfiler.INSTANCE);
        assertEquals(4, layers.size());
        for (String path : List.of("example:profession", "example:class")) {
            var layer = layers.get(Identifier.parse(path));
            assertEquals(8, layer.get("order").getAsInt());
            assertEquals("Profession", layer.get("name").getAsString());
            assertEquals(JsonParser.parseString("[\"neoorigins:human\",\"demo:smith\"]"), layer.get("origins"));
        }
        assertEquals(JsonParser.parseString(base), layers.get(Identifier.parse("other:profession")));
        assertEquals(JsonParser.parseString("[\"neoorigins:human\",\"demo:knight\"]"),
            layers.get(Identifier.parse("neoorigins:class")).get("origins"));
    }

    private static com.google.gson.JsonElement originLayer(String shortFile) {
        ResourceManager rm = Mockito.mock(ResourceManager.class);
        Mockito.when(rm.listResourceStacks(Mockito.eq(NATIVE), Mockito.any())).thenReturn(Map.of(
            Identifier.parse("neoorigins:origins/origin_layers/origin.json"),
            List.of(file("{\"origins\": [\"neoorigins:human\"]}"))));
        Mockito.when(rm.listResourceStacks(Mockito.eq(SHORT), Mockito.any())).thenReturn(Map.of(
            Identifier.parse(shortFile), List.of(file("{\"origins\": [\"mypack:elf\"]}"))));
        Map<Identifier, JsonObject> layers =
            new LayerDataManager().prepare(rm, InactiveProfiler.INSTANCE);
        return layers.get(Identifier.parse("neoorigins:origin")).get("origins");
    }

    private static Resource file(String json) {
        return new Resource(Mockito.mock(PackResources.class),
            () -> new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }
}
