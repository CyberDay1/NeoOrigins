# NeoOrigins 3.0 patch notes

## v3.0.1

Resource bars can now move together as they appear and disappear. Pack authors can switch between visual blocks and JSON while editing a power. If an older pack loads with a missing ability, `/neoorigins diagnose` helps you trace it to its source.

This release covers changes since **2.2.48**. Use **Java 21** for Minecraft **1.21.1** and **Java 25** for **26.1.x, 26.2, 26.3 and 26.4**. The 26.4 build targets a beta version of NeoForge. See the [build and loader versions](docs/guides/upgrade.md#choose-the-right-build).

[Player changes](#hud-and-origin-selection) · [Editors](#creating-and-editing-packs) · [Pack changes](#changes-to-check-in-existing-packs) · [Addons](#addons-and-integrations) · [Server tools](#server-tools-performance-and-addon-development)

### Before you upgrade

1. **Test a copy of your world.** Back up your world, mods, configs and packs together. Install the matching NeoOrigins build on clients and the server. Keep your current pack order, IDs and namespaces. Check an existing character before changing any selections.
2. **Check compiled addons.** An addon declaring `[2.0.0,3.0.0)` excludes 3.0.1. NeoForge checks that range before the addon runs. Look for an updated build for your Minecraft version or [scan the entire mods folder](docs/JAVA_API.md#scan-addon-ranges).
3. **Keep one copy of each pack.** Leave working installations in place. If an addon blocks startup, check the scanner's advice before trying a data-only jar in `config/originpacks/`. Addons that run Java code or supply a required mod ID need a compatible build in `mods/`. [Placement and rollback guide](docs/guides/upgrade.md#can-i-move-an-addon-to-the-compatibility-folder)

### HUD and origin selection

- **Link bars in Edit HUD.** Select the bottom bar, choose **Link**, then click the bar that belongs above it. For example, if mana sits between heat and stamina, hiding mana brings the other two bars together. Existing layouts stay independent until you link them.
- **Arrange bars even when they're inactive.** Temporarily hidden resources appear as dimmed previews. Ready cooldowns keep their place in the stack. Adjust **Gap** from 0 to 32 GUI pixels or reset it to **Auto**. Hold **Shift** while dragging to align bars without linking them. [HUD controls](docs/concepts/cooldowns-and-hud.md#link-resource-bars-in-301)
- **Find origins in large packs.** Drag the scrollbar in the two-panel picker. With **Class** sorting, click a pack name to collapse or expand it. Search includes collapsed packs and restores your groups when cleared.
- **See the powers you can use.** Origin details and evolution tiers hide powers disabled by missing `required_mods` dependencies. Unknown IDs still show fallback names so you can spot a missing definition. [#185](https://github.com/CyberDay1/NeoOrigins/issues/185)

### Gameplay fixes

- **Water walking.** Cross surface seagrass, kelp and waterlogged trapdoors without getting caught. Fences and walls still block movement. If you enter water from the side or teleport underwater, you can swim back to the surface. [#183](https://github.com/CyberDay1/NeoOrigins/issues/183) and [#184](https://github.com/CyberDay1/NeoOrigins/issues/184)
- **Movement abilities.** A native active ability using `add_velocity` now gives the same initial push on Use, Attack and a skill key. Retest values you increased to compensate for ground friction. [#186](https://github.com/CyberDay1/NeoOrigins/issues/186)
- **Powder snow.** An imported `origins:modify_type_tag` power can let its holder walk on powder snow. Origins previously hidden because this power failed to load can appear again. Minecraft 1.21.1 also honors per-player tags in more breathing, freezing, damage and effect checks. [Supported tag checks](docs/COMPATIBILITY.md#entity-type-tags-and-powder-snow)
- **Shadow Orbs.** Umbral and Darkness Mage keep separate anchors, limits and dimensions. Revoking one leaves the other's orbs intact. On an older save, the first Shadow Orb power to use the shared list adopts it in the current dimension. [Save details](docs/powers/active.md#neooriginsshadow_orb)
- **Reconnecting and switching worlds.** Disconnecting clears old phasing flags and stale XP, food and crafting modifiers. Minecraft 26.1.x also clears the short delay on named key inputs. Saved resources and cooldowns survive reconnecting.

### Creating and editing packs

- **Edit a power as JSON.** Switch between **Form**, **Blocks** and **JSON** in the [web editor](https://cyberday1.github.io/NeoOrigins/editor/). Copy a power or duplicate it under a new ID. If an edit leaves invalid JSON, fix it or restore the last valid version before switching views.
- **Connect nested conditions.** New logical blocks start with two condition slots. For example, drop `has_effect` and `fall_flying` into an `and` block, then add more slots as needed. [Step-by-step example](docs/guides/editors.md#combine-two-checks)
- **Keep tier powers at the right level.** Web exports retain external power references and files used only by `tier_powers` without granting them at tier zero. The importer reads modern pack format metadata. Each export covers one selected origin or class, so keep unrelated files from the original pack. [Import and export checklist](docs/guides/editors.md#keep-an-existing-pack-intact)
- **Protect unfinished work.** In-game creators keep text and unfinished JSON when you resize the window or change GUI scale. Scroll inside long conditions to reach nested fields. The editors catch duplicate power filenames before they can overwrite each other.
- **Choose a mob target and spawn reason.** The mob editors check for one target type, tag or list and offer the spawn reasons for your game version, including trial spawners. Both `spawn_egg` and `spawn_item_use` load. The web editor flags 26.x-only choices when you switch to 1.21.1. [Build a wolf origin](docs/MOB_ORIGINS.md#file-shape)

### Changes to check in existing packs

- **Imported raycasts stop at the nearest enabled hit.** With block hits enabled, a wall four blocks away now cuts a 20-block particle trail down to four blocks. This applies to `origins:`, `apoli:`, `apace:` and `apugli:` raycast actions. Set `"stop_at_hit": false` to restore full-range commands before targeting and the previous entity priority. Native `neoorigins:raycast` keeps that behavior by default. [Raycast migration examples](docs/guides/raycasts.md#check-an-old-pack)
- **Imported cooldown bars are opt-in.** Standalone `origins:cooldown`, `apoli:cooldown` and `apace:cooldown` powers now stay off the HUD when `hud_render` is absent. Add `"hud_render": {}` to display the timer. Native cooldowns keep their default. [Cooldown settings](docs/powers/apoli-compat.md#originscooldown)
- **Internal counters stay off the HUD.** Inside an Origins or Apoli `multiple` power, a resource with neither `hud_render` nor `hidden` still works as a counter. To show it, add `"hud_render": {"should_render": true}` to the child. [Visibility rules](docs/COMPATIBILITY.md#resource-bars-in-legacy-multiple-powers)
- **Choices and grants have separate callbacks.** Imported `entity_action_chosen` runs when the player chooses the owning origin. On 26.x, logging back in no longer repeats a choice reward or teleport. For setup that must run on every grant or login, use `entity_action_gained` or list specific power IDs under [`compat_callbacks.chosen_on_grant`](docs/ADMIN_CONFIG.md#legacy-callback-timing).

### Actions and conditions

- **Hit the intended target.** Direct `origins:damage` inside a raycast's `bientity_action` damages the target and credits the caster, even inside `origins:and`. Use `origins:actor_action` for intentional self-damage. Nested area actions also keep the actor and target separate. [Damage and fire example](docs/actions/targeted.md#neooriginsraycast)
- **Place against a block face.** `add_block` checks the adjacent position on the face you hit. `set_block` still changes the hit position. Block filters accept both `replaceable` and `replacable`. Placed fire immediately reflects nearby burnable faces. [Placement example](docs/guides/raycasts.md#place-a-block-on-the-face-you-hit)
- **Check a living target before spending a resource.** Set both `"entity": true` and `"block": false` on a raycast condition to test the nearest living target's type or membership in the caster's set. A closer mob that fails the condition blocks the check. [#160](https://github.com/CyberDay1/NeoOrigins/issues/160) · [Condition reference](docs/conditions/entity.md#neooriginsraycast)
- **Resolve legacy references.** Nested origin and resource checks now read the targeted player. In a file from `mypack`, `*:fox/timer` resolves to `mypack:fox/timer`. Explicit namespaces keep their meaning. The importer keeps existing [parser entry points](docs/ARCHITECTURE.md#legacy-parser-entry-points) and supported aliases. [Legacy lookup rules](docs/COMPATIBILITY.md#legacy-action-and-condition-names)

### Addons and integrations

- **ThDilos Fox Origin v5.1.0.** The root advancement and settings book now work through the importer. Brush interactions check the Fox holder's resources. Support is partial. Check client overlays and book links with the pack's assets installed. [#182](https://github.com/CyberDay1/NeoOrigins/issues/182)
- **Origins Classes Ex 1.0.1.** NeoOrigins repairs the published Gladiator counter's missing comma in memory. The original jar stays intact and higher-priority overrides still win. [Counter details](docs/COMPATIBILITY.md#classes-ex-gladiator-counter)
- **[Mermod](docs/COMPATIBILITY.md#mermod-tail-styles).** A compatible Mermod installation can display tails from `mermod:tail_style`. RGB colors render at full opacity and an equipped necklace takes priority.
- **[Jade](docs/COMPATIBILITY.md#jade-mob-origins).** Jade shows assigned mob origins as you enter tracking range. Older builds on 26.1.x and 26.2 can read current loot tables for shears drops.
- **Origins Fantasy and Backgrounds.** [Legacy attribute bonuses and recipes](docs/COMPATIBILITY.md#compatibility-additions-in-301) load again, including the book and TNT recipes. [Starting equipment](docs/powers/items.md#neooriginsstarting_equipment) keeps custom names from older packs. [Insomnia modifiers](docs/COMPATIBILITY.md#modifying-insomnia) stack and read live resources for phantom checks without changing saved rest time.
- **[Apoli loot replacements](docs/COMPATIBILITY.md#replacing-loot-tables).** A replacement can roll the original table through `apoli:replaced_loot_table` with either `name` or `value`.
- **Mythic Origins.** The importer checks older singular folder names for missing definitions. Files in the preferred folders still win. Servers can use an [optional Valkyrie override](docs/COMPATIBILITY.md#optional-mythic-origins-valkyrie-fix) to require Divine Wings for the slam. The addon's default behavior is unchanged. [#164](https://github.com/CyberDay1/NeoOrigins/issues/164)

### Server tools, performance and addon development

- **Trace a missing power.** Run `/neoorigins diagnose` after startup or reload. For example, `/neoorigins diagnose origins_classes_ex:kill_count_two` shows the Gladiator counter and its source packs in priority order. The `FINAL` section of [`logs/neoorigins-compat.log`](docs/COMPATIBILITY.md#reading-the-reload-report) distinguishes recovered powers, missing dependencies and definitions that failed to load.
- **Inspect addons before launch.** The [standalone scanner](docs/JAVA_API.md#scan-addon-ranges) checks dependency ranges and installation folders. It also flags malformed power JSON, duplicate definitions, virtual loot entries and custom power providers. It leaves the files untouched.
- **Less repeated work.** Power loaders share overlapping file scans and skip missing ZIP folders. Player ticks reuse the active power list while checking for revocations. Sync updates reuse unchanged data. The [benchmark guide](DEVELOPMENT.md#gameplay-benchmarks-against-2248) separates first loads, reloads and gameplay because results vary by pack size and Minecraft version.
- **Addon compatibility.** The public network entry points, protocol version and packet formats stay the same. [Cross-version checks](DEVELOPMENT.md#cross-branch-compatibility) compare the addon API against 2.2.48 and check aliases, parsers and schemas across all five builds. Test your [addon's declared range](docs/JAVA_API.md#moving-a-2x-addon-to-30) separately. [Incremental builds](DEVELOPMENT.md#incremental-builds) reuse unchanged verification results.
- **Power ownership.** A new grant made by a revoke callback survives unrelated origin cleanup. Revoke each grant by its original source. [Runtime grants](docs/JAVA_API.md#granting-powers-at-runtime)

### Documentation

The [upgrade guide](docs/guides/upgrade.md), [editor walkthrough](docs/guides/editors.md), [raycast examples](docs/guides/raycasts.md) and [pack testing checklist](docs/guides/testing.md) cover the changes above. The [mob origin guide](docs/MOB_ORIGINS.md) now covers spawn probabilities, drops, targeting and the limits of mob-compatible powers.

[Earlier 2.2 releases](PATCH_NOTES_2_2.md) · [2.0 history](PATCH_NOTES_2_0.md)
