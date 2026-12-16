package com.cyberday1.neoorigins.data;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PowerFileReaderTest {
    @Test
    void bothListenersPreferTheLongPathAndKeepIndependentLegacyBodies() {
        ResourceManager resources = mock(ResourceManager.class);
        var current = file("neoorigins:nothing");
        var legacy = file("apugli:action_on_jump");
        when(resources.listResources(eq("origins/powers"), any())).thenReturn(Map.of(
            ResourceLocation.parse("old:origins/powers/conflict.json"), current,
            ResourceLocation.parse("neoorigins:origins/powers/own.json"), current));
        when(resources.listResources(eq("powers"), any())).thenReturn(Map.of(
            ResourceLocation.parse("old:powers/conflict.json"), legacy,
            ResourceLocation.parse("old:powers/nested/leap.json"), legacy,
            ResourceLocation.parse("neoorigins:powers/short.json"), legacy));

        var nativeRead = PowerFileReader.NATIVE.read(resources);
        var compatRead = PowerFileReader.COMPAT.read(resources);
        var leap = ResourceLocation.parse("old:nested/leap");
        for (var result : java.util.List.of(nativeRead, compatRead)) {
            assertEquals("neoorigins:nothing", result.get(ResourceLocation.parse("old:conflict"))
                .getAsJsonObject().get("type").getAsString());
            assertTrue(result.containsKey(ResourceLocation.parse("neoorigins:own")));
            assertEquals("apugli:action_on_jump", result.get(leap).getAsJsonObject().get("type").getAsString());
        }
        assertNotSame(nativeRead.get(leap), compatRead.get(leap));
        assertTrue(nativeRead.containsKey(ResourceLocation.parse("neoorigins:short")));
        assertFalse(compatRead.containsKey(ResourceLocation.parse("neoorigins:short")));
    }

    private static Resource file(String type) {
        byte[] json = ("{\"type\":\"" + type + "\"}").getBytes(StandardCharsets.UTF_8);
        return new Resource(mock(PackResources.class), () -> new ByteArrayInputStream(json));
    }
}
