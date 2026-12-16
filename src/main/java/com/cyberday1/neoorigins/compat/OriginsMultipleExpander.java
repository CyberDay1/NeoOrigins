package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.NeoOrigins;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Expands origins:multiple power JSONs into synthetic per-sub-power entries.
 *
 * For a multiple power with id "fairy:origins/flight", sub-keys like "wings" and "speed"
 * become synthetic powers "fairy:origins/flight_wings" and "fairy:origins/flight_speed".
 *
 * The expansion map is populated during PowerDataManager.apply() and consumed by
 * OriginsOriginTranslator during OriginDataManager.apply() to rewrite origin power lists.
 */
public final class OriginsMultipleExpander {

    /**
     * Maps each origins:multiple power ID to the list of synthetic sub-power IDs it expanded into.
     * Cleared and repopulated on each reload. Accessed by OriginsOriginTranslator.
     */
    public static final Map<ResourceLocation, List<ResourceLocation>> MULTIPLE_EXPANSION_MAP = new HashMap<>();

    /**
     * Maps each origins:multiple power ID to its display metadata (name/description JsonElements).
     * Used by the origin selection screen to collapse sub-powers back into one entry per parent.
     */
    public static final Map<ResourceLocation, JsonObject> MULTIPLE_DISPLAY_MAP = new HashMap<>();

    /** Keys in an origins:multiple JSON that are metadata, not sub-power entries. Exposed for Route B loader. */
    public static final Set<String> META_KEYS = Set.of(
        "type", "name", "description", "hidden", "loading_priority", "badges",
        "order", "special", "unchoosable", "condition"
    );

    /** Replace the expansion/display maps with data received from the server (client-side only). */
    public static void setClientData(Map<ResourceLocation, List<ResourceLocation>> expansionMap,
                                     Map<ResourceLocation, JsonObject> displayMap) {
        MULTIPLE_EXPANSION_MAP.clear();
        MULTIPLE_EXPANSION_MAP.putAll(expansionMap);
        MULTIPLE_DISPLAY_MAP.clear();
        MULTIPLE_DISPLAY_MAP.putAll(displayMap);
    }

    private OriginsMultipleExpander() {}

    /**
     * Every "multiple" container power type id this expander accepts: the native
     * {@code neoorigins:multiple}, the Apoli/Origins {@code origins:multiple}
     * (which {@code apoli:}/{@code apugli:} canonicalize to), and Apace's
     * {@code apace:multiple}. All three flatten through {@link #expand} into
     * synthetic per-sub-power entries, so the native form is the first-class,
     * in-namespace way to author a sub-power container while the
     * {@code origins:}/{@code apace:} forms remain for imported packs.
     *
     * <p>Public and enumerated rather than inlined into {@link #isMultipleType}
     * so the editor-surface gate ({@code PowerEnumCheck}) can assert every
     * accepted container id is also authorable in the schema's {@code type} enum.
     */
    public static final java.util.Set<String> MULTIPLE_TYPES = java.util.Set.of(
        "neoorigins:multiple", "origins:multiple", "apace:multiple");

    /** True if {@code type} is a container power in any recognized namespace. */
    public static boolean isMultipleType(String type) {
        return type.endsWith(":multiple") && MULTIPLE_TYPES.contains(OriginsFormatDetector.canonicalPowerType(type));
    }

    /** True if {@code json} carries a boolean {@code "hidden": true}. */
    public static boolean readHiddenFlag(JsonObject json) {
        return json.has("hidden") && json.get("hidden").isJsonPrimitive()
            && json.get("hidden").getAsJsonPrimitive().isBoolean()
            && json.get("hidden").getAsBoolean();
    }

    /** Clears the expansion and display maps. Call at the start of PowerDataManager.apply(). */
    public static void reset() {
        MULTIPLE_EXPANSION_MAP.clear();
        MULTIPLE_DISPLAY_MAP.clear();
    }

    /**
     * Historical entry point for callers that expect translated native bodies.
     * The reload listeners need the original types until they dispatch each leaf.
     */
    public static Map<ResourceLocation, JsonObject> expand(ResourceLocation id, JsonObject src) {
        Map<ResourceLocation, JsonObject> translated = new HashMap<>();
        expandForLoading(id, src).forEach((childId, body) -> {
            OriginsFormatDetector.canonicalizePowerType(body);
            if (OriginsFormatDetector.isOriginsFormat(body)) {
                OriginsPowerTranslator.translate(childId, body).ifPresent(out -> translated.put(childId, out));
            } else {
                translated.put(childId, body);
            }
        });
        return translated;
    }

    /** Flatten without translating. Standalone and nested powers then use the same alias and override order. */
    public static Map<ResourceLocation, JsonObject> expandForLoading(ResourceLocation id, JsonObject src) {
        Map<ResourceLocation, JsonObject> leaves = new HashMap<>();
        flatten(id, id.getPath(), src, leaves, null);
        return leaves;
    }

    /** Route B reads its own JSON and records parentage without rebuilding Route A's display maps. */
    static void expandForCompat(ResourceLocation id, JsonObject src, Map<ResourceLocation, JsonObject> leaves,
                                Map<ResourceLocation, ResourceLocation> parents) {
        flatten(id, id.getPath(), src, leaves, parents);
    }

    private static List<ResourceLocation> flatten(ResourceLocation id, String legacyPath, JsonObject src,
            Map<ResourceLocation, JsonObject> leaves, Map<ResourceLocation, ResourceLocation> parents) {
        boolean routeB = parents != null;
        boolean hidden = readHiddenFlag(src);
        List<ResourceLocation> ids = routeB ? List.of() : new ArrayList<>();
        if (!routeB) MULTIPLE_DISPLAY_MAP.put(id, buildDisplay(id, legacyPath, src));

        for (var entry : src.entrySet()) {
            String key = entry.getKey();
            if (META_KEYS.contains(key) || !entry.getValue().isJsonObject()) continue;
            JsonObject child = entry.getValue().getAsJsonObject();
            ResourceLocation childId = ResourceLocation.tryParse(id + "_" + key);
            if (childId == null) {
                CompatTranslationLog.fail(id, "invalid multiple child key: " + key);
                continue;
            }
            // Never split on underscores. Both parent paths and child keys can contain them.
            String childPath = legacyPath + "/" + key;
            if (routeB) {
                parents.put(childId, id);
                CompatAttachments.registerLegacySyntheticId(id.getNamespace() + ":" + childPath, childId.toString());
            }
            boolean nested = isMultipleType(OriginsFormatDetector.getType(child));
            // Preserve the two historical scopes for *:* references. Route A resolves
            // a subtree at its outer container, Route B resolves at the immediate parent.
            if (!routeB || !nested) child = resolveSelfReferences(child, id);
            if (hidden && !readHiddenFlag(child)) child.addProperty("hidden", true);
            if (nested) {
                try {
                    var descendants = flatten(childId, childPath, child, leaves, parents);
                    if (!routeB) ids.addAll(descendants);
                } catch (Exception e) {
                    String reason = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    NeoOrigins.LOGGER.warn("OriginsCompat: Failed to expand nested multiple {}: {}", childId, reason);
                    CompatTranslationLog.fail(childId, "nested origins:multiple expansion error: " + reason);
                }
            } else {
                leaves.put(childId, child);
                if (!routeB) ids.add(childId);
            }
        }
        if (!routeB && !ids.isEmpty()) MULTIPLE_EXPANSION_MAP.put(id, Collections.unmodifiableList(ids));
        return ids;
    }

    /**
     * Expands an {@code origins:attribute} power that ships a {@code modifiers}
     * array (multiple modifiers in one power) into N synthetic
     * single-modifier {@code origins:attribute} powers — one per array entry.
     *
     * <p>{@code OriginsPowerTranslator.translateAttribute} can only emit one
     * {@code neoorigins:attribute_modifier} per call; multi-modifier authors
     * (very common in Apoli-derivative packs — MoR Pixie pixie_properties has
     * 7 modifiers in one power) would silently lose all but the first
     * modifier without this pre-pass.
     *
     * <p>Synthetic IDs use the {@code <originalPath>/mod_<index>} pattern,
     * matching the {@code origins:multiple} convention so the expansion map
     * and origin power-list rewrite work uniformly.
     *
     * <p>Returns an empty map (and does not record an expansion) if the JSON
     * has fewer than two modifiers — caller can fall through to the normal
     * single-power translation path.
     */
    public static Map<ResourceLocation, JsonObject> expandAttributeMulti(ResourceLocation id, JsonObject src) {
        if (!src.has("modifiers") || !src.get("modifiers").isJsonArray()) return Map.of();
        com.google.gson.JsonArray modifiers = src.getAsJsonArray("modifiers");
        if (modifiers.size() < 2) return Map.of();

        Map<ResourceLocation, JsonObject> result = new HashMap<>();
        List<ResourceLocation> syntheticIds = new ArrayList<>();

        MULTIPLE_DISPLAY_MAP.put(id, buildDisplay(id, id.getPath(), src));

        for (int i = 0; i < modifiers.size(); i++) {
            JsonElement el = modifiers.get(i);
            if (!el.isJsonObject()) continue;

            ResourceLocation syntheticId = ResourceLocation.fromNamespaceAndPath(
                id.getNamespace(),
                id.getPath() + "/mod_" + i
            );

            // Build a single-modifier origins:attribute that the regular
            // translator path will compile into a neoorigins:attribute_modifier.
            JsonObject sub = new JsonObject();
            sub.addProperty("type", "origins:attribute");
            sub.add("modifier", el);
            // Carry top-level condition / equipment_condition / location_condition
            // through verbatim — they apply to every modifier in the original.
            for (String passthrough : new String[] {"condition", "equipment_condition", "location_condition"}) {
                if (src.has(passthrough)) sub.add(passthrough, src.get(passthrough));
            }

            syntheticIds.add(syntheticId);
            OriginsPowerTranslator.translate(syntheticId, sub).ifPresent(out -> result.put(syntheticId, out));
        }

        if (!syntheticIds.isEmpty()) {
            MULTIPLE_EXPANSION_MAP.put(id, Collections.unmodifiableList(syntheticIds));
        }
        return result;
    }

    /**
     * Display metadata for a collapsed parent row: inline {@code name} /
     * {@code description} when authored, plus the Apoli auto translation keys
     * built from the parent's original (slash-form) path so lang-file-only
     * packs (Origins++) still render a proper title. The screen resolves
     * {@code auto_*} only when the lang file actually has the key.
     */
    private static JsonObject buildDisplay(ResourceLocation id, String legacyPath, JsonObject src) {
        JsonObject display = new JsonObject();
        if (src.has("name"))        display.add("name",        src.get("name"));
        if (src.has("description")) display.add("description", src.get("description"));
        display.addProperty("auto_name", "power." + id.getNamespace() + "." + legacyPath + ".name");
        display.addProperty("auto_description", "power." + id.getNamespace() + "." + legacyPath + ".description");
        return display;
    }

    /**
     * Rewrites {@code *:*_<subkey>} self-references in a sub-power JSON to
     * the resolved synthetic form {@code namespace:parentPath_subkey} (Apoli
     * convention — matches how the synthetic sub-power id is built above).
     */
    static JsonObject resolveSelfReferences(JsonObject json, ResourceLocation parentId) {
        if (!containsSelfReference(json)) return json;
        String raw = json.toString();
        String resolved = raw.replace("*:*_", parentId.getNamespace() + ":" + parentId.getPath() + "_");
        resolved = resolved.replace("*:*", parentId.toString());
        return JsonParser.parseString(resolved).getAsJsonObject();
    }

    /** Most children have no placeholder. Avoid serializing each whole subtree just to check. */
    private static boolean containsSelfReference(JsonElement element) {
        if (element.isJsonObject()) {
            for (var entry : element.getAsJsonObject().entrySet()) {
                if (entry.getKey().contains("*:*") || containsSelfReference(entry.getValue())) return true;
            }
        } else if (element.isJsonArray()) {
            for (var child : element.getAsJsonArray()) {
                if (containsSelfReference(child)) return true;
            }
        } else if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            return element.getAsString().contains("*:*");
        }
        return false;
    }
}
