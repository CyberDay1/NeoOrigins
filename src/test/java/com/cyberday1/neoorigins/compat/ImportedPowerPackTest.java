package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.power.builtin.ActionOnEventPower;
import com.cyberday1.neoorigins.power.builtin.AttributeModifierPower;
import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.cyberday1.neoorigins.service.PowerGrantService;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercise the expansion pass before alias resolution and Route B's independent read. */
class ImportedPowerPackTest {
    private static final String BUNDLE = """
        {
          "type": "apoli:multiple", "hidden": true,
          "inner_group": {
            "type": "apugli:multiple",
            "reward": {
              "type": "apugli:action_on_target_death",
              "entity_action": {"type": "origins:apply_effect", "effect": "minecraft:speed"}
            },
            "charge": {"type": "apoli:resource", "min": 0, "max": 10, "start_value": 4}
          }
        }
        """;

    @BeforeAll
    static void load(@TempDir Path pack) throws IOException {
        LegacyPowerTypeAliases.bootstrap();
        Path powers = Files.createDirectories(pack.resolve("data/oldpack/origins/powers"));
        Files.writeString(powers.resolve("leap.json"), """
            {"type":"apugli:action_on_jump", "cooldown_ticks":40,
             "entity_action":{"type":"origins:apply_effect","effect":"minecraft:speed"}}
            """);
        Files.writeString(powers.resolve("bundle.json"), BUNDLE);
        Files.writeString(powers.resolve("thfluffy6.json"), """
            {"type":"origins:multiple","hidden":true,
             "hardened_fur":{"type":"origins:attribute","modifiers":[
               {"attribute":"minecraft:generic.armor","operation":"add_value","amount":6},
               {"attribute":"minecraft:generic.armor_toughness","operation":"addition","value":6}]},
             "other":{"type":"neoorigins:prevent_action","action":"FALL_DAMAGE"}}
            """);
        Files.writeString(powers.resolve("collision.json"), """
            {"type":"origins:multiple",
             "charge":{"type":"apoli:resource","min":0,"max":5},
             "malformed":{"type":null},
             "Invalid Key":{"type":"origins:simple"},
             "valid":{"type":"neoorigins:prevent_action","action":"FALL_DAMAGE"}}
            """);
        Files.writeString(powers.resolve("collision_charge.json"), """
            {"type":"neoorigins:prevent_action","action":"FALL_DAMAGE"}
            """);
        RealDatapack.loadWith(pack);
        OriginsCompatPowerLoader.INSTANCE.apply(Map.of(id("bundle"), JsonParser.parseString(BUNDLE)), null, null);
    }

    @AfterAll
    static void restore() {
        CompatAttachments.clearLegacySyntheticIds();
        CompatAttachments.clearResourceMeta();
        ResourceBackingRouter.clearBars();
        RealDatapack.restoreShipped();
    }

    @Test
    void standaloneAliasKeepsItsEventAndFields() {
        var power = PowerDataManager.INSTANCE.getPower(id("leap"));
        assertNotNull(power);
        var config = assertInstanceOf(ActionOnEventPower.Config.class, power.config());
        assertEquals(EventPowerIndex.Event.JUMP, config.event());
        assertEquals(40, config.cooldownTicks());
    }

    @Test
    void nestedAliasKeepsParentVisibilityAndDeclarationOrder() {
        var power = PowerDataManager.INSTANCE.getPower(id("bundle_inner_group_reward"));
        assertNotNull(power);
        assertTrue(power.hidden());
        assertEquals(EventPowerIndex.Event.KILL,
            assertInstanceOf(ActionOnEventPower.Config.class, power.config()).event());
        assertEquals(List.of(id("bundle_inner_group_reward"), id("bundle_inner_group_charge")),
            OriginsMultipleExpander.MULTIPLE_EXPANSION_MAP.get(id("bundle")));
    }

    @Test
    void multipleGrantsBothAttributeModifiersAndPreservesSiblingOrder() {
        var armor = id("thfluffy6_hardened_fur/mod_0");
        var toughness = id("thfluffy6_hardened_fur/mod_1");
        assertEquals(List.of(armor, toughness), PowerGrantService.expand(id("thfluffy6_hardened_fur")));
        assertEquals(List.of(armor, toughness, id("thfluffy6_other")), PowerGrantService.expand(id("thfluffy6")));
        for (var entry : Map.of(armor, "generic.armor", toughness, "generic.armor_toughness").entrySet()) {
            var holder = PowerDataManager.INSTANCE.getPower(entry.getKey());
            assertNotNull(holder);
            assertTrue(holder.hidden());
            var modifier = assertInstanceOf(AttributeModifierPower.Config.class, holder.config());
            assertEquals(ResourceLocation.withDefaultNamespace(entry.getValue()), modifier.attribute());
            assertEquals(6.0, modifier.amount());
        }
    }

    @Test
    void nestedCompatResourceResolvesByBothIdConventions() {
        var power = PowerDataManager.INSTANCE.getPower(id("bundle_inner_group_charge"));
        assertNotNull(power);
        assertTrue(power.hidden());
        assertEquals("oldpack:bundle_inner_group_charge",
            CompatAttachments.resolveLegacySyntheticId("oldpack:bundle/inner_group/charge"));
    }

    @Test
    void aCompatLeafCannotDisplaceANativeFileAndBadSiblingsStayIsolated() {
        assertNotNull(PowerDataManager.INSTANCE.getPower(id("collision_charge")));
        assertNotNull(PowerDataManager.INSTANCE.getPower(id("collision_valid")));
        assertNull(PowerDataManager.INSTANCE.getPower(id("collision_malformed")));
    }

    @Test
    void selfReferencesInNestedStringsAndKeysKeepTheFullParentPath() {
        var input = JsonParser.parseString("""
            {"values":["*:*_bar", {"*:*":"prefix *:* suffix"}, false, 2, null]}
            """).getAsJsonObject();
        var resolved = OriginsMultipleExpander.resolveSelfReferences(input, id("folder/group_one"));
        assertEquals(JsonParser.parseString("""
            {"values":["oldpack:folder/group_one_bar",
             {"oldpack:folder/group_one":"prefix oldpack:folder/group_one suffix"}, false, 2, null]}
            """), resolved);
        assertEquals("*:*_bar", input.getAsJsonArray("values").get(0).getAsString());
        assertSame(resolved, OriginsMultipleExpander.resolveSelfReferences(resolved, id("other")));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("oldpack", path);
    }
}
