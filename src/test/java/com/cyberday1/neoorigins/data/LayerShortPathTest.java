package com.cyberday1.neoorigins.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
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

    private static com.google.gson.JsonElement originLayer(String shortFile) {
        ResourceManager rm = Mockito.mock(ResourceManager.class);
        Mockito.when(rm.listResourceStacks(Mockito.eq(NATIVE), Mockito.any())).thenReturn(Map.of(
            ResourceLocation.parse("neoorigins:origins/origin_layers/origin.json"),
            List.of(file("{\"origins\": [\"neoorigins:human\"]}"))));
        Mockito.when(rm.listResourceStacks(Mockito.eq(SHORT), Mockito.any())).thenReturn(Map.of(
            ResourceLocation.parse(shortFile), List.of(file("{\"origins\": [\"mypack:elf\"]}"))));
        Map<ResourceLocation, JsonObject> layers =
            new LayerDataManager().prepare(rm, InactiveProfiler.INSTANCE);
        return layers.get(ResourceLocation.parse("neoorigins:origin")).get("origins");
    }

    private static Resource file(String json) {
        return new Resource(Mockito.mock(PackResources.class),
            () -> new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }
}
