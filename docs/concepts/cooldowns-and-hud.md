---
title: Cooldowns & HUD
parent: Concepts
nav_order: 5
permalink: /concepts/cooldowns-and-hud
---

# Cooldowns & HUD

Every keybind ability keeps its own cooldown, set by its type's cooldown field (`cooldown_ticks` on [`active_ability`](../powers/active.md#neooriginsactive_ability)); using one ability never blocks another. `active_ability` can also read its cooldown length from a counter with `cooldown_resource`, and any action can start a cooldown with [`neoorigins:trigger_cooldown`](../actions/effects.md#neooriginstrigger_cooldown).

## Cooldown icons

<!-- shared-fields: cooldown_icon, cooldown_countdown, always_show_icon -->
**Cooldown HUD fields (active powers).** Every cooldown-gated active (keybind) power type (`active_ability`, `active_teleport`, `active_dash`, `active_recall`, `personal_dimension`, `active_swap`, `active_fireball`, `active_bolt`, `active_phase`, `active_place_block`, `ground_slam`, `tidal_wave`, `command_pack`, `elytra_boost`, `mount`, `shadow_orb`, `summon_minion`, `tame_mob`, `js_active`, `loot_pool_grant`) additionally accepts three optional HUD fields:

> **1.21.1 vs 26.x:** `js_active` also takes these three fields on 1.21.1 and 26.1; 26.2, 26.3 and 26.4 have no `js_active` at all, since KubeJS has no build for any of them.

| Field | Type | Default | Description |
|---|---|---|---|
| `cooldown_icon` | string | `""` | HUD cooldown icon: an item id (e.g. `minecraft:ender_pearl`) rendered as the item, or a datapack texture path ending in `.png` (resolved under `assets/<namespace>/textures/`, e.g. `mypack:gui/fireball.png` → `assets/mypack/textures/gui/fireball.png`) drawn 16×16. When set, the HUD swaps that slot's cooldown bar for the icon with a clock-style radial sweep (dark fill over the not-yet-recharged arc, wiping clockwise from 12 o'clock). Empty keeps the plain bar. |
| `cooldown_countdown` | bool | `true` | Draw the remaining cooldown in whole seconds translucently on the icon. Only applies when `cooldown_icon` is set; players can suppress all countdown numbers with the `show_cooldown_countdown` client config switch and tune the text opacity with `cooldown_countdown_opacity`. |
| `always_show_icon` | bool | `false` | Keep this power's icon on the ability HUD cluster even while it is idle / off cooldown (full-bright, no sweep, no countdown). Only applies when `cooldown_icon` is set. **Note:** this is what makes an idle icon persist under the default client HUD mode (`hud_ability_display: COOLDOWNS_AND_TOGGLES`), which otherwise shows a non-toggle icon only while it is recharging. Under `ALL_ACTIVE_ABILITIES` every icon-bearing ability already keeps a slot, so the field has no additional effect there (players can also force all icons on with `always_show_ability_icons`). |

Icon slots are labeled with the bound key's short name in the top-right corner; hovering an icon while a screen is open (chat, the HUD editor) shows the power's name and description. The `hud_ability_display` client config picks what the cluster shows besides live cooldowns: `COOLDOWNS_AND_TOGGLES` (default since 2.2.9: cooldown slots only while recharging, plus icon-bearing toggles) or `ALL_ACTIVE_ABILITIES` (every icon-bearing keybind ability keeps a persistent slot, full-bright while idle, sweep while recharging). An active power whose own `hud_render` draws a cooldown bar, such as an Apoli-format `origins:active_self`, shows no cooldown in the cluster: its timer appears once, on that bar (see [`origins:cooldown`](../powers/apoli-compat.md#originscooldown)).

The cooldown cluster itself is draggable in the in-game HUD editor (same screen as resource bars); its position persists in `config/neoorigins/hud.json`. Open the editor with the **Edit HUD** keybind (unbound by default) or the Edit HUD button on the pause menu, which shows while you have a resource bar or an ability slot. With a resource bar selected there, **Name** and **Count** show or hide that bar's name and `value/max` readout, over the `show_resource_labels` / `show_resource_values` client options (see [CLIENT_CONFIG.md](../CLIENT_CONFIG.md)); the choice is saved per bar in the same file.

The same editor resizes bars and ability elements in any game mode: click one to select it, then use the + and - buttons, or scroll over it, to set its size from 50% to 200% in 25% steps. A bar's size is the same one the origin editor's Resource Bar Sizes sliders set. **Reset All** returns every bar shown in the editor and the ability cluster to its default place and normal size, and joins a split ability cluster back together.

The editor dims temporarily hidden bars. An unlinked hidden bar sits above the automatic stack. A linked bar keeps its selected place in the preview, even when a cooldown is ready. During play, visible members close up in the saved order. Resizing alone keeps a bar in the automatic layout.

Hold **Shift** while dragging a resource bar to align it with a nearby row or column. Within five GUI pixels the bar snaps into alignment. When stacking bars vertically, it can also snap just above or below a neighbour. Release Shift to move freely. This works when dragging a stack and creates no links.

### Link resource bars in 3.0.1

Select the bottom bar in **Edit HUD**, choose **Link**, then click a second bar to put it above the first. Repeat to add more bars. Selecting a bar from another stack adds that whole stack on top. **Cancel** exits linking without moving anything.

Suppose stamina is always visible, while mana and heat appear only when needed. Link mana above stamina, then heat above mana. The order below reads **from the top of the screen down**.

| Mana visible | Heat visible | Bars during play |
|---|---|---|
| Yes | Yes | Heat → Mana → Stamina |
| No | Yes | Heat → Stamina |
| Yes | No | Mana → Stamina |
| No | No | Stamina |

Temporarily hidden bars stay dimmed and selectable in the editor. If a bar’s `hud_render.condition` is false, you can still move, resize and link it before it first appears. The editor uses a sample value until the condition passes. Each bar keeps its own size, name, count and visibility rules.

Conditional previews require the updated mod on both client and server. With an older client or server, open the editor while the bar is visible. Bars disabled with `should_render: false` stay out of the editor.

- Drag any member to position the whole stack. An unpinned stack follows the default HUD until you move it.
- Select a linked bar and use **−** or **+** beside **Gap** to set the space between members from 0 to 32 GUI pixels. The gap starts at the first pair’s automatic spacing. Bar size, labels and counts still take up their own space. Click the gap value to restore **Auto**.
- When you join two stacks, the bottom stack sets the spacing. A single bar placed under an existing stack inherits that stack’s spacing.
- Select a member and choose **Unlink** to send it back to the automatic layout. If you remove the bottom bar, the next one inherits the stack's position. **Reset All** also clears links.
- The client stores each group in bottom-to-top order in the optional `bar_stacks` array in `config/neoorigins/hud.json`. The optional `bar_stack_gaps` object maps a bottom bar ID to a pixel gap. Older files use **Auto**. Existing layouts stay independent until you link bars. No datapack changes are needed.

The client-side switches mentioned above (`show_cooldown_countdown`, `cooldown_countdown_opacity`, `hud_ability_display`, `always_show_ability_icons`) live in `config/neoorigins/client.toml`; see [CLIENT_CONFIG.md](../CLIENT_CONFIG.md) for the full list of per-client options.
