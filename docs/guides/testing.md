---
title: Test and debug a pack
parent: Guides
nav_order: 6
permalink: /guides/testing
---

# Test and debug a pack

## Hot-reload

`/reload` reloads all datapacks including power definitions. You don't
need to rejoin. If a power you just added isn't showing up, check the
server log for a `[CompatB]` or `[2.0-legacy]` warning. JSON parse errors
log once at reload.

Players who already hold a power you edited get the new version at the
reload: the old version is removed and the new one applied, once. Powers you
didn't change are left alone, so resource bars, toggles and cooldowns keep
their state.

## Checking an imported pack

1. Start with a copy of the world and the [original pack](../COMPATIBILITY.md#legacy-origins-packs).
   Check the server log for a missing dependency or a file that failed to parse.
2. Run `/neoorigins diagnose` and then `/neoorigins diagnose oldpack:example`
   with your own power ID. Check the [final report](../COMPATIBILITY.md#reading-the-reload-report)
   and the priority of any correction pack. Search `logs/neoorigins-compat.log` for the power ID. A `[SKIP]` in the first
   translation pass can be followed by a `[PASS]` for the same ID. For example,
   `apugli:action_on_jump` reaches `neoorigins:action_on_event` through the
   legacy alias table. Check the main log for codec errors and missing mods too.
3. On a player holding the origin, run `/power has @s oldpack:bundle_inner_group_charge`,
   replacing the example with a [leaf ID](../COMPATIBILITY.md#imported-power-ids)
   from the pack. A result of 1 shows ownership. Trigger the ability to check
   its condition, cooldown and actual effect.
4. Run `/reload` and repeat the trigger. Check that one event still gives one
   effect, then reconnect and check the player's resource and toggle state.

## The deprecation log

A deprecated alias logs its replacement once per type per server start.

```
[2.0-legacy] power type 'neoorigins:thorns_aura' is deprecated, remap to 'neoorigins:action_on_event' (first seen on power 'mypack:spiky_skin')
```

Search for the full power ID alongside the warning. If the translated power works, you can keep its current ID. The [migration guide](../MIGRATION.md) explains when to update one field and when to leave the namespace alone.

## Check 3.0.1 against 2.2.48

Use the same loader, addons and pack priority on two copies of the same world. Record the actual jar version on each. Compare one change at a time.

| Test | Expected result |
|---|---|
| Give one power a missing `required_mods` dependency | The origin details omit the gated row. Restore the dependency or remove the test gate, reload and check that the row returns. Keep enough working powers to satisfy the server's loading threshold. |
| Compare the same `active_ability` hop on a skill slot, `key.use` and `key.attack` | From rest on the same surface, use the same yaw, pitch and velocity values. The initial push should match. Check the cooldown and repeat with a held key. |
| Trigger a legacy ability with a cost | One activation, one charge and one cooldown. Check the recipient as well as the caster. |
| Edit one power and run `/reload` | Check the new behavior and the value of an unchanged saved resource. Temporary state such as a [delay timer](../conditions/meta.md#neooriginsdelay) starts over. |
| Reload, respawn, then trigger one event | A held power fires once. A removed power stops responding. |
| Reconnect as the same player | Origin, class and saved resources match. Check a second world for stale movement flags. |
| Test conditional bars | Unlinked bars keep their layout. Hidden members of a [linked stack](../concepts/cooldowns-and-hud.md#link-resource-bars-in-301) leave no gap. |
| Check raycasts | Compare the [old defaults and new options](raycasts.md#check-an-old-pack) against a wall, a miss and a living target. |

## Editor round trip

Use a disposable copy of your pack. See the [editor guide](editors.md) for where to make each change.

| Surface | Check | Expected result |
|---|---|---|
| Origin or class | Import a ZIP, change one field and cycle through Form, Blocks and JSON. | The selected layer, nested conditions and external grants survive. A tier-only power remains a separate file and activates at its intended tier. |
| JSON | Leave a brace unfinished and try to export or save. | The editor flags the power. Finish the text or restore the last valid JSON before continuing. |
| Mob origin | Pick the target version, set a tag, enable a trial spawner and export. | The JSON has one target form and `trial_spawner`. Try the [egg test](../MOB_ORIGINS.md#file-shape) for direct assignment and test spawn rules separately. |
| Custom layer | Export an origin listed on a standalone class layer and a shared layer. | Both files keep their paths, members and settings. The same pickers appear on reload. |
| Recovery | Start unfinished JSON, cancel an import, then approve it and refresh. | Cancel preserves the text. **Restore previous** recovers it after the approved import. Try both editors. |
| Mob defaults | Round-trip a weighted pool without `pool_rolls` and spawn rules without `weight`. | Neither field gains a positive value. The mob gains no extra rolls or automatic spawns. |
| In-game saves | Edit while a save is pending. Try another save, then reopen the creator. | The first reply confirms only its original snapshot. Later edits remain. |
| Spawn egg | Try an invalid ID, then a valid new mob. Save and Apply before requesting its egg. | Invalid input disables the button. The server uses the loaded definition after the reload. |
| In-game creator | Change GUI scale during an edit, return to the draft and save it in a test world. | The draft survives resizing. Confirm the saved files and check the reload log. |
| Edit HUD | Link two conditional bars above a third, then hide each in turn. | The remaining bars close the gap. Shift-dragging a separate bar only aligns it. |

## Forcing an origin for testing

In a test world, an operator can use the [command reference](../COMMANDS.md)
to list loaded origins, select one and inspect its powers. For the
[starter pack](getting-started.md), run
`/neoorigins set @s neoorigins:origin mypack:my_origin`.

To test the picker instead, use `/neoorigins gui @s neoorigins:origin` as an
operator or use an Orb of Origin in game. To isolate an action or a condition,
[inspect its JSON](../COMMANDS.md#check-a-condition-or-action) with `debug dump-parse`.

## `/function` from an event

Use [execute_command](../actions/effects.md#neooriginsexecute_command) to run a
Minecraft server command from a power. The example calls a datapack function
when the player kills a living entity.

```json
{
  "type": "neoorigins:action_on_event",
  "event": "kill",
  "entity_action": {
    "type": "neoorigins:execute_command",
    "command": "function mypack:on_kill_callback"
  }
}
```

The command runs at server-level permissions (level 2), positioned at and
targeting the player.

## Common pitfalls

**"My power JSON parsed but nothing happens."**
Most often the `condition` you attached is evaluating false every tick.
Swap in `{ "type": "neoorigins:constant", "value": true }` as a
placeholder condition to confirm the wiring works, then narrow it back
down. (There is no `always_true` condition; an unknown condition type
evaluates to false.)

**"My size-scaling power makes me punch through walls."**
`modify_reach` defaults to `true`, so reach tracks body size unless you turn
it off: set `modify_reach: false` on the `size_scaling` config. To claw back
a flat amount of reach for a shrunk origin without re-enabling proportional
scaling, set `reach_bonus` (in blocks) instead.

**"My origin and my class both resize me, but only one of them takes effect."**
They stack. A 1.3x origin plus a 1.25x class puts the player at 1.55x, in
either pick order, and re-picking one layer leaves the other alone. If the
last-picked layer wins instead, the build predates the cross-layer stacking
fix. `attribute_modifier` bonuses stack across layers the same way.

**"My active ability triggers but the server disagrees with the client."**
A velocity change needs `hurtMarked` to survive the client's next physics
tick. `add_velocity` and `dash` both set it for you; if the motion still
snaps back, keep the magnitude conservative (<1.5 per axis). `add_velocity`
adds to the current motion by default; `set: true` replaces it instead.

**"My action_on_event fires twice on respawn."**
Record the power ID and whether the duplicate appears only after `/reload`. Check for two definitions or two powers listening for the same event. Test once before respawn and once after it. For an addon, ensure that repeating a grant does not register another listener and that revocation removes the original one.

**"My custom power type shows as unknown."**
The type field is case-sensitive and must be fully qualified:
`"neoorigins:persistent_effect"`, not `"persistent_effect"` (a bare id
resolves to the `minecraft:` namespace). The log names the offender:
`Unknown power type '<type>' for power <id>`, with a hint when the path is
really an action or condition.

**"Packets say UI sent but players see nothing."**
Compare the client and server versions first. Check whether initial selection is intentionally skipped or automated in [gameplay settings](../GAMEPLAY_CONFIG.md). A returning player with saved choices may also skip the first-join picker. Try the operator picker command above and check both logs for a sync error.
