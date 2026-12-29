---
title: Mob Origins
parent: "Origins & Content"
nav_order: 5
---

# Mob Origins

A mob origin gives a living mob a set of powers. You can assign one by command, attach it to a spawn egg or roll for it when the mob spawns. [Classic mode](CONTENT_CONFIG.md#classic-mode) changes the available player origins and classes. Mob origins remain available.

## File shape

Save the following as `data/example/origins/mob_origins/guard.json`. Its path gives it the ID `example:guard`. The loader supplies the `id` field.

```json
{
  "name": { "text": "Village guard" },
  "description": { "text": "A wolf with a persistent speed effect." },
  "icon": "minecraft:bone",
  "target": { "entity_type": "minecraft:wolf" },
  "powers": ["example:guard_speed"],
  "spawn_rules": {
    "weight": 0.25,
    "spawn_reasons": ["natural"]
  }
}
```

Save the power as `data/example/origins/powers/guard_speed.json`.

```json
{
  "type": "neoorigins:persistent_effect",
  "effects": [
    { "effect": "minecraft:speed", "amplifier": 0 }
  ]
}
```

[Reload the pack](guides/testing.md#hot-reload) in a test world. Run `/neoorigins mob egg example:guard`, use the egg, then inspect the nearest wolf with `/neoorigins mob get @e[type=minecraft:wolf,sort=nearest,limit=1]`. The egg tests assignment directly. To test the 25% roll, observe naturally spawned wolves separately.

## Top-level fields

| Field | What the loader uses |
|---|---|
| `name` | Required text or component. |
| `target` | Required. Choose one of the three forms below. |
| `description`, `icon` | Optional description and item icon. |
| `powers` | A list of power IDs. Missing or player-only powers are skipped. |
| `spawn_rules` | Optional. The default weight is zero, so only explicit assignments such as eggs and commands apply. |
| `drops` | Optional changes to the mob's loot. |
| `hidden` | Stored flag, default `false`. It does not prevent assignment. |

### Choose one target

| Match | Value of `target` |
|---|---|
| One entity type | `{"entity_type":"minecraft:zombie"}` |
| An entity-type tag | `{"entity_tag":"minecraft:undead"}` |
| A nonempty list of types | `{"entity_types":["minecraft:zombie","minecraft:husk"]}` |

Use lowercase IDs. The editors accept `#minecraft:undead` in the tag field and write `minecraft:undead` to JSON. Keep the other target fields empty. The in-game creator checks the target before saving, and the web editor checks it before exporting.

### Spawn rules

The server tries matching origins in ID order. The first successful roll wins. A mob receives at most one origin per spawn.

- `weight` is a probability per eligible spawn. A value of `0` skips the roll and `1` guarantees success if the candidate is reached. Two matching origins with weight `0.5` have overall chances of 50% and 25% in that order.
- `spawn_reasons` limits the causes of spawning. An empty list allows any reason. Both version lines support `natural`, `spawner` and `trial_spawner`. Use `spawn_egg` on 1.21.1 or `spawn_item_use` on 26.x. NeoOrigins 3.0.1 reads either spelling. Only 26.x offers `load` and `dimension_travel`. The [web editor](guides/editors.md#edit-a-mob-origin) uses your selected target.
- `y_range` and `light_range` take an integer or an inclusive range such as `{"min":0,"max":7}`. Light means block light at the spawn position.
- `time_of_day` accepts `any` (default), `day` or `night`.
- `location` checks `dimension`, `biome`, `biome_tag`, `biomes`, `structure` and `structure_tag`. Use `y_range` for height. The mob roll ignores location fields for height, sky access, water surfaces and ocean floors.
- `mutex_group` records a group on assignment. The current roll stops at the first success even without a group. The loader retains `replace` for compatibility and the spawn roll ignores it.

### Drops

Set `drops.mode` to `additive` (default) to keep vanilla loot or `replace` to clear it. For example, this `drops` object gives a 10% chance of one or two extra bones.

```json
{
  "mode": "additive",
  "strategy": "independent_chance",
  "entries": [
    { "item": "minecraft:bone", "count": { "min": 1, "max": 2 }, "chance": 0.1 }
  ]
}
```

Each entry requires an `item`. The default `count` is one. With `independent_chance`, each entry rolls `rolls` times (default one) at its own `chance` (default `1`). With `weighted_pool`, set `pool_rolls` above its default of zero. Each pick uses the relative entry weights (default one).

The global loot modifier needs its registration files. The in-game creator writes them to the world's `neoorigins_custom` pack on save. For manually installed packs with drops, the server generates them at startup. Run `/reload` after generation before testing drops.

## The `neoorigins:mob_behavior` power

Use [mob_behavior](powers/mobs.md#neooriginsmob_behavior) to add targeting goals. For example, a mob with this power can choose players who are sprinting.

```json
{
  "type": "neoorigins:mob_behavior",
  "aggression": "conditional",
  "hostile_when": [{ "type": "neoorigins:sprinting" }],
  "retaliate": false
}
```

| Field | Default | Effect |
|---|---|---|
| `aggression` | `neutral` | `neutral` adds no proactive targeting. `hostile` seeks matching targets. `conditional` checks `hostile_when`. The mob keeps its existing AI. |
| `hostile_when` | Empty | One entity condition or a list. All checks run on the prospective player. Non-player targets cannot satisfy a nonempty list. |
| `target_type` | Players | An exact entity type ID. |
| `retaliate` | `true` | Adds retaliation to pathfinding mobs, even in neutral mode. |
| `call_for_help` | `false` | Enables ally alerts on the retaliation goal. |
| `anger_linger_ticks` | `200` | Grace period after a condition fails, subject to vanilla target checks. |
| `aggro_range` | `16` | Accepted for compatibility. The current goal uses the mob's normal targeting range. |

## Spawn eggs and commands

Open `/neoorigins mob editor` and enter a valid ID. Choose **Save**, wait for confirmation, then choose **Apply** and wait for the reload to finish. Scroll down **Identity** and choose **Give Spawn Egg**. For a tag or list, choose a matching entity type. Eggs use the current server registry. Unsaved edits and saved changes awaiting reload are unavailable. You can also use `/neoorigins mob egg <origin> [entity_type] [count]`. Using the egg on a spawner marks its future spawns with that origin.

Use [mob commands](COMMANDS.md) with permission level 2 to test an existing mob. `mob apply <targets> <origin>` assigns the origin directly to non-player living entities, bypassing the target and spawn rules. Use `mob get <targets>` to check it and `mob clear <targets>` to remove it.

## Power compatibility

| Power | Behavior on a mob |
|---|---|
| [`neoorigins:persistent_effect`](powers/core.md#neooriginspersistent_effect) | Applies the configured effects with infinite duration on grant and removes them on revoke. Player keybinds and HUD settings have no role here. |
| [`neoorigins:mob_behavior`](#the-neooriginsmob_behavior-power) | Adds the targeting and retaliation goals described above. |
| Addon-defined powers | The type must opt in through `PowerType.appliesToMobs(config)` and implement the relevant mob callbacks. |
| Other built-in player powers | Skipped. A valid power ID alone does not make a player ability run on a mob. |

If the origin ID appears in `mob get` but the effect is missing, check the power file's namespace, the power type and its mob support before changing the spawn probability.
