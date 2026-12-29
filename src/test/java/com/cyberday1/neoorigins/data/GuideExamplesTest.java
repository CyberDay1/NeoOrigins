package com.cyberday1.neoorigins.data;

import com.cyberday1.neoorigins.api.condition.LocationCondition;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.event.MovementPowerEvents;
import com.cyberday1.neoorigins.power.builtin.StartingEquipmentPower;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Exercise copied guide snippets through the loaders and the public event path. */
class GuideExamplesTest {
    @BeforeAll static void bootstrap() {
        RealDatapack.load();
        for (var item : List.of(Items.BOW, Items.IRON_PICKAXE, Items.AMETHYST_SHARD, Items.STONE_SWORD,
                Items.PHANTOM_MEMBRANE)) {
            item.builtInRegistryHolder().bindComponents(net.minecraft.core.component.DataComponentMap.EMPTY);
        }
    }

    private static String read(String file) throws IOException {
        return Files.readString(RealDatapack.projectPath(file)).replace("\r\n", "\n");
    }

    private static PlayerOriginData rejoin(PlayerOriginData data) {
        var saved = PlayerOriginData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow();
        return PlayerOriginData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
    }

    @Test
    void copiedQuickStartLoadsAndSelectsOnlyTheSuppliedLineage(@TempDir Path pack) throws Exception {
        var guide = read("docs/SUB_ORIGINS.md").split("## JSON Format", 2)[0];
        var snippets = Pattern.compile("(?m)^`(data/.+\\.json)`\\n\\n```json\\n([\\s\\S]*?)^```$").matcher(guide);
        int count = 0;
        while (snippets.find()) {
            var file = pack.resolve(snippets.group(1));
            Files.createDirectories(file.getParent());
            Files.writeString(file, snippets.group(2));
            count++;
        }
        assertEquals(5, count);
        var primary = Identifier.parse("neoorigins:origin");
        var child = Identifier.parse("mypack:elven_lineage");
        var elf = Identifier.parse("mypack:elf");
        var dwarf = Identifier.parse("mypack:dwarf");
        var high = Identifier.parse("mypack:elf/high");
        var raw = new HashMap<Identifier, JsonObject>();
        raw.put(primary, JsonParser.parseString("{\"name\":\"Origin\",\"order\":1,\"origins\":[]}").getAsJsonObject());
        for (String layer : List.of("origin", "elven_lineage")) {
            var file = pack.resolve("data/mypack/origins/origin_layers/" + layer + ".json");
            raw.put(Identifier.parse("mypack:" + layer), JsonParser.parseString(Files.readString(file)).getAsJsonObject());
        }
        LayerDataManager.mergeForeignSamePathLayers(raw);
        var layers = new LayerDataManager();
        layers.apply(raw, null, null);
        assertEquals(List.of(elf, dwarf), layers.getLayer(primary).getAvailableOriginIds());
        try {
            RealDatapack.loadWith(pack);
            for (var id : List.of(elf, dwarf, high)) {
                var origin = OriginDataManager.INSTANCE.getOrigin(id);
                assertNotNull(origin, "filtered by the default validity threshold: " + id);
                assertTrue(origin.powers().isEmpty());
            }
            var first = new PlayerOriginData();
            first.setOrigin(primary, elf);
            assertEquals(List.of(high), layers.getLayer(child).getAvailableOriginIds(first.getOrigins()));
            first.setOrigin(child, high);
            assertEquals(high, rejoin(first).getOrigin(child));
            var other = new PlayerOriginData();
            other.setOrigin(primary, dwarf);
            assertTrue(layers.getLayer(child).getAvailableOriginIds(rejoin(other).getOrigins()).isEmpty());
        } finally {
            RealDatapack.restoreShipped();
        }
    }

    @Test
    void contributorOriginAndReadmeUpgradeResolveAgainstShippedData() throws IOException {
        var diver = Identifier.parse("mypack:reef_diver");
        var scout = Identifier.parse("mypack:ember_scout");
        var primary = Identifier.parse("neoorigins:origin");
        var layers = new HashMap<Identifier, JsonObject>();
        layers.put(primary, JsonParser.parseString("{\"origins\":[]}").getAsJsonObject());
        layers.put(Identifier.parse("mypack:origin"), example("CONTRIBUTING.md", "mypack:reef_diver"));
        LayerDataManager.mergeForeignSamePathLayers(layers);
        var pickers = new LayerDataManager();
        pickers.apply(layers, null, null);
        assertEquals(List.of(diver), pickers.getLayer(primary).getAvailableOriginIds());

        var origins = new OriginDataManager();
        origins.apply(java.util.Map.of(
            diver, example("CONTRIBUTING.md", "Reef Diver"),
            scout, example("README.md", "Ember Scout")), null, null);
        for (var id : List.of(diver, scout)) {
            var loaded = origins.getOrigin(id);
            assertNotNull(loaded);
            assertFalse(loaded.powers().isEmpty());
            for (var power : loaded.powers()) assertNotNull(PowerDataManager.INSTANCE.getPower(power), power.toString());
        }
        var upgrade = origins.getOrigin(scout).upgrades().getFirst();
        assertEquals(Identifier.parse("minecraft:story/enter_the_nether"), upgrade.advancement());
        assertEquals(Identifier.parse("neoorigins:strider"), upgrade.origin());
        assertNotNull(OriginDataManager.INSTANCE.getOrigin(upgrade.origin()));
    }

    private static JsonObject example(String file, String marker) throws IOException {
        var blocks = Pattern.compile("(?m)^```json\\n([\\s\\S]*?)^```$").matcher(read(file));
        while (blocks.find()) {
            if (blocks.group(1).contains(marker)) return JsonParser.parseString(blocks.group(1)).getAsJsonObject();
        }
        throw new AssertionError("No JSON example for " + marker + " in " + file);
    }

    @Test
    void wraithGuideBlocksOnlyDaytimeWater(@TempDir Path pack) throws IOException {
        JsonObject rule = example("docs/CONDITIONS.md", "neoorigins:wraith_phase");
        var powers = Files.createDirectories(pack.resolve("data/guide/origins/powers"));
        Files.writeString(powers.resolve("phase.json"), rule.toString());
        rule.addProperty("power_condition_mode", "aLlOw");
        Files.writeString(powers.resolve("allow.json"), rule.toString());
        try {
            RealDatapack.loadWith(pack);
            var phase = PowerDataManager.INSTANCE.getPower(Identifier.parse("guide:phase"));
            var inverse = PowerDataManager.INSTANCE.getPower(Identifier.parse("guide:allow"));
            assertNotNull(phase);
            assertNotNull(inverse);
            var player = spy(PlayerLifecycle.realPlayer());
            var level = (ServerLevel) player.level();
            for (long time : new long[] {6000L, 18000L}) {
                doReturn(time).when(level).getDefaultClockTime();
                for (boolean wet : new boolean[] {false, true}) {
                    doReturn(wet).when(player).isInWater();
                    boolean daytimeWater = wet && time == 6000L;
                    assertEquals(!daytimeWater, phase.isConditionSatisfied(player));
                    assertEquals(daytimeWater, inverse.isConditionSatisfied(player));
                }
            }
        } finally {
            RealDatapack.restoreShipped();
        }
    }

    @Test
    void documentedEquipmentTagsAndSingleConditionDecode() throws IOException {
        var stack = example("docs/powers/items.md", "example_sword");
        var equipment = StartingEquipmentPower.Config.CODEC.parse(JsonOps.INSTANCE, stack).getOrThrow();
        assertEquals(stack.get("components"), JsonParser.parseString(equipment.components()));
        var tags = example("docs/powers/items.md", "#minecraft:pickaxes");
        var filter = com.cyberday1.neoorigins.power.builtin.PreventItemDamagePower.Config.CODEC
            .parse(JsonOps.INSTANCE, tags).getOrThrow();
        assertEquals(List.of("#minecraft:pickaxes", "#minecraft:axes", "minecraft:bow"), filter.items());
        var group = example("docs/conditions/meta.md", "apoli:all_of");
        var player = PlayerLifecycle.realPlayer();
        assertFalse(com.cyberday1.neoorigins.api.NeoOriginsAPI.parseCondition(group, "guide").test(player));
        group.getAsJsonObject("conditions").addProperty("value", true);
        assertTrue(com.cyberday1.neoorigins.api.NeoOriginsAPI.parseCondition(group, "guide").test(player));
    }

    @Test
    void shardRendererUsesAnImageInTheModWithoutAnAddonResourcePack() throws IOException {
        var renderer = read("docs/CUSTOM_PROJECTILES.md").split("## Level 2:", 2)[1].split("## Level 3:", 2)[0];
        var path = Pattern.compile("fromNamespaceAndPath\\(\"([^\"]+)\", \"(textures/[^\\\"]+\\.png)\"\\)")
            .matcher(renderer);
        assertTrue(path.find());
        try (var stream = getClass().getResourceAsStream("/assets/" + path.group(1) + "/" + path.group(2))) {
            assertNotNull(stream, path.group());
            assertNotNull(javax.imageio.ImageIO.read(stream));
        }
    }

    @Test
    void readmeSwordHasFireAspectAndIsGrantedOnlyOnce() throws Exception {
        var snippet = read("example-pack/README.md").split("### `starting_equipment` power", 2)[1]
            .split("```json\\n", 2)[1].split("\\n```", 2)[0];
        var cfg = StartingEquipmentPower.Config.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(snippet)).getOrThrow();
        var shipped = JsonParser.parseString(read(
            "example-pack/data/examplepack/origins/powers/netherborn_starting_sword.json"));
        assertEquals(StartingEquipmentPower.Config.CODEC.parse(JsonOps.INSTANCE, shipped).getOrThrow(), cfg);
        var player = spy(PlayerLifecycle.realPlayer());
        var data = player.getData(OriginAttachments.originData());
        data.setHadAllOrigins(true);
        var key = ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse("minecraft:fire_aspect"));
        var fire = Holder.Reference.createStandAlone(new HolderOwner<Enchantment>() {}, key);
        var lookup = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        when(lookup.get(key)).thenReturn(Optional.of(fire));
        doReturn(true).when(player).addItem(any(ItemStack.class));
        var power = new StartingEquipmentPower();
        power.onGranted(player, cfg);
        player.setData(OriginAttachments.originData(), rejoin(data));
        power.onLogin(player, cfg);
        var grant = ArgumentCaptor.forClass(ItemStack.class);
        verify(player, times(1)).addItem(grant.capture());
        assertEquals(Items.STONE_SWORD, grant.getValue().getItem());
        assertEquals(1, grant.getValue().get(DataComponents.ENCHANTMENTS).getLevel(fire));
    }

    @Test
    void specterCancelsOnlyTheClimbingFall() {
        try {
            RealDatapack.loadWith(RealDatapack.projectPath("example-pack"));
            var specter = Identifier.parse("examplepack:specter");
            var powers = OriginDataManager.INSTANCE.getOrigin(specter).powers();
            assertTrue(powers.contains(Identifier.parse("examplepack:specter_conditional_fall")));
            assertFalse(powers.contains(Identifier.parse("examplepack:specter_no_fall_base")));
            var player = spy(PlayerLifecycle.realPlayer());
            player.getData(OriginAttachments.originData()).setOrigin(Identifier.parse("examplepack:examplepack"), specter);
            for (boolean climbing : new boolean[]{false, true, false}) {
                doReturn(climbing).when(player).onClimbable();
                var fall = mock(LivingFallEvent.class);
                when(fall.getEntity()).thenReturn(player);
                MovementPowerEvents.onLivingFall(fall);
                verify(fall, times(climbing ? 1 : 0)).setCanceled(true);
            }
            EventPowerIndex.clearAll(player.getUUID());
        } finally {
            RealDatapack.restoreShipped();
        }
    }

    @Test
    void structureTagWinsAndNoSkyRequirementAlsoAllowsExposedLand() throws Exception {
        var spec = LocationCondition.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
            {"structure_tag":"test:castles","structure":"test:tower","biome":"test:marsh","can_see_sky":false}"""))
            .getOrThrow();
        assertTrue(spec.usesStructureSearch());
        assertFalse(spec.usesBiomeSearch());
        assertFalse(spec.formatSummary().contains("underground"));
        assertFalse(spec.formatSummary().contains("Marsh"));
        var level = mock(ServerLevel.class);
        var tag = TagKey.create(Registries.STRUCTURE, Identifier.parse("test:castles"));
        var center = new BlockPos(10, 64, 10);
        when(level.findNearestMapStructure(tag, BlockPos.ZERO, 6400, false)).thenReturn(center);
        assertEquals(Optional.of(center), spec.locateStructureCenter(level, BlockPos.ZERO));
        assertTrue(LocationCondition.CODEC.parse(JsonOps.INSTANCE,
            JsonParser.parseString("{\"min_y\":30,\"can_see_sky\":false}")).getOrThrow().isEmpty());
        when(level.getBlockState(any(BlockPos.class))).thenAnswer(call ->
            ((BlockPos) call.getArgument(0)).getY() < 64 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        when(level.getFluidState(any(BlockPos.class))).thenReturn(Fluids.EMPTY.defaultFluidState());
        var land = LocationCondition.class.getDeclaredMethod("isLandColumn", ServerLevel.class,
            int.class, int.class, int.class, boolean.class);
        land.setAccessible(true);
        for (boolean exposed : new boolean[]{false, true}) {
            when(level.canSeeSky(any(BlockPos.class))).thenReturn(exposed);
            assertEquals(true, land.invoke(null, level, 0, 64, 0, spec.canSeeSky().orElseThrow()));
            assertEquals(exposed, land.invoke(null, level, 0, 64, 0, true));
        }
    }
}
