package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.attachment.EntityAttachments;
import com.cyberday1.neoorigins.attachment.MobPowerData;
import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.compat.action.TargetAction;
import com.cyberday1.neoorigins.compat.action.TargetActionParser;
import com.cyberday1.neoorigins.compat.condition.ComparisonType;
import com.cyberday1.neoorigins.compat.condition.TargetCondition;
import com.cyberday1.neoorigins.compat.condition.TargetConditionParser;
import com.cyberday1.neoorigins.compat.util.JsonHelpers;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Imported powers that a pack grants to a mob, such as the fox left behind by a sleeping Fox player.
 *
 * <p>A mob runs {@code resource}, {@code action_over_time}, {@code action_on_callback} and
 * {@code invulnerability}. A power is only granted when all of its other parts are in {@link #OMITTED}
 * and every action and condition is understood: running half of one could, for example, freeze a mob
 * and never release it.
 */
public final class LegacyMobPowers {
    /** Looks and reactions that a mob can go without. */
    private static final Set<String> OMITTED = Set.of("neoorigins:invisibility", "neoorigins:model_color",
        "neoorigins:shaking", "neoorigins:prevent_feature_render", "neoorigins:prevent_being_used",
        "neoorigins:self_glow", "neoorigins:particle", "neoorigins:action_when_hit");
    private static final TargetCondition ALWAYS = (mob, granter) -> true;

    private record Meter(int min, int max, int start, TargetAction atMin, TargetAction atMax) {}
    private record Ticker(int interval, TargetCondition when, TargetAction action) {}
    private record Shield(TargetCondition when, LegacyDamageCondition damage) {}
    private record Delayed(long due, LivingEntity mob, TargetAction action) {}

    private static final class MobPower {
        final Map<ResourceLocation, Meter> meters = new HashMap<>();
        final List<Ticker> tickers = new ArrayList<>();
        final List<Shield> shields = new ArrayList<>();
        final List<TargetAction> gained = new ArrayList<>();
        final List<TargetAction> lost = new ArrayList<>();
    }

    /** Signals a part a mob cannot run, which rules out the whole power. */
    private static final class Unsupported extends RuntimeException {
        Unsupported(String part) { super(part, null, false, false); }
    }

    private static Map<ResourceLocation, JsonObject> sources = Map.of();
    private static final Map<ResourceLocation, List<ResourceLocation>> CHILDREN = new HashMap<>();
    private static final Map<ResourceLocation, Optional<MobPower>> COMPILED = new HashMap<>();
    private static final Set<LivingEntity> HOLDERS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final List<Delayed> DELAYED = new ArrayList<>();

    private LegacyMobPowers() {}

    /** Called at the start of a reload, before any action that might grant one of these is parsed. */
    static void load(Map<ResourceLocation, JsonObject> powers, Map<ResourceLocation, ResourceLocation> parents) {
        sources = powers;
        COMPILED.clear();
        CHILDREN.clear();
        parents.forEach((child, parent) -> CHILDREN.computeIfAbsent(parent, k -> new ArrayList<>()).add(child));
    }

    /** Every grant has been compiled by now, so the parsed files can go. */
    static void loaded() {
        sources = Map.of();
        CHILDREN.clear();
    }

    // ---- Granting ----

    /** The mob side of {@code grant_power}, or null when a mob cannot run the power. */
    public static TargetAction grantAction(JsonObject json) {
        var id = powerId(json);
        if (id == null || sources.isEmpty() || power(id) == null) return null;
        return (mob, granter) -> grant(mob, granter, id);
    }

    /** Route the matching removal through the same mob lifecycle, including lost actions. */
    public static TargetAction revokeAction(JsonObject json) {
        var id = powerId(json);
        if (id == null || power(id) == null) return null;
        return (mob, granter) -> revoke(mob, granter, id);
    }

    static void grant(LivingEntity mob, ServerPlayer granter, ResourceLocation id) {
        var power = power(id);
        if (power == null) return;
        var data = mob.getData(EntityAttachments.mobPowerData());
        if (!data.powers.add(id)) return;
        if (granter != null) data.granter = Optional.of(granter.getUUID());
        power.meters.forEach((key, meter) -> data.resources.put(key, meter.start()));
        HOLDERS.add(mob);
        for (var action : power.gained) action.execute(mob, granter);
    }

    private static void revoke(LivingEntity mob, ServerPlayer granter, ResourceLocation id) {
        var data = held(mob);
        if (data == null || !data.powers.remove(id)) return;
        var power = power(id);
        if (power == null) return;
        for (var action : power.lost) action.execute(mob, granter);
        data.resources.keySet().removeAll(power.meters.keySet());
    }

    /** Picks up a holder that was saved with its powers. */
    public static void track(Entity entity) {
        if (entity instanceof LivingEntity mob && !mob.level().isClientSide() && held(mob) != null) HOLDERS.add(mob);
    }

    private static MobPowerData held(LivingEntity mob) {
        if (mob instanceof ServerPlayer || !mob.hasData(EntityAttachments.mobPowerData())) return null;
        var data = mob.getData(EntityAttachments.mobPowerData());
        return data.powers.isEmpty() ? null : data;
    }

    // ---- Running ----

    public static void tick(MinecraftServer server) {
        if (!DELAYED.isEmpty()) {
            var due = new ArrayList<Delayed>();
            DELAYED.removeIf(entry -> {
                if (gone(entry.mob(), server)) return true;
                if (entry.due() > server.getTickCount()) return false;
                due.add(entry);
                return true;
            });
            for (var entry : due) run(entry.mob(), null, server, entry.action());
        }
        if (HOLDERS.isEmpty()) return;
        HOLDERS.removeIf(mob -> gone(mob, server) || held(mob) == null);
        for (var mob : List.copyOf(HOLDERS)) {
            for (var id : List.copyOf(mob.getData(EntityAttachments.mobPowerData()).powers)) {
                var power = power(id);
                if (power == null) continue;
                for (var ticker : power.tickers) {
                    if (mob.tickCount % ticker.interval() != 0 || !has(mob, id)) continue;
                    run(mob, id, server, (holder, granter) -> {
                        if (ticker.when().test(holder, granter)) ticker.action().execute(holder, granter);
                    });
                }
            }
        }
    }

    private static boolean gone(LivingEntity mob, MinecraftServer server) {
        return mob.isRemoved() || mob.level().getServer() != server;
    }

    /** The granter may have left, so an action that needs them must not take the server down with it. */
    private static void run(LivingEntity mob, ResourceLocation id, MinecraftServer server, TargetAction action) {
        try {
            action.execute(mob, granter(mob, server));
        } catch (RuntimeException e) {
            NeoOrigins.LOGGER.warn("[CompatB] power {} failed on {}, so it was removed: {}",
                id, mob.getName().getString(), e.toString());
            if (id != null) mob.getData(EntityAttachments.mobPowerData()).powers.remove(id);
        }
    }

    private static ServerPlayer granter(LivingEntity mob, MinecraftServer server) {
        return mob.getData(EntityAttachments.mobPowerData()).granter
            .map(server.getPlayerList()::getPlayer).orElse(null);
    }

    /** @return true when the hit must be cancelled */
    public static boolean handleDamage(LivingEntity mob, DamageSource source, float amount) {
        // Packs also sweep up leftovers with /kill. One that is already leaving should not visibly die first.
        if (source.is(DamageTypes.GENERIC_KILL) && DELAYED.stream().anyMatch(entry -> entry.mob() == mob)) {
            mob.discard();
            return true;
        }
        // Commands and the void still kill it, as they do any invulnerable entity.
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        var data = HOLDERS.contains(mob) ? held(mob) : null;
        var server = data == null ? null : mob.level().getServer();
        if (server == null) return false;
        var granter = granter(mob, server);
        for (var id : data.powers) {
            var power = power(id);
            if (power == null) continue;
            for (var shield : power.shields) {
                if (shield.when().test(mob, granter) && shield.damage().test(granter, source, amount)) return true;
            }
        }
        return false;
    }

    private static boolean has(LivingEntity mob, ResourceLocation id) {
        var data = held(mob);
        return data != null && data.powers.contains(id);
    }

    private static void change(LivingEntity mob, ServerPlayer granter, ResourceLocation key, int amount, boolean set) {
        var data = held(mob);
        Integer before = data == null ? null : data.resources.get(key);
        if (before == null) return;
        for (var id : data.powers) {
            var power = power(id);
            var meter = power == null ? null : power.meters.get(key);
            if (meter == null) continue;
            int after = Math.clamp(set ? amount : (long) before + amount, meter.min(), meter.max());
            if (after == before) return;
            data.resources.put(key, after);
            if (after == meter.min()) meter.atMin().execute(mob, granter);
            else if (after == meter.max()) meter.atMax().execute(mob, granter);
            return;
        }
    }

    // ---- Compiling ----

    private static MobPower power(ResourceLocation id) {
        var known = COMPILED.get(id);
        if (known != null) return known.orElse(null);
        COMPILED.put(id, Optional.empty()); // a power that grants itself is not supported
        var parts = sources.containsKey(id) ? List.of(id) : CHILDREN.getOrDefault(id, List.of());
        if (parts.isEmpty()) return null;
        var power = new MobPower();
        try {
            for (var part : parts) compile(power, part, sources.get(part));
        } catch (RuntimeException e) {
            NeoOrigins.LOGGER.debug("[CompatB] {} is not granted to mobs: {}", id, e.getMessage());
            return null;
        }
        COMPILED.put(id, Optional.of(power));
        return power;
    }

    private static void compile(MobPower power, ResourceLocation id, JsonObject json) {
        String key = id.toString();
        String type = JsonHelpers.canonicalVerb(OriginsFormatDetector.getType(json));
        switch (type) {
            case "neoorigins:resource" -> {
                int min = integer(json, "min", 0);
                power.meters.put(id, new Meter(min, integer(json, "max", 100), integer(json, "start_value", min),
                    action(json.get("min_action"), key), action(json.get("max_action"), key)));
            }
            case "neoorigins:action_over_time" -> {
                if (json.has("rising_action") || json.has("falling_action")) throw new Unsupported("edge actions");
                power.tickers.add(new Ticker(Math.max(1, integer(json, "interval", 20)),
                    condition(json.get("condition"), key), action(json.get("entity_action"), key)));
            }
            case "neoorigins:action_on_callback" -> {
                power.gained.add(action(json.get("entity_action_gained"), key));
                power.gained.add(action(json.get("entity_action_added"), key));
                power.lost.add(action(json.get("entity_action_lost"), key));
                power.lost.add(action(json.get("entity_action_removed"), key));
            }
            case "neoorigins:invulnerability" -> power.shields.add(new Shield(
                condition(json.get("condition"), key), LegacyDamageCondition.parse(json, key)));
            default -> {
                if (!OMITTED.contains(type)) throw new Unsupported(type);
            }
        }
    }

    private static int integer(JsonObject json, String field, int fallback) {
        return json.has(field) ? json.get(field).getAsInt() : fallback;
    }

    private static ResourceLocation powerId(JsonObject json) {
        var value = json.has("power") ? json.get("power") : json.get("power_id");
        return value != null && value.isJsonPrimitive() ? ResourceLocation.tryParse(value.getAsString()) : null;
    }

    private static boolean callsVerb(JsonElement element, String verb) {
        if (element instanceof JsonArray list) {
            for (var child : list) if (callsVerb(child, verb)) return true;
            return false;
        }
        if (!(element instanceof JsonObject json)) return false;
        if (json.get("type") instanceof com.google.gson.JsonPrimitive type && type.isString()
                && verb.equals(JsonHelpers.canonicalVerb(type.getAsString()))) return true;
        for (var entry : json.entrySet()) if (callsVerb(entry.getValue(), verb)) return true;
        return false;
    }

    private static TargetAction action(JsonElement element, String id) {
        if (element == null) return (mob, granter) -> {};
        if (element instanceof JsonArray list) {
            var actions = new ArrayList<TargetAction>();
            for (var child : list) actions.add(action(child, id));
            return (mob, granter) -> {
                for (var action : actions) action.execute(mob, granter);
            };
        }
        if (!(element instanceof JsonObject json)) throw new Unsupported("malformed action");
        // A mob cannot swing, and the granter must not swing at it instead.
        if (callsVerb(json, "neoorigins:attack_target")) throw new Unsupported("neoorigins:attack_target");
        String type = JsonHelpers.canonicalVerb(OriginsFormatDetector.getType(json));
        return switch (type) {
            case "neoorigins:and", "neoorigins:all_of" -> action(JsonHelpers.asArray(json, "actions"), id);
            case "neoorigins:if_else" -> {
                var branch = JsonHelpers.branchCondition(json);
                if (branch == null) throw new Unsupported("if_else without a condition");
                var when = condition(branch, id);
                var yes = action(json.get("if_action"), id);
                var no = action(json.get("else_action"), id);
                yield (mob, granter) -> (when.test(mob, granter) ? yes : no).execute(mob, granter);
            }
            case "neoorigins:delay" -> {
                int ticks = Math.max(1, integer(json, "ticks", 1));
                var action = action(json.get("action"), id);
                yield (mob, granter) -> {
                    var server = mob.level().getServer();
                    if (server != null) DELAYED.add(new Delayed(server.getTickCount() + ticks, mob, action));
                };
            }
            case "neoorigins:change_resource" -> {
                var key = resource(json);
                int change = json.get("change").getAsInt();
                boolean set = json.has("operation") && "set".equals(json.get("operation").getAsString());
                yield (mob, granter) -> change(mob, granter, key, change, set);
            }
            case "neoorigins:revoke_power" -> {
                var power = powerId(json);
                if (power == null) throw new Unsupported("revoke_power without a power");
                yield (mob, granter) -> revoke(mob, granter, power);
            }
            case "neoorigins:riding_action" -> {
                if (json.has("bientity_action") || json.has("bientity_condition") || json.has("recursive")
                        || !(json.get("action") instanceof JsonObject inner)) throw new Unsupported(type);
                action(inner, id); // the vehicle runs the same verbs, or none
                yield (mob, granter) -> {
                    if (mob.getVehicle() != null) TargetActionParser.onEntity(mob.getVehicle(), granter, inner);
                };
            }
            case "neoorigins:passenger_action" -> passengerAction(json, id);
            default -> {
                var action = TargetActionParser.parse(json, id);
                if (action == null) throw new Unsupported(type);
                yield action;
            }
        };
    }

    /** Runs on each player riding the mob, whether written as an {@code action} or as the target of a pair. */
    private static TargetAction passengerAction(JsonObject json, String id) {
        if (json.has("bientity_condition") || json.has("recursive") || json.has("action") == json.has("bientity_action")) {
            throw new Unsupported("passenger_action");
        }
        var holder = json;
        if (json.has("bientity_action")) {
            if (!(json.get("bientity_action") instanceof JsonObject pair) || !"neoorigins:target_action"
                    .equals(JsonHelpers.canonicalVerb(OriginsFormatDetector.getType(pair)))) {
                throw new Unsupported("passenger_action");
            }
            holder = pair;
        }
        var onPlayer = ActionParser.parseField(holder, "action", id);
        return (mob, granter) -> {
            for (var passenger : List.copyOf(mob.getPassengers())) {
                if (!(passenger instanceof ServerPlayer player)) continue;
                Object previous = ActionContextHolder.set(new EventPowerIndex.EntityInteractContext(mob));
                try { onPlayer.execute(player); }
                finally { ActionContextHolder.restore(previous); }
            }
        };
    }

    private static ResourceLocation resource(JsonObject json) {
        var key = json.has("resource") ? ResourceLocation.tryParse(json.get("resource").getAsString()) : null;
        if (key == null || !json.has("resource")) throw new Unsupported("resource without an id");
        return key;
    }

    private static TargetCondition condition(JsonElement element, String id) {
        if (element == null) return ALWAYS;
        if (!(element instanceof JsonObject json)) throw new Unsupported("malformed condition");
        String type = JsonHelpers.canonicalVerb(OriginsFormatDetector.getType(json));
        TargetCondition test = switch (type) {
            case "neoorigins:and", "neoorigins:all_of" -> combine(json, id, true);
            case "neoorigins:or", "neoorigins:any_of" -> combine(json, id, false);
            case "neoorigins:not" -> {
                var inner = condition(json.get("condition"), id);
                yield (mob, granter) -> !inner.test(mob, granter);
            }
            case "neoorigins:resource", "neoorigins:power" -> state(json);
            case "neoorigins:passenger" -> passengers(json, id);
            default -> {
                var parsed = TargetConditionParser.parse(json, id);
                if (parsed == null) throw new Unsupported(type);
                yield parsed; // already honours inverted
            }
        };
        boolean own = switch (type) {
            case "neoorigins:and", "neoorigins:all_of", "neoorigins:or", "neoorigins:any_of", "neoorigins:not",
                 "neoorigins:resource", "neoorigins:power", "neoorigins:passenger" -> true;
            default -> false;
        };
        return own && json.has("inverted") && json.get("inverted").getAsBoolean()
            ? (mob, granter) -> !test.test(mob, granter) : test;
    }

    private static TargetCondition combine(JsonObject json, String id, boolean all) {
        var tests = new ArrayList<TargetCondition>();
        for (var child : JsonHelpers.asArray(json, "conditions")) tests.add(condition(child, id));
        return (mob, granter) -> {
            for (var test : tests) if (test.test(mob, granter) != all) return !all;
            return all;
        };
    }

    private static TargetCondition passengers(JsonObject json, String id) {
        var comparison = ComparisonType.fromString(json.has("comparison") ? json.get("comparison").getAsString() : ">=");
        int threshold = integer(json, "compare_to", 1);
        var pair = json.get("bientity_condition") instanceof JsonObject filter
            ? TargetConditionParser.parseBiEntity(filter, id) : null;
        if (json.has("bientity_condition") && pair == null) throw new Unsupported("passenger filter");
        return (mob, granter) -> comparison.test(mob.getPassengers().stream().filter(passenger -> pair == null
            || passenger instanceof ServerPlayer player && pair.test(player, mob)).count(), threshold);
    }

    private static TargetCondition state(JsonObject json) {
        var test = stateTest(json);
        if (test == null) throw new Unsupported("state condition");
        return test;
    }

    /** A {@code power} or {@code resource} check on a mob, ignoring {@code inverted}. Null for anything else. */
    private static TargetCondition stateTest(JsonObject json) {
        return switch (JsonHelpers.canonicalVerb(OriginsFormatDetector.getType(json))) {
            case "neoorigins:power" -> {
                var id = powerId(json);
                yield id == null ? null : (mob, granter) -> has(mob, id);
            }
            case "neoorigins:resource" -> {
                var key = json.has("resource") ? ResourceLocation.tryParse(json.get("resource").getAsString()) : null;
                if (key == null || !json.has("compare_to")) yield null;
                var comparison = ComparisonType.fromString(json.has("comparison") ? json.get("comparison").getAsString() : ">=");
                int threshold = json.get("compare_to").getAsInt();
                yield (mob, granter) -> {
                    var data = held(mob);
                    var value = data == null ? null : data.resources.get(key);
                    return value != null && comparison.test(value, threshold);
                };
            }
            default -> null;
        };
    }

    /** As {@link #stateTest} for a pair condition: a mob that holds no granted power never matches, even inverted. */
    public static TargetCondition heldState(JsonObject json) {
        var test = stateTest(json);
        if (test == null) return (mob, actor) -> false;
        boolean inverted = json.has("inverted") && json.get("inverted").getAsBoolean();
        return (mob, actor) -> held(mob) != null && test.test(mob, actor) != inverted;
    }
}
