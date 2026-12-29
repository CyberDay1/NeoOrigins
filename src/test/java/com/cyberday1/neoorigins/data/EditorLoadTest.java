package com.cyberday1.neoorigins.data;

import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.service.MobOriginSpawnEggService;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EditorLoadTest {
    @BeforeAll static void bootstrap() { RealDatapack.load(); }

    @Test
    void webZipLabelsMatchTheNativeSchemaAndLegacyComponentsStillLoad() {
        // Keep these four native bodies in sync with the web export ZIP test.
        assertFalse(OriginDataManager.isOriginFile(ResourceLocation.parse("example:origins/layer_additions/class.json")));
        var files = new LinkedHashMap<ResourceLocation, JsonElement>();
        var empty = ResourceLocation.parse("demo:sky_owl");
        var name = ResourceLocation.parse("demo:name");
        var desc = ResourceLocation.parse("demo:description");
        var both = ResourceLocation.parse("demo:both");
        var legacy = ResourceLocation.parse("demo:legacy");
        files.put(empty, JsonParser.parseString("{\"powers\":[]}"));
        files.put(name, JsonParser.parseString("{\"name\":\"Owl\",\"powers\":[]}"));
        files.put(desc, JsonParser.parseString("{\"description\":\"Flies\",\"powers\":[]}"));
        files.put(both, JsonParser.parseString("{\"name\":\"Owl\",\"description\":\"Flies\",\"powers\":[]}"));
        files.put(legacy, JsonParser.parseString("""
            {"name":{"text":"Old Owl"},"description":{"text":"Still flies"},"impact":2,"powers":[]}"""));
        var manager = new OriginDataManager();
        manager.apply(files, null, InactiveProfiler.INSTANCE);
        var origin = manager.getOrigin(empty);
        assertNotNull(origin);
        assertEquals("Sky Owl", origin.name().getString());
        assertEquals("", origin.description().getString());
        assertEquals("origins.demo.sky_owl.name", ((TranslatableContents) origin.name().getContents()).getKey());
        assertEquals("origins.demo.sky_owl.description",
            ((TranslatableContents) origin.description().getContents()).getKey());
        assertEquals("Owl", manager.getOrigin(name).name().getString());
        assertEquals("", manager.getOrigin(name).description().getString());
        assertEquals("Description", manager.getOrigin(desc).name().getString());
        assertEquals("Flies", manager.getOrigin(desc).description().getString());
        assertEquals("Owl", manager.getOrigin(both).name().getString());
        assertEquals("Flies", manager.getOrigin(both).description().getString());
        assertEquals("Old Owl", manager.getOrigin(legacy).name().getString());
        assertEquals("Still flies", manager.getOrigin(legacy).description().getString());
    }

    @Test
    void anImportedMobWithOmittedWeightAndRollsStaysInactive() {
        var id = ResourceLocation.parse("demo:night_wolf");
        var manager = new MobOriginDataManager();
        manager.apply(Map.of(id, JsonParser.parseString("""
            {
              "name": {"text": "Night Wolf"}, "target": {"entity_type": "minecraft:wolf"},
              "spawn_rules": {"time_of_day": "night"}, "powers": [],
              "drops": {"strategy": "weighted_pool", "entries": [{"item": "minecraft:diamond"}]}
            }
            """)), null, InactiveProfiler.INSTANCE);
        var mob = manager.getMobOrigin(id);
        assertNotNull(mob);
        assertEquals(0.0, mob.spawnRules().weight());
        assertEquals(0, mob.dropRules().poolRolls());
        assertEquals(1, mob.dropRules().entries().size());
    }

    @Test
    void anEggRequiresTheSavedOriginToBeLive() throws Exception {
        var id = ResourceLocation.parse("neoorigins_custom:test_wolf");
        var manager = MobOriginDataManager.INSTANCE;
        var field = MobOriginDataManager.class.getDeclaredField("mobOrigins");
        field.setAccessible(true);
        var old = manager.getMobOrigins();
        var missing = MobOriginSpawnEggService.buildEgg(id, null, 1);
        assertFalse(missing.ok());
        assertTrue(missing.error().contains("Apply"));
        try {
            manager.apply(Map.of(id, JsonParser.parseString("""
                {"name":"Wolf","target":{"entity_type":"minecraft:wolf"},"powers":[]}""")),
                null, InactiveProfiler.INSTANCE);
            assertNotNull(manager.getMobOrigin(id));
            var result = MobOriginSpawnEggService.buildEgg(id, null, 1);
            assertTrue(result.ok(), result.error());
            assertEquals(Items.WOLF_SPAWN_EGG, result.stack().getItem());
        } finally {
            field.set(manager, old);
        }
    }
}
