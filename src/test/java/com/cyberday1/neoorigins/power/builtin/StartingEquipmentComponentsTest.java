package com.cyberday1.neoorigins.power.builtin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StartingEquipmentComponentsTest {
    @Test
    void existingSnbtRoundTripsVerbatim() {
        String snbt = "{'minecraft:custom_data':{score:12b}}";
        var json = new JsonObject();
        json.addProperty("grant_id", "test");
        json.addProperty("components", snbt);
        var codec = StartingEquipmentPower.Config.CODEC;
        var config = codec.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(snbt, config.components());
        var encoded = codec.encodeStart(JsonOps.INSTANCE, config).getOrThrow();
        assertEquals(snbt, encoded.getAsJsonObject().get("components").getAsString());
    }

    @Test
    void componentMapWorksAtRootAndInsideStacksWithoutChangingInput() {
        var name = JsonParser.parseString("{\"text\":\"Zombane\",\"bold\":true}");
        var patch = new JsonObject();
        patch.addProperty("minecraft:custom_name", name.toString());
        patch.addProperty("minecraft:damage", 7);
        var json = JsonParser.parseString("""
            {"grant_id":"test","item":"minecraft:iron_sword",
             "stacks":[{"item":"minecraft:iron_sword"}]}
            """).getAsJsonObject();
        json.add("components", patch);
        json.getAsJsonArray("stacks").get(0).getAsJsonObject().add("components", patch);
        var before = json.deepCopy();
        var config = StartingEquipmentPower.Config.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(before, json);
        assertEquals(config.components(), config.stacks().getFirst().components());
        var result = JsonParser.parseString(config.components()).getAsJsonObject();
        assertEquals(7, result.get("minecraft:damage").getAsInt());
        assertEquals(name.toString(), result.get("minecraft:custom_name").getAsString());
    }

    @Test
    void missingComponentsAndPlainNamesKeepTheirMeaning() {
        var codec = StartingEquipmentPower.StackEntry.CODEC;
        var json = new JsonObject();
        json.addProperty("item", "minecraft:iron_sword");
        assertEquals("", codec.parse(JsonOps.INSTANCE, json).getOrThrow().components());
        var patch = new JsonObject();
        patch.addProperty("minecraft:custom_name", "{rare} Sword");
        json.add("components", patch);
        var stack = codec.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(patch, JsonParser.parseString(stack.components()));
    }
}
