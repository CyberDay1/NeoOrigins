# NeoOrigins Example Pack

A working datapack that showcases common NeoOrigins 2.0 idioms. Use it as
a reference when building your own pack, or install it as-is for eight
playable origins.

> This pack is **not** exhaustive: it covers the high-traffic power
> types and composition patterns. For the complete catalogue see
> [docs/POWER_TYPES.md](../docs/POWER_TYPES.md) and [docs/API.md](../docs/API.md).

## Installation

Place this folder in `config/originpacks/` under your Minecraft instance.
If you use a ZIP, put `data/` and `assets/` at the root of the archive.

## Origins included

| Origin | Showcases |
|---|---|
| **Pyromancer** | `prevent_action` (fire), `persistent_effect` (night vision), `modify_damage` (in / out), `attribute_modifier` (strength) |
| **Golem** | `attribute_modifier` (armor + speed), `prevent_action` (fall), `effect_immunity`, `no_slowdown`, `scare_entities` |
| **Specter** | `flight`, `elytra_boost`, `phantom_form`, `water_breathing`, `wall_climbing`, `scare_entities`, climbing-gated `prevent_action` |
| **Paladin** | `attribute_modifier` with `equipment_condition` (helmet-gated), `action_on_hit` (self-heal vs undead), `action_on_hit` (apply-effect to target) |
| **Void Knight** | `spawn_location` to a specific structure (End City on pick + bed-less respawn), `attribute_modifier` with `location_condition` (End-only armor) |
| **Netherborn** | `spawn_location` to the Nether with a structure filter (fortress), **stacked `starting_equipment` powers** (Fire Aspect sword + 8 porkchops), `condition_passive` biome aura |
| **Tidecaller** | `spawn_location` with `biome_tag` + `allow_ocean_floor`, `starting_equipment` (Loyalty trident), `condition_passive` water aura |
| **Hearth Keeper** | Pure `starting_equipment` showcase: three stacked grants (bread, seeds, saplings) with no custom spawn, plus `crop_growth_accelerator` |

## Spawn-location + starting-equipment patterns

Three origins demonstrate the origin-level spawn override and the
starting-equipment power:

### Origin-level `spawn_location`

Place `spawn_location` on the origin. It runs when the initial picker is complete and on respawn without a bed or anchor. In the target dimension, `structure_tag` takes precedence over `structure`. Either one bypasses the biome search. Otherwise any match on `biome`, `biome_tag` or `biomes` qualifies. Height and sky fields alone do not start a search.

On land `can_see_sky: true` requires open sky. With `false`, both exposed and covered sites qualify. See [spawn placement](../docs/PACK_FORMAT.md#spawn-location) for the defaults.

```json
{
  "name": "origins.examplepack.netherborn.name",
  "icon": "minecraft:netherrack",
  "impact": "medium",
  "powers": [ "examplepack:netherborn_starting_sword" ],
  "spawn_location": {
    "dimension": "minecraft:the_nether",
    "structure": "minecraft:fortress"
  }
}
```

| Field | Purpose |
|---|---|
| `dimension` | Dimension ID, e.g. `"minecraft:the_nether"`, `"minecraft:the_end"` |
| `biome` | Specific biome ID |
| `biome_tag` | Biome tag (matches any biome carrying the tag) |
| `structure` | Structure ID: teleport to the nearest matching structure |
| `structure_tag` | Structure tag |
| `allow_water_surface` | If true, counts the water surface as valid spawn ground |
| `allow_ocean_floor` | If true, spawns on the ocean floor (Tidecaller uses this) |

See `void_knight.json`, `netherborn.json`, `tidecaller.json` for three
shapes of this field.

### `starting_equipment` power

Use `item` for one stack or `stacks` for an ordered bundle. A nonempty bundle takes precedence over the single item. A successful bundle shares one `grant_id`. Give separately tracked items distinct power IDs and distinct `grant_id` values so a rejoin or another pick cannot duplicate the grant.

```json
{
  "type": "neoorigins:starting_equipment",
  "grant_id": "examplepack:netherborn_starting_sword",
  "item": "minecraft:stone_sword",
  "count": 1,
  "enchantments": [
    { "id": "minecraft:fire_aspect", "level": 1 }
  ]
}
```

Confirm a new Netherborn receives one stone sword with Fire Aspect I. Rejoining should leave the count at one. Correcting the JSON does not repeat an already recorded grant.

Hearth Keeper stacks three of these (bread × 8, wheat seeds × 16, oak
saplings × 4) to give the player a small traveling kit at spawn. Items
are granted only when the picker **commits**: a rolled-back or
cancelled origin pick doesn't consume the grant.

## File layout

```
example-pack/
  pack.mcmeta
  data/examplepack/origins/
    origins/         pyromancer.json, golem.json, specter.json, paladin.json,
                     void_knight.json, netherborn.json, tidecaller.json, hearth_keeper.json
    powers/          one file per power (~40)
    origin_layers/   examplepack.json   (adds all eight to a separate tab)
  assets/examplepack/lang/
    en_us.json       all display names and descriptions
```

## Notes

- Prefer `neoorigins:*` for new actions and conditions. The pack also contains
  compatibility examples, including older power IDs such as `night_vision`
  and `status_effect`. See [the migration guide](../docs/MIGRATION.md).
- Specter grants only `specter_conditional_fall` for fall protection. Its
  `power_condition` checks `neoorigins:climbing` at the time of the fall.
  A separate unconditional grant would protect the player on every landing.
- Display text lives in `assets/examplepack/lang/en_us.json` using the
  `power.<namespace>.<power_id>.name` convention. Power JSONs reference
  those keys via `name` / `description` fields.
- See [docs/COOKBOOK.md](../docs/COOKBOOK.md) for recipe-oriented patterns,
  [docs/POWER_TYPES.md](../docs/POWER_TYPES.md) for the full field
  reference, and [docs/API.md](../docs/API.md) for the flat verb index.
