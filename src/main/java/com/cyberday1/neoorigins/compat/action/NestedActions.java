package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.condition.ConditionParser;
import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.cyberday1.neoorigins.compat.registry.FieldSpec;
import com.cyberday1.neoorigins.power.schemaform.FormFieldSpec;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

import static com.cyberday1.neoorigins.compat.action.BuiltinActions.define;

/** Sequences, branching, delays and actions routed to other entities. */
final class NestedActions {
    private NestedActions() {}

    static void register() {
        // and — run every action in `actions` in order. Lift-and-shift of parseAnd.
        // The inner actions are parsed once at load via ActionParser.parse with the
        // same dispatch contextId. `all_of` is the Apoli 2.9+ rename of the `and`
        // meta action (there is no any_of action) — alias, same factory.
        // `actions` is read leniently: Origins++ authors a single-child `and` as a
        // bare object, which used to throw and no-op the whole enclosing action.
        define("and", List.of("all_of"),
            (json, ctx) -> {
                EntityAction sequence = ActionParser.parseField(json, "actions", ctx);
                // An explicit empty group must not trigger a fallback to a legacy field alias.
                return sequence == EntityAction.noop() ? player -> {} : sequence;
            },
            List.of(new FieldSpec("actions", FormFieldSpec.Kind.ARRAY, false)
                .itemsRef("#")
                .doc("List of entity actions to run in order.")));

        // if_else — run `if_action` when `condition` passes, else `else_action`.
        // Lift-and-shift of parseIfElse. A missing/invalid condition is fail-closed
        // (CompatPolicy.FALSE_CONDITION); missing branches default to no-op.
        define("if_else",
            (json, ctx) -> {
                EntityCondition cond = ConditionParser.parseBranch(json, ctx);
                // Branches may each be a single object or an array (run sequentially).
                EntityAction ifAction = ActionParser.parseField(json, "if_action", ctx);
                EntityAction elseAction = ActionParser.parseField(json, "else_action", ctx);
                return player -> {
                    if (cond.test(player)) ifAction.execute(player);
                    else elseAction.execute(player);
                };
            },
            List.of(
                new FieldSpec("condition", FormFieldSpec.Kind.REF, false)
                    .ref("condition.schema.json")
                    .doc("Entity condition deciding which branch runs (fail-closed when absent)."),
                new FieldSpec("if_action", FormFieldSpec.Kind.REF, false)
                    .ref("#")
                    .doc("Action run when the condition passes."),
                new FieldSpec("else_action", FormFieldSpec.Kind.REF, false)
                    .ref("#")
                    .doc("Action run when the condition fails.")));

        // if_else_list — run the action of the first branch whose condition passes.
        // Lift-and-shift of parseIfElseList. Each branch's missing/invalid condition
        // is fail-closed; missing actions default to no-op.
        define("if_else_list",
            (json, ctx) -> {
                com.google.gson.JsonArray arr =
                    com.cyberday1.neoorigins.compat.util.JsonHelpers.asArray(json, "actions");
                record Branch(EntityCondition cond, EntityAction action) {}
                List<Branch> branches = new java.util.ArrayList<>();
                for (com.google.gson.JsonElement el : arr) {
                    if (!el.isJsonObject()) continue;
                    com.google.gson.JsonObject obj = el.getAsJsonObject();
                    EntityCondition cond = ConditionParser.parseBranch(obj, ctx);
                    EntityAction act = ActionParser.parseField(obj, "action", ctx);
                    branches.add(new Branch(cond, act));
                }
                return player -> {
                    for (var branch : branches) {
                        if (branch.cond().test(player)) {
                            branch.action().execute(player);
                            return;
                        }
                    }
                };
            },
            List.of(new FieldSpec("actions", FormFieldSpec.Kind.ARRAY, false)
                .doc("List of {condition, action} branches; the first passing branch runs. "
                    + "These are wrapper records, not actions, despite the property name.")));

        // chance — run `action` with probability `chance`. Lift-and-shift of
        // parseChance. `chance` optional (parser default 0.5); missing action no-ops.
        define("chance",
            (json, ctx) -> {
                float chance = json.has("chance") ? json.get("chance").getAsFloat() : 0.5f;
                EntityAction action = ActionParser.parseField(json, "action", ctx);
                return player -> {
                    if (player.getRandom().nextFloat() < chance) action.execute(player);
                };
            },
            List.of(
                new FieldSpec("chance", FormFieldSpec.Kind.NUMBER, false).def(0.5).range(0.0, 1.0)
                    .doc("Probability in [0,1] that the action runs (default 0.5)."),
                new FieldSpec("action", FormFieldSpec.Kind.REF, false)
                    .ref("#")
                    .doc("Action run when the chance roll succeeds.")));

        // delay — schedule `action` to run `ticks` server-ticks later via the compat
        // tick scheduler. Lift-and-shift of parseDelay. `ticks` optional (parser
        // default 1); only schedules when a server is present. The dispatch context
        // active at scheduling goes with the action (#158).
        define("delay",
            (json, ctx) -> {
                int ticks = json.has("ticks") ? json.get("ticks").getAsInt() : 1;
                EntityAction action = ActionParser.parseField(json, "action", ctx);
                return player -> {
                    if (player.level().getServer() != null) {
                        long target = player.level().getServer().getTickCount() + ticks;
                        Object captured = DelayedContext.capture();
                        // The holder whose rights count goes with the action, as the context does.
                        net.minecraft.server.level.ServerPlayer holder = com.cyberday1.neoorigins.service.BlockPlacementGuard.holderOf(player);
                        com.cyberday1.neoorigins.compat.CompatTickScheduler.schedule(target, player,
                            p -> DelayedContext.run(captured, () -> {
                                if (holder == player) { action.execute(p); return; }
                                com.cyberday1.neoorigins.service.BlockPlacementGuard.onBehalfOf(com.cyberday1.neoorigins.service.BlockPlacementGuard.live(holder), () -> action.execute(p));
                            }));
                    }
                };
            },
            List.of(
                new FieldSpec("ticks", FormFieldSpec.Kind.INTEGER, false).def(1).range(0.0, null)
                    .doc("Server ticks to wait before running the action (default 1)."),
                new FieldSpec("action", FormFieldSpec.Kind.REF, false)
                    .ref("#")
                    .doc("Action run after the delay elapses, with the event context (target, damage source) it was scheduled in.")));

        // choice — randomly run one action from `actions`, weighted by each entry's
        // `weight`. Lift-and-shift of parseChoice. Missing/empty list no-ops; each
        // entry's `weight` optional (default 1).
        //
        // Each `actions` entry is a WRAPPER RECORD, not an action of its own. Apoli
        // keys the wrapped action `element`, which is what every pack in the corpus
        // writes; the original lift read `action` only, so every branch resolved to
        // a no-op and the verb did nothing while still loading cleanly. Both keys
        // are accepted now, `element` first, and an entry with neither warns rather
        // than silently contributing an inert branch.
        define("choice",
            (json, ctx) -> {
                if (!json.has("actions") || !json.get("actions").isJsonArray()) return EntityAction.noop();
                com.google.gson.JsonArray arr = json.getAsJsonArray("actions");
                List<EntityAction> actions = new java.util.ArrayList<>();
                List<Integer> weights = new java.util.ArrayList<>();
                int totalWeight = 0;
                for (com.google.gson.JsonElement el : arr) {
                    if (!el.isJsonObject()) continue;
                    com.google.gson.JsonObject entry = el.getAsJsonObject();
                    String actionKey = entry.has("element") ? "element" : "action";
                    if (!entry.has(actionKey)) {
                        NeoOrigins.LOGGER.warn(
                            "[CompatB] choice: an entry in '{}' has neither 'element' nor 'action' "
                            + "— that branch will no-op", ctx);
                    }
                    EntityAction action = ActionParser.parseField(entry, actionKey, ctx);
                    int weight = entry.has("weight") ? entry.get("weight").getAsInt() : 1;
                    actions.add(action);
                    weights.add(weight);
                    totalWeight += weight;
                }
                if (actions.isEmpty()) return EntityAction.noop();
                final int fTotal = totalWeight;
                final List<EntityAction> fActions = List.copyOf(actions);
                final List<Integer> fWeights = List.copyOf(weights);
                return player -> {
                    int roll = player.getRandom().nextInt(fTotal);
                    int cumulative = 0;
                    for (int i = 0; i < fActions.size(); i++) {
                        cumulative += fWeights.get(i);
                        if (roll < cumulative) { fActions.get(i).execute(player); return; }
                    }
                    fActions.getLast().execute(player);
                };
            },
            List.of(new FieldSpec("actions", FormFieldSpec.Kind.ARRAY, false)
                .doc("List of {element, weight} wrapper entries — `element` holds the action "
                    + "(`action` is accepted as a synonym), `weight` its relative chance "
                    + "(default 1). One entry is picked weighted-randomly. These are wrapper "
                    + "records, not actions, despite the property name.")));

        // target_action — dual-actor retarget. Resolves the "entity on the other side
        // of the interaction" from the active dispatch context via
        // ActionParser.extractBientityTarget (ProjectileHitContext / HitTakenContext /
        // KillContext / EntityInteractContext). The inner `action` then runs against
        // that resolved target rather than the holder:
        //   • player target  → full player-typed EntityAction (with the actor published
        //     to context so sub-actions resolve the actor side);
        //   • non-player mob  → TargetAction subset (entity-general verbs only);
        //   • no target       → no-op.
        // The actor (the holder running the power) remains the EntityAction `player`
        // arg. This is the dual-actor seam: actor_action stays a holder pass-through.
        define("target_action",
            (json, ctx) -> {
                EntityAction playerAction = ActionParser.parseField(json, "action", ctx);
                TargetAction mobAction = TargetActionParser.branch(json, "action", ctx);
                BiEntityAction targeted = BiEntityActionParser.onTarget(playerAction, mobAction);
                return actor -> {
                    Object context = com.cyberday1.neoorigins.service.ActionContextHolder.get();
                    var target = ActionParser.extractBientityTarget(context);
                    if (target != null) {
                        targeted.execute(actor, target);
                    } else if (context instanceof com.cyberday1.neoorigins.service.EventPowerIndex.SourceEntityContext) {
                        // Non-living selector sources still supply a projectile's origin.
                        playerAction.execute(actor);
                    }
                };
            },
            List.of(new FieldSpec("action", FormFieldSpec.Kind.REF, false)
                .ref("#")
                .doc("Inner action to run on the resolved context target (player → full action; mob → entity-general subset).")));

        // selector_action — resolve a vanilla entity selector relative to the holder's
        // command source and run `bientity_action` once per resolved entity, publishing
        // each as a SourceEntityContext so a nested fire_projectile (directly, or via a
        // target_action wrapper) fires FROM that entity using its position + rotation.
        // This is the seam the Toxophilite "hyper_multishot" pack relies on: it summons
        // rotated area_effect_clouds and fires arrow volleys out of each. sort / limit /
        // tag predicates inside the selector string are honoured by vanilla's parser.
        define("selector_action",
            (json, ctx) -> {
                final String selector = json.has("selector") ? json.get("selector").getAsString() : null;
                if (selector == null || selector.isBlank()) {
                    NeoOrigins.LOGGER.warn("[CompatB] selector_action: missing 'selector' — no-op");
                    return EntityAction.noop();
                }
                // bientity_action / entity_action may each be a single object or
                // an array (run sequentially per selected entity).
                final EntityAction inner =
                    json.has("bientity_action")
                        ? ActionParser.parseField(json, "bientity_action", ctx)
                    : json.has("entity_action")
                        ? ActionParser.parseField(json, "entity_action", ctx)
                        : null;
                if (inner == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] selector_action: missing bientity_action/entity_action — no-op");
                    return EntityAction.noop();
                }
                return player -> {
                    if (player.level().getServer() == null) return;
                    java.util.List<? extends net.minecraft.world.entity.Entity> selected;
                    try {
                        var reader = new com.mojang.brigadier.StringReader(selector);
                        var parser = new net.minecraft.commands.arguments.selector.EntitySelectorParser(reader, true);
                        net.minecraft.commands.arguments.selector.EntitySelector sel = parser.parse();
                        var src = player.createCommandSourceStack()
                            .withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER)
                            .withSuppressedOutput();
                        selected = sel.findEntities(src);
                    } catch (Exception e) {
                        NeoOrigins.LOGGER.warn("[CompatB] selector_action: selector '{}' failed: {}", selector, e.getMessage());
                        return;
                    }
                    for (net.minecraft.world.entity.Entity e : selected) {
                        Object prev = com.cyberday1.neoorigins.service.ActionContextHolder.set(
                            new com.cyberday1.neoorigins.service.EventPowerIndex.SourceEntityContext(e));
                        try {
                            inner.execute(player);
                        } finally {
                            com.cyberday1.neoorigins.service.ActionContextHolder.restore(prev);
                        }
                    }
                };
            },
            List.of(
                new FieldSpec("selector", FormFieldSpec.Kind.STRING, false)
                    .doc("Vanilla entity selector (e.g. @e[type=area_effect_cloud,tag=foo,limit=2,sort=nearest]) resolved relative to the holder."),
                new FieldSpec("bientity_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Action run once per selected entity; the entity is published as the action's source (origin + rotation)."),
                new FieldSpec("entity_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Alias for bientity_action.")));

        // actor_action — bientity unwrapper that runs the inner `action` on the actor.
        // Lift-and-shift of parseActorAction (delegates to the inner action).
        define("actor_action",
            (json, ctx) -> ActionParser.parseField(json, "action", ctx),
            List.of(new FieldSpec("action", FormFieldSpec.Kind.REF, false)
                .ref("#")
                .doc("Inner action to run on the actor (source player).")));

        // passenger_action — run the inner action on every ServerPlayer passenger.
        // Lift-and-shift of parsePassengerAction. Reads `action`, falling back to the
        // `entity_action` alias only when `action` resolved to the shared noop.
        define("passenger_action",
            (json, ctx) -> {
                // action / entity_action may each be a single object or an array
                // (run sequentially on each passenger).
                EntityAction inner = ActionParser.parseField(json, "action", ctx);
                if (inner == EntityAction.noop() && json.has("entity_action")) {
                    inner = ActionParser.parseField(json, "entity_action", ctx);
                }
                final EntityAction fInner = inner;
                return player -> {
                    for (var passenger : player.getPassengers()) {
                        if (passenger instanceof net.minecraft.server.level.ServerPlayer sp) {
                            com.cyberday1.neoorigins.service.BlockPlacementGuard.onBehalfOf(player, () -> fInner.execute(sp));
                        }
                    }
                };
            },
            List.of(
                new FieldSpec("action", FormFieldSpec.Kind.REF, false)
                    .ref("#")
                    .doc("Action run on each passenger (or use the `entity_action` alias)."),
                new FieldSpec("entity_action", FormFieldSpec.Kind.REF, false)
                    .ref("#")
                    .doc("Alias for action.")));

        // riding_action — run an entity-action on the entity the holder is riding.
        // Mirror of passenger_action (inverse direction). NeoOrigins entity-actions
        // are ServerPlayer-typed, so this fires only when the vehicle is itself a
        // player; non-player vehicles (boat/horse) can't receive a player-action.
        define("riding_action",
            (json, ctx) -> {
                // action / entity_action may each be a single object or an array
                // (run sequentially on the ridden entity).
                EntityAction inner = ActionParser.parseField(json, "action", ctx);
                if (inner == EntityAction.noop() && json.has("entity_action")) {
                    inner = ActionParser.parseField(json, "entity_action", ctx);
                }
                final EntityAction fInner = inner;
                return player -> {
                    if (player.getVehicle() instanceof net.minecraft.server.level.ServerPlayer sp) {
                        com.cyberday1.neoorigins.service.BlockPlacementGuard.onBehalfOf(player, () -> fInner.execute(sp));
                    }
                };
            },
            List.of(
                new FieldSpec("action", FormFieldSpec.Kind.REF, false)
                    .ref("#")
                    .doc("Action run on the entity the holder is riding (or use the `entity_action` alias)."),
                new FieldSpec("entity_action", FormFieldSpec.Kind.REF, false)
                    .ref("#")
                    .doc("Alias for action.")));
    }
}
