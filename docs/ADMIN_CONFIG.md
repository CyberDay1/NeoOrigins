---
title: Admin Config
parent: "Guides"
nav_order: 9
---

# NeoOrigins Admin Config Reference

Server-operator policy knobs live in the TOML file
`config/neoorigins/admin.toml`: the command-power blacklist, command access,
per-power dimension restrictions, build protection for block-changing
powers, unique-origin layers, the global
taming/scare entity blacklist, compat origin filtering and debug flags.

This is a **COMMON** config, not a server config: it loads early enough to be
readable during the boot-time datapack reload, it is **not** synced to
clients, and there is **no** per-world `<world>/serverconfig/` override
(unlike [`content.toml`](CONTENT_CONFIG.md)). Every rule here is enforced
server-side.

The file is created with defaults on first launch. Edit it while the
game/server is closed.

> **Config split (2.2.2).** `admin.toml` is one of four config files.
> Its siblings are [`content.toml`](CONTENT_CONFIG.md) (SERVER: synced,
> per-world overridable), [`gameplay.toml`](GAMEPLAY_CONFIG.md) (COMMON:
> gameplay tuning) and `power_overrides.toml` (COMMON: per-power stat
> overrides). This doc covers `admin.toml` only.

> **Minecraft 26.3 and 26.4.** NeoForge 26.3 and 26.4 call COMMON configs
> LOCAL. Nothing else changes for `admin.toml`: it still has no per-world
> override. Only `content.toml`'s per-world copy moves, to
> `<world>/syncedconfig/`; see [CONTENT_CONFIG.md](CONTENT_CONFIG.md).

## Debug flags

These live at the top of the file, outside any section (they migrate 1:1
from the legacy `neoorigins-common.toml`, where they were also top-level).

| Option | Type | Default | Description |
|---|---|---|---|
| `debug_power_loading` | bool | `false` | Log per-namespace power counts, and the origin ids loaded per namespace, after each data reload. Useful for addon and datapack authors debugging load issues. |
| `debug_compat_actions` | bool | `false` | Send in-game chat feedback when a compat power action resolves to no-op (unsupported action type). Useful for pack authors debugging why their imported powers aren't working. |
| `debug_hud` | bool | `false` | Diagnostic logging for the ability HUD cluster and flight-ability syncing: logs hover-state changes on the cooldown cluster (client) and every server-side grant/clear/accept of flight abilities. One line per state change, not per tick. Leave off in normal play. |

## `[dimension_restrictions]`: per-power dimension deny lists

Powers listed here are suppressed while the player is in the specified
dimension(s).

| Behaviour | Detail |
|---|---|
| Key | `rules`, a list of strings. Default `[]`. |
| Format | `"<power_id> = <dimension1>, <dimension2>, ..."` |
| Example | `"neoorigins:elytrian_flight = minecraft:the_nether, minecraft:the_end"` |
| Validation | Use a namespaced power ID and a nonempty comma-separated list of dimension IDs. The loader validates every ID. If a malformed rule reaches a live refresh, NeoOrigins logs it, skips that rule and continues applying the other rules. |
| Reloads | The parsed rule set is cached and rebuilt whenever the loaded list's contents change (checked on each lookup), so a config file reload takes effect without a restart. |

```toml
[dimension_restrictions]
    rules = ["neoorigins:elytrian_flight = minecraft:the_nether, minecraft:the_end"]
```

Event actions and modifiers check the current dimension and rules each
time they run. A denied callback stays silent even if the player received
the power elsewhere. Returning to an allowed dimension or removing a rule
enables the callback again, including after a login in a denied dimension.

## `unique_origin_layers`: one player per origin

A top-level list (no section) of layer IDs in which each origin can be
claimed by only one player on the server.

| Behaviour | Detail |
|---|---|
| Key | `unique_origin_layers`, a list of layer IDs. Default `[]`. |
| Scope | Per-layer: only the layer IDs listed are affected. Example: `["neoorigins:origin"]`. |
| Effect | Once a player picks an origin in a listed layer, no one else can pick that same origin there. |
| Release | A successful change or clear releases the old claim, including dependent layers that become unavailable. A pending or rejected deferred choice keeps the existing claim. `/neoorigins unlock`, `/neoorigins reset` and `every_death` rerolls can also release claims. |
| Picker | An origin another player holds stays listed but is marked claimed, with the holder's name. Confirm is disabled on it and the Random button skips it. The server refuses it either way. |
| Automatic selection | Random assignment skips other players' claims even for Creative operators. If Human is already claimed, auto-Human leaves the origin choice for the picker. |
| Upgrades | An origin's `upgrades` entry does not switch a player to an origin another player holds; the upgrade and its announcement are skipped. An upgrade into an unclaimed origin claims it. |
| Creative operators | The picker can show a claimed origin as available to a Creative operator. The server still refuses an ordinary selection while another player holds the claim. |
| Transfer a claim | An authorized operator can run `/neoorigins set <player> <layer> <origin>` to assign the origin and transfer the claim. |

## Legacy callback timing

The default for `action_on_callback` is to run `entity_action_chosen` on origin selection. Older 26.x builds ran it on every grant and login. If a particular addon needs that behavior for setup, list its **power IDs** in `config/neoorigins/admin.toml`. For example, to change only `example:initialize`, use the following section.

```toml
[compat_callbacks]
chosen_on_grant = ["example:initialize"]
```

The default is `[]`. Restart the server after editing the file. Each listed power runs its chosen action before its gained actions on grant and login. It skips the later selection callback. Leave one-time rewards and teleports off this list. No addon edits or client changes are needed.

## `[compat_filtering]`: hide broken addon origins

| Option | Type | Default | Range | Description |
|---|---|---|---|---|
| `min_power_ratio` | double | `0.5` | 0.0 – 1.0 | Origins from addon mods are hidden if fewer than this fraction of their powers loaded successfully. Default `0.5`: origins with less than 50% of powers working are hidden. Set to `0.0` to show all origins regardless. |

## `[commands]`: command access tuning

| Option | Type | Default | Description |
|---|---|---|---|
| `public_origin_get` | bool | `true` | Allow non-OP players to run `/neoorigins get <player>` to look up another player's origin. Operators (permission level 2) can always run it regardless of this setting. Set to false to make origins visible only to staff. |

## `[command_powers]`: the command-power blacklist

Datapack powers can run arbitrary server commands (the `command` /
`execute_command` actions, the raycast `command_along_ray` / `command_at_hit`
extensions, and the `command` condition). Without a guard, a pack could ship
`/op @s` and silently escalate any player to operator. This list names
command roots that are refused at execution time regardless of the power's
permission level: a blocked command is refused and logged instead of run.

A command the game cannot parse is also logged, once for each combination of
power, site and command text, carrying the game's own reason for refusing it.
Powers run their commands with output suppressed, so up to 2.2.29 a command
with a syntax error produced no chat message and no log line: the power simply
appeared to do nothing.

| Behaviour | Detail |
|---|---|
| Key | `command_power_blacklist`, a list of command roots. |
| Default | `op`, `deop`, `ban`, `ban-ip`, `pardon`, `pardon-ip`, `kick`, `whitelist`, `stop`, `save-all`, `save-off`, `save-on`, `setidletimeout`, `debug`, `perf`, `datapack`, `reload` |
| Matching | Case-insensitive on the effective command root. `execute ... run X` and `return run X` are unwrapped so `X` is what gets checked: a blacklisted command can't be smuggled behind either. |
| Format | List the root only, no slash. |

Commands are not covered by [build protection](#world_protection-build-protection-for-block-powers):
a command can change blocks anywhere, not only where it runs. A server that wants power commands kept out of
protected areas too can add `setblock`, `fill`, `clone` and `place` to this list. This covers
commands written in the power itself, not ones inside a `/function` it calls.

## `[world_protection]`: build protection for block powers

These powers and actions place, change or break a block only where the player whose power
it is could build by hand: `active_place_block`, the Web Shot cobweb, fire from Flame Breath
and other player-owned small fireballs, `tree_felling`, and the `set_block`,
`transform_block`, `strip`, `till`, `path`, `grow` and destructive or fire-making `explode`
actions, including every position of an `area_of_effect` block fan-out. The block changes
this does not check are listed under "Not checked" below.

| Option | Type | Default | Description |
|---|---|---|---|
| `respect_build_protection` | bool | `true` | When true, a block change is refused inside spawn protection, outside the world border, in adventure or spectator mode, and where a claim mod (FTB Chunks or any mod that cancels NeoForge's block place, block break or explosion events) refuses it. Set to false to let powers ignore all of these, except a claim mod's own explosion setting. |

| Behaviour | Detail |
|---|---|
| Whose rights | Always the power's holder. When a power runs an action on another player (`target_action`, `invert`, `passenger_action`, `riding_action`, an `area_of_effect` entity fan-out, the victim side of `action_on_hit` or `target_action_on_hit`, a spell's impact on a struck player), a block placed there, such as Webbing's cobweb at the struck player's feet, still needs the holder's build rights, and the events claim mods see carry the holder. An `explode` run on another player goes off where that player stands but is the holder's explosion: the holder's rights decide which blocks survive, and claim mods see the holder as its source. For `action_on_being_used` the holder is the player who was clicked. On a mob target `target_action` runs no block-changing verb, so nothing is checked or placed. |
| Operators | Vanilla exempts operators from spawn protection, so they are exempt here too. Claim mods apply their own admin bypass, because the events carry the player. |
| Single player and LAN | Spawn protection only exists on a dedicated server, so there only adventure or spectator mode, the world border and claim mods refuse anything. |
| `active_place_block` | Nothing is placed, the player sees "You can't build here", and no cooldown, hunger or resource is spent. |
| Actions | The refused position is skipped without a message. An `active_ability` running the action still spends its cooldown. |
| `tree_felling` | A log the player could not break stays, and so do logs reachable only through it. |
| `explode` | Blocks inside spawn protection or outside the world border, and every block when the holder is in adventure or spectator mode, neither break nor catch fire; entities are still hurt. Inside a claim, the claim mod's own explosion setting decides. |
| Events | Power edits fire the same place and break events a player's own building does, so block loggers record them and other mods listening to those events see them. For growth, and for a change that replaces a block with a block entity such as a chest, the place event reports the block as it was before the change. With `respect_build_protection = false`, no place or break events fire. Power-placed blocks do not trigger `block_place` powers. |
| Not checked | Passive crop growth (`crop_growth_accelerator`); entities spawned by `spawn_entity` or `spawn_projectile`, such as TNT, large fireballs and lightning (a small fireball or Web Shot cobweb that a player owns is still checked); block verbs run with no player actor; and commands, because a command can change blocks anywhere, not only where it runs. |

## `[entity_exclusions]`: taming and scare blacklist

Global entity exclusions for the mob-control power family: `tame_mob`,
`scare_entities` and `mobs_ignore_player`. Entities listed here can never be
tamed, scared, or made to ignore a player by **any** power, on top of the
hardcoded boss-tier exclusion and any per-power `entity_blacklist`. The same
check also exempts listed entities from `mobs_target_player`, `attract_mobs`
and the `feared_by` flee sweep of `entity_group`.

| Behaviour | Detail |
|---|---|
| Key | `tame_scare_entity_blacklist`, a list. Default `[]`. |
| Format | Entity ids (e.g. `"minecraft:elder_guardian"`) or entity-type tags (e.g. `"#mymod:untameable"`). |
| Boss-tier | The Warden, Ender Dragon and Wither are hardcoded exclusions and need not be listed. Only a `mobs_ignore_player` power with `include_boss_tier` lifts it, and this list still applies to that power. |

Source of truth: `config/AdminConfig.java`.
