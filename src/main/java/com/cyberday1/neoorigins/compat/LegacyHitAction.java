package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.compat.action.BiEntityAction;
import com.cyberday1.neoorigins.compat.action.BiEntityActionParser;
import com.cyberday1.neoorigins.compat.util.JsonHelpers;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonObject;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * Pair action of a power that reacts to a hit its holder takes. A power written as {@code origins:}
 * keeps Apoli's roles (actor = attacker, target = holder); one written as {@code neoorigins:} has
 * them the other way round (actor = holder, target = attacker).
 */
@FunctionalInterface
interface LegacyHitAction {
    LegacyHitAction NOOP = (holder, source) -> {};

    void execute(ServerPlayer holder, DamageSource source);

    static LegacyHitAction parse(JsonObject power, String id) {
        if (!power.has(OriginsFormatDetector.AUTHORED_TYPE_KEY)) return parseField(power, "bientity_action", id);
        var pair = BiEntityActionParser.parseField(power, "bientity_action", id);
        return (holder, source) -> {
            var attacker = attacker(source);
            if (attacker != null && attacker != holder) pair.execute(holder, attacker);
        };
    }

    private static LegacyHitAction parseField(JsonObject parent, String field, String id) {
        return JsonHelpers.parseArrayOrSingle(parent, field, id, NOOP, LegacyHitAction::parseImported, actions ->
            (holder, source) -> {
                for (var action : actions) action.execute(holder, source);
            });
    }

    private static LegacyHitAction parseImported(JsonObject json, String id) {
        return switch (OriginsFormatDetector.canonicalPowerType(OriginsFormatDetector.getType(json)).replace("apace:", "origins:")) {
            case "origins:and" -> parseField(json, "actions", id);
            case "origins:target_action" -> onHolder(json, id);
            // Running it on the native pair's target keeps mob support and the holder's build rights.
            case "origins:actor_action" -> onAttacker(BiEntityActionParser.parse(retyped(json, "origins:target_action"), id));
            // The swapped pair is the native one.
            case "origins:invert" -> onAttacker(BiEntityActionParser.parseField(json, "action", id));
            case "origins:damage" -> {
                var damage = BiEntityActionParser.pairDamage(json);
                yield (holder, source) -> damage.hurt(attacker(source), holder);
            }
            case "origins:add_velocity" -> {
                var velocity = BiEntityActionParser.pairVelocity(json);
                yield onAttacker((holder, attacker) -> velocity.push(attacker, holder));
            }
            case "origins:mount" -> onAttacker((holder, attacker) -> attacker.startRiding(holder, true, true));
            case "origins:chance" -> {
                float chance = json.has("chance") ? json.get("chance").getAsFloat() : 0.5f;
                var action = parseField(json, json.has("action") ? "action" : "success_action", id);
                var fail = parseField(json, "fail_action", id);
                yield (holder, source) ->
                    (holder.getRandom().nextFloat() < chance ? action : fail).execute(holder, source);
            }
            case "origins:if_else" -> {
                var condition = condition(json, id);
                var yes = parseField(json, "if_action", id);
                var no = parseField(json, "else_action", id);
                yield (holder, source) ->
                    (condition.test(holder, source, 0) ? yes : no).execute(holder, source);
            }
            case "origins:if_else_list" -> ifElseList(json, id);
            case "origins:choice" -> choice(json, id);
            case "origins:delay" -> {
                int ticks = json.has("ticks") ? json.get("ticks").getAsInt() : 1;
                var action = parseField(json, "action", id);
                yield (holder, source) -> {
                    var server = holder.level().getServer();
                    if (server == null) return;
                    CompatTickScheduler.schedule(server.getTickCount() + ticks, holder,
                        player -> action.execute(player, source));
                };
            }
            // Not a pair verb: plain entity actions keep running on the holder.
            default -> onAttacker(BiEntityActionParser.parse(json, id));
        };
    }

    /** An action field that names the attacker itself, so it means the same however the power is spelled. */
    static LegacyHitAction attackerAction(JsonObject power, String field, String id) {
        if (!power.has(field)) return NOOP;
        var wrapper = new JsonObject();
        wrapper.addProperty("type", "origins:target_action");
        wrapper.add("action", power.get(field));
        return onAttacker(BiEntityActionParser.parse(wrapper, id));
    }

    private static LegacyHitAction onAttacker(BiEntityAction action) {
        return (holder, source) -> {
            var attacker = attacker(source);
            if (attacker != null) action.execute(holder, attacker);
        };
    }

    /** Also runs for damage nobody dealt, such as a fall. */
    private static LegacyHitAction onHolder(JsonObject json, String id) {
        var action = ActionParser.parseField(json, "action", id);
        return (holder, source) -> {
            var attacker = attacker(source);
            if (attacker == null) {
                action.execute(holder);
                return;
            }
            Object previous = ActionContextHolder.set(new EventPowerIndex.EntityInteractContext(attacker));
            try { action.execute(holder); }
            finally { ActionContextHolder.restore(previous); }
        };
    }

    private static LegacyHitAction ifElseList(JsonObject json, String id) {
        record Branch(LegacyDamageCondition condition, LegacyHitAction action) {}
        List<Branch> branches = new ArrayList<>();
        for (var value : JsonHelpers.asArray(json, "actions")) {
            if (value instanceof JsonObject branch && branch.has("condition")) {
                branches.add(new Branch(condition(branch, id), parseField(branch, "action", id)));
            }
        }
        return (holder, source) -> {
            for (var branch : branches) {
                if (branch.condition().test(holder, source, 0)) {
                    branch.action().execute(holder, source);
                    return;
                }
            }
        };
    }

    private static LegacyHitAction choice(JsonObject json, String id) {
        record Option(LegacyHitAction action, int weight) {}
        List<Option> options = new ArrayList<>();
        for (var value : JsonHelpers.asArray(json, "actions")) {
            if (value instanceof JsonObject entry) {
                options.add(new Option(parseField(entry, entry.has("element") ? "element" : "action", id),
                    entry.has("weight") ? entry.get("weight").getAsInt() : 1));
            }
        }
        int total = options.stream().mapToInt(Option::weight).sum();
        if (total <= 0) return NOOP;
        return (holder, source) -> {
            int roll = holder.getRandom().nextInt(total);
            for (var option : options) {
                roll -= option.weight();
                if (roll < 0) {
                    option.action().execute(holder, source);
                    return;
                }
            }
        };
    }

    private static LegacyDamageCondition condition(JsonObject branch, String id) {
        try {
            return LegacyDamageCondition.pair(JsonHelpers.branchCondition(branch), id);
        } catch (RuntimeException e) {
            CompatWarningCollector.recordUnsupportedAction("neoorigins:if_else", id,
                "pair condition cannot be evaluated for a hit taken, so its branch never runs: " + e.getMessage());
            return (holder, source, amount) -> false;
        }
    }

    private static JsonObject retyped(JsonObject json, String type) {
        var copy = json.deepCopy();
        copy.addProperty("type", type);
        return copy;
    }

    /** Null as well once the attacker is gone, which a delayed action can outlive. */
    private static LivingEntity attacker(DamageSource source) {
        return source.getEntity() instanceof LivingEntity living && !living.isRemoved() ? living : null;
    }
}
