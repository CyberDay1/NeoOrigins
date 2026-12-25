package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.compat.action.EntityAction;
import com.cyberday1.neoorigins.compat.action.ItemAction;
import com.cyberday1.neoorigins.compat.action.ItemActionParser;
import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.cyberday1.neoorigins.compat.condition.ItemCondition;
import com.cyberday1.neoorigins.compat.condition.ItemConditionParser;
import com.cyberday1.neoorigins.compat.util.JsonHelpers;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ItemStackedOnOtherEvent;

import javax.annotation.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Apoli inventory interactions. Only the server consumes inputs and awards the result. */
@EventBusSubscriber(modid = NeoOrigins.MOD_ID)
public final class LegacyItemOnItem {
    private LegacyItemOnItem() {}

    private record Rule(ClickAction click, EntityCondition condition, ItemCondition using, ItemCondition on,
                        ItemAction usingAction, ItemAction onAction, @Nullable ItemStackTemplate result, ItemAction resultAction,
                        EntityAction entityAction) {}

    private static final Map<Identifier, Rule> RULES = new ConcurrentHashMap<>();

    static void clear() { RULES.clear(); }

    public static CompatPower.Config parse(Identifier id, JsonObject json) {
        ClickAction click = switch (json.has("click_type") ? json.get("click_type").getAsString() : "secondary") {
            case "0", "primary" -> ClickAction.PRIMARY;
            case "1", "secondary" -> ClickAction.SECONDARY;
            default -> throw new IllegalArgumentException("Unknown item_on_item click_type");
        };
        Rule rule = new Rule(click, OriginsCompatPowerLoader.checkedCondition(json, id.toString()),
            itemCondition(json, "using_item_condition"), itemCondition(json, "on_item_condition"),
            itemAction(json, "using_item_action"), itemAction(json, "on_item_action"),
            result(json), itemAction(json, "result_item_action"),
            ActionParser.parseField(json, "entity_action", id.toString()));
        RULES.put(id, rule);
        return CompatPower.Config.builder().build();
    }

    private static ItemCondition itemCondition(JsonObject parent, String field) {
        if (!parent.has(field)) return ItemCondition.alwaysTrue();
        // An unsupported input must never turn a recipe into a match for every stack.
        int before = CompatWarningCollector.predicateWarnings();
        var condition = ItemConditionParser.parse(parent.getAsJsonObject(field));
        if (CompatWarningCollector.predicateWarnings() != before) {
            throw new IllegalArgumentException("Unsupported " + field);
        }
        return condition;
    }

    private static ItemAction itemAction(JsonObject parent, String field) {
        return JsonHelpers.parseArrayOrSingle(parent.get(field), parent, ItemAction.noop(),
            (action, enclosing) -> {
                if (!ItemActionParser.KNOWN_TYPES.contains(JsonHelpers.canonicalVerb(action.get("type").getAsString()))) {
                    throw new IllegalArgumentException("Unknown " + field + " type " + action.get("type"));
                }
                return ItemActionParser.parse(action, enclosing);
            }, actions -> (stack, player) -> actions.forEach(action -> action.execute(stack, player)));
    }

    /** A template, because items have no components yet when powers first load. */
    private static @Nullable ItemStackTemplate result(JsonObject json) {
        String field = json.has("result_stack") ? "result_stack" : "result";
        if (!json.has(field)) return null;
        JsonObject stack = json.getAsJsonObject(field).deepCopy();
        if (stack.has("item") && !stack.has("id")) stack.add("id", stack.remove("item"));
        if (stack.has("amount")) stack.add("count", stack.remove("amount"));
        return ItemStackTemplate.CODEC.parse(JsonOps.INSTANCE, stack).getOrThrow();
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onClick(ItemStackedOnOtherEvent event) {
        if (RULES.isEmpty() || !(event.getPlayer() instanceof ServerPlayer player) || player.isSpectator()
                || event.getCarriedItem().isEmpty() || event.getStackedOnItem().isEmpty()
                || !event.getSlot().allowModification(player)) return;
        ActiveOriginService.forEach(player, holder -> {
            if (event.isCanceled() || holder.type() != CompatPower.INSTANCE) return;
            Rule rule = RULES.get(holder.id());
            if (!event.isCanceled() && rule != null && holder.isConditionSatisfied(player)) apply(rule, player, event);
        });
    }

    private static void apply(Rule rule, ServerPlayer player, ItemStackedOnOtherEvent event) {
        if (event.getClickAction() != rule.click() || !rule.using().test(event.getCarriedItem())
                || !rule.on().test(event.getStackedOnItem()) || !rule.condition().test(player)) return;

        ItemStack using = event.getCarriedItem().copy();
        ItemStack on = event.getStackedOnItem().copy();
        ItemStack result = rule.result() == null ? ItemStack.EMPTY : rule.result().create();
        rule.usingAction().execute(using, player);
        rule.onAction().execute(on, player);
        if (!result.isEmpty()) rule.resultAction().execute(result, player);
        if (!event.getCarriedSlotAccess().set(using.isEmpty() ? ItemStack.EMPTY : using)) return;
        event.setCanceled(true);
        event.getSlot().setByPlayer(on.isEmpty() ? ItemStack.EMPTY : on);
        if (!result.isEmpty()) player.getInventory().placeItemBackInInventory(result, net.minecraft.util.Prediction.SERVER_ONLY);
        rule.entityAction().execute(player);
    }
}
