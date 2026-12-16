---
title: Commands
parent: Guides
nav_order: 7
---

# Commands

Use `/neoorigins` in chat. The shorter `/origin` accepts the same subcommands.
In a datapack function omit the leading slash. Replace `<required>` arguments
and leave off `[optional]` arguments you don't need.

## Players

| Command | Effect |
|---|---|
| `/neoorigins gui` | Open your picker. This alone does not grant a free reroll. |
| `/neoorigins get <player> [layer]` | Show a player's choices. Operators can always use it. For other players, the server controls access with `public_origin_get` in [admin.toml](ADMIN_CONFIG.md). |
| `/neoorigins evolve accept` or `decline` | Answer a pending [evolution](EVOLUTION.md) prompt. |
| `/neoorigins mount accept` or `decline` | Answer a pending mount request. |

## Operators

The remaining commands require game master permissions (normally level 2).
Prefix the subcommands in the tables with `/neoorigins`.
Use a test world for changes. In the examples, `@s` is the player running
the command in chat.

### Find and test an origin

After installing [Stone Walker](guides/getting-started.md), run these commands
one at a time. The second command changes your origin.

```text
/neoorigins list neoorigins:origin
/neoorigins set @s neoorigins:origin mypack:my_origin
/neoorigins get @s neoorigins:origin
/neoorigins has @s mypack:my_origin_scale
```

| Command after `/neoorigins` | Effect |
|---|---|
| `list [layer]` | List loaded origins, optionally for one layer. |
| `gui <player> [layers]` | Allow a fresh selection for this picker session. Separate multiple layer IDs with spaces or commas. |
| `set <player> <layer> <origin>` | Assign a choice directly. The built-in layers are `neoorigins:origin` and `neoorigins:class`. |
| `has <player> <power>` | Check the base power lists of the player's selected origins. This check misses tier-only and separately granted powers and does not test whether a condition is passing. |
| `reset <player> [layer]` | Clear a single layer or, if omitted, reset all selections and dynamic grants. Use the layer argument to keep the other choices. |
| `claims [layer]` | List [unique origin claims](ADMIN_CONFIG.md#unique_origin_layers-one-player-per-origin). |
| `unlock <layer> <origin>` | Release that claim so another player can choose it. |
| `evolve query <player>` | Inspect evolution progress. |
| `evolve <player> <tier>` | Set the tier using `base`, `evolved`, `ascended`, `apex` or `0` through `3`. |

### Creators and mobs

Run `/neoorigins editor` or `/neoorigins mob editor` as a player to open
the corresponding creator. Saved content lives in the world's shared
`datapacks/neoorigins_custom/` folder. Back it up before editing a live world.

The [mob origin](MOB_ORIGINS.md) commands operate on living mobs. For example,
`/neoorigins mob get @e[type=minecraft:zombie,sort=nearest,limit=1]` inspects
the nearest zombie.

| Command after `/neoorigins` | Effect |
|---|---|
| `mob get <targets>` | Show assigned mob origins. |
| `mob apply <targets> <origin>` | Assign a loaded mob origin. |
| `mob clear <targets>` | Remove assigned mob origins. |
| `mob egg <origin> [entity_type] [count]` | Give yourself a spawn egg. Supply the entity type before specifying a count (1–64). |

### Check a condition or action

Use `dump-parse` to inspect how the parser reads a verb without running it.
Use `eval condition` to test a condition against your player.
**`eval action` executes the action** and can affect you or your world.

```text
/neoorigins debug dump-parse condition {"type":"neoorigins:on_ground"}
/neoorigins debug dump-parse action {"type":"neoorigins:heal","amount":1}
/neoorigins debug eval condition {"type":"neoorigins:on_ground"}
/neoorigins debug eval action {"type":"neoorigins:heal","amount":1}
```

Run **`/reload`** after editing a datapack. The command
`/neoorigins reload` only prints a reminder to use it.
See [Test and debug a pack](guides/testing.md) for log messages and common problems.
