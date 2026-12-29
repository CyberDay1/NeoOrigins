---
title: Pack Format
parent: "DSL Reference"
nav_order: 6
---

# NeoOrigins Pack Format Reference

Install a folder, ZIP or data-bearing JAR under `config/originpacks/`. NeoOrigins can read both `data/` and local client resources under `assets/`. It falls back to the older game-directory `originpacks/` only when the new location has no packs. A world datapack under `<world>/datapacks/` loads only `data/` and needs its own [pack.mcmeta](#packmcmeta).

---

For a 3.0.1 upgrade, start with [where each file belongs](guides/upgrade.md#put-each-file-in-one-place). For a JAR, [check whether it needs the mod loader](guides/upgrade.md#can-i-move-an-addon-to-the-compatibility-folder) before moving it. An imported pack can keep its supported paths and IDs. Use the layout below for new content.

## Directory Layout

For older packs, [singular folder fallbacks](COMPATIBILITY.md#addons-made-for-origins-neoforge) can fill missing IDs. Power lookup checks `origins/powers/`, then `powers/`, then `origins/power/` for addon namespaces. Within a single path, Minecraft selects the highest-priority resource.

```
your-pack/
  pack.mcmeta                                       # see pack.mcmeta below
  data/
    <namespace>/
      origins/
        origins/       <name>.json                 # origin definitions
        powers/        <name>.json                 # power definitions
        origin_layers/ <name>.json                 # layer definitions
        mob_origins/   <name>.json                 # mob origins (optional)
      neoorigins/
        morphs/        <name>.json                 # morph definitions (optional)
        entity_groups/ <name>.json                 # entity groups (optional)
      global_powers/   <name>.json                 # global power sets (optional)
  assets/
    <namespace>/
      lang/
        en_us.json                                  # translations (optional)
```

The `<namespace>` is your mod/pack ID (lowercase, no spaces). Choose something unique to avoid collisions with other packs.

The first three folders are all most packs need; the rest are separate registries
documented elsewhere:

| Folder | Contents | Reference |
|---|---|---|
| `origins/mob_origins/` | Origins granted to mobs rather than players | [MOB_ORIGINS.md](MOB_ORIGINS.md) |
| `neoorigins/morphs/` | Reusable morph definitions for `neoorigins:entity_model` | [Vision, rendering & HUD](powers/visuals.md#morph-definitions) |
| `neoorigins/entity_groups/` | Entity groups for `neoorigins:entity_group` | [Mobs, minions & taming](powers/mobs.md#neooriginsentity_group) |
| `global_powers/` | Powers granted to every player regardless of origin | [GLOBAL_POWERS.md](GLOBAL_POWERS.md) |
| `tags/` | Vanilla-format tags. To extend one of the mod's own, author it under *its* namespace: `data/neoorigins/tags/block/cobwebs.json` adds a block to `#neoorigins:cobwebs`. For packs written against the Origins mod, the `#origins:cobwebs` block tag and the `#origins:ranged_weapons` and `#origins:shields` item tags ship under `data/origins/tags/` | [Movement & body](powers/movement.md#neooriginscobweb_affinity) |

**The original Origins mod layout is also accepted**, so a legacy pack loads without
being rearranged: `data/<namespace>/origins/`, `powers/` and `origin_layers/` are read
as origins, powers and layers respectively. Prefer the NeoOrigins layout above in new
packs: the shorter paths exist for compatibility, not as an alternative style.

Under the `neoorigins` namespace the shorter paths have two gaps.
`data/neoorigins/origins/<name>.json` is not read as an origin: use
`data/neoorigins/origins/origins/<name>.json`. `data/neoorigins/powers/` loads NeoOrigins
power types and the legacy `origins:` types that are rewritten to one, but not the legacy
types that are compiled at load (`origins:active_self`, `origins:resource` and so on): use
`data/neoorigins/origins/powers/`. `data/neoorigins/origin_layers/` is read like any other
namespace's.

---

## pack.mcmeta

For a new world datapack, copy the [complete metadata for your Minecraft version](guides/upgrade.md#world-datapack-metadata). The example below matches this source branch.

Minecraft 26.3 uses data-pack format `121` (major `121`, minor `0`)
and resource-pack format `97.1` (major `97`, minor `1`), the `pack_version`
in the 26.3 game jar's `version.json`.

> **1.21.1 vs 26.x:** data and resource pack formats are `48` / `34` on 1.21.1, `101.1` / `84` on 26.1.2, `107.1` / `88` on 26.2, `121` / `97.1` on 26.3 and `129` / `104` on 26.4 and 26.4.1. 1.21.1 reads `pack_format` (plus an optional `supported_formats`), while 26.x requires `min_format` and `max_format` and rejects `supported_formats`.

```json
{
  "pack": {
    "description": "My NeoOrigins pack",
    "min_format": 121,
    "max_format": 121
  }
}
```

- A pack whose supported formats go above data format `81` (or resource format `64`)
  must declare both `min_format` and `max_format`. Each is a whole number or a
  `[major, minor]` pair. A whole-number `min_format` means `<major>.0` and a
  whole-number `max_format` means every minor version of that major, so
  `121` to `121` covers every `121.x`.
- `pack_format` is optional here; if present it must lie between the two majors.
  `supported_formats` is rejected once `min_format` is above `81` (data) or `64`
  (resource).
- A pack that carries both `data/` and `assets/` and is also installed as a resource
  pack can declare `"min_format": 97, "max_format": 121` so it is compatible in
  both roles.
- A `pack.mcmeta` the game rejects (for example `"pack_format": 121` with no
  `min_format` / `max_format`) is logged as "Error reading pack metadata" and the pack
  is listed with unknown compatibility. A 1.21.1 pack that still declares
  `"pack_format": 48` parses, but is flagged as made for an older version.
- In `config/originpacks/` the file is optional: a pack without one is loaded with
  generated metadata that marks it compatible. A pack in `<world>/datapacks/` needs a
  `pack.mcmeta`, or the game skips it.

---

## Origin JSON

Path: `data/<namespace>/origins/origins/<id>.json`
Loaded as: `<namespace>:<id>`

```json
{
  "name": "origins.mypack.merling.name",
  "description": "origins.mypack.merling.description",
  "icon": "minecraft:cod",
  "impact": "medium",
  "order": 5,
  "powers": [
    "mypack:water_breathing",
    "mypack:swim_speed"
  ],
  "upgrades": []
}
```

### Fields

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `name` | string or component | no | `origins.<namespace>.<path>.name` | The client falls back to a readable name from the last path segment. |
| `description` | string or component | no | `origins.<namespace>.<path>.description` | The fallback is empty. In native translation keys, nested path segments use dots. |
| `icon` | Identifier | no | `minecraft:air` | Item to display as the origin icon |
| `impact` | string | no | `none` | `none`, `low`, `medium`, or `high` |
| `order` | int | no | `0` | Sort order in the selection screen (lower appears first) |
| `powers` | list of Identifier | no | `[]` | Powers granted by this origin |
| `upgrades` | list | no | `[]` | Advancement-driven origin swaps, each `{"advancement": "<id>", "origin": "<id>", "announcement": "<translation key>"}` (`announcement` optional). When the player earns `advancement` while holding this origin, they are switched to `origin` on the same layer and `announcement` is shown, to the whole server by default (see [`[upgrade_announcements]`](GAMEPLAY_CONFIG.md#upgrade_announcements-origin-upgrade-announcements)). A `%s` in the announcement is replaced by the player's name. The upgrade doesn't happen while another player holds the target on a [unique layer](ADMIN_CONFIG.md#unique_origin_layers-one-player-per-origin), or when a mod cancels it through `OriginChangedEvent`. An Origins-style entry with `condition` in place of `advancement` is also read: a bare advancement id, or an object with an `advancement` field, is used as the advancement; any other condition makes the upgrade never fire. |
| `unchoosable` | bool | no | `false` | Hides the origin from the picker. It can still be assigned by command. |
| `required_mods` | list of mod ids | no | `[]` | Load gate: the origin only loads (and only appears in the picker) when every listed mod is present. Used by the built-in Dragon Survival origins (`"required_mods": ["dragonsurvival"]`). |
| `spawn_location` | object | no | — | Relocates the player to a matching location on first origin pick and on bedless respawn. See [Spawn Location](#spawn-location). |
| `tier_powers` | list | no | `[]` | Evolution-tier power overlays (`{tier, add, remove}`). Full reference in [EVOLUTION.md](EVOLUTION.md#datapack-customization) and the [Evolution System](EVOLUTION.md#adding-evolution-tiers-to-an-origin). |
| `figura_model` | string | no | — | Opaque base model key for the Figura soft-dep integration. Only meaningful with the Figura mod installed. See [Figura Model Key](#figura-model-key) and [FIGURA.md](FIGURA.md). |
| `figura_models` | object | no | — | Advanced reactive model maps (`tiers` / `powers` / `capabilities` / `vocab`) for Figura. Opaque strings, soft-dep only. See [Figura Model Key](#figura-model-key) and [FIGURA.md](FIGURA.md). |

### Spawn Location

An origin can declare a `spawn_location` to drop the player at a matching spot
instead of the world spawn. It is resolved server-side and fires:

- once, after the player completes the initial picker, and
- on respawn when the player has **no** bed or respawn anchor, using the
  player's *primary* origin (the first origin, in sorted layer order, that
  declares a `spawn_location`).

For respawn control that fires on **every** death (optionally overriding the
bed/anchor), use the [`neoorigins:modify_player_spawn`](powers/survival.md#neooriginsmodify_player_spawn)
power instead. `spawn_location` only covers first-join and bedless respawn.

```json
{
  "name": "origins.mypack.deep_one.name",
  "description": "origins.mypack.deep_one.description",
  "icon": "minecraft:heart_of_the_sea",
  "powers": ["mypack:gills"],
  "spawn_location": {
    "dimension": "minecraft:overworld",
    "biome_tag": "minecraft:is_ocean",
    "allow_water_surface": true,
    "min_y": 45,
    "max_y": 62
  }
}
```

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `dimension` | Identifier | no | — | Restrict placement to this dimension. |
| `biome` | Identifier | no | — | Restrict to this exact biome. |
| `biome_tag` | Identifier | no | — | Restrict to biomes in this tag. |
| `biomes` | list of Identifier | no | — | Restrict to any biome in this list. |
| `structure` | Identifier | no | — | Place at this structure. |
| `structure_tag` | Identifier | no | — | Place at any structure in this tag. |
| `allow_water_surface` | bool | no | `false` | Allow placement on a water surface. |
| `allow_ocean_floor` | bool | no | `false` | Allow placement on the ocean floor. |
| `min_y` / `max_y` | int | no | — | Clamp the vertical search range. |
| `can_see_sky` | bool | no | Depends on dimension | On land, `true` requires open sky. With `false`, exposed and covered sites both qualify. |

The search runs in the specified dimension, or the player's current one. It chooses a search center in this order.

1. `structure_tag` takes precedence over `structure`. Either one bypasses the biome search. A structure can therefore put the player outside a listed biome.
2. Without a structure selector, a match on **any** of `biome`, `biome_tag` or `biomes` qualifies.
3. With just a dimension, the search starts at the Overworld spawn scaled into the target dimension. Height and sky settings alone do not start a search.

On land the default requires sky in dimensions without a ceiling. Setting `can_see_sky` to `false` removes that requirement. It cannot guarantee shelter for a sunlight-sensitive origin. These rules describe `spawn_location` placement. A condition that tests a player's current location uses a different check.

**Global kill switch.** All `spawn_location` teleports (built-in, datapack,
and compat origins alike) are gated by `[spawn_location] teleports_enabled`
in `config/neoorigins/gameplay.toml` (default `true`). Set it to `false` and
every origin spawns at the normal world spawn point instead. The built-in
ocean origins have an additional gate, `[ocean_origins] spawn_in_ocean`.

### Figura Model Key

An origin can declare model keys for the [Figura](FIGURA.md) soft-dependency: a
client-side custom-avatar mod whose Lua scripts can read the wearer's origin state
and swap models to match. These fields do nothing on their own (NeoOrigins never
interprets them): they are opaque strings handed to a Figura avatar author's Lua
script, and only matter when both Figura and an avatar that reads them are present.

- `figura_model` (string): the base model key, e.g. `"knight"`. Read from Lua as
  `neoorigins:getFiguraModel()`.
- `figura_models` (object): reactive maps for tier / power / capability driven model
  swaps, plus a vocab map for discovery. Keys and values are all opaque strings.

```json
{
  "name": "origins.mypack.knight.name",
  "description": "origins.mypack.knight.description",
  "icon": "minecraft:iron_chestplate",
  "powers": ["mypack:shield_wall"],
  "figura_model": "knight",
  "figura_models": {
    "tiers":        { "1": "knight_ascended", "2": "knight_apex" },
    "powers":       { "mypack:shield_wall": "knight_guard" },
    "capabilities": { "natural_glide": "knight_winged" },
    "vocab":        { "knight": "Knight Base", "knight_guard": "Shield Wall" }
  }
}
```

The full behaviour, resolution rules, and the complete list of `neoorigins:` Lua
methods an avatar author can call live in [FIGURA.md](FIGURA.md).

---

## Power JSON

Path: `data/<namespace>/origins/powers/<id>.json`
Loaded as: `<namespace>:<id>`

Every power must have a `type` field. All other fields depend on the type.
See [POWER_TYPES.md](POWER_TYPES.md) for the full reference.

### Common fields (all types)

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `type` | Identifier | yes | — | Power type, e.g. `neoorigins:status_effect` |
| `name` | string or component | no | _(derived from ID)_ | Display name in the selection screen |
| `description` | string or component | no | _(derived from ID)_ | Description text |
| `required_mods` | list of mod ids | no | `[]` | The server loads this power only when every listed mod is present. If a dependency is missing, the origin's power list and evolution tiers omit the power. Same semantics as the origin-level field. |

### Name/description resolution order

1. Explicit `name`/`description` field in the power JSON
2. Lang key derived from the power ID: `power.<namespace>.<path>.name` / `.description`
3. Fallback: a title-cased form of the ID path, e.g. `mypack:water_breathing` shows as `Water Breathing`. When the path has `/`, the first segment is dropped and the rest are joined with `: `, so `mypack:combat/slash` shows as `Slash`.

**Recommendation:** Put names and descriptions in your lang file using the derived key convention. This keeps power JSONs clean and allows easy translation.

### Component format

`name` and `description` accept:
- `"power.mypack.my_power.name"`: treated as a translation key (most common)
- `{"text": "My Power"}`: literal string, not translatable
- `{"translate": "power.mypack.my_power.name"}`: explicit translation key

---

## Layer JSON

Path: `data/<namespace>/origins/origin_layers/<id>.json`
Loaded as: `<namespace>:<id>`

Layers are the selection groups shown to the player when they first join. Most packs should add their origins to the existing `neoorigins:origin` layer rather than creating a new one.

```json
{
  "order": 1,
  "name": "origins.layer.origin",
  "origins": [
    "mypack:merling",
    "mypack:pyromancer"
  ],
  "allow_random": true,
  "auto_choose": false,
  "hidden": false,
  "enabled": true
}
```

### Fields

| Field | Type | Required | Default | Description |
|---|---|---|---|---|
| `order` | int | no | `0` | Layer display order |
| `name` | string or component | no | layer ID path | Layer title |
| `origins` | list | no | `[]` | Origins available in this layer (plain IDs, or conditioned entries — see [Sub-Origins](SUB_ORIGINS.md)). `#tag` entries are not supported. |
| `allow_random` | bool | no | `false` | Show the Random button |
| `exclude_random` | list | no | `[]` | Origin IDs the Random roll never lands on, in the picker and in server-side random assignment. Still pickable directly. |
| `auto_choose` | bool | no | `false` | During initial selection, a conditioned child layer with just one eligible choice takes that choice automatically. An explicit request to choose again still shows the layer. |
| `hidden` | bool | no | `false` | Skip the layer during normal selection and when checking completion. An operator can open it explicitly with `/neoorigins gui <player> <layer>`. |
| `enabled` | bool | no | `true` | Whether the layer is active at all |

### Adding origins to the built-in layer

To add your origins to the default NeoOrigins origin selector, list them under the `neoorigins:origin` layer ID by creating a layer file at:

```
data/neoorigins/origins/origin_layers/origin.json
```

By default this **merges additively** into the built-in layer. Your `origins` array is appended (deduplicated by ID) to the shipped one. You don't have to re-list every built-in origin.

Layers such as `mypack:origin` usually merge into `neoorigins:origin`. Set `"standalone": true` to keep a layer separate. For older packs that omit this field, NeoOrigins also keeps a [conditioned child layer](SUB_ORIGINS.md#layer-ordering) separate when every entry requires a choice in the main layer. This lets the player change forms while keeping their base origin.

### Add a member to one existing layer

The in-game creator saves layer membership separately from the definition.
For a layer called `guild:profession`, it writes
`data/guild/origins/layer_additions/profession.json` in the world's custom pack.
A minimal addition looks like this.

```json
{ "origins": ["mypack:smith"] }
```

The loader first resolves built-in, custom, legacy and `standalone` layers.
It then appends members to the exact layer ID given by the namespace and path.
It ignores duplicates, invalid member IDs and additions whose target is absent.
An addition cannot create a picker, replace another pack's layer or change its
name, order or rules. To target the shared class picker use `neoorigins:class`.
Use `guild:class` only when that is a separate, standalone picker.

Earlier creator exports may contain a separate layer under the custom pack's
namespace. Check those files when updating an existing world. Remove an old
membership only after verifying its replacement on the intended layer.

### Replacing or editing the built-in layer

To **fully replace** the built-in `neoorigins:origin` layer (e.g. you want to remove some of the shipped origins, or curate the list from scratch), add `"replace": true` to your override file. Every field present in your file then overwrites the built-in's corresponding field, including the `origins` array:

```json
{
  "replace": true,
  "order": 1,
  "name": "origins.layer.origin",
  "origins": [
    "mypack:merling",
    "mypack:pyromancer"
  ]
}
```

The same applies to `neoorigins:class` and any other layer ID you target. Without `"replace": true`, your file's fields are merged additively with the existing layer. This is useful for adding origins, but it means the built-in `origins` list is never removed.

> ⚠️ **Common pitfall**: dropping a `data/neoorigins/origins/origin_layers/origin.json` file with only your origins and expecting the built-in origins to disappear. Without `"replace": true` the built-ins stay because the merge is additive.

### Adding a class

Classes are origins in the special `neoorigins:class` layer. Adding one uses
the same same-path auto-merge shown above (any layer file whose path is
`class` folds into `neoorigins:class`). See **[CLASSES.md](CLASSES.md)** for
the full guide and a copy-paste example datapack.

### Conditioned sub-layers

Layers can contain origins that are only visible when the player has chosen a specific origin in a parent layer. This enables race/subrace trees. See [Sub-Origins](SUB_ORIGINS.md) for full documentation and examples.

---

## Lang File

Path: `assets/<namespace>/lang/en_us.json`

```json
{
  "origins.mypack.merling.name": "Merling",
  "origins.mypack.merling.description": "An aquatic being.",

  "power.mypack.water_breathing.name": "Gills",
  "power.mypack.water_breathing.description": "Breathes underwater."
}
```

### Key conventions

| Key pattern | Used for |
|---|---|
| `origins.<namespace>.<origin_id>.name` | Origin display name |
| `origins.<namespace>.<origin_id>.description` | Origin description |
| `power.<namespace>.<power_id>.name` | Power display name |
| `power.<namespace>.<power_id>.description` | Power description |

For powers in subdirectories (e.g. `powers/combat/slash.json` → ID `mypack:combat/slash`), the key keeps the `/` as-is: `power.mypack.combat/slash.name`.

Only the `power.` keys are looked up automatically. An origin's `name` and `description` are required fields, so the `origins.` keys above are a naming convention: they apply because the origin JSON names them.

---

## Resource Bar HUD

Authors control bar rendering and visibility. Players can [link conditional bars](concepts/cooldowns-and-hud.md#link-resource-bars-in-301) without changing pack data. The client stores `bar_stacks` in its own HUD layout. Leave that field out of power JSON.

Powers of type `neoorigins:resource` display a HUD bar. The appearance is configured via a `hud_render` object in the power JSON:

```json
{
  "type": "neoorigins:resource",
  "min": 0, "max": 100, "start_value": 100,
  "hud_render": {
    "label": "Mana",
    "color": "#5577FF"
  }
}
```

| Field | Type | Default | Description |
|---|---|---|---|
| `label` | string | `"Resource"` | Display name shown above the bar. |
| `color` | string (hex) | `"#55AAFF"` | Fill colour as `#RRGGBB` or `#AARRGGBB`; any other value falls back to `#55AAFF`. With `animated` set, it is the fill a player sees when they do not have the style. |
| `animated` | string (preset id) | — | Bar style to draw instead of the flat fill. Built in: `neoorigins:fire`, `water`, `wind`, `earth`, `soul`, `void` and `sculk` (scrolling themed fills), and `neoorigins:tinted` (a grey fill colored by `tint`, or by `color` when no tint is set). Presets are resource-pack JSON under `assets/<namespace>/bar_fx/<name>.json`. See [Resources, toggles & state → resource](powers/state.md#neooriginsresource) for the styles, coloring examples and the preset format, and [animated_bar_artist_spec.md](animated_bar_artist_spec.md) for texture authoring. |
| `tint` | string (hex) | — | Color multiplied over the style's art, as `#RRGGBB` or `#AARRGGBB`; any other value falls back to `#55AAFF`. Ignored when `animated` is unset. |
| `tint_end` | string (hex) | — | Second color for a style that does not scroll, such as `neoorigins:tinted`: the fill shades from `tint` (or `color`, on `neoorigins:tinted`) at the left end of the bar to `tint_end` at the right, across the whole bar. Ignored on a scrolling style. |
| `text_color` | string (hex) | `"#CCCCCC"` | Color of the label and value readout, as `#RRGGBB` or `#AARRGGBB`; any other value falls back to `#CCCCCC`. |
| `text_outline` | bool | `false` | Draws a 1px dark outline around the label and value readout, so they stay readable over any background. |
| `inverted` | bool | `false` | Draws the fill reversed, as Apoli does: the bar empties as the value rises. The readout still shows the real value. |

Bars automatically **hide when full** and reappear when the resource drops below max. A bar that starts full is the exception until it is first spent: it stays on screen from the start, so players can find it, and begins hiding at full only once its value has dropped. The client forgets that first spend on each join, respawn and origin change. Set `always_render` in `hud_render` to keep a bar visible all the time. This hiding applies to `neoorigins:resource` bars only: an Apoli-format `origins:resource` with a `hud_render` block always draws, as in Apoli, and a cooldown bar shows only while cooling down. Players can reposition and resize bars via the **Edit HUD** keybind (unbound by default) or the Edit HUD button on the pause menu. Positions and sizes persist across sessions in `config/neoorigins/hud.json`.

---

## Origins Mod Compatibility

The importer translates supported data as it reads the pack. Check [legacy formats and limits](COMPATIBILITY.md#legacy-origins-packs), [duplicate paths and nested IDs](COMPATIBILITY.md#imported-power-ids) and [how to test an imported power](guides/testing.md#checking-an-imported-pack).

The translation pass runs on load and on `/reload`. A full log is written to `logs/neoorigins-compat.log`.

Packs written for 1.19/1.20 also carry syntax that the current game no longer accepts: plural data folders, the removed `minecraft:set_nbt` loot function, NBT paths that step through the deleted `tag` field, commands whose syntax 1.21, 26.x or 26.3 changed, item stacks written `{"item": ...}`, recipe ingredients written as objects, loot data in the pre-26.3 shape and tag entries naming renamed ids. Those are repaired as the file is read, with no edit to the pack itself, the last four only for packs in `config/originpacks/`, and an origin pack registry entry that still cannot be read, whether a recipe, advancement, loot file or worldgen or dimension entry, is skipped with a warning instead of stopping the server; see [Legacy Origins packs](COMPATIBILITY.md#legacy-origins-packs) for what is covered and what is not.
