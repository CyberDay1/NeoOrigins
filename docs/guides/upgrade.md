---
title: Upgrade to 3.0.5
parent: Guides
nav_order: 1.5
permalink: /guides/upgrade
---

# Upgrade to NeoOrigins 3.0.5

**Start with an unchanged copy of your current setup.** NeoOrigins still reads supported legacy Origins, Apoli, Apace and Apugli data. Keep the original power IDs and namespaces. A compiled addon has a separate loader check, even if all its JSON is compatible.

This guide covers upgrading from **2.2.48** or any earlier **3.0.x** release to **3.0.5** on the same Minecraft version. Check the version in the jar you installed.

## Choose the right build

Match the Minecraft version on the server and clients. These are the declared NeoForge lower bounds and the versions used to build each branch. Other installed mods may narrow the combination.

| Minecraft | Java | NeoForge minimum declared by NeoOrigins | Build target | Source branch |
|---|---|---|---|---|
| 1.21.1 | 21 | `21.1.224` | `21.1.265` | `1.21.1` |
| 26.1.2 | 25 | `26.1.2.29-beta` | `26.1.2.107` | `master` |
| 26.2 | 25 | `26.2.0.3-beta` | `26.2.0.81` | `26.2` |
| 26.3 | 25 | `26.3.0.83` | `26.3.0.95` | `26.3` |
| 26.4 and 26.4.1 (beta) | 25 | `26.4.0.6-beta` | `26.4.0.9-beta` | `26.4` |

Use the `+26.1` JAR on Minecraft 26.1.2 only. Earlier patches have no NeoForge build that meets the minimum. A Java addon built for 1.21.1 still needs a corresponding build to run on 26.x.

Use the same `+26.4` JAR for 26.4 and 26.4.1. Choose a NeoForge build for the exact Minecraft version you run. The listed compile target keeps the JAR compatible with earlier 26.4 loaders. For 26.4.1 we tested NeoForge `26.4.1.5-beta`.

## Upgrade a world

1. Stop the game or server. Back up the world, `mods/`, `config/` and any packs outside those folders together. Test on a copy, especially when a world has existing grants, class choices or evolution progress.
2. Replace the old NeoOrigins jar in `mods/`. Keep one copy for the correct Minecraft version. Use the same NeoOrigins build on clients and the server. Leave pack order and config values unchanged for the first test.
3. Start the copy. Check a returning player's origin, class and active powers before using an Orb of Origin or reassigning anything. Join with a fresh player to check the picker, unless the server intentionally skips it.
4. Activate a power with a cost. Run `/reload` while it cools down. Compare the cooldown and resource cost with your previous version, then trigger one event and check for one effect. Temporary [delay timers](../conditions/meta.md#neooriginsdelay) reset on reload. Reconnect and check the saved choices and resource values again.
5. If a check fails, record the mod, Minecraft, loader and addon versions, the affected power ID, the pack order and the relevant log lines. To roll back, stop the instance and restore the matching backup, including the world.

## Put each file in one place

| What you have | Where it goes | Important detail |
|---|---|---|
| Native NeoForge mod or compiled addon | `mods/` | Check its [NeoOrigins dependency](../JAVA_API.md#moving-a-2x-addon-to-30). Loading a new jar requires a restart. |
| Origins data in a folder, ZIP or JAR | `config/originpacks/` | The importer reads data. It cannot execute an addon's Java handlers. Keep `data/` at the pack root. |
| Datapack for one world | `<world>/datapacks/` | Include a readable [pack.mcmeta](../PACK_FORMAT.md#packmcmeta) for the target game. |
| Client textures or translations supplied separately | Client `resourcepacks/` | Enable the resource pack on the client. Server data loading alone cannot install client assets. |

If you still use the old game-root `originpacks/` folder, check it **before** adding a pack under `config/originpacks/`. The old folder is a fallback. Once the new one contains packs, the two locations are not combined. Keep one active copy of each pack.

A pack installed locally under `config/originpacks/` can also provide client resources from `assets/`. If a pack adds items through automatic item registration, install the same pack on the server and clients and restart them. Item registration happens at startup. Use `/reload` for changes to existing power data.

### Can I move an addon to the compatibility folder?

After a test restart, use `/neoorigins diagnose` to check the [final registration report](../COMPATIBILITY.md#reading-the-reload-report). Run it again after `/reload` and try the affected abilities.

**Leave a working installation in place.** If an older jar blocks startup, run the [addon scanner](../JAVA_API.md#scan-addon-ranges) on the whole `mods/` folder. A single-jar scan cannot see other mods that require the addon's ID. The scanner leaves the files where they are.

| Scanner advice | What to do |
|---|---|
| `CAN MOVE to config/originpacks/` | The jar appears to contain pack data only. Try moving it on a copy of the instance. Keep the jar intact. |
| `KEEP in mods/` | The importer cannot replace the code, loader hooks or required mod ID. Use a compatible build in `mods/`. |
| `REVIEW before moving` | Check the reported data problems, dependencies or layout before moving a copy. Check the reason and the addon's requirements first. |

The scanner flags the [Classes Ex 1.0.1 counter](../COMPATIBILITY.md#classes-ex-gladiator-counter) for review because earlier releases need a workaround. Version 3.0.1 handles the published file automatically. Check for custom overrides before moving a copy.

**Why a blocked jar can still be a candidate.** NeoForge checks declared version ranges when loading a jar as a mod. In `config/originpacks/`, NeoOrigins reads supported data and local resources directly. It does not register the addon as a mod or run its Java code. An incompatible Minecraft format, missing custom power type or broken JSON can still prevent a pack from working. See [examples from tested addons](../COMPATIBILITY.md#addon-placement-examples).

1. Stop the test instance and back it up. Keep NeoOrigins itself in `mods/`. Check the old folder fallback above.
2. Move **one** candidate from `mods/` to `config/originpacks/`. Keep a single active copy. Repeat on clients that need the assets or matching item registrations.
3. Restart the affected instances. A reload alone cannot unload a mod. Check pack priority, especially if a [world datapack overrides the addon](../COMPATIBILITY.md#classes-ex-gladiator-counter). Check the picker, exercise a power and [verify the imported pack](testing.md#checking-an-imported-pack) after reload and reconnect.
4. If content disappears or another mod needs the addon's ID, stop the copy and restore the previous installation.

## World datapack metadata

For a world datapack, save the line for your game as `pack.mcmeta` next to `data/`. In a ZIP, both belong at the top level. These examples target a single data format family. Keep a working range if you already support several versions.

| Minecraft | Complete `pack.mcmeta` for a world datapack |
|---|---|
| 1.21.1 | `{"pack":{"description":"My origins","pack_format":48}}` |
| 26.1.2 | `{"pack":{"description":"My origins","min_format":101,"max_format":101}}` |
| 26.2 | `{"pack":{"description":"My origins","min_format":107,"max_format":107}}` |
| 26.3 | `{"pack":{"description":"My origins","min_format":121,"max_format":121}}` |
| 26.4 and 26.4.1 | `{"pack":{"description":"My origins","min_format":129,"max_format":129}}` |

Resource packs use [different format numbers](../PACK_FORMAT.md#packmcmeta). Changing the metadata alone cannot port a recipe, command or Java addon between Minecraft versions.

## What changes for existing worlds

| Area | Existing behavior and upgrade checks |
|---|---|
| Respawn | Native and imported resources keep their last stored value, including zero. A missing value starts at the configured amount. Explicit death actions and switching to a different origin can still change a resource. Progress already overwritten in an older save can only be recovered from a backup. |
| Fox Origin | Existing players can keep their origin. Enable the matching client resources and check the Hunt key after login. [Setup and toggle behavior](../COMPATIBILITY.md#fox-origin-and-legacy-toggles) |
| Imported hit powers | In `origins:action_when_hit` and `origins:modify_damage_taken`, `target_action` now runs on the player who was hit and `actor_action` runs on the attacker. Remove any workaround that swapped them. [Who each action affects](../actions/bientity.md#hits-you-take) |
| Invalid conditions | A condition NeoOrigins can't read no longer turns true under `not` or `inverted`, so a power that relied on it can stop working. Check the log for condition warnings after loading. [Conditions](../CONDITIONS.md) |
| Effect levels | `has_effect` and `status_effect` check `amplifier`, `min_amplifier` and `max_amplifier` on players and mobs. Review checks that listed a level but passed at any level. [Status effects](../conditions/entity.md#neooriginsstatus_effect) |
| Cover checks | `cover` counts from the block directly overhead, one block higher than before. Lower `distance` by one to keep the old reach. [Cover](../conditions/entity.md#neooriginscover-alias-neooriginscovered_by_block) |
| Creator layers | The in-game creators save layer members in `origins/layer_additions`. Existing layer files still load. [Add a member to a layer](../PACK_FORMAT.md#add-a-member-to-one-existing-layer) |
| Inventory powers | Each inventory power now has its own storage. The next time a player logs in, the items from the old shared inventory move into the first inventory power in their origin. A player with no inventory power keeps them saved until they get one. Back up the world first: older versions can't read the new storage. [Extra inventory](../powers/items.md#neooriginsextra_inventory) |
| Losing an inventory power | Its items now go to the player's inventory, and anything that doesn't fit drops at their feet. If your pack takes the power away for a while and expects the items to stay inside, set `"recoverable": false`. [Extra inventory](../powers/items.md#neooriginsextra_inventory) |
| Imported cooldowns | An omitted `hud_render` now hides the timer in play and Edit HUD. To keep a visible bar, add `"hud_render": {}` or use `neoorigins:cooldown` for the native style. [Cooldown examples](../powers/apoli-compat.md#originscooldown) |
| Resource bars | Saved independent layouts stay independent. To close gaps between conditional bars, [link bars in Edit HUD](../concepts/cooldowns-and-hud.md#link-resource-bars-in-301). The setting belongs to the client. |
| Shadow Orb | Umbral and Darkness Mage keep separate limits, positions and dimensions. Older saves have one unnamed list. The first Shadow Orb power to tick or place adopts that list in the current dimension. [Save behavior](../powers/active.md#neooriginsshadow_orb) |
| Changing worlds | Disconnecting clears cached client power and phasing flags before the next sync. A first join with no earlier world is a different case. |
| Optional powers | Missing `required_mods` dependencies hide the power in the origin and tier lists. A genuinely missing ID can still show a fallback name. |
| Vanilla-key movement | Retest `add_velocity` values increased to compensate for the weaker vanilla-key push. The same values now work for skill slots, Use and Attack. |
| Mob origins | Both egg reason spellings load. Choose the target version in the [editor](editors.md#edit-a-mob-origin) and review 26.x-only spawn reasons before exporting to 1.21.1. |
| Raycasts | Imported raycast actions now stop at the nearest enabled hit. Add `"stop_at_hit": false` for full-range commands and entity priority. Native raycasts keep their existing behavior. Entity-only conditions and previously unsupported block operations can now succeed. [Check affected powers](raycasts.md) before enabling them on a live server. |
| Mythic Origins | The optional [Valkyrie override](../COMPATIBILITY.md#optional-mythic-origins-valkyrie-fix) ties the slam to Divine Wings. The addon retains its own behavior by default. |

<a id="if-an-addon-excludes-301"></a>
<a id="if-an-addon-excludes-302"></a>
<a id="if-an-addon-excludes-303"></a>
<a id="if-an-addon-excludes-304"></a>

## If an addon excludes 3.0.5

Check the **addon ID** and both versions in the NeoForge error. The range `[2.0.0,3.0.0)` excludes 3.0.5 even if the Java code is compatible. Check for an updated addon for your **Minecraft version**. If its range already accepts 3.0.5, leave it alone. Changing the range cannot supply a missing dependency or port a mod between Minecraft versions.

Check [where the scanner recommends installing the jar](#can-i-move-an-addon-to-the-compatibility-folder). A data-only candidate can be tested in the compatibility folder without a loader override. For an addon that needs to stay in `mods/`, the author should test both releases before updating the dependency range.

### Try a single blocked addon on a copy

NeoForge has a per-addon override. This relaxes the addon's dependency constraint on NeoOrigins, including its minimum version. It can allow an incompatible addon to start. Use this only to test an upper bound after checking the Minecraft version, loader and other dependencies. Leave explicitly incompatible mods and unknown errors alone.

1. Stop a **disposable copy** of the instance with NeoOrigins installed. Back up its `config/fml.toml`. Keep your live instance unchanged.
2. If the file has `dependencyOverrides = {}`, replace that empty entry with the table below. If it already has a `[dependencyOverrides]` table, add just the addon entry there. Preserve other entries. Replace `example_addon` with the exact mod ID of the addon requesting NeoOrigins.

```toml
[dependencyOverrides]
example_addon = ["-neoorigins"]
```

3. Restart the test instance. Check the log for the specific dependency override. A server setting does not change a client's loader checks. Check each affected side.
4. Verify the origin, grants, costs and effects, run `/reload`, reconnect, then [compare with 2.2.48](testing.md#check-301-against-2248). Stop on any startup, linkage or gameplay error.
5. Stop the copy and restore the original config. Retest an updated addon without the override.

In the five test environments the loader rejected an addon restricted to versions below 3.0.0, then accepted that same fixture with the scoped override. This result covers the fixture only. NeoOrigins never changes the loader configuration for you.

## Troubleshoot by symptom

| Symptom | First check |
|---|---|
| Loader refuses to start | Read the dependency error. Check the [addon range and test options](#if-an-addon-excludes-305) before changing any files. |
| Origin missing from the picker | Check the layer entry and `[Compat] Hiding origin` in the server log. The [starter guide](getting-started.md#4-check-your-work) explains the default filter. |
| Origin loads but an ability is missing | Follow the power ID through `logs/neoorigins-compat.log` and the server log. A first-pass skip can be followed by a successful translation. [Check an imported pack](testing.md#checking-an-imported-pack). |
| Power is held but does nothing | Check its key, condition, cost and cooldown. For Sword Immortal, test a vanilla sword in the main hand, then the addon item and its `minecraft:swords` tag. |
| Effect fires twice | Check for duplicate installations and repeat the test before and after `/reload`. Include the source ID when reporting API grants. |

Pack authors can use the [migration tables](../MIGRATION.md) for selective conversions. Addon authors can use the [binary compatibility checklist](../JAVA_API.md#moving-a-2x-addon-to-30).
