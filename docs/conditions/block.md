---
title: "Block conditions"
parent: "Conditions"
grand_parent: "DSL Reference"
nav_order: 5
permalink: /conditions/block
---

# Block conditions

Conditions on one block position, and the fluid conditions nested inside them.

A block condition answers true or false for a single block position, not for an entity. Every field documented as a *BlockCondition* takes one:

- the `block_condition` of [`neoorigins:action_on_event`](../powers/core.md#neooriginsaction_on_event) (block events only)
- the entity conditions [`block_collision`](entity.md#neooriginsblock_collision), [`on_block`](entity.md#neooriginson_block), [`block`](entity.md#neooriginsblock), [`in_block`](entity.md#neooriginsin_block), [`in_block_anywhere`](entity.md#neooriginsin_block_anywhere), [`near_block`](entity.md#neooriginsnear_block) (alias `block_in_radius`) and [`raycast`](entity.md#neooriginsraycast)
- the block fan-out of the [`area_of_effect`](../actions/meta.md#neooriginsarea_of_effect) action
- imported Apoli `prevent_sleep` and `prevent_block_use` powers

Types take any namespace (`origins:fluid` and `neoorigins:fluid` are the same). Every node honours `"inverted": true`, which negates just that node.

Types on this page: [`block`](#neooriginsblock) · [`in_tag`](#neooriginsin_tag) · [`fluid`](#neooriginsfluid) · [`light_level`](#neooriginslight_level) · [`exposed_to_sky`](#neooriginsexposed_to_sky) · [`replaceable`](#neooriginsreplaceable) · [`movement_blocking`](#neooriginsmovement_blocking) · [`active_beacon`](#neooriginsactive_beacon) · [`bonemealable`](#neooriginsbonemealable) · [`and` / `or`](#neooriginsand--neooriginsor) · [`offset`](#neooriginsoffset) · [`block_state`](#neooriginsblock_state) · [`height`](#neooriginsheight) · [`adjacent`](#neooriginsadjacent) · [Fluid conditions](#fluid-conditions)

## Summary

| Type | Fields | Matches when |
|---|---|---|
| `block` | `block` (or legacy `id`) | The block is exactly that id. |
| `in_tag` | `tag` | The block is in that block tag (leading `#` optional). |
| `fluid` | `fluid_condition` (optional) | The fluid at the position matches `fluid_condition`. Without one, any fluid matches. |
| `light_level` | `comparison` (default `>=`), `compare_to` (default `0`), `light_type` (`sky` or `block`; unset reads the combined light) | The light at the position compares true. |
| `exposed_to_sky` | none | Nothing above the position blocks the sky. |
| `replaceable` | none | The block state allows replacement. |
| `movement_blocking` | none | The block stops movement. A torch or tall grass does not. |
| `active_beacon` | none | The block is a lit beacon: a pyramid under it and a clear beam. |
| `bonemealable` | none | Bone meal would be accepted here right now, the same check `grow` makes before it rolls. |
| `and` / `all_of` / `or` / `any_of` | `conditions` | All / at least one nested condition matches. |
| `offset` | `x`, `y`, `z`, `condition` | The nested condition matches at the shifted position. |
| `block_state` | `property`, plus `value`/`enum` or `comparison`+`compare_to` | The block carries that blockstate property and its value matches. A block without the property never matches. |
| `height` | `comparison` (default `>=`), `compare_to` | The *block's* own Y level compares true. |
| `adjacent` | `adjacent_condition`, `comparison` (default `>=`), `compare_to` (default 1) | The number of the six face neighbours satisfying `adjacent_condition` compares true. |

## `neoorigins:block`

The block at the position is exactly the given id. A node with `block` or `id` works with or without a `type`. A `block` node may carry `tag` instead, which reads as `in_tag`.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `block` | resource location | no | none | Block id to match |
| `id` | resource location | no | none | Legacy alias for `block` |
| `tag` | block tag | no | none | Block tag, read when `block` and `id` are absent |

```json
{ "type": "neoorigins:block", "block": "minecraft:stone" }
```

## `neoorigins:in_tag`

The block is in the given block tag.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `tag` | block tag | yes | none | Block tag (leading `#` optional) |

## `neoorigins:fluid`

Tests the **fluid** occupying the position rather than the block. A waterlogged slab is `minecraft:oak_slab` as a block and `minecraft:water` as a fluid, and an "am I wet" power means the latter.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `fluid_condition` | [fluid condition](#fluid-conditions) | no | any fluid | Condition on the fluid at the position. Absent, or `{}`, matches any fluid: water, lava, a modded fluid or a waterlogged block |

**Example: any fluid under the feet**
```json
{ "type": "neoorigins:block_collision", "offset_y": -0.8,
  "block_condition": { "type": "neoorigins:fluid" } }
```

**Example: water only, waterlogged blocks included**
```json
{ "type": "neoorigins:fluid",
  "fluid_condition": { "type": "neoorigins:in_tag", "tag": "minecraft:water" } }
```

## `neoorigins:light_level`

The light reaching the position compares true.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `>=` | `==`, `!=`, `>`, `>=`, `<`, `<=` |
| `compare_to` | int | no | `0` | Light level, 0 to 15 |
| `light_type` | string | no | combined | `sky` or `block`; unset reads the effective local brightness |

## `neoorigins:exposed_to_sky`

Nothing above the position blocks the sky. No fields.

## `neoorigins:replaceable`

Checks whether the block state at the tested position can be replaced. Takes no fields. The spelling `replacable` also works. To exclude fluids, combine this check with an inverted `fluid` condition. This [raycast](../actions/targeted.md#neooriginsraycast) block action checks each position in the cube independently.

```json
{
  "type": "origins:area_of_effect",
  "radius": 2,
  "shape": "cube",
  "block_condition": {
    "type": "origins:and",
    "conditions": [
      {
        "type": "origins:replaceable"
      },
      {
        "inverted": true,
        "type": "origins:fluid"
      }
    ]
  },
  "block_action": {
    "type": "origins:set_block",
    "block": "minecraft:fire"
  }
}
```

## `neoorigins:movement_blocking`

The block stops movement. A torch or tall grass is not air, but it does not block movement. No fields.

## `neoorigins:active_beacon`

The block is a beacon that is actually lit: a pyramid under it and a clear beam. A bare beacon block does not count. No fields.

## `neoorigins:bonemealable`

Bone meal would be accepted here right now: the block takes bone meal and is not fully grown. It is the check `grow` makes before it rolls, so it cannot see that roll: a sapling still only grows sometimes. No fields.

## `neoorigins:and` / `neoorigins:or`

**Aliases:** `neoorigins:all_of`, `neoorigins:any_of`

Combine nested block conditions, each tested at the same position. `and` needs every one to match, `or` at least one.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `conditions` | list of block condition | no | `[]` | Nested block conditions |

## `neoorigins:offset`

Evaluates the nested condition at the position shifted by whole blocks: the Apoli wrapper for checks like "a basin two blocks below the block I clicked". It also works directly as an [entity condition](entity.md#neooriginsoffset).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `condition` | block condition | yes | none | Condition tested at the shifted position. Without it, the node matches every block under `block_collision`, `action_on_event` and the `area_of_effect` fan-out (warned at load) and nothing elsewhere |
| `x` | int | no | `0` | X offset in blocks |
| `y` | int | no | `0` | Y offset in blocks |
| `z` | int | no | `0` | Z offset in blocks |

```json
{ "type": "neoorigins:offset", "y": -2,
  "condition": { "type": "neoorigins:block", "block": "create:basin" } }
```

## `neoorigins:block_state`

The block carries the named blockstate property and its value matches. A block without the property never matches.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `property` | string | yes | none | Property name, such as `waterlogged`, `facing` or `level` |
| `value` | string, number, boolean or list | no | none | Required value, or a list of accepted values |
| `enum` | string or list | no | none | Origins spelling of `value` for named properties |
| `comparison` | string | no | none | For numeric properties: compare instead of match. Overrides `value`/`enum` |
| `compare_to` | number | no | `0` | Number the property is compared against |

```json
{ "type": "neoorigins:block_state", "property": "waterlogged", "value": true }
```

## `neoorigins:height`

The block's own Y level compares true. `{ "comparison": "<=", "compare_to": 63 }` is "at or below sea level".

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `>=` | `==`, `!=`, `>`, `>=`, `<`, `<=` |
| `compare_to` | number | no | `0` | Y level |

## `neoorigins:adjacent`

Counts the six face neighbours that satisfy `adjacent_condition`, then compares that count.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `adjacent_condition` | block condition | yes | none | Condition tested on each face neighbour |
| `comparison` | string | no | `>=` | `==`, `!=`, `>`, `>=`, `<`, `<=` |
| `compare_to` | number | no | `1` | Neighbour count, 0 to 6 |

```json
{ "type": "neoorigins:adjacent",
  "adjacent_condition": { "type": "neoorigins:in_tag", "tag": "minecraft:ice" },
  "comparison": "<=",
  "compare_to": 2 }
```

## When a block condition cannot be read

There are two compilers, and they fail in opposite directions. Under `on_block`, `block`, `in_block`, `in_block_anywhere`, `near_block` and `raycast`, a type this version does not implement makes the whole condition match **nothing**, and its `inverted` twin does not fire either. Under `block_collision`, `action_on_event`, the `area_of_effect` fan-out and imported `prevent_sleep` / `prevent_block_use` powers, an unreadable node matches **every** block. Either way the unreadable type is named in the `[CompatB] Compatibility summary` written at pack reload. Details are under [`in_block_anywhere`](entity.md#when-a-block-condition-cannot-be-read).

## Fluid conditions

The `fluid_condition` of a [`fluid`](#neooriginsfluid) block condition takes its own small grammar, tested against the fluid at the position. A dry block holds the empty fluid.

| Type | Fields | Matches when |
|---|---|---|
| `in_tag` | `tag` (required; leading `#` optional) | The fluid is in that fluid tag. `minecraft:water` covers still and flowing water. |
| `fluid` | `fluid` (or `id`) | The fluid is exactly that id. The `type` may be left out when `fluid` is set. |
| `empty` | none | There is no fluid. |
| `still` | none | The fluid is a source block, not flowing. |
| `constant` | `value` (boolean, default `false`) | Always `value`. |
| `and` / `all_of` | `conditions` | Every nested fluid condition matches. An empty list is true. |
| `or` / `any_of` | `conditions` | At least one nested fluid condition matches. An empty list is false. |

Every node also honours `inverted`. Types take any namespace.

An exact `fluid` id does not cover the flowing form: `minecraft:water` misses flowing water, which is `minecraft:flowing_water`. Use `in_tag` with `minecraft:water` or `minecraft:lava` to match both.

A type not in this table, or an `and`/`or` with such a child, makes the fluid condition unreadable, and the block condition around it fails as described [above](#when-a-block-condition-cannot-be-read). `always_active` is an entity condition and does not work here; leave `fluid_condition` out to mean any fluid.

**Example: lava, still or flowing**
```json
{ "type": "neoorigins:fluid",
  "fluid_condition": { "type": "neoorigins:in_tag", "tag": "minecraft:lava" } }
```

**Example: any fluid except water**
```json
{ "type": "neoorigins:fluid",
  "fluid_condition": { "type": "neoorigins:and", "conditions": [
    { "type": "neoorigins:empty", "inverted": true },
    { "type": "neoorigins:in_tag", "tag": "minecraft:water", "inverted": true }
  ] } }
```
