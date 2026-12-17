---
title: Getting started
parent: Guides
nav_order: 2
permalink: /guides/getting-started
---

# Getting started

Make a **Stone Walker** origin that shrinks the player to 90% of normal height
without changing their reach. You'll add it to the regular origin picker.

## Zero to origin in five minutes

Create a folder called `stone-walker` in your Minecraft instance's
`config/originpacks/` directory. This installation method works across the
supported Minecraft versions and needs only the three files below.

```text
config/originpacks/stone-walker/
  data/mypack/origins/
    origin_layers/origin.json
    origins/my_origin.json
    powers/my_origin_scale.json
```

For a single world, put `stone-walker` in `<world>/datapacks/` instead.
**Add a fourth file**, `stone-walker/pack.mcmeta`, using the
[metadata for your Minecraft version](../PACK_FORMAT.md#packmcmeta).
Minecraft skips a world datapack without readable metadata. Install one copy.

### 1. Add a picker entry

The filename `origin.json` makes this layer merge into the built-in origin
picker. List only the new ID. The game keeps the built-in entries.

**`data/mypack/origins/origin_layers/origin.json`**

```json
{
  "origins": ["mypack:my_origin"]
}
```

### 2. Define Stone Walker

The namespace `mypack` and filename `my_origin.json` give this origin its ID,
`mypack:my_origin`. The `order` field sets its position when the picker uses
manual sorting. See [layer merging](../PACK_FORMAT.md#adding-origins-to-the-built-in-layer)
for the rules about replacing built-in entries.

**`data/mypack/origins/origins/my_origin.json`**

```json
{
  "name": "Stone Walker",
  "description": "You are 10% shorter and keep your normal reach.",
  "impact": "low",
  "order": 50,
  "powers": ["mypack:my_origin_scale"],
  "icon": "minecraft:stone"
}
```

### 3. Define the power

The filename must match the ID in the origin's `powers` list. The `type`
selects the [size scaling](../powers/movement.md#neooriginssize_scaling) behavior.

**`data/mypack/origins/powers/my_origin_scale.json`**

```json
{
  "type": "neoorigins:size_scaling",
  "name": "Small",
  "description": "90% the size of a regular player.",
  "scale": 0.9,
  "modify_reach": false
}
```

### 4. Check your work

Open a test world and choose **Stone Walker**. Switch to third person to see
the change. If you already chose an origin, an operator can run
`/neoorigins gui @s neoorigins:origin` to reopen the picker.
After editing an installed power, run `/reload` to apply the changes.

If the entry is missing, check the folder layout and look for
`[Compat] Hiding origin` in the server log. By default, NeoOrigins hides an
addon origin when fewer than half its listed powers load. Check every ID
against its filename before changing the [filter](../ADMIN_CONFIG.md#compat_filtering-hide-broken-addon-origins).

## Anatomy of a power file

The [common fields](../concepts/power-basics.md) have the following shape.
Remove the comments before copying this template into a JSON file.

```jsonc
{
  "type": "<the power type>",
  "name": "...",                    // shown in the origin picker
  "description": "...",             // shown in the origin picker
  "hidden": false,                  // optional — hide from the UI
  // ...type-specific fields...
}
```

Every power needs a `type`. See [Power types](../POWER_TYPES.md) for the
additional fields each type requires.

**Three shapes of power**, in rough order of what you'll reach for:

1. **Always-on / passive**: things that are true while the origin is held.
   `attribute_modifier`, `persistent_effect`, `condition_passive`,
   `size_scaling`, `prevent_action`.
2. **Event-triggered**: things that run in response to something the
   player does. `action_on_event`, `action_on_hit`.
3. **Active ability**: things the player fires with a keybind.
   `active_ability` + `entity_action`.

## Next steps

- [Import an existing pack](upgrade.md#put-each-file-in-one-place) and keep its power IDs.
- [Aim a skill at a block or a living target](raycasts.md). Add the chosen example's ID alongside `mypack:my_origin_scale` in the origin's `powers` array.
- [Cookbook](../COOKBOOK.md): working patterns to copy.
- [Give an ability a cost](costs.md) and [Make a toggle](toggles.md).
- [Test and debug a pack](testing.md).
