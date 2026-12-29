package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.CompatPolicy;
import com.cyberday1.neoorigins.service.PetOwnership;
import com.cyberday1.neoorigins.compat.util.JsonHelpers;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

/**
 * Parses a condition JSON into a {@link TargetCondition} for the subset of
 * condition verbs that are <em>entity-general</em> — they read only the target
 * {@link net.minecraft.world.entity.LivingEntity}'s own state and never a
 * player-only subsystem, so they can be evaluated against an arbitrary mob.
 *
 * <p>Returns {@code null} for any verb that is NOT generalizable. The caller
 * ({@link com.cyberday1.neoorigins.compat.action.ActionParser#parseAreaOfEffect})
 * then keeps the existing player-typed {@link EntityCondition} behaviour for that
 * verb (player targets are gated, mobs bypass it, exactly as before).
 *
 * <p>This is the condition mirror of
 * {@link com.cyberday1.neoorigins.compat.action.TargetActionParser}, and is
 * additive: it does not touch the player-typed {@link ConditionParser} path, so
 * existing behaviour and the SchemaFormCheck audit over that path are unaffected.
 *
 * <p>Generalizable verbs: {@code entity_type} (and its {@code target_type}/
 * {@code type_id} forms, with {@code #tag} support), {@code target_group},
 * {@code living}, {@code tamed}, {@code owner} (the target is the actor's pet),
 * {@code on_fire}, {@code moving}, {@code sprinting}, {@code riding},
 * {@code health}, {@code relative_health},
 * {@code has_effect}/{@code status_effect}, {@code nbt}, {@code in_block_anywhere},
 * {@code equipped_item} (the six vanilla slots; {@code accessory} is player-typed),
 * {@code constant}, {@code always_active}, {@code target_condition} (transparent: the
 * inner condition reads the target), {@code command} (run as the target), and the boolean
 * combinators {@code and}/{@code all_of}, {@code or}/{@code any_of}, {@code not}
 * (generalizable only when every child is). The Apoli {@code inverted:true} flag
 * is honoured.
 */
public final class TargetConditionParser {

    private TargetConditionParser() {}

    // Only a raycast opts into reading the actor's sets against the traced target.
    // Keep the established fallback for older AoE, prevention and aura filters.
    private enum Mode { NORMAL, PAIR, PER_TICK_ACTOR, RAYCAST, PREVENTION }

    /** Collision and visibility can target projectiles as well as living entities. */
    public static java.util.function.BiPredicate<ServerPlayer, Entity> parsePrevention(
            JsonObject json, String contextId) {
        return parseBiEntity(json, contextId, Mode.PREVENTION);
    }

    static java.util.function.BiPredicate<ServerPlayer, Entity> parseRaycastFilter(
            JsonObject json, String contextId) {
        return parseBiEntity(json, contextId, Mode.RAYCAST);
    }

    private static TargetCondition inSet(JsonObject json, Mode mode) {
        if (mode != Mode.RAYCAST || !json.has("set") || !json.get("set").isJsonPrimitive()
                || !json.getAsJsonPrimitive("set").isString()) return null;
        String name = json.get("set").getAsString();
        if (name.isBlank()) return null;
        return (target, actor) -> actor.getData(com.cyberday1.neoorigins.attachment.OriginAttachments.originData())
            .entitySetContains(actor, name, target.getUUID());
    }

    /**
     * @return a {@link TargetCondition} for a generalizable verb, or {@code null}
     *         if the verb is not generalizable to a non-player target.
     */
    public static TargetCondition parse(JsonObject json, String contextId) {
        return parse(json, contextId, Mode.NORMAL);
    }

    // These conditions read attachments on a specific player. A mob has no such state, even
    // for tests such as resource == 0 or an inverted origin check, unless a pack granted it a power.
    private static final java.util.Set<String> PLAYER_STATE = java.util.Set.of(
        "neoorigins:origin", "neoorigins:resource", "neoorigins:resource_level",
        "neoorigins:power", "neoorigins:power_active", "neoorigins:power_type");

    static boolean readsPlayerState(JsonObject json) {
        return PLAYER_STATE.contains(canonicalType(json));
    }

    // Null delegates a player-only condition. Invalid input must instead stay false,
    // even when a target group tries to invert it. An or may drop it instead.
    private static final TargetCondition INVALID = (target, actor) -> false;

    private static TargetCondition parse(JsonObject json, String contextId, Mode mode) {
        if (json == null) return null;
        if (ConditionParser.headerError(json) != null) return INVALID;
        int invalid = CompatPolicy.invalidCount();
        int dropped = CompatPolicy.droppedBranchCount();
        String type = canonicalType(json);

        if (PLAYER_STATE.contains(type)) {
            // Keep standalone AoE's existing player fallback. Explicit pairs and
            // raycasts know which player to query, and must never query the actor.
            if (mode == Mode.NORMAL) return null;
            int before = CompatPolicy.failClosedCount();
            var condition = ConditionParser.parse(json, contextId);
            if (CompatPolicy.failClosedCount() != before) return null;
            var onMob = com.cyberday1.neoorigins.compat.LegacyMobPowers.heldState(json);
            return (target, actor) -> target instanceof ServerPlayer player
                ? condition.test(player) : onMob.test(target, actor);
        }

        TargetCondition base = switch (type) {
            case "neoorigins:constant" -> {
                boolean v = json.has("value") && json.get("value").getAsBoolean();
                yield (t, a) -> v;
            }
            case "neoorigins:always_active"     -> (t, a) -> true;
            // In a target-typed slot t already is the target, so the wrapper is transparent.
            case "neoorigins:target_condition"  -> {
                if (!json.has("condition") || !json.get("condition").isJsonObject()) yield INVALID;
                yield parse(json.getAsJsonObject("condition"), contextId, mode);
            }
            case "neoorigins:in_set"            -> inSet(json, mode);
            case "neoorigins:living"            -> (t, a) -> t.isAlive();
            case "neoorigins:moving"            -> (t, a) -> BuiltinConditions.moving(t);
            case "neoorigins:sprinting"         -> (t, a) -> t.isSprinting();
            case "neoorigins:riding",
                 "neoorigins:passenger"         -> parseRiding(json);
            case "neoorigins:tamed"             -> (t, a) -> PetOwnership.isTamed(t);
            // The target is a pet of the acting player, as the bientity form reads it.
            case "neoorigins:owner"             -> (t, a) -> PetOwnership.isOwnedBy(t, a);
            case "neoorigins:on_fire",
                 "neoorigins:fire"              -> (t, a) -> t.isOnFire();
            case "neoorigins:entity_type",
                 "neoorigins:target_type"       -> parseEntityType(json);
            case "neoorigins:in_tag"            -> parseInEntityTypeTag(json);
            case "neoorigins:entity_group"      -> parseEntityGroup(json);
            case "neoorigins:target_group"      -> parseTargetGroup(json);
            case "neoorigins:health"            -> parseHealth(json, false);
            case "neoorigins:relative_health"   -> parseHealth(json, true);
            case "neoorigins:has_effect",
                 "neoorigins:status_effect"     -> parseHasEffect(json);
            case "neoorigins:nbt"               -> parseNbt(json);
            case "neoorigins:equipped_item"     -> parseEquippedItem(json);
            case "neoorigins:in_block_anywhere" -> {
                var inBlock = ConditionParser.inBlockAnywhere(json, contextId);
                yield (t, a) -> inBlock.test(t);
            }
            // Runs as the target (@s = the target), like the target execute_command.
            case "neoorigins:command"           -> {
                var command = ConditionParser.commandTest(json, contextId);
                yield (t, a) -> command.test(t);
            }
            case "neoorigins:and",
                 "neoorigins:all_of"            -> parseAndOr(json, contextId, true, mode);
            case "neoorigins:or",
                 "neoorigins:any_of"            -> parseAndOr(json, contextId, false, mode);
            case "neoorigins:not"               -> parseNot(json, contextId, mode);
            // Not generalizable — caller keeps player-typed / bypass behaviour.
            default -> null;
        };
        if (base == null || base == INVALID) return base;
        if (invalid != CompatPolicy.invalidCount()) return INVALID;

        boolean inverted = json.has("inverted") && json.get("inverted").getAsBoolean();
        if (inverted) {
            if (dropped != CompatPolicy.droppedBranchCount()) return INVALID;
            final TargetCondition b = base;
            return (t, a) -> !b.test(t, a);
        }
        return base;
    }

    /**
     * {@code equipped_item} against an arbitrary target. {@link LivingEntity#getItemBySlot}
     * answers for any entity, so what a mob or another player is wearing is readable here;
     * this is what "anyone wearing a carved pumpkin is invisible to you" needs, since the
     * statement is about the entity being hidden and not about the holder.
     *
     * <p>Two cases stay non-generalizable, and return null so the caller keeps its own fail
     * behaviour. The {@code accessory} slot reads Curios/Accessories through a player-typed
     * inspector. And a nested {@code item_condition} this package does not understand parses
     * as always-true, which for a prevention would hide every entity rather than none, so an
     * unsupported item verb refuses here instead.
     */
    private static TargetCondition parseEquippedItem(JsonObject json) {
        String slot = json.has("equipment_slot") ? json.get("equipment_slot").getAsString() : "mainhand";
        if ("accessory".equalsIgnoreCase(slot)) return null;
        EquipmentSlot eqSlot = ConditionParser.mapEquipmentSlot(slot);

        if (!json.has("item_condition") || !json.get("item_condition").isJsonObject()) {
            // Apoli: a slot with no item_condition is a presence check.
            return (t, a) -> !t.getItemBySlot(eqSlot).isEmpty();
        }
        JsonObject itemCond = json.getAsJsonObject("item_condition");
        if (!itemConditionIsSupported(itemCond)) return null;
        ItemCondition predicate = ItemConditionParser.parse(itemCond);
        return (t, a) -> predicate.test(t.getItemBySlot(eqSlot));
    }

    /**
     * True when {@link ItemConditionParser} really implements this condition, rather than
     * falling through to its always-true default. Combinators are walked, since one
     * unknown child is enough to open the whole thing up.
     */
    private static boolean itemConditionIsSupported(JsonObject json) {
        String type = json.has("type") ? json.get("type").getAsString() : "";
        if (type.isEmpty()) {
            // The typeless id/tag shorthand Origins also accepts.
            return json.has("item") || json.has("id") || json.has("tag");
        }
        String canonical = JsonHelpers.canonicalVerb(type);
        if (!ItemConditionParser.KNOWN_TYPES.contains(canonical)) return false;
        switch (canonical) {
            case "neoorigins:and", "neoorigins:all_of", "neoorigins:or", "neoorigins:any_of" -> {
                for (var el : JsonHelpers.asArray(json, "conditions")) {
                    if (!el.isJsonObject() || !itemConditionIsSupported(el.getAsJsonObject())) return false;
                }
                return true;
            }
            case "neoorigins:not" -> {
                return json.has("condition") && json.get("condition").isJsonObject()
                    && itemConditionIsSupported(json.getAsJsonObject("condition"));
            }
            default -> {
                return true;
            }
        }
    }

    /**
     * Canonicalise the {@code type} field to the {@code neoorigins:} namespace, any
     * namespace as ConditionParser does. An addon condition's own id is left alone,
     * so it stays player-only (null) here.
     */
    static String canonicalType(JsonObject json) {
        String type = json.has("type") ? json.get("type").getAsString() : "";
        if (type.indexOf(':') >= 0 && !type.startsWith("neoorigins:")) {
            Identifier exactId = Identifier.tryParse(type);
            if (exactId != null && com.cyberday1.neoorigins.compat.registry.CompatRegistries.addonCondition(exactId) != null) {
                return type;
            }
        }
        return JsonHelpers.canonicalVerb(type);
    }

    /**
     * Parses a {@code bientity_condition} whose TARGET is an arbitrary
     * {@link Entity} (not necessarily a player) into a
     * {@code (actor, target) -> boolean} predicate.
     *
     * <p>The counterpart of {@link #parse}: {@code target_condition} leaves are
     * routed through the entity-general engine above (so they can be evaluated
     * against a wolf, a villager, a horse …) while {@code actor_condition}
     * leaves keep the player-typed {@link ConditionParser} — the actor of an
     * interaction is always the holder, a {@link ServerPlayer}.
     *
     * <p><b>Fail direction: closed.</b> Returns {@code null} whenever any leaf
     * is unsupported or not generalizable to a non-player target, so a caller
     * that is compiling a <em>prevention</em> can refuse to compile rather than
     * silently degrade to "applies to everything". This is deliberately the
     * opposite of {@code OriginsCompatPowerLoader.parseBiEntityConditionNarrow},
     * whose fail-open behaviour is correct for wrapping an <em>action</em>.
     *
     * <p>A non-living target can only satisfy a {@code target_condition} when
     * the underlying verb needs nothing beyond {@link Entity}; the entity-general
     * engine is {@link LivingEntity}-typed, so boats/minecarts/item frames
     * evaluate as false (= the narrowed power does not apply to them).
     *
     * <p>Pair-level verbs handled directly here: {@code constant},
     * {@code can_see}, {@code distance}, {@code owner}, and the combinators {@code and}/{@code all_of},
     * {@code or}/{@code any_of}, {@code not}.
     *
     * @return the compiled predicate, or {@code null} if it cannot be compiled.
     */
    public static java.util.function.BiPredicate<ServerPlayer, Entity> parseBiEntity(
            JsonObject json, String contextId) {
        return parseBiEntity(json, contextId, Mode.PAIR);
    }

    /**
     * As {@link #parseBiEntity(JsonObject, String)}, but each {@code actor_condition}
     * is evaluated once per actor per game tick. For callers that test one holder
     * against many candidates in the same tick (entity_glow's scan), where an actor
     * {@code nbt} leaf would otherwise serialize the player once per candidate.
     */
    public static java.util.function.BiPredicate<ServerPlayer, Entity> parseBiEntityPerTickActor(
            JsonObject json, String contextId) {
        return parseBiEntity(json, contextId, Mode.PER_TICK_ACTOR);
    }

    static java.util.function.BiPredicate<ServerPlayer, Entity> relativeRotation(JsonObject json) {
        if ((json.has("actor_rotation") && !"head".equals(json.get("actor_rotation").getAsString()))
                || (json.has("target_rotation") && !"head".equals(json.get("target_rotation").getAsString()))) return null;
        var comparison = ComparisonType.fromString(json.has("comparison") ? json.get("comparison").getAsString() : ">=");
        double threshold = json.has("compare_to") ? json.get("compare_to").getAsDouble() : 0.0;
        return (actor, target) -> comparison.test(actor.getLookAngle().dot(target.getLookAngle()), threshold);
    }

    private static java.util.function.BiPredicate<ServerPlayer, Entity> parseBiEntity(
            JsonObject json, String contextId, Mode mode) {
        if (json == null) return null;
        String type = canonicalType(json);

        java.util.function.BiPredicate<ServerPlayer, Entity> base = switch (type) {
            case "neoorigins:constant" -> {
                boolean v = json.has("value") && json.get("value").getAsBoolean();
                yield (actor, target) -> v;
            }
            case "neoorigins:target_condition" -> {
                if (!json.has("condition") || !json.get("condition").isJsonObject()) yield null;
                JsonObject condition = json.getAsJsonObject("condition");
                if (mode == Mode.PREVENTION) {
                    var predicate = entityPredicate(condition);
                    if (predicate != null) yield (actor, target) -> predicate.test(target);
                }
                TargetCondition tc = parse(condition, contextId, mode);
                yield tc == null ? null : asTargetPredicate(tc);
            }
            case "neoorigins:in_set" -> {
                TargetCondition tc = inSet(json, mode);
                yield tc == null ? null : asTargetPredicate(tc);
            }
            case "neoorigins:actor_condition" -> {
                if (!json.has("condition") || !json.get("condition").isJsonObject()) yield null;
                CompatPolicy.resetFailClosedCount();
                EntityCondition ac = ConditionParser.parse(json.getAsJsonObject("condition"), contextId);
                // An unsupported actor verb fail-closes to FALSE_CONDITION, which
                // for a prevention would mean "never prevents" — quiet but wrong.
                // Surface it as unparseable so the caller can refuse to compile.
                if (CompatPolicy.failClosedCount() > 0) yield null;
                yield mode == Mode.PER_TICK_ACTOR || mode == Mode.PREVENTION
                    ? actorOncePerTick(ac) : (actor, target) -> ac.test(actor);
            }
            // can_see: unobstructed line of sight from the actor to the target.
            // Apoli's own bientity verb, and the only filter Origins++ Ignisian
            // puts on its quake and wrath AoEs — without it the filter was
            // dropped and the shockwave went through walls.
            case "neoorigins:can_see" -> (actor, target) -> actor.hasLineOfSight(target);
            case "neoorigins:riding" -> (actor, target) -> actor.getVehicle() == target;
            case "neoorigins:riding_recursive" -> TargetConditionParser::rides;
            // Invert swaps the participants. A mob can be the rider, so keep the
            // relationship entity-typed instead of casting it to ServerPlayer.
            case "neoorigins:invert" -> {
                JsonObject inner = JsonHelpers.getOrNull(json, "condition");
                if (inner == null) yield null;
                boolean negate = inner.has("inverted") && inner.get("inverted").getAsBoolean();
                yield switch (canonicalType(inner)) {
                    case "neoorigins:riding" -> (actor, target) -> (target.getVehicle() == actor) != negate;
                    case "neoorigins:riding_recursive" -> (actor, target) -> rides(target, actor) != negate;
                    default -> null;
                };
            }
            case "neoorigins:relative_rotation" -> relativeRotation(json);
            // owner: Apoli's "the actor owns the target", for any pet PetOwnership knows.
            case "neoorigins:owner" -> (actor, target) -> PetOwnership.isOwnedBy(target, actor);
            // distance: Apoli compares the squared feet-to-feet distance with
            // compare_to squared. Defaults follow the context verb (<=, 0).
            case "neoorigins:distance" -> {
                ComparisonType cmp = ComparisonType.fromString(
                    json.has("comparison") ? json.get("comparison").getAsString() : "<=");
                double to = json.has("compare_to") ? json.get("compare_to").getAsDouble() : 0.0;
                double toSq = to * to;
                yield (actor, target) -> cmp.test(actor.position().distanceToSqr(target.position()), toSq);
            }
            case "neoorigins:and", "neoorigins:all_of" -> parseBiEntityAndOr(json, contextId, true, mode);
            case "neoorigins:or",  "neoorigins:any_of" -> parseBiEntityAndOr(json, contextId, false, mode);
            case "neoorigins:not" -> {
                if (!json.has("condition") || !json.get("condition").isJsonObject()) yield null;
                var inner = parseBiEntity(json.getAsJsonObject("condition"), contextId, mode);
                yield inner == null ? null : inner.negate();
            }
            default -> null;
        };
        if (base == null) return null;

        boolean inverted = json.has("inverted") && json.get("inverted").getAsBoolean();
        return inverted ? base.negate() : base;
    }

    /** Adapts an entity-general {@link TargetCondition} to the bientity shape. */
    public static java.util.function.BiPredicate<ServerPlayer, Entity> asTargetPredicate(TargetCondition tc) {
        return (actor, target) -> target instanceof LivingEntity le && tc.test(le, actor);
    }

    private static boolean rides(Entity rider, Entity vehicle) {
        for (var mount = rider.getVehicle(); mount != null; mount = mount.getVehicle()) {
            if (mount == vehicle) return true;
        }
        return false;
    }

    // In an entity slot the target is the rider. The inner pair's target is
    // the vehicle itself, which may be non-living (e.g. a boat).
    private static TargetCondition parseRiding(JsonObject json) {
        if (!json.has("bientity_condition")) return (target, actor) -> target.isPassenger();
        JsonObject pair = JsonHelpers.getOrNull(json, "bientity_condition");
        if (pair == null || !"neoorigins:target_condition".equals(canonicalType(pair))) return null;
        JsonObject inner = JsonHelpers.getOrNull(pair, "condition");
        if (inner == null) return null;
        var predicate = entityPredicate(inner);
        if (predicate == null) return null;
        boolean negate = pair.has("inverted") && pair.get("inverted").getAsBoolean();
        return (target, actor) -> {
            Entity mount = target.getVehicle();
            return mount != null && predicate.test(mount) != negate;
        };
    }

    private static java.util.function.Predicate<Entity> entityPredicate(JsonObject condition) {
        String type = canonicalType(condition);
        java.util.function.Predicate<Entity> test;
        if (type.equals("neoorigins:entity_type") && condition.has("entity_type")) {
            test = EntityTypeMatcher.forEntity(condition.get("entity_type").getAsString());
        } else if (type.equals("neoorigins:nbt") && condition.has("nbt")) {
            try {
                var expected = net.minecraft.nbt.TagParser.parseCompoundFully(condition.get("nbt").getAsString());
                test = target -> {
                    var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(
                        net.minecraft.util.ProblemReporter.DISCARDING, target.level().registryAccess());
                    target.saveWithoutId(out);
                    return net.minecraft.nbt.NbtUtils.compareNbt(expected, out.buildResult(), true);
                };
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException invalid) {
                throw new IllegalArgumentException("Invalid target NBT", invalid);
            }
        } else return null;
        boolean inverted = condition.has("inverted") && condition.get("inverted").getAsBoolean();
        return inverted ? test.negate() : test;
    }

    /** One verdict per actor per game tick; keyed by UUID so no player is retained. */
    private static java.util.function.BiPredicate<ServerPlayer, Entity> actorOncePerTick(EntityCondition ac) {
        var memo = new Object() { java.util.UUID actor; long tick = Long.MIN_VALUE; boolean value; };
        return (actor, target) -> {
            long now = actor.level().getGameTime();
            if (now != memo.tick || !actor.getUUID().equals(memo.actor)) {
                memo.value = ac.test(actor);
                memo.actor = actor.getUUID();
                memo.tick = now;
            }
            return memo.value;
        };
    }

    /**
     * True when the filter can only pass the actor's own pets: an {@code owner} leaf, an
     * {@code and}/{@code all_of} with such a member, or {@code target_condition} around one.
     * Inverted nodes, {@code or}/{@code any_of} and {@code not} never qualify. Reads either
     * slot, bientity or entity-general, since {@code owner} means the same in both.
     */
    public static boolean selectsOnlyActorsPets(JsonObject json) {
        if (json == null) return false;
        if (json.has("inverted") && json.get("inverted").getAsBoolean()) return false;
        switch (canonicalType(json)) {
            case "neoorigins:owner" -> { return true; }
            case "neoorigins:target_condition" -> {
                return json.has("condition") && json.get("condition").isJsonObject()
                    && selectsOnlyActorsPets(json.getAsJsonObject("condition"));
            }
            case "neoorigins:and", "neoorigins:all_of" -> {
                for (var el : JsonHelpers.asArray(json, "conditions")) {
                    if (el.isJsonObject() && selectsOnlyActorsPets(el.getAsJsonObject())) return true;
                }
                return false;
            }
            default -> { return false; }
        }
    }

    /** and/all_of or or/any_of over bientity children; null unless EVERY child compiles. */
    private static java.util.function.BiPredicate<ServerPlayer, Entity> parseBiEntityAndOr(
            JsonObject json, String contextId, boolean matchAll, Mode mode) {
        JsonArray arr = JsonHelpers.asArray(json, "conditions");
        java.util.List<java.util.function.BiPredicate<ServerPlayer, Entity>> children =
            new java.util.ArrayList<>(arr.size());
        for (var el : arr) {
            if (!el.isJsonObject()) return null;
            var child = parseBiEntity(el.getAsJsonObject(), contextId, mode);
            if (child == null) return null;
            children.add(child);
        }
        if (children.isEmpty()) {
            final boolean v = matchAll;
            return (actor, target) -> v;
        }
        final var fChildren = children;
        if (matchAll) {
            return (actor, target) -> {
                for (var c : fChildren) if (!c.test(actor, target)) return false;
                return true;
            };
        }
        return (actor, target) -> {
            for (var c : fChildren) if (c.test(actor, target)) return true;
            return false;
        };
    }

    /**
     * nbt: the target's serialized NBT must <em>contain</em> the expected
     * subtree. Entity-general because it reads nothing but the entity's own
     * save data — Origins++ Calamitous Rogue gates a villager trade on the
     * villager's {@code Tags}, and without this leaf the whole bientity
     * condition failed closed and the trade block never applied.
     *
     * <p>A genuine partial match via
     * {@link net.minecraft.nbt.NbtUtils#compareNbt} with
     * {@code compareListTag=true}, so a single expected {@code Tags:["x"]}
     * entry is satisfied when the entity's full list includes it. Unparseable
     * SNBT fails closed (never matches); an empty expectation matches
     * everything, mirroring Apoli.
     *
     * <p>26.x note: entity serialization flows through {@code ValueOutput}
     * rather than raw {@code CompoundTag}; we bridge via {@code TagValueOutput},
     * and {@code TagParser.parseTag} is gone — use {@code parseCompoundFully}.
     */
    private static TargetCondition parseNbt(JsonObject json) {
        String snbt = json.has("nbt") ? json.get("nbt").getAsString() : null;
        if (snbt == null || snbt.isBlank()) return (t, a) -> true;
        final net.minecraft.nbt.CompoundTag expected;
        try {
            expected = net.minecraft.nbt.TagParser.parseCompoundFully(snbt);
        } catch (Exception e) {
            NeoOrigins.LOGGER.warn("[CompatB] nbt (target): could not parse SNBT '{}' ({}); condition will never match",
                snbt, e.getMessage());
            return (t, a) -> false;
        }
        if (expected.isEmpty()) return (t, a) -> true;
        return (t, a) -> {
            var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(
                net.minecraft.util.ProblemReporter.DISCARDING, t.level().registryAccess());
            t.saveWithoutId(out);
            return net.minecraft.nbt.NbtUtils.compareNbt(expected, out.buildResult(), true);
        };
    }

    /** entity_type / target_type: match the target's type id, or a {@code #tag}. */
    private static TargetCondition parseEntityType(JsonObject json) {
        String et = json.has("entity_type") ? json.get("entity_type").getAsString()
                  : json.has("type_id") ? json.get("type_id").getAsString() : null;
        if (et == null || et.isBlank()) return (t, a) -> true; // absent → always true (Apoli)
        var matcher = EntityTypeMatcher.forEntity(et);
        return (t, a) -> matcher.test(t);
    }

    /**
     * in_tag: entity-type tag membership. On the TARGET side Apoli's
     * {@code in_tag} names an entity-type tag ({@code origins-plus-plus:pets} =
     * cats/wolves/horses/villagers …), i.e. exactly the check
     * {@link #parseEntityType} already performs for a {@code "#tag"} value. It
     * is the dominant narrowing verb for prevent_entity_use in the pack corpus,
     * so without it those powers could not be compiled at all.
     */
    private static TargetCondition parseInEntityTypeTag(JsonObject json) {
        String raw = json.has("tag") ? json.get("tag").getAsString() : null;
        if (raw == null || raw.isBlank()) return (t, a) -> true; // absent → always true (Apoli)
        String id = raw.startsWith("#") ? raw.substring(1) : raw;
        TagKey<EntityType<?>> tag = TagKey.create(Registries.ENTITY_TYPE, Identifier.parse(id));
        return (t, a) -> (t.getType().getTags().anyMatch(tk -> tk.equals(tag)) || EntityTypeMatcher.added(t, tag));
    }

    /** Pre-1.21 mob groups now use entity type tags, with a separate player power. */
    static TargetCondition parseEntityGroup(JsonObject json) {
        String group = json.has("group") ? json.get("group").getAsString() : "";
        if (group.isBlank()) return (target, actor) -> false;
        var member = EntityTypeMatcher.forEntity("#" + ("water".equals(group) ? "aquatic" : group));
        return (target, actor) -> member.test(target) || target instanceof ServerPlayer player
            && com.cyberday1.neoorigins.service.ActiveOriginService.has(player,
                com.cyberday1.neoorigins.power.builtin.EntityGroupPower.class, config -> config.is(group));
    }

    /** target_group: vanilla mob-category tag (e.g. {@code monsters}). */
    private static TargetCondition parseTargetGroup(JsonObject json) {
        String group = json.has("group") ? json.get("group").getAsString() : null;
        if (group == null || group.isBlank()) return (t, a) -> false;
        TagKey<EntityType<?>> tag = TagKey.create(
            Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath("minecraft", group));
        return (t, a) -> (t.getType().getTags().anyMatch(tk -> tk.equals(tag)) || EntityTypeMatcher.added(t, tag));
    }

    /** health / relative_health: comparison against (relative) current health. */
    private static TargetCondition parseHealth(JsonObject json, boolean relative) {
        String comp = json.has("comparison") ? json.get("comparison").getAsString() : ">=";
        double threshold = json.has("compare_to") ? json.get("compare_to").getAsDouble() : 0.0;
        ComparisonType comparison = ComparisonType.fromString(comp);
        return (t, a) -> {
            double value = relative ? t.getHealth() / t.getMaxHealth() : t.getHealth();
            return comparison.test(value, threshold);
        };
    }

    /** has_effect / status_effect: target currently has the named mob effect. */
    private static TargetCondition parseHasEffect(JsonObject json) {
        var effect = ConditionParser.statusEffect(json);
        return effect == null ? INVALID : (target, actor) -> effect.test(target);
    }

    /** and/all_of (matchAll=true) or or/any_of: generalizable only when EVERY child is. */
    private static TargetCondition parseAndOr(JsonObject json, String contextId, boolean matchAll, Mode mode) {
        var value = json.get("conditions");
        if (matchAll ? !ConditionParser.conditionList(value)
                : value == null || !(value.isJsonObject() || value.isJsonArray())) return INVALID;
        JsonArray arr = JsonHelpers.asArray(json, "conditions");
        java.util.List<TargetCondition> children = new java.util.ArrayList<>(arr.size());
        int invalid = CompatPolicy.invalidCount();
        for (var el : arr) {
            TargetCondition child = el.isJsonObject() ? parse(el.getAsJsonObject(), contextId, mode) : INVALID;
            if (child == null || (matchAll && child == INVALID)) return child;
            if (child != INVALID) children.add(child);
        }
        // As in ConditionParser.parseOr: valid branches still count, but not under a negation.
        if (children.size() < arr.size()) {
            if (children.isEmpty()) return INVALID;
            CompatPolicy.dropInvalidBranches(invalid);
        }
        if (children.isEmpty()) {
            final boolean v = matchAll;
            return (t, a) -> v;
        }
        final java.util.List<TargetCondition> fChildren = children;
        if (matchAll) {
            return (t, a) -> { for (TargetCondition c : fChildren) if (!c.test(t, a)) return false; return true; };
        }
        return (t, a) -> { for (TargetCondition c : fChildren) if (c.test(t, a)) return true; return false; };
    }

    /** not: negate the single nested {@code condition}; null unless it is generalizable. */
    private static TargetCondition parseNot(JsonObject json, String contextId, Mode mode) {
        if (!json.has("condition") || !json.get("condition").isJsonObject()) return INVALID;
        int dropped = CompatPolicy.droppedBranchCount();
        TargetCondition inner = parse(json.getAsJsonObject("condition"), contextId, mode);
        if (inner == null || inner == INVALID) return inner;
        if (dropped != CompatPolicy.droppedBranchCount()) return INVALID;
        final TargetCondition fInner = inner;
        return (t, a) -> !fInner.test(t, a);
    }
}
