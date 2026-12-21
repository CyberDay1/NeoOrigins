---
title: Edit powers
parent: Guides
nav_order: 2.5
permalink: /guides/editors
---

# Edit powers in 3.0.1

Open the [web editor](https://cyberday1.github.io/NeoOrigins/editor/) and choose **New Origin** or **New Mob Origin**. For a class, choose **New Origin** and set **Layer** to **Class**. Choose the target Minecraft version under **Identity**. The player and mob editors remember their targets separately.

## Switch between Form, Blocks and JSON

Under **Powers**, choose **Add Power** to start from scratch or **Import power** to copy a built-in example. All three views edit the same draft.

| View | How to use it |
| --- | --- |
| **Form** | Choose a type and fill in the fields. Changing the type in Form resets the old fields. Duplicate the power in JSON first if you want to keep the original. |
| **Blocks** | Connect conditions and actions to a power. Only connected children are saved. A power with an unknown type stays in the draft and can be edited in JSON. |
| **JSON** | Edit one complete power file, including its `type`. The **Power id** above the text sets its filename. **Copy JSON** copies the body without changing another power's filename. **Duplicate** creates a separate power with a new local ID. |

**JSON Preview** shows the files for the whole pack. To edit a power, return to **Powers → JSON**. If a power is unfinished, Preview keeps showing its last valid version. Fix the text or choose **Restore last valid JSON** before switching views or downloading the ZIP. Restoring discards the unfinished text for that power.

## Combine two checks

For a dash that requires both Speed and elytra flight, paste this power into **JSON** and switch to **Blocks**.

```json
{
  "type": "neoorigins:active_dash",
  "power_condition": {
    "type": "neoorigins:and",
    "conditions": [
      { "type": "neoorigins:has_effect", "effect": "minecraft:speed" },
      { "type": "neoorigins:fall_flying" }
    ]
  }
}
```

To build it by hand, drag **and** from **Conditions** into **Power condition**. The new block comes with two round sockets. Drag **has_effect** into the first, enter `minecraft:speed`, then drop **fall_flying** into the second. For a third check, drag another **condition slot** from the same category and stack it below the others.

Use **Block Conditions** for a block check and **Item Conditions** for an item check. Each category has its own slots. Actions stack directly. **List entries** contains rows for text and structured lists such as equipment stacks.

## Work with an existing pack

Keep the original ZIP. **Import datapack** opens one origin at a time. Check the import warnings before replacing any files. The editors resolve power files in `data/<namespace>/origins/powers/`, then `data/<namespace>/powers/`, then qualifying legacy `data/<namespace>/origins/power/` files. References to powers supplied by another pack or mod stay in the exported list. Keep those dependencies installed.

The target sets the format in `pack.mcmeta` and the mob spawn reasons. On import, a modern `min_format` or `max_format` can supply the target when `pack_format` is absent. The shared web forms use the 1.21.1 schemas. An addon or a later lane may support fields the forms cannot show. Use **JSON** for those fields, compare the preview with the original, and [test the exported pack](testing.md).

### Keep an existing pack intact

1. Inspect **JSON Preview** before downloading. An origin or class keeps the files referenced only by its `tier_powers` overlays separate from the base list. They appear in Preview and in the ZIP. They do not grant the powers at tier zero.
2. Give each new power a unique local ID. A duplicate would overwrite another file. If the editor reports a conflict with a tier-only file, rename the new base power.
3. Compare the ZIP with the original. One export covers one selected origin. Copy unrelated resources, functions and other origins separately. Check warnings about component text and powers defined in a different namespace. A power copied into the origin's namespace may need reference updates.
4. Test a fresh character and a character at the unlock tier. See [the test checklist](testing.md#editor-round-trip).

## Edit a mob origin

Choose **New Mob Origin** or open the mob editor before importing its ZIP. On **Identity**, select the Minecraft version and enter an entity type or entity tag. If the file already uses a list of types, keep that list or clear it first.

On **Spawn Rules**, enable spawning and set a probability. A weight of `0.25` means a 25% chance for each eligible spawn. The editor writes `spawn_egg` for 1.21.1 and `spawn_item_use` for 26.x. If you move a 26.x draft to 1.21.1, remove `load` and `dimension_travel` or switch back before exporting. The editor keeps these selections visible so you can decide.

Use **Drops** to configure loot and **Powers** to add [mob-compatible powers](../MOB_ORIGINS.md#power-compatibility). Check the target, spawn reasons and files in **JSON Preview**. See the [wolf example](../MOB_ORIGINS.md#file-shape) for a complete test.

## Edit in game

Run `/neoorigins editor` for an origin or class, or `/neoorigins mob editor` for a mob. Back up the world's `datapacks/neoorigins_custom/` folder first. Saving here changes the world's pack. The web editor downloads a ZIP.

The in-game origin, class and mob creators offer **Switch to JSON** in **Powers**. Select the type in the picker and edit the configuration object. The picker supplies the exported `type`. A blank configuration still means `{}`. If the text cannot be read as an object, correct it in JSON before returning to the form or saving. The visual Blocks view is available on the web.

Resizing the game window or changing GUI scale keeps the current draft, including unfinished JSON. To reach a field inside a long condition, place the pointer over the form and scroll. You can edit a condition even when the whole group cannot fit on screen at once.

## Arrange the HUD

Open **Edit HUD** to position resources and cooldowns. Select the bottom bar first, choose **Link**, then click the next bar above it. Hold **Shift** while dragging for alignment without linking. Check the stack in play with each conditional bar visible and hidden. [HUD settings and spacing](../concepts/cooldowns-and-hud.md#link-resource-bars-in-301) are client preferences and travel separately from the datapack.
