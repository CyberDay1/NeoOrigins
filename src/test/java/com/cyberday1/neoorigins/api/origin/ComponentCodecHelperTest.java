package com.cyberday1.neoorigins.api.origin;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** Origin and layer text is encoded on the server and must be translated on the client (#189). */
class ComponentCodecHelperTest {

    // A key the test JVM can resolve, as a dedicated server resolves ours to English.
    private static final String KEY = "gui.yes";

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Component parse(JsonElement json) {
        return ComponentCodecHelper.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
    }

    private static Component sync(Component component) {
        return parse(ComponentCodecHelper.CODEC.encodeStart(JsonOps.INSTANCE, component).getOrThrow());
    }

    private static String key(Component component) {
        return assertInstanceOf(TranslatableContents.class, component.getContents()).getKey();
    }

    @Test
    void translationKeysSurviveTheTrip() {
        assertNotEquals(KEY, Component.translatable(KEY).getString(), "the server can resolve this key");

        assertEquals(KEY, key(sync(parse(JsonParser.parseString("\"" + KEY + "\"")))));
        assertEquals(KEY, key(sync(parse(JsonParser.parseString("{\"translate\":\"" + KEY + "\"}")))));
    }

    @Test
    void literalTextIsNeverReadBackAsAKey() {
        for (String text : new String[] {KEY, "Moon Elf", "50% faster", ""}) {
            Component literal = Component.literal(text);
            assertEquals(literal, sync(literal));
        }
    }

    @Test
    void stylesAndSiblingsAreKept() {
        Component styled = Component.translatable(KEY).withStyle(ChatFormatting.GOLD)
            .append(Component.literal(" (custom)"));
        assertEquals(styled, sync(styled));
    }
}
