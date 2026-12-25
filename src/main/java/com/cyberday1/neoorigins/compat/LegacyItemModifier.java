package com.cyberday1.neoorigins.compat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.nbt.TagParser;

import java.util.List;
import java.util.Locale;

import static com.cyberday1.neoorigins.compat.LegacyDataShapeRewriter.stringOrNull;

/** Import Apoli item modifiers and the 1.20 loot fields used alongside them. */
final class LegacyItemModifier {
    private LegacyItemModifier() {}

    static boolean matches(String json) {
        return json.contains("apoli:add_power") || json.contains("set_lore") || json.contains("set_attributes")
            || (json.contains("\"equipment\"") && (json.contains("\"nbt\"") || json.contains("\"enchantment\"")));
    }

    // Follow loot structure only. Never interpret keys inside user data or text components.
    private static final List<String> CHILDREN = List.of("pools", "entries", "children", "functions", "conditions", "term", "terms");

    static boolean rewrite(JsonElement element) {
        boolean changed = false;
        if (element instanceof JsonArray array) {
            for (var child : array) changed |= rewrite(child);
        } else if (element instanceof JsonObject obj) {
            String fn = stringOrNull(obj.get("function"));
            if ("apoli:add_power".equals(fn)) {
                obj.addProperty("function", "neoorigins:add_power");
                changed = true;
            } else if (("minecraft:set_lore".equals(fn) || "set_lore".equals(fn)) && !obj.has("mode")) {
                boolean replace = obj.get("replace") instanceof com.google.gson.JsonPrimitive flag && flag.getAsBoolean();
                obj.addProperty("mode", replace ? "replace_all" : "append");
                obj.remove("replace");
                changed = true;
            } else if (("minecraft:set_attributes".equals(fn) || "set_attributes".equals(fn))
                    && obj.get("modifiers") instanceof JsonArray modifiers) {
                for (int i = 0; i < modifiers.size(); i++) {
                    if (modifiers.get(i) instanceof JsonObject mod) changed |= attribute(mod, i);
                }
                if (changed && !obj.has("replace")) obj.addProperty("replace", false);
                for (var mod : modifiers) changed |= attributeId(mod);
            }
            String condition = stringOrNull(obj.get("condition"));
            if (("minecraft:entity_properties".equals(condition) || "entity_properties".equals(condition))
                    && obj.get("predicate") instanceof JsonObject predicate
                    && predicate.get("equipment") instanceof JsonObject equipment) {
                for (var slot : equipment.entrySet()) {
                    if (slot.getValue() instanceof JsonObject item) changed |= itemPredicates(item);
                }
            }
            for (String key : CHILDREN) if (obj.has(key)) changed |= rewrite(obj.get(key));
        }
        return changed;
    }

    // 26.x dropped these prefixes. One unknown attribute makes the codec reject the whole file.
    private static boolean attributeId(JsonElement element) {
        if (!(element instanceof JsonObject mod)) return false;
        String id = stringOrNull(mod.get("attribute"));
        if (id == null) return false;
        String modern = id.replaceFirst("^(?:minecraft:)?(?:generic|player|zombie)[.]", "minecraft:");
        if (modern.equals(id)) return false;
        mod.addProperty("attribute", modern);
        return true;
    }

    private static boolean attribute(JsonObject mod, int index) {
        String operation = stringOrNull(mod.get("operation"));
        String name = stringOrNull(mod.get("name"));
        if (operation == null || name == null || mod.has("id")) return false;
        String modern = switch (operation) {
            case "addition" -> "add_value";
            case "multiply_base" -> "add_multiplied_base";
            case "multiply_total" -> "add_multiplied_total";
            default -> null;
        };
        if (modern == null) return false;
        String path = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "_");
        mod.addProperty("id", "neoorigins:legacy/" + path + "_" + index);
        mod.addProperty("operation", modern);
        return true;
    }

    // Preserve the guards against duplicate lore and against exceeding an enchantment level cap.
    private static boolean itemPredicates(JsonObject item) {
        if (item.has("predicates") && !item.get("predicates").isJsonObject()) return false;
        JsonObject predicates = item.has("predicates") ? item.getAsJsonObject("predicates") : new JsonObject();
        boolean changed = false;
        String nbt = stringOrNull(item.get("nbt"));
        if (nbt != null && !predicates.has("minecraft:custom_data") && customDataOnly(nbt)) {
            predicates.add("minecraft:custom_data", item.remove("nbt"));
            changed = true;
        }
        if (item.get("enchantments") instanceof JsonArray checks && !predicates.has("minecraft:enchantments")) {
            for (var check : checks) {
                if (check instanceof JsonObject ench && ench.has("enchantment") && !ench.has("enchantments")) {
                    ench.add("enchantments", ench.remove("enchantment"));
                }
            }
            predicates.add("minecraft:enchantments", item.remove("enchantments"));
            changed = true;
        }
        if (changed) item.add("predicates", predicates);
        return changed;
    }

    private static boolean customDataOnly(String nbt) {
        try {
            return java.util.Collections.disjoint(TagParser.parseCompoundFully(nbt).keySet(), LegacyTagToComponents.recognisedKeys());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException invalid) {
            return false;
        }
    }
}
