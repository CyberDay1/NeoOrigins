<a id="neoorigins-20-migration-guide"></a>
# Migrating packs to NeoOrigins 3.0.1

**Test the original pack first.** Supported 2.2.48 aliases, nested powers and older Origins layouts remain available. For installation, backups and compiled addons, follow the [upgrade guide](guides/upgrade.md). Use the tables below if you want to rewrite a particular power or need to investigate a translation warning.

## What changed

For a 3.0.1 upgrade, keep the original pack for the first test. The [legacy power notes](COMPATIBILITY.md#compatibility-additions-in-301) cover flat attribute bonuses, stacked insomnia modifiers, Mermod tail styles, Apoli loot replacements and embedded crafting recipes. Check [singular folders](COMPATIBILITY.md#addons-made-for-origins-neoforge) before renaming any files. Use `/neoorigins diagnose` to separate failed translations from missing optional mods.

The 2.0 rewrite replaced many specialized power classes with combinations of actions, conditions and events. The before-and-after examples describe those conversions. Some entries are still registered as their own power types and bypass the alias entirely.

- **Existing packs** can keep supported legacy IDs. A warning that names a replacement tells you a translation was used. Confirm the result in game before changing the file.
- **New powers** can use the [power type reference](POWER_TYPES.md) and [action](ACTIONS.md) and [condition](CONDITIONS.md) indexes. Preserve references to IDs registered by other mods.
- **Partial conversions** need an effect check. Read the [lossy translations](#lossy-translations-aliases-that-drop-fields) before copying an equivalent. Some older powers have no direct equivalent.

The source of truth for every alias is `src/main/java/com/cyberday1/neoorigins/power/registry/LegacyPowerTypeAliases.java`. Each `register(old, new, remap)` call below corresponds to a row here; if this document drifts from the code, the code wins.

---

# The deprecation log line

The first time a remap runs for a legacy type during a boot, it logs a warning like this.

```
[2.0-legacy] power type 'neoorigins:thorns_aura' is deprecated, remap to 'neoorigins:action_on_event' (first seen on power 'examplepack:spiky_skin')
```

Search the log for `[2.0-legacy]`. A remapped type can work normally in 3.0.1. The [import checklist](guides/testing.md#checking-an-imported-pack) helps distinguish a working alias from a skipped power.

An alias fires only when its legacy type ID is no longer a registered power type: `LegacyPowerTypeAliases.apply` returns the ID unchanged when `PowerTypes.get(typeId)` finds a registration. The `// <type> retired in 2.0` comments in `PowerTypes.java` mark the types that were removed. Six alias sources are still registered, so their alias is dormant: `water_breathing`, `less_item_use_slowdown`, `active_dash`, `active_swap`, `active_fireball` and `active_bolt`. For these the legacy class parses the JSON exactly as written, with no remap and no `[2.0-legacy]` line. Their "After" examples illustrate the optional rewrite. A working pack can keep its current type.

---

# Collapse table

Grouped by target generic type. Each row reflects the actual remap lambda in `LegacyPowerTypeAliases.java`. The "After" column shows exactly what the JSON is rewritten to before `PowerTypes.get(...)` dispatches to the generic type.

## → `neoorigins:action_on_event`

Fourteen legacy types collapse into this single event-listener.

### `neoorigins:action_on_kill`

Before:
```json
{
  "type": "neoorigins:action_on_kill",
  "action": "restore_health",
  "amount": 4.0
}
```
After:
```json
{
  "type": "neoorigins:action_on_event",
  "event": "kill",
  "entity_action": { "type": "neoorigins:heal", "amount": 4.0 }
}
```
`action` also accepts `"restore_hunger"` (→ `neoorigins:feed { food: <amount> }`) and `"grant_effect"` (→ `neoorigins:apply_effect { effect, duration, amplifier }`).

### `neoorigins:action_on_hit_taken`

Before:
```json
{
  "type": "neoorigins:action_on_hit_taken",
  "action": "teleport",
  "chance": 0.5,
  "min_damage": 2.0
}
```
After (chance + min_damage compose `neoorigins:chance` + `neoorigins:if_else`):
```json
{
  "type": "neoorigins:action_on_event",
  "event": "hit_taken",
  "entity_action": {
    "type": "neoorigins:if_else",
    "condition": {
      "type": "neoorigins:hit_taken_amount",
      "comparison": ">=",
      "compare_to": 2.0
    },
    "if_action": {
      "type": "neoorigins:chance",
      "chance": 0.5,
      "action": {
        "type": "neoorigins:random_teleport",
        "horizontal_range": 16.0,
        "vertical_range": 8.0
      }
    }
  }
}
```
`action` also accepts `"ignite_attacker"` (→ `neoorigins:ignite_attacker { ticks }`) and `"effect_on_attacker"` (→ `neoorigins:effect_on_attacker { effect, duration, amplifier }`).

### `neoorigins:thorns_aura`

Before:
```json
{ "type": "neoorigins:thorns_aura", "return_ratio": 0.25 }
```
After:
```json
{
  "type": "neoorigins:action_on_event",
  "event": "hit_taken",
  "entity_action": {
    "type": "neoorigins:damage_attacker",
    "amount_ratio": 0.25,
    "source": { "name": "magic" }
  }
}
```

### `neoorigins:food_restriction`

Both modes now use the same outer shape, an `action_on_event` listening
on `food_eaten`, dispatching an `if_else` whose condition checks the food
being eaten. Cancelling the event blocks the bite.

`item_tag` may be a single string or an array (`allowed_tags` is read as
an alternative name for it). The remap prefixes every entry with `#`, so
each entry is looked up as an item tag; with more than one entry the
per-entry `food_item_in_tag` conditions are combined with `neoorigins:or`.

**Blacklist**, *"these foods are forbidden":*

```json
{
  "type": "neoorigins:food_restriction",
  "mode": "blacklist",
  "item_tag": "minecraft:fishes"
}
```

becomes

```json
{
  "type": "neoorigins:action_on_event",
  "event": "food_eaten",
  "entity_action": {
    "type": "neoorigins:if_else",
    "condition": {
      "type": "neoorigins:food_item_in_tag",
      "tag": "#minecraft:fishes"
    },
    "if_action": { "type": "neoorigins:cancel_event" }
  }
}
```

Reads: *"if the food is in `minecraft:fishes`, cancel; otherwise allow."*

**Whitelist**, *"only these foods are allowed":*

```json
{
  "type": "neoorigins:food_restriction",
  "mode": "whitelist",
  "item_tag": "yourpack:edible_for_me"
}
```

becomes

```json
{
  "type": "neoorigins:action_on_event",
  "event": "food_eaten",
  "entity_action": {
    "type": "neoorigins:if_else",
    "condition": {
      "type": "neoorigins:not",
      "condition": {
        "type": "neoorigins:food_item_in_tag",
        "tag": "#yourpack:edible_for_me"
      }
    },
    "if_action": { "type": "neoorigins:cancel_event" }
  }
}
```

Reads: *"if the food is not in `yourpack:edible_for_me`, cancel; otherwise allow."*

Notice the only thing that changed between blacklist and whitelist is the
condition: the whitelist **wraps it in `neoorigins:not`**, and
`cancel_event` stays in `if_action`. No `else_action` is written; when the
condition is false nothing runs and the bite goes ahead. Hand-written
powers can get the same result the other way round, by keeping the plain
condition and moving `cancel_event` to `else_action`:

```json
{
  "entity_action": {
    "type": "neoorigins:if_else",
    "condition": {
      "type": "neoorigins:food_item_in_tag",
      "tag": "#yourpack:edible_for_me"
    },
    "if_action":   { "type": "neoorigins:nothing" },
    "else_action": { "type": "neoorigins:cancel_event" }
  }
}
```

> ⚠️ **Common mistake:** `neoorigins:not` is a *condition* type, not an
> *action* type. It wraps a condition; it does not replace `if_else`. If
> your power's `entity_action.type` is `neoorigins:not`, the parser
> doesn't know what to do with it and the whole power silently no-ops.
> Always keep `if_else` (or another action type) at the outer level.

### `neoorigins:hunger_drain_modifier`

Before:
```json
{ "type": "neoorigins:hunger_drain_modifier", "multiplier": 1.3 }
```
After:
```json
{
  "type": "neoorigins:action_on_event",
  "event": "mod_exhaustion",
  "modifier": { "operation": "multiplication", "value": 1.3 }
}
```

### `neoorigins:natural_regen_modifier`

Before:
```json
{ "type": "neoorigins:natural_regen_modifier", "multiplier": 0.5 }
```
After:
```json
{
  "type": "neoorigins:action_on_event",
  "event": "mod_natural_regen",
  "modifier": { "operation": "multiplication", "value": 0.5 }
}
```

### `neoorigins:knockback_modifier`

Before:
```json
{ "type": "neoorigins:knockback_modifier", "multiplier": 0.25 }
```
After:
```json
{
  "type": "neoorigins:action_on_event",
  "event": "mod_knockback",
  "modifier": { "operation": "multiplication", "value": 0.25 }
}
```

### `neoorigins:longer_potions`

Before:
```json
{ "type": "neoorigins:longer_potions", "duration_multiplier": 1.5 }
```
After:
```json
{
  "type": "neoorigins:action_on_event",
  "event": "mod_potion_duration",
  "modifier": { "operation": "multiplication", "value": 1.5 }
}
```

### `neoorigins:teleport_range_modifier`

Before:
```json
{ "type": "neoorigins:teleport_range_modifier", "multiplier": 2.0 }
```
After:
```json
{
  "type": "neoorigins:action_on_event",
  "event": "mod_teleport_range",
  "modifier": { "operation": "multiplication", "value": 2.0 }
}
```

### `neoorigins:more_animal_loot`

Before:
```json
{ "type": "neoorigins:more_animal_loot", "multiplier": 2.0 }
```
After:
```json
{
  "type": "neoorigins:action_on_event",
  "event": "mod_harvest_drops",
  "modifier": { "operation": "multiplication", "value": 2.0 }
}
```

### `neoorigins:efficient_repairs`

Before:
```json
{ "type": "neoorigins:efficient_repairs", "cost_multiplier": 0.5 }
```
After:
```json
{
  "type": "neoorigins:action_on_event",
  "event": "mod_anvil_cost",
  "modifier": { "operation": "multiplication", "value": 0.5 }
}
```

### `neoorigins:better_enchanting`

Before:
```json
{ "type": "neoorigins:better_enchanting", "bonus_levels": 5 }
```
After (note: `add_base`, not `multiplication`):
```json
{
  "type": "neoorigins:action_on_event",
  "event": "mod_enchant_level",
  "modifier": { "operation": "add_base", "value": 5.0 }
}
```

### `neoorigins:better_crafted_food`

Before:
```json
{ "type": "neoorigins:better_crafted_food", "saturation_bonus": 0.5 }
```
After:
```json
{
  "type": "neoorigins:action_on_event",
  "event": "mod_crafted_food_saturation",
  "modifier": { "operation": "add_base", "value": 0.5 }
}
```

### `neoorigins:better_bone_meal`

Before:
```json
{ "type": "neoorigins:better_bone_meal", "extra_applications": 1 }
```
After:
```json
{
  "type": "neoorigins:action_on_event",
  "event": "mod_bonemeal_extra",
  "modifier": { "operation": "add_base", "value": 1.0 }
}
```

## → `neoorigins:persistent_effect`

Collapses status-effect variants into a single list-of-effects shape.

### `neoorigins:status_effect`

Pass-through: the legacy JSON shape already matches `persistent_effect`'s top-level fallback parse. Just change the `type`. Toggleable stays `true` by default (matching `AbstractTogglePower` semantics).

### `neoorigins:stacking_status_effects`

Effects list passes through verbatim. The remap forces `"toggleable": false` since `persistent_effect` defaults to toggleable-on.

Before:
```json
{
  "type": "neoorigins:stacking_status_effects",
  "effects": [
    { "effect": "minecraft:speed", "amplifier": 1 },
    { "effect": "minecraft:strength", "amplifier": 0 }
  ]
}
```
After:
```json
{
  "type": "neoorigins:persistent_effect",
  "toggleable": false,
  "effects": [
    { "effect": "minecraft:speed", "amplifier": 1 },
    { "effect": "minecraft:strength", "amplifier": 0 }
  ]
}
```

### `neoorigins:night_vision`

Before:
```json
{ "type": "neoorigins:night_vision" }
```
After:
```json
{
  "type": "neoorigins:persistent_effect",
  "toggleable": false,
  "effects": [
    {
      "effect": "minecraft:night_vision",
      "amplifier": 0,
      "ambient": true,
      "show_particles": false,
      "show_icon": false
    }
  ]
}
```

### `neoorigins:glow`

Same effect shape as `night_vision` but with `"effect": "minecraft:glowing"` and `"show_icon": true`. Unlike `night_vision`, the remap does not write `"toggleable": false`, so the power keeps `persistent_effect`'s default of `true`.

### `neoorigins:water_breathing`

Dormant: `water_breathing` is still a registered type, so this alias does not fire today.

Before:
```json
{ "type": "neoorigins:water_breathing" }
```
After (gated by `neoorigins:in_water`, not toggleable, icon hidden):
```json
{
  "type": "neoorigins:persistent_effect",
  "toggleable": false,
  "condition": { "type": "neoorigins:in_water" },
  "effects": [
    {
      "effect": "minecraft:water_breathing",
      "amplifier": 0,
      "ambient": true,
      "show_particles": false,
      "show_icon": false
    }
  ]
}
```

## → `neoorigins:condition_passive`

Tick-based condition + action pairs. Default `interval` is 20 ticks.

### `neoorigins:action_over_time`

This one was documented before it existed: an older revision of the power
reference described the name with nothing behind it. It is a registered alias
today, so a pack copied from those docs loads and runs as written. The fields
line up 1:1 with `condition_passive`, so the rename is optional tidying rather
than a fix: it points the pack at the real type name.

Before:
```json
{
  "type": "neoorigins:action_over_time",
  "interval": 40,
  "condition": { "type": "neoorigins:in_rain" },
  "entity_action": { "type": "neoorigins:heal", "amount": 1.0 }
}
```
After:
```json
{
  "type": "neoorigins:condition_passive",
  "interval": 40,
  "condition": { "type": "neoorigins:in_rain" },
  "entity_action": { "type": "neoorigins:heal", "amount": 1.0 }
}
```

### `neoorigins:biome_buff`

Before:
```json
{
  "type": "neoorigins:biome_buff",
  "biome_tag": "minecraft:is_forest",
  "effect": "minecraft:regeneration",
  "amplifier": 0
}
```
After:
```json
{
  "type": "neoorigins:condition_passive",
  "condition": { "type": "neoorigins:biome", "tag": "minecraft:is_forest" },
  "entity_action": {
    "type": "neoorigins:apply_effect",
    "effect": "minecraft:regeneration",
    "duration": 300,
    "amplifier": 0
  },
  "interval": 20
}
```

### `neoorigins:damage_in_biome`

Before:
```json
{
  "type": "neoorigins:damage_in_biome",
  "biome_tag": "minecraft:is_ocean",
  "damage_per_second": 1.0,
  "damage_type": "generic"
}
```
After:
```json
{
  "type": "neoorigins:condition_passive",
  "condition": { "type": "neoorigins:biome", "tag": "minecraft:is_ocean" },
  "entity_action": {
    "type": "neoorigins:damage",
    "amount": 1.0,
    "source": { "name": "generic" }
  },
  "interval": 20
}
```
Instead of `biome_tag`, the legacy JSON may give a `biomes` array of biome IDs. The remap then writes one `{ "type": "neoorigins:biome", "biome": "<id>" }` condition per entry, combined with `neoorigins:or` when there is more than one.

### `neoorigins:damage_in_daylight`

Before:
```json
{
  "type": "neoorigins:damage_in_daylight",
  "damage_per_second": 1.0,
  "ignite": false
}
```
After (composed with `neoorigins:and` + `neoorigins:not`):
```json
{
  "type": "neoorigins:condition_passive",
  "condition": {
    "type": "neoorigins:and",
    "conditions": [
      { "type": "neoorigins:exposed_to_sun" },
      { "type": "neoorigins:not", "condition": { "type": "neoorigins:in_water" } }
    ]
  },
  "entity_action": {
    "type": "neoorigins:damage",
    "amount": 1.0,
    "source": { "name": "in_fire" }
  },
  "interval": 20
}
```
When `"ignite": true`, a `{ "type": "neoorigins:set_on_fire", "ticks": <fire_ticks> }` action is added (`fire_ticks` defaults to 40). If `damage_per_second` is also above 0, both actions run, wrapped in `{ "type": "neoorigins:and", "actions": [ ... ] }`. With `damage_per_second` at 0 or below only the ignite action is written, and with neither, `entity_action` is `neoorigins:nothing`. The condition does not check `on_fire`, so the damage keeps applying while the player burns.

### `neoorigins:damage_in_water`

> `damage_per_second: 0` (or any non-positive value) fully disables the
> power: the alias remapper substitutes a `neoorigins:nothing` action so
> `player.hurt(..., 0)` is never called (which would still trigger the hurt
> sound / animation / break invisibility). `multiplier` is a **scale factor
> applied on top of** `damage_per_second`, not a synonym: the effective rate
> is `damage_per_second × multiplier`, each defaulting to `1.0` when absent.
> Setting either to `0` therefore disables the power. Pack-config overrides
> for either field are applied before this
> gate, so setting the configured damage to 0 in your `.toml` reliably
> turns the power off.

Before:
```json
{
  "type": "neoorigins:damage_in_water",
  "damage_per_second": 1.0,
  "include_rain": true
}
```
After (rain included via `neoorigins:or`):
```json
{
  "type": "neoorigins:condition_passive",
  "condition": {
    "type": "neoorigins:or",
    "conditions": [
      { "type": "neoorigins:in_water" },
      { "type": "neoorigins:in_rain" }
    ]
  },
  "entity_action": {
    "type": "neoorigins:damage",
    "amount": 1.0,
    "source": { "name": "drown" }
  },
  "interval": 20
}
```
`include_rain` defaults to `true`. With `"include_rain": false`, the `condition` is just `{ "type": "neoorigins:in_water" }`.

### `neoorigins:burn_at_health_threshold`

Before:
```json
{
  "type": "neoorigins:burn_at_health_threshold",
  "threshold_percent": 0.25,
  "fire_ticks": 60
}
```
After:
```json
{
  "type": "neoorigins:condition_passive",
  "condition": {
    "type": "neoorigins:relative_health",
    "comparison": "<=",
    "compare_to": 0.25
  },
  "entity_action": { "type": "neoorigins:set_on_fire", "ticks": 60 },
  "interval": 20
}
```

### `neoorigins:regen_in_fluid`

Before (water):
```json
{
  "type": "neoorigins:regen_in_fluid",
  "fluid": "water",
  "amount_per_second": 1.0
}
```
After:
```json
{
  "type": "neoorigins:condition_passive",
  "condition": { "type": "neoorigins:in_water" },
  "entity_action": { "type": "neoorigins:heal", "amount": 1.0 },
  "interval": 20
}
```
For `"fluid": "lava"`, `condition` is `{ "type": "neoorigins:submerged_in", "fluid": "minecraft:lava" }`.

## → `neoorigins:attribute_modifier`

Consolidated attribute modifier with optional condition / equipment_condition / location_condition gates (these fields pre-date 2.0; see v1.13 release notes).

### `neoorigins:less_item_use_slowdown`

Dormant: `less_item_use_slowdown` is still a registered type, so this alias does not fire today.

Before:
```json
{
  "type": "neoorigins:less_item_use_slowdown",
  "speed_multiplier": 0.5,
  "item_type": "any"
}
```
After:
```json
{
  "type": "neoorigins:attribute_modifier",
  "attribute": "minecraft:movement_speed",
  "amount": 0.5,
  "operation": "add_multiplied_base",
  "condition": { "type": "neoorigins:using_item" }
}
```
**Lossy:** the legacy `item_type` filter (`"bow"` / `"shield"`) is dropped. The alias applies to any item-use. When `item_type` is present and not `"any"`, a `_migration_note` field is written into the rewritten JSON; nothing reads or logs it. If you need the filter, stay on the legacy class until a future DSL verb lands.

## → `neoorigins:active_ability`

Active-ability DSL collapses eight legacy active types onto `entity_action`. Four of them (`active_dash`, `active_swap`, `active_fireball`, `active_bolt`) are still registered types, so their aliases are dormant and the legacy classes keep running.

### `neoorigins:active_launch`

Before:
```json
{ "type": "neoorigins:active_launch", "power": 1.5 }
```
After:
```json
{
  "type": "neoorigins:active_ability",
  "entity_action": { "type": "neoorigins:add_velocity", "y": 1.5 }
}
```

### `neoorigins:active_dash`

Before:
```json
{ "type": "neoorigins:active_dash", "strength": 1.2 }
```
After (dormant alias):
```json
{
  "type": "neoorigins:active_ability",
  "entity_action": {
    "type": "neoorigins:pull_entities",
    "radius": 0,
    "strength": -1.2
  }
}
```
This rewrite does not reproduce the dash: `neoorigins:pull_entities` pushes other living entities and never moves the caster, and a radius of 0 only reaches entities overlapping the caster's hitbox. For a look-direction dash in new JSON, use `neoorigins:dash` or `neoorigins:add_velocity` with `"space": "local"`.

### `neoorigins:repulse`

Before:
```json
{ "type": "neoorigins:repulse", "radius": 6.0, "strength": 1.0 }
```
After:
```json
{
  "type": "neoorigins:active_ability",
  "entity_action": {
    "type": "neoorigins:pull_entities",
    "radius": 6.0,
    "strength": -1.0,
    "include_players": true
  }
}
```

### `neoorigins:active_aoe_effect`

Before:
```json
{
  "type": "neoorigins:active_aoe_effect",
  "radius": 8.0,
  "effect": "minecraft:weakness",
  "duration": 200,
  "amplifier": 0
}
```
After:
```json
{
  "type": "neoorigins:active_ability",
  "entity_action": {
    "type": "neoorigins:area_of_effect",
    "radius": 8.0,
    "include_source": false,
    "entity_action": {
      "type": "neoorigins:apply_effect",
      "effect": "minecraft:weakness",
      "duration": 200,
      "amplifier": 0
    }
  }
}
```
The caster is excluded unless the legacy JSON sets `"include_source": true`. `duration_ticks` is read as an alternative to `duration`.

### `neoorigins:active_swap`

Before:
```json
{ "type": "neoorigins:active_swap", "range": 20.0 }
```
After (dormant alias; swaps with NEAREST entity in radius; legacy used a look-direction raycast):
```json
{
  "type": "neoorigins:active_ability",
  "entity_action": { "type": "neoorigins:swap_with_entity", "radius": 20.0 }
}
```

### `neoorigins:active_fireball`

Before:
```json
{ "type": "neoorigins:active_fireball", "speed": 1.5 }
```
After (dormant alias; lossy, legacy fired 3–4 fireballs with spread; alias fires one):
```json
{
  "type": "neoorigins:active_ability",
  "entity_action": {
    "type": "neoorigins:spawn_projectile",
    "entity_type": "minecraft:small_fireball",
    "speed": 1.5
  },
  "_migration_note": "active_fireball alias shoots a single fireball — legacy fired 3-4 with spread"
}
```

### `neoorigins:active_bolt`

Before:
```json
{ "type": "neoorigins:active_bolt", "speed": 1.2 }
```
After (dormant alias):
```json
{
  "type": "neoorigins:active_ability",
  "entity_action": {
    "type": "neoorigins:spawn_projectile",
    "entity_type": "minecraft:wind_charge",
    "speed": 1.2
  }
}
```

### `neoorigins:healing_mist`

Before:
```json
{
  "type": "neoorigins:healing_mist",
  "heal_amount": 6.0,
  "radius": 8.0,
  "heal_self": true
}
```
After:
```json
{
  "type": "neoorigins:active_ability",
  "entity_action": {
    "type": "neoorigins:area_of_effect",
    "radius": 8.0,
    "include_source": true,
    "entity_action": { "type": "neoorigins:heal", "amount": 6.0 }
  }
}
```

---

# Cross-mod compat aliases

Foreign-namespace equivalents for packs extracted from Apugli (abandoned at 2.11.0+1.20.4) and legacy Apoli. The loader first rewrites `apoli:` and `apugli:` power types to `origins:` (`OriginsFormatDetector.canonicalizePowerType`), so these reach the `origins:` / `apace:` translator. When the translator has no case for the rewritten ID, `PowerDataManager.resolvePowerType` restores the authored ID and hands it to the alias table below.

### `apugli:edible_item` / `apoli:edible_item` → `neoorigins:edible_item`

After canonicalization these match the translator's `origins:edible_item` case, which produces the same shape as the alias entries registered for them. The rewrite hoists singular `item` → `items[]`, singular `tag` → `tags[]`, and flattens `food_component.{nutrition, saturation_modifier, always_edible}` up to the root (`food_component.saturation` is accepted when `saturation_modifier` is absent).

Before:
```json
{
  "type": "apugli:edible_item",
  "item": "minecraft:rotten_flesh",
  "food_component": {
    "nutrition": 4,
    "saturation_modifier": 0.2,
    "always_edible": true
  }
}
```
After:
```json
{
  "type": "neoorigins:edible_item",
  "items": ["minecraft:rotten_flesh"],
  "nutrition": 4,
  "saturation": 0.2,
  "always_edible": true
}
```
Apugli-only fields `effect`, `action`, `return_stack` are dropped (same policy as the origins/apace translator).

### `apugli:action_on_jump` → `action_on_event { event: jump }`

Thin event-key injection; `entity_action` passes through verbatim.

### `apugli:action_on_target_death` → `action_on_event { event: kill }`

Thin event-key injection; `entity_action` passes through verbatim.

---

# Power types NOT retired

These legacy types kept their standalone classes because the DSL can't express them yet (too stateful, not an event trigger, or no matching verb exists). They still work, just aren't collapsed.

**Active abilities (stateful / specialised):**
- `neoorigins:active_teleport`: no look-direction teleport verb
- `neoorigins:active_recall`: stateful saved position
- `neoorigins:active_place_block`: dedicated placement power with its own configuration. See also [raycast placement](guides/raycasts.md)
- `neoorigins:shadow_orb`: stateful orb with tick loop
- `neoorigins:ground_slam`: no alias registered
- `neoorigins:tidal_wave`: no alias registered
- `neoorigins:active_phase`: movement state toggle, not an active ability

**Aliased but still registered (dormant aliases, see [the deprecation log line](#the-deprecation-log-line)):**
- `neoorigins:water_breathing`, `neoorigins:less_item_use_slowdown`, `neoorigins:active_dash`, `neoorigins:active_swap`, `neoorigins:active_fireball`, `neoorigins:active_bolt`

**Non-tick-based condition interceptors:**
- `neoorigins:mobs_ignore_player`: `LivingChangeTargetEvent` interceptor, plus a Warden targeting hook for `include_boss_tier`
- `neoorigins:no_mob_spawns_nearby`: `MobSpawnEvent.FinalizeSpawn` interceptor
- `neoorigins:item_magnetism`: item-entity pull, no DSL verb yet
- `neoorigins:breath_in_fluid`: air-supply drain, no DSL verb yet

**Attribute-modifier candidates held back:**
- `neoorigins:break_speed_modifier`: applied through `PlayerEvent.BreakSpeed` on both sides (`BreakSpeedModifierEvents`) so its `block_tag` filter sees the target block
- `neoorigins:underwater_mining_speed`: modifies the `submerged_mining_speed` attribute
- `neoorigins:no_slowdown`: cancels block-induced slowdown (cobweb, sweet berry bush, powder snow, soul sand, honey) through mixins, optionally filtered by `block_tag`

**Persistent-effect candidates held back:**
- `neoorigins:effect_immunity`: migrates under a different generic in a later phase

See the carve-out comments in `LegacyPowerTypeAliases.registerActiveAbilityAliases`, `registerConditionPassiveAliases`, `registerAttributeModifierAliases`, and `registerPersistentEffectAliases` for the authoritative list. Phase 7+ may add raycast / cone / mob-AoE verbs and shrink this list further.

`neoorigins:gravity_well` was removed in 2.0 with no alias: it is neither registered nor in the alias table, so a power that still uses it logs `Unknown power type` and does not load.

---

# Verb namespace migration — `origins:` / `apace:` → `neoorigins:`

For new built-in actions and conditions, use `neoorigins:`. Existing packs can keep supported `origins:`, `apoli:`, `apace:` and `apugli:` verbs in 3.0.1. In a player action or condition, the parser checks the full registered ID first. With no exact registration, a recognized path can resolve to a built-in. A rewritten namespaced verb can produce a warning such as the following.

```text
[2.0-legacy] DSL verb 'origins:damage' is deprecated, use 'neoorigins:damage'
```

Keep the original prefix in [bientity actions](actions/bientity.md) until you have checked the recipient. A matching path can mean something different in that context. The [lookup rules](COMPATIBILITY.md#legacy-action-and-condition-names) explain how exact addon registrations interact with aliases.

## Why

Pre-2.0, the parser was an Apoli-compat layer. Verb names lived under
`origins:` because that's what upstream Apoli used. When 2.0 introduced
its own power types (`neoorigins:condition_passive`, `neoorigins:modify_damage`,
...) the DSL verbs they *composed with* stayed on `origins:*`, producing
the awkward mix of namespaces inside a single power JSON:

```jsonc
// Pre-2.0 style — mixed namespaces
{
  "type": "neoorigins:condition_passive",
  "condition": { "type": "origins:biome", "tag": "minecraft:is_nether" },
  "entity_action": { "type": "origins:damage", "amount": 1.0 },
  "interval": 20
}
```

The canonicalization fixes this. Power types, condition verbs, and action
verbs all live under the same namespace:

```jsonc
// 2.0.0 canonical
{
  "type": "neoorigins:condition_passive",
  "condition": { "type": "neoorigins:biome", "tag": "minecraft:is_nether" },
  "entity_action": { "type": "neoorigins:damage", "amount": 1.0 },
  "interval": 20
}
```

## How to migrate

1. Choose a single affected power in a copy of the pack. Record its ID, the trigger, the expected recipient and any costs.
2. Distinguish the top-level power type from actions and conditions inside it. Check the appropriate reference for each field. Keep IDs in `power`, `resource`, origin lists and set names intact.
3. For a built-in player action such as `origins:heal`, check for an exact addon registration first. If none exists and you want the built-in, change just that action to `neoorigins:heal`. Bare built-in names still resolve.
4. Run `/reload`. Repeat the trigger and verify the recipient, amount, cost and cooldown. Check a second time after reconnecting. A global replacement can change powers, nested actions and custom handlers in the same file.

## Verbs that were already `neoorigins:*`

A dozen or so verbs introduced fresh in 2.0 were already namespaced
correctly: `neoorigins:in_set`, `neoorigins:no_minions_alive`,
`neoorigins:hit_taken_amount`, `neoorigins:food_item_in_tag`,
`neoorigins:toggle`, `neoorigins:add_to_set`, `neoorigins:remove_from_set`,
`neoorigins:chain_to_nearest`, `neoorigins:pull_entities`,
`neoorigins:swap_with_entity`, `neoorigins:teleport_to_marker`,
`neoorigins:damage_attacker`, `neoorigins:ignite_attacker`,
`neoorigins:effect_on_attacker`, `neoorigins:random_teleport`,
`neoorigins:cancel_event`, `neoorigins:spawn_projectile`.

These were unchanged.

---

# Lossy translations: aliases that drop fields

A handful of aliases simplify the legacy behaviour because no 2.0 DSL verb
matches the legacy 1:1. All three below are dormant today: the legacy
classes are still registered, so a pack using these types gets the full
legacy behaviour. The table is what changes once a class is removed and
the alias kicks in.

| Legacy type | What's dropped | Workaround / roadmap |
|---|---|---|
| `active_dash` | The dash itself: the alias writes a `neoorigins:pull_entities` push with radius 0, which moves other entities, not the caster. | New JSON can dash along the look vector with `neoorigins:dash` or `neoorigins:add_velocity` with `"space": "local"`. |
| `active_fireball` | Multi-shot spread: legacy fired 3–4 small fireballs with a random spread cone. The alias shoots one. | No multi-shot DSL verb yet. Legacy class still registered; keep it for shotgun behaviour. |
| `less_item_use_slowdown` | Item-type filter (`item_type: bow` / `shield` / `any`). Alias applies to any item-use. | No item-type condition verb yet. Packs filtering by tool keep the legacy class. |

`active_fireball` (always) and `less_item_use_slowdown` (when filtering by
item type) also write a `_migration_note` field into the rewritten JSON.
Nothing reads or logs that field; the only runtime log entry is the
one-time `[2.0-legacy]` line.

---

# DSL gaps worth knowing about

Runtime hooks and verb shapes that don't exist in 2.0 yet, flagged in
`LegacyPowerTypeAliases.java` as carve-outs. Each one blocks one or more
alias collapses until it lands.

| Missing verb / hook | Blocks | Notes |
|---|---|---|
| Multi-shot projectile | `active_fireball` shotgun, future `spray` powers | Either loop `spawn_projectile` × N with a spread seed, or a dedicated `spawn_projectile_spread` verb. |
| Raycast-and-place block | `active_place_block` | Needs a block-placement action with a raycast source. |
| Item-type condition | `less_item_use_slowdown` filter | Predicate on the item stack the player is currently using. |
| Air-supply modifier action | `breath_in_fluid` | Either a tick-driven attribute or a dedicated air-drain action. |
| Item-entity pull action | `item_magnetism` | `pull_entities` only moves living entities; needs an item-entity variant. |

Some verbs the carve-out comments list as missing now exist, but the
aliases have not been updated to use them: `add_velocity` takes a `space`
field (`"local"` is relative to the look direction) and `neoorigins:dash`
pushes along the look vector; `area_of_effect` accepts
`"shape": { "type": "cone", "angle": <degrees> }` and also reaches mobs for
verbs that support mob targets (such as `apply_effect`, `damage` and `heal`).

---

# Questions

If you hit a legacy type not documented here, check `LegacyPowerTypeAliases.java`. It's the source of truth. Or open an issue.
