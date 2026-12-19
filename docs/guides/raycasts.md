---
title: Aim an ability with a raycast
parent: Guides
nav_order: 5.5
permalink: /guides/raycasts
---

# Aim an ability with a raycast

Use a [raycast condition](../conditions/entity.md#neooriginsraycast) to decide whether an ability can start. Use a [raycast action](../actions/targeted.md#neooriginsraycast) to do something at the hit. Each performs its own trace. The condition does not pass its target to the action.

The examples below are complete power files. Put one in `data/mypack/origins/powers/`, list its ID in a test origin's `powers` array and bind the assigned skill. The [starter pack](getting-started.md) shows the file layout. Use a test world where you have permission to build.

## Place a block on the face you hit

Save as `glass_tip.json` and add `mypack:glass_tip` to the origin. Aim at the side of a stone block with air next to it. The stone should remain and glass should appear beside it.

```json
{
  "type": "neoorigins:active_ability",
  "cooldown_ticks": 20,
  "condition": {
    "type": "neoorigins:raycast",
    "distance": 12,
    "shape_type": "outline"
  },
  "entity_action": {
    "type": "neoorigins:raycast",
    "distance": 12,
    "shape_type": "outline",
    "block": true,
    "entity": false,
    "stop_at_hit": true,
    "command_along_ray": "particle minecraft:flame ~ ~ ~",
    "command_step": 0.5,
    "block_action": {
      "type": "origins:add_block",
      "block": "minecraft:glass"
    }
  }
}
```

- Aim into empty sky. The condition fails, so the ability spends no cooldown. A block hit alone does not guarantee placement. An occupied destination or a protection rule can still prevent the change after the ability starts.
- Aim at the top or bottom face. [`add_block`](../actions/effects.md#neooriginsadd_block) uses the adjacent position and needs a hit face. [`set_block`](../actions/effects.md#neooriginsset_block) changes the hit position itself.
- For a volume of blocks, use [`replaceable` with an inverted fluid check](../conditions/block.md#neooriginsreplaceable) on each candidate. The older spelling `replacable` still works. Use `set_block` for each accepted position.

## Check the nearest living target

Save as `zombie_signal.json` and add `mypack:zombie_signal`. With a zombie in view, the player hears a chime. Looking at a nearer cow or a solid wall in front of the zombie should leave the skill ready.

```json
{
  "type": "neoorigins:active_ability",
  "cooldown_ticks": 40,
  "condition": {
    "type": "neoorigins:raycast",
    "distance": 12,
    "block": false,
    "entity": true,
    "bientity_condition": {
      "type": "neoorigins:target_condition",
      "condition": {
        "type": "neoorigins:entity_type",
        "entity_type": "minecraft:zombie"
      }
    }
  },
  "entity_action": {
    "type": "neoorigins:play_sound",
    "sound": "minecraft:block.note_block.chime"
  }
}
```

Both flags are required for an entity-only **condition**. An unsupported filter fails the check. To require a previous mark as well, combine the type test with [`in_set` on the target](../conditions/entity.md#neooriginsraycast). The set belongs to the caster. When the target's membership expires, it stops matching.

## Check an old pack

| Existing JSON | Behavior in 3.0.1 |
|---|---|
| Condition with neither flag | Checks blocks only. |
| Condition with just `"entity": true` or just `"block": false` | Still fails. Add both flags to check a living target. |
| Condition with both entity-only flags | Can now pass. Check any inverted conditions and costs that previously depended on a miss. |
| `origins:raycast`, `apoli:raycast`, `apace:raycast` or `apugli:raycast` without `stop_at_hit` | Stops at the nearest enabled hit. Keep `"block": true` if a wall should shield an entity. |
| `neoorigins:raycast` without `stop_at_hit` | Keeps its full trail and entity priority. |
| Any raycast action with `"stop_at_hit": false` | Runs all trail steps before targeting. Use this for older packs that rely on full range or entity priority. |
| Any raycast action with `"stop_at_hit": true` | The nearest enabled hit limits both the trail and the action. A miss still runs the full trail. |
| Direct `origins:damage` in a raycast `bientity_action` | Damages the hit entity and credits the caster, including inside `origins:and`. For intentional self-damage, wrap it in `origins:actor_action`. See the [damage and fire example](../actions/targeted.md#neooriginsraycast). |
| Imported `add_block` or `replaceable` | Can now act on valid targets. Check the placement and protection rules before deploying. |

For example, a 20-block ray with `"command_step": 0.05` runs up to 400 commands. With `"block": true` and a wall four blocks away, an imported raycast runs 80 commands. Put `"stop_at_hit": false` beside `command_step` to run all 400. The resource cost in `before_action` runs once per cast. The chance of placing a block has no effect on how far the trail travels.

For a particle exactly at the impact, use `command_at_hit`. The trail ends on the last whole `command_step` within the hit distance, which may fall short of the impact.
