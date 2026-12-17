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

The target controls the format in `pack.mcmeta`. The shared web forms use the 1.21.1 schemas. An addon or a later lane may support fields the forms cannot show. Use **JSON** for those fields, compare the preview with the original, and [test the exported pack](testing.md). Check tier-only power files and unrelated resources separately. A single-origin export can omit them.

## Edit in game

The in-game origin, class and mob creators offer **Switch to JSON** in **Powers**. Select the type in the picker and edit the configuration object. The picker supplies the exported `type`. A blank configuration still means `{}`. If the text cannot be read as an object, correct it in JSON before returning to the form or saving. The visual Blocks view is available on the web.

Resizing the game window or changing GUI scale keeps the current draft, including unfinished JSON. To reach a field inside a long condition, place the pointer over the form and scroll. You can edit a condition even when the whole group cannot fit on screen at once.
