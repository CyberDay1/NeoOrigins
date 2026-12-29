---
title: Architecture
parent: "Project & Internals"
nav_order: 1
---

# NeoOrigins: Architecture

## Overview

NeoOrigins is a NeoForge mod (MC 1.21.1, 26.1.2, 26.2, 26.3 and 26.4) that implements an Origins-style ability system.
Players choose an origin at first login; each origin grants a set of passive and active powers.
The [compatibility layer](COMPATIBILITY.md) reads supported Origins pack data in two stages. Addon Java code still requires a compatible mod.

---

## Data Pipeline

Data is loaded server-side via four hot-reloadable `SimplePreparableReloadListener` instances.
**Load order is critical** (declared in `NeoOrigins.onAddReloadListeners`). Further listeners
(mob origins, global power sets, entity groups, morphs, active UI theme) are registered after these four.

```
power_data  →  origins_compat_b  →  origin_data  →  layer_data
    │                 │                  │                │
PowerDataManager  OriginsCompat     OriginDataManager  LayerDataManager
                  PowerLoader
```

Why this order?
- `OriginsMultipleExpander.MULTIPLE_EXPANSION_MAP` is populated during `power_data`, and `origins_compat_b` adds the Route B sub-power IDs to it.
- `OriginDataManager` reads this map to rewrite `origins:multiple` power references.
- `LayerDataManager` reads origin IDs which must already exist in `OriginDataManager`.

### Path scanning (each manager checks both formats)

| Manager | NeoOrigins path | Origins-compat path |
|---|---|---|
| `PowerDataManager` | `data/<ns>/origins/powers/` | `data/<ns>/powers/` |
| `OriginDataManager` | `data/<ns>/origins/origins/` | `data/<ns>/origins/` |
| `LayerDataManager` | `data/<ns>/origins/origin_layers/` | `data/<ns>/origin_layers/` |

Native-format files win on ID collision.

---

## Compat Translation Layer

During a reload, `PowerDataManager` and the compatibility loader can share an in-progress `PowerFileReader` scan for the same resource manager. The first worker can finish on its own. A second worker can help with the shared path. Each loader receives a separate mutable JSON tree because both may rewrite nested objects. Completed scans are discarded, including after failure.

Within the same namespace, `origins/powers/` takes precedence over `powers/` for a duplicate ID. The compatibility listener skips the short path in the `neoorigins` namespace. Origin discovery filters a single listing. ZIP lookups can skip missing paths without requiring an explicit directory entry for every file. See [imported IDs](COMPATIBILITY.md#imported-power-ids) for the resulting power names.

`OriginsMultipleExpander` recognizes native, Origins, Apace, Apoli and Apugli
containers before dispatch. It joins child keys with underscores and keeps
the original slash path for display keys and older resource lookups.
The loaders preserve their historical `*:*` reference scopes. Route A resolves
the subtree against its outer parent. Route B resolves a leaf against its
immediate parent.

### Route A: Static JSON Rewrite (`OriginsPowerTranslator`)

1. `PowerDataManager` expands containers and multi-modifier attributes.
   It keeps the authored type of each leaf until `resolvePowerType`.
2. `OriginsFormatDetector` maps the Apoli family to `origins:` for lookup.
   A supported translation wins, including the translation for edible items.
3. If translation declines and Route B has no handler, the alias table can
   still match the original ID. This preserves both Apugli event aliases.
4. Apply server configuration overrides **before** running the alias remapper.
   Value-dependent remaps must see the configured values.
5. Decode the resulting native type and configuration into a `PowerHolder`.

### Route B: Dynamic Lambda Compilation (`OriginsCompatPowerLoader`)

The second listener expands its own copy and records parentage and legacy
IDs. It skips powers already loaded by Route A. It compiles supported
actions and conditions, including conditioned damage modifiers, and injects
the resulting holders into `PowerDataManager`. Unknown actions do nothing.
Unknown conditions evaluate to false.

### Legacy parser entry points

| Entry point | Where the work happens |
|---|---|
| `BuiltinActions` | Registers descriptors in order. `MovementAndSpawnActions`, `NestedActions` and `DelegatedActions` register their groups in that same sequence. Aliases use the original factory. |
| `ConditionParser` | Delegates biome conditions to `BiomeConditions` and block and fluid leaves to `BlockConditionCompiler`. Nested nodes keep the caller's context and inversion rules. |
| `OriginsCompatPowerLoader` | Exposes the `WELL_KNOWN` suppliers from `LegacyPowerDefaults` and delegates player-relative block filters to `LegacyBlockPredicates`. Each supplier creates a fresh definition. |

Block filters have two historical failure policies. An unsupported leaf in an entity's block test fails closed. The legacy power loader warns and keeps its permissive fallback for an unsupported block filter. Keep the policy at the call site when adding a shared block matcher. Run the [compatibility checks](../DEVELOPMENT.md#cross-branch-compatibility) after changing any of these paths.

### Power dispatch and cleanup

`ActiveOriginService.forEach` visits the original ordered roster. After a callback it rechecks the player instance, dimension, attachment and definition versions, restrictions and explicit invalidation. A removed power is skipped. A new grant can run in a nested dispatch and joins the next outer pass. Attribute cleanup reads the live holder registry, including modded attributes, and keeps modifiers still owned through another layer or grant.

### Compat Translation Log

`CompatTranslationLog` writes `[PASS]`, `[FAIL]` and `[SKIP]` to
`logs/neoorigins-compat.log` per translation attempt. One power can have a
skip followed by a successful alias or Route B translation. The log is opened in `PowerDataManager.apply()` and closed in
`OriginDataManager.apply()`.

---

## Power Type System

```
PowerType<C extends PowerConfiguration>   ← registered singleton (DeferredRegister)
    │
    ├─ isActivePower()  → false (passive default)
    ├─ onTick(ServerPlayer, C)
    ├─ onGranted(ServerPlayer, C)
    └─ onRevoked(ServerPlayer, C)
            │
            ▼
PowerHolder<C>   ← pairs type + parsed config
    isActive()   → type.isActivePower(config) → isActivePower()
```

### Base classes

| Base class | Purpose |
|---|---|
| `AbstractActivePower<C>` | Cooldown-gated active abilities; `execute()` returns `boolean` (true = consume cooldown) |
| `AbstractTogglePower<C>` | Keybind on/off toggles; off-state persisted in `PlayerOriginData` |
| `base.PersistentEffectPower<C>` | Abstract base for a permanent status effect. Nothing extends it today; the registered `persistent_effect` type is the separate `power/builtin/PersistentEffectPower` |

`AbstractActivePower` and `AbstractTogglePower` set `isActivePower() = true` (final), so all subclasses are automatically
recognised as active powers without any per-class override.

### Cooldown system

All cooldowns are stored in `PlayerOriginData`, in a map that is not serialized (session-only):
- `data.isOnCooldown(typeId, tickCount)`
- `data.setCooldown(typeId, tickCount, durationTicks)`
- Cooldown key = the dispatching power's id (`PowerHolder.currentDispatchId()`), falling back to
  `getClass().getName()` when there is none

---

## Active Power Slots

Six skill slots (Skill 1-4 on V / G / N / B by default, Skill 5-6 unbound) map to slot indices 0–5.

Slot assignment flow:
1. `ActiveOriginService.activePowers(player)` collects the origin-layer (non-class) `PowerHolder`s whose
   `occupiesHotkeySlot()` is true and that are not bound to a named hotkey via `"key"`
2. Powers are ordered by layer id (sorted), then the origin's declared power order, then
   dynamically granted powers; deterministic across reloads
3. Slots 0–5 are assigned in order; any extras are silent (no slot)

Client sends `ActivatePowerPayload(slot)`. Server calls `activePowers.get(slot).onActivatedByKeypress(player)`.
The class layer is separate: the Class Skill key (H) sends `ActivateClassPowerPayload`, which fires the
first entry of `ActiveOriginService.activeClassPowers(player)`. Named hotkeys send
`ActivatePowerByKeyPayload(translationKey, held)`.
A per-slot 5-tick debounce prevents key-spam without blocking adjacent slots.

---

## Player State

```
PlayerOriginData  (NeoForge attachment, survives respawn)
  origins: TreeMap<Identifier layerId, Identifier originId>
  activeCooldowns: ConcurrentHashMap<String cooldownKey, Integer expiryTick>  (not serialized)
  shadowOrbs: List<BlockPos>  (unclaimed legacy positions)
  orbGroups: Map<Identifier powerId, OrbGroup>  (dimension and positions)

ClientOriginState  (client-side cache, synced via SyncOriginsPayload)
```

The [Shadow Orb save](powers/active.md#neooriginsshadow_orb) writes both `shadow_orb_groups` and a combined `shadow_orbs` list. The decoder uses the groups when present, so it never restores the same positions twice. The first orb power to read legacy positions claims them.

On disconnect, the client clears `ClientActivePowers`, including phasing capabilities and the phase blacklist. The next session receives its own sync. Resource bar links are a local [HUD preference](CLIENT_CONFIG.md#keep-conditional-bars-together) and stay on disk.

### Selection and power payloads

| Payload | Direction | Purpose |
|---|---|---|
| `SyncOriginRegistryPayload` | S→C | Full origin / layer / power registry, so dedicated-server clients can render the GUI |
| `SyncActivePowersPayload` | S→C | Active power flags, capabilities and grant layers for the local player |
| `SyncOriginsPayload` | S→C | The player's layer → origin map |
| `ChooseOriginPayload` | C→S | Player confirms an origin selection |
| `OpenOriginScreenPayload` | S→C | Server tells client to open the selection screen |
| `ActivatePowerPayload` | C→S | Player pressed a skill keybind (slot 0–5) |
| `ActivateClassPowerPayload` | C→S | Player pressed the Class Skill key |
| `ActivatePowerByKeyPayload` | C→S | Player pressed or held a named hotkey |
| `SyncResourcePayload` | S→C | Full resource-bar sync (values plus label/bounds/color/FX metadata); sent at the chokepoints that can create or remove bars: login, power grant/revoke, datapack reload |
| `SyncResourceValuesPayload` | S→C | Lightweight value-only resource sync (key → value); sent on the high-frequency paths (10-tick dirty sync, immediate mutations from actions/commands) where only values change |

---

## Event Handler Structure

Event handlers are split into focused files under `event/` (20 files); the four general ones:

| File | Handles |
|---|---|
| `PlayerLifecycleEvents` | `onPlayerTick`, `onPlayerLogin`, `onPlayerRespawn` |
| `CombatPowerEvents` | `onLivingDamage`, `onLivingDeath`, `onLivingKnockBack`, `onProjectileImpact`, `onMobEffectApplicable` |
| `MovementPowerEvents` | `onLivingFall`, `onBreakSpeed`, `onItemUseStart` |
| `WorldPowerEvents` | `onLivingChangeTarget`, `onFinalizeSpawn`, `onLivingHeal`, `onBlockBreak` |

All event handlers use `ActiveOriginService` for power traversal: no direct map iteration.

---

## UI Architecture

```
OriginSelectionScreen  (rendering only — init/render/mouseScrolled)
    │
    ├─ OriginSelectionPresenter  (state + logic — no rendering imports)
    │       pendingLayers, currentLayerIndex, selectedOriginId
    │       searchText, allRows, filteredRows, listScrollOffset
    │       buildRows() / applySearch() / select() / confirm() / back() / randomId()
    │
    ├─ OriginDetailViewModel  (computed detail state — pure data)
    │       origin, powerNames, powerDescs, powerKeyTags
    │       OriginDetailViewModel.compute(Identifier selectedId, boolean classLayer)
    │       OriginDetailViewModel.computeForPlayer(same, at the viewer's evolution tier)
    │
    └─ OriginListEntry  (list row data class)
            id, displayName, namespace, isSectionHeader
```

`OriginSelectionPresenter.init()` re-queries pending layers without resetting
`currentLayerIndex`. This preserves selection state across screen resize events.

---

## Content Packs (`originpacks/`)

`OriginsPackFinder` mounts `config/originpacks/` (or a legacy game-root `originpacks/` when
the config one is empty or absent) as both server-data and client-resources pack source.
Packs can be JARs, ZIPs, or plain folders. No `pack.mcmeta` required.
`PackItemAutoRegistrar` auto-registers items found in originpack asset models before registry freeze.
