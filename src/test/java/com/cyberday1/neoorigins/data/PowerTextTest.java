package com.cyberday1.neoorigins.data;

import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PowerTextTest {
    @Test
    void stringAndTranslateFormsAreKeys() {
        JsonObject power = new JsonObject();
        power.addProperty("name", "example.power");
        JsonObject translated = new JsonObject();
        translated.addProperty("translate", "example.power");
        power.add("description", translated);
        Component key = Component.translatable("example.power");
        assertEquals(key, PowerText.read(power, "name"));
        assertEquals(key, PowerText.read(power, "description"));
    }

    @Test
    void literalWinsOverTranslateAndMissingFieldsStayEmpty() {
        JsonObject power = new JsonObject();
        JsonObject both = new JsonObject();
        both.addProperty("translate", "key");
        both.addProperty("text", "Name");
        power.add("name", both);
        assertEquals(Component.literal("Name"), PowerText.read(power, "name"));
        assertEquals(Component.empty(), PowerText.read(power, "description"));
        power.add("name", new JsonObject());
        assertEquals(Component.empty(), PowerText.read(power, "name"));
    }
}
