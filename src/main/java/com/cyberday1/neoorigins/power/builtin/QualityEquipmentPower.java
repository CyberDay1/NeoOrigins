package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.api.power.PowerConfiguration;
import com.cyberday1.neoorigins.api.power.PowerType;
import com.cyberday1.neoorigins.compat.condition.ItemCondition;
import com.cyberday1.neoorigins.compat.condition.ItemConditionParser;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/**
 * Blacksmith quality craftsmanship — equipment the player crafts or upgrades
 * at a smithing table receives bonus attributes:
 * <ul>
 *   <li>Tools (pickaxe, axe, shovel, hoe, shears): +block break speed</li>
 *   <li>Weapons (sword, axe, trident, and any non-tool whose default
 *       attributes add main-hand attack damage): +attack damage</li>
 *   <li>Armor (helmet, chest, legs, boots): +armor toughness</li>
 *   <li>All damageable items: +10% max durability</li>
 * </ul>
 * What counts as which is decided by {@link #classify}; packs widen it with
 * {@code weapon_items}/{@code tool_items}/{@code armor_items} and narrow it
 * with {@code excluded_items}; {@code item_condition} limits the whole power
 * to the stacks it matches.
 *
 * <p>Called from {@link com.cyberday1.neoorigins.event.CraftingPowerEvents}
 * on crafting and smithing events.
 */
public class QualityEquipmentPower extends PowerType<QualityEquipmentPower.Config> {

    // Rides BLOCK_BREAK_SPEED (base 1.0). Before #175 it rode MINING_EFFICIENCY,
    // whose base is 0, so the percent-of-base bonus was always 0. The id is kept:
    // stripModifier matches by id on any attribute, so restamping replaces the
    // old entry, and migrateLegacyMiningSpeed moves it on items never restamped.
    private static final ResourceLocation QUALITY_MINING_SPEED =
        ResourceLocation.fromNamespaceAndPath("neoorigins", "quality_mining_speed");
    private static final ResourceLocation QUALITY_ATTACK_DAMAGE =
        ResourceLocation.fromNamespaceAndPath("neoorigins", "quality_attack_damage");
    // Armor toughness uses a UNIQUE id per equipment slot. An AttributeInstance
    // dedupes modifiers by their ResourceLocation id, so a single shared id would
    // collapse all four worn pieces of a full set into ONE +toughness instead of
    // four (GitHub full-set bug). Mining-speed/attack-damage stay single-id because
    // only one held item is ever in play, so they never collide.
    private static final ResourceLocation QUALITY_ARMOR_TOUGHNESS_HEAD =
        ResourceLocation.fromNamespaceAndPath("neoorigins", "quality_armor_toughness_head");
    private static final ResourceLocation QUALITY_ARMOR_TOUGHNESS_CHEST =
        ResourceLocation.fromNamespaceAndPath("neoorigins", "quality_armor_toughness_chest");
    private static final ResourceLocation QUALITY_ARMOR_TOUGHNESS_LEGS =
        ResourceLocation.fromNamespaceAndPath("neoorigins", "quality_armor_toughness_legs");
    private static final ResourceLocation QUALITY_ARMOR_TOUGHNESS_FEET =
        ResourceLocation.fromNamespaceAndPath("neoorigins", "quality_armor_toughness_feet");

    public record Config(
        double bonusMiningSpeed,
        double bonusAttackDamage,
        double bonusArmorToughness,
        double durabilityMultiplier,
        String type,
        List<String> interceptMenus,
        List<String> weaponItems,
        List<String> toolItems,
        List<String> armorItems,
        List<String> excludedItems,
        Optional<ItemFilter> itemCondition
    ) implements PowerConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.DOUBLE.optionalFieldOf("bonus_mining_speed", 0.25).forGetter(Config::bonusMiningSpeed),
            Codec.DOUBLE.optionalFieldOf("bonus_attack_damage", 0.20).forGetter(Config::bonusAttackDamage),
            Codec.DOUBLE.optionalFieldOf("bonus_armor_toughness", 1.0).forGetter(Config::bonusArmorToughness),
            Codec.DOUBLE.optionalFieldOf("durability_multiplier", 0.10).forGetter(Config::durabilityMultiplier),
            Codec.STRING.optionalFieldOf("type", "").forGetter(Config::type),
            // Data-driven soft-dep hook: menu-type ids (e.g. Overgeared's smithing
            // anvils) whose result slot should also trigger the quality buff when
            // taken. Unknown ids simply never match, so this is harmless when the
            // referenced mod is absent. Appended last to keep the CODEC field order
            // stable for existing packs.
            Codec.STRING.listOf().optionalFieldOf("intercept_menus", List.of())
                .forGetter(Config::interceptMenus),
            // Item ids or #tags forced into a category, or out of all of them.
            // Unknown entries never match. Appended last for codec order stability.
            Codec.STRING.listOf().optionalFieldOf("weapon_items", List.of()).forGetter(Config::weaponItems),
            Codec.STRING.listOf().optionalFieldOf("tool_items", List.of()).forGetter(Config::toolItems),
            Codec.STRING.listOf().optionalFieldOf("armor_items", List.of()).forGetter(Config::armorItems),
            Codec.STRING.listOf().optionalFieldOf("excluded_items", List.of()).forGetter(Config::excludedItems),
            // Absent = every recognised item, as before. Appended last for codec order stability.
            ItemFilter.CODEC.optionalFieldOf("item_condition").forGetter(Config::itemCondition)
        ).apply(inst, Config::new));
    }

    /**
     * A parsed {@code item_condition}, kept beside its JSON so the config
     * encodes back to what the pack wrote. Uses the shared Apoli item-condition
     * parser, as {@code restrict_items} and {@code action_on_event} do.
     */
    public record ItemFilter(JsonObject json, ItemCondition condition) {
        static final Codec<ItemFilter> CODEC = Codec.PASSTHROUGH.comapFlatMap(
            dynamic -> {
                JsonElement json = dynamic.convert(JsonOps.INSTANCE).getValue();
                if (!json.isJsonObject()) {
                    return DataResult.error(() -> "quality_equipment: item_condition must be a JSON object");
                }
                JsonObject obj = json.getAsJsonObject();
                return DataResult.success(new ItemFilter(obj, ItemConditionParser.parse(obj)));
            },
            filter -> new Dynamic<>(JsonOps.INSTANCE, filter.json()));

        public boolean test(ItemStack stack) { return condition.test(stack); }
    }

    @Override
    public Codec<Config> codec() { return Config.CODEC; }

    /** What a stack counts as for the quality bonuses. {@code armorSlot} is null when no toughness applies. */
    public record Gear(boolean tool, boolean weapon, boolean armor, @Nullable EquipmentSlot armorSlot,
                       boolean damageable) {
        static final Gear NONE = new Gear(false, false, false, null, false);
        public boolean any() { return tool || weapon || armor || damageable; }
    }

    private static final List<TagKey<Item>> TOOL_TAGS = List.of(
        ItemTags.PICKAXES, ItemTags.AXES, ItemTags.SHOVELS, ItemTags.HOES,
        Tags.Items.MINING_TOOL_TOOLS, Tags.Items.TOOLS_SHEAR);
    private static final List<TagKey<Item>> WEAPON_TAGS = List.of(
        ItemTags.SWORDS, ItemTags.AXES, Tags.Items.MELEE_WEAPON_TOOLS, Tags.Items.TOOLS_SPEAR);

    /**
     * The one classifier behind {@link #isQualityEligible} and {@link #onItemCrafted}.
     * {@code config} adds the pack's forced and excluded items and its item_condition
     * (a stack failing it gets nothing); null = auto-detection only.
     */
    public static Gear classify(ItemStack stack, @Nullable Config config) {
        if (stack.isEmpty()) return Gear.NONE;
        if (config != null && matchesAny(stack, config.excludedItems())) return Gear.NONE;
        if (config != null && config.itemCondition().isPresent()
                && !config.itemCondition().get().test(stack)) return Gear.NONE;
        Item item = stack.getItem();
        boolean tool = item instanceof DiggerItem || item instanceof ShearsItem || hasAnyTag(stack, TOOL_TAGS);
        boolean weapon = item instanceof SwordItem || item instanceof AxeItem || item instanceof TridentItem
            || hasAnyTag(stack, WEAPON_TAGS)
            // Modded weapons that extend plain Item (Expanded Combat). Tools are
            // skipped: pickaxes carry main-hand attack damage too.
            || (!tool && addsMainHandAttackDamage(defaultModifiers(stack)));
        boolean armor = item instanceof ArmorItem || stack.is(Tags.Items.ARMORS);
        if (config != null) {
            tool |= matchesAny(stack, config.toolItems());
            weapon |= matchesAny(stack, config.weaponItems());
            armor |= matchesAny(stack, config.armorItems());
        }
        EquipmentSlot slot = armor ? armorSlot(stack) : null;
        return new Gear(tool, weapon, armor, slot, stack.isDamageableItem());
    }

    /** Auto-detected eligibility (no pack lists): tools, weapons, armor, or any damageable item. */
    public static boolean isQualityEligible(ItemStack stack) {
        return classify(stack, null).any();
    }

    /** Eligibility under one power's config, forced and excluded items included. */
    public static boolean isQualityEligible(ItemStack stack, Config config) {
        return classify(stack, config).any();
    }

    /** True if any entry adds positive attack damage while held in the main hand. */
    static boolean addsMainHandAttackDamage(ItemAttributeModifiers modifiers) {
        for (var entry : modifiers.modifiers()) {
            if (!entry.attribute().is(Attributes.ATTACK_DAMAGE)) continue;
            EquipmentSlotGroup group = entry.slot();
            if ((group == EquipmentSlotGroup.MAINHAND || group == EquipmentSlotGroup.HAND)
                    && entry.modifier().amount() > 0) {
                return true;
            }
        }
        return false;
    }

    /** The item's own default modifiers: prototype component, else the stack-sensitive default. */
    private static ItemAttributeModifiers defaultModifiers(ItemStack stack) {
        ItemAttributeModifiers proto = stack.getItem().components()
            .getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        return proto.modifiers().isEmpty() ? stack.getItem().getDefaultAttributeModifiers(stack) : proto;
    }

    private static boolean hasAnyTag(ItemStack stack, List<TagKey<Item>> tags) {
        for (TagKey<Item> tag : tags) {
            if (stack.is(tag)) return true;
        }
        return false;
    }

    /** Entries are item ids or {@code #tag} ids; malformed or unknown ones never match. */
    static boolean matchesAny(ItemStack stack, List<String> entries) {
        for (String entry : entries) {
            if (entry == null || entry.isEmpty()) continue;
            if (entry.startsWith("#")) {
                ResourceLocation tagId = ResourceLocation.tryParse(entry.substring(1));
                if (tagId != null && stack.is(TagKey.create(Registries.ITEM, tagId))) return true;
            } else {
                ResourceLocation id = ResourceLocation.tryParse(entry);
                if (id == null) continue;
                var item = BuiltInRegistries.ITEM.getOptional(id);
                if (item.isPresent() && stack.is(item.get())) return true;
            }
        }
        return false;
    }

    /**
     * Slot for the toughness bonus. {@code ArmorItem} keeps its own slot; anything
     * else must resolve to head/chest/legs/feet or gets no toughness.
     */
    @Nullable
    static EquipmentSlot armorSlot(ItemStack stack) {
        if (stack.getItem() instanceof ArmorItem armorItem) return armorItem.getEquipmentSlot();
        EquipmentSlot slot = stack.getEquipmentSlot();
        if (slot == null) {
            Equipable equipable = Equipable.get(stack);
            if (equipable != null) slot = equipable.getEquipmentSlot();
        }
        if (slot == null) {
            if (stack.is(ItemTags.HEAD_ARMOR)) slot = EquipmentSlot.HEAD;
            else if (stack.is(ItemTags.CHEST_ARMOR)) slot = EquipmentSlot.CHEST;
            else if (stack.is(ItemTags.LEG_ARMOR)) slot = EquipmentSlot.LEGS;
            else if (stack.is(ItemTags.FOOT_ARMOR)) slot = EquipmentSlot.FEET;
        }
        if (slot == null) return null;
        return switch (slot) {
            case HEAD, CHEST, LEGS, FEET -> slot;
            default -> null;
        };
    }

    public static void onItemCrafted(ServerPlayer player, ItemStack stack, Config config) {
        Gear gear = classify(stack, config);
        if (!gear.any()) return;
        boolean isTool = gear.tool();
        boolean isWeapon = gear.weapon();
        EquipmentSlot armorSlot = gear.armor() ? gear.armorSlot() : null;

        // Seed from the EFFECTIVE attribute modifiers, not the raw component.
        // Freshly crafted armor/tools usually have no ATTRIBUTE_MODIFIERS
        // component patch — their base stats come from
        // Item#getDefaultAttributeModifiers(stack). Reading the raw component
        // (or item.getDefaultAttributeModifiers() no-arg) returns EMPTY there,
        // so the stack.set(...) below would wipe all base armor/tool/weapon
        // stats (GitHub #89 / #67). ItemStack#getAttributeModifiers() resolves
        // component → item default → stack-sensitive default correctly.
        ItemAttributeModifiers modifiers = stack.getAttributeModifiers();

        if (isTool && config.bonusMiningSpeed > 0) {
            // Same id as the old MINING_EFFICIENCY entry, so the strip drops that too.
            modifiers = stripModifier(modifiers, QUALITY_MINING_SPEED)
                .withModifierAdded(Attributes.BLOCK_BREAK_SPEED,
                    new AttributeModifier(QUALITY_MINING_SPEED,
                        config.bonusMiningSpeed, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
                    EquipmentSlotGroup.MAINHAND);
        }

        if (isWeapon && config.bonusAttackDamage > 0) {
            modifiers = stripModifier(modifiers, QUALITY_ATTACK_DAMAGE)
                .withModifierAdded(Attributes.ATTACK_DAMAGE,
                    new AttributeModifier(QUALITY_ATTACK_DAMAGE,
                        config.bonusAttackDamage, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
                    EquipmentSlotGroup.MAINHAND);
        }

        if (armorSlot != null && config.bonusArmorToughness > 0) {
            EquipmentSlotGroup slot = switch (armorSlot) {
                case HEAD  -> EquipmentSlotGroup.HEAD;
                case CHEST -> EquipmentSlotGroup.CHEST;
                case LEGS  -> EquipmentSlotGroup.LEGS;
                case FEET  -> EquipmentSlotGroup.FEET;
                default    -> EquipmentSlotGroup.ARMOR;
            };
            // Per-slot id so a full worn set stacks to +4 instead of deduping to +1.
            ResourceLocation toughnessId = switch (armorSlot) {
                case HEAD  -> QUALITY_ARMOR_TOUGHNESS_HEAD;
                case CHEST -> QUALITY_ARMOR_TOUGHNESS_CHEST;
                case LEGS  -> QUALITY_ARMOR_TOUGHNESS_LEGS;
                case FEET  -> QUALITY_ARMOR_TOUGHNESS_FEET;
                default    -> QUALITY_ARMOR_TOUGHNESS_CHEST;
            };
            modifiers = stripModifier(modifiers, toughnessId)
                .withModifierAdded(Attributes.ARMOR_TOUGHNESS,
                    new AttributeModifier(toughnessId,
                        config.bonusArmorToughness, AttributeModifier.Operation.ADD_VALUE),
                    slot);
        }

        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, modifiers);

        // Durability boost — increase max damage (durability) by the configured
        // multiplier, computed against the ITEM'S OWN default durability (the
        // prototype value), never the stack's current component. Reading
        // stack.getMaxDamage() here re-reads any previously applied absolute
        // value, which compounds on re-application and goes stale after a
        // smithing upgrade (GitHub #103).
        if (gear.damageable() && config.durabilityMultiplier > 0) {
            applyDurabilityBonus(stack, config.durabilityMultiplier);
        }
    }

    /** CUSTOM_DATA key recording the quality durability multiplier applied to a stack. */
    private static final String DURABILITY_MULTIPLIER_KEY = "neoorigins:quality_durability_multiplier";

    /**
     * Recompute quality data when a smithing-table upgrade is taken (GitHub #103).
     * Vanilla smithing copies the source item's components onto the output, so the
     * absolute {@code MAX_DAMAGE} / {@code ATTRIBUTE_MODIFIERS} snapshots written
     * at craft time carry the OLD material's values — a netherite pickaxe kept
     * diamond-level durability forever. Re-derives both against the upgraded
     * item's own base stats. Called from
     * {@link com.cyberday1.neoorigins.mixin.SmithingMenuTakeMixin} via
     * {@link com.cyberday1.neoorigins.event.CraftingPowerEvents#onSmithingTake}
     * BEFORE the input slots shrink, so {@code baseInput} is the pre-upgrade item.
     */
    public static void onSmithingUpgrade(ItemStack baseInput, ItemStack result) {
        if (result.isEmpty()) return;
        refreshAttributeSnapshot(result);
        refreshDurability(baseInput, result);
    }

    /**
     * Apply the durability bonus relative to the item's prototype max damage and
     * record the multiplier in CUSTOM_DATA so a later smithing upgrade can
     * recompute against the upgraded item's base. Idempotent.
     */
    private static void applyDurabilityBonus(ItemStack stack, double multiplier) {
        int base = defaultMaxDamage(stack);
        if (base <= 0) return;
        int bonus = (int) Math.ceil(base * multiplier);
        stack.set(DataComponents.MAX_DAMAGE, base + bonus);
        net.minecraft.world.item.component.CustomData.update(DataComponents.CUSTOM_DATA, stack,
            tag -> tag.putDouble(DURABILITY_MULTIPLIER_KEY, multiplier));
    }

    /** The item's own (prototype) MAX_DAMAGE, ignoring any stack component patch. */
    private static int defaultMaxDamage(ItemStack stack) {
        return stack.getItem().components().getOrDefault(DataComponents.MAX_DAMAGE, 0);
    }

    /**
     * Re-derive the stack's durability after a smithing upgrade. With the
     * recorded multiplier the bonus is recomputed against the OUTPUT item's
     * prototype durability. Items quality-crafted before the marker existed
     * carry a locked absolute value with no way to recover the multiplier — for
     * those, when the copied component still equals the SOURCE item's modified
     * value but not the output's default, the component is dropped so the
     * upgraded item falls back to its own base durability (a blacksmith taking
     * the upgrade re-applies their bonus right after).
     */
    private static void refreshDurability(ItemStack baseInput, ItemStack result) {
        Integer component = result.get(DataComponents.MAX_DAMAGE);
        if (component == null) return;
        var tag = result.getOrDefault(DataComponents.CUSTOM_DATA,
            net.minecraft.world.item.component.CustomData.EMPTY).copyTag();
        if (tag.contains(DURABILITY_MULTIPLIER_KEY)) {
            applyDurabilityBonus(result, tag.getDouble(DURABILITY_MULTIPLIER_KEY));
            return;
        }
        int outputDefault = defaultMaxDamage(result);
        if (outputDefault > 0 && component != outputDefault
                && !baseInput.isEmpty()
                && component == baseInput.getMaxDamage()
                && baseInput.getMaxDamage() != defaultMaxDamage(baseInput)) {
            result.remove(DataComponents.MAX_DAMAGE);
        }
    }

    /**
     * Rebuild the ATTRIBUTE_MODIFIERS snapshot after a smithing upgrade. The
     * craft-time snapshot is absolute — it bakes the SOURCE item's base stats in
     * alongside the quality modifiers, so an upgraded item kept e.g. diamond
     * attack damage. When the copied component contains quality modifiers, it is
     * rebuilt from the output item's own effective defaults plus the carried
     * quality modifiers (which are relative/flat bonuses and stay valid).
     * Components without any quality modifier are not ours — left untouched.
     */
    private static void refreshAttributeSnapshot(ItemStack result) {
        ItemAttributeModifiers component = result.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (component == null) return;
        java.util.List<ItemAttributeModifiers.Entry> quality = new java.util.ArrayList<>();
        for (var entry : component.modifiers()) {
            if (isQualityModifierId(entry.modifier().id())) {
                quality.add(entry);
            }
        }
        if (quality.isEmpty()) return;
        // Rebuild from the OUTPUT item's PROTOTYPE component. 1.21.1 tools and
        // armor bake their base attack-damage/speed/armor entries into the
        // item's default component map — NOT Item#getDefaultAttributeModifiers()
        // (which is EMPTY for them). ItemStack#remove() writes a REMOVAL patch
        // over the prototype rather than restoring it, so the previous
        // remove() + stack.getAttributeModifiers() rebuild resolved to EMPTY and
        // produced a quality-only component: the upgraded item lost its base
        // attribute lines (tooltip) and stats.
        ItemAttributeModifiers fresh = result.getItem().components()
            .getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        if (fresh.modifiers().isEmpty()) {
            // Component-less items (modded, stack-sensitive defaults).
            fresh = result.getItem().getDefaultAttributeModifiers(result);
        }
        for (var entry : quality) {
            var attribute = isLegacyMiningEntry(entry) ? Attributes.BLOCK_BREAK_SPEED : entry.attribute();
            fresh = fresh.withModifierAdded(attribute, entry.modifier(), entry.slot());
        }
        result.set(DataComponents.ATTRIBUTE_MODIFIERS, fresh);
    }

    /**
     * True for any modifier id this power applies: the single break-speed and
     * attack-damage ids, plus all four per-slot armor-toughness ids. Used by the
     * smithing-upgrade re-derive path to recognize carried-over quality modifiers.
     */
    private static boolean isQualityModifierId(ResourceLocation id) {
        return id.equals(QUALITY_MINING_SPEED)
            || id.equals(QUALITY_ATTACK_DAMAGE)
            || id.equals(QUALITY_ARMOR_TOUGHNESS_HEAD)
            || id.equals(QUALITY_ARMOR_TOUGHNESS_CHEST)
            || id.equals(QUALITY_ARMOR_TOUGHNESS_LEGS)
            || id.equals(QUALITY_ARMOR_TOUGHNESS_FEET);
    }

    /** The pre-#175 mining bonus: our id on MINING_EFFICIENCY, where it never did anything. */
    static boolean isLegacyMiningEntry(ItemAttributeModifiers.Entry entry) {
        return entry.attribute().is(Attributes.MINING_EFFICIENCY)
            && entry.modifier().id().equals(QUALITY_MINING_SPEED);
    }

    /**
     * Moves a pre-#175 mining bonus to BLOCK_BREAK_SPEED in the modifiers the
     * game reads, so items stamped by older versions work without being
     * restamped. The stored component is left as is; the next restamp or
     * smithing upgrade rewrites it. Called for every stack from
     * {@link com.cyberday1.neoorigins.event.CraftingPowerEvents#onItemAttributeModifiers}.
     */
    public static void migrateLegacyMiningSpeed(ItemAttributeModifierEvent event) {
        ItemAttributeModifiers.Entry legacy = null;
        for (var entry : event.getModifiers()) {
            if (isLegacyMiningEntry(entry)) { legacy = entry; break; }
        }
        if (legacy == null) return;
        event.removeModifier(Attributes.MINING_EFFICIENCY, QUALITY_MINING_SPEED);
        // False when the stack already has the new entry: then dropping the old one is all.
        event.addModifier(Attributes.BLOCK_BREAK_SPEED, legacy.modifier(), legacy.slot());
    }

    /** Rebuild an ItemAttributeModifiers without any entry whose modifier has the given ID. */
    private static ItemAttributeModifiers stripModifier(ItemAttributeModifiers modifiers, ResourceLocation id) {
        ItemAttributeModifiers result = ItemAttributeModifiers.EMPTY;
        for (var entry : modifiers.modifiers()) {
            if (!entry.modifier().id().equals(id)) {
                result = result.withModifierAdded(entry.attribute(), entry.modifier(), entry.slot());
            }
        }
        return result;
    }
}
