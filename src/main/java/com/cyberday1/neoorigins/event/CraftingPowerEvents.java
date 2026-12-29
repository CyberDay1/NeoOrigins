package com.cyberday1.neoorigins.event;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.power.builtin.*;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import net.neoforged.neoforge.event.entity.player.BonemealEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.enchanting.EnchantmentLevelSetEvent;
import net.neoforged.neoforge.event.AnvilUpdateEvent;

@EventBusSubscriber(modid = NeoOrigins.MOD_ID)
public class CraftingPowerEvents {

    @SubscribeEvent
    public static void onBonemeal(BonemealEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer sp)) return;
        if (!(event.getLevel() instanceof ServerLevel sl)) return;

        BlockPos pos = event.getPos();
        // BONEMEAL action trigger — distinct from MOD_BONEMEAL_EXTRA (which
        // only scales the extra-application count). Fires the generic action
        // with the bonemealed block as context so action_on_event powers can
        // react to "player used bone meal here".
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(sp,
            com.cyberday1.neoorigins.service.EventPowerIndex.Event.BONEMEAL,
            new com.cyberday1.neoorigins.service.EventPowerIndex.BlockInteractContext(
                pos, sl.getBlockState(pos), event));
        // better_bone_meal moved to action_on_event (MOD_BONEMEAL_EXTRA).
        float chained = com.cyberday1.neoorigins.service.EventPowerIndex.dispatchModifier(
            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.MOD_BONEMEAL_EXTRA,
            event, 0f);
        int total = Math.max(0, Math.round(chained));
        // isCanceled is read after both dispatches, so a cancel_event action on
        // either of them is honoured. Vanilla reads the same flag at
        // applyBonemeal:73 and hands back isSuccessful, which is false for a
        // plain cancel, so standing aside here is what makes the block refuse
        // to grow and the bone meal survive.
        int applications = resolveBonemealApplications(
            total, event.isValidBonemealTarget(), event.isCanceled());
        if (applications == 0) return;

        for (int i = 0; i < applications; i++) {
            // Re-read every iteration: chained growth (grass -> tall grass, a
            // sapling reaching tree height) depends on the state we just made.
            BlockState state = sl.getBlockState(pos);
            if (!(state.getBlock() instanceof BonemealableBlock bmb)) continue;
            if (i == 0) {
                // Stand-in for the vanilla application we are suppressing by
                // cancelling the event. Vanilla gates it on isBonemealSuccess
                // (BoneMealItem:77), which is a random chance for crops, so
                // dropping the gate here would quietly buff them. The extra
                // applications below never consulted it and keep not doing so,
                // leaving the buff's strength unchanged.
                if (bmb.isBonemealSuccess(sl, sl.getRandom(), pos, state, event.getSource())) {
                    bmb.performBonemeal(sl, sl.getRandom(), pos, state, event.getSource());
                }
            } else if (bmb.isValidBonemealTarget(sl, pos, state, event.getSource())) {
                bmb.performBonemeal(sl, sl.getRandom(), pos, state, event.getSource());
            }
        }

        // Mirrors BoneMealItem:81. That shrink lives in the branch we just
        // suppressed, so without this the player keeps the bone meal.
        event.getStack().shrink(1);
        // setSuccessful also cancels, which makes applyBonemeal:74 return true
        // and useOn:40 hand back SUCCESS_SERVER. No particles here:
        // BoneMealItem:42-43 already fires ITEM_INTERACT_FINISH and level event
        // 1505 on a true return, so firing our own would double them.
        event.setSuccessful(true);
    }

    /**
     * How many bone meal applications the handler must perform itself, or 0 to
     * leave the event alone so vanilla handles the block exactly as it always
     * has.
     *
     * <p>Taking the interaction over is the only way to make extra applications
     * visible. Half-participating does not work: growing the block from inside
     * the event can turn vanilla's own live-world isValidBonemealTarget check
     * false (GrassBlock reads whether pos.above() is still air), vanilla then
     * returns PASS, and CommonHooks discards every captured block snapshot
     * without notifying clients, so the new plants stay invisible until a
     * rejoin. That path also skips vanilla's shrink, handing out free bone
     * meal.
     *
     * <p>So the takeover is deliberately narrow. It happens only when there are
     * extras to add AND the block was a valid target when the event was
     * constructed, that is before this handler touched anything. A player with
     * no bonemeal-extra power falls straight through and gets untouched vanilla
     * behaviour.
     *
     * <p>A cancelled event outranks everything else here. The {@code cancel_event}
     * action exists so a power can refuse an interaction outright, and taking
     * the bone meal over anyway would grow the block, spend the item and report
     * success, which is the exact opposite of what the pack asked for.
     *
     * @param extras      extra applications granted by MOD_BONEMEAL_EXTRA
     * @param validTarget {@link BonemealEvent#isValidBonemealTarget()}, computed
     *                    in the event constructor
     * @param canceled    whether a power has cancelled the event
     * @return {@code extras + 1} when taking over, counting the suppressed
     *         vanilla application, or 0 to stand aside
     */
    static int resolveBonemealApplications(int extras, boolean validTarget, boolean canceled) {
        if (canceled) return 0;
        if (extras <= 0) return 0;
        if (!validTarget) return 0;
        return extras + 1;
    }

    @SubscribeEvent
    public static void onEnchantmentLevelSet(EnchantmentLevelSetEvent event) {
        int original = event.getEnchantLevel();
        if (original <= 0 || !(event.getLevel() instanceof ServerLevel sl)) return;
        // NeoForge passes the exact input stack from EnchantmentMenu.slotsChanged.
        // Two players at the same table can have identical items but never share this stack.
        var input = event.getItem();
        if (input == null || input.isEmpty()) return;
        for (ServerPlayer sp : sl.players()) {
            if (!(sp.containerMenu instanceof net.minecraft.world.inventory.EnchantmentMenu menu)
                    || menu.getSlot(0).getItem() != input) continue;
            float chained = com.cyberday1.neoorigins.service.EventPowerIndex.dispatchModifier(
                sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.MOD_ENCHANT_LEVEL,
                event, original);
            int adjusted = Math.max(1, Math.round(chained));
            if (adjusted != original) event.setEnchantLevel(adjusted);
            return;
        }
    }

    @SubscribeEvent
    public static void onItemCrafted(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        // Fallback for crafting menus the result-slot hook doesn't reach; the
        // marker makes it a no-op on stacks the hook already boosted.
        boostFoodIfCook(sp, event.getCrafting());
        applyQualityAttributes(sp, event.getCrafting());
        applyCraftAmountBonus(sp, event.getCrafting());
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(sp,
            com.cyberday1.neoorigins.service.EventPowerIndex.Event.CRAFT_ITEM,
            new com.cyberday1.neoorigins.service.EventPowerIndex.CraftContext(event.getCrafting()));
    }

    @SubscribeEvent
    public static void onItemSmelted(PlayerEvent.ItemSmeltedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        // Shift-click hands this event the stack still sitting in the output
        // slot; boosting it there would stop the furnace stacking new smelts.
        // AbstractFurnaceMenuQuickMoveMixin boosts the moved copy instead.
        if (!isStillInMenuContainer(sp, event.getSmelting())) {
            boostSmeltedFood(sp, event.getSmelting());
        }
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(sp,
            com.cyberday1.neoorigins.service.EventPowerIndex.Event.SMELT_ITEM,
            new com.cyberday1.neoorigins.service.EventPowerIndex.CraftContext(event.getSmelting()));
    }


    /** CUSTOM_DATA flags on a food stack the Cook bonuses were applied to, so each lands once (#137). */
    static final String GOOD_MEALS_KEY = "neoorigins:cook_good_meals";
    static final String SMOKING_EXPERT_KEY = "neoorigins:cook_smoking_expert";

    /**
     * Good Meals on a freshly assembled crafting result, called from the crafting
     * result-slot hook so shift-click carries it (vanilla merges the result into
     * the inventory before {@code ItemCraftedEvent} fires).
     */
    public static void boostCraftedFood(ServerPlayer sp, ItemStack result) {
        boostFoodIfCook(sp, result);
    }

    /**
     * Good Meals plus Smoking Expert on a furnace output stack the player is
     * taking. Returns whether the stack changed.
     */
    public static boolean boostSmeltedFood(ServerPlayer sp, ItemStack result) {
        boolean changed = boostFoodIfCook(sp, result);
        return applySmokingExpertBonus(sp, result) || changed;
    }

    /** True while {@code stack} is the very object in a non-player slot of the open menu. */
    static boolean isStillInMenuContainer(ServerPlayer sp, ItemStack stack) {
        for (net.minecraft.world.inventory.Slot slot : sp.containerMenu.slots) {
            if (slot.getItem() == stack && slot.container != sp.getInventory()) return true;
        }
        return false;
    }

    static boolean isMarked(ItemStack stack, String key) {
        net.minecraft.world.item.component.CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.contains(key);
    }

    private static void mark(ItemStack stack, String key) {
        net.minecraft.world.item.component.CustomData.update(DataComponents.CUSTOM_DATA, stack,
            tag -> tag.putBoolean(key, true));
    }

    /**
     * One-shot food boost for Cook class. Adds bonus saturation AND nutrition
     * at craft/smelt time — no tick scanning, no identity-hash tracking.
     */
    private static boolean boostFoodIfCook(ServerPlayer sp, ItemStack result) {
        if (result.isEmpty() || isMarked(result, GOOD_MEALS_KEY)) return false;
        FoodProperties food = result.get(DataComponents.FOOD);
        if (food == null) return false;

        float satBonus = com.cyberday1.neoorigins.service.EventPowerIndex.dispatchModifier(
            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.MOD_CRAFTED_FOOD_SATURATION,
            result, 0f);
        if (satBonus <= 0f) return false;

        // Add +1 nutrition (hunger bar) alongside the saturation bonus
        int bonusNutrition = 1;
        result.set(DataComponents.FOOD, rebuildFood(food,
            food.nutrition() + bonusNutrition,
            food.saturation() + satBonus));
        mark(result, GOOD_MEALS_KEY);
        return true;
    }

    /**
     * Smoking Expert — extra nutrition for food cooked in a smoker/furnace.
     * Stacks with the Cook's base food boost from boostFoodIfCook.
     */
    private static boolean applySmokingExpertBonus(ServerPlayer sp, ItemStack result) {
        if (result.isEmpty() || isMarked(result, SMOKING_EXPERT_KEY)) return false;
        FoodProperties food = result.get(DataComponents.FOOD);
        if (food == null) return false;

        boolean[] applied = {false};
        ActiveOriginService.forEachOfType(sp, MoreSmokerXpPower.class, config -> {
            int bonusNutrition = Math.round(config.multiplier());
            if (bonusNutrition <= 0) return;
            // Re-read FOOD in case boostFoodIfCook already rebuilt this stack.
            FoodProperties current = result.get(DataComponents.FOOD);
            if (current == null) return;
            result.set(DataComponents.FOOD, rebuildFood(current,
                current.nutrition() + bonusNutrition,
                current.saturation() + config.multiplier() * 0.25f));
            applied[0] = true;
        });
        if (applied[0]) mark(result, SMOKING_EXPERT_KEY);
        return applied[0];
    }

    /**
     * Rebuild {@link FoodProperties} with a new nutrition/saturation pair while
     * preserving {@code canAlwaysEat}. In 26.1, FoodProperties is just
     * (nutrition, saturation, canAlwaysEat) — eat duration and consumable
     * effects moved out to the {@code Consumable} data component, which we
     * don't touch here so vanilla preserves it untouched on the stack.
     *
     * <p>Constructs the {@link FoodProperties} record directly rather than going
     * through {@link FoodProperties.Builder}. The builder's
     * {@code saturationModifier(float)} is misleadingly named: it stores a
     * <em>multiplier</em>, and {@code build()} runs it through
     * {@code FoodConstants.saturationByModifier(nutrition, modifier)} which
     * returns {@code nutrition * modifier * 2.0}. Mollan-reported: cooked steak
     * came out with 2639 saturation because each Cook+SmokingExpert pass fed
     * the previous (already-blown-up) saturation back through the multiplier.
     * Constructing the record directly lets the {@code saturation} parameter
     * remain a literal absolute value, matching the Apoli/Origins semantics.
     */
    private static FoodProperties rebuildFood(FoodProperties source, int nutrition, float saturation) {
        return new FoodProperties(nutrition, saturation, source.canAlwaysEat());
    }

    /**
     * Applies blacksmith quality attributes to freshly crafted items.
     * Only fires at craft time — items from enchanting tables, anvils, loot, or
     * trades are left untouched.
     *
     * <p>Public so {@link com.cyberday1.neoorigins.mixin.CraftingMenuCraftAmountMixin}
     * can apply the buff to the assembled result slot itself — covering the
     * shift-click take path, where vanilla {@code quickMoveStack} distributes the
     * result into the inventory BEFORE {@code ItemCraftedEvent} fires, so the
     * post-hoc event mutation would land on an already-merged stack and be lost.
     * The underlying {@link QualityEquipmentPower#onItemCrafted} is idempotent
     * (per-modifier strip + durability marker), so double-application via both the
     * event and this seam is safe.
     */
    public static void applyQualityAttributes(ServerPlayer sp, ItemStack result) {
        ActiveOriginService.forEachOfType(sp, QualityEquipmentPower.class,
            config -> QualityEquipmentPower.onItemCrafted(sp, result, config));
    }

    /** Items quality-stamped before #175 carry a dead mining bonus; serve it as break speed. */
    @SubscribeEvent
    public static void onItemAttributeModifiers(ItemAttributeModifierEvent event) {
        QualityEquipmentPower.migrateLegacyMiningSpeed(event);
    }

    /**
     * Smithing-table upgrade taken — called from
     * {@link com.cyberday1.neoorigins.mixin.SmithingMenuTakeMixin}, since NeoForge
     * fires no event for smithing output. Vanilla smithing copies the source
     * item's components, so the absolute durability/attribute snapshots written by
     * the blacksmith quality power went stale on upgrade (GitHub #103): first
     * re-derive the carried-over quality data against the upgraded item's own base
     * stats, then let the upgrading player's quality power (if any) re-apply —
     * smithing upgrades are part of the power's documented surface.
     */
    public static void onSmithingTake(ServerPlayer sp, ItemStack baseInput, ItemStack result) {
        QualityEquipmentPower.onSmithingUpgrade(baseInput, result);
        applyQualityAttributes(sp, result);
    }

    /**
     * Generic result-slot interceptor — called from
     * {@link com.cyberday1.neoorigins.mixin.SlotOnTakeMixin} at HEAD of every
     * {@link net.minecraft.world.inventory.Slot#onTake}. Lets the blacksmith
     * quality power fire on data-driven modded workstations (e.g. Overgeared's
     * smithing anvils) whose result slots are not covered by
     * {@code PlayerEvent.ItemCraftedEvent} or {@code SmithingMenuTakeMixin}.
     *
     * <p>This runs on EVERY inventory take, so the guards are ordered
     * cheap&rarr;expensive and bail as early as possible:
     * <ol>
     *   <li>the taken stack is non-empty;</li>
     *   <li>the slot is a result slot ({@code !mayPlace(EMPTY)} — vanilla/Overgeared
     *       output slots reject placement);</li>
     *   <li>the player has at least one active quality power that opts a menu id in;</li>
     *   <li>the current menu's registry id is in that opt-in union.</li>
     * </ol>
     * The gear check happens per config in {@link QualityEquipmentPower#onItemCrafted},
     * so a pack's forced items count here too. Dedupe across matching configs is
     * handled by the power's own idempotent modifier markers.
     */
    public static void onGenericResultTake(ServerPlayer sp,
                                           net.minecraft.world.inventory.Slot slot,
                                           ItemStack taken) {
        // (a) cheapest filter; the gear check runs per config at the end.
        if (taken.isEmpty()) return;
        // (b) result-slot check — output slots reject placement.
        if (slot.mayPlace(ItemStack.EMPTY)) return;
        // (c) gather the union of opted-in menu ids across active quality powers.
        java.util.Set<String> union = new java.util.HashSet<>();
        java.util.List<QualityEquipmentPower.Config> configs = new java.util.ArrayList<>();
        ActiveOriginService.forEachOfType(sp, QualityEquipmentPower.class, config -> {
            configs.add(config);
            union.addAll(config.interceptMenus());
        });
        if (union.isEmpty()) return;
        // (d) resolve the current menu type id. getType() throws
        // UnsupportedOperationException for typeless menus (e.g. the player's own
        // inventory menu), which fire this take path constantly — swallow it.
        net.minecraft.world.inventory.MenuType<?> type;
        try {
            type = sp.containerMenu.getType();
        } catch (UnsupportedOperationException ignored) {
            return;
        }
        var menuId = BuiltInRegistries.MENU.getKey(type);
        if (menuId == null || !union.contains(menuId.toString())) return;
        // Match — apply for each active config (idempotent markers dedupe).
        for (QualityEquipmentPower.Config config : configs) {
            QualityEquipmentPower.onItemCrafted(sp, taken, config);
        }
    }

    /**
     * Grants bonus copies of the crafted item for CraftAmountBonusPower holders.
     * Only fires on actual crafting events — no false positives from pickups/hoppers.
     */
    private static void applyCraftAmountBonus(ServerPlayer sp, ItemStack result) {
        if (result.isEmpty()) return;
        ActiveOriginService.forEachOfType(sp, CraftAmountBonusPower.class, config -> {
            if (!CraftAmountBonusPower.matches(result, config.outputItem())) return;
            if (config.bonusCount() > 0) {
                sp.getInventory().add(new ItemStack(result.getItem(), config.bonusCount()));
            }
        });
    }

    @SubscribeEvent
    public static void onAnvilUpdate(AnvilUpdateEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer sp)) return;

        // efficient_repairs moved to action_on_event (MOD_ANVIL_COST).
        // NeoForge fires this after vanilla computed the result, so getXpCost()
        // is the vanilla level cost. It is the modifier chain's base value and
        // the chain's result becomes the new cost, as in 1.21.1's AnvilMenuCostMixin.
        int current = event.getXpCost();
        if (current <= 0) return;
        float scaled = com.cyberday1.neoorigins.service.EventPowerIndex.dispatchModifier(
            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.MOD_ANVIL_COST, event, current);
        if (!Float.isFinite(scaled)) return;
        int desired = anvilCostFromModifier(scaled);
        if (desired != current) event.setXpCost(desired);
    }

    /** MOD_ANVIL_COST: the modified cost, rounded to nearest with a floor of 1. */
    static int anvilCostFromModifier(float scaled) {
        return Math.max(1, Math.round(scaled));
    }

    /**
     * ENCHANT_ITEM fires when the player applies enchantments at a table
     * (PlayerEnchantItemEvent — post-apply). Context is the freshly-enchanted
     * stack. Distinct from {@link #onEnchantmentLevelSet} which modifies the
     * level offered (MOD_ENCHANT_LEVEL) before the player commits.
     */
    @SubscribeEvent
    public static void onItemEnchanted(net.neoforged.neoforge.event.entity.player.PlayerEnchantItemEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(sp,
            com.cyberday1.neoorigins.service.EventPowerIndex.Event.ENCHANT_ITEM,
            new com.cyberday1.neoorigins.service.EventPowerIndex.CraftContext(event.getEnchantedItem()));
    }

    /**
     * ANVIL_REPAIR fires when a player takes the repaired/combined output from
     * an anvil. In 26.1 the old {@code AnvilRepairEvent} was removed; the
     * post-craft hook is now {@code AnvilCraftEvent.Post}, whose {@code
     * getOutput()} carries the finished stack. Distinct from
     * {@link #onAnvilUpdate}, which only previews the XP cost.
     */
    @SubscribeEvent
    public static void onAnvilRepair(net.neoforged.neoforge.event.entity.player.AnvilCraftEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(sp,
            com.cyberday1.neoorigins.service.EventPowerIndex.Event.ANVIL_REPAIR,
            new com.cyberday1.neoorigins.service.EventPowerIndex.CraftContext(event.getOutput()));
    }
}
