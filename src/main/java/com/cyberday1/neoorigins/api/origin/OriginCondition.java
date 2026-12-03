package com.cyberday1.neoorigins.api.origin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Condition that gates origin visibility in the picker based on previous
 * layer choices. Evaluated purely against the player's chosen-origins map
 * (no entity dependency), so it works identically on client and server.
 *
 * <p>Parsed from the {@code "condition"} field of conditioned origin entries
 * in layer JSON. Supports three condition types:
 * <ul>
 *   <li>{@code origins:origin} — checks if a specific origin was chosen in a specific layer</li>
 *   <li>{@code origins:and} — all sub-conditions must pass</li>
 *   <li>{@code origins:or} — any sub-condition must pass</li>
 * </ul>
 *
 * <p>Example JSON:
 * <pre>{@code
 * {
 *   "type": "origins:origin",
 *   "layer": "origins:origin",
 *   "origin": "mypack:elf",
 *   "inverted": false
 * }
 * }</pre>
 */
public sealed interface OriginCondition {

    /**
     * Evaluate this condition against the player's current layer→origin map.
     *
     * @param chosenOrigins map of layer ID → chosen origin ID
     * @return true if the condition is satisfied
     */
    boolean test(Map<ResourceLocation, ResourceLocation> chosenOrigins);

    /**
     * Parse an OriginCondition from a JSON object. Returns null if the
     * condition type is unrecognized (caller should treat as always-false
     * or log a warning).
     *
     * @throws RuntimeException on an invalid id, at any depth. Never null for one:
     *     null reads as "no condition", which would open the origin to everyone.
     */
    static OriginCondition parse(JsonObject json) {
        if (json == null) return null;
        String type = json.has("type") ? json.get("type").getAsString() : "";

        return switch (type) {
            case "origins:origin", "apace:origin", "neoorigins:origin" -> {
                ResourceLocation layer = json.has("layer")
                    ? canonicalizeLayerId(ResourceLocation.parse(json.get("layer").getAsString()))
                    : ResourceLocation.fromNamespaceAndPath("neoorigins", "origin");
                ResourceLocation origin = json.has("origin")
                    ? ResourceLocation.parse(json.get("origin").getAsString())
                    : null;
                if (origin == null) yield null;
                boolean inverted = json.has("inverted") && json.get("inverted").getAsBoolean();
                yield new OriginCheck(layer, origin, inverted);
            }
            case "origins:and", "apace:and", "neoorigins:and" -> {
                List<OriginCondition> subs = parseSubConditions(json);
                yield subs.isEmpty() ? null : new And(subs);
            }
            case "origins:or", "apace:or", "neoorigins:or" -> {
                List<OriginCondition> subs = parseSubConditions(json);
                yield subs.isEmpty() ? null : new Or(subs);
            }
            default -> null;
        };
    }

    /**
     * Canonicalize a layer ID referenced in a condition so it matches the
     * layer ID used by the chosen-origins map at runtime. {@code origins:origin}
     * and {@code apace:origin} are always folded into {@code neoorigins:origin}
     * by {@code LayerDataManager.mergeCompatOriginIntoNeo}, so a condition that
     * references the compat ID must be rewritten to look up the canonical ID.
     * Other namespaces are left as-is — foreign layers only fold when not marked
     * standalone (see {@code LayerDataManager.mergeForeignSamePathLayers}), and
     * we don't have that visibility at parse time.
     */
    private static ResourceLocation canonicalizeLayerId(ResourceLocation layer) {
        String ns = layer.getNamespace();
        if (("origins".equals(ns) || "apace".equals(ns)) && "origin".equals(layer.getPath())) {
            return ResourceLocation.fromNamespaceAndPath("neoorigins", "origin");
        }
        return layer;
    }

    private static List<OriginCondition> parseSubConditions(JsonObject json) {
        List<OriginCondition> subs = new ArrayList<>();
        if (json.has("conditions") && json.get("conditions").isJsonArray()) {
            for (JsonElement el : json.getAsJsonArray("conditions")) {
                if (el.isJsonObject()) {
                    OriginCondition sub = parse(el.getAsJsonObject());
                    if (sub != null) subs.add(sub);
                }
            }
        }
        return subs;
    }

    /**
     * Serialize this condition back to JSON for codec round-tripping
     * (used by SyncOriginRegistryPayload via ConditionedOrigin.CODEC).
     */
    JsonObject toJson();

    // ── Implementations ─────────────────────────────────────────────────

    /**
     * Checks if a specific origin was chosen in a specific layer.
     * When {@code inverted} is true, passes when the origin was NOT chosen.
     */
    record OriginCheck(ResourceLocation layer, ResourceLocation origin, boolean inverted) implements OriginCondition {
        @Override
        public boolean test(Map<ResourceLocation, ResourceLocation> chosenOrigins) {
            ResourceLocation chosen = chosenOrigins.get(layer);
            boolean matches = origin.equals(chosen);
            return inverted ? !matches : matches;
        }

        @Override
        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            obj.addProperty("type", "origins:origin");
            obj.addProperty("layer", layer.toString());
            obj.addProperty("origin", origin.toString());
            if (inverted) obj.addProperty("inverted", true);
            return obj;
        }
    }

    /** All sub-conditions must pass. */
    record And(List<OriginCondition> conditions) implements OriginCondition {
        @Override
        public boolean test(Map<ResourceLocation, ResourceLocation> chosenOrigins) {
            for (OriginCondition c : conditions) {
                if (!c.test(chosenOrigins)) return false;
            }
            return true;
        }

        @Override
        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            obj.addProperty("type", "origins:and");
            JsonArray arr = new JsonArray();
            for (OriginCondition c : conditions) arr.add(c.toJson());
            obj.add("conditions", arr);
            return obj;
        }
    }

    /** Any sub-condition must pass. */
    record Or(List<OriginCondition> conditions) implements OriginCondition {
        @Override
        public boolean test(Map<ResourceLocation, ResourceLocation> chosenOrigins) {
            for (OriginCondition c : conditions) {
                if (c.test(chosenOrigins)) return true;
            }
            return false;
        }

        @Override
        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            obj.addProperty("type", "origins:or");
            JsonArray arr = new JsonArray();
            for (OriginCondition c : conditions) arr.add(c.toJson());
            obj.add("conditions", arr);
            return obj;
        }
    }
}
