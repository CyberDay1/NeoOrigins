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

### Recover a draft

Before importing a ZIP or loading a player template, review the warnings
and confirm whether to replace your work. **Cancel** keeps the current
draft. **Restore previous** swaps it with the most recent recovery copy,
including unfinished power JSON, the selected version and the active tab.
This works after a refresh in the same browser. Each editor keeps one
recovery copy. A later replacement can overwrite that copy.

If the browser cannot save a backup, the editor keeps your current work.
A blank editor can open an import in memory with your permission. Download
a ZIP before leaving that page. **Reset draft (clear saved)** removes both
the draft and the recovery copy for that editor.

### Rename a power

Change **Power id** in the web editor. A valid, unique rename updates
matching power and resource IDs in the draft, including `tier_powers`
additions and removals and references in tier-only files. For example,
renaming the Wraith's phase power also changes the ID removed at its
upgrade. The editor leaves free text, equipment grant IDs and references
in other namespaces alone. Check custom fields and external files by hand.

### Check layer membership

ZIP order does not affect legacy folder detection. For example,
`data/demo/origins/origin/swift.json` defines `demo:swift` in the singular
legacy layout. An explicit layer reference to a nested ID such as
`demo:origin/swift` preserves that nested path.

The web editor keeps the layer files that list the selected origin. This
includes their namespaces, other members, conditions, defaults, random
exclusions and `standalone` settings. Changing **Layer** asks before
replacing those files. If you rename the origin, the editor updates its
membership, default and random-exclusion references in those layers.
Check other packs and custom conditions for references to the old ID.

On native player origins, omitted text fields use the game's translation
keys. If a translation is missing, the name comes from the final part of
the origin ID and the description stays blank.

### Keep an existing pack intact

1. Inspect **JSON Preview** before downloading. An origin or class keeps the files referenced only by its `tier_powers` overlays separate from the base list. They appear in Preview and in the ZIP. They do not grant the powers at tier zero.
2. Give each new power a unique local ID. A duplicate would overwrite another file. If the editor reports a conflict with a tier-only file, rename the new base power.
3. Compare the ZIP with the original. One export covers one selected origin. Copy unrelated resources, functions and other origins separately. Check warnings about component text and powers defined in a different namespace. A power copied into the origin's namespace may need reference updates.
4. Test a fresh character and a character at the unlock tier. See [the test checklist](testing.md#editor-round-trip).

## Edit a mob origin

Choose **New Mob Origin** or open the mob editor before importing its ZIP. On **Identity**, select the Minecraft version and enter an entity type or entity tag. If the file already uses a list of types, keep that list or clear it first.

On **Spawn Rules**, enable spawning and set a probability. A weight of `0.25` means a 25% chance for each eligible spawn. The editor writes `spawn_egg` for 1.21.1 and `spawn_item_use` for 26.x. If you move a 26.x draft to 1.21.1, remove `load` and `dimension_travel` or switch back before exporting. The editor keeps these selections visible so you can decide.

Use **Drops** to configure loot and **Powers** to add [mob-compatible powers](../MOB_ORIGINS.md#power-compatibility). Check the target, spawn reasons and files in **JSON Preview**. See the [wolf example](../MOB_ORIGINS.md#file-shape) for a complete test.

When importing a mob with spawn or drop settings, a missing `weight` or
`pool_rolls` starts at zero. The ZIP keeps the field absent until you
change the value. An explicit zero stays explicit. Set a positive weight
to enable eligible natural spawns or a positive roll count to draw from
a weighted loot pool.

## Edit in game

The **Edit** button on the origin info screen changes your selection, tests
toggle powers and adjusts resource bars. Changing `show_origin_editor`
only makes that button visible in more game modes.

To write a datapack, game masters can use `/neoorigins editor` for a
player origin or class and `/neoorigins mob editor` for a mob origin.
You can also bind **Open Origin Creator** and **Open Mob Origin Creator**
in Controls. On a dedicated server the shortcuts require game master
permission (level 2), even in Creative. On an integrated server, Creative
players can also use the shortcuts. The server shows a denied shortcut
in the action bar.

**Import** lists powers with editable JSON supplied by the current server.
The server checks permission before sending the catalog. Entries without
a usable definition are omitted. If none are available the button stays
disabled. Reopen the creator after a reload to refresh the list.
Disconnecting clears both the catalog and your local drafts.

The in-game origin, class and mob creators offer **Switch to JSON** in **Powers**. Select the type in the picker and edit the configuration object. The picker supplies the exported `type`. A blank configuration still means `{}`. If the text cannot be read as an object, correct it in JSON before returning to the form or saving. The visual Blocks view is available on the web.

Resizing the game window or changing GUI scale keeps the current draft, including unfinished JSON. To reach a field inside a long condition, place the pointer over the form and scroll. You can edit a condition even when the whole group cannot fit on screen at once.

### Save, apply and test

Back up `<world>/datapacks/neoorigins_custom/` before editing.
**Save** writes the world's pack. **Apply** reloads saved files on the
server. Wait for success before testing. The web editor exports a ZIP.

In either in-game creator, compare the file bodies in **JSON Preview**
with your draft. The headings show provisional filenames. If another
origin owns a power ID, the server allocates a numbered suffix and
updates the saved references. Saving the same origin again reuses its
assignment. Tier-only files are included without adding them to the base
power list.

1. Pick the destination layer for a player origin. A custom layer keeps
   its namespace, even if another layer shares its path. The creator adds
   [membership](../PACK_FORMAT.md#add-a-member-to-one-existing-layer)
   without replacing the layer's settings.
2. Choose **Save**. Wait for the server reply before sending another Save,
   Apply or egg request in either editor. You can keep typing. Only the
   version sent to the server counts as saved. Save your later edits too.
3. Choose **Apply** and wait for the server reload to succeed. For a mob,
   scroll down **Identity** to **Give Spawn Egg**. It requires a valid
   origin ID and uses the version currently loaded by the server.

Closing either creator keeps unfinished work until you disconnect. A
rejected save leaves the draft available for correction. **New** and
**Load template** ask before discarding unsaved edits. Cancel or press
Escape to keep them. Confirming a template starts a fresh draft on
**Identity** with the template's fields.

## Arrange the HUD

Open **Edit HUD** to position resources and cooldowns. Select the bottom bar first, choose **Link**, then click the next bar above it. Hold **Shift** while dragging for alignment without linking. Check the stack in play with each conditional bar visible and hidden. [HUD settings and spacing](../concepts/cooldowns-and-hud.md#link-resource-bars-in-301) are client preferences and travel separately from the datapack.
