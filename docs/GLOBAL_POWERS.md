---
title: Global Power Sets
parent: "Origins & Content"
nav_order: 6
---

# Global Power Sets

Global power sets grant a bundle of powers to entities **without an origin
assignment**. This is NeoOrigins' port of Apoli's `apoli:global` ("Global Power
Set") feature, and the authored JSON uses the same shape Apoli uses.

Authored at `data/<ns>/global_powers/<id>.json`; loaded by
`GlobalPowerSetDataManager` after the player-origin / layer / mob-origin reload
pipeline (it only needs powers, which load earlier).

> 📖 See [`POWER_TYPES.md`](POWER_TYPES.md) for the power list. Powers that aren't
> mob-applicable are silently skipped when a global set targets a mob, but still
> apply to players.

## File shape

```json
{
  "entity_types": ["minecraft:player", "#minecraft:skeletons"],
  "powers": ["neoorigins_custom:night_vision", "neoorigins_custom:slow_fall"],
  "order": 0
}
```

`id` is **injected from the file path**; do not write it in the JSON. (Same
convention as player and mob origins.)

## Top-level fields

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `entity_types` | string array | no | all entities | Entity ids and/or entity-type tag refs the set targets (see below). Absent or empty = every player **and** every mob. |
| `powers` | string array | no | `[]` | Power ids to grant. Unknown ids are skipped (a `[global-power]` warning is logged on the player path; the mob path skips them silently). |
| `order` | int | no | `0` | Apply ordering across sets: **lower applies first**. |

**`entity_types` matching**: the list may **mix** literal entity ids
(`"minecraft:creeper"`) and entity-type **tag refs** (`"#minecraft:skeletons"`)
in the same array. Each entry is matched individually: a leading `#` makes it a
tag, anything else is a literal id. Players are matched by the literal id
`minecraft:player` (or a tag the player type belongs to), or by an absent
`entity_types`.

**`order` semantics**: powers referenced by multiple sets are granted once, in
the order the first referencing set produces them (sets ordered by `order`, then
by id; powers in declaration order within each set).

## Who gets the powers, and when

- **Players** receive matching powers on login and datapack sync (`/reload`).
  Each power uses the same dynamic grant as [actions](actions/effects.md#neooriginsgrant_power)
  and [power commands](COMMANDS.md#power-commands-for-datapacks). It survives respawn.
  Once the last matching set drops a power, the next sync or login clears
  that shared grant, even if an action also granted it. An origin or
  [Java addon](JAVA_API.md#granting-powers-at-runtime) can still keep the effect active.
- **Mobs**: matching, **mob-applicable** powers are applied at spawn
  (`FinalizeSpawnEvent`), the same hook mob origins use. This runs once per fresh
  spawn: mobs already in the world (including ones loaded back from disk) are
  **not** re-processed, and `/reload` does not update them. Datapack changes reach
  mobs spawned afterwards.

## Examples

Grant night vision to **every** entity (no `entity_types`):

```json
{ "powers": ["neoorigins_custom:always_night_vision"] }
```

Give all skeletons a custom power, and apply it before lower-priority sets:

```json
{
  "entity_types": ["#minecraft:skeletons"],
  "powers": ["neoorigins_custom:brittle_bones"],
  "order": -10
}
```

Players-only buff:

```json
{
  "entity_types": ["minecraft:player"],
  "powers": ["neoorigins_custom:starter_kit"]
}
```
