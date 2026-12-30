---
title: "Entity conditions"
parent: "Conditions"
grand_parent: "DSL Reference"
nav_order: 2
permalink: /conditions/entity
---

# Entity conditions

Conditions on an entity, usually the player: environment, state, equipment, resources and powers.

These evaluate against a single entity, usually the power's owning player.

## `neoorigins:sneaking`

True while shift is held. No fields.

## `neoorigins:sprinting`

True while sprinting. No fields.

## `neoorigins:on_ground`

True while standing on a block. No fields.

## `neoorigins:in_water`

True while touching water. No fields.

## `neoorigins:swimming`

True while the swim animation is active. No fields.

## `neoorigins:submerged_in_water`

True while the eye position is inside water. No fields.

## `neoorigins:fall_flying`

True while the player is gliding with an elytra or a power. Takes no fields. See [`stop_fall_flying`](../actions/effects.md#neooriginsstop_fall_flying) for a swooping attack that ends the glide.

## `neoorigins:invisible`

True while the invisible flag is set. No fields.

## `neoorigins:moving`

True when the player moves horizontally, including walking reported by the client and motion applied by the server. Vertical motion alone does not count. No fields.

## `neoorigins:in_rain`

True when rain falls on the entity (server-side only); returns false while mounted. This is vanilla's own rule for a mob getting wet: rain reaches either its feet block or the block at the top of its hitbox, so a player wading or standing on soul sand, mud or a honey block is rained on. An umbrella held in either hand or worn in a Curios slot blocks the rain entirely (mirroring `exposed_to_sun`), so rain/water-damage origins like Wet Fur and True Hydrophobia stop hurting while you carry one. See [Umbrella items](#umbrella-items) for what counts as an umbrella.

> **1.21.1 vs 26.x:** umbrellas worn in Accessories (Wisp Forest) slots are detected on 1.21.1 only; 26.x checks the hands and Curios slots.

## `neoorigins:daytime`

True for in-game times 0–12999. No fields.

## `neoorigins:exposed_to_sky`

True when the sky is visible from the entity's block position (server-side only).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `at` | string | no | `"feet"` | Which block to test: `"feet"` (the entity's block position) or `"eyes"` (the block holding its eyes). Any other value reads `"feet"`. |

"Visible" means full sky light reaches the block, so the feet block reads false whenever that block itself dims the light, even under open sky: wading in water, standing in a waterlogged block, cobweb or powder snow, or standing on soul sand, mud or a honey block (their low top puts the feet inside the block). `"eyes"` tests the block vanilla checks when undead burn in daylight. Eye height follows pose (lower while sneaking, close to the feet while swimming or crawling) and size changes from `size_scaling` or Pehkui. A very small entity's eyes can sit in the same block as its feet, and then `"eyes"` gives the same answer as `"feet"`.

**Example: the head is out in the open, even while wading**
```json
{ "type": "neoorigins:exposed_to_sky", "at": "eyes" }
```

## `neoorigins:exposed_to_sun`

True during daytime (time 0 to 11999) when the sky is visible from the entity's eye block and no rain is falling anywhere in the world (server-side only); returns false while mounted, in water or in powder snow. The eye block and the water and powder snow rule are vanilla's own sunburn check for undead, so standing on soul sand, mud or a honey block (whose low top puts the feet inside the block) gives no shade. Includes helmet protection (damageable helmets absorb the burn at the cost of durability). Helmets that are innately fire/lava resistant, meaning anything carrying the `minecraft:damage_resistant` component covering fire damage (in vanilla, netherite alone), shade the player without losing any durability; unbreakable helmets already did. Helmets in the `neoorigins:sun_permeable` item tag (open/mesh helmets, `minecraft:chainmail_helmet` by default) do **not** shade the player; add modded see-through helmets to that tag via a datapack. Helmet protection as a whole can be disabled with the `[sun_damage] helmet_protection` config. An umbrella held in either hand or worn in a Curios slot blocks sun damage entirely, and is checked before helmets, so it costs no helmet durability.

> **1.21.1 vs 26.x:** a fire-resistant helmet is one with the `minecraft:fire_resistant` component on 1.21.1 and one with `minecraft:damage_resistant` covering fire on 26.x (netherite in vanilla on both). Umbrellas in Accessories slots are detected on 1.21.1 only.

### Umbrella items

Both weather-damage conditions — `exposed_to_sun` and `in_rain` — share one umbrella check, so a single umbrella shields the holder from sun and rain alike. It is found in the main hand, the off hand, or any Curios slot.

An item counts as an umbrella if either of these holds:

- It belongs to the `neoorigins:umbrellas` item tag. NeoOrigins already adds `artifacts:umbrella` when Artifacts is installed.
- **Vampires Need Umbrellas** is installed and the item comes from the `vampiresneedumbrellas` namespace. The whole namespace is accepted, so items from that mod need no tag entry.

To add your own parasol, create `data/neoorigins/tags/item/umbrellas.json`
inside your datapack. The tag belongs to `neoorigins` even when your item
belongs to `mypack`. Use `"replace": false` to keep other packs' umbrellas.

```json
{ "replace": false, "values": ["mypack:parasol"] }
```

For an optional mod, use `{ "id": "mypack:parasol", "required": false }`
as the entry in `values`. Hold the item in either hand to block both
`exposed_to_sun` and `in_rain`.

## `neoorigins:on_fire` (alias `neoorigins:fire`)

True while the entity is on fire. No fields.

**This is always false on a fire-immune origin.** A `prevent_action` power with `action: fire` clears the burning timer every tick, so the flame overlay does not flicker while the player stands in lava, and `on_fire` reads that same timer. Gating a power on `on_fire` inside an origin that also prevents fire therefore never triggers, and does so silently. To key off "while burning" on such an origin, use something the immunity does not erase: `in_lava`, a `dimension` check for the Nether, or a `modify_damage` power that sees the fire damage before it is cancelled.

## `neoorigins:passenger` (alias `neoorigins:riding`)

True while the entity is a passenger of something. No fields.

## `neoorigins:using_item`

True while the entity is actively using an item (eating, drawing bow, etc.).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `item_condition` | item condition | no | any item | Tested on the item being used |

## `neoorigins:using_effective_tool`

True while the player is part-way through breaking a block **and** the item in
their hand is the correct tool for that block's drops. No fields.

Note the first half: this is false whenever the player is not actually mid-break,
so it cannot be used to ask "is there a pickaxe in hand" — it asks whether the
swing currently in progress is a productive one. Blocks that need no particular
tool count as effective, matching vanilla's own harvest check.

Server-side only, so a client-side visual gated on it never sees it turn true.

## `neoorigins:ticking`

True unless the entity has been removed. No fields.

## `neoorigins:exists`

True when the entity is non-null and not removed. No fields.

## `neoorigins:living`

True when `isAlive()` returns true. No fields.

## `neoorigins:tamed`

True when the entity is a tamed pet. No fields. Apoli's `origins:tamed`. A player is never tamed, so this is meant for a mob, for example inside a [`target_condition`](meta.md#neooriginstarget_condition) or an `area_of_effect` `entity_condition`.

Tamables and horses use their tame flag, so a skeleton-trap horse counts even with no owner. Other modded mobs that implement vanilla's `OwnableEntity` count when they have an owner, and NeoOrigins [`tame_mob`](../powers/mobs.md#neooriginstame_mob) pets always count. To ask whose pet it is, use the bientity [`owner`](context.md#neooriginsowner).

## `neoorigins:always_active`

Unconditionally true. No fields. Apoli-format packs use it as an explicit "no gate" marker on `action_over_time` and `conditional` wrappers, where omitting `condition` entirely would be ambiguous. Equivalent to `{ "type": "neoorigins:constant", "value": true }`. The universal `inverted` flag still applies, so `{ "type": "neoorigins:always_active", "inverted": true }` is always false.

## `neoorigins:creative_flying`

True when creative flight is engaged. No fields.

## `neoorigins:creative_mode`

True when the player is in creative or spectator gamemode. No fields. Apoli-derivative packs (Medieval Origins Revival etc.) use this to gate resource drains so they don't run for creative players; `medievalorigins:creative_mode` dispatches here via the namespace fallback.

## `neoorigins:block_collision`

True when the entity's bounding box, shifted by `offset_x`/`offset_y`/`offset_z`, intersects at least one matching block. Apoli semantics: the offsets are multipliers of the box's **own dimensions** (X and Z scale by the entity's width, Y by its height), so `"offset_x": 0.01` nudges the box 1% of the entity's width. With a `block_condition`, at least one intersected block must match it; without one, any block with a real collision shape counts.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `offset_x` | float | no | `0.0` | Box X shift as a multiple of the entity's width |
| `offset_y` | float | no | `0.0` | Box Y shift as a multiple of the entity's height |
| `offset_z` | float | no | `0.0` | Box Z shift as a multiple of the entity's width |
| `block_condition` | [block condition](block.md) | no | any collidable block | Block filter; supports `block`/`id`, `in_tag`, `fluid`, `light_level`, `exposed_to_sky`, `movement_blocking`, `replaceable`, `active_beacon` (a lit beacon), `bonemealable`, `and`/`or` (aliases `all_of`/`any_of`), `block_state`, `height`, `adjacent`, and the `offset` wrapper. `inverted` is honoured on every node |

Unlike the other block-testing conditions, a `block_collision` block condition fails **open**: a node it cannot read (an unknown type, `offset` without `condition`, `adjacent` without `adjacent_condition`, `block_state` without `property`) matches every block, and is reported in the `[CompatB] Compatibility summary`. A node of any other type (or none) that carries `block`/`id` or `tag` is read as a block or tag test, and `tag` here takes no leading `#`.

**Example: touching an iron-tagged block on either side**
```json
{
  "type": "neoorigins:block_collision",
  "offset_x": 0.01,
  "block_condition": { "type": "neoorigins:in_tag", "tag": "fairy:iron" }
}
```

## `neoorigins:collided_horizontally`

True when the entity ran into a wall this tick: a thin wrapper over vanilla `Entity.horizontalCollision`, mirroring Apoli's condition of the same name. Used by conditioned climbing powers (e.g. Origins++) that should only engage while the player is pressed against a surface.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| (no fields) | — | — | — | Marker condition. |

## `neoorigins:replacable` (alias `neoorigins:replaceable`)

True when the block at the entity's block position is replaceable (air, short grass, snow layers, etc.; vanilla `canBeReplaced()`). Apoli-parity condition; the misspelled `replacable` is the canonical Apoli name, and the corrected `replaceable` spelling is accepted as a synonym. No fields.

**Example:**
```json
{ "type": "neoorigins:replacable" }
```

## `neoorigins:health`

Numeric comparison against current health.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0.0` | Health threshold |

## `neoorigins:relative_health`

Numeric comparison against `health / maxHealth` (0.0–1.0).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0.0` | Ratio threshold |

## `neoorigins:food_level` (alias `neoorigins:food`)

Numeric comparison against food level (0–20).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0.0` | Hunger threshold |

## `neoorigins:saturation_level`

Numeric comparison against the player's food saturation level.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0.0` | Saturation threshold |

**Example:**
```json
{ "type": "neoorigins:saturation_level", "comparison": "<", "compare_to": 2.0 }
```

## `neoorigins:fall_distance`

Numeric comparison against the entity's `fallDistance` field.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0.0` | Distance in blocks |

## `neoorigins:height`

Numeric comparison against the entity's Y coordinate.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0.0` | World Y threshold |

## `neoorigins:distance_from_coordinates`

Numeric comparison against the entity's distance from a reference point (`world_origin` at 0,0,0 or `world_spawn`), with selectable distance metric and per-axis exclusion.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `"=="` | Comparison operator |
| `compare_to` | number | no | `0.0` | Distance threshold (required in practice) |
| `reference` | string | no | `"world_origin"` | Reference point: `world_origin` (0,0,0) or `world_spawn` |
| `offset` | object | no | — | Per-axis `{x,y,z}` offset added to the reference point |
| `shape` | string | no | `"cube"` | Distance metric: `cube` (Chebyshev), `star` (Manhattan), `sphere` (Euclidean) |
| `ignore_x` | bool | no | `false` | Exclude the X axis from the distance |
| `ignore_y` | bool | no | `false` | Exclude the Y axis from the distance |
| `ignore_z` | bool | no | `false` | Exclude the Z axis from the distance |
| `result_on_the_wrong_dimension` | number | no | — | Distance value substituted when the entity is outside the overworld, the dimension of both reference points (absent → use real distance) |

**Example: within 100 blocks of world spawn (horizontal only)**
```json
{ "type": "neoorigins:distance_from_coordinates",
  "reference": "world_spawn",
  "shape": "sphere",
  "ignore_y": true,
  "comparison": "<=",
  "compare_to": 100 }
```

## `neoorigins:armor_value`

Numeric comparison against the entity's armor value.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0.0` | Armor points |

## `neoorigins:amount`

Generic numeric wrapper. **Standalone fallback compares against current health**: context-dependent, retained for pack compatibility.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0.0` | Threshold |

## `neoorigins:xp_level`

Numeric comparison against `experienceLevel`. Also registered as `neoorigins:xp_levels` (same fields, same behavior; both are canonical types, not aliases).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | int | no | `0` | Level threshold |

## `neoorigins:xp_levels`

Numeric comparison against the entity's experience level. A synonym of [`neoorigins:xp_level`](#neooriginsxp_level) (same fields, same behaviour; both are canonical types).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | int | no | `0` | Experience-level threshold |

**Example:**
```json
{ "type": "neoorigins:xp_levels", "comparison": ">=", "compare_to": 30 }
```

## `neoorigins:xp_points`

Numeric comparison against `totalExperience`.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | int | no | `0` | Points threshold |

## `neoorigins:air`

Numeric comparison against the entity's air supply (0–300; full air is 300, drowning starts at 0).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0.0` | Air-supply threshold (0–300) |

**Example:**
```json
{ "type": "neoorigins:air", "comparison": "<", "compare_to": 60 }
```

## `neoorigins:dimension`

Checks current dimension ID.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `dimension` | resource location | no | — | e.g. `"minecraft:overworld"`; always-true when absent |

## `neoorigins:biome`

Checks biome at the entity's block position. Precedence: `biome` > `tag`/`biome_tag` > `condition`.

> **1.21.1 vs 26.x:** on 26.x the height adjustment behind `precipitation` uses the level's own sea level (snow starts at sea level + 17). On 1.21.1 vanilla uses a fixed y 80, so a dimension that raises its sea level can answer differently there.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `biome` | resource location | no | — | Exact biome ID |
| `tag` | resource location | no | — | Biome tag (used when `biome` absent) |
| `biome_tag` | resource location | no | — | Synonym for `tag` (used by several built-in JSONs) |
| `condition` | object | no | — | Nested biome sub-condition (used when no ID/tag present) |

Always-true when none of the fields are present.

### Nested `condition`: the biome sub-grammar

The `condition` field takes its own small grammar, distinct from the entity-condition grammar above: everything in it describes the **biome** at the entity's block position, not the entity. In particular `in_tag` here means "the biome is in this biome tag", not "the entity is of a type in this entity-type tag".

| Sub-type | Fields | Description |
|---|---|---|
| `and` / `all_of` | `conditions` (array or single object) | True when every child is true |
| `or` / `any_of` | `conditions` (array or single object) | True when any child is true |
| `not` | `condition` (object) | Negates one child |
| `constant` | `value` (boolean, default `false`) | Fixed result |
| `biome` | same fields as `neoorigins:biome` | Nested exact-ID or tag check, for use inside an `or`-list |
| `in_tag` | `tag` (resource location, required) | Biome is in this biome tag |
| `temperature` | `comparison`, `compare_to` | Compares the biome's base temperature |
| `precipitation` | `precipitation`: `"none"` / `"rain"` / `"snow"` (required) | What falls at this **position** |
| `high_humidity` | — | Biome downfall is above `0.85` |

Every sub-type also accepts `inverted` (boolean, default `false`), which negates its result.

> `precipitation` is resolved per-block, not per-biome: the same biome rains at sea level and snows on the peaks, and that is what Apoli does. The level's own sea level is used, so a datapack dimension that raises it still answers correctly. The `0.85` humidity threshold is Apoli's own, kept verbatim so packs tuned against it still agree.

An unrecognised sub-type logs a warning and **fails closed**: the power will not activate. That is deliberate. A biome-gated power that fires in every biome is a much louder bug than one that never fires, and this grammar is small enough that an unknown verb is a genuine gap rather than a niche we chose not to cover.

**Example:**
```json
{ "type": "neoorigins:biome",
  "condition": { "type": "neoorigins:temperature", "comparison": "<", "compare_to": 0.15 } }
```

**Example — combinators:**
```json
{ "type": "neoorigins:biome",
  "condition": {
    "type": "neoorigins:or",
    "conditions": [
      { "type": "neoorigins:in_tag", "tag": "minecraft:is_jungle" },
      { "type": "neoorigins:high_humidity" },
      { "type": "neoorigins:precipitation", "precipitation": "snow", "inverted": true }
    ]
  } }
```

## `neoorigins:in_tag`

Checks the biome tag as before. It also recognizes [extra entity type tags](../COMPATIBILITY.md#entity-type-tags-and-powder-snow) granted to the player. In a slot that tests another entity (`target_condition`, an `area_of_effect` `entity_condition`, and similar), `in_tag` is an **entity-type** tag check instead.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `tag` | resource location | no | — | Biome tag ID; always-true when absent |

## `neoorigins:submerged_in`

True while the entity is in a fluid: at its eyes by default, or anywhere in its hitbox with `"at": "feet"`.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `fluid` | string | no | any fluid | Fluid to test; see [Naming a fluid](#naming-a-fluid). Absent: any fluid, modded ones included |
| `at` | string | no | `"eyes"` | `"eyes"` (the fluid at the eye position) or `"feet"` (any fluid in the hitbox, measured up from the feet). Any other value reads `"eyes"` |

`"feet"` is true whenever the fluid comes up past the bottom of the hitbox, so a 2-block-tall player standing in 1-deep fluid passes. It reads the same per-tick fluid scan as `in_water` and `fluid_height`, so it is false in a boat that is not under water. `"eyes"` follows eye height, which drops while sneaking, swimming or resized.

**Example: step out of any fluid onto the bank**
```json
{
  "type": "neoorigins:attribute_modifier",
  "attribute": "minecraft:step_height",
  "condition": { "type": "neoorigins:submerged_in", "at": "feet" },
  "amount": 0.5,
  "operation": "add_value"
}
```

## `neoorigins:fluid_height`

Numeric comparison against how far a fluid comes up the entity, in blocks, measured from the feet.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `fluid` | string | no | any fluid | Fluid to measure; see [Naming a fluid](#naming-a-fluid). Absent: the tallest fluid of any kind, modded ones included |
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0.0` | Height threshold |

<a id="naming-a-fluid"></a>
**Naming a fluid.** `"minecraft:water"` and `"minecraft:lava"` test water and lava. Any other value is matched by fluid, the way the game tracks fluids on an entity. On 26.4 a fluid's still and flowing forms are one fluid, so they count alike, and an id written for an older version names the fluid it flowed from: `"minecraft:flowing_lava"` reads as `"minecraft:lava"`, and a modded `flowing_` id as its fluid. It matches the fluid with that id and every fluid in the fluid tag with that id, since Origins packs name a tag here without a `#`. A `#` prefix (`"#c:honey"`) names the tag alone. A value without a namespace gets `minecraft:`. A value that names no fluid or fluid tag matches nothing, and a value that is not a resource location makes the condition false with a compat warning.

> **1.21.1 vs 26.x:** modded fluids are seen on 1.21.1, 26.3 and 26.4; on 26.1 this needs NeoForge 26.1.2.99 or later and on 26.2 NeoForge 26.2.0.50-beta or later. Older 26.1 and 26.2 builds track only fluids in the `minecraft:water` and `minecraft:lava` tags on the entity, so there both conditions see only those.

## `neoorigins:temperature`

Numeric comparison against the biome's base temperature.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0.0` | Temperature threshold |

## `neoorigins:body_temperature`

Numeric comparison against a player's **[Cold Sweat](https://modrinth.com/mod/cold-sweat)** (`cold_sweat`) temperature reading. Integration condition: gate the power with `"required_mods": ["cold_sweat"]`. When Cold Sweat is absent the condition **fails closed** (always false) and logs a warning.

Distinct from `neoorigins:temperature` above (which reads the biome's base temperature). Cold Sweat's `core` (body) temp runs roughly **−100** (freezing death) … **+100** (burning death), 0 = neutral; `base`/`world` use the ambient scale; resistance/dampening traits sit in a ~0..1 range.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `trait` | enum | no | `core` | Which trait to read: `core`, `base`, `world`, `heat_resistance`, `cold_resistance`, `heat_dampening`, `cold_dampening`, `freezing_point`, `burning_point`, `rate` |
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0` | Threshold the reading is compared against |

**Example: true once the player is dangerously hot**
```json
{ "type": "neoorigins:body_temperature", "trait": "core", "comparison": ">=", "compare_to": 50 }
```

## `neoorigins:light_level`

Numeric comparison against ambient light at the entity's block position. Also registered as `neoorigins:brightness` (same fields, same behavior; both are canonical types, not aliases).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `light_type` | string | no | `"any"` | `"sky"`, `"block"`, or `"any"` |
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | int | no | `0` | Light threshold (0–15) |

Omitting `light_type` (or any value other than `"sky"`/`"block"`) samples the max local brightness, the higher of the sky and block light layers.

## `neoorigins:brightness`

Numeric comparison against ambient light at the entity's block position. A synonym of [`neoorigins:light_level`](#neooriginslight_level) (same fields, same behaviour; both are canonical types).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `light_type` | string | no | `"any"` | Which light layer to sample: `"sky"`, `"block"`, or `"any"` (max local brightness) |
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | int | no | `0` | Light threshold (0–15) |

**Example:**
```json
{ "type": "neoorigins:brightness", "comparison": "<=", "compare_to": 7 }
```

## `neoorigins:time_of_day`

Numeric comparison against `level.getDayTime() % 24000`.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | long | no | `0` | Tick within day |

## `neoorigins:weather`

Checks the current weather state against one of `clear`, `rain`, `raining`, `thunder`, or `thundering`; `rain`/`raining` and `thunder`/`thundering` are synonyms, matched case-insensitively. `clear` means neither raining nor thundering; `rain` means raining but not thundering; `thunder` matches any thunderstorm. **Unusual:** accepts either `"state"` or `"value"`; with both absent the state defaults to `"clear"`.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `state` | string | no | `"clear"` | `"clear"`, `"rain"`/`"raining"`, or `"thunder"`/`"thundering"` (case-insensitive) |
| `value` | string | no | — | Synonym for `state` (read when `state` absent) |

## `neoorigins:moon_phase`

Numeric comparison against the moon phase index 0–7. **Default comparison is `"=="`**.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `"=="` | Comparison operator |
| `compare_to` | int | no | `0` | Phase index |

## `neoorigins:on_block`

True when the entity is on ground and the block directly below matches the nested block condition. When `block_condition` is omitted entirely, the condition is just "standing on any block" (plain `onGround()` check).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `block_condition` | [block condition](block.md) | no | — | Nested block condition (`block`/`id`, `in_tag`, `fluid`, `light_level`, `exposed_to_sky`, `movement_blocking`, `replaceable`, `active_beacon` (a lit beacon), `bonemealable`, `block_state`, `height`, `adjacent`, `offset`, or an `and`/`or` combinator (aliases `all_of`/`any_of`)); absent → on any ground |
| `block_condition.id` | resource location | no | — | Block ID to match (also accepts `block`) |

Every node of `block_condition` honours its own `inverted` flag, at the root and inside `and`/`or`. Inverting `block_condition` negates only the block test: the entity must still be on the ground. An `inverted` on the `on_block` condition itself negates the whole result, ground check included.

## `neoorigins:block`

Block check at the entity's current position: accepts either a nested `block_condition` object or `block`/`id`/`tag` at the top level.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `block_condition` | [block condition](block.md) | no | — | Optional wrapper; the full block-condition grammar (`block`/`id`, `in_tag`, `fluid`, `light_level`, `exposed_to_sky`, `movement_blocking`, `replaceable`, `active_beacon` (a lit beacon), `bonemealable`, `block_state`, `height`, `adjacent`, `offset`, `and`/`or` (aliases `all_of`/`any_of`)). When present, the top-level `block`/`id`/`tag` are ignored |
| `block` / `id` | resource location | no | — | Exact block ID; `block` wins over `id` |
| `tag` | resource location | no | — | Block tag (leading `#` optional); read only when neither `block` nor `id` is set |

**Top-level form:** `{ "type": "neoorigins:block", "tag": "minecraft:logs" }` tests tag membership, and `{ "type": "neoorigins:block", "block": "minecraft:stone" }` tests the exact block. Only `block`, `id` and `tag` are read at the top level. A top-level `inverted` negates the result once.

**Wrapper form:** inside `block_condition`, a node that uses `tag` needs `"type": "neoorigins:in_tag"` or `"type": "neoorigins:block"`; a node with `block`/`id` works with or without a type. The wrapper's `inverted` and the outer condition's `inverted` are separate, and each applies once.

A condition with none of these fields (no `block_condition`, `block`, `id` or `tag`), or an empty `block_condition`, means "any block". A block condition the game cannot read means **no** block — see the note under `neoorigins:in_block_anywhere`.

## `neoorigins:offset`

Tests a [block condition](block.md) at a block shifted by `x`/`y`/`z`. The shift starts from the targeted block when there is one, such as the block just clicked or hit. Otherwise it starts from the player's own block, the one at their feet. The [`offset` action](../actions/meta.md#neooriginsoffset) starts from the same block.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `condition` | [block condition](block.md) | yes | none | Condition tested at the shifted block. False when missing or unreadable |
| `x` | int | no | `0` | X offset in blocks |
| `y` | int | no | `0` | Y offset in blocks |
| `z` | int | no | `0` | Z offset in blocks |

**Example: water directly under the player**
```json
{ "type": "neoorigins:offset", "y": -1,
  "condition": { "type": "neoorigins:block", "block": "minecraft:water" } }
```

## `neoorigins:in_block`

The block occupying the entity's own position must match the nested block condition.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `block_condition` | [block condition](block.md) | no | — | Nested block condition; absent → any block |

## `neoorigins:in_block_anywhere`

Counts every block position the entity's bounding box overlaps whose block matches `block_condition`, then compares that count. Distinct from `in_block`, which samples only the single block at the entity's feet — a crouching entity brushing a cobweb with the edge of its hitbox still counts as "in" it.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `block_condition` | [block condition](block.md) | no | — | Nested block condition; absent → always true (no count is taken) |
| `comparison` | string | no | `">="` | Comparison operator against the count |
| `compare_to` | int | no | `1` | Count to compare against |

### When a block condition cannot be read

This applies to `on_block`, `block`, `in_block` and `in_block_anywhere`, and to `near_block` (where an unreadable `block_condition` matches no block, so only `block`/`blocks`/`tag`/`tags` beside it can still count). If a `block_condition` names a verb this version does not implement, the whole condition matches **nothing** — the power never fires, and its `inverted` twin does not fire either. The same holds when any child of an `and`/`or` cannot be read. It is deliberately not the other way round: a check that silently passes is a check nobody notices is broken. The unreadable verb is named in the `[CompatB] Compatibility summary` block written at pack reload.

`block_collision` is the exception: its `block_condition` goes through a different compiler, where an unreadable node matches **every** block (also reported in the summary).

Every block condition type, and the fluid conditions a `fluid` node takes, is on the [Block conditions](block.md) page.

## `neoorigins:hardness`

Numeric comparison against a block's destroy hardness. **Context-dependent:** inside a raycast `block_action` dispatch it tests the raycast-hit block; otherwise it falls back to the block the entity is looking at (20-block pick). False when no block is found. Used by spell-break-style powers (e.g. Mage `spell_break`).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | number | no | `0.0` | Block hardness threshold |

**Example:**
```json
{ "type": "neoorigins:hardness", "comparison": "<=", "compare_to": 1.5 }
```

## `neoorigins:raycast`

[Try the zombie signal power](../guides/raycasts.md#check-the-nearest-living-target) for a complete example. Existing packs can [compare the flags and defaults](../guides/raycasts.md#check-an-old-pack).

By default, this checks the first block in view against an optional `block_condition`. A miss fails the condition, so an `active_ability` gated by it can skip the cost and cooldown.

To test a living target, set **both** `"entity": true` and `"block": false`. The nearest living target must pass the optional `bientity_condition`. The player casting the ray and spectators are excluded. A closer mob blocks the ray even if it fails the filter. Blocks and fluids still obstruct the ray according to `shape_type` and `fluid_handling`. The default block check does no entity search.

A lone `"entity": true`, a lone `"block": false`, a filter for the wrong mode or an unsupported target filter fails the check. The [raycast action](../actions/targeted.md#neooriginsraycast) retains its own hit and trail settings.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `block` | boolean | no | `true` | Set to `false` for an entity check |
| `entity` | boolean | no | `false` | Enable together with `"block": false` |
| `bientity_condition` | condition | no | any living target | Tests the caster and the nearest target in entity mode |
| `distance` | double | no | `10.0` | How far to trace, in blocks |
| `shape_type` | enum | no | `visual` | Block shape for the trace: `visual`, `outline` or `collider`. `visual` and `collider` pass through crops, saplings, short grass and flowers, and `visual` also through glass, glass panes and iron bars; use `outline` to hit them |
| `fluid_handling` | enum | no | `none` | How fluids are treated: `none` / `source_only` / `any` |
| `block_condition` | [block condition](block.md) | no | any block | Condition on the block the ray hits. Nothing hit within `distance` always fails |

**Check for a marked zombie**

Here `in_set` checks the hit entity's UUID in the caster's `marked` set, including membership expiry. A target can also be checked with `in_set` directly under `bientity_condition`.

```json
{
  "type": "neoorigins:raycast",
  "block": false,
  "entity": true,
  "bientity_condition": {
    "type": "neoorigins:target_condition",
    "condition": {
      "type": "neoorigins:and",
      "conditions": [
        { "type": "neoorigins:in_set", "set": "marked" },
        { "type": "neoorigins:entity_type", "entity_type": "minecraft:zombie" }
      ]
    }
  }
}
```

**Example: bonemeal only something that can grow, and charge only then**
```json
{
  "type": "neoorigins:active_ability",
  "cooldown_ticks": 10,
  "hunger_cost": 4,
  "condition": {
    "type": "neoorigins:raycast",
    "distance": 5.0,
    "shape_type": "outline",
    "block_condition": { "type": "neoorigins:bonemealable" }
  },
  "entity_action": {
    "type": "neoorigins:raycast",
    "distance": 5.0,
    "shape_type": "outline",
    "block_action": { "type": "neoorigins:grow" }
  }
}
```

`neoorigins:bonemealable` is a block condition that is true where bone meal would be accepted right now: the block takes bone meal and is not fully grown. It is the check `grow` makes before it rolls. It cannot see the roll itself: a sapling grows only some of the time, as it does with real bone meal, and an attempt that rolls badly is still charged.

## `neoorigins:entity_group`

True when the entity belongs to a legacy mob group. On a player it reads the groups granted by [`entity_group`](../powers/mobs.md#neooriginsentity_group) powers. On a mob, inside `target_condition` for example, it reads the `minecraft:<group>` entity-type tag.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `group` | string | yes | — | `undead`, `arthropod`, `illager`, `aquatic` or a custom group. `water` is read as `aquatic`. A blank group never matches. |

## `neoorigins:entity_type`

Checks the entity's type against an entity-type ID or a `#tag`. A bare ID means `minecraft:`, so `player` and `minecraft:player` are the same. On the holder, which is always a player, this matches only `minecraft:player` or a tag that contains it. Where the entity under test is another entity (inside [`target_condition`](meta.md#neooriginstarget_condition), an `area_of_effect` `entity_condition` or `entity_action`, `prevent_entity_render`, and similar slots), it tests that entity.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `entity_type` | resource location or `#tag` | no | — | Entity type ID (a bare ID means `minecraft:`), or a `#tag` such as `#minecraft:undead` |
| `type_id` | resource location or `#tag` | no | — | Alias for `entity_type` (read when `entity_type` is absent) |

Always-true when both fields are absent. A malformed ID or tag fails closed with a warning at load; `inverted: true` then makes it true.

## `neoorigins:equipped_item`

Inspects an item in a given equipment slot.

> **1.21.1 vs 26.x:** Accessories (Wisp Forest) slots are read alongside Curios on 1.21.1 only.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `equipment_slot` | string | no | `"mainhand"` | `"head"`, `"chest"`, `"legs"`, `"feet"`, `"offhand"`, `"mainhand"`, or `"accessory"` |
| `slot_type` | string | no | — | Only used when `equipment_slot` is `"accessory"`: narrows to a named accessory/curio slot type (e.g. `ring`, `belt`, `hands`); absent → any accessory slot |
| `item_condition` | object | no | — | Nested condition (see below) |

**Unusual:** `item_condition` has its own internal shape: the full item-condition vocabulary (see [Item conditions](item.md)), including the shorthand forms:
- `{ "id": "minecraft:stick" }` — exact item ID
- `{ "tag": "c:tools/pickaxe" }` — item tag
- `{ "type": "neoorigins:empty" }` — slot is empty (also `apace:empty`)
- `{ "ingredient": { "item": "..." } }` or `{ "ingredient": { "tag": "..." } }` — ingredient-style wrapper

With `item_condition` absent it is a presence check: the slot must hold something.

**Accessory slots:** `"accessory"` inspects worn trinkets from Curios, a soft dependency — without it installed the `accessory` slot matches nothing. When `item_condition` is present it passes if *any* equipped accessory stack matches; absent, it is a presence check (any accessory equipped). `slot_type` narrows the scan to a single named slot: `ring`, `necklace`, `belt` and so on, matched case-insensitively against the Curios slot identifier. The **Accessories** mod (Wisp Forest) is aggregated alongside Curios on 1.21.1, but publishes no build for this Minecraft version.

## `neoorigins:inventory`

Counts inventory contents matching an item condition and compares the count against a threshold. The default comparison (`>` `0`) reads as "has at least one match".

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `inventory_types` | list of string | no | `["inventory"]` | Inventories to scan: `inventory` (the player's main inventory, including hotbar, armor and offhand slots) and/or `ender_chest` |
| `power` | resource location | no | — | Count the items stored by this inventory power instead. `inventory_types` is then ignored. |
| `slot` | string or int | no | every slot | With `power`: count only this slot, written `container.4` or `4`. The first slot is 0. |
| `slots` | list | no | every slot | As `slot`, for several slots. |
| `process_mode` | string | no | `"stacks"` | `"stacks"` counts matching stacks; `"items"` sums their stack counts |
| `item_condition` | item condition | no | any non-empty stack | Per-stack predicate: the full item-condition vocabulary (see [Item conditions](item.md)) |
| `comparison` | string | no | `">"` | Comparison operator against the count |
| `compare_to` | int | no | `0` | Count threshold |

With `power`, the condition is false for a player who does not hold that inventory power. An invalid power ID or slot fails closed with a load warning.

**Example: carrying at least 16 bones in total**
```json
{
  "type": "neoorigins:inventory",
  "process_mode": "items",
  "item_condition": { "type": "neoorigins:ingredient", "item": "minecraft:bone" },
  "comparison": ">=",
  "compare_to": 16
}
```

## `neoorigins:has_ingredient`

True when a stack in the chosen slots is crafted from a given item or tag: some recipe that makes the stack's item has an input that accepts the target. With `depth` above 1 the check also follows the inputs' own recipes, so a chest held with `"item": "minecraft:oak_log", "depth": 2` matches through its planks. Empty slots never match. Unlike the `ingredient` item condition, which tests the stack itself, this tests what the stack is made from.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `item` | resource location | one of `item`/`tag` | — | Item ID to look for among the recipe inputs |
| `tag` | item tag | one of `item`/`tag` | — | Item tag to look for: an input that accepts any item in the tag counts. A leading `#` is optional |
| `slot` | string | no | `"held"` | `"held"` (main hand or offhand), `"hotbar"` (the 9 hotbar slots) or `"inventory"` (every main slot, including the hotbar, plus the offhand; not armor). An unknown value is logged and reads `held` |
| `depth` | int | no | `1` | Recipe levels to follow. `1` checks the stack's own recipe inputs. Clamped to 1 to 8; recipe loops are safe |
| `recipe_types` | list of string | no | `["minecraft:crafting"]` | Recipe type IDs whose recipes count. The default covers shaped, shapeless and every other crafting-table recipe. Unknown IDs are logged and skipped |

Set exactly one of `item` and `tag`. Neither, both, an unknown item, or no known recipe type fails closed with a load warning. Recipes are read from the server's recipe list and cached until the next `/reload`. An ingredient counts by the items it accepts, so a tag or custom ingredient is checked against every item it lists.

**Example: holding anything made with diamonds**
```json
{ "type": "neoorigins:has_ingredient", "item": "minecraft:diamond" }
```

**Example: wood anywhere in the hotbar, two recipe levels deep, including smelted items**
```json
{
  "type": "neoorigins:has_ingredient",
  "tag": "minecraft:logs",
  "slot": "hotbar",
  "depth": 2,
  "recipe_types": ["minecraft:crafting", "minecraft:smelting"]
}
```

## `neoorigins:enchantment`

Checks the max level of a given enchantment across all equipment slots.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `enchantment` | resource location | no | — | Enchantment ID; always-true when absent |
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | int | no | `1` | Level threshold |

## `neoorigins:resource`

Numeric comparison against a named resource power's stored value.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `resource` | resource location | yes | — | Power ID storing the resource |
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | int | no | `0` | Threshold |

A missing or blank `resource` fails closed. Otherwise `resource` is a full namespaced power ID (e.g. `mypack:thorns/resource`), or a pattern containing `*`, which matches any run of characters. A pattern is compared against every resource the player has stored whose key matches (a `/` in the key may also be matched as `_`), and the condition is true when **any** of them passes. While no matching resource has been stored yet, the pattern compares as `0`.

## `neoorigins:resource_level`

Synonym of [`neoorigins:resource`](#neooriginsresource): same factory and fields (`resource`, `comparison`, `compare_to`), accepted so Apoli-format packs using `resource_level` dispatch directly. The same `resource` rules, `*` patterns included, apply.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `resource` | resource location | yes | — | Power ID storing the resource |
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | int | no | `0` | Threshold |

**Example:**
```json
{ "type": "neoorigins:resource_level", "resource": "mypack:mana", "comparison": ">=", "compare_to": 20 }
```

## `neoorigins:power`

True when the player holds the power through an origin at its current tier, a dynamic grant, a global set or a Java addon. As with [`/power has`](../COMMANDS.md#power-commands-for-datapacks), a `multiple` matches if the player holds any of its children. Use `power_active` to check whether a power is active or `power_type` to check its type.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `power` | resource location | yes | — | Power ID to look for; always-false when absent |

**Example:**
```json
{ "type": "neoorigins:power", "power": "mypack:night_vision" }
```

## `neoorigins:power_active`

Whether a named toggle power is currently active (toggled on) on this entity. Works with:

- **`neoorigins:toggle`** powers: resolves the `default` field if the toggle has never been flipped.
- **Native toggle powers**: `wraith_phase`, `flight`, `phantom_form`, and any other power that extends the internal toggle system (skill-key toggled powers).
- **Toggleable passives**: a `persistent_effect`, `condition_passive`, `effect_over_time` or `pose` power with a toggle reads false while switched off (including a `default_off` power that was never switched on). Switched on, it reads like a non-toggle power below.

Use this to gate other powers so they only tick while a specific toggle is on. For example, apply debuffs only while phasing is active, or drain a resource only while flight is toggled on.

For a power that is not a toggle, the condition is true when the player has that power granted and its `power_condition` currently passes (a power that refers back to itself through `power_active` reads false for that evaluation). A `persistent_effect`, `condition_passive` or `effect_over_time` also needs its own `condition` to hold, as in Apoli: a buff whose condition is false is not active. A `condition_passive` or `effect_over_time` with an `else_action` still acts when its `condition` fails, so there the `condition` does not count. A non-toggle ID the player does not have is false.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `power` | resource location | yes | — | Power ID to check (e.g. `"mypack:wraith_phase"`, `"mypack:my_toggle"`); missing → fails closed |

**Wildcard:** a `power` containing `*` is not read as an ID. The text after the last `*` is matched as a suffix against the player's toggle states, and the condition is true when any toggle ending in it is on (e.g. `"*:*_toggle"`). Only toggle states are searched on this path.

```json
{
  "type": "neoorigins:condition_passive",
  "name": "Phasing Hunger",
  "description": "Phasing drains your hunger.",
  "hidden": true,
  "interval": 20,
  "condition": { "type": "neoorigins:power_active", "power": "mypack:wraith_phase" },
  "entity_action": { "type": "neoorigins:exhaust", "amount": 1.0 }
}
```

Combine with `neoorigins:and` to add extra gates:

```json
{
  "condition": {
    "type": "neoorigins:and",
    "conditions": [
      { "type": "neoorigins:power_active", "power": "mypack:wraith_phase" },
      { "type": "neoorigins:near_block", "tag": "mypack:soul-repellent", "radius": 6 }
    ]
  }
}
```

## `neoorigins:power_type`

Whether any power listed by one of the entity's current origins has a matching `type` ID. Dynamically granted powers are not checked.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `power_type` | resource location | yes | — | Power type ID (e.g. `neoorigins:toggle`); missing → fails closed |
| `id` | resource location | no | — | Alias for `power_type` (read when `power_type` is absent) |

Write the full registered type ID, e.g. `neoorigins:toggle`. The value is compared exactly: it is not rewritten from `origins:` to `neoorigins:`, and a bare name without `:` does not resolve to a `neoorigins:` type.

## `neoorigins:origin`

To test a targeted player in a hit, interaction or actor and target pair, put the origin check inside `target_condition`. A missing target or a mob fails the check. The optional `layer` is read from the targeted player.

```json
{
  "type": "neoorigins:target_condition",
  "condition": {
    "type": "neoorigins:origin",
    "origin": "t_origins:t_unicorn"
  }
}
```

True when the player currently has the named origin, optionally scoped to a single layer. Mirrors Apoli's `origins:origin` entity condition. Use it to gate a power or condition on which origin the player is.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `origin` | resource location | yes | — | Origin id the player must currently have (e.g. `neoorigins:merling`). |
| `layer` | resource location | no | any layer | Restrict the match to a single origin layer; omit to match the origin in any layer. |

**Example: only while playing the Merling origin**
```json
{ "type": "neoorigins:origin", "origin": "neoorigins:merling" }
```

## `neoorigins:cooldown`

**Inverted polarity:** true when the named power is **not** on cooldown (i.e. ready to use). Use `"inverted": true` to test "is on cooldown" instead. Always-true when `power` is absent.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `power` | resource location | no | — | Power ID whose cooldown to test; always-true when absent |

**Example:**
```json
{ "type": "neoorigins:cooldown", "power": "mypack:fireball" }
```

## `neoorigins:nbt`

Partial NBT match: true when the entity's saved NBT contains the given SNBT compound. Lists match by containment, so `{Tags:["seer_astral"]}` is true whenever the entity's scoreboard tags (added with `/tag`) include `seer_astral`, whatever else is in the list.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `nbt` | string | no | — | SNBT compound, e.g. `"{Tags:[\"seer_astral\"]}"`; always-true when absent, blank or `{}`. SNBT that does not parse never matches, with a warning at load |

**Example:**
```json
{ "type": "neoorigins:nbt", "nbt": "{Tags:[\"seer_astral\"]}" }
```

## `neoorigins:scoreboard`

Numeric comparison against the player's score on a named objective.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `objective` | string | yes | — | Scoreboard objective name; always-false when absent |
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | int | no | `0` | Score threshold |

## `neoorigins:statistic`

Numeric comparison against one of the player's vanilla statistics, the same numbers the in-game Statistics screen shows.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `statistic` | string or object | yes | — | The stat to read (see below); always-false when absent or unreadable |
| `stat` | string or object | no | — | Alias for `statistic`: the Apoli field name; same two shapes |
| `comparison` | string | no | `">="` | Comparison operator |
| `compare_to` | int | no | `0` | Statistic threshold |

**Two accepted shapes.** A plain id is read as a *custom* stat:

```json
{ "type": "neoorigins:statistic",
  "statistic": "minecraft:time_since_rest",
  "comparison": ">=",
  "compare_to": 24000 }
```

An object selects the stat category explicitly; this is the form upstream Apoli documents, and the only way to reach the non-custom categories:

```json
{ "type": "neoorigins:statistic",
  "stat": { "type": "minecraft:killed", "stat": "minecraft:zombie" },
  "comparison": ">=",
  "compare_to": 100 }
```

**Categories.** `minecraft:custom` (the default), `minecraft:mined`, `minecraft:crafted`, `minecraft:used`, `minecraft:broken`, `minecraft:picked_up`, `minecraft:dropped`, `minecraft:killed`, `minecraft:killed_by`. A modded stat type is accepted too and resolved against the stat-type registry. Ids without a namespace are assumed to be `minecraft:`.

**Fail-closed.** A missing stat field, a malformed id, an unknown `minecraft:` category, or an id that no registry entry backs all evaluate to false and log once: a statistic gate never silently opens. Resolution happens on first evaluation, not at pack load, so stats registered by other mods are still found.

**Example: a debuff that builds up when the player hasn't slept for a full day**
```json
{ "type": "neoorigins:statistic",
  "statistic": "minecraft:time_since_rest",
  "comparison": ">=",
  "compare_to": 24000 }
```

## `neoorigins:command`

Runs an arbitrary server command with suppressed output and compares the value the command returned.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `command` | string | yes | — | Command text; a leading `/` is stripped. Always-false when missing or blank |
| `comparison` | string | no | `">="` | Comparison operator against the command's return value |
| `compare_to` | int | no | `1` | Return-value threshold |

**Unusual:** the command is executed every time the condition is evaluated, at permission level 2. A command that throws, and one whose root is blocked by the command guard, both score as a return value of `0`, which is false under the defaults. Check the cost of any JSON-condition written this way carefully.

**What a command scores.** A plain command scores its own result, or the number of successful runs when it sits behind an `execute` subcommand: `seed` scores the seed, `execute if entity @s run seed` scores `1`. `return <value>` scores that value, with or without `execute` in front. `function` scores what the function returns, added up when `execute` runs it for several entities; a function that never reaches a `return` scores `0`.

The command runs as the entity the condition reads, so `@s` and `~ ~ ~` are that entity. Inside [`target_condition`](meta.md#neooriginstarget_condition), or wherever a target-typed condition is read on a mob (the condition of an `if_else` inside `target_action`, an `area_of_effect` `entity_condition`), it runs as the target, mob or player.

## `neoorigins:advancement`

True when the player has completed the given advancement (server-side only; unknown advancement IDs return false).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `advancement` | resource location | yes | — | Advancement ID the player must have completed; always-false when absent |

**Example:**
```json
{ "type": "neoorigins:advancement", "advancement": "minecraft:story/enter_the_nether" }
```

## `neoorigins:predicate`

A named predicate such as `{"type":"origins:predicate","predicate":"example:weather/is_raining"}` runs with the player and their current position. It uses the latest definition after `/reload`. A missing predicate evaluates to false. Omit `predicate_type` for this form.

For inline predicates, `predicate_type` chooses the Minecraft codec. The inner `predicate` object is parsed once at load, or on first use when it names registry entries (block, fluid, item or entity type lists, biome or structure sets), since those need the server's registries. One that still fails to parse never matches and logs a compat warning.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `predicate_type` | string | inline only | — | One of `biome`, `block_state`, `entity_properties`, `fluid_state`, `item`, `location`, `damage` |
| `predicate` | ID or object | yes | — | Named datapack predicate or inline JSON for the selected type |
| `offsetX`, `offsetY`, `offsetZ` | int | no | `0` | Shift the tested spot by whole blocks, as on vanilla `location_check`. Used by `location`, `block_state`, `fluid_state` and `biome`; ignored by `entity_properties` and `item`. A value that is not a whole number (`1.5`, `"1"`) makes the condition never match and logs a compat warning. |

Supported `predicate_type` values and the check they perform:
- `biome`: biome at the entity's block position; inner shape `{ "biomes": ["..."], "tag": "..." }` (at least one required)
- `block_state`: vanilla `BlockPredicate` at the entity's block position
- `entity_properties`: vanilla `EntityPredicate` against this entity
- `fluid_state`: vanilla `FluidPredicate` at the entity's block position
- `item`: vanilla `ItemPredicate` against the entity's mainhand
- `location`: vanilla `LocationPredicate` at the entity's position
- `damage`: **fails closed** (requires damage-source context; use action-on-hit hooks instead)

The offsets sit beside `predicate`, not inside it. For `location` they are added to the entity's position; for the others they move the block position.

**Example: can the player see the sky from one block up (head height)**
```json
{
  "type": "neoorigins:predicate",
  "predicate_type": "location",
  "offsetY": 1,
  "predicate": { "can_see_sky": true }
}
```

**Example: standing on a diamond or emerald block**
```json
{
  "type": "neoorigins:predicate",
  "predicate_type": "block_state",
  "offsetY": -1,
  "predicate": { "blocks": ["minecraft:diamond_block", "minecraft:emerald_block"] }
}
```

For "is the head exposed", [`exposed_to_sky`](#neooriginsexposed_to_sky) with `"at": "eyes"` follows the real eye height, so it stays right while sneaking, swimming or resized.

## `neoorigins:config_flag`

True when the named server config flag is currently enabled. Pack authors use this to gate powers on server-operator toggleable settings (e.g. letting admins disable diet restrictions or dry-out mechanics globally).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `key` | string | no | `""` | Config flag key. Unknown keys log a warning and default to `true` (fail-open). |

**Supported keys:**
- `"ocean_origins.fish_diet_required"`: whether ocean origins enforce fish-only diet
- `"ocean_origins.dries_out"`: whether ocean origins take dry-out damage on land
- `"water_damage.vampire_water_breathing_protection"`: whether the Water Breathing effect stops the Vampire's water damage (off by default)

**Example: only enforce fish diet when the server has it enabled**
```json
{ "type": "neoorigins:config_flag", "key": "ocean_origins.fish_diet_required" }
```

---

# More entity conditions

Like the entity conditions above, these evaluate against the entity itself and need no dispatch context.

## `neoorigins:night`

True while the level's in-game time is past 13000 ticks (nightfall) and before the day reset. Logical inverse of `neoorigins:daytime`.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| (no fields) | — | — | — | Marker condition. |

## `neoorigins:thundering`

True when there's an active thunderstorm **and** rain falls on the player, by the same rule as [`in_rain`](#neooriginsin_rain): its feet block or the top of its hitbox, in a biome where it rains. Stricter than vanilla's global `isThundering()`: won't fire in dry biomes even during a global thunderstorm.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| (no fields) | — | — | — | Marker condition. |

## `neoorigins:has_effect`

Checks for a mob effect on a player or living target. With no amplifier
fields, any level counts. The optional bounds work exactly as they do for
[`status_effect`](#neooriginsstatus_effect).

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `effect` | resource location | yes | — | Mob effect ID, such as `minecraft:luck` |
| `amplifier` | int | no | — | Exact zero-based level. Overrides both bounds. |
| `min_amplifier` | int | no | `-1` | Inclusive lower bound |
| `max_amplifier` | int | no | unbounded | Inclusive upper bound |

## `neoorigins:status_effect`

The effect must be present on the player or living target. Amplifiers are
zero-based. Level I is `0` and level II is `1`. Both bounds are inclusive.
An exact `amplifier` takes priority over both bounds.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `effect` | resource location | yes | — | MobEffect ID; always-false when absent |
| `amplifier` | int | no | — | Exact amplifier to require (sets both min and max; overrides the fields below) |
| `min_amplifier` | int | no | `-1` | Lowest acceptable amplifier (`-1` = any) |
| `max_amplifier` | int | no | unbounded | Highest acceptable amplifier |

**Example: Strength II or higher**
```json
{ "type": "neoorigins:status_effect", "effect": "minecraft:strength", "min_amplifier": 1 }
```

## `neoorigins:climbing`

True when the player is on a climbable block such as a ladder or vine, or is climbing a wall with a power like Arachnid's. Powder snow also counts when the player's feet are inside it and they can walk on it, for example with leather boots or the `minecraft:powder_snow_walkable_mobs` entity type tag. Standing on top of the snow doesn't count.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| (no fields) | — | — | — | Marker condition. |

## `neoorigins:climbing_gate`

Internal state machine that drives conditioned `origins:climbing` powers. It is emitted by the compat translator when a climbing power carries a `condition` / `hold_condition`, so it is not normally hand-authored, documented for completeness and for authors debugging converted Apoli packs. It tracks per-player climb state: climbing runs while `condition` holds. When `allow_holding`, the climb continues for up to 5 ticks (a quarter second) after `condition` fails, while the player is airborne and `hold_condition` passes, then stops until `condition` holds again. This smooths conditions that flicker, such as `collided_horizontally`. Apoli stops at once. The gate only decides whether the power is on. Holding still on a wall is sneaking against it, set by `wall_climbing`'s own `allow_holding`, which the translator copies onto the power too.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `condition` | entity condition | no | always active | Condition that activates climbing; absent → always active. |
| `hold_condition` | entity condition | no | always passes | Condition that must also pass for the climb to continue during the 5-tick grace after `condition` fails (evaluated while airborne); absent → the grace runs its full 5 ticks. |
| `allow_holding` | boolean | no | `true` | Whether an active climb gets the 5-tick grace after `condition` fails. |

## `neoorigins:out_of_combat`

True when at least `ticks` ticks have elapsed since the player last took damage. Backed by `CombatTracker` which timestamps damage hits in `CombatPowerEvents.onLivingDamage` (including cancelled damage: getting hit by invulnerable armor still counts as being attacked). Forgotten on logout.

Useful for gating rest / regen / out-of-combat-only buffs.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `ticks` | int | no | `100` | Ticks since last damage hit. 100 = 5 seconds. |

**Example: regen only while out of combat**
```json
{ "type": "neoorigins:out_of_combat", "ticks": 100 }
```

Typically combined with `near_block` or `biome` in an `neoorigins:and` so the buff only applies when both safe *and* in the right spot (campfire, village, bed area, etc.).

## `neoorigins:cover` (alias `neoorigins:covered_by_block`)

Looks up the player's column for any non-air block. If the feet block is
at Y, `distance: 1` checks Y + 2. A distance of 3 checks Y + 2 through
Y + 4, including both ends. Crouching keeps the same starting block.
The scan stops at the build ceiling.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `distance` | int | no | `8` | How many blocks above the player to scan (minimum 1) |

For the same check looking down, see [`neoorigins:close_to_ground`](#neooriginsclose_to_ground).

## `neoorigins:close_to_ground`

True when the column directly below the player holds ground within `distance` blocks: a block with a collision shape, the kind you can stand on. The downward twin of [`neoorigins:cover`](#neooriginscover-alias-neooriginscovered_by_block). The block the feet are in counts too, so standing on soul sand, mud or a slab is close to ground at any distance. Grass, flowers and other blocks you walk through do not count, and neither does a fluid unless `include_fluid` is set.

`distance` counts whole blocks below the feet block: `1` is "standing on something, or hovering less than a block above it". Values below 1 are read as 1. Only the player's own column is scanned, as `cover` does, so a player hanging over the edge of a ledge can read as far from the ground.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `distance` | int | no | `8` | How many blocks below the feet block to scan (minimum 1) |
| `include_fluid` | boolean | no | `false` | When true, any fluid also counts as ground: water, lava, a modded fluid or a waterlogged block |

**Example: creative flight only near the ground** (a flight ceiling 6 blocks up)
```json
{ "type": "neoorigins:close_to_ground", "distance": 6 }
```

**Example: slow falling once the ground or a lake is close**
```json
{ "type": "neoorigins:close_to_ground", "distance": 4, "include_fluid": true }
```

## `neoorigins:near_block`

**Alias:** `neoorigins:block_in_radius`

Counts the matching blocks within `radius` of the player and compares that count against `compare_to`. Accepts any combination of single IDs, ID lists, single tags, and tag lists; a block matches if it appears in ANY of the provided blocks/tags (logical OR). The defaults `>=` 1 give the plain "is one nearby" reading.

Intended for ambient proximity buffs (campfire warmth, lava-side speed, water-near regen). Capped at radius 16 to bound the per-tick scan. The scan stops as soon as the count settles the comparison, so a default `>=` 1 check is cheap even at a large radius.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `block` | resource location | no | — | Single block ID to match |
| `blocks` | list of resource location | no | `[]` | Additional block IDs to match |
| `tag` | block tag | no | — | Single block tag (with or without leading `#`) |
| `tags` | list of block tag | no | `[]` | Additional block tags |
| `block_condition` | [block condition](block.md) | no | — | Origins-format nested block condition (`block`, `in_tag`, `fluid`, `light_level`, `exposed_to_sky`, `movement_blocking`, `replaceable`, `active_beacon` (a lit beacon), `bonemealable`, `block_state`, `height`, `adjacent`, `offset`, `and`/`or` (aliases `all_of`/`any_of`)) |
| `radius` | int (1–16) | no | `4` | Radius to scan around the player; values outside the range are clamped |
| `shape` | string | no | `"cube"` | Scan volume: `cube` (Chebyshev), `star` (Manhattan), `sphere` (Euclidean); an unknown value falls back to `cube` |
| `comparison` | string | no | `">="` | Comparison operator against the count of matching blocks |
| `compare_to` | int | no | `1` | Count to compare against |

At least one of `block`/`blocks`/`tag`/`tags`/`block_condition` must be non-empty.

**Example: warm near any fire source**
```json
{ "type": "neoorigins:near_block",
  "tags": ["minecraft:campfires", "#c:fire"],
  "radius": 5 }
```

**Example: near a lit beacon** (a pyramid under it and a clear beam; a bare beacon block does not count)
```json
{ "type": "neoorigins:near_block",
  "block_condition": { "type": "neoorigins:active_beacon" },
  "radius": 8 }
```

## `neoorigins:block_in_radius`

Synonym of [`neoorigins:near_block`](#neooriginsnear_block): same factory and fields, accepted so Origins-format packs using `block_in_radius` dispatch directly. Also accepts the Origins `block_condition` (nested `in_tag`/`block`) shape.

**Example:**
```json
{ "type": "neoorigins:block_in_radius", "block": "minecraft:campfire", "radius": 5 }
```

## `neoorigins:near_entity`

True when at least one entity of the given type (or entity tag) is within `distance` blocks of the player. Uses an AABB broad scan followed by Euclidean (spherical) distance filtering for accuracy. Distance capped at 64 blocks to avoid expensive per-tick scans.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `entity_type` | resource location or `#tag` | yes | — | Entity type id (e.g. `"minecraft:creeper"`) or entity tag with `#` prefix (e.g. `"#minecraft:undead"`). Missing, or an unknown id, fails closed. |
| `distance` | double (1–64) | no | `8.0` | Radius in blocks. |

**Example: buff when near wolves**
```json
{ "type": "neoorigins:near_entity",
  "entity_type": "minecraft:wolf",
  "distance": 10 }
```

**Example: debuff when undead are nearby**
```json
{ "type": "neoorigins:near_entity",
  "entity_type": "#minecraft:undead",
  "distance": 16 }
```

## `neoorigins:nearby_entities`

The counting form of [`near_entity`](#neooriginsnear_entity): it compares how many matching entities are in range, so it can express "fewer than three mobs nearby" as well as "at least one wolf nearby". Same AABB broad scan followed by Euclidean distance filtering, and the same 64-block cap.

Selectors combine as a logical AND: an entity counts when its type matches `entity_type`/`entity_types` (if either is given) *and* it satisfies `bientity_condition` (if given). With no selector at all, every entity in range counts, Apoli's behaviour for a bare `nearby_entities`.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `entity_type` | resource location or `#tag` | no | — | Entity type id, or entity tag with `#` prefix. |
| `entity_types` | list of resource location or `#tag` | no | `[]` | Additional types/tags; an entity matching any of them counts. |
| `bientity_condition` | object | no | — | Condition evaluated as (player, nearby entity). Only matching entities count. |
| `distance` | double (1–64) | no | `16.0` | Radius in blocks. |
| `radius` | double (1–64) | no | — | Apoli spelling of `distance`; takes precedence when both are present. |
| `comparison` | comparison | no | `>=` | Operator applied to the matching-entity count. |
| `compare_to` | double | no | `1` | Count threshold. |

An unknown `entity_type` id, or a `bientity_condition` whose verb cannot be evaluated against a non-player entity, fails the condition closed (it never matches) and is reported in the compat summary.

**Example: strength in numbers**
```json
{ "type": "neoorigins:nearby_entities",
  "entity_type": "minecraft:wolf",
  "distance": 10,
  "comparison": ">=",
  "compare_to": 3 }
```

**Example: claustrophobia, using the Apoli form**
```json
{ "type": "neoorigins:nearby_entities",
  "bientity_condition": {
    "type": "neoorigins:target_condition",
    "condition": { "type": "neoorigins:entity_type", "entity_type": "#minecraft:undead" }
  },
  "radius": 8,
  "comparison": "<",
  "compare_to": 2 }
```

## `neoorigins:near_villager`

True when a villager is within `distance` blocks. Not an Apoli verb (it comes from community packs that wanted a plain "am I in a village" gate), and it counts villagers only: wandering traders and zombie villagers are deliberately excluded.

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `distance` | double (1–64) | no | `16.0` | Radius in blocks. |
| `radius` | double (1–64) | no | — | Apoli spelling of `distance`; read only when `distance` is absent. |
| `comparison` | comparison | no | `>=` | Operator applied to the villager count. |
| `compare_to` | double | no | `1` | Count threshold. |

**Example: hero of the village**
```json
{ "type": "neoorigins:near_villager", "distance": 32 }
```
