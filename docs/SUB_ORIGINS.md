---
title: Sub-Origins
parent: "Origins & Content"
nav_order: 4
---

# Sub-Origins (Conditioned Layers)

Sub-origins let pack authors create origin trees where picking an origin in one layer unlocks sub-choices in a later layer. Think D&D race/subrace: pick **Elf** → then pick **High Elf / Wood Elf / Dark Elf** → then pick a **Cantrip**.

NeoOrigins implements this through **conditioned origin layers**: layers whose origin entries have a `condition` that checks the player's choice in a parent layer.

---

## Quick Start

Start with a pack folder containing the [pack.mcmeta for your Minecraft version](guides/upgrade.md#world-datapack-metadata). Save all five files below beside it under `data/`. Each origin starts with an empty power list so the example works on its own. Add power IDs once their files exist.

### 1. Define the parent origins

`data/mypack/origins/origins/elf.json`

```json
{
  "name": "Elf",
  "description": "A graceful, long-lived race.",
  "icon": "minecraft:bow",
  "impact": "medium",
  "powers": []
}
```

`data/mypack/origins/origins/dwarf.json`

```json
{
  "name": "Dwarf",
  "description": "A stout, hardy race.",
  "icon": "minecraft:iron_pickaxe",
  "impact": "medium",
  "powers": []
}
```

### 2. Put parents in the main layer

`data/mypack/origins/origin_layers/origin.json`

```json
{
  "replace": false,
  "origins": ["mypack:elf", "mypack:dwarf"]
}
```

### 3. Create a conditioned sub-layer

`data/mypack/origins/origin_layers/elven_lineage.json`

```json
{
  "order": 2,
  "name": "Elven Lineage",
  "origins": [
    {
      "condition": {
        "type": "origins:origin",
        "layer": "neoorigins:origin",
        "origin": "mypack:elf"
      },
      "origins": ["mypack:elf/high"]
    }
  ]
}
```

This sub-layer only appears in the picker when the player chose **Elf** in the `neoorigins:origin` layer. If they chose Dwarf, this layer is automatically skipped.

### 4. Define High Elf

`data/mypack/origins/origins/elf/high.json`

```json
{
  "name": "High Elf",
  "description": "Keen mind, mastery of basic magic.",
  "icon": "minecraft:amethyst_shard",
  "impact": "medium",
  "powers": []
}
```

### 5. Check both paths

Load the pack and choose **Elf**. Elven Lineage should offer **High Elf**. Choose **Dwarf** on a second test player and check that Elven Lineage is skipped. Rejoin to check both saved selections. The examples below show optional variations. Create the matching files before adding more lineage IDs.

---

## JSON Format

### Conditioned Batch (recommended)

Multiple origins sharing one condition. This is the format used by most packs:

```json
{
  "condition": { "type": "origins:origin", "origin": "mypack:elf" },
  "origins": ["mypack:elf/high", "mypack:elf/wood"]
}
```

### Individual Conditioned Entry

A single origin with its own condition:

```json
{
  "origin": "mypack:elf/high",
  "condition": { "type": "origins:origin", "origin": "mypack:elf" }
}
```

### Plain Entry (no condition)

Always visible:

```json
"namespace:id"
```

All three formats can be mixed in the same layer's `"origins"` array.

---

## Condition Types

### `origins:origin`: Check parent layer choice

The primary condition type. Checks if a specific origin was chosen in a specific layer.

```json
{
  "type": "origins:origin",
  "layer": "origins:origin",
  "origin": "mypack:elf"
}
```

| Field | Type | Default | Description |
|-------|------|---------|-------------|
| `type` | string | required | `"origins:origin"`, `"apace:origin"`, or `"neoorigins:origin"` |
| `layer` | string | `"neoorigins:origin"` | The layer ID to check. `origins:origin` and `apace:origin` are rewritten to `neoorigins:origin`, the layer they are merged into. |
| `origin` | string | required | The origin ID the player must have chosen |
| `inverted` | boolean | `false` | When `true`, passes when the origin was NOT chosen |

The parser drops unknown condition types, `origins:origin` without an `origin`, and empty `and` or `or` groups. An entry with no remaining condition is shown unconditionally.

### `origins:advancement` and `origins:resource` — Unlock a choice

Use `origins:and` to require a parent origin and an unlock. This example offers High Elf to an Elf who has completed the advancement or whose stored lock counter is zero.

```json
{
  "condition": {
    "type": "origins:and",
    "conditions": [
      { "type": "origins:origin", "layer": "origins:origin", "origin": "mypack:elf" },
      {
        "type": "origins:or",
        "conditions": [
          { "type": "origins:advancement", "advancement": "mypack:unlock_high_elf" },
          { "type": "origins:resource", "resource": "mypack:high_elf_lock", "comparison": "==", "compare_to": 0 }
        ]
      }
    ]
  },
  "origins": ["mypack:elf/high"]
}
```

The server sends each player their unlock results when the picker opens and checks them again when they confirm. An unset resource fails the check, even when comparing against zero. Both condition types accept `inverted`. For a resource comparison, use `<`, `<=`, `==`, `!=`, `>=` or `>`.

### `origins:and`: All conditions must pass

```json
{
  "type": "origins:and",
  "conditions": [
    { "type": "origins:origin", "layer": "origins:origin", "origin": "mypack:half_elf" },
    { "type": "origins:origin", "origin": "mypack:half_elf/skills/stealth", "inverted": true }
  ]
}
```

### `origins:or`: Any condition must pass

```json
{
  "type": "origins:or",
  "conditions": [
    { "type": "origins:origin", "origin": "mypack:elf" },
    { "type": "origins:origin", "origin": "mypack:half_elf" }
  ]
}
```

---

## Layer Ordering

Sub-layers **must** have a higher `order` value than their parent layer. The picker shows layers in ascending order, so a parent layer at `order: 1` is always picked before a sub-layer at `order: 2`.

```
order: 1  → "Race"           (Elf, Dwarf, Human)
order: 2  → "Elven Lineage"  (High, Wood, Dark — only if Race=Elf)
order: 2  → "Dwarven Clan"   (Hill, Mountain — only if Race=Dwarf)
order: 3  → "Cantrip"        (only if Lineage=High Elf)
```

Multiple sub-layers can share the same `order` value, but their relative order is then undefined: the loader sorts layers by `order` alone. Layers with no visible origins are automatically skipped.

An imported layer such as `mypack:origin` may share the main layer's path. If every entry requires a choice in `origins:origin` and the pack omits `standalone`, NeoOrigins keeps the child separate and moves it after the parent when needed. A conditioned child with `"auto_choose": true` and one eligible option can skip the initial picker. To revisit that choice, an operator can run `/neoorigins gui <player> mypack:origin`.

Some transformations move the player to an unchoosable parent before opening a single child layer with `auto_choose`. When a form is available, the player must confirm one to complete that transition. Confirming the current form still runs its `entity_action_chosen` callback.

---

## Cascade Behavior

When a player changes their parent layer choice (via Orb of Origin or `/neoorigins gui`), sub-layer choices that are no longer valid are automatically cleared:

1. Player picks **Elf** → **High Elf** → **Firebolt**
2. Player uses Orb of Origin, changes race to **Dwarf**
3. Server detects "High Elf" and "Firebolt" are no longer valid (their conditions fail)
4. Both sub-layer choices are revoked: powers removed, layer slots cleared
5. Player picks **Mountain Dwarf** in the newly-visible Dwarven Clan sub-layer

---

## Advanced Patterns

### Skill picking (choose N from M, no repeats)

Half-Elf in D&D picks 2 skills from a list. Use two layers with `inverted` conditions to prevent picking the same skill twice:

`data/origins/origin_layers/skill_1.json`

```json
{
  "order": 3,
  "name": "Skill 1",
  "origins": [
    {
      "condition": {
        "type": "origins:origin",
        "layer": "origins:origin",
        "origin": "mypack:half_elf"
      },
      "origins": ["mypack:skill/stealth", "mypack:skill/athletics", "mypack:skill/arcana"]
    }
  ]
}
```

`data/origins/origin_layers/skill_2.json`

```json
{
  "order": 4,
  "name": "Skill 2",
  "origins": [
    {
      "condition": {
        "type": "origins:and",
        "conditions": [
          { "type": "origins:origin", "layer": "origins:origin", "origin": "mypack:half_elf" },
          { "type": "origins:origin", "layer": "origins:skill_1", "origin": "mypack:skill/stealth", "inverted": true }
        ]
      },
      "origins": ["mypack:skill/stealth"]
    },
    {
      "condition": {
        "type": "origins:and",
        "conditions": [
          { "type": "origins:origin", "layer": "origins:origin", "origin": "mypack:half_elf" },
          { "type": "origins:origin", "layer": "origins:skill_1", "origin": "mypack:skill/athletics", "inverted": true }
        ]
      },
      "origins": ["mypack:skill/athletics"]
    }
  ]
}
```

### Multi-parent sub-layer

A sub-layer that appears for multiple parent choices:

```json
{
  "condition": {
    "type": "origins:or",
    "conditions": [
      { "type": "origins:origin", "origin": "mypack:elf" },
      { "type": "origins:origin", "origin": "mypack:half_elf" }
    ]
  },
  "origins": ["mypack:darkvision_type/normal", "mypack:darkvision_type/superior"]
}
```

---

## Compatibility

Layer conditions support the types listed above. All accept the `neoorigins:` prefix. Parent and logical checks also accept `apace:`. Advancement and resource checks also accept `apoli:`.

Unknown checks are ignored. If a condition contains no recognized checks, the entry can appear unconditionally. Test both locked and unlocked players when importing a pack.
