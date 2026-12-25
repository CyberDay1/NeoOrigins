package com.cyberday1.neoorigins.api.origin;

import com.cyberday1.neoorigins.compat.CompatAttachments;
import com.cyberday1.neoorigins.compat.condition.ComparisonType;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Condition that gates origin visibility in the picker based on previous
 * layer choices and player-specific unlocks. The server checks live player
 * data, while the picker uses the results sent for that player.
 *
 * <p>Parsed from the {@code "condition"} field of conditioned origin entries
 * in layer JSON. Supports these condition types:
 * <ul>
 *   <li>{@code origins:origin} — checks if a specific origin was chosen in a specific layer</li>
 *   <li>{@code origins:advancement} and {@code origins:resource} — player unlocks</li>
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

    default boolean test(Map<ResourceLocation, ResourceLocation> chosenOrigins, Predicate<PlayerCheck> unlocked) {
        return test(chosenOrigins);
    }

    /** A parent is required only when every path through the condition needs it. */
    default boolean requiresParent(Predicate<ResourceLocation> matches) {
        return switch (this) {
            case OriginCheck check -> !check.inverted() && matches.test(check.layer());
            case And and -> and.conditions().stream().anyMatch(c -> c.requiresParent(matches));
            case Or or -> or.conditions().stream().allMatch(c -> c.requiresParent(matches));
            case PlayerCheck ignored -> false;
        };
    }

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
                    ? LayerDataManager.canonicalLayerId(ResourceLocation.parse(json.get("layer").getAsString()))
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
            case "origins:advancement", "apoli:advancement", "neoorigins:advancement" ->
                new Advancement(ResourceLocation.parse(json.get("advancement").getAsString()),
                    json.has("inverted") && json.get("inverted").getAsBoolean());
            case "origins:resource", "apoli:resource", "neoorigins:resource" ->
                new Resource(ResourceLocation.parse(json.get("resource").getAsString()),
                    json.has("comparison") ? json.get("comparison").getAsString() : ">=",
                    json.has("compare_to") ? json.get("compare_to").getAsInt() : 0,
                    json.has("inverted") && json.get("inverted").getAsBoolean());
            case "origins:or", "apace:or", "neoorigins:or" -> {
                List<OriginCondition> subs = parseSubConditions(json);
                yield subs.isEmpty() ? null : new Or(subs);
            }
            default -> null;
        };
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

    sealed interface PlayerCheck extends OriginCondition {
        boolean matches(ServerPlayer player);

        @Override
        default boolean test(Map<ResourceLocation, ResourceLocation> chosenOrigins) {
            // Without a player there is no evidence of an unlock.
            return false;
        }

        @Override
        default boolean test(Map<ResourceLocation, ResourceLocation> chosenOrigins, Predicate<PlayerCheck> unlocked) {
            return unlocked.test(this);
        }
    }

    record Advancement(ResourceLocation id, boolean inverted) implements PlayerCheck {
        @Override
        public boolean matches(ServerPlayer player) {
            var advancement = player.server.getAdvancements().get(id);
            return advancement != null && player.getAdvancements().getOrStartProgress(advancement).isDone() != inverted;
        }

        @Override
        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            obj.addProperty("type", "origins:advancement");
            obj.addProperty("advancement", id.toString());
            if (inverted) obj.addProperty("inverted", true);
            return obj;
        }
    }

    record Resource(ResourceLocation id, String comparison, int target, boolean inverted) implements PlayerCheck {
        @Override
        public boolean matches(ServerPlayer player) {
            var state = player.getData(CompatAttachments.resourceState());
            String key = id.toString();
            // A lock counter often starts at 1. An absent counter is not an explicit zero.
            return state.has(key) && ComparisonType.fromString(comparison).test(state.get(key, 0), target) != inverted;
        }

        @Override
        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            obj.addProperty("type", "origins:resource");
            obj.addProperty("resource", id.toString());
            obj.addProperty("comparison", comparison);
            obj.addProperty("compare_to", target);
            if (inverted) obj.addProperty("inverted", true);
            return obj;
        }
    }

    /** All sub-conditions must pass. */
    record And(List<OriginCondition> conditions) implements OriginCondition {
        @Override
        public boolean test(Map<ResourceLocation, ResourceLocation> chosenOrigins) {
            return test(chosenOrigins, check -> false);
        }

        @Override
        public boolean test(Map<ResourceLocation, ResourceLocation> chosenOrigins, Predicate<PlayerCheck> unlocked) {
            for (OriginCondition c : conditions) {
                if (!c.test(chosenOrigins, unlocked)) return false;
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
            return test(chosenOrigins, check -> false);
        }

        @Override
        public boolean test(Map<ResourceLocation, ResourceLocation> chosenOrigins, Predicate<PlayerCheck> unlocked) {
            for (OriginCondition c : conditions) {
                if (c.test(chosenOrigins, unlocked)) return true;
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
