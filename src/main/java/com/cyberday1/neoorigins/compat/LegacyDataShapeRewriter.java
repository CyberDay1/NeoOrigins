package com.cyberday1.neoorigins.compat;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;

/**
 * Rewrites legacy JSON shapes in originpack recipes, loot and advancements that the
 * 1.21.1 codecs reject or ignore. Valid files come back null.
 *
 * <p>1.21.1 subset: an item stack written {@code {"item":...}} where the codec
 * requires {@code id} (recipe {@code result}, advancement {@code display.icon}).
 * Ingredients still accept {@code {"item":...}} on this line, so they are left alone.
 * Loot data and advancements also get the {@code alternative} condition renamed {@code any_of}.
 * Advancement location predicates use {@code biomes} in place of {@code biome}.
 */
public final class LegacyDataShapeRewriter {

    private LegacyDataShapeRewriter() {}

    private static final String[] RECIPE_DIRS = {"recipe/", "recipes/"};
    private static final String[] ADVANCEMENT_DIRS = {"advancement/", "advancements/"};
    private static final String[] LOOT_DIRS = {"predicate/", "predicates/", "item_modifier/", "item_modifiers/",
        "loot_table/", "loot_tables/"};
    private static final String ALTERNATIVE = "alternative";

    // Vanilla recipe types whose result is an ItemStack; other mods' schemas are not ours to guess.
    private static final Set<String> VANILLA_RECIPES = Set.of(
        "crafting_shaped", "crafting_shapeless", "smelting", "blasting", "smoking",
        "campfire_cooking", "stonecutting", "smithing_transform");

    /** True for the in-namespace paths this rewriter looks at. */
    public static boolean handles(String path) {
        return path.endsWith(".json") && (startsWithAny(path, RECIPE_DIRS) || startsWithAny(path, ADVANCEMENT_DIRS)
            || startsWithAny(path, LOOT_DIRS));
    }

    /**
     * @param path in-namespace path, e.g. {@code recipe/golden_boots.json}
     * @return the rewritten text, or null when nothing changed
     */
    @Nullable
    public static String rewrite(String path, String json) {
        boolean alternative = json.contains(ALTERNATIVE);
        boolean table = (path.startsWith("loot_table/") || path.startsWith("loot_tables/"))
            && json.contains("loot_table") && (json.contains("\"name\"") || json.contains("apoli:replaced_loot_table"));
        boolean advancement = startsWithAny(path, ADVANCEMENT_DIRS);
        boolean legacyBiome = advancement && json.contains("\"biome\"");
        boolean originAdvancement = advancement
            && (json.contains("origins:chose_origin") || json.contains("origins:choose_origin")
                || json.contains("origins:orb_of_origin"));
        boolean modifiers = startsWithAny(path, LOOT_DIRS) && LegacyItemModifier.matches(json);
        if (!modifiers && !originAdvancement && !legacyBiome && !alternative && !table
                && (startsWithAny(path, LOOT_DIRS) || !json.contains("\"item\""))) return null;
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (Exception e) {
            return null; // malformed JSON is vanilla's to report
        }
        boolean changed = false;
        if (root instanceof JsonObject obj) {
            if (table && obj.get("pools") instanceof JsonArray pools) {
                for (JsonElement pool : pools) {
                    if (pool instanceof JsonObject data) changed |= legacyTableEntries(data.get("entries"));
                }
            }
            if (startsWithAny(path, RECIPE_DIRS)) changed = rewriteRecipe(obj);
            else if (advancement) {
                changed = rewriteAdvancement(obj);
                if (originAdvancement) changed |= rewriteOriginChoice(obj);
                if (legacyBiome) changed |= rewriteAdvancementBiomes(obj);
            }
        }
        if (modifiers) changed |= LegacyItemModifier.rewrite(root);
        if (alternative && !startsWithAny(path, RECIPE_DIRS)) changed |= alternativeToAnyOf(root);
        return changed ? new GsonBuilder().disableHtmlEscaping().create().toJson(root) : null;
    }

    private static boolean legacyTableEntries(@Nullable JsonElement list) {
        if (!(list instanceof JsonArray entries)) return false;
        boolean changed = false;
        for (JsonElement element : entries) {
            if (!(element instanceof JsonObject entry)) continue;
            changed |= virtualTable(entry) || legacyTableEntry(entry);
            changed |= legacyTableEntries(entry.get("children"));
        }
        return changed;
    }

    // Only a table reference changed key. Preserve item names, foreign types and modern values.
    private static boolean legacyTableEntry(JsonObject entry) {
        String type = stringOrNull(entry.get("type"));
        if (!("minecraft:loot_table".equals(type) || "loot_table".equals(type))
                || entry.has("value") || stringOrNull(entry.get("name")) == null) return false;
        renameKey(entry, "name", "value");
        return true;
    }

    // Resolve the placeholder during a replacement roll. Giving the registry a virtual
    // table ID instead can prevent a dedicated server from starting on newer versions.
    private static boolean virtualTable(JsonObject entry) {
        String type = stringOrNull(entry.get("type"));
        if (!"minecraft:loot_table".equals(type) && !"loot_table".equals(type)) return false;
        String key = entry.has("value") ? "value" : "name";
        if (!"apoli:replaced_loot_table".equals(stringOrNull(entry.get(key)))) return false;
        entry.addProperty("type", "minecraft:dynamic");
        entry.remove("value");
        entry.addProperty("name", "neoorigins:apoli_original");
        return true;
    }

    /** Normalize a vanilla recipe in place for this lane, including embedded recipe powers. */
    public static boolean rewriteRecipe(JsonObject recipe) {
        String type = stringOrNull(recipe.get("type"));
        if (type == null) return false;
        if (type.startsWith("minecraft:")) type = type.substring("minecraft:".length());
        if (!VANILLA_RECIPES.contains(type)) return false;
        return itemToId(recipe.get("result"), false);
    }

    private static boolean rewriteOriginChoice(JsonObject adv) {
        boolean changed = false;
        if (adv.get("criteria") instanceof JsonObject criteria) {
            for (var entry : criteria.entrySet()) {
                if (!(entry.getValue() instanceof JsonObject criterion)) continue;
                String trigger = stringOrNull(criterion.get("trigger"));
                if ("origins:chose_origin".equals(trigger) || "origins:choose_origin".equals(trigger)) {
                    criterion.addProperty("trigger", "neoorigins:chose_origin");
                    changed = true;
                }
            }
        }
        if (adv.get("display") instanceof JsonObject display && display.get("icon") instanceof JsonObject icon
                && "origins:orb_of_origin".equals(stringOrNull(icon.get("id")))) {
            icon.addProperty("id", "neoorigins:orb_of_origin");
            changed = true;
        }
        return changed;
    }

    private static boolean rewriteAdvancement(JsonObject adv) {
        JsonElement display = adv.get("display");
        if (display == null || !display.isJsonObject()) return false;
        return itemToId(display.getAsJsonObject().get("icon"), true);
    }

    // The 1.21 location codec silently ignores the old singular field. An
    // advancement requiring a particular biome would then pass everywhere.
    private static boolean rewriteAdvancementBiomes(JsonObject advancement) {
        if (!(advancement.get("criteria") instanceof JsonObject criteria)) return false;
        boolean changed = false;
        for (var entry : criteria.entrySet()) {
            if (!(entry.getValue() instanceof JsonObject criterion)) continue;
            String trigger = stringOrNull(criterion.get("trigger"));
            if (trigger == null || (trigger.contains(":") && !trigger.startsWith("minecraft:"))) continue;
            changed |= rewriteLocations(criterion.get("conditions"));
        }
        return changed;
    }

    private static boolean rewriteLocations(@Nullable JsonElement node) {
        boolean changed = false;
        if (node instanceof JsonArray list) {
            for (var value : list) changed |= rewriteLocations(value);
        } else if (node instanceof JsonObject obj) {
            String condition = stringOrNull(obj.get("condition"));
            if (condition != null && condition.contains(":") && !condition.startsWith("minecraft:")) return false;
            if ("minecraft:location_check".equals(condition) || "location_check".equals(condition)) {
                changed |= rewriteBiome(obj.get("predicate"));
            }
            changed |= rewriteBiome(obj.get("location"));
            changed |= rewriteBiome(obj.get("stepping_on"));
            // Follow entity predicates and vanilla loot-condition wrappers only.
            // An item's components or custom data can have their own location.
            for (var entry : obj.entrySet()) {
                switch (entry.getKey()) {
                    case "player", "entity", "victim", "vehicle", "passenger", "targeted_entity",
                         "source_entity", "direct_entity", "damage", "killing_blow", "location",
                         "predicate", "term", "terms" -> changed |= rewriteLocations(entry.getValue());
                }
            }
        }
        return changed;
    }

    private static boolean rewriteBiome(@Nullable JsonElement location) {
        if (!(location instanceof JsonObject obj) || obj.has("biomes") || stringOrNull(obj.get("biome")) == null) {
            return false;
        }
        renameKey(obj, "biome", "biomes");
        return true;
    }

    /**
     * {@code {"item":X}} → {@code {"id":X}}, in place. A recipe result carrying
     * legacy {@code nbt} is left alone: dropping it would craft the wrong item.
     */
    static boolean itemToId(@Nullable JsonElement el, boolean allowNbt) {
        if (el == null || !el.isJsonObject()) return false;
        JsonObject stack = el.getAsJsonObject();
        if (stack.has("id") || stringOrNull(stack.get("item")) == null) return false;
        if (!allowNbt && stack.has("nbt")) return false;
        renameKey(stack, "item", "id");
        return true;
    }

    /** The loot condition {@code alternative}, renamed {@code any_of} with the same {@code terms}. */
    static boolean alternativeToAnyOf(JsonElement el) {
        boolean changed = false;
        if (el instanceof JsonObject obj) {
            String type = stringOrNull(obj.get("condition"));
            if (ALTERNATIVE.equals(type) || ("minecraft:" + ALTERNATIVE).equals(type)) {
                obj.addProperty("condition", "minecraft:any_of");
                changed = true;
            }
            for (var e : obj.entrySet()) changed |= alternativeToAnyOf(e.getValue());
        } else if (el instanceof JsonArray arr) {
            for (JsonElement child : arr) changed |= alternativeToAnyOf(child);
        }
        return changed;
    }

    /** Renames a key in place, keeping its position. */
    static void renameKey(JsonObject obj, String from, String to) {
        var entries = new ArrayList<Map.Entry<String, JsonElement>>(obj.entrySet());
        for (var e : entries) obj.remove(e.getKey());
        for (var e : entries) obj.add(e.getKey().equals(from) ? to : e.getKey(), e.getValue());
    }

    @Nullable
    static String stringOrNull(@Nullable JsonElement el) {
        return el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isString() ? el.getAsString() : null;
    }

    private static boolean startsWithAny(String path, String[] prefixes) {
        for (String p : prefixes) if (path.startsWith(p)) return true;
        return false;
    }
}
