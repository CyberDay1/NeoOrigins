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
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.component.Weapon;
import net.minecraft.world.item.equipment.Equippable;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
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
    private static final Identifier MINING_ID =
        Identifier.fromNamespaceAndPath("neoorigins", "quality_mining_speed");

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

    // ── #175: the mining bonus rides block_break_speed ──────────────────────

    @Test
    void craftedToolsGetBreakSpeedNotMiningEfficiency() {
        ItemStack tool = new ItemStack(TOOL);
        QualityEquipmentPower.onItemCrafted(null, tool, config("{}"));
        var entries = miningEntries(tool.get(DataComponents.ATTRIBUTE_MODIFIERS));
        assertEquals(1, entries.size());
        var entry = entries.get(0);
        assertTrue(entry.attribute().is(Attributes.BLOCK_BREAK_SPEED));
        assertEquals(0.25, entry.modifier().amount(), 1e-9);
        assertEquals(AttributeModifier.Operation.ADD_MULTIPLIED_BASE, entry.modifier().operation());
        assertEquals(EquipmentSlotGroup.MAINHAND, entry.slot());
    }

    @Test
    void theBonusRaisesBreakSpeedOnlyInTheMainHand() {
        ItemStack tool = new ItemStack(TOOL);
        QualityEquipmentPower.onItemCrafted(null, tool, config("{}"));
        assertEquals(1.25, breakSpeedHolding(tool, EquipmentSlot.MAINHAND), 1e-9);
        assertEquals(1.0, breakSpeedHolding(tool, EquipmentSlot.OFFHAND), 1e-9);
    }

    @Test
    void restampingALegacyToolLeavesOneBreakSpeedEntry() {
        ItemStack tool = legacyTool();
        QualityEquipmentPower.onItemCrafted(null, tool, config("{}"));
        var entries = miningEntries(tool.get(DataComponents.ATTRIBUTE_MODIFIERS));
        assertEquals(1, entries.size(), "the old mining_efficiency entry must not linger beside the new one");
        assertTrue(entries.get(0).attribute().is(Attributes.BLOCK_BREAK_SPEED));
    }

    @Test
    void aLegacyEntryIsServedAsBreakSpeed() {
        ItemStack tool = legacyTool();
        var event = new ItemAttributeModifierEvent(tool, tool.get(DataComponents.ATTRIBUTE_MODIFIERS));
        QualityEquipmentPower.migrateLegacyMiningSpeed(event);
        var entries = miningEntries(event.build());
        assertEquals(1, entries.size());
        assertTrue(entries.get(0).attribute().is(Attributes.BLOCK_BREAK_SPEED));
        assertEquals(0.25, entries.get(0).modifier().amount(), 1e-9);
        assertEquals(EquipmentSlotGroup.MAINHAND, entries.get(0).slot());
    }

    @Test
    void aStackWithBothEntriesKeepsOnlyTheNewOne() {
        ItemStack tool = legacyTool();
        var both = tool.get(DataComponents.ATTRIBUTE_MODIFIERS).withModifierAdded(Attributes.BLOCK_BREAK_SPEED,
            new AttributeModifier(MINING_ID, 0.5, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
            EquipmentSlotGroup.MAINHAND);
        var event = new ItemAttributeModifierEvent(tool, both);
        QualityEquipmentPower.migrateLegacyMiningSpeed(event);
        var entries = miningEntries(event.build());
        assertEquals(1, entries.size());
        assertEquals(0.5, entries.get(0).modifier().amount(), 1e-9);
    }

    @Test
    void aSmithingUpgradeMovesALegacyEntryToBreakSpeed() {
        ItemStack input = legacyTool();
        ItemStack result = new ItemStack(TOOL);
        result.set(DataComponents.ATTRIBUTE_MODIFIERS, input.get(DataComponents.ATTRIBUTE_MODIFIERS));
        QualityEquipmentPower.onSmithingUpgrade(input, result);
        var entries = miningEntries(result.get(DataComponents.ATTRIBUTE_MODIFIERS));
        assertEquals(1, entries.size());
        assertTrue(entries.get(0).attribute().is(Attributes.BLOCK_BREAK_SPEED));
    }

    // ── #175: item_condition scopes the power ───────────────────────────────

    @Test
    void noItemConditionChangesNothing() {
        var config = config("{}");
        assertTrue(config.itemCondition().isEmpty());
        for (var item : List.of(WEAPON, TOOL, HELMET, RANGED, PLAIN, PLAIN_WEAPON)) {
            ItemStack stack = new ItemStack(item);
            assertEquals(QualityEquipmentPower.classify(stack, null), QualityEquipmentPower.classify(stack, config), item.toString());
        }
        ItemStack weapon = new ItemStack(WEAPON);
        QualityEquipmentPower.onItemCrafted(null, weapon, config);
        int base = WEAPON.components().get(DataComponents.MAX_DAMAGE);
        assertEquals(base + (int) Math.ceil(base * 0.10), weapon.getMaxDamage());
    }

    @Test
    void aMatchingItemIsStamped() {
        ItemStack tool = new ItemStack(TOOL);
        QualityEquipmentPower.onItemCrafted(null, tool, toolOnly());
        assertEquals(1, miningEntries(tool.get(DataComponents.ATTRIBUTE_MODIFIERS)).size());
        int base = TOOL.components().get(DataComponents.MAX_DAMAGE);
        assertEquals(base + (int) Math.ceil(base * 0.10), tool.getMaxDamage());
    }

    @Test
    void aNonMatchingItemGetsNothing() {
        var config = toolOnly();
        ItemStack weapon = new ItemStack(WEAPON);
        assertFalse(QualityEquipmentPower.isQualityEligible(weapon, config));
        QualityEquipmentPower.onItemCrafted(null, weapon, config);
        assertTrue(weapon.getComponentsPatch().isEmpty(), "non-matching stack was modified");
    }

    @Test
    void anItemConditionMustBeAnObject() {
        JsonObject obj = JsonParser.parseString("""
            {"item_condition": "minecraft:diamond_pickaxe"}""").getAsJsonObject();
        assertTrue(QualityEquipmentPower.Config.CODEC.parse(JsonOps.INSTANCE, obj).isError());
    }

    @Test
    void theItemConditionEncodesBackAsWritten() {
        var config = toolOnly();
        var encoded = QualityEquipmentPower.Config.CODEC.encodeStart(JsonOps.INSTANCE, config).getOrThrow();
        assertEquals(toolOnlyJson().get("item_condition"), encoded.getAsJsonObject().get("item_condition"));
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

    /** A config whose item_condition matches only TOOL, by id. */
    private static JsonObject toolOnlyJson() {
        String toolId = BuiltInRegistries.ITEM.getKey(TOOL).toString();
        return JsonParser.parseString("{\"item_condition\": {\"type\": \"origins:ingredient\", "
            + "\"ingredient\": {\"item\": \"" + toolId + "\"}}}").getAsJsonObject();
    }

    private static QualityEquipmentPower.Config toolOnly() {
        return QualityEquipmentPower.Config.CODEC.parse(JsonOps.INSTANCE, toolOnlyJson()).getOrThrow();
    }

    /** A tool as an older version stamped it: the bonus on mining_efficiency. */
    private static ItemStack legacyTool() {
        ItemStack tool = new ItemStack(TOOL);
        tool.set(DataComponents.ATTRIBUTE_MODIFIERS, tool.getAttributeModifiers()
            .withModifierAdded(Attributes.MINING_EFFICIENCY,
                new AttributeModifier(MINING_ID, 0.25, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
                EquipmentSlotGroup.MAINHAND));
        return tool;
    }

    private static List<ItemAttributeModifiers.Entry> miningEntries(ItemAttributeModifiers modifiers) {
        return modifiers.modifiers().stream().filter(e -> e.modifier().id().equals(MINING_ID)).toList();
    }

    /** What LivingEntity#collectEquipmentChanges does with a stack entering {@code slot}. */
    private static double breakSpeedHolding(ItemStack stack, EquipmentSlot slot) {
        AttributeMap attributes = new AttributeMap(Player.createAttributes().build());
        stack.forEachModifier(slot, (attribute, modifier) -> {
            var instance = attributes.getInstance(attribute);
            if (instance != null) instance.addTransientModifier(modifier);
        });
        return attributes.getValue(Attributes.BLOCK_BREAK_SPEED);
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
