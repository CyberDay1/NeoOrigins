# NeoOrigins 3.0 patch notes

## v3.0.1

**Development preview compared with 2.2.48.** Covers Minecraft 1.21.1 and 26.1.x through 26.4 on NeoForge. The 26.4 build targets a beta loader. See the [upgrade guide](docs/guides/upgrade.md) for the build matrix, backups and compatibility checks.

### Players

- **Optional powers [#185](https://github.com/CyberDay1/NeoOrigins/issues/185).** Origin descriptions and evolution tiers omit powers disabled by missing `required_mods` dependencies. Unknown power IDs keep their fallback labels.
- **Consistent movement [#186](https://github.com/CyberDay1/NeoOrigins/issues/186).** Use and Attack now deliver the same initial `add_velocity` as a skill slot on a native active ability. Check any values tuned to compensate for ground friction.

- **Origin picker.** Drag the scrollbar in the two-panel list. With Class sort, click a pack name to collapse or expand it. Search finds matches inside closed packs and restores the groups when cleared.

- **Reconnecting.** XP, food and crafting modifiers from a previous session no longer carry over to a player who lost those powers. Saved resources and cooldowns survive the reconnect.

- **Waterlogged blocks [#183](https://github.com/CyberDay1/NeoOrigins/issues/183).** Water walkers can cross surface seagrass, kelp and waterlogged trapdoors. Fences and walls still block movement.

- **Fluid walking [#184](https://github.com/CyberDay1/NeoOrigins/issues/184).** Players who enter water from the side or teleport into it can swim and rise through the surface again.

- **Powder snow.** Imported [`origins:modify_type_tag` powers](docs/COMPATIBILITY.md#entity-type-tags-and-powder-snow) can let individual players walk on powder snow. Origins that previously fell below the loading threshold because of this power can appear in the picker again.

- **Targeted abilities.** Player origin and resource checks read the target in nested interactions. This resolves the Fox brush warning. Minecraft 1.21.1 also honors additional per-player tags for breathing, freezing, damage and status effects.

- **Legacy packs.** Fox v5.1.0 can load its origin advancement and settings book. The importer also understands more player conditions, named predicates and block particle formats.

- **Legacy resource bars.** Internal resource counters in legacy multiple powers no longer crowd the HUD. Packs can [opt in to a visible bar](docs/COMPATIBILITY.md#resource-bars-in-legacy-multiple-powers). Legacy power and resource references such as `*:fox/timer` now resolve in the pack namespace.

- **Mermod tails.** A compatible Mermod client can show a tail granted by `mermod:tail_style`. RGB colors now render at full opacity. The equipped necklace keeps priority. [Setup and checks](docs/COMPATIBILITY.md#mermod-tail-styles)

- **Jade mob origins.** Jade shows assigned mob origins when you enter tracking range. Older Jade builds on 26.1.x and 26.2 can use the current loot tables for shears detection. [Tested versions](docs/COMPATIBILITY.md#jade-mob-origins)

- **Link conditional resource bars.** Open **Edit HUD**, select the bottom bar, choose **Link**, then select the bar that should sit above it. Bars hidden by `hud_render.condition` appear as dimmed previews in the editor and leave no gap during play. Ready cooldowns keep their selected place in the editor. Adjust **Gap** per stack or hold **Shift** while dragging to align bars without linking. Existing layouts keep automatic spacing. [Moving and unlinking stacks](docs/concepts/cooldowns-and-hud.md#link-resource-bars-in-301)
- **Shadow Orb powers keep their own anchors.** Revoking Darkness Mage leaves Umbral's orbs in place. Each power tracks its own limit and dimension. The first active orb power to read an old list adopts it. [Save migration](docs/powers/active.md#neooriginsshadow_orb)
- **Changing worlds clears old movement flags.** A previous world's phasing state no longer remains active while the client waits for the next power sync.

### Pack authors

- **[Creator and editor checks](docs/guides/editors.md).** The creators catch duplicate power files before saving. The web editor retains tier-only files on import and export, and reads modern pack format metadata. Mob editors check the target and offer spawn reasons for the selected Minecraft version, including trial spawners. Both egg reason spellings load.

- **Origin choice callbacks.** Imported `entity_action_chosen` actions run when the player chooses the owning origin. This prevents a reward or teleport from repeating at login on 26.x. Servers can [restore the former grant timing for specific powers](docs/ADMIN_CONFIG.md#legacy-callback-timing).

- **Power editors.** The player and mob web editors now let you [switch between Form, Blocks and JSON](docs/guides/editors.md). New logical blocks include two condition slots. Both editors keep external power grants on export. In-game creators keep unfinished text and JSON when you resize the window. Scroll inside a long condition to reach nested fields.

- **Apoli drops.** [Loot replacement powers](docs/COMPATIBILITY.md#replacing-loot-tables) can roll the original table through `apoli:replaced_loot_table`. The importer accepts the old `name` and modern `value` spellings.
- **Insomnia.** [Modifier arrays and live resources](docs/COMPATIBILITY.md#modifying-insomnia) adjust phantom spawn checks without changing the player's stored rest time.

- **Legacy powers and recipes.** Origins Fantasy's flat attribute bonuses and zero-insomnia power now load. Mythic’s singular folders fill missing IDs while preferred files retain priority. Legacy embedded book and TNT recipes use the ingredient format for the running game. [Coverage and limits](docs/COMPATIBILITY.md#compatibility-additions-in-301)

- **Place beside the hit block.** `add_block` uses the hit face and checks the adjacent destination. `set_block` still targets the hit position. Block filters accept `replaceable` and the legacy spelling `replacable`. [Worked examples](docs/guides/raycasts.md)
- **Raycast hits and fire placement.** Legacy `bientity_action` damage now hits the targeted entity and credits the caster, including nested lists. Area effects also keep the actor and target in action arrays. Use `actor_action` for self-damage. Fire placed by block actions picks up nearby burnable faces immediately. [Raycast example](docs/actions/targeted.md#neooriginsraycast)
- **Imported cooldowns.** Standalone `origins:cooldown`, `apoli:cooldown` and `apace:cooldown` timers now stay off the HUD when `hud_render` is omitted. Add `"hud_render": {}` to show a bar. Native timers keep their default. [Cooldown settings](docs/powers/apoli-compat.md#originscooldown)

- **Imported raycasts stop at impact.** `origins:`, `apoli:`, `apace:` and `apugli:` raycasts now use the nearest enabled hit for both trail commands and hit actions. Add `"stop_at_hit": false` to restore full-range commands before targeting and entity priority. Native raycasts keep their previous default. [Migration guide](docs/guides/raycasts.md#check-an-old-pack)
- **Test a living target before paying a cost.** A raycast condition with `"entity": true` and `"block": false` can check a target's type and membership in the caster's set. A nearer nonmatching mob can block the check. [Entity conditions](docs/conditions/entity.md#neooriginsraycast)
- **Check older packs before editing them.** A previously unsupported condition or placement can now succeed. Supported aliases, short paths and nested powers still load. Preserve custom namespaces, particularly in actions with separate actor and target roles. [Legacy lookup](docs/COMPATIBILITY.md#legacy-action-and-condition-names)

### Server owners and addon developers

- **Development builds.** [Incremental checks](DEVELOPMENT.md#incremental-builds) reuse unchanged verification results. The origin and mob editors share the same path validation as their save handlers.

- **Cross-version checks.** Builds now check the addon API, network symbols, legacy aliases, parsers and generated schemas against a [shared compatibility contract](DEVELOPMENT.md#cross-branch-compatibility). The three sync packets that carry maps keep their existing byte format on every Minecraft version. No pack edits are needed.

- **Player sync.** NeoOrigins keeps the existing network entry points, packet formats and protocol version. Addons using the public methods and packs using HUD resources need no changes for this refactor. Servers running 26.1.x now clear the brief named-key input delay on logout along with the other session limits.

- **Trace a missing power.** Run `/neoorigins diagnose` for the final reload counts or append a power ID for its status and resource stack. The [compatibility log](docs/COMPATIBILITY.md#reading-the-reload-report) separates successful fallbacks, absent dependencies and unresolved powers.
- **Scan without a game launch.** A [standalone scanner](docs/JAVA_API.md#scan-addon-ranges) now flags malformed power JSON, duplicate definitions, virtual loot tables and custom power providers alongside existing version and placement advice.

- **Existing grants survive unrelated cleanup.** A grant made by a revoke callback during origin clearing is retained. Continue to revoke grants by their original source. [Runtime grants](docs/JAVA_API.md#granting-powers-at-runtime)
- **Check addon version ranges.** The API checks use 2.2.48 as a baseline on each Minecraft line. An addon with an exclusive upper bound of 3.0.0 still needs an updated dependency declaration. [Addon checklist](docs/JAVA_API.md#moving-a-2x-addon-to-30)
- **Valkyrie is optional.** Mythic Origins defines flight and its airborne slam separately. An [override generator](docs/COMPATIBILITY.md#optional-mythic-origins-valkyrie-fix) lets servers require Divine Wings for the slam without changing other jump powers.
- **Starting equipment keeps custom names from older packs.** The [equipment power](docs/powers/items.md#neooriginsstarting_equipment) accepts component objects alongside the existing SNBT strings. This restores the sword name from Origins: Backgrounds.
- **Check addon jars before upgrading.** The [addon scanner](docs/JAVA_API.md#scan-addon-ranges) checks version ranges and [recommends a folder](docs/guides/upgrade.md#can-i-move-an-addon-to-the-compatibility-folder) for each recognized addon. It leaves all jars untouched. The scanner identifies the [Classes Ex 1.0.1 counter](docs/COMPATIBILITY.md#classes-ex-gladiator-counter) that 3.0.1 repairs automatically in memory. Existing overrides still take priority when loaded last.

### Reloads and gameplay

Player ticks reuse the resolved power list across callbacks while checking for revocations. Changing origins scans registered attribute holders directly. The [legacy parser entry points](docs/ARCHITECTURE.md#legacy-parser-entry-points), aliases and saved landing state are preserved.

Overlapping power loaders can share an in-progress scan while processing separate JSON trees. The loaders skip absent ZIP paths and avoid repeated origin listings. Power updates also avoid unnecessary allocations during ticks and synchronization. The [benchmark guide](DEVELOPMENT.md#gameplay-benchmarks-against-2248) separates initial loads, repeated reloads and gameplay measurements. Results depend on pack size and the Minecraft build.

[Earlier 2.2 releases](PATCH_NOTES_2_2.md) · [2.0 history](PATCH_NOTES_2_0.md)
