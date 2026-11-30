package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.config.PowerOverridesConfig;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Expanded Combat's claymore extends plain Item, so the class-only checks never
 * gave it the attack-damage bonus. The mace stands in for it: also a plain Item
 * whose damage comes from its attribute component.
 */
class QualityEquipmentClassifierTest {

    private static final String POWER = "neoorigins:class_blacksmith_quality";
    private static final ResourceLocation ATTACK_ID =
        ResourceLocation.fromNamespaceAndPath("neoorigins", "quality_attack_damage");

    private ModConfigSpec.ConfigValue<?> swappedOut;

    @BeforeAll
    static void load() {
        RealDatapack.load();
    }

    @AfterEach
    void reset() {
        BuiltInRegistries.ITEM.resetTags();
        if (swappedOut != null) {
            overrides().put("weapon_items", swappedOut);
            swappedOut = null;
            RealDatapack.restoreShipped();
        }
    }

    @Test
    void vanillaGearKeepsItsCategories() {
        var sword = QualityEquipmentPower.classify(new ItemStack(Items.DIAMOND_SWORD), null);
        assertTrue(sword.weapon());
        assertFalse(sword.tool());

        var pickaxe = QualityEquipmentPower.classify(new ItemStack(Items.DIAMOND_PICKAXE), null);
        assertTrue(pickaxe.tool());
        assertFalse(pickaxe.weapon(), "pickaxes carry main-hand attack damage but are not weapons");

        var axe = QualityEquipmentPower.classify(new ItemStack(Items.IRON_AXE), null);
        assertTrue(axe.tool() && axe.weapon());

        var chest = QualityEquipmentPower.classify(new ItemStack(Items.DIAMOND_CHESTPLATE), null);
        assertTrue(chest.armor());
        assertEquals(EquipmentSlot.CHEST, chest.armorSlot());

        var bow = QualityEquipmentPower.classify(new ItemStack(Items.BOW), null);
        assertFalse(bow.weapon() || bow.tool() || bow.armor());
        assertTrue(bow.damageable());

        assertFalse(QualityEquipmentPower.isQualityEligible(new ItemStack(Items.STICK)));
        assertFalse(QualityEquipmentPower.isQualityEligible(ItemStack.EMPTY));
    }

    @Test
    void aPlainItemWithMainHandAttackDamageIsAWeapon() {
        var mace = QualityEquipmentPower.classify(new ItemStack(Items.MACE), null);
        assertTrue(mace.weapon());
        assertFalse(mace.tool());
    }

    @Test
    void onlyPositiveMainHandAttackDamageCounts() {
        assertTrue(QualityEquipmentPower.addsMainHandAttackDamage(damage(4, EquipmentSlotGroup.MAINHAND)));
        assertTrue(QualityEquipmentPower.addsMainHandAttackDamage(damage(4, EquipmentSlotGroup.HAND)));
        assertFalse(QualityEquipmentPower.addsMainHandAttackDamage(damage(4, EquipmentSlotGroup.OFFHAND)));
        assertFalse(QualityEquipmentPower.addsMainHandAttackDamage(damage(4, EquipmentSlotGroup.ANY)));
        assertFalse(QualityEquipmentPower.addsMainHandAttackDamage(damage(-1, EquipmentSlotGroup.MAINHAND)));
        assertFalse(QualityEquipmentPower.addsMainHandAttackDamage(ItemAttributeModifiers.EMPTY));
    }

    @Test
    void anItemInTheSwordsTagIsAWeapon() {
        bind(ItemTags.SWORDS, Items.STICK);
        assertTrue(QualityEquipmentPower.classify(new ItemStack(Items.STICK), null).weapon());
    }

    @Test
    void forcedItemsJoinTheirCategoryAndJunkEntriesAreHarmless() {
        var config = config("""
            {"weapon_items": ["", "Not An Id", "#mymod:missing", "mymod:missing", "minecraft:stick"]}""");
        var stick = QualityEquipmentPower.classify(new ItemStack(Items.STICK), config);
        assertTrue(stick.weapon());
        assertTrue(QualityEquipmentPower.isQualityEligible(new ItemStack(Items.STICK), config));

        var junkOnly = config("""
            {"weapon_items": ["", "Not An Id", "#mymod:missing", "mymod:missing"]}""");
        assertFalse(QualityEquipmentPower.isQualityEligible(new ItemStack(Items.STICK), junkOnly));
    }

    @Test
    void forcedArmorTakesItsEquipSlotOrNone() {
        var config = config("""
            {"armor_items": ["minecraft:carved_pumpkin", "minecraft:stick"]}""");
        var pumpkin = QualityEquipmentPower.classify(new ItemStack(Items.CARVED_PUMPKIN), config);
        assertTrue(pumpkin.armor());
        assertEquals(EquipmentSlot.HEAD, pumpkin.armorSlot());

        var stick = QualityEquipmentPower.classify(new ItemStack(Items.STICK), config);
        assertTrue(stick.armor());
        assertNull(stick.armorSlot(), "no armor slot means no toughness");
    }

    @Test
    void exclusionWinsOverEverything() {
        bind(ItemTags.SWORDS, Items.DIAMOND_SWORD);
        var byId = config("""
            {"excluded_items": ["minecraft:diamond_sword"], "weapon_items": ["minecraft:diamond_sword"]}""");
        assertFalse(QualityEquipmentPower.isQualityEligible(new ItemStack(Items.DIAMOND_SWORD), byId));
        var byTag = config("""
            {"excluded_items": ["#minecraft:swords"]}""");
        assertFalse(QualityEquipmentPower.isQualityEligible(new ItemStack(Items.DIAMOND_SWORD), byTag));
        assertTrue(QualityEquipmentPower.isQualityEligible(new ItemStack(Items.IRON_AXE), byTag));
    }

    @Test
    void craftingAPlainItemWeaponAddsTheAttackBonus() {
        ItemStack mace = new ItemStack(Items.MACE);
        QualityEquipmentPower.onItemCrafted(null, mace, config("{}"));
        boolean found = mace.get(DataComponents.ATTRIBUTE_MODIFIERS).modifiers().stream()
            .anyMatch(e -> e.modifier().id().equals(ATTACK_ID));
        assertTrue(found, "mace got no quality attack-damage modifier");
    }

    @Test
    void excludedItemsGetNoDurabilityEither() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        QualityEquipmentPower.onItemCrafted(null, sword, config("""
            {"excluded_items": ["minecraft:diamond_sword"]}"""));
        assertNull(sword.getComponentsPatch().get(DataComponents.MAX_DAMAGE));
        assertNull(sword.getComponentsPatch().get(DataComponents.ATTRIBUTE_MODIFIERS));
    }

    @Test
    void overrideDefaultsMatchTheCodecDefaults() {
        var codec = config("{}");
        Map<String, ModConfigSpec.ConfigValue<?>> fields = overrides();
        assertEquals(codec.bonusAttackDamage(), ((Number) fields.get("bonus_attack_damage").getDefault()).doubleValue(), 1e-9);
        assertEquals(codec.bonusMiningSpeed(), ((Number) fields.get("bonus_mining_speed").getDefault()).doubleValue(), 1e-9);
        assertEquals(codec.bonusArmorToughness(), ((Number) fields.get("bonus_armor_toughness").getDefault()).doubleValue(), 1e-9);
        assertEquals(codec.durabilityMultiplier(), ((Number) fields.get("durability_multiplier").getDefault()).doubleValue(), 1e-9);
        for (String list : List.of("weapon_items", "tool_items", "armor_items", "excluded_items")) {
            assertEquals(List.of(), fields.get(list).getDefault(), list);
        }
    }

    @Test
    void aListOverrideReachesTheLoadedPower() {
        Map<String, ModConfigSpec.ConfigValue<?>> fields = overrides();
        swappedOut = fields.get("weapon_items");
        @SuppressWarnings("unchecked")
        ModConfigSpec.ConfigValue<Object> cv = Mockito.mock(ModConfigSpec.ConfigValue.class);
        List<String> value = List.of("expanded_combat:iron_claymore", "#c:tools/melee_weapon");
        Mockito.when(cv.get()).thenReturn(value);
        Mockito.when(cv.getDefault()).thenReturn(List.of());
        fields.put("weapon_items", cv);
        RealDatapack.restoreShipped();

        var holder = PowerDataManager.INSTANCE.getPower(ResourceLocation.parse(POWER));
        var loaded = (QualityEquipmentPower.Config) holder.config();
        assertEquals(value, loaded.weaponItems());
        assertFalse(loaded.interceptMenus().isEmpty(), "the shipped intercept_menus must survive");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, ModConfigSpec.ConfigValue<?>> overrides() {
        try {
            var f = PowerOverridesConfig.class.getDeclaredField("POWER_OVERRIDES");
            f.setAccessible(true);
            return ((Map<String, Map<String, ModConfigSpec.ConfigValue<?>>>) f.get(null)).get(POWER);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static QualityEquipmentPower.Config config(String json) {
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        return QualityEquipmentPower.Config.CODEC.parse(JsonOps.INSTANCE, obj).getOrThrow();
    }

    private static ItemAttributeModifiers damage(double amount, EquipmentSlotGroup group) {
        return ItemAttributeModifiers.builder()
            .add(Attributes.ATTACK_DAMAGE,
                new AttributeModifier(ResourceLocation.fromNamespaceAndPath("test", "dmg"), amount,
                    AttributeModifier.Operation.ADD_VALUE), group)
            .build();
    }

    private static void bind(TagKey<Item> tag, Item... items) {
        List<Holder<Item>> members = new java.util.ArrayList<>();
        for (Item item : items) members.add(item.builtInRegistryHolder());
        BuiltInRegistries.ITEM.bindTags(Map.of(tag, members));
    }
}
