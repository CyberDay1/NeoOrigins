package com.cyberday1.neoorigins.data;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OriginFileReaderTest {
    private final PackResources provider = mock(PackResources.class);
    private final Map<ResourceLocation, Resource> files = new LinkedHashMap<>();
    private final ResourceManager manager = mock(ResourceManager.class);

    OriginFileReaderTest() {
        when(manager.listResources(eq("origins"), any())).thenAnswer(call -> {
            java.util.function.Predicate<ResourceLocation> filter = call.getArgument(1);
            var listed = new LinkedHashMap<ResourceLocation, Resource>();
            files.forEach((id, resource) -> {
                if (filter.test(id)) listed.put(id, resource);
            });
            return listed;
        });
    }

    private static ResourceLocation id(String name) {
        return ResourceLocation.parse(name);
    }

    private void add(String name, String json) {
        files.put(id(name), new Resource(provider, () ->
            new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void nativeWinsWhenFlatIsListedFirstAndOldNestedReferencesAreIndependent() {
        var opens = new AtomicInteger();
        files.put(id("old:origins/wing.json"), new Resource(provider, () -> {
            throw new AssertionError("shadowed origin was opened");
        }));
        files.put(id("old:origins/origins/wing.json"), new Resource(provider, () -> {
            opens.incrementAndGet();
            return new ByteArrayInputStream("{\"powers\":[1]}".getBytes(StandardCharsets.UTF_8));
        }));
        var result = new OriginDataManager().prepare(manager, null);
        assertEquals(1, opens.get());
        var body = result.get(id("old:wing")).getAsJsonObject();
        var alias = result.get(id("old:origins/wing")).getAsJsonObject();
        body.getAsJsonArray("powers").add(2);
        assertEquals(1, alias.getAsJsonArray("powers").size());
        verify(manager).listResources(eq("origins"), any());
    }

    @Test
    void invalidNativeFallsBackAndNextReloadSeesEdits() {
        add("old:origins/origins/wing.json", "{");
        add("old:origins/wing.json", "1");
        var loader = new OriginDataManager();
        var first = loader.prepare(manager, null);
        assertEquals(1, first.get(id("old:wing")).getAsInt());
        assertFalse(first.containsKey(id("old:origins/wing")));
        add("old:origins/origins/wing.json", "2");
        assertEquals(2, loader.prepare(manager, null).get(id("old:wing")).getAsInt());
    }

    @Test
    void classicWinsReservedKeyAndBuiltinsKeepOnlyTheirNativeIds() {
        add("old:origins/classic_origins/test.json", "1");
        add("old:origins/origins/classic_origins/test.json", "2");
        add("neoorigins:origins/origins/test.json", "3");
        add("neoorigins:origins/classic_origins/test.json", "4");
        var result = new OriginDataManager().prepare(manager, null);
        assertEquals(1, result.get(id("old:classic_origins/test")).getAsInt());
        assertEquals(2, result.get(id("old:origins/classic_origins/test")).getAsInt());
        assertEquals(3, result.get(id("neoorigins:test")).getAsInt());
        assertEquals(4, result.get(id("neoorigins:classic_origins/test")).getAsInt());
        assertFalse(result.containsKey(id("neoorigins:origins/test")));
    }

    @Test
    void selectorExcludesSiblingFoldersButKeepsSimilarNamesAndNestedIds() {
        for (String folder : java.util.List.of("powers", "origin_layers", "mob_origins")) {
            assertFalse(OriginDataManager.isOriginFile(id("old:origins/" + folder + "/a.json")));
            assertTrue(OriginDataManager.isOriginFile(id("old:origins/" + folder + "_extra/a.json")));
        }
        assertFalse(OriginDataManager.isOriginFile(id("old:origins/test.json.mcmeta")));
        assertFalse(OriginDataManager.isOriginFile(id("neoorigins:origins/flat.json")));
        assertTrue(OriginDataManager.isOriginFile(id("old:origins/flat.json")));
        assertTrue(OriginDataManager.isOriginFile(id("old:origins/origins/powers/nested.json")));
    }

    @Test
    void singularFoldersKeepOldAliasesAndPreferExistingOrigins() {
        add("old:origins/origin/fox.json", "{\"powers\":[]}");
        add("old:origins/origin/bear.json", "{\"powers\":[]}");
        add("old:origins/bear.json", "{\"powers\":[\"old:strength\"]}");
        add("old:origins/power/jump.json", "{\"type\":\"origins:attribute_modifier\"}");
        add("old:origins/power/hero.json", "{\"powers\":[]}");
        add("old:origins/layer/foo.json", "{\"origins\":[\"old:fox\"]}");
        var result = new OriginDataManager().prepare(manager, null);
        assertNotSame(result.get(id("old:fox")), result.get(id("old:origin/fox")));
        assertTrue(result.containsKey(id("old:fox")));
        assertTrue(result.containsKey(id("old:origin/fox")));
        assertEquals(1, result.get(id("old:bear")).getAsJsonObject().getAsJsonArray("powers").size());
        assertTrue(result.containsKey(id("old:power/hero")));
        assertFalse(result.containsKey(id("old:power/jump")));
        assertFalse(result.containsKey(id("old:layer/foo")));
    }

    @Test
    void singularLayersCanFillAGapWithoutAppendingToExistingLayers() {
        add("old:origins/origin_layers/kin.json", "{\"origins\":[\"old:bear\"]}");
        add("old:origins/layer/kin.json", "{\"origins\":[\"old:fox\"]}");
        add("old:origins/layer/gift.json", "{\"origins\":[\"old:eagle\"]}");
        when(manager.listResourceStacks(eq("origins/origin_layers"), any())).thenReturn(Map.of(
            id("old:origins/origin_layers/kin.json"), java.util.List.of(files.get(id("old:origins/origin_layers/kin.json")))));
        when(manager.listResourceStacks(eq("origins/layer"), any())).thenReturn(Map.of(
            id("old:origins/layer/kin.json"), java.util.List.of(files.get(id("old:origins/layer/kin.json"))),
            id("old:origins/layer/gift.json"), java.util.List.of(files.get(id("old:origins/layer/gift.json")))));
        var result = LayerDataManager.INSTANCE.prepare(manager, null);
        assertEquals(1, result.get(id("old:kin")).getAsJsonArray("origins").size());
        assertEquals("old:bear", result.get(id("old:kin")).getAsJsonArray("origins").get(0).getAsString());
        assertTrue(result.containsKey(id("old:gift")));
    }
}
