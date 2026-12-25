package com.cyberday1.neoorigins.compat;

import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Legacy recipe/advancement shapes served from originpacks, on the 26.x codecs. */
class LegacyDataShapeRewriterTest {

    private static void assertJson(String expected, String actual) {
        assertEquals(JsonParser.parseString(expected), JsonParser.parseString(actual));
    }

    // ── recipes ─────────────────────────────────────────────────────────────

    @Test
    void legacyShapedRecipeGetsIdResultAndStringIngredients() {
        String legacy = """
            {"type":"minecraft:crafting_shaped","pattern":["# #","# #"],
             "key":{"#":{"item":"minecraft:gold_block"},"T":{"tag":"minecraft:planks"}},
             "result":{"item":"minecraft:golden_boots"}}""";
        assertJson("""
            {"type":"minecraft:crafting_shaped","pattern":["# #","# #"],
             "key":{"#":"minecraft:gold_block","T":"#minecraft:planks"},
             "result":{"id":"minecraft:golden_boots"}}""",
            LegacyDataShapeRewriter.rewrite("recipe/golden_boots.json", legacy));
    }

    @Test
    void resultCountAndKeyOrderSurvive() {
        String out = LegacyDataShapeRewriter.rewrite("recipes/x.json",
            "{\"type\":\"crafting_shapeless\",\"ingredients\":[{\"item\":\"minecraft:stick\"}],"
                + "\"result\":{\"item\":\"minecraft:torch\",\"count\":4}}");
        assertEquals("{\"type\":\"crafting_shapeless\",\"ingredients\":[\"minecraft:stick\"],"
            + "\"result\":{\"id\":\"minecraft:torch\",\"count\":4}}", out);
    }

    @Test
    void legacyIngredientListsAndSingleFieldsConvert() {
        assertJson("""
            {"type":"minecraft:smelting","ingredient":["minecraft:sand","minecraft:red_sand"],
             "result":{"id":"minecraft:glass"}}""",
            LegacyDataShapeRewriter.rewrite("recipe/glass.json", """
            {"type":"minecraft:smelting","ingredient":[{"item":"minecraft:sand"},{"item":"minecraft:red_sand"}],
             "result":{"id":"minecraft:glass"}}"""));
        assertJson("""
            {"type":"minecraft:smithing_transform","template":"minecraft:netherite_upgrade_smithing_template",
             "base":"#minecraft:swords","addition":"minecraft:netherite_ingot","result":{"id":"minecraft:netherite_sword"}}""",
            LegacyDataShapeRewriter.rewrite("recipe/sword.json", """
            {"type":"minecraft:smithing_transform","template":{"item":"minecraft:netherite_upgrade_smithing_template"},
             "base":[{"tag":"minecraft:swords"}],"addition":{"item":"minecraft:netherite_ingot"},
             "result":{"item":"minecraft:netherite_sword"}}"""));
    }

    @Test
    void inexpressibleOrCustomIngredientsAreLeftAlone() {
        // A list mixing a tag cannot be a 26.x holder set; a custom ingredient carries a type.
        assertNull(LegacyDataShapeRewriter.rewrite("recipe/a.json", """
            {"type":"minecraft:smelting","ingredient":[{"item":"minecraft:sand"},{"tag":"minecraft:logs"}],
             "result":{"id":"minecraft:glass"}}"""));
        assertNull(LegacyDataShapeRewriter.rewrite("recipe/b.json", """
            {"type":"minecraft:crafting_shapeless",
             "ingredients":[{"type":"neoforge:components","items":"minecraft:stick","components":{}}],
             "result":{"id":"minecraft:torch"}}"""));
    }

    @Test
    void modernRecipeIsUnchanged() {
        assertNull(LegacyDataShapeRewriter.rewrite("recipe/golden_boots.json", """
            {"type":"minecraft:crafting_shaped","pattern":["#"],
             "key":{"#":"minecraft:gold_block","s":["minecraft:stick","minecraft:bone"],"t":"#minecraft:logs"},
             "result":{"id":"minecraft:golden_boots","count":1}}"""));
    }

    @Test
    void resultWithNbtOrModdedTypeIsLeftAlone() {
        assertNull(LegacyDataShapeRewriter.rewrite("recipe/a.json",
            "{\"type\":\"minecraft:smelting\",\"ingredient\":\"minecraft:sand\","
                + "\"result\":{\"item\":\"minecraft:glass\",\"nbt\":\"{a:1}\"}}"));
        assertNull(LegacyDataShapeRewriter.rewrite("recipe/b.json",
            "{\"type\":\"othermod:press\",\"result\":{\"item\":\"minecraft:glass\"}}"));
    }

    // ── advancements ────────────────────────────────────────────────────────

    @Test
    void legacyAdvancementIconGetsId() {
        String legacy = """
            {"display":{"title":"t","description":"d","icon":{"item":"minecraft:zombie_head"}},
             "criteria":{"a":{"trigger":"minecraft:impossible"}}}""";
        assertJson("""
            {"display":{"title":"t","description":"d","icon":{"id":"minecraft:zombie_head"}},
             "criteria":{"a":{"trigger":"minecraft:impossible"}}}""",
            LegacyDataShapeRewriter.rewrite("advancements/deathsworn/root.json", legacy));
    }

    @Test
    void legacyBiomeStaysRequiredInsidePlayerAndLocationPredicates() throws Exception {
        String legacy = """
            {"criteria":{
              "frozen_river":{"trigger":"minecraft:location","conditions":{"player":[
                {"condition":"minecraft:entity_properties","entity":"this","predicate":{
                  "location":{"biome":"minecraft:frozen_river","dimension":"minecraft:overworld"},
                  "nbt":"{Tags:['foxie']}","type_specific":{"type":"player","advancements":{"pack:root":true}}}}
              ]}},
              "snow":{"trigger":"minecraft:location","conditions":{"player":{"location":{"biome":"minecraft:snowy_plains"}}}},
              "ice":{"trigger":"minecraft:tick","conditions":{"player":[
                {"condition":"minecraft:inverted","term":{"condition":"minecraft:location_check",
                  "predicate":{"biome":"minecraft:ice_spikes"}}}
              ]}}
            }}
            """;
        var pack = new FakePack();
        pack.files.put("advancements/unlock_ice.json", legacy);
        String output = get(new LegacyFolderPackResources(pack, true), "advancement/unlock_ice.json");
        assertJson(legacy.replace("\"biome\"", "\"biomes\"")
            .replace("\"type_specific\":{\"type\":\"player\",", "\"type_specific/player\":{"), output);
        assertNull(LegacyDataShapeRewriter.rewrite("advancements/unlock_ice.json", output));
        assertEquals(legacy, get(new LegacyFolderPackResources(pack), "advancement/unlock_ice.json"));
    }

    @Test
    void modernLocationsAndUnrelatedBiomeKeysStayUntouched() {
        assertNull(LegacyDataShapeRewriter.rewrite("advancement/check.json", """
            {"display":{"title":{"location":{"biome":"text"}}},"criteria":{
              "a":{"trigger":"minecraft:location","conditions":{"player":{
                "location":{"biomes":["minecraft:snowy_plains"],"biome":"old"},
                "equipment":{"mainhand":{"components":{"minecraft:custom_data":{"location":{"biome":"item"}}}}}}}},
              "b":{"trigger":"other:travel","conditions":{"location":{"biome":"other:valley"}}},
              "c":{"trigger":"minecraft:tick","conditions":{"player":{"biome":"unrelated"}}},
              "d":{"trigger":"minecraft:tick","conditions":{"player":[
                {"condition":"other:weather","predicate":{"location":{"biome":"other:valley"}}}]}}
            }}
            """));
        assertNull(LegacyDataShapeRewriter.rewrite("predicate/x.json", """
            {"condition":"minecraft:location_check","predicate":{"biome":"minecraft:frozen_river"}}
            """));
    }

    @Test
    void modernAdvancementAndCriteriaItemsAreUnchanged() {
        assertNull(LegacyDataShapeRewriter.rewrite("advancement/a.json", """
            {"display":{"title":"t","description":"d","icon":{"id":"minecraft:bone"}},
             "criteria":{"a":{"trigger":"minecraft:inventory_changed",
               "conditions":{"items":[{"item":"minecraft:bone"}]}}}}"""));
    }

    @Test
    void otherPathsAreNotHandled() {
        assertEquals(false, LegacyDataShapeRewriter.handles("powers/x.json"));
        assertEquals(false, LegacyDataShapeRewriter.handles("recipe/x.mcfunction"));
        assertEquals(true, LegacyDataShapeRewriter.handles("recipes/x.json"));
    }

    // ── pack-layer gate ─────────────────────────────────────────────────────

    private static final class FakePack implements PackResources {
        final Map<String, String> files = new HashMap<>();

        @Override public IoSupplier<InputStream> getRootResource(String... elements) { return null; }
        @Override public IoSupplier<InputStream> getResource(PackType type, Identifier location) {
            String body = files.get(location.getPath());
            return body == null ? null : () -> new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
        }
        @Override public void listResources(PackType type, String namespace, String path, ResourceOutput output) {}
        @Override public Set<String> getNamespaces(PackType type) { return Set.of("x"); }
        @Override public <T> T getMetadataSection(MetadataSectionType<T> serializer) { return null; }
        @Override public PackLocationInfo location() {
            return new PackLocationInfo("fake", Component.literal("fake"), PackSource.WORLD, Optional.empty());
        }
        @Override public boolean isHidden() { return false; }
        @Override public void close() {}
    }

    private static String get(PackResources pack, String path) throws Exception {
        IoSupplier<InputStream> io = pack.getResource(PackType.SERVER_DATA, Identifier.fromNamespaceAndPath("x", path));
        try (InputStream in = io.get()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void onlyOriginpacksGetTheShapeRewrite() throws Exception {
        String legacy = "{\"type\":\"minecraft:crafting_shapeless\",\"ingredients\":[\"minecraft:stick\"],"
            + "\"result\":{\"item\":\"minecraft:torch\"}}";
        FakePack inner = new FakePack();
        // Legacy plural folder, so the lookup also goes through the folder remap.
        inner.files.put("recipes/torch.json", legacy);

        assertEquals(legacy, get(new LegacyFolderPackResources(inner), "recipe/torch.json"));
        assertJson(legacy.replace("\"item\"", "\"id\""),
            get(new LegacyFolderPackResources(inner, true), "recipe/torch.json"));
    }

    // ── alternative → any_of ────────────────────────────────────────────────

    @Test
    void alternativeConditionBecomesAnyOf() {
        assertJson("""
            {"condition":"minecraft:any_of","terms":[{"condition":"minecraft:random_chance","chance":0.5}]}""",
            LegacyDataShapeRewriter.rewrite("predicates/coin.json", """
                {"condition":"alternative","terms":[{"condition":"minecraft:random_chance","chance":0.5}]}"""));
        assertJson("""
            {"pools":[{"rolls":1,"entries":[{"type":"minecraft:item","name":"minecraft:stone",
              "conditions":[{"condition":"minecraft:any_of","terms":[]}]}]}]}""",
            LegacyDataShapeRewriter.rewrite("loot_table/x.json", """
                {"pools":[{"rolls":1,"entries":[{"type":"minecraft:item","name":"minecraft:stone",
                  "conditions":[{"condition":"minecraft:alternative","terms":[]}]}]}]}"""));
        assertJson("""
            {"criteria":{"a":{"trigger":"minecraft:tick","conditions":{"player":[
              {"condition":"minecraft:any_of","terms":[]}]}}}}""",
            LegacyDataShapeRewriter.rewrite("advancement/x.json", """
                {"criteria":{"a":{"trigger":"minecraft:tick","conditions":{"player":[
                  {"condition":"minecraft:alternative","terms":[]}]}}}}"""));
    }

    @Test
    void oldItemModifiersKeepLoreGuardsAttributeAndEnchantmentLimits() throws Exception {
        FakePack inner = new FakePack();
        inner.files.put("item_modifiers/bless.json", """
            [
              {"function":"minecraft:set_lore","lore":[],"conditions":[{"condition":"minecraft:inverted","term":{
                "condition":"minecraft:entity_properties","entity":"this","predicate":{"equipment":{"mainhand":{
                  "nbt":"{blessed:true}","enchantments":[{"enchantment":"minecraft:fortune","levels":{"min":5}}]
                }}}}}]},
              {"function":"minecraft:set_attributes","modifiers":[{"attribute":"minecraft:generic.luck","name":"Lucky Charm",
                "operation":"addition","amount":5,"slot":["mainhand","offhand"]}]},
              {"function":"apoli:add_power","slot":"offhand","power":"pack:charm"},
              {"function":"minecraft:set_nbt","tag":"{blessed:true}"}
            ]
            """);
        String out = get(new LegacyFolderPackResources(inner, true), "item_modifier/bless.json");
        assertJson("""
            [
              {"function":"minecraft:set_lore","mode":"append","lore":[],"conditions":[{"condition":"minecraft:inverted","term":{
                "condition":"minecraft:entity_properties","entity":"this","predicate":{"equipment":{"mainhand":{"predicates":{
                  "minecraft:custom_data":"{blessed:true}","minecraft:enchantments":[{"enchantments":"minecraft:fortune","levels":{"min":5}}]
                }}}}}}]},
              {"function":"minecraft:set_attributes","replace":false,"modifiers":[{"attribute":"minecraft:luck","name":"Lucky Charm",
                "id":"neoorigins:legacy/lucky_charm_0","operation":"add_value","amount":5,"slot":["mainhand","offhand"]}]},
              {"function":"neoorigins:add_power","slot":"offhand","power":"pack:charm"},
              {"function":"minecraft:set_custom_data","tag":"{blessed:true}"}
            ]
            """, out);
        assertNull(LegacyDataShapeRewriter.rewrite("item_modifier/bless.json", out));
        // The old generic. prefix would make the codec reject the file.
        var ops = net.minecraft.data.registries.VanillaRegistries.createLookup()
            .createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
        net.minecraft.world.level.storage.loot.functions.LootItemFunctions.ROOT_CODEC
            .parse(ops, com.google.gson.JsonParser.parseString(out).getAsJsonArray().get(1)).getOrThrow();
    }

    @Test
    void addPowerRewriteFollowsLootFunctionsAndPreservesEmbeddedData() {
        String json = """
            {"pools":[{"entries":[{"functions":[
              {"function":"apoli:add_power","slot":"mainhand","power":"pack:flame","conditions":[]},
              {"function":"minecraft:set_custom_data","tag":{"function":"apoli:add_power"}}
            ]}]}]}
            """;
        assertJson(json.replaceFirst("apoli:add_power", "neoorigins:add_power"),
            LegacyDataShapeRewriter.rewrite("loot_table/treasure.json", json));
    }

    @Test
    void modernLootDataIsUnchanged() {
        assertNull(LegacyDataShapeRewriter.rewrite("predicate/coin.json",
            "{\"condition\":\"minecraft:any_of\",\"terms\":[]}"));
        assertNull(LegacyDataShapeRewriter.rewrite("loot_table/x.json",
            "{\"pools\":[{\"rolls\":1,\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"minecraft:alternative\"}]}]}"));
        assertNull(LegacyDataShapeRewriter.rewrite("item_modifier/x.json",
            "{\"function\":\"minecraft:set_count\",\"count\":2}"));
    }

    // ── tags ────────────────────────────────────────────────────────────────

    @Test
    void renamedTagIdsAreMapped() {
        assertJson("{\"values\":[\"minecraft:anvil\",\"minecraft:iron_chain\"]}",
            LegacyDataShapeRewriter.rewrite("tags/item/iron.json", "{\"values\":[\"minecraft:anvil\",\"minecraft:chain\"]}"));
        assertJson("{\"values\":[\"minecraft:iron_chain\"]}",
            LegacyDataShapeRewriter.rewrite("tags/blocks/iron.json", "{\"values\":[\"minecraft:chain\"]}"));
        assertJson("""
            {"replace":false,"values":["minecraft:arrow","#minecraft:boat",
              {"id":"minecraft:splash_potion","required":false},{"id":"minecraft:lingering_potion","required":false}]}""",
            LegacyDataShapeRewriter.rewrite("tags/entity_type/untargetable.json", """
                {"replace":false,"values":["minecraft:arrow","minecraft:boat",{"id":"minecraft:potion","required":false}]}"""));
    }

    @Test
    void currentTagsAreUnchanged() {
        // An item tag's minecraft:potion is the potion item, which still exists.
        assertNull(LegacyDataShapeRewriter.rewrite("tags/item/x.json", "{\"values\":[\"minecraft:potion\",\"minecraft:boat\"]}"));
        assertNull(LegacyDataShapeRewriter.rewrite("tags/entity_type/x.json",
            "{\"values\":[\"#minecraft:boat\",\"minecraft:splash_potion\",\"mymod:potion\"]}"));
        assertNull(LegacyDataShapeRewriter.rewrite("tags/block/x.json", "{\"values\":[\"minecraft:iron_chain\"]}"));
    }
}
