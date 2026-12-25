package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.compat.condition.ConditionParser;
import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacyImportTest {
    private static final Identifier FOX = Identifier.parse("pack:fox");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (var item : java.util.List.of(net.minecraft.world.item.Items.TOTEM_OF_UNDYING)) {
            if (!item.builtInRegistryHolder().areComponentsBound()) {
                item.builtInRegistryHolder().bindComponents(net.minecraft.core.component.DataComponentMap.builder()
                    .set(net.minecraft.core.component.DataComponents.MAX_STACK_SIZE, 64).build());
            }
        }
        LegacyPowerTypeAliases.bootstrap();
    }

    private static JsonObject json(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }

    @Test
    void advancementPredicatesKeepNestedEntitiesPlayerProgressAndUnrelatedTypes() {
        var result = LegacyDataShapeRewriter.rewrite("advancement/fox.json", """
            {"criteria":{"fox":{"trigger":"minecraft:player_hurt_entity","conditions":{
              "player":{"type_specific":{"type":"player","advancements":{"pack:root":true}},
                        "vehicle":{"type":"minecraft:fox","passenger":{"type":"minecraft:cat"}}},
              "damage":{"type":"pack:untouched"},
              "entity":[{"condition":"minecraft:inverted","term":{"condition":"minecraft:entity_properties",
                        "entity":"this","predicate":{"type":"#pack:prey"}}}]
            }}}}
            """);
        var conditions = json(result).getAsJsonObject("criteria").getAsJsonObject("fox").getAsJsonObject("conditions");
        var player = conditions.getAsJsonObject("player");
        var specific = player.getAsJsonObject("type_specific/player");
        assertFalse(specific.has("type"));
        assertTrue(specific.getAsJsonObject("advancements").get("pack:root").getAsBoolean());
        assertEquals("minecraft:cat", player.getAsJsonObject("vehicle").getAsJsonObject("passenger").get("entity_type").getAsString());
        assertEquals("pack:untouched", conditions.getAsJsonObject("damage").get("type").getAsString());
        assertEquals("#pack:prey", conditions.getAsJsonArray("entity").get(0).getAsJsonObject()
            .getAsJsonObject("term").getAsJsonObject("predicate").get("entity_type").getAsString());
        assertNull(LegacyDataShapeRewriter.rewrite("advancement/fox.json", result));
    }

    @Test
    void foxBrushResourceAndTargetOriginAreValidPlayerChecks() {
        var actor = mock(ServerPlayer.class);
        var mob = mock(net.minecraft.world.entity.LivingEntity.class);
        var previous = com.cyberday1.neoorigins.service.ActionContextHolder.set(
            new com.cyberday1.neoorigins.service.EventPowerIndex.EntityInteractContext(mob));
        try {
            int warnings = CompatWarningCollector.predicateWarnings();
            for (String leaf : new String[]{
                    """
                    {"type":"origins:resource","resource":"*:*_drop_fur_limit","comparison":"==","compare_to":0}
                    """,
                    """
                    {"type":"neoorigins:origin","origin":"pack:fox","inverted":true}
                    """}) {
                var wrapper = json("""
                    {"type":"origins:target_condition","condition":%s}
                    """.formatted(leaf));
                assertFalse(ConditionParser.parse(wrapper, "pack:brush").test(actor));
                var pair = com.cyberday1.neoorigins.compat.condition.TargetConditionParser.parseBiEntity(wrapper, "pack:brush");
                assertNotNull(pair);
                assertFalse(pair.test(actor, mob));
            }
            assertEquals(warnings, CompatWarningCollector.predicateWarnings());
            var bad = ConditionParser.parse(json("""
                {"type":"origins:target_condition","condition":{"type":"origins:resource"}}
                """), "pack:invalid");
            assertFalse(bad.test(actor));
            assertTrue(CompatWarningCollector.predicateWarnings() > warnings);
        } finally {
            com.cyberday1.neoorigins.service.ActionContextHolder.restore(previous);
        }
    }

    @Test
    void hiddenWalkingPowerUsesTheDefaultNamespaceAndStillGrantsItsTag() {
        var body = """
            {"hidden":true,"type":"origins:modify_type_tag","tag":"powder_snow_walkable_mobs"}
            """;
        for (String ns : new String[]{"origins", "apoli", "apace"}) {
            var config = CompatCooldownBarTest.compile("pack:snow", body.replace("origins:", ns + ":"));
            assertEquals(Set.of("entity_type_tag:minecraft:powder_snow_walkable_mobs"), config.capabilities());
            assertTrue(config.capabilityCondition().test(mock(ServerPlayer.class)));
        }
    }

    @Test
    void conditionalTagStaysGated() {
        var cfg = CompatCooldownBarTest.compile("pack:tag", """
            {"type":"origins:modify_type_tag","tag":"pack:swift","condition":{"type":"origins:sneaking"}}
            """);
        ServerPlayer player = mock(ServerPlayer.class);
        assertEquals(Set.of(), CompatPower.INSTANCE.capabilities(player, cfg));
        when(player.isShiftKeyDown()).thenReturn(true);
        assertEquals(Set.of("entity_type_tag:pack:swift"), CompatPower.INSTANCE.capabilities(player, cfg));
        assertNull(OriginsCompatPowerLoader.compileForTest(FOX, "origins:modify_type_tag", json("""
            {"type":"origins:modify_type_tag","tag":"pack:swift","condition":{"type":"addon:unknown","inverted":true}}
            """)));
    }

    @Test
    void gameModeUsesTheExactModeInsideLogicalConditions() throws ReflectiveOperationException {
        var condition = ConditionParser.parse(json("""
            {"type":"origins:and","conditions":[
              {"type":"origins:gamemode","gamemode":"creative"},
              {"type":"origins:gamemode","gamemode":"spectator","inverted":true}]}
            """), "pack:food");
        ServerPlayer player = mock(ServerPlayer.class);
        var game = mock(net.minecraft.server.level.ServerPlayerGameMode.class);
        var field = ServerPlayer.class.getField("gameMode");
        field.setAccessible(true);
        field.set(player, game);
        for (var mode : net.minecraft.world.level.GameType.values()) {
            when(game.getGameModeForPlayer()).thenReturn(mode);
            assertEquals(mode == net.minecraft.world.level.GameType.CREATIVE, condition.test(player));
        }
    }

    @Test
    void originCriteriaPreserveThePlayerFilterAndOnlyMatchTheSelectedOriginAndLayer() {
        for (String trigger : new String[]{"origins:chose_origin", "origins:choose_origin"}) {
            String raw = """
                {"criteria":{"select":{"trigger":"%s","conditions":{"origin":"pack:fox","player":{"type":"minecraft:player"}}},
                 "other":{"trigger":"addon:choose_origin"}},"display":{"icon":{"id":"origins:orb_of_origin"}}}
                """.formatted(trigger);
            var out = json(LegacyDataShapeRewriter.rewrite("advancement/test.json", raw));
            var criteria = out.getAsJsonObject("criteria");
            assertEquals("neoorigins:chose_origin", criteria.getAsJsonObject("select").get("trigger").getAsString());
            // 26.2 stores the same player restriction under the entity_type sub-predicate.
            assertEquals(json("""
                {"origin":"pack:fox","player":{"entity_type":"minecraft:player"}}
                """), criteria.getAsJsonObject("select").get("conditions"));
            assertNull(LegacyDataShapeRewriter.rewrite("advancement/test.json", out.toString()));
            assertEquals("addon:choose_origin", criteria.getAsJsonObject("other").get("trigger").getAsString());
            assertEquals("neoorigins:orb_of_origin", out.getAsJsonObject("display").getAsJsonObject("icon").get("id").getAsString());
        }
        var layer = Identifier.parse("neoorigins:origin");
        var choice = new OriginChoice.Choice(Optional.empty(), FOX, Optional.of(layer));
        assertTrue(choice.matches(layer, FOX));
        assertFalse(choice.matches(layer, layer));
        assertFalse(choice.matches(FOX, FOX));
    }

    @Test
    void bookPowerSpellingsPreserveSlotOwnershipAndLeaveCommandTextAlone() {
        for (String body : new String[]{
                "[{\"slot\":\"mainhand\",\"power\":\"pack:fox\"}]",
                "{\"powers\":[{\"Slot\":\"mainhand\",\"Power\":\"pack:fox\"}]}"}) {
            var entries = LegacyStackPowers.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(body)).getOrThrow();
            assertEquals(Set.of(FOX), LegacyStackPowers.matching(entries, "mainhand"));
            assertTrue(LegacyStackPowers.matching(entries, "offhand").isEmpty());
        }
        for (String key : new String[]{"apoli:powers", "apoli:stack_powers"}) {
            String line = "give @p written_book[" + key + "=[],custom_name='apoli:powers=']";
            assertEquals("give @p written_book[neoorigins:stack_powers=[],custom_name='apoli:powers=']",
                LegacyPowerCommand.rewrite(line));
            assertEquals("say " + line, LegacyPowerCommand.rewrite("say " + line));
        }
    }

    @Test
    void talismanLootFunctionsAppendWithoutDuplicatingPowersOrSharingSlots() {
        var stack = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TOTEM_OF_UNDYING);
        var context = mock(net.minecraft.world.level.storage.loot.LootContext.class);
        var functions = JsonParser.parseString(LegacyDataShapeRewriter.rewrite("item_modifier/talisman.json", """
            [
              {"function":"apoli:add_power","power":"pack:evocation","slot":"mainhand","hidden":true},
              {"function":"apoli:add_power","power":"pack:fox","slot":"mainhand","hidden":true},
              {"function":"apoli:add_power","power":"pack:fox","slot":"offhand","hidden":true}
            ]
            """)).getAsJsonArray();
        for (var function : functions) {
            assertEquals("neoorigins:add_power", function.getAsJsonObject().get("function").getAsString());
            var add = LegacyStackPowers.AddPower.MAP_CODEC.codec().parse(JsonOps.INSTANCE, function).getOrThrow();
            add.apply(stack, context);
            add.apply(stack, context);
        }
        var entries = LegacyStackPowers.entries(stack);
        assertEquals(3, entries.size());
        assertTrue(LegacyStackPowers.has(stack, FOX));
        assertEquals(Set.of(FOX, Identifier.parse("pack:evocation")), LegacyStackPowers.matching(entries, "mainhand"));
        assertEquals(Set.of(FOX), LegacyStackPowers.matching(entries, "offhand"));
        assertTrue(LegacyStackPowers.matching(entries, "head").isEmpty());
    }

    @Test
    void inlineBlessingConditionMatchesTheSameCustomDataAsLegacySnbt() {
        var stack = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TOTEM_OF_UNDYING);
        var condition = com.cyberday1.neoorigins.compat.condition.ItemConditionParser.parse(json("""
            {"type":"origins:custom_data","inverted":true,"nbt":{"kitsune_blessed":true}}
            """));
        assertTrue(condition.test(stack));
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
            stack, tag -> tag.putBoolean("kitsune_blessed", true));
        assertFalse(condition.test(stack));
    }

    @Test
    void relativeLookChecksAndMultipliersUseTheAuthoredValues() {
        var actor = mock(ServerPlayer.class);
        var target = mock(ServerPlayer.class);
        var look = new net.minecraft.world.phys.Vec3(1, 0, 0);
        when(actor.getLookAngle()).thenReturn(look);
        when(target.getLookAngle()).thenReturn(look, look.scale(-1));
        var opposite = com.cyberday1.neoorigins.compat.condition.TargetConditionParser.parseBiEntity(json("""
            {"type":"origins:relative_rotation","actor_rotation":"head","target_rotation":"head",
             "comparison":"<","compare_to":-0.3}
            """), "pack:fox");
        assertNotNull(opposite);
        assertFalse(opposite.test(actor, target));
        assertTrue(opposite.test(actor, target));
        assertEquals(15.0f, com.cyberday1.neoorigins.compat.modifier.ModifierParser.parse(json("""
            {"operation":"multiply_total","value":0.5}
            """), "pack:fox").apply(10.0f));
    }

    @Test
    void oldBookPagesBecomeStructuredTextAndKeepClicks() {
        String command = """
            give @p written_book[apoli:powers=[],written_book_content={pages:['[{"text":"open","clickEvent":{"action":"change_page","value":"2"}}]'],title:"Test",author:"Fox"},enchantments={levels:{infinity:10}}]""";
        String updated = LegacyPowerCommand.rewrite(command);
        assertTrue(updated.contains("\"click_event\":{\"action\":\"change_page\",\"page\":2}"), updated);
        assertTrue(updated.endsWith("enchantments={infinity:10}]"));
        assertEquals(updated, LegacyPowerCommand.rewrite(updated));
    }

    @Test
    void overlaySpritesRetainActivationConditionsAndExplicitTexturesTakePriority() {
        var src = json("""
            {"type":"origins:overlay","sprite":"origins:phantomize_overlay","condition":{"type":"origins:sneaking"}}
            """);
        var overlay = OriginsPowerTranslator.translate(FOX, src).orElseThrow();
        assertEquals("origins:textures/overlay/sprites/phantomize_overlay.png", overlay.get("texture").getAsString());
        assertEquals(src.get("condition"), overlay.get("power_condition"));
        src.addProperty("texture", "pack:textures/direct.png");
        assertEquals("pack:textures/direct.png", OriginsPowerTranslator.translate(FOX, src).orElseThrow().get("texture").getAsString());
    }
}
