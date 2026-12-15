package com.cyberday1.neoorigins.data;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.power.builtin.ResourcePower;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code "hidden": true} on a {@code neoorigins:resource} hides its HUD bar as
 * well as its origin-menu row. The loader stripped {@code hidden} before the
 * resource codec read it, so the bar still synced and drew.
 */
class ResourceHiddenLoadPathTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** One power body through the loader's own metadata and typed-config path. */
    private static PowerHolder<?> load(String body) {
        Identifier id = Identifier.fromNamespaceAndPath("hiddentest", "bar");
        Map<Identifier, PowerHolder<?>> target = new HashMap<>();
        PowerDataManager.INSTANCE.decodeEmbedded(id, JsonParser.parseString(body).getAsJsonObject(), target);
        PowerHolder<?> holder = target.get(id);
        assertNotNull(holder, "the power did not load");
        return holder;
    }

    private static boolean barHidden(PowerHolder<?> holder) {
        return ((ResourcePower.Config) holder.config()).hidden();
    }

    @Test
    void hiddenOnAResourceHidesTheBarAndTheMenuRow() {
        PowerHolder<?> holder = load("{\"type\": \"neoorigins:resource\", \"max\": 10, \"hidden\": true}");
        assertTrue(holder.hidden(), "the origin menu row should be hidden");
        assertTrue(barHidden(holder), "the HUD bar should be hidden");
    }

    @Test
    void shouldRenderTrueKeepsTheBarOfAHiddenResource() {
        PowerHolder<?> holder = load(
            "{\"type\": \"neoorigins:resource\", \"max\": 10, \"hidden\": true, \"hud_render\": {\"should_render\": true}}");
        assertTrue(holder.hidden(), "the origin menu row should stay hidden");
        assertFalse(barHidden(holder), "should_render: true should keep the bar");
    }

    @Test
    void aResourceWithoutHiddenShowsBoth() {
        PowerHolder<?> holder = load("{\"type\": \"neoorigins:resource\", \"max\": 10}");
        assertFalse(holder.hidden());
        assertFalse(barHidden(holder));
    }

    @Test
    void hiddenStillHidesAnotherTypeFromTheMenu() {
        assertTrue(load("{\"type\": \"neoorigins:variable\", \"start\": 3, \"hidden\": true}").hidden());
    }
}
