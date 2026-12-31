---
title: "Caster & target actions"
parent: "Entity Actions"
grand_parent: "DSL Reference"
nav_order: 3
permalink: /actions/bientity
---

# Caster & target actions

Actions with two parties: the caster (actor) and the target.

Some call sites dispatch a **bientity action**: an action that runs against a *pair* of entities rather than one. The pair is always **(actor, target)**:

- **actor**: the caster (the player who owns the power). Always a player.
- **target**: the other entity in the interaction (the mob or player you hit, were hit by, or interacted with). May be a player **or** a non-player mob.

Imported powers that react to a hit you take are the one exception: see [Hits you take](#hits-you-take).

Bientity actions are how a single power can affect *both* sides of an interaction. The call sites that supply a bientity pair are:

- `action_on_hit.bientity_action`: actor = the attacker (you), target = the entity you hit
- `action_on_hit_taken.bientity_action`: actor = you, target = the entity that hit you
- `action_when_hit.bientity_action` and `modify_damage_taken.bientity_action`: depends on the namespace, see [Hits you take](#hits-you-take)
- `modify_damage_dealt.bientity_action`: actor = you, target = the entity you hit
- entity-interact powers: actor = you, target = the entity you interacted with

### Hits you take

For `action_when_hit` and `modify_damage_taken`, the namespace of the power's `type` decides who is who, so imported packs behave as they did in the original Origins mod:

| Power `type` starts with | actor (`actor_action`) | target (`target_action`) |
|---|---|---|
| `origins:`, `apoli:`, `apace:` | the entity that hit you | you |
| `neoorigins:` | you | the entity that hit you |

- With an `origins:` type, `invert` swaps the two sides back, `damage` is dealt to you by the attacker, `add_velocity` pushes you as seen from the attacker, and `mount` puts the attacker on you. The roles also hold inside `and`, `chance`, `choice`, `delay`, `if_else` and `if_else_list`, and an `if_else` condition reads the attacker as the actor.
- `bientity_condition` on these two powers always uses the original order, whichever namespace you write: `actor_condition` tests the attacker and `target_condition` tests you.
- Damage nobody dealt, such as a fall, has no attacker. An `origins:modify_damage_taken` still runs its `target_action` on you. The other forms run no bientity action.

`action_on_hit_taken` is a NeoOrigins power, so there the actor is always you.

Both the caster and the target are available at the same time. To route an effect to one side or the other, wrap it in `actor_action` or `target_action`.

`spawn_projectile`'s `on_hit_action` is **not** a bientity slot. It is an ordinary entity action, run on the caster with the struck entity as the context target. Reach the struck entity from there with `target_action`, [`target_condition`](../conditions/meta.md#neooriginstarget_condition) or `target_type`.

**The namespace matters in a bientity slot.** The pair forms below (`actor_action`, `target_action`, `and`, `chance`, `invert`, `if_else`, `damage`, `mount`) are selected only by an `origins:`, `apoli:` or `apace:` prefix (`nothing` by `origins:` / `apoli:`). Any other type there, including a `neoorigins:` one or a bare name, is parsed as an ordinary entity action and run on the **actor**, with the target published to the dispatch context. Context-reading verbs still reach the target that way (`neoorigins:target_action`, `neoorigins:actor_action`, the set verbs, `shear`, …), but `neoorigins:damage` hurts the actor rather than the target, `neoorigins:invert` does nothing, and `neoorigins:if_else` tests its condition against the actor. The inner `action` of `actor_action` / `target_action` is an ordinary entity action from this reference.

In a pair slot, use `apoli:and` to pass the pair to each child.
Legacy `apoli:all_of` keeps the entity-action behavior and runs its children
on the actor. The `action` field in `actor_action`, `target_action`, `invert`
and `chance` accepts one object or an ordered array. The same applies to
`chance.fail_action` and both branches of a pair `if_else`.

## `actor_action`

Runs the inner entity-action against the **caster** (the power holder). While it runs, the target is published to the dispatch context, so context-reading verbs (e.g. set verbs, `damage_target`-style sub-actions) can resolve the hit entity.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `action` | entity action | yes | noop | Action run against the actor (caster) |

**Example: heal yourself when you land a hit**
```json
{ "type": "apoli:actor_action", "action": { "type": "neoorigins:heal", "amount": 4.0 } }
```

## `target_action`

Runs the inner entity-action against the **target**: the entity on the other side of the interaction, resolved from the active dispatch context (the entity you hit / were hit by / killed / interacted with, or the entity a projectile struck). If no target resolves, the action is a no-op.

- When the target is a **player**, the full entity-action surface runs on it (PvP-style scenarios). The actor is published to the dispatch context while it runs. A block it places or changes, such as a cobweb at the target's feet, needs the actor's [build rights](../ADMIN_CONFIG.md#world_protection-build-protection-for-block-powers), not the target's.
- When the target is a **non-player mob**, the entity-general verbs run directly on the mob: `apply_effect`, `clear_effect`, `damage`, `heal`, `set_on_fire`, `extinguish`, `add_velocity`, `play_sound`, `spawn_particles`, `set_fall_distance`, `dismount`, `swing_hand`, [`attack_target`](targeted.md#neooriginsattack_target) (the actor swings at the mob), `shear`, `dye`, `force_drop`, `steal_item`, `execute_command`, `set_block`, `block_action_at`, [`grant_power`](effects.md#neooriginsgrant_power) for some powers, `nothing`, and `and`/`all_of`, `if_else`, `if_else_list`, `chance` and `choice` when their condition and every branch use only these. Their condition is read on the mob, and takes the entity-general condition verbs listed under [Bientity conditions](../conditions/context.md#bientity-conditions). On a player target the full action runs on that player with the actor published, so a `target_*` condition there reads the actor: write conditions about the entity acted on directly (`entity_type`, `health`, …) and they read it on both. On a mob target `damage` reads `amount` and `source.name` only: `damage_type` is ignored, and an unnamed source is attributed to the actor. It also honours `weapon_damage_scale` (that fraction of the actor's attack-damage attribute is added). `add_velocity` reads `space` from the mob's own look or movement. `execute_command` runs as the mob, so `@s` is the mob rather than the holder: output suppressed, permission level 2, and the same legacy-command rewrite, blocked-command list and unparseable-command logging as every other command site. `set_block` places at the mob's block, checked against the actor's build rights. `block_action_at` publishes the mob's block and runs its `block_action` as the actor, since a mob can't run player verbs: a nested `set_block` or `~ ~ ~` lands at the mob, but `@s` in a nested `execute_command` is the actor, and any verb in it runs, not only the entity-general ones. Verbs that depend on player-only systems (resources, XP, food, inventory) only apply when the target is a player.

This verb also works directly as a `neoorigins:`-namespaced entity-action (e.g. inside a projectile `on_hit_action`), where it reads the same context target rather than being a transparent pass-through to the holder.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `action` | entity action | yes | noop | One action or an ordered array for the target |

If any child of this sequence requires a player, a mob skips the **whole
sequence**. To keep a mob effect independent, put it in a separate
`target_action` under the outer `apoli:and`.

**Example: set the entity you hit on fire and poison it (works on mobs and players alike)**
```json
{ "type": "apoli:target_action", "action": { "type": "neoorigins:and", "actions": [
  { "type": "neoorigins:set_on_fire", "ticks": 60 },
  { "type": "neoorigins:apply_effect", "effect": "minecraft:poison", "duration": 100 }
] } }
```

## `invert`

Swaps actor and target, then runs the inner bientity action against the swapped pair. Because the actor slot must be a player, the swap only takes effect when the original target is itself a player, except for `add_velocity`, which works on any pair. The `neoorigins:invert` entity action is a no-op.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `action` | bientity action | no | noop | Action run with actor/target swapped |

## `add_velocity`

Pushes the **target**, as seen from the actor. Written as `origins:`, `apoli:` or `apace:`. The `neoorigins:add_velocity` entity action pushes the holder along world axes instead.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `x` / `y` / `z` | number | no | `0` | Push relative to the pair: positive `z` is away from the actor, negative `z` is towards them |
| `reference` | string | no | `position` | `position` points `z` from the actor to the target. `rotation` points it where the actor looks. |
| `set` | bool | no | `false` | Replaces the target's velocity instead of adding to it |

**Example: knock back whatever you hit**
```json
{ "type": "origins:add_velocity", "y": 0.3, "z": 1 }
```

## `if_else` (bientity)

Branches on a **bientity condition** and runs one of two bientity actions against the same pair. This is the pair-level twin of the entity-action [`if_else`](meta.md#neooriginsif_else); the difference that matters is the condition, which is read as a bientity condition (`target_condition`, `actor_condition`, `can_see`, `constant`, and the combinators) rather than as a holder-only condition.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `condition` | bientity condition | no | false | One condition or a nonempty array whose conditions must all pass for the same pair |
| `if_action` | bientity action | no | noop | Run when the condition is true |
| `else_action` | bientity action | no | noop | Run when it is false |

A condition that cannot be compiled as a bientity condition is reported in the compat summary and evaluates false, so the `else_action` branch runs.

**Example: mark the entity you hit, but only once**
```json
{ "type": "apoli:if_else",
  "condition": { "type": "apoli:target_condition",
                 "condition": { "type": "apoli:nbt", "nbt": "{Tags:[\"marked\"]}" } },
  "if_action": { "type": "apoli:target_action", "action": { "type": "neoorigins:damage", "amount": 4.0 } },
  "else_action": { "type": "apoli:target_action", "action": { "type": "neoorigins:execute_command", "command": "tag @s add marked" } } }
```

## `riding_action`

Runs the inner action against the entity the holder is **riding** (its vehicle), but only when that vehicle is a player. If the holder isn't riding a player, it no-ops.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `action` / `entity_action` | entity action | no | noop | Action run on the ridden entity (`entity_action` is an accepted alias) |

**Example:**
```json
{ "type": "neoorigins:riding_action", "action": { "type": "neoorigins:heal", "amount": 2.0 } }
```

## `passenger_action`

Runs the inner action against every **passenger** of the holder. Only `ServerPlayer` passengers are affected; non-player passengers are skipped.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `action` / `entity_action` | entity action | no | noop | Action run on each player passenger (`entity_action` is an accepted alias) |

**Example:**
```json
{ "type": "neoorigins:passenger_action", "action": { "type": "neoorigins:apply_effect", "effect": "minecraft:speed", "duration": 100 } }
```

## `selector_action`

Resolves a vanilla entity selector relative to the holder's command source, then runs `bientity_action` once per selected entity. Each selected entity is published as the action's source (its origin + rotation), so a nested `spawn_projectile` / `fire_projectile` fires **from** that entity. `sort` / `limit` / `tag` predicates inside the selector string are honoured by vanilla's parser.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `selector` | string | yes | — | Vanilla entity selector (e.g. `@e[type=area_effect_cloud,tag=foo,limit=2,sort=nearest]`) |
| `bientity_action` / `entity_action` | action | yes | — | Action run once per selected entity (`entity_action` is an accepted alias) |

**Example:**
```json
{ "type": "neoorigins:selector_action",
  "selector": "@e[type=minecraft:area_effect_cloud,tag=volley,limit=4]",
  "bientity_action": { "type": "neoorigins:fire_projectile", "entity_type": "minecraft:arrow", "speed": 2.0 } }
```

## `and` / `chance` (bientity form)

`and` runs a list of bientity actions in order against the same (actor, target) pair; `chance` runs its `action` with probability `chance` (default `0.5`, actor's RNG) and its optional `fail_action` otherwise. Both mirror their entity-action counterparts but operate on the pair.

```json
{ "type": "apoli:and", "actions": [
  { "type": "apoli:actor_action",  "action": { "type": "neoorigins:heal", "amount": 2.0 } },
  { "type": "apoli:target_action", "action": { "type": "neoorigins:damage", "amount": 4.0 } }
] }
```

## `mount` (bientity form)

The actor starts riding the target. No fields. Distinct from the entity action [`neoorigins:mount`](effects.md#neooriginsmount), which mounts the nearest entity.

## `damage` (bientity form)

Directly damages the target, attributed to the actor. Supports `amount` and an optional `damage_type` (defaults to `minecraft:generic`).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `amount` | float | no | `1.0` | Damage in half-hearts |
| `damage_type` | resource id | no | `minecraft:generic` | Registered damage type; falls back to a player-attack source if unresolved |

The default `minecraft:generic` type goes through shields. Use `"damage_type": "minecraft:player_attack"` to let a raised shield block the hit, or [`attack_target`](targeted.md#neooriginsattack_target) for a full weapon hit.
