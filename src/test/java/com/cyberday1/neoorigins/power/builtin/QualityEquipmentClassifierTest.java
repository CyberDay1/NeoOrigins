package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.config.PowerOverridesConfig;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.component.Weapon;
import net.minecraft.world.item.equipment.Equippable;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Expanded Combat's claymore is a plain item whose damage comes from attribute
 * modifiers. Items here get hand-bound components (26.x binds them on a
 * datapack reload): MACE stands in for a modded weapon with no WEAPON component.
 */
class QualityEquipmentClassifierTest {

    private static final String POWER = "neoorigins:class_blacksmith_quality";
    private static final Identifier ATTACK_ID =
        Identifier.fromNamespaceAndPath("neoorigins", "quality_attack_damage");

    private static final Item PLAIN_WEAPON = Items.MACE;
    private static final Item TOOL = Items.NETHERITE_HOE;
    private static final Item WEAPON = Items.GOLDEN_SWORD;
    private static final Item HELMET = Items.CHAINMAIL_HELMET;
    private static final Item PLAIN = Items.BLAZE_ROD;
    private static final Item RANGED = Items.BOW;

    private ModConfigSpec.ConfigValue<?> swappedOut;

    @BeforeAll
    static void load() {
        RealDatapack.load();
        bind(PLAIN_WEAPON, damageable().set(DataComponents.ATTRIBUTE_MODIFIERS,
            damage(5, EquipmentSlotGroup.MAINHAND)));
        bind(TOOL, damageable()
            .set(DataComponents.TOOL, new Tool(List.of(), 1.0f, 1, true))
            .set(DataComponents.ATTRIBUTE_MODIFIERS, damage(1, EquipmentSlotGroup.MAINHAND)));
        bind(WEAPON, damageable().set(DataComponents.WEAPON, new Weapon(1)));
        bind(HELMET, damageable().set(DataComponents.EQUIPPABLE, Equippable.builder(EquipmentSlot.HEAD).build()));
        bind(PLAIN, DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64));
        bind(RANGED, damageable());
    }

    @BeforeEach
    void bindNoTags() {
        applyTags(Map.of());
    }

    @AfterEach
    void reset() {
        applyTags(Map.of());
        if (swappedOut != null) {
            overrides().put("weapon_items", swappedOut);
            swappedOut = null;
            RealDatapack.restoreShipped();
        }
    }

    @Test
    void componentGearKeepsItsCategories() {
        var weapon = QualityEquipmentPower.classify(new ItemStack(WEAPON), null);
        assertTrue(weapon.weapon());

        var tool = QualityEquipmentPower.classify(new ItemStack(TOOL), null);
        assertTrue(tool.tool());
        assertFalse(tool.weapon(), "a tool's own attack damage does not make it a weapon");

        var helmet = QualityEquipmentPower.classify(new ItemStack(HELMET), null);
        assertTrue(helmet.armor());
        assertEquals(EquipmentSlot.HEAD, helmet.armorSlot());

        var bow = QualityEquipmentPower.classify(new ItemStack(RANGED), null);
        assertFalse(bow.weapon() || bow.tool() || bow.armor());
        assertTrue(bow.damageable());

        assertFalse(QualityEquipmentPower.isQualityEligible(new ItemStack(PLAIN)));
        assertFalse(QualityEquipmentPower.isQualityEligible(ItemStack.EMPTY));
    }

    @Test
    void aPlainItemWithMainHandAttackDamageIsAWeapon() {
        var plain = QualityEquipmentPower.classify(new ItemStack(PLAIN_WEAPON), null);
        assertTrue(plain.weapon());
        assertFalse(plain.tool());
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
        applyTags(Map.of(ItemTags.SWORDS, List.of(PLAIN.builtInRegistryHolder())));
        assertTrue(QualityEquipmentPower.classify(new ItemStack(PLAIN), null).weapon());
    }

    @Test
    void forcedItemsJoinTheirCategoryAndJunkEntriesAreHarmless() {
        String plainId = BuiltInRegistries.ITEM.getKey(PLAIN).toString();
        var config = config("{\"weapon_items\": [\"\", \"Not An Id\", \"#mymod:missing\", \"mymod:missing\", \""
            + plainId + "\"]}");
        assertTrue(QualityEquipmentPower.classify(new ItemStack(PLAIN), config).weapon());
        assertTrue(QualityEquipmentPower.isQualityEligible(new ItemStack(PLAIN), config));

        var junkOnly = config("""
            {"weapon_items": ["", "Not An Id", "#mymod:missing", "mymod:missing"]}""");
        assertFalse(QualityEquipmentPower.isQualityEligible(new ItemStack(PLAIN), junkOnly));
    }

    @Test
    void forcedArmorWithoutASlotGetsNoToughnessSlot() {
        String plainId = BuiltInRegistries.ITEM.getKey(PLAIN).toString();
        var plain = QualityEquipmentPower.classify(new ItemStack(PLAIN),
            config("{\"armor_items\": [\"" + plainId + "\"]}"));
        assertTrue(plain.armor());
        assertNull(plain.armorSlot(), "no armor slot means no toughness");
    }

    @Test
    void exclusionWinsOverEverything() {
        String weaponId = BuiltInRegistries.ITEM.getKey(WEAPON).toString();
        applyTags(Map.of(ItemTags.SWORDS, List.of(WEAPON.builtInRegistryHolder())));
        var byId = config("{\"excluded_items\": [\"" + weaponId + "\"], \"weapon_items\": [\"" + weaponId + "\"]}");
        assertFalse(QualityEquipmentPower.isQualityEligible(new ItemStack(WEAPON), byId));
        var byTag = config("""
            {"excluded_items": ["#minecraft:swords"]}""");
        assertFalse(QualityEquipmentPower.isQualityEligible(new ItemStack(WEAPON), byTag));
        assertTrue(QualityEquipmentPower.isQualityEligible(new ItemStack(TOOL), byTag));
    }

    @Test
    void craftingAPlainItemWeaponAddsTheAttackBonus() {
        ItemStack stack = new ItemStack(PLAIN_WEAPON);
        QualityEquipmentPower.onItemCrafted(null, stack, config("{}"));
        boolean found = stack.get(DataComponents.ATTRIBUTE_MODIFIERS).modifiers().stream()
            .anyMatch(e -> e.modifier().id().equals(ATTACK_ID));
        assertTrue(found, "plain weapon got no quality attack-damage modifier");
    }

    @Test
    void excludedItemsGetNoDurabilityEither() {
        String weaponId = BuiltInRegistries.ITEM.getKey(WEAPON).toString();
        ItemStack stack = new ItemStack(WEAPON);
        QualityEquipmentPower.onItemCrafted(null, stack, config("{\"excluded_items\": [\"" + weaponId + "\"]}"));
        assertTrue(stack.getComponentsPatch().isEmpty(), "excluded stack was modified");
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

        var holder = PowerDataManager.INSTANCE.getPower(Identifier.parse(POWER));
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
                new AttributeModifier(Identifier.fromNamespaceAndPath("test", "dmg"), amount,
                    AttributeModifier.Operation.ADD_VALUE), group)
            .build();
    }

    private static DataComponentMap.Builder damageable() {
        return DataComponentMap.builder()
            .set(DataComponents.MAX_STACK_SIZE, 1)
            .set(DataComponents.MAX_DAMAGE, 250)
            .set(DataComponents.DAMAGE, 0);
    }

    private static void bind(Item item, DataComponentMap.Builder components) {
        item.builtInRegistryHolder().bindComponents(components.build());
    }

    private static void applyTags(Map<TagKey<Item>, List<Holder<Item>>> tags) {
        BuiltInRegistries.ITEM.prepareTagReload(new TagLoader.LoadResult<>(Registries.ITEM, tags)).apply();
    }
}
