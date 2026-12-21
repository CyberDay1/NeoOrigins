---
title: Start here
parent: Guides
nav_order: 1
---

# Start here

New to NeoOrigins? Choose an [origin](ORIGINS.md) and [class](CLASS_CATALOG.md), then press **O** to inspect your powers. The [client guide](CLIENT_CONFIG.md#built-in-keybinds) lists the default keys.

**Moving from 2.2.48 to 3.0.1** is easiest with a copy of your world and your current pack files. Start with the [upgrade checklist](guides/upgrade.md).

## I want to...

| Task | Read |
|---|---|
| Choose the right NeoForge build | [Minecraft and Java versions](guides/upgrade.md#choose-the-right-build) |
| Find out which addon jars can move to `config/originpacks/` | [Scan the mods folder](JAVA_API.md#scan-addon-ranges) and [interpret the advice](guides/upgrade.md#can-i-move-an-addon-to-the-compatibility-folder) |
| Install a mod or import a datapack | [Where each file goes](guides/upgrade.md#put-each-file-in-one-place) |
| Keep bars together as they hide and reappear | [Link bars in Edit HUD](concepts/cooldowns-and-hud.md#link-resource-bars-in-301) |
| Place beside a block or check a living target | [Raycast examples](guides/raycasts.md) |
| Edit a power or combine conditions | [Form, Blocks and JSON](guides/editors.md) |
| Create a mob origin | [Mob editor](guides/editors.md#edit-a-mob-origin) and [wolf example](MOB_ORIGINS.md#file-shape) |
| Make my first origin and power | [Getting started](guides/getting-started.md) |
| Copy a working pattern (diet, dash, aura, projectile...) | [Cookbook](COOKBOOK.md) |
| Find the power type for an effect | [Power Types](POWER_TYPES.md): one table per category |
| Learn the fields every power accepts | [Power basics](concepts/power-basics.md) |
| Give an ability a mana, stamina or hunger cost | [Give an ability a cost](guides/costs.md) |
| Make a power drain a bar while it is switched on | [Costs & upkeep](concepts/costs-and-upkeep.md) |
| Make something the player can switch on and off | [Make a toggle](guides/toggles.md), then [Toggles](concepts/toggles.md) |
| Put an ability on its own key | [Keybinds](concepts/keybinds.md) |
| Show a cooldown icon on the HUD | [Cooldowns & HUD](concepts/cooldowns-and-hud.md) |
| Run an effect when something happens (kill, hit, eat, jump...) | [`action_on_event`](powers/core.md#neooriginsaction_on_event) and [Events](EVENTS.md) |
| Look up an action or a condition | [Entity Actions](ACTIONS.md), [Conditions](CONDITIONS.md) |
| Add a class, or see what the built-in classes do | [Custom Classes](CLASSES.md), [Class Catalog](CLASS_CATALOG.md) |
| Port an Origins (Fabric) pack | [Mod Compatibility](COMPATIBILITY.md), [Migration Guide](MIGRATION.md) |
| Test a power or manage player choices | [Commands](COMMANDS.md) |
| Check an addon's dependency range | [Moving a 2.x addon to 3.0](JAVA_API.md#moving-a-2x-addon-to-30) |
| Debug a pack that loads wrong | [Test and debug a pack](guides/testing.md) |
| Tune a built-in power on my server without a datapack | [Power Overrides Config](POWER_OVERRIDES_CONFIG.md) |
| Turn origins, classes or classic mode on and off | [Content Config](CONTENT_CONFIG.md) |

## By role

- **Pack authors:** [Getting started](guides/getting-started.md), then the [Cookbook](COOKBOOK.md), with [Power Types](POWER_TYPES.md), [Actions](ACTIONS.md) and [Conditions](CONDITIONS.md) open beside it.
- **Server admins:** [Content Config](CONTENT_CONFIG.md), [Gameplay Config](GAMEPLAY_CONFIG.md), [Admin Config](ADMIN_CONFIG.md) and [Power Overrides Config](POWER_OVERRIDES_CONFIG.md).
- **Players:** the [Origin Catalog](ORIGINS.md), the [Class Catalog](CLASS_CATALOG.md) and [Client Config](CLIENT_CONFIG.md) for keys and HUD options.
- **Java and KubeJS developers:** [Java API](JAVA_API.md) and [KubeJS Integration](KUBEJS.md).
