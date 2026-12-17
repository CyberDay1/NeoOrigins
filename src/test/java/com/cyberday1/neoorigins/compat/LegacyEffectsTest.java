package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.client.ClientPlayerPowers;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacyEffectsTest {
    private static JsonObject json(String value) { return JsonParser.parseString(value).getAsJsonObject(); }
    private static ResourceLocation id(String path) { return ResourceLocation.parse("test:" + path); }

    @Test
    void orderedBaseAndTotalModifiersCombineAcrossBothKeys() {
        var modifiers = InsomniaModifiers.parse(json("""
            {"modifiers":[{"operation":"multiply_total_multiplicative","value":0.5},
                          {"operation":"multiply_base_additive","value":-0.25}],
             "modifier":[{"operation":"multiply_base_additive","value":-0.25}]}
            """));
        assertEquals(90000, InsomniaModifiers.apply(modifiers, 120000, null));
        var adjusted = InsomniaModifiers.parse(json("""
            {"modifier":{"operation":"add_value","value":10,
                         "modifier":{"operation":"multiply_total_multiplicative","value":1}},
             "modifiers":[{"operation":"max_total","value":45},{"operation":"min_base","value":40}]}
            """));
        assertEquals(40, InsomniaModifiers.apply(adjusted, 10, null));
        assertEquals(45, InsomniaModifiers.apply(adjusted, 30, null));
    }

    @Test
    void combiningPowersDoesNotPrematurelyDenySpawnsAndRepeatGrantsAreIdempotent() {
        var player = mock(ServerPlayer.class);
        var uuid = UUID.randomUUID();
        when(player.getUUID()).thenReturn(uuid);
        var zero = OriginsCompatPowerLoader.compileForTest(id("zero"), "origins:modify_insomnia_ticks", json("""
            {"modifier":{"operation":"multiply_base_additive","value":-1}}
            """));
        var reset = OriginsCompatPowerLoader.compileForTest(id("reset"), "apace:modify_insomnia_ticks", json("""
            {"modifiers":[{"operation":"set_total","value":96000}]}
            """));
        try {
            zero.onGranted().accept(player);
            zero.onGranted().accept(player);
            assertTrue(InsomniaModifiers.denySingleZero(player));
            reset.onGranted().accept(player);
            assertFalse(InsomniaModifiers.denySingleZero(player));
            assertEquals(96000, InsomniaModifiers.ticks(player, 140000));
            reset.onRevoked().accept(player);
            assertEquals(0, InsomniaModifiers.ticks(player, 140000));
            zero.onRevoked().accept(player);
            assertEquals(140000, InsomniaModifiers.ticks(player, 140000));
        } finally {
            CompatPlayerState.removePlayer(uuid);
        }
    }

    @Test
    void liveResourceValuesAreReadWhenSampledAndNestedBeforeApplication() {
        var player = mock(ServerPlayer.class);
        var state = new CompatAttachments.ResourceState();
        when(player.getData(CompatAttachments.resourceState())).thenReturn(state);
        var modifiers = InsomniaModifiers.parse(json("""
            {"modifier":{"operation":"add_base_early","resource":"test:debt",
                         "modifier":{"operation":"multiply_total_multiplicative","value":-0.5}}}
            """));
        state.set("test:debt", 12000);
        assertEquals(126000, InsomniaModifiers.apply(modifiers, 120000, player));
        state.set("test:debt", 4000);
        assertEquals(122000, InsomniaModifiers.apply(modifiers, 120000, player));
    }

    @Test
    void invalidModifiersNeverCompileAsFreeImmunity() {
        for (String bad : List.of("{}", "[]", "{\"operation\":\"unknown\",\"value\":-1}",
                "{\"operation\":\"set_total\",\"value\":\"bad\"}", "{\"operation\":\"addition\"}")) {
            assertThrows(RuntimeException.class, () -> InsomniaModifiers.parse(json("{\"modifier\":" + bad + "}")));
        }
        assertThrows(RuntimeException.class, () -> OriginsCompatPowerLoader.compileForTest(
            id("bad"), "origins:modify_insomnia_ticks", json("""
                {"modifier":{"operation":"set_total","value":0},"condition":{"not_type":"bad"}}
                """)));
    }

    @Test
    void regexIsCompiledAtLoadTimeAndMatchesFullIdNamespaceOrPath() {
        var rules = ApoliLoot.mappings(json("""
            {"replace":{"test:entities/.*":"pack:double","minecraft":"pack:other","blocks/stone":"pack:stone"}}
            """));
        assertTrue(rules.get(0).matches(id("entities/cow")));
        assertFalse(rules.get(0).matches(id("elsewhere/entities/cow")));
        assertTrue(rules.get(1).matches(ResourceLocation.parse("minecraft:fishing")));
        assertTrue(rules.get(2).matches(id("blocks/stone")));
        assertThrows(IllegalArgumentException.class, () -> ApoliLoot.mappings(json("""
            {"replace":{"[":"pack:double"}}
            """)));
        assertThrows(IllegalArgumentException.class, () -> ApoliLoot.mappings(json("{\"replace\":{}}")));
    }

    @Test
    void unknownLootFiltersCannotWidenToAllDrops() {
        for (var field : List.of("item_condition", "bientity_condition", "block_condition")) {
            var data = json("""
                {"replace":{"minecraft:.*":"test:all"}}
                """);
            data.add(field, json("{\"type\":\"origins:unknown_filter\"}"));
            assertThrows(IllegalArgumentException.class, () -> OriginsCompatPowerLoader.compileForTest(
                id("test"), "origins:replace_loot_table", data), field);
        }
    }

    @Test
    void virtualEntryKeepsRollsWeightsAndOtherProviders() {
        String input = """
            {"pools":[{"rolls":2,"entries":[
                {"type":"minecraft:loot_table","name":"apoli:replaced_loot_table","weight":4},
                {"type":"foreign:loot_table","name":"apoli:replaced_loot_table"},
                {"type":"minecraft:item","name":"minecraft:stone"}]}]}
            """;
        var table = json(LegacyDataShapeRewriter.rewrite("loot_tables/test.json", input));
        var pool = table.getAsJsonArray("pools").get(0).getAsJsonObject();
        assertEquals(2, pool.get("rolls").getAsInt());
        var entries = pool.getAsJsonArray("entries");
        assertEquals(4, entries.get(0).getAsJsonObject().get("weight").getAsInt());
        assertEquals("neoorigins:apoli_original", entries.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("apoli:replaced_loot_table", entries.get(1).getAsJsonObject().get("name").getAsString());
        assertEquals("minecraft:stone", entries.get(2).getAsJsonObject().get("name").getAsString());
    }

    @Test
    void tailStyleRoundTripsThroughObserverCapabilitiesWithoutClientModClasses() {
        var uuid = UUID.randomUUID();
        var style = MermodTailStyle.parse(json("""
            {"texture":"test:textures/fins.png","model":1,"tailColor":143,"hasBra":true,
             "braColor":13,"hasGradient":true,"gradientColor":37,"hasGlint":true,"permanent":true}
            """));
        try {
            ClientPlayerPowers.set(uuid, Map.of(), Map.of(), Set.of(style.tag(), "other"), 0);
            String tag = MermodTailStyle.select(ClientPlayerPowers.capabilities(uuid));
            assertEquals(style, MermodTailStyle.decode(tag));
            assertTrue(style.permanent());
            assertEquals(143, style.tailColor());
            assertEquals(0xff00008f, style.tailArgb());
            assertEquals(0xff00000d, style.braArgb());
            assertEquals(0xff000025, style.gradientArgb());
            assertEquals(0xffffffff, MermodTailStyle.parse(json("{}")).tailArgb());
            assertThrows(IllegalArgumentException.class, () -> MermodTailStyle.decode("mermod_tail:bogus"));
        } finally {
            ClientPlayerPowers.remove(uuid);
        }
        assertNull(MermodTailStyle.select(ClientPlayerPowers.capabilities(uuid)));
    }
}
