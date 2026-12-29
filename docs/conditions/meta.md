---
title: "Meta conditions"
parent: "Conditions"
grand_parent: "DSL Reference"
nav_order: 1
permalink: /conditions/meta
---

# Meta conditions

Combinators, wrappers and constants: `and`, `or`, `not`, `delay`, `actor_condition`, `target_condition` and `constant`.

For player, target and bientity tests, `and` and `or` also accept a single
object in `conditions`. The aliases `all_of` and `any_of` follow the same
rules. For example, the following group fails because it tests one false
condition. An empty `and` would pass.

```json
{ "type": "apoli:all_of", "conditions": { "type": "origins:constant", "value": false } }
```

## `neoorigins:and` (alias `neoorigins:all_of`)

Logical AND of nested conditions. `all_of` is Apoli 2.9+'s rename of `and`: imported packs using `origins:all_of` / `apoli:all_of` dispatch here unchanged.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `conditions` | condition object or array | yes | — | All must pass. An empty list passes. |

**Example:**
```json
{ "type": "neoorigins:and", "conditions": [ {"type": "neoorigins:sneaking"}, {"type": "neoorigins:on_ground"} ] }
```

## `neoorigins:or` (alias `neoorigins:any_of`)

Logical OR of nested conditions. `any_of` is Apoli 2.9+'s rename of `or`: imported packs using `origins:any_of` / `apoli:any_of` dispatch here unchanged.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `conditions` | condition object or array | yes | — | At least one must pass. An empty list fails. [Invalid conditions](../CONDITIONS.md) are skipped with a log warning. |

## `neoorigins:not`

Negates a single inner condition.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `condition` | condition object | yes | — | Condition to negate |

## `neoorigins:delay`

Debounces an inner condition over time. This is not the [`delay` action](../actions/meta.md#neooriginsdelay), which runs an action later.

- **On-delay:** it turns true once `condition` has passed for `delay_true_ticks` ticks in a row. A failed check restarts the count.
- **Off-delay:** once true, it stays true for `delay_false_ticks` ticks after the last tick it was true with `condition` passing. If it never turned true, there is nothing to hold.

Time is world game time. It only sees the checks it gets: where a condition is checked every few ticks, "in a row" means "at every check". Several checks in one tick give the same answer. State is kept per player and per wrapper, and resets on logout, respawn and `/reload`. `inverted` flips the delayed result. With both delays at 0 it is a plain pass-through. A missing `condition` fails closed. Entity conditions only.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `condition` | condition object | yes | — | Condition to debounce |
| `delay_true_ticks` | int | no | `0` | Ticks `condition` must keep passing before this turns true. A negative value counts as 0 |
| `delay_false_ticks` | int | no | `0` | Ticks this stays true after `condition` stops passing. A negative value counts as 0 |

Add this `hud_render` field to a resource power. While the player holds food, the bar appears at low health and remains for a second after health recovers.

```json
{
  "hud_render": {
    "should_render": true,
    "condition": {
      "type": "origins:and",
      "conditions": [
        {
          "type": "neoorigins:delay",
          "condition": { "type": "origins:relative_health", "comparison": "<", "compare_to": 0.5 },
          "delay_false_ticks": 20
        },
        { "type": "origins:equipped_item", "equipment_slot": "mainhand", "item_condition": { "type": "origins:food" } }
      ]
    }
  }
}
```

`relative_health` reads health as a fraction of max health, from 0 to 1.

## `neoorigins:actor_condition`

Unwraps and evaluates the inner condition against the actor. In Apoli this filters the actor half of a bientity pair; here the inner condition is simply evaluated on the entity under test (the player). Fails closed when `condition` is missing.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `condition` | condition object | yes | — | Inner condition evaluated on the actor |

**Example:**
```json
{ "type": "neoorigins:actor_condition", "condition": { "type": "neoorigins:sneaking" } }
```

## `neoorigins:target_condition`

Evaluates the inner condition against the **target** of the event in progress instead of the entity under test. The target comes from the dispatch context, by the [target extraction rules](context.md#bientity-conditions): the entity you hit or that hit you, the entity you killed or interacted with, or the entity a projectile struck. With no target it is false, so `inverted: true` makes it true. Fails closed when `condition` is missing.

Use it where an action runs on the caster but should branch on the other entity: an `if_else` in `spawn_projectile`'s `on_hit_action`, a raycast `bientity_action`, or an `action_on_event` hit, kill or interact event. In a [bientity condition](context.md#bientity-conditions) slot it is the target half of the pair.

- On a **player** target, any condition works and is read on that player.
- On a **mob** target, use [conditions that support mobs](context.md#bientity-conditions). Player state checks such as [`origin`](entity.md#neooriginsorigin) and `resource` return false for a mob. A missing player resource on a mob never counts as zero. Unsupported conditions still produce diagnostics.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `condition` | condition object | yes | — | Inner condition evaluated on the context target |

Add this `on_hit_action` to a [`spawn_projectile` action](../actions/effects.md#neooriginsspawn_projectile). When the projectile hits a living target, it damages undead targets and heals the others.

```json
{
  "on_hit_action": {
    "type": "neoorigins:if_else",
    "condition": {
      "type": "neoorigins:target_condition",
      "condition": { "type": "neoorigins:entity_type", "entity_type": "#minecraft:undead" }
    },
    "if_action": { "type": "neoorigins:target_action", "action": { "type": "neoorigins:damage", "amount": 4 } },
    "else_action": { "type": "neoorigins:target_action", "action": { "type": "neoorigins:heal", "amount": 4 } }
  }
}
```

## `neoorigins:constant`

Always-true or always-false literal.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `value` | boolean | no | `false` | Literal result. Missing field treated as `false`. |
