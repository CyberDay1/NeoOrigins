---
title: "Meta verbs"
parent: "Entity Actions"
grand_parent: "DSL Reference"
nav_order: 2
permalink: /actions/meta
---

# Meta verbs

Verbs that combine, branch, randomise, delay or relocate other actions, including `area_of_effect`.

## `neoorigins:nothing`

Explicit no-op. Useful as the default branch of `if_else` or for placeholder authoring. Takes no fields.

**Example:**
```json
{ "type": "neoorigins:nothing" }
```

---

## `neoorigins:and` (alias `neoorigins:all_of`)

Runs a sequence of actions in order against the same target. `all_of` is Apoli 2.9+'s rename of the `and` meta action: imported packs using `origins:all_of` / `apoli:all_of` dispatch here unchanged (there is no `any_of` action).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `actions` | array of action | no | `[]` | Actions to run in order. A single action object is also accepted; absent means the action does nothing |

**Example:**
```json
{ "type": "neoorigins:and", "actions": [
  { "type": "neoorigins:heal", "amount": 2.0 },
  { "type": "neoorigins:play_sound", "sound": "minecraft:entity.player.levelup" }
] }
```

---

## `neoorigins:if_else`

Use one condition object or a nonempty array of condition objects. Every
condition must pass. A missing condition, an empty array or an array containing
a non-object selects `else_action`. Both branches accept a single action or
an array of actions to run in order. An omitted branch does nothing.

For an explicit group such as `{"type":"and","conditions":[]}`, the
[condition group's own empty-list rule](../conditions/meta.md) applies.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `condition` | entity condition | no | FALSE | Guard |
| `if_action` | action | no | noop | Runs when condition passes |
| `else_action` | action | no | noop | Runs when condition fails |

**Example:**
```json
{ "type": "neoorigins:if_else",
  "condition": { "type": "neoorigins:submerged_in", "fluid": "minecraft:water" },
  "if_action": { "type": "neoorigins:gain_air", "amount": 40 },
  "else_action": { "type": "neoorigins:nothing" } }
```

---

## `neoorigins:if_else_list`

First-match-wins chain of `(condition, action)` pairs. Stops after the first matching branch.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `actions` | array | no | `[]` | Each entry has `condition` + `action`. Each entry follows the condition and action rules of `if_else`. A missing condition skips the entry. A lone entry object is accepted as a one-entry list |

**Example:**
```json
{ "type": "neoorigins:if_else_list", "actions": [
  { "condition": { "type": "neoorigins:in_rain" }, "action": { "type": "neoorigins:heal", "amount": 2 } },
  { "condition": { "type": "neoorigins:daytime" }, "action": { "type": "neoorigins:set_on_fire", "ticks": 40 } }
] }
```

---

## `neoorigins:chance`

Probabilistic dispatch. Uses the target's RNG source.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `chance` | float [0,1] | no | `0.5` | Probability of running the inner action |
| `action` | action | no | noop | Inner action |

**Example:**
```json
{ "type": "neoorigins:chance", "chance": 0.2, "action": { "type": "neoorigins:play_sound", "sound": "minecraft:entity.cat.ambient" } }
```

---

## `neoorigins:choice`

Picks one action from a weighted list and runs it. Each `actions` entry is a **wrapper**, not an action: Apoli's `element` key holds the action (`action` is accepted as a synonym; `element` wins if both are present) and `weight` sets its relative chance. A bare action written directly as an entry has neither key, so that branch does nothing and a warning is logged.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `actions` | array of `{element, weight}` | yes | — | Candidate entries; one is picked weighted-randomly. `weight` is an int, default `1`. Weights are not validated: keep them positive, since a total of 0 makes the action fail when it runs |

**Example:**
```json
{ "type": "neoorigins:choice", "actions": [
  { "weight": 3, "element": { "type": "neoorigins:heal", "amount": 2.0 } },
  { "weight": 1, "element": { "type": "neoorigins:set_on_fire", "ticks": 40 } }
] }
```

---

## `neoorigins:delay`

Schedules the inner action to run N ticks in the future via `CompatTickScheduler`. This is not the [`delay` condition](../conditions/meta.md#neooriginsdelay), which debounces a condition.

The action runs with the event context the delay was scheduled in, so inside a hit, kill, interaction or projectile-hit handler it still has that target and damage source: a delayed `remove_from_set` or `target_action`, or an `in_set` test inside the action, reads the same entity. Inside a block use, a bonemeal or a `raycast` block hit, block verbs and `execute_command`'s `~ ~ ~` still act on that block. A delayed `cancel_event` comes too late to stop anything, since the event has already happened. If a mob target has died, unloaded or changed dimension by then, or a player target has died or logged out, the action runs as if there were no event context, except that `remove_from_set` still removes that entity from its set. A player who changes dimension stays the target, except on their first trip out of the End, when the credits replace the player. A target that was already dead when the delay started, such as a kill's victim, still counts until its body is removed. An inner delay keeps the outer one's context, and the context ends with the delayed action, so nothing else running on that tick sees it.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `ticks` | int | no | `1` | Tick delay |
| `action` | action | no | noop | Action to fire at `currentTick + ticks`, with the event context it was scheduled in |

**Example:**
```json
{ "type": "neoorigins:delay", "ticks": 40, "action": { "type": "neoorigins:extinguish" } }
```

Server-side only.

---

## `neoorigins:offset`

Runs its inner `action` on a block shifted by `x`/`y`/`z`. The shift starts from the targeted block: a `block_use` or `bonemeal` event, a `raycast` or projectile block hit, `block_action_at`, or the `area_of_effect` block fan-out. With no targeted block it starts from the player's own block, the one at their feet. Block verbs (`set_block`, `grow`, `transform_block`, `execute_command` with `~ ~ ~`) act on the shifted block.

Inside a shifted action the block replaces the event's target, so put `target_action` or `cancel_event` beside the `offset`, not inside it. With all three offsets at 0 the inner action runs unchanged.

To test a shifted block, use the [`offset` condition](../conditions/entity.md#neooriginsoffset).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `action` | action | no | noop | Action to run at the shifted block. The loader logs a warning when it is missing |
| `x` | int | no | `0` | X offset in blocks |
| `y` | int | no | `0` | Y offset in blocks |
| `z` | int | no | `0` | Z offset in blocks |

**Example: turn the block under the player to stone**
```json
{ "type": "neoorigins:offset", "y": -1,
  "action": { "type": "neoorigins:set_block", "block": "minecraft:stone" } }
```

**Example: bonemeal the block two above the one you hit**
```json
{ "type": "neoorigins:offset", "y": 2, "action": { "type": "neoorigins:grow" } }
```

---

## `neoorigins:block_action_at`

Runs `block_action` at the entity's current block position, publishing that block position to the dispatch context so nested verbs (e.g. `execute_command` with `~ ~ ~`) resolve to the block centre.

Inside `target_action` on a non-player mob, the position is the mob's block, but `block_action` runs as the actor (the holder), because a mob can't run player verbs: `set_block` places at the mob, while `@s` in a nested `execute_command` is the actor. On a player target it runs as that player at their block. The inner action goes in `block_action`; an `action` field is not read, and the loader logs a warning when `block_action` is missing.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `block_action` | action | no | noop | Action run at the entity's block position |

**Example:**
```json
{ "type": "neoorigins:block_action_at", "block_action": { "type": "neoorigins:set_block", "block": "minecraft:torch" } }
```

---

## `neoorigins:area_of_effect`

Iterates every living entity within the radius and runs `entity_action` against each. Mobs **and** players are hit when `entity_action` uses an *entity-general* verb: `damage`, `heal`, `apply_effect`, `clear_effect`, `set_on_fire`, `add_velocity`, `spawn_particles`, `shear`, `dye`, …, and the control-flow verbs `and`/`all_of`, `if_else`, `if_else_list`, `chance` and `choice` when their condition and every branch are entity-general. A control-flow condition is read on each affected entity. A player-only verb (e.g. `launch`, `set_block`) runs on player targets only and skips mobs, and so does a control-flow verb with any player-only part, or `delay`; for a control-flow `entity_action` that skips mobs, a warning is logged at load. Inside `entity_action`, write conditions about the affected entity directly (`entity_type`, `health`, …): the `target_*` forms are for actions that run on the caster, such as `on_hit_action` or a raycast `bientity_action`. Mob targets are also subject to the friendly-fire protections in `gameplay.toml` (pets/minions/villagers/iron golems/animals); `ignore_friendly_fire` turns them off for one action.

`entity_condition` filters which entities are affected. When it uses an entity-general condition (`entity_type` incl. a `#tag` group, `in_tag`, `target_group`, `health`, `relative_health`, `has_effect`/`status_effect`, `on_fire`, `living`, `tamed`, `owner` (that entity is the caster's pet), `nbt`, `in_block_anywhere`, `equipped_item`, `constant`, `always_active`, `command` (run as that entity), `target_condition` (its inner condition, read on the same entity), and `and`/`or`/`not` of those), it filters **both mobs and players**, so an aura can restrict itself to *players only* (`entity_type: minecraft:player`), a tag group, a specific mob, etc. A player-only condition verb only gates player targets (mobs bypass it, as before).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `radius` | float | no | `16.0` for entities, `2.0` for the block sweep | Reach of the sweep. A value you write applies to both sweeps; the block sweep caps it at 16 |
| `shape` | string or object | no | `"sphere"` | `"cube"` skips the distance cull (plain AABB); anything else culls by squared distance. May also be an object — `{ "type": "cone", "angle": 60 }` additionally restricts the sphere to a cone of that full width (degrees) around the caster's look direction |
| `include_source` | bool | no | see below | Whether the source entity is included |
| `include_target` | bool | no | see below | Apoli spelling of `include_source`, read only when `include_source` is absent |
| `ignore_friendly_fire` | bool | no | see below | Skip the server's friendly-fire filters for this AoE (see below) |
| `entity_action` | action | no | noop | Runs per affected entity (mobs + players for entity-general verbs) |
| `bientity_action` | bientity action | no | — | Apoli form: runs as (caster, affected entity). Takes precedence over `entity_action` |
| `entity_condition` | condition | no | always-true | Target filter; entity-general conditions filter mobs + players (see above) |
| `bientity_condition` | bientity condition | no | always-true | Apoli form: filter evaluated as (caster, affected entity) |
| `block_action` | action | no | — | Block fan-out (see below): runs at every block position in radius, each published as the context block |
| `block_condition` | [block condition](../conditions/block.md) | no | matches all | Filter for the block fan-out: only positions matching it run `block_action`. Only used with `block_action` |

**Apoli `bientity_action` form.** Apoli's own `area_of_effect` names its per-target action `bientity_action` and its filter `bientity_condition`, both taking the (actor, target) pair, usually wrapped in `target_action` / `target_condition`. Both spellings are accepted. Two defaults differ between the forms: the caster is included by default with `entity_action` (long-standing behaviour) but **excluded** by default with `bientity_action`, matching Apoli; otherwise a cone attack damages the player who cast it. A `bientity_condition` that cannot be evaluated against a non-player entity skips the entity fan-out entirely and is reported in the compat summary, since silently dropping an *exclusion* filter would hit bystanders it was written to spare.

**Friendly fire.** By default, mob targets pass through the server's `[friendly_fire]` filters in `gameplay.toml`: `protect_owned_pets` (every pet the caster owns, as [`owner`](../conditions/context.md#neooriginsowner) counts them), `protect_minions` (the caster's summons), `protect_animals`, `protect_villagers` and `protect_iron_golems`. Set `ignore_friendly_fire: true` to skip all five for this action, for example a curse meant to hit villagers or a purge that kills your own summons. Left out, the field counts as `false`, except in two cases. An action that only heals its targets reaches all five kinds of mob: every part of it must be a [`heal`](effects.md#neooriginsheal) with a positive amount, alone or inside `and`, `target_action` or a list. Anything else next to the heal, even a sound or a condition, keeps the filters on. The other case is when `entity_condition` or `bientity_condition` passes only the caster's own pets: [`owner`](../conditions/context.md#neooriginsowner) itself, an `and` with `owner` in it, or `target_condition` around one. Such a filter picked those pets on purpose, so they are not skipped. Apoli packs never write this field, and their pet buffs work as written. `or`, `not` and an inverted `owner` do not count, since they pass mobs that are not your pets. Write `ignore_friendly_fire: false` to keep the filters on even for a heal or an `owner` filter. The caster is never added by this field; `include_source` still decides that. Narrow the targets with `entity_condition` or `bientity_condition` instead when only some of the protected mobs should be hit. See [friendly-fire filtering](../GAMEPLAY_CONFIG.md#friendly_fire-aoe-target-filtering).

**Block fan-out (Apoli `block_action` form).** When `block_action` is set, the action additionally sweeps every **block position** within `radius`, centered on the context block position when one resolves (raycast hit, `block_use`/`bonemeal` event, `block_action_at`) and on the source's feet otherwise. Each position is published as the context block, so nested block verbs (`grow`/`bonemeal`, `transform_block`, `offset`, `execute_command`) self-resolve. `block_condition` gates each position; `shape: "sphere"` culls by distance as for entities. With no `radius` written the block sweep covers 2 blocks (33 positions) rather than borrowing the entity sweep default of 16, which is 17,077 positions per activation. A `radius` you do write applies to both sweeps, and the block sweep caps it at 16. Apoli packs use small radii here (e.g. 2). Block verbs check [build protection](../ADMIN_CONFIG.md#world_protection-build-protection-for-block-powers) at each position separately, so a sweep that crosses into spawn protection or a claim changes only the open positions.

**Example: burn nearby mobs but never other players**
```json
{ "type": "neoorigins:area_of_effect",
  "radius": 8.0,
  "shape": "sphere",
  "include_source": false,
  "entity_condition": {
    "type": "neoorigins:not",
    "condition": { "type": "neoorigins:entity_type", "entity_type": "minecraft:player" }
  },
  "entity_action": { "type": "neoorigins:set_on_fire", "ticks": 40 } }
```

**Example: affect players only (e.g. a support aura)**
```json
{ "type": "neoorigins:area_of_effect",
  "radius": 8.0,
  "entity_condition": { "type": "neoorigins:entity_type", "entity_type": "minecraft:player" },
  "entity_action": { "type": "neoorigins:apply_effect", "effect": "minecraft:regeneration", "duration": 60 } }
```

**Example: buff every pet you own nearby, modded pets included.** The [`owner`](../conditions/context.md#neooriginsowner) filter keeps it to your pets, and because it passes nothing else, `protect_owned_pets` does not skip them: no `ignore_friendly_fire` needed.
```json
{ "type": "neoorigins:area_of_effect",
  "radius": 48,
  "include_source": false,
  "bientity_condition": { "type": "neoorigins:owner" },
  "entity_action": { "type": "neoorigins:apply_effect", "effect": "minecraft:strength", "duration": 80 } }
```

**Example (block fan-out): bonemeal every grass block in a 2-block sphere**
```json
{ "type": "neoorigins:area_of_effect",
  "radius": 2.0,
  "shape": "sphere",
  "block_condition": { "type": "neoorigins:block", "block": "minecraft:grass_block" },
  "block_action": { "type": "neoorigins:grow" } }
```

**Example (a breath attack): a 60° cone in front of the caster, sparing players**
```json
{ "type": "neoorigins:area_of_effect",
  "radius": 5.0,
  "shape": { "type": "cone", "angle": 60 },
  "bientity_condition": {
    "type": "neoorigins:target_condition",
    "condition": { "type": "neoorigins:entity_type", "entity_type": "minecraft:player", "inverted": true }
  },
  "bientity_action": {
    "type": "neoorigins:target_action",
    "action": { "type": "neoorigins:damage", "amount": 4 }
  } }
```
