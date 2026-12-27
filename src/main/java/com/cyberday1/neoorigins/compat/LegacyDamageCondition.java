package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.compat.condition.ComparisonType;
import com.cyberday1.neoorigins.compat.condition.TargetConditionParser;
import com.cyberday1.neoorigins.compat.util.JsonHelpers;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;

/** Compiled Apoli damage predicates. An unsupported child invalidates the whole
 * expression, since ignoring it under NOT could make the power unconditional. */
@FunctionalInterface
interface LegacyDamageCondition {
    LegacyDamageCondition ALWAYS = (player, source, amount) -> true;

    boolean test(ServerPlayer player, DamageSource source, float amount);

    static boolean requiresDamageHandler(JsonObject power) {
        if (power.has("condition") || power.has("bientity_condition") || power.has("self_action")
                || power.has("bientity_action") || power.has("attacker_action") || power.has("modifiers") || dynamicModifier(power)) return true;
        if (!power.has("damage_condition")) return false;
        if (!(power.get("damage_condition") instanceof JsonObject dc) || inverted(dc)) return true;
        return switch (OriginsFormatDetector.getType(dc)) {
            case "origins:name", "apace:name" -> !string(dc, "name");
            case "origins:type", "apace:type" -> !string(dc, "damage_type");
            default -> true;
        };
    }

    static boolean dynamicModifier(JsonObject power) {
        if (power.get("modifier") instanceof JsonObject mod
                && (mod.has("resource") || mod.has("modifier") || mod.has("modifiers"))) return true;
        if (power.get("modifiers") instanceof JsonArray mods) {
            for (var entry : mods) {
                if (entry instanceof JsonObject mod
                        && (mod.has("resource") || mod.has("modifier") || mod.has("modifiers"))) return true;
            }
        }
        return false;
    }

    /** The three native invulnerability lists form a single disjunction. */
    static boolean project(JsonElement element, JsonObject out) {
        if (!(element instanceof JsonObject dc) || inverted(dc)) return false;
        String type = verb(dc);
        if ("neoorigins:or".equals(type) || "neoorigins:any_of".equals(type)) {
            if (!(dc.get("conditions") instanceof JsonArray children) || children.isEmpty()) return false;
            for (var child : children) if (!project(child, out)) return false;
            return true;
        }
        String key;
        String value;
        if ("neoorigins:name".equals(type) && string(dc, "name")) {
            key = "msg_ids";
            value = dc.get("name").getAsString();
        } else if ("neoorigins:type".equals(type) && string(dc, "damage_type")) {
            key = "damage_types";
            value = dc.get("damage_type").getAsString();
        } else {
            key = "damage_tags";
            value = damageTag(dc);
            if (value == null) return false;
        }
        if (!out.has(key)) out.add(key, new JsonArray());
        out.getAsJsonArray(key).add(value);
        return true;
    }

    private static String damageTag(JsonObject dc) {
        return switch (verb(dc)) {
            case "neoorigins:tag", "neoorigins:in_tag" -> string(dc, "tag") ? dc.get("tag").getAsString() : null;
            case "neoorigins:fire" -> "minecraft:is_fire";
            case "neoorigins:explosion", "neoorigins:explosive" -> "minecraft:is_explosion";
            case "neoorigins:fall", "neoorigins:from_falling" -> "minecraft:is_fall";
            case "neoorigins:projectile" -> dc.has("projectile") || dc.has("projectile_condition")
                ? null : "minecraft:is_projectile";
            default -> null;
        };
    }

    static LegacyDamageCondition parse(JsonObject power, String id) {
        return power.has("damage_condition") ? compile(power.get("damage_condition"), id, false) : ALWAYS;
    }

    static LegacyDamageCondition parseIncoming(JsonObject power, String id) {
        var damage = parse(power, id);
        if (!power.has("bientity_condition")) return damage;
        var pair = pair(power.get("bientity_condition"), id);
        return (player, source, amount) -> damage.test(player, source, amount) && pair.test(player, source, amount);
    }

    /** A pair condition on a hit taken, in Apoli's roles. It ignores the damage amount. */
    static LegacyDamageCondition pair(JsonElement condition, String id) {
        return compile(condition, id, true);
    }

    private static LegacyDamageCondition compile(JsonElement element, String id, boolean pair) {
        if (!(element instanceof JsonObject dc)) throw new IllegalArgumentException("Malformed damage predicate");
        var predicate = switch (verb(dc)) {
            case "neoorigins:or", "neoorigins:any_of" -> combine(dc, id, pair, false);
            case "neoorigins:and", "neoorigins:all_of" -> combine(dc, id, pair, true);
            case "neoorigins:not" -> compile(dc.get("condition"), id, pair).negate();
            case "neoorigins:constant" -> dc.get("value").getAsBoolean() ? ALWAYS : ALWAYS.negate();
            case "neoorigins:allow" -> ALWAYS;
            default -> pair ? incomingPair(dc, id) : damage(dc, id);
        };
        return inverted(dc) ? predicate.negate() : predicate;
    }

    private LegacyDamageCondition negate() {
        return (player, source, amount) -> !test(player, source, amount);
    }

    private static LegacyDamageCondition combine(JsonObject dc, String id, boolean pair, boolean all) {
        if (!(dc.get("conditions") instanceof JsonArray children) || children.isEmpty()) {
            throw new IllegalArgumentException("Expected nonempty damage conditions");
        }
        var tests = new ArrayList<LegacyDamageCondition>(children.size());
        for (var child : children) tests.add(compile(child, id, pair));
        return (player, source, amount) -> {
            for (var test : tests) if (test.test(player, source, amount) != all) return !all;
            return all;
        };
    }

    private static LegacyDamageCondition damage(JsonObject dc, String id) {
        var tagId = damageTag(dc);
        if (tagId != null) {
            var tag = TagKey.create(Registries.DAMAGE_TYPE, ResourceLocation.parse(tagId));
            return (player, source, amount) -> source.is(tag);
        }
        return switch (verb(dc)) {
            case "neoorigins:name" -> {
                if (!string(dc, "name")) throw new IllegalArgumentException("Expected damage name");
                String name = dc.get("name").getAsString();
                yield (player, source, amount) -> name.equalsIgnoreCase(source.getMsgId());
            }
            case "neoorigins:type" -> {
                var key = ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.parse(dc.get("damage_type").getAsString()));
                yield (player, source, amount) -> source.is(key);
            }
            case "neoorigins:amount" -> {
                var comparison = ComparisonType.fromString(dc.has("comparison") ? dc.get("comparison").getAsString() : ">=");
                double threshold = dc.has("compare_to") ? dc.get("compare_to").getAsDouble() : 0;
                yield (player, source, amount) -> comparison.test(amount, threshold);
            }
            case "neoorigins:projectile" -> projectile(dc);
            // The inner condition is optional: bare, this only asks that something dealt the damage.
            case "neoorigins:attacker" -> dc.has("entity_condition") ? attacker(dc.getAsJsonObject("entity_condition"), id)
                : (player, source, amount) -> source.getEntity() != null;
            default -> throw new IllegalArgumentException("Unsupported damage condition " + verb(dc));
        };
    }

    private static LegacyDamageCondition projectile(JsonObject dc) {
        var type = dc.has("projectile") ? ResourceLocation.parse(dc.get("projectile").getAsString()) : null;
        var predicate = dc.getAsJsonObject("projectile_condition");
        boolean checkFire = predicate != null && !"neoorigins:allow".equals(verb(predicate));
        if (checkFire && !"neoorigins:on_fire".equals(verb(predicate))) {
            throw new IllegalArgumentException("Unsupported projectile condition " + verb(predicate));
        }
        boolean burning = checkFire && !inverted(predicate);
        return (player, source, amount) -> {
            var projectile = source.getDirectEntity();
            return projectile != null && source.is(DamageTypeTags.IS_PROJECTILE)
                && (type == null || type.equals(BuiltInRegistries.ENTITY_TYPE.getKey(projectile.getType())))
                && (!checkFire || projectile.isOnFire() == burning);
        };
    }

    // For damage taken Apoli's actor is the attacker and its target is the holder.
    private static LegacyDamageCondition incomingPair(JsonObject dc, String id) {
        return switch (verb(dc)) {
            case "neoorigins:target_condition" -> {
                if (!dc.has("condition")) throw new IllegalArgumentException("Missing target condition");
                var condition = OriginsCompatPowerLoader.checkedCondition(dc, id);
                yield (player, source, amount) -> condition.test(player);
            }
            case "neoorigins:actor_condition" -> attacker(dc.getAsJsonObject("condition"), id);
            case "neoorigins:can_see" -> (player, source, amount) ->
                source.getEntity() instanceof LivingEntity actor && actor.hasLineOfSight(player);
            default -> throw new IllegalArgumentException("Unsupported damage pair condition " + verb(dc));
        };
    }

    private static LegacyDamageCondition attacker(JsonObject condition, String id) {
        if (condition == null) throw new IllegalArgumentException("Missing attacker condition");
        if ("neoorigins:passenger".equals(verb(condition))
                && condition.get("bientity_condition") instanceof JsonObject pair
                && "neoorigins:riding_recursive".equals(verb(pair)) && !inverted(pair)) {
            // Every direct passenger is also riding this vehicle recursively.
            var op = ComparisonType.fromString(condition.has("comparison") ? condition.get("comparison").getAsString() : ">");
            int count = condition.has("compare_to") ? condition.get("compare_to").getAsInt() : 0;
            boolean negate = inverted(condition);
            return (player, source, amount) -> source.getEntity() != null
                && op.test(source.getEntity().getPassengers().size(), count) != negate;
        }
        // Use the explicit-pair parser so player-only predicates read the attacker's data.
        JsonObject wrapper = new JsonObject();
        wrapper.addProperty("type", "origins:target_condition");
        wrapper.add("condition", condition);
        var test = TargetConditionParser.parseBiEntity(wrapper, id);
        if (test == null) throw new IllegalArgumentException("Unsupported attacker condition " + verb(condition));
        return (player, source, amount) -> source.getEntity() != null && test.test(player, source.getEntity());
    }

    private static String verb(JsonObject json) {
        return JsonHelpers.canonicalVerb(OriginsFormatDetector.getType(json));
    }

    private static boolean inverted(JsonObject json) {
        return json.has("inverted") && json.get("inverted").getAsBoolean();
    }

    private static boolean string(JsonObject json, String field) {
        return json.has(field) && json.get(field).isJsonPrimitive()
            && json.getAsJsonPrimitive(field).isString() && !json.get(field).getAsString().isBlank();
    }
}
