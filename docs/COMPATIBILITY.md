---
title: Mod Compatibility
parent: "Guides"
nav_order: 8
---

# NeoOrigins Mod Compatibility

NeoOrigins ships with built-in support for a number of other mods. Every
integration is a **soft dependency**: each is gated behind a mod-list check (or
runtime reflection, an optional mixin, or the other mod's own plugin discovery),
so none of these mods are required. If a mod is absent the
integration simply stays dormant. NeoOrigins runs normally without it.

If a prose doc disagrees with the code, the code wins.

---

## Player and HUD sync

The 3.0.1 network refactor keeps the public methods on `NeoOriginsNetwork` and the existing payload classes, IDs and codecs for each Minecraft version. Continue using matching client and server builds. This preserves the network interface within each version and does not override a loader's addon version checks.

- `syncToPlayer` sends chosen origins first, then restores resource bars before sending active powers, abilities and the night vision setting. A resource with no regeneration still appears after a reconnect.
- `syncActivePowersToPlayer` refreshes the owner's powers, slots and food overrides. It also updates tracking clients with the player's morph, armor visibility, wings and power data. A movement condition change triggers an immediate update. Other watched tags and morph changes can wait up to five ticks.
- `sendTrackingStateTo` gives a new viewer a fresh view of the tracked player. It leaves the owner's last sync untouched.

Addon code should use the public methods. The private handler implementations have moved. A mixin targeting an internal method needs a separate check against its Minecraft version.

## First join with another setup screen

If another mod has a setup screen open when you join, finish that setup first. For example, you can choose your Townstead settings before picking an origin. If setup opens over the origin picker, NeoOrigins waits until the screen clears and then checks which layers still need a choice. You keep the choices you already confirmed.

The client drops a waiting prompt when the server marks selection complete or you disconnect. Orb use, forced reselection and requests for specific layers still open immediately. [Dragon Survival's species screens](#dragon-survival) keep their separate client setting.

## Datapack formats

| Mod / format | What NeoOrigins does | Notes |
|---|---|---|
| **Origins / Apoli** | Reads Origins-format origin and power datapacks and translates them into NeoOrigins powers at load time. | Most power types are supported directly; a few translate with reduced fidelity. Check the final reload report for powers that could not register. Unsupported actions can also leave a registered power with reduced behavior. Action and condition fields are accepted in both Apoli forms: a single object or an array (an array is an implicit all-of). Apoli's `command` action verb dispatches as `execute_command`, subject to the same command blacklist. |
| **Apugli / Apace** | Legacy power-type vocabularies are remapped to the 2.0 type names. | See [MIGRATION.md](MIGRATION.md) for the remap table and the known DSL gaps. |

For supported data, NeoOrigins can read a pack without the upstream mod installed. An addon that defines custom Java behavior still needs compatible code in `mods/`. Consult the [3.0.1 installation table](guides/upgrade.md#put-each-file-in-one-place) before moving files.

The older game-root `originpacks/` folder is a fallback when `config/originpacks/` is absent or empty. Once the new location has packs, the old location is ignored and a warning identifies it. Keep one active copy of each pack.

---

## Addon placement examples

Use the [scanner](JAVA_API.md#scan-addon-ranges) on your installed versions. The following results come from the 1.21.1 jars tested for 3.0.1. New releases can package different content, and another installed mod may require an addon's ID.

| Addon and file version | Advice | What to verify |
|---|---|---|
| Origins Backgrounds 1.0.2 | Review | Check the virtual Apoli fishing table and the Retainer's sword. |
| Origins Classes Ex 1.0.1 | Review | 3.0.1 recognizes the [Gladiator counter](#classes-ex-gladiator-counter) and repairs the missing comma in memory. |
| Origins Fantasy 1.1.2 | Can move | Check conditional bonuses and any optional integrations. |
| Origins Furries 1.0.0 | Can move | Check layer entries and item conditions. |
| Origins More Backgrounds 1.0.2 | Review | Check the virtual Apoli butcher table. |
| Mythic Origins 1.1.3 | Keep in `mods/` | The jar contains Java flight logic. Importing data alone loses that behavior. |
| Mermod 3.3.2 | Keep in `mods/` | Test [tail styles](#mermod-tail-styles) with a compatible client and server. |

We tested these jars in `mods/` on 1.21.1 and checked copies of the five data-only addons in `config/originpacks/`. Pack priority can change when a jar moves. With 3.0.1, the original Classes Ex counter worked at startup and after `/reload` without a corrective pack, both as a 1.21.1 mod and as imported data on 26.x.

On 26.x we tested the five data-only addons and Mythic Origins through the importer. A data import cannot verify Java behavior on a different Minecraft version. Follow the [move and rollback steps](guides/upgrade.md#can-i-move-an-addon-to-the-compatibility-folder) on a test copy.

## Reading the reload report

Run `/neoorigins diagnose` as an operator after startup or `/reload`. Translated and recovered powers are subsets of loaded content and can overlap. A group expanded into item stacks counts as successful when all its children registered.

Open `logs/neoorigins-compat.log` on the server. The original `PASS`, `SKIP`, `FAIL` and summary lines count attempts. Look for `FINAL` to see what survived both loaders.

| Report line | Meaning and next step |
|---|---|
| `LOADED AFTER FALLBACK` | The first translation declined or failed and a later handler registered the power. |
| `REQUIRED MODS ABSENT` | The `required_mods` gate excluded the power. Install the integration only if you want that feature. |
| `UNLOADED` | Check the type, configuration and any required provider. For `mermod:tail_style`, check that Mermod is installed. |
| `MISSING` | A loaded origin references an unavailable power. Mod-gated references are counted separately. |
| `REPAIRED` | The reader recognized the published Classes Ex counter and fixed it in memory. The line identifies the source pack. |
| `SHADOWED` or `LEGACY PATH` | A preferred folder won or a singular file filled a gap. Check pack order with the command below. |
| `HIDDEN` | The origin fell below the configured minimum fraction of working powers. |

Try `/neoorigins diagnose origins_classes_ex:kill_count_two`. Within each file path, the last pack listed has the highest priority. If you use a custom override, check that it appears after Classes Ex. A generated child can lack a direct file. Look up its parent for the source pack. Check the server log for action, recipe and loot warnings too. Power registration alone cannot verify those behaviors.

## Legacy Origins packs

### Compatibility additions in 3.0.1

- Legacy `origins:attribute_modifier` uses the existing attribute parser, including flat `attribute`, `amount` and `operation` fields. The same spelling works under `apace`, `apoli` and `apugli`. The native `neoorigins:attribute_modifier` keeps its own codec.
- [Insomnia modifiers](#modifying-insomnia) now combine across active powers and support live resources. The saved rest statistic stays unchanged.
- Inline recipe powers reuse the ingredient conversion for the current Minecraft version. The Backgrounds book and Fantasy TNT recipes still require their owning powers.
- More Backgrounds ships a legacy global loot index. Minecraft 1.21.1 can resolve the requested `neoorigins:kill_loot_drops` definition when that index enables it. On 26.x the importer ignores the obsolete index and keeps the individual modifiers.
- [Loot replacements](#replacing-loot-tables) support the virtual `apoli:replaced_loot_table` entry. A matching power must select the table.
- [Mermod tail styles](#mermod-tail-styles) use the installed renderer and respect necklace priority.

In 3.0.1, review [raycast conditions and placement](guides/raycasts.md#check-an-old-pack) if an imported ability depended on a previously unsupported operation. Check [Shadow Orb ownership](powers/active.md#neooriginsshadow_orb) if an addon gives a player more than one such power.

Try the original pack first. Put the zip in `config/originpacks/` and start a
test world. NeoOrigins adapts supported older folder names and JSON formats
as it reads the pack. The original zip stays untouched. The log reports each
kind of repair once per pack.

The table covers file and syntax repairs. [Power translation](#imported-power-ids)
is a separate step. A pack can load while an individual power still needs a
mod, an unsupported action or a manual edit. See the [migration tables](MIGRATION.md)
for known differences.

| Legacy form | Why it breaks | What NeoOrigins does |
|---|---|---|
| Plural data folders (`functions/`, `recipes/`, `loot_tables/`, `advancements/`, plural `tags/` subfolders…) | 1.21 renamed every one of these to its singular form, so vanilla's loaders never look in the legacy folder and simply never see the content. The pack loads without error and does nothing. | Serves the legacy folders under their modern names on both access paths: a missed modern lookup falls through to the legacy path, and directory listings rewrite legacy locations into modern ones. Thirteen folders are mapped. Modern content wins wherever a pack ships both. |
| `minecraft:set_nbt` loot function | Removed in 1.20.5. The whole loot table fails to parse ("Unknown registry key"), and that cascades into every function and advancement referencing the table, so items the pack hands out become unobtainable. | Retargets the function to `minecraft:set_custom_data`, which takes the identical `tag` field. Applied only to JSON under `loot_table/`, `loot_tables/`, `item_modifier/` and `item_modifiers/`, and only when the file text actually contains `set_nbt`. See the note on `set_nbt` below the table. |
| Item modifier files in the 1.20 format (`set_attributes`, `set_lore`, old `enchantments` and `nbt` checks, `apoli:add_power`) | The game rejects the whole file, so any `item modify` command using it does nothing. | Converts the file to the current format. `apoli:add_power` attaches the power to the item, as `apoli:stack_powers` does. |
| `biome` in an advancement's `location` check | The field is now `biomes`. The old name is ignored, so the advancement could be earned in any biome. | Renames the field when the check belongs to an advancement trigger. |
| `"bold": "true"` in a `title` command | Text formatting now needs `true` without quotes, so the command fails. | Removes the quotes when the command runs. |
| Item stacks written `{"item": ...}` in a recipe result or an advancement icon, and ingredient objects such as `{"item": ...}` or `{"tag": ...}` | 1.20.5 renamed the stack's `item` field to `id`, and 1.21.2 reduced an ingredient to an item id, a `#tag` or a list of item ids. A recipe or advancement in the old shape fails to load. | For packs in `originpacks/`, renames `item` to `id` in the `result` of a vanilla recipe type and in an advancement's `display.icon`, and rewrites vanilla recipe ingredients into the id, `#tag` or id-list form. An ingredient list that mixes in a tag has no modern equivalent and is left alone, as is a result carrying legacy `nbt`, because dropping it would craft a different item. World datapacks are not rewritten. |
| Loot data in the pre-26.3 shape: `condition` and `function` keys, `conditions` and `functions` lists, a predicate or item modifier written as a bare array, an untyped `{"min": ..., "max": ...}` number | 26.3 keys loot conditions and functions on `type`, holds one `condition` and one `modifier` where the old format held lists, and requires a `type` on every number provider. Predicates, item modifiers, loot tables, recipes and advancements are strict registries now, so one file in the old shape stops the server from starting. | For packs in `originpacks/`, renames the keys, folds a list into one entry (wrapped in `minecraft:all_of` or `minecraft:sequence` when it holds several), wraps a bare array the same way, and types an untyped min/max number as `minecraft:uniform`. A child advancement's `background` is dropped too: 26.3 rejects it, and earlier versions only ever drew the root's. World datapacks are not rewritten. |
| A `fire_projectile` tag whose `Item` is written as 1.20 item NBT (`Count`, `tag:{Potion:...}`) | 1.20.5 changed how an item stack is stored, so the old `Item` compound was read without its `tag` and a potion projectile flew with no effect. | The legacy `Item` is rebuilt as a stack when the projectile is fired: `Count` carries over, and `Potion`, enchantments and the other legacy keys map onto data components exactly as they do for legacy `give` NBT. |
| `attribute ... modifier add <uuid> <name> <value> <operation>` in an `.mcfunction` | 1.21 identifies a modifier by an id instead of a UUID and a name, and renamed the operations, so the function failed to load. | The name is dropped and the UUID is kept as the modifier id, so the pack's own `modifier remove <uuid>` still matches. `add`, `multiply_base` and `multiply` become `add_value`, `add_multiplied_base` and `add_multiplied_total`. |
| `attribute <target> generic.<name>`, `gamerule <camelCase>`, a bare `particle flash`, `summon minecraft:potion` and the `horse.saddle` slot in an `.mcfunction` | 26.x dropped the `generic.` prefix from attribute ids, moved game rules to snake_case registry ids, made `flash` a coloured particle, split the thrown potion into splash and lingering entities and moved the saddle to its own `saddle` slot. Each of these stops the function loading, and a broken function in `#minecraft:tick` breaks the whole tag. | The attribute argument loses its `generic.` prefix, a game rule takes the id vanilla's own world upgrade gives it (with the value flipped for the rules that were inverted, such as `disableRaids` to `raids`), `flash` gets an opaque white colour, the potion becomes `splash_potion`, or `lingering_potion` when the command's NBT names a lingering potion item, and `horse.saddle` becomes `saddle`. Sound ids and NBT that merely mention `generic.` are left alone. |
| `block_state:{Name:...,Properties:{...}}` on a block particle in an `.mcfunction` | 26.3 renamed the block state keys to `id` and `properties`, so the function failed to load. | The two keys are renamed inside a block-type particle's `block_state`. Other NBT is left alone. |
| An origin `icon` naming a renamed item (`minecraft:scute`, `minecraft:chain`) | The item id no longer exists, so the icon fell back to stone. | For Origins-format origins, the renamed id is mapped to the current one (`minecraft:turtle_scute`, `minecraft:iron_chain`) before the icon is read. |
| `"exclude_random": true` on a layer | Origins read `exclude_random` only when it was a list and ignored any other value. NeoOrigins expects a list, so the layer logged a parse warning. | A value that is not a list is ignored, as in Origins. A list is read as before. |
| The `alternative` loot condition | Renamed `any_of` before 1.21, so a loot table, predicate, item modifier or advancement using it failed to load. | For packs in `originpacks/`, `alternative` becomes `minecraft:any_of` with the same `terms`. |
| A tag loot entry keyed on `name`, and a bare entity predicate or condition list in an advancement criterion's entity fields | 26.3 keys a tag entry on `items` (a `#tag`) and reads a criterion's `player`, `entity` and similar fields as one loot condition. Either shape stops the server starting. | For packs in `originpacks/`, a tag entry's `name` becomes `items: "#<tag>"`, and a criterion's condition list becomes one condition (in `all_of` when it holds several). A bare entity predicate is wrapped in `entity_properties` when every key it uses still exists in 26.3; one keyed on `type` is ambiguous and left alone. |
| Tag entries naming a renamed or split id (`minecraft:chain`, the `minecraft:boat` and `minecraft:potion` entities) | The id no longer exists, so the whole tag failed to load. | For packs in `originpacks/`, item and block tags get `minecraft:iron_chain`; entity tags get `#minecraft:boat`, which holds every boat type the old entity covered, and both `minecraft:splash_potion` and `minecraft:lingering_potion`. An entry's `required` flag is kept. |
| Any originpack registry entry the rewrites above cannot repair: a recipe, advancement, predicate, item modifier or loot table, or a worldgen, dimension or other data-driven registry entry | 26.3 loads recipes, advancements and loot data as strict registries, as it does worldgen and dimensions, so one unreadable file stops the server starting. | The entry is skipped with a warning naming the pack, the registry and the entry id, and loading carries on without it. An entry that overrides one with the same id from the game or another pack is dropped, not replaced by the original, and anything that refers to a skipped entry can still fail through that reference. Tags and functions are not covered. Entries from any other pack still fail the way vanilla fails them. |
| `origins:fire_projectile` / `apace:fire_projectile` with `"entity_type": "minecraft:potion"` | 26.x has no `minecraft:potion` entity: the thrown potion is now two entities, `minecraft:splash_potion` and `minecraft:lingering_potion`. The power was refused at load as an unknown entity type. | Throws `minecraft:splash_potion`, or `minecraft:lingering_potion` when the power's `tag` mentions `lingering_potion`, which is how such a power picked a lingering potion before the split. This applies to the power type in any pack, not only `originpacks/`. The `fire_projectile` action is not remapped: give it the new entity id. |
| `origins:starting_equipment` with a singular `stack` | Packs in the wild use both the singular `stack` and the plural `stacks`. NeoOrigins read only `stacks`, so a pack using the singular spelling was skipped and granted nothing. | Reads `stacks` when present, otherwise promotes a single `stack` object to a one-element list. A power carrying neither is still skipped with a warning. |
| `origins:prevent_entity_render` / `apace:prevent_entity_render` | The type had no NeoOrigins equivalent, so it was logged as unsupported and became a no-op. | Maps onto the native `neoorigins:prevent_entity_render`, carrying `entity_condition` and `bientity_condition` through unchanged. See [Vision, rendering & HUD](powers/visuals.md#neooriginsprevent_entity_render) for the native type's behaviour and limits. |
| `origins:entity_glow` / `apoli:entity_glow` / `apace:entity_glow` | It went to a handler that gave the **holder** the Glowing effect, so everyone saw the holder glow and the holder saw nothing new. In Apoli the holder sees the matching entities outlined, and nobody else does. | Maps onto the native `neoorigins:entity_glow`, carrying `entity_condition`, `bientity_condition`, `use_teams`, `red`, `green` and `blue` through unchanged. Both conditions take only verbs that can be tested against an arbitrary entity (see [Vision, rendering & HUD](powers/visuals.md#neooriginsentity_glow)); one that uses anything else loads, warns and outlines nothing. `origins:self_glow` still goes to the old handler, which makes the holder glow for everyone and ignores its `entity_condition`, `bientity_condition`, `use_teams` and colour fields. |
| `origins:conduit_power_on_land` (as a type, or the bare id) | It granted permanent water breathing, night vision and Haste. In Origins it grants no effect: it only lets an active conduit reach the holder out of water. | Maps onto the native `neoorigins:conduit_power_on_land`. The type has no fields to carry. |
| The bare `origins:master_of_webs` id | A pack referencing Origins' Master of Webs without shipping the file got `wall_climbing`, which climbs every wall. | Now gets `neoorigins:cobweb_affinity` with `climb` on: no cobweb slowdown and climbing inside webs. The bare id can stand for one power only, so the rest of Master of Webs (webbing on hit, sensing creatures in webs, cobweb crafting) is not supplied this way. A pack that ships its own `master_of_webs.json` is translated from that file instead. |
| The `#origins:ranged_weapons` and `#origins:shields` item tags | The Origins mod ships both tags and NeoOrigins did not, so a pack tag that names either one was missing a reference and failed to load. | Both ship under the `origins` namespace with the Origins contents: `ranged_weapons` holds the bow, crossbow and trident, and `shields` holds the shield. Each also takes in the matching common tags as optional entries (`#c:tools/bow`, `#c:tools/crossbow` and `#c:tools/ranged_weapon`; `#c:tools/shield`), so modded bows, crossbows and shields count too. |
| Blazeborn's `damage_from_snowballs` (a `modify_damage_taken` add with a `projectile` damage condition, or the bare id) | The translation dropped the projectile check, so the add became a 4x multiplier on all incoming damage, and it still never reached a snowball: a snowball hits a player for 0, and no damage event fires for a 0 hit. The bare id was not recognized. | Maps onto the native `neoorigins:projectile_vulnerability` with the condition's `projectile` and the modifier's value as `amount`. Only that shape is rewritten, and the match is exact: a flat add (`addition`, `add_base_early` or `add_base_late`) of a positive amount on one named projectile type, not `inverted`, with no `target_condition` and no power `condition`, and with `projectile_condition`, `bientity_condition`, `apply_armor_condition`, `damage_armor_condition`, `attacker_action`, `bientity_action` and `self_action` either absent or left at a no-op verb (Apoli's `allow` / `nothing`). Every other `modify_damage_taken` translates as before, an add of `0` or less among them. The bare id gets `+3` from snowballs. |
| `origins-classes:no_sprint_exhaustion` / `no_mining_exhaustion` | They translate onto `neoorigins:exhaustion_filter`, which loaded but did nothing through 2.2.30. | `exhaustion_filter` now cancels the listed sources, so both work. |
| `item_condition` on `action_on_block_use` / `action_on_entity_use` | The field is Apoli's "only with this item in hand" gate. The translator never copied it, so the ability fired for whatever the player was holding. | Copies `item_condition` (and Apoli's newer `held_item_condition` spelling, which maps to the same key) onto the translated `action_on_event`, and the gate reads the stack out of the interaction event: the stack in the hand that triggered it. The translator carries no item gate onto `action_on_block_break`, `wake_up` or `bonemeal`. |
| `origins:target_action_on_hit` / `apace:target_action_on_hit` | It fired only on a **kill**, and it ran its `entity_action` on the holder. In Apoli it fires on every hit and the action runs on the entity that was hit, so a power written to poison what you hit poisoned the holder instead, and only when the hit happened to kill. | Fires on every hit that lands through `onDealDamage` and runs `entity_action` on the entity that was hit. The power's own `condition` and `cooldown` are honoured. A player target gets the full entity-action surface; a mob target gets the generalizable subset (effects, damage, fire, knockback, …) and player-only verbs no-op on it, exactly as under [`target_action`](actions/bientity.md#target_action). |
| Raycast and area damage | A raycast pair action or an area action array could run `origins:damage` on the caster. | Direct legacy pair damage now hits the target and credits the actor. Use `actor_action` for intentional self-damage. [Example](actions/targeted.md#neooriginsraycast) |
| `add_block` on raycast hits | The hit context lost the face, `add_block` was unsupported, and the block filter ignored `replaceable`. | Places against the hit face if the adjacent space is replaceable and placement is permitted. Use `replaceable` with inverted `fluid` for dry area placements. Imported [raycast trails](actions/targeted.md#neooriginsraycast) now stop at the nearest enabled hit. Set `"stop_at_hit": false` to restore full range and entity priority. Native raycasts keep their default. |
| `set_block` as a `block_action` | In Apoli `set_block` is a block action, so it places at the targeted position. NeoOrigins registered only an entity-side form that placed at the player's own feet, so a right-click power aimed at the clicked block modified the ground under the player instead. | `set_block` resolves the block from the dispatch context — a `block_use` or bonemeal interaction, a projectile or raycast block hit, or a `block_action_at` / `offset` wrapper — and falls back to the actor's own block position when no block context is active. It is also a block-target verb now, usable directly inside `block_target_action` alongside `strip`, `till`, `path`, `grow` and `transform_block`. |
| Pack with no `pack.mcmeta` (or shipped as a `.jar`) | Vanilla's folder repository source rejects `.jar` files outright and refuses folders missing `pack.mcmeta`, and Origins mod JARs ship without one, so the pack never even registers. | `originpacks/` entries are scanned by NeoOrigins' own pack finder: `.jar`, `.zip` and plain folders are all accepted, and when `pack.mcmeta` is absent compatible metadata is synthesized so the pack registers anyway. A real `pack.mcmeta`, when present, is read normally and wins. |
| `origins:resource` across a login | The power seeded its `start_value` whenever it was applied to a player, and a login applies every power the player already holds. A bar holding progress was therefore reset to its floor on every world join, and a power reading the resource read the floor. | A login keeps whatever value round-tripped, and seeds `start_value` only when the player has none stored, so a save from before the bar existed still gets a bar. A fresh grant, an origin change or an orb re-pick still resets it. |
| A modifier on `origins:modify_attribute` with a `resource` | Apoli lets the modifier take its value from a resource, which is how an attribute is made to track a counter. A vanilla attribute modifier holds one fixed amount, so the value was taken from the modifier's own `value` and the resource ignored. These powers declare `"value": 0`, because the resource is meant to supply all of it, so the power loaded and did nothing. | The resource id is carried onto the native type's [`resource`](powers/core.md#neooriginsattribute_modifier) field, which re-reads the value every 5 ticks, so the attribute follows the resource. A modifier with no `value` at all is accepted and defaults to 0. Apoli's nested modifiers over the resource value are not applied: the attribute tracks the raw value, and the load warns when a pack nests them. |
| The bare `origins:burn_in_daylight`, `origins:hotblooded` and `origins:water_vulnerability` ids | Each stood in with a power that carried no configuration: a `condition_passive` with no condition and no action, and an `effect_immunity` naming no effect. All three loaded and did nothing. | They now stand in with what Origins gives, matching the mod's own classic-mode content: `burn_in_daylight` catches fire for 6 seconds once a second while sun-exposed and not invisible, `hotblooded` blocks Poison and Hunger, and `water_vulnerability` deals 2 damage a second in water or rain. |
| Item NBT read through `tag` | 1.20.5 deleted the `tag` field from `ItemStack`; a stack serialises as `{id,count,components}`. A path like `SelectedItem.tag.Foo` still parses and still runs; it simply resolves to nothing, so neither a parse check nor a compile error can catch it. | Repoints the step at `components."minecraft:custom_data"`. Both spellings are handled: the dot path (`SelectedItem.tag.Foo`, including subscripts such as `Inventory[0].tag.Foo`) and the brace form inside a selector or NBT literal (`Item:{tag:{Foo:1}}`). This one runs unconditionally rather than behind a parse check, because on 1.21 no item stack carries a `tag` field in any context, so there is no valid path of that shape to break. |
| The `origins:owner` bientity condition and the `origins:tamed` entity condition | NeoOrigins had neither verb. An unknown verb in a `bientity_condition` cannot be compiled, so an `area_of_effect` filtered by `owner` skipped every entity (Medieval Origins Revival's valkyrie smite and dive hit nothing). | Both are supported as [`owner`](conditions/context.md#neooriginsowner) and [`tamed`](conditions/entity.md#neooriginstamed), in every namespace. A pet is any `OwnableEntity` with an owner (tamed animals, horses, modded pets) or a NeoOrigins `tame_mob` pet. An `area_of_effect` whose filter passes only your pets reaches them past the `protect_owned_pets` server filter, so an Apoli pet buff works without NeoOrigins' `ignore_friendly_fire`. |

**The JSON shape repairs run only on `config/originpacks/`.** The plural-folder,
`set_nbt`, `.mcfunction` and `tag`-path repairs also run on world datapacks, but
the item-stack, ingredient, loot-data, `alternative` and tag-id rewrites do not,
so a world datapack in the old shape has to be edited by hand, and still stops
the server. The `fire_projectile`, icon and `exclude_random` fixes apply to every
pack. In `config/originpacks/` a few shapes are still left to the author: another
mod's recipe type, a recipe `result` carrying legacy `nbt` (rewrite it as
`{"id": ..., "components": {...}}`), an ingredient object with any key besides
`item` or `tag`, and an ingredient list holding a tag alongside other entries.
26.x has no form for that last one: put the items in an item tag of the pack's own
and name it as `#namespace:tag`. An untyped `{"min": ..., "max": ...}` number is
typed only where the loot walk looks for one: a pool's `rolls` and `bonus_rolls`,
the `chance` of `random_chance`, and the amount of `set_count`, `set_damage`,
`enchant_with_levels` and `enchanted_count_increase`. Anywhere else, add
`"type": "minecraft:uniform"` by hand. Any registry entry there that is still
unreadable, worldgen and dimension entries included, is skipped with a warning
instead of stopping the server.

**The `set_nbt` rewrite is not an NBT-to-components converter.**
`set_custom_data` is a faithful replacement only when the `tag` blob is pure pack
data. A key that moved to a real data component on 1.21 would end up buried inside
`custom_data` where nothing reads it, so a blob carrying one is left exactly as it
was and reported in the log: the table still fails to load, but it fails loudly
instead of quietly handing out items with the enchantments or the damage value
missing. The keys treated as component-backed are `Potion`, `CustomModelData`,
`Damage`, `Unbreakable`, `RepairCost`, `Enchantments`, `ench`,
`StoredEnchantments` and `display`. A `tag` that is not a string, or whose SNBT
does not parse, is also left alone with a warning. The brace form of the `tag`-path
repair applies the same check, and additionally leaves any stack that already
carries `components` untouched.

**Legacy keys outside that set are not mapped.** `BlockEntityTag`, `EntityTag`,
`AttributeModifiers`, `SkullOwner`, `CanDestroy` and `HideFlags` all became data
components on 1.21 but are absent from the set above, so a blob carrying only those
is taken for pure pack data and routed into `custom_data`, where the game will not
read it. `SkullOwner` → `minecraft:profile` is the one worth calling out: a legacy
pack that hands out a named player head gets a head with no profile on it, and no
warning. If a pack depends on any of these, that one file needs converting by hand.

**Prose is never mistaken for a path.** The `tag`-path repair skips quoted regions,
so a `tellraw` payload or a `title` that happens to contain `Item.tag.foo` is left
alone, and the verbs whose payload is unquoted free text (`say`, `me`, `msg`,
`tell`, `w`, `teammsg`, `tm`) are excluded outright. In an `execute` chain only the
tail after `run` is excluded, so the selectors ahead of it are still repaired.

### Legacy callback timing

For imported `action_on_callback` powers, an action field accepts one object or an array. When an addon supplies several aliases for the same trigger, the importer runs them in the order shown.

| Trigger | Fields in execution order |
| --- | --- |
| Player chooses the owning origin | `entity_action_chosen` |
| Power is granted or restored on login | `entity_action_gained`, `entity_action_added`, `added_action` |
| Player respawns | `respawn_entity_action`, `respawn_action` |
| Power is revoked | `entity_action_lost`, `entity_action_removed`, `removed_action` |

The initial picker waits until the player finishes all required layers before dispatching the choices. Selecting a class does not repeat an unrelated origin's gift. Logging out clears temporary registrations without running lost actions. A pack that needs setup on each login can use `entity_action_gained`. For an older 26.x addon that cannot be edited, see [the server override for individual powers](ADMIN_CONFIG.md#legacy-callback-timing).

### Mermod tail styles

Keep the Minecraft-compatible Mermod jar and its dependencies in `mods/` on the server and clients. The original `mermod:fabulous_fins` power uses `mermod:tail_style`. NeoOrigins sends the style to the holder and observers through the existing capability sync. Mermod handles its own visibility rules, model and animation. An equipped necklace or another style already supplied by Mermod takes priority.

The bridge understands `texture`, `model`, `tailColor`, `hasBra`, `braColor`, `hasGradient`, `gradientColor`, `hasGlint` and `permanent`. Unless `permanent` is true, Mermod normally shows the tail in water. Colors use RGB integers. NeoOrigins adds full opacity when passing them to Mermod so the tail, gradient and bra remain visible.

We verified Mermod 3.3.2 in a 1.21.1 client. The tail appeared underwater, disappeared on power removal and returned after granting the power again. On 26.x the bridge requires a matching Mermod build with the same hooks. Rendering on those versions remains unverified. A data-only import cannot supply the renderer.

Run `/neoorigins diagnose mermod:fabulous_fins` and check both the holder and a second player’s view. Try water, dry land, a necklace, invisibility and removing the power.

### Modifying insomnia

The [Origins insomnia power](https://origins.readthedocs.io/en/latest/types/power_types/modify_insomnia_ticks/) changes the rest-time sample used by phantom spawning. It leaves the saved statistic intact. The game still applies its difficulty, sky, random and other spawn checks. NeoForge decisions from other mods retain precedence.

```json
{
  "type": "origins:modify_insomnia_ticks",
  "modifiers": [
    { "operation": "multiply_base_additive", "value": -0.5 },
    { "operation": "multiply_total_multiplicative", "value": 0.5 }
  ]
}
```

For a player with 120,000 rest ticks the example produces 60,000 after the base phase and 90,000 after the total phase. Fantasy's single `multiply_base_additive` value of `-1` still prevents default phantom spawns. Use `condition` on the power to limit when its modifiers apply.

Both `modifier` and `modifiers` accept a single object or an array. Active powers combine in [modifier operation order](https://origins.readthedocs.io/en/latest/types/data_types/attribute_modifier_operation/). Base operations run first, followed by total operations. Additive multipliers share the starting value of their phase. Each multiplicative modifier scales the current result by one plus its value. A `resource` ID reads a live counter or backing instead of a fixed `value`. Nested modifiers adjust that amount. Missing counters default to zero. Unsupported operations and invalid conditions are reported on reload.

### Replacing loot tables

The [Origins loot replacement power](https://origins.readthedocs.io/en/latest/types/power_types/replace_loot_table/) chooses a table for the holder's roll. For example, put the following power in `data/example/origins/powers/extra_fishing.json` and grant `example:extra_fishing` to an origin.

```json
{
  "type": "origins:replace_loot_table",
  "replace": {
    "minecraft:gameplay/fishing": "example:double_fishing"
  },
  "priority": 10
}
```

Put this table in `data/example/loot_table/double_fishing.json`. Packs installed through `config/originpacks/` can keep the older `loot_tables/` spelling and the old `name` field.

```json
{
  "type": "minecraft:fishing",
  "pools": [
    {
      "rolls": 2,
      "entries": [
        { "type": "minecraft:loot_table", "name": "apoli:replaced_loot_table" }
      ]
    }
  ]
}
```

The importer recognizes both `name` and `value` for the virtual entry. Each roll runs the original table with the same context, so two rolls can yield different catches. The replacement does not recursively replace itself. Missing targets and direct self-references leave the original loot in place.

- Keys in `replace` are regular expressions matched against the full table ID, namespace or path. Keep patterns specific. The first matching key in a power wins.
- The highest applicable `priority` wins. Equal priorities use ascending power ID. Use `condition`, `bientity_condition`, `block_condition` or `item_condition` to narrow a replacement. The holder is the player associated with the roll, such as the attacker, angler or player opening a chest.
- A standalone table with `apoli:replaced_loot_table` needs a matching power. The Backgrounds fishing and butcher tables do not grant themselves. Check the holder's powers before assuming a scanner warning means loot should double.
- Test the base drop, grant the power, repeat after `/reload`, then revoke it and confirm the original behavior returns.

### Entity type tags and powder snow

To let just the holder walk on powder snow, keep the original [Origins power](https://origins.readthedocs.io/en/1.13.x/types/power_types/modify_type_tag/).

```json
{
  "hidden": true,
  "type": "origins:modify_type_tag",
  "tag": "powder_snow_walkable_mobs"
}
```

A bare tag uses the `minecraft` namespace. The importer also accepts a namespaced tag such as `example:swift` and an optional leading `#`. Add a `condition` to limit when the tag applies. The effect ends when the last active grant ends. Other players keep their own movement rules, including leather boots.

NeoOrigins entity type conditions can test the holder with `{"type":"origins:entity_type","entity_type":"#example:swift"}`. On 1.21.1, supported vanilla checks include powder snow, underwater breathing, freezing, fall damage, poison and regeneration, inverted healing and harm, and named entity type tags in entity predicates. These hooks are specific to the individual player. Explicit entity ID lists and checks that other mods make directly against the registry retain their original behavior. On 26.x, the individual entity's `is(tag)` check also sees the extra membership. Checks against the shared entity type, such as `player.getType().is(tag)`, and registry tag listings stay unchanged. A mod that checks the registry directly may still need its own integration.

If the origin disappears, check `/neoorigins diagnose <namespace:origin>` and the server log for `[Compat] Hiding origin`. The power's `hidden` flag controls its display. An imported origin with listed powers is hidden if the fraction that loaded falls **below** `min_power_ratio` (default `0.5`). One of two loaded powers meets that threshold. Zero of one falls below it.

### Resource bars in legacy multiple powers

Inside an Origins or Apoli `multiple` power, a `resource` child with no `hud_render` or `hidden` setting acts as an internal counter. Actions and conditions can still read and change it. This keeps timers, jump counts and other bookkeeping off the HUD. Standalone resources and native NeoOrigins resources keep their previous defaults. An [imported cooldown](powers/apoli-compat.md#originscooldown) without `hud_render` now runs without a HUD bar. Add `"hud_render": {}` to display it.

To display a nested resource, add `"hud_render": {"should_render": true}` to that child. If you want the previous automatic visibility rules, set `"hidden": false` on the child and leave out `hud_render`. A hidden parent or a boolean counter from 0 to 1 still suppresses the bar.

Legacy action and condition fields named `power` or `resource` can use `*:path` for the file's namespace. For example, in a power from `example`, `*:fox/timer` resolves to `example:fox/timer`. The existing `*:*_timer` syntax refers to a child of the current multiple power. Explicit namespaces keep their meaning.

### Fox Origin and legacy toggles

For [Fox v5.1.0](https://github.com/ThDilos/ThDilos.Fox.Origin/releases/tag/V5.1.0), put the datapack ZIP in `config/originpacks/`. Keep one copy. A copy in the world's datapack folder can fail while Minecraft reads the original Origins advancement. If you see `fox.thdash.name` or similar labels, enable the [matching resource pack](https://github.com/ThDilos/ThDilos.Fox.Origin/releases/download/V5.1.0/ThDilos.Fox.Origin_V5.1.0_ResourcePack.zip) in each client's Resource Packs menu.

Hunt starts off. Double-tap Sneak and hold the second press to prepare it. Release Sneak to end Hunt. Its invisibility and mob outlines have separate preparation thresholds.

With the default Fox settings on 1.21.1, standing still for about a minute hides the player and summons a sleeping fox. Walk away to wake up. The pack checks your origin with `/origin has @s origins:origin thorigins:fox`. That check reads your choice on `neoorigins:origin`, the layer NeoOrigins uses for the imported picker.

On login, imported toggles use the declared initial state. The importer accepts `active_by_default` and gives the older `active` field precedence if both are present. With `retain_state: false`, losing the condition switches the power off. Omitting the field keeps the previous behavior. Loading a save discards invalid literal `*:*_...` toggle entries left by raw actions. Other stored IDs are untouched by that cleanup. A multiple resolves sibling references within its parent. Outside a multiple, a raw toggle action with that selector needs one unambiguous match.

**Fox support is partial.** Use the 1.21.1 ZIP on Minecraft 1.21.1 through 26.2 and the 26.3 ZIP on 26.3, 26.4 and 26.4.1. Earlier headless server tests covered Fox selection, the root advancement and the settings book before and after `/reload`. The book grants its power when equipped in the matching slot and removes that grant when unequipped. The nested brush interaction reads the Fox holder's fur limit. A mob lacks player resources, so it fails that check even if the expected value is zero. On 1.21.1, the Hunt hit counter and Pounce direction indicator show only icons and disappear at zero. Cooldowns may appear separately. Check the overlay textures and book links in a client with the pack's assets installed.

#### Fox Expanded 4.1.0

Keep Fox 5.1.0 in `config/originpacks/` and add **one** copy of [Fox Expanded 4.1.0](https://modrinth.com/mod/thdilos-fox-origin-expanded/version/WNGKuUf3). Use the 1.21.1 datapack ZIP when available. NeoOrigins can also read the 1.19.4–1.20.x JAR as a datapack in that folder. Keep the older JAR out of `mods/`. Enable both the base and Expanded resource packs on each client for the form names, descriptions and textures.

Choose Fox first. Default Fox is initially the only available form. Earn the corresponding advancement to unlock Fire, Ice, Lightning, Kitsune or Ninetails. Press **Load Hotbar Activator** (X by default) to open the form picker when the ability is ready. The pack gives transformations a 30-second cooldown. Choosing Default Fox returns you to the base origin and keeps your unlocks.

The form layer is `thorigins:origin`. The main selection stays on `neoorigins:origin`. The pack switches that main selection between `thorigins:fox` and its hidden parent `thorigins:element_fox`. To inspect a player's eligible forms as an operator, use `/neoorigins gui <player> thorigins:origin`.

#### Imported advancements and items

When loading a pack from `config/originpacks/`, the importer translates `origins:chose_origin` and `origins:choose_origin` advancement triggers. They match the origin applied to the player and respect an optional layer. A direct `give` function command with `apoli:powers` or `apoli:stack_powers` as its first item component uses `neoorigins:stack_powers` at runtime. These translations leave the original files untouched.

An imported `origins:give` action accepts both `stack.item` and `stack.id`. If a pack supplies both, `item` wins. The quantity uses `amount` before `count`. On 26.x the old vanilla lead knot sounds fall back to the tied and untied lead sounds when the original event is missing.

Legacy `origins:predicate` can reference a named Minecraft predicate, for example `{"type":"origins:predicate","predicate":"example:weather/is_raining"}`. The predicate receives the player and their position and resolves against the current datapack after a reload. A missing predicate evaluates to false. Existing inline `predicate_type` definitions keep their original syntax.

### Imported power IDs

Keep the original namespace and folder. For a power named `oldpack:leap`,
both `data/oldpack/powers/leap.json` and
`data/oldpack/origins/powers/leap.json` work. If both files exist, the
second path takes precedence. Use your own namespace for custom content.

| What the pack contains | What to check in game |
|---|---|
| [`apugli:action_on_jump`](powers/apoli-compat.md#apugliaction_on_jump) | The holder's action runs on a jump. A configured cooldown still applies. |
| [`apugli:action_on_target_death`](powers/apoli-compat.md#apugliaction_on_target_death) | The action runs on the holder who got the kill. |
| Nested `apoli:multiple` or `apugli:multiple` | Children load in declaration order. A hidden parent keeps them out of the info panel. |

For example, in `oldpack:bundle`, the child `charge` inside `inner_group`
has the ID `oldpack:bundle_inner_group_charge`. Older resource and cooldown
lookups can still use `oldpack:bundle/inner_group/charge`. Use the underscore
ID in new [power commands](COMMANDS.md#power-commands-for-datapacks).

The compatibility layer reads pack data. If a mod supplies custom Java
behavior, its code must also load on your Minecraft and NeoForge versions.
For compiled addons, check the [dependency version range](JAVA_API.md#moving-a-2x-addon-to-30)
before changing the pack. Follow the [import checks](guides/testing.md#checking-an-imported-pack)
to distinguish a missing power from an inactive one.

### Legacy action and condition names

In a player action or condition, NeoOrigins checks the full registered ID first.
If an addon registers `example:heal`, its handler runs even inside an imported
branch. Without an exact match, the loader looks up the built-in by path.
For example, `heal`, `origins:heal` and `apoli:heal` can all reach `neoorigins:heal`.
This lookup cannot supply custom behavior from a missing addon.

Keep the original prefix in a [bientity action](actions/bientity.md).
It can determine **which entity** receives the effect. See the
[branch rules](actions/meta.md#neooriginsif_else) and
[condition groups](conditions/meta.md) for single objects and arrays.

### Addons made for Origins-NeoForge

NeoOrigins 3.0.1 can recover individual definitions from singular folders used by some Origins-NeoForge packs. The original loader's Java code and tag-based layer selection still need separate support.

- A power in `origins/power/` fills a missing ID after `origins/powers/` and `powers/`. Mythic Origins 1.1.3 has 31 singular files. The 29 existing IDs keep their preferred definitions. The older folder supplies `illusion_magic` and the `kitsune_weakness` group.
- An origin with a `powers` list in `origins/origin/` keeps its old `origin/name` alias and can supply `name` if neither preferred origin folder defines it.
- A layer with an `origins` array in `origins/layer/` fills a missing layer ID. Entries such as `"#origins:origin"` are still skipped. List explicit origin IDs so the picker has entries.

For a new pack, use the [standard layout](PACK_FORMAT.md#directory-layout) and list the origin IDs in `data/<namespace>/origins/origin_layers/origin.json`.

```json
{ "origins": ["mypack:elf", "mypack:dwarf"] }
```

It merges into the built-in origin list: see
[Adding origins to the built-in layer](PACK_FORMAT.md#adding-origins-to-the-built-in-layer).

---

## Classes Ex Gladiator counter

Classes Ex 1.0.1 for NeoOrigins 1.21.1 shipped a missing comma in `kill_count_two.json`. In 3.0.1 the reader recognizes that specific file and contents, inserts the comma in memory and reports `[REPAIRED]` in `logs/neoorigins-compat.log`. The source jar stays untouched. Normal pack priority applies and all other malformed definitions still produce errors.

Check `/neoorigins diagnose origins_classes_ex:kill_count_two` and confirm the Gladiator counter advances after a kill. If you already use a custom override, it keeps working. A higher-priority override hides any replacement shipped by a future addon update.

**For earlier versions such as 2.2.48**, use a corrected addon or the override below.

Create a [world datapack for your version](guides/upgrade.md#world-datapack-metadata). Add this single file at `data/origins_classes_ex/origins/powers/kill_count_two.json`.

```json
{
  "type": "neoorigins:variable",
  "min": 0,
  "start": 0,
  "max": 1000,
  "hidden": true
}
```

The fix needs higher priority than Classes Ex. If the original file still wins after `/reload`, use `/datapack list enabled` to find the fix's exact identifier. Disable just the fix, then enable it again with `last`. Check the counter after a kill and after restarting the server. Remove the override when updating to a corrected addon so the new definition takes effect.

On 26.x this test covered only the data in `config/originpacks/`. The 1.21.1 jar declares Minecraft 1.21.1. Changing an addon's NeoOrigins range cannot change the Minecraft version it targets.

## Optional Mythic Origins Valkyrie fix

Mythic Origins 1.1.3 defines Divine Wings and Valkyrie's Wrath as separate powers. The slam checks whether the player is airborne, so it can fire on a second jump with wings off. If you want the wings toggle to control the slam, build the optional override from your own addon jar in the NeoOrigins checkout for your Minecraft version.

```sh
python gradle/valkyrie.py "/path/to/Mythic-Origins-1.1.3-neoforge-1.21.jar"
```

Put `build/compat/mythic-valkyrie-wings.zip` in the world's `datapacks` folder at a higher priority than the addon and run `/reload`. The override adds a `power_active` check for `mythic:winged_flight` to `mythic:valkyrie_slam` and keeps the addon's actions, costs and cooldown. If another pack customizes the same slam, add the check to that pack instead. Remove the override and reload to restore the original behavior.

The override requires the addon powers. It does not install the addon or port its Java code to another Minecraft version.

## Gameplay integrations

| Mod | Mod id | What it adds |
|---|---|---|
| **Curios API** | `curios` | Lets conditions inspect equipped curio slots: the `equipped_item` condition's `accessory` slot (optionally narrowed by `slot_type`) and umbrella detection both read worn curios, and `neoorigins:keep_inventory` keeps matching curio-slot items through death. Reflection-based, no hard dependency. Curios is the only accessory mod read on this build: there is no Accessories (Wisp Forest) support. |
| **Vampires Need Umbrellas** | `vampiresneedumbrellas` | An equipped umbrella shields the holder from both weather-damage conditions: `exposed_to_sun` (sun-burn origins) and `in_rain` (rain/water-damage origins like Wet Fur and True Hydrophobia). Every item in the `vampiresneedumbrellas` namespace is treated as an umbrella, detected in either hand or any Curios slot. |
| **Artifacts** | `artifacts` | The Artifacts umbrella (`artifacts:umbrella`) shields the holder from `exposed_to_sun` and `in_rain`, the same as a Vampires Need Umbrellas umbrella. Wired through the `neoorigins:umbrellas` item tag as an optional entry — no dependency, and the entry no-ops when Artifacts is absent. Datapacks can add their own umbrellas to that tag; see [Umbrella items](conditions/entity.md#umbrella-items). |
| **Ars Nouveau** | `ars_nouveau` | A player whose `neoorigins:entity_group` power uses a group with `invert_instant_effects` (the undead behaviour) is healed rather than harmed by a spell containing Ars Nouveau's Harm effect, mirroring vanilla undead behaviour. Reflection-based. |
| **FTB Teams** | `ftbteams` | Players on the same or an allied FTB team are treated as trusted for mount consent. A teammate or ally can ride your mountable origin without sending a consent request. Reflection-based. |
| **Open Parties & Claims** | `openpartiesandclaims` | Same as FTB Teams, but using OPAC party membership. Reflection-based. |
| **Claim mods** (FTB Chunks, Open Parties & Claims and similar) | any | Block-changing powers fire NeoForge's block place, block break and explosion events with the player attached, the same events the player's own building fires, so a claim mod that cancels those events keeps powers out of its claims. No dependency. See [build protection](ADMIN_CONFIG.md#world_protection-build-protection-for-block-powers). |
| **FTB Quests** | `ftbquests` | **No working support on this build.** There is no FTB Quests for 26.4, so the build does not compile against it: no reward type exists, and the only hook left is a reflection listener for the older `ObjectCompletedEvent`, which FTB Quests' 26.x line no longer has, so `neoorigins_loot_pool_grant:<table_id>` quest tags grant nothing. See [FTB Quests](#ftb-quests). |
| **FTB Ultimine** | `ftbultimine` | Powers the `neoorigins:ultimine` power: NeoOrigins registers a restriction handler so vein-mining is gated to players holding an active `ultimine` power. The integration is completely dormant unless a loaded pack defines a `neoorigins:ultimine` power. While no pack uses it, FTB Ultimine behaves exactly as vanilla. Once at least one `ultimine` power is loaded, vein-mining is restricted to players who hold one. Block count, tool requirement, and shape follow FTB Ultimine's own server config. The restriction API exposes no override for them. Compile-only soft dependency. **Not available on the Minecraft 26.4 build:** FTB publishes no FTB Ultimine for 26.4, so this build contains no FTB Ultimine code. The `neoorigins:ultimine` power still loads but stays an inert marker, and vein-mining is left ungated. |
| **Dragon Survival** | `dragonsurvival` | The `neoorigins:become_dragon` power drives Dragon Survival's own dragon state, so an origin can make its holder a DS dragon of a configured species and stage; DS supplies the actual traits, growth, abilities, altar economy and hunters. Ships with three built-in origins (Cave / Forest / Sea Dragon) gated behind `"required_mods": ["dragonsurvival"]`, so they only load and appear in the picker when DS is installed. Reflection-based, no hard dependency. See the [Dragon Survival](#dragon-survival) section and the caveat below. |
| **Pehkui** | `pehkui` | No live integration: origin body-scale powers set the vanilla `minecraft:scale` attribute and never write Pehkui's scale. What exists is a stand-in for Pehkui's `/scale` command, registered **only when Pehkui is absent**, so Origins packs whose functions call `scale ...` still parse and run their other lines. The stand-in accepts any arguments; `set`, `add` or `reset` with `pehkui:base`, `pehkui:width`, `pehkui:height`, `pehkui:model_width` or `pehkui:model_height` and a numeric value set the executing player's vanilla scale to that value (`add` behaves like `set`); every other form, including a `reset` with no value and types such as `pehkui:flight`, does nothing and still reports success. See the caveat below. |
| **Epic Fight** | `epicfight` | Origin scaling is applied to Epic Fight's custom entity renderer via a client-side mixin (it scales Epic Fight's pose by the entity's scale), so scaled origins render correctly with Epic Fight installed. The mixin is optional and skipped when Epic Fight is absent. |
| **Build A Spell** | `buildaspell` | The `neoorigins:cast_spell` action casts an inline Build A Spell spell (`delivery` plus an ordered `components` list) from an origin power. Without Build A Spell installed the action logs a warning and does nothing. Compiled against a checked-in API stub, never bundled. See [Targeted, block & integration verbs](actions/targeted.md#neooriginscast_spell). |
| **GeckoLib** | `geckolib` | The `neoorigins:trigger_morph_animation` action starts or stops a triggerable animation on the morph model a player is drawn as, when that model is a GeckoLib entity. Only animation names the mob's own author registered can be triggered. Reflection-based. See [Targeted, block & integration verbs](actions/targeted.md#neooriginstrigger_morph_animation). |
| **Aliens vs Predator** | (targets `com.alien.common.util.AlienPredicates`) | A player holding a `neoorigins:xeno_passive` power is not a viable facehugger host: an optional mixin makes the mod's host check return false for them. Nothing ships that grants the power; pair it with a `mobs_ignore_player` power for the targeting half. The mixin is skipped when the mod is absent. |
| **Iron's Spells 'n Spellbooks** | `irons_spellbooks` | Three surfaces: the `neoorigins:cast_iron_spell` action casts an Iron's spell from an origin power; a `neoorigins:resource` power can back its bar with the player's Iron's mana pool (`"backing": "irons_spellbooks:mana"`); and `attribute_modifier` powers can modify Iron's custom attributes (max mana, spell power, cooldown reduction, …). Compile-only soft dependency (never bundled). See the full [Iron's Spells 'n Spellbooks](#irons-spells-n-spellbooks) section below. |
| **Modded attributes** | (any) | `attribute_modifier` powers can target attributes added by other mods (e.g. Iron's Spells, Apothic Attributes). Attribute IDs resolve with or without the `generic.`/`player.` prefix. For Iron's specifically, see the [Iron's Spells 'n Spellbooks](#irons-spells-n-spellbooks) section. |
| **Figura** | `figura` | Exposes a read-only `neoorigins` Lua global to Figura avatars, so a custom-avatar script can react to the wearer's origin, active powers, capabilities, and evolution tier (e.g. swap models per origin or per tier). Origins declare opaque model keys via the `figura_model` / `figura_models` datapack fields. Compile-only soft dependency; Figura only ever reads NeoOrigins state. Full reference: [FIGURA.md](FIGURA.md). |
| **Cold Sweat** | `cold_sweat` | Two author-facing primitives (the `neoorigins:modify_temperature` action writes a temperature trait, the `neoorigins:body_temperature` condition reads and compares one) plus a built-in resistance package: 18 origins ship hidden heat/cold resistances via `cold_sweat:*` attributes, so a Cold Sweat install makes them feel at home (or vulnerable) in the right biomes. Compile-only soft dependency (never bundled). See the full [Cold Sweat](#cold-sweat) section below. |

> **1.21.1 vs 26.x:** Accessories and Sable are read on 1.21.1 only. FTB Ultimine works on 1.21.1 and 26.1 but is an inert marker on 26.2, 26.3 and 26.4. FTB Quests gets a reward type and the tag marker on 1.21.1 and 26.1, and nothing that works on 26.2, 26.3 or 26.4. See [Availability by Minecraft version](#availability-by-minecraft-version).

---

## Iron's Spells 'n Spellbooks

`irons_spellbooks` is a compile-only soft dependency. It is never bundled, and
nothing here is required. A pack that uses these surfaces runs fine without Iron's
installed: each degrades to a logged no-op rather than crashing. Where a whole
origin or power only makes sense with Iron's present, gate it with the top-level
`"required_mods": ["irons_spellbooks"]` array so it neither loads nor shows up in
the picker when the mod is absent. (`required_mods` is an all-of gate: every id
listed must be loaded.)

Three integration surfaces are available.

### 1. Cast an Iron's spell: `neoorigins:cast_iron_spell` action

Casts an Iron's spell as the player from an origin power: pick the spell id, level,
and `instant`/`channel` mode. By default the cast is free from Iron's mana (the
cost is charged on the NeoOrigins power); set `consume_mana: true` to draw from and
gate on the player's Iron's mana pool instead. Without Iron's installed the action
is a logged no-op. See [Targeted, block & integration verbs](actions/targeted.md#neooriginscast_iron_spell) for the
full field list.

### 2. Mana-backed resource bar: `neoorigins:resource` with `backing`

Set `"backing": "irons_spellbooks:mana"` on a `neoorigins:resource` power to make
its bar read from and write to the player's Iron's mana pool rather than
NeoOrigins' own per-player store. The mana pool stays authoritative:

- The bar auto-scales. Omit `min`/`max`. It uses `min = 0` and `max =` Iron's
  **live** max mana (the `irons_spellbooks:max_mana` attribute, which moves with
  gear, level, and effects), so Iron's own bar and this one fill identically.
- Writes are additive-only: `change_resource`, `regen_rate`, and `resource_cost`
  each add or subtract a delta; NeoOrigins never overwrites mana absolutely, so it
  won't fight Iron's regen and casting bookkeeping. Drains floor-clamp at 0.
- Without Iron's installed the bar reads empty and writes do nothing (logged once).
  It does **not** fall back to an internal value.

See the `backing` docs under
[Resources, toggles & state → `neoorigins:resource`](powers/state.md#neooriginsresource) for the
full behaviour.

### 3. Modify Iron's attributes: `neoorigins:attribute_modifier`

`neoorigins:attribute_modifier` (and the auto-translated Apoli `origins:attribute`
/ `origins:modify_attribute`) resolve any registered attribute id from the game
registry, so they can target Iron's custom attributes directly, with no NeoOrigins-side
list to opt into. Point the power's `attribute` field at one of the eight ids below.

| Attribute id | Base | What `add_value` does | Scale |
|---|---|---|---|
| `irons_spellbooks:max_mana` | — | Flat add to mana capacity | Flat points (e.g. `100.0` = +100 max mana) |
| `irons_spellbooks:mana_regen` | 1.0 | Mana regen multiplier | Fractional bonus (`0.5` ≈ +50% regen) |
| `irons_spellbooks:spell_power` | 1.0 | Overall spell power multiplier | Fractional bonus (`0.25` ≈ +25%) |
| `irons_spellbooks:spell_resist` | 1.0 | Incoming magic resistance | Fractional bonus (`0.2` ≈ +20% resist) |
| `irons_spellbooks:cooldown_reduction` | 0 | Spell cooldown reduction | Fraction 0–1 (`0.15` = 15% shorter cooldowns) |
| `irons_spellbooks:cast_time_reduction` | 0 | Cast-time reduction | Fraction 0–1 (`0.15` = 15% faster casts) |
| `irons_spellbooks:casting_movespeed` | — | Movement speed while casting | Movement-speed units |
| `irons_spellbooks:summon_damage` | — | Summoned-mob damage | Damage units |

**The operation and scale differ per attribute. Match Iron's own scaling.**
`max_mana` is a flat add; `spell_power`, `mana_regen`, and `spell_resist` sit on a
base of `1.0`, so an `add_value` amount is a fractional bonus (`0.5` ≈ +50%);
`cooldown_reduction` and `cast_time_reduction` are `0`-based fractions in the range
0–1. There are **no** separate per-school (fire/ice/…) spell-power attributes in
3.14.0. Schools are handled by school-types layered over the single `spell_power`
/ `spell_resist` attributes, so those eight are the complete list.

Referencing an `irons_spellbooks:*` attribute on a server without Iron's installed
logs one warning per grant and applies nothing. The power still loads. Gate the
origin with `"required_mods": ["irons_spellbooks"]` if it should only exist when
Iron's is present.

**Example: +100 flat max mana**
```json
{
  "type": "neoorigins:attribute_modifier",
  "attribute": "irons_spellbooks:max_mana",
  "amount": 100.0,
  "operation": "add_value",
  "name": "Deep Well",
  "description": "A larger mana pool."
}
```

**Example: +25% spell power (fractional, base 1.0)**
```json
{
  "type": "neoorigins:attribute_modifier",
  "attribute": "irons_spellbooks:spell_power",
  "amount": 0.25,
  "operation": "add_value",
  "name": "Arcane Focus",
  "description": "Spells hit 25% harder."
}
```

Both examples belong in an origin gated with
`"required_mods": ["irons_spellbooks"]` so they only apply where the attributes
exist.

---

## Cold Sweat

`cold_sweat` is a compile-only soft dependency. It is never bundled, and nothing
here is required. Every Cold-Sweat-typed reference is isolated in a single bridge
class that is only loaded once Cold Sweat is confirmed present, so a pack that uses
these surfaces runs fine without it installed: the action degrades to a logged
no-op, the condition reads false, and the built-in resistances simply don't load.
Where a power only makes sense with Cold Sweat present, gate it with
`"required_mods": ["cold_sweat"]` so it neither loads nor shows up in the picker
when the mod is absent.

Three integration surfaces are available.

### 1. Write a temperature: `neoorigins:modify_temperature` action

Changes one of the player's Cold Sweat temperature traits from an origin power:
pick the `trait`, an `amount`, and an `operation` (`add` the delta, default, or
`set` an absolute value). `core` is the player's body temperature on a roughly
−100 (freezing death) … +100 (burning death) scale, 0 being neutral; positive
amounts warm, negative amounts cool. Without Cold Sweat installed the action is a
logged no-op. See [Core effect verbs](actions/effects.md#neooriginsmodify_temperature) for the
full field list.

### 2. Read a temperature: `neoorigins:body_temperature` condition

Reads a Cold Sweat temperature trait and compares it against `compare_to` with a
`comparison` operator, so a power can react to the player getting dangerously hot
or cold (e.g. `trait: core, compare_to: 50, comparison: ">="` fires once the body
is overheating; `compare_to: -50, comparison: "<="` catches dangerous cold). It is
named `body_temperature` rather than `temperature` because `neoorigins:temperature`
is already the biome base-temperature condition. Without Cold Sweat installed the
condition fails closed (always false) with one logged warning. See
[Entity conditions](conditions/entity.md#neooriginsbody_temperature) for the full field list.

Both surfaces share the same trait vocabulary: `core`, `base`, and `world` are
temperature readings (`core` is the body, `base`/`world` the ambient scale);
`heat_resistance`, `cold_resistance`, `heat_dampening`, and `cold_dampening` are
the resistance traits (roughly 0..1); `freezing_point`/`burning_point` are the
body-temperature thresholds; `rate` scales how fast body temp changes.

### 3. Modify Cold Sweat attributes: `neoorigins:attribute_modifier`

`neoorigins:attribute_modifier` resolves any registered attribute id, so it can
target Cold Sweat's resistance attributes directly. Point the power's `attribute`
field at one of the four ids below.

| Attribute id | What `add_value` does | Scale |
|---|---|---|
| `cold_sweat:cold_resistance` | Insulates against cold ambient temperature | ~0..1 (`1.0` ≈ immune to cold) |
| `cold_sweat:heat_resistance` | Insulates against hot ambient temperature | ~0..1 (`1.0` ≈ immune to heat) |
| `cold_sweat:cold_dampening` | Scales how strongly cold moves body temp | ~−1..1 (negative = more vulnerable to cold) |
| `cold_sweat:heat_dampening` | Scales how strongly heat moves body temp | ~−1..1 (negative = more vulnerable to heat) |

A positive resistance protects; a negative dampening value makes the origin *more*
affected by that temperature. The built-in package below uses both to give each
origin a home climate and a weak one.

**Built-in resistance package.** Eighteen origins ship hidden, Cold-Sweat-gated
`attribute_modifier` powers so they feel adapted to their element when Cold Sweat
is installed (and are unaffected when it isn't):

- **Heat-adapted**: Blazeling and Strider (`+1.0` heat resist, `−0.5` cold
  dampening), Piglin (`+0.75` heat resist, `−0.25` cold dampening), Cinderborn and
  Fire Mage (`+0.5` heat resist, `−0.25` cold dampening), Cave Dragon (`+0.5` heat
  resist).
- **Cold-adapted**: Frostborn (`+1.0` cold resist, `−0.5` heat dampening), Sea
  Dragon (`+0.5` cold resist, `−0.25` heat dampening), Abyssal, Kraken, and Merling
  (`+0.5` cold resist), Enderian, Enderite, Avian, Windwalker, Sculkborn, Warden,
  and Siren (`+0.25` cold resist).

These powers are `hidden` and gated with `"required_mods": ["cold_sweat"]`, so they
never appear in the power list and never load on a server without Cold Sweat.

---

## Dragon Survival

The `neoorigins:become_dragon` power drives DS's own dragon state, so an origin
can make its holder a DS dragon of a configured species and stage. Three built-in
origins (Cave / Forest / Sea Dragon) ship gated behind
`"required_mods": ["dragonsurvival"]`. The bridge is reflective and there is no
hard dependency; see the caveat at the end of this page.

### Sharing the join screen

Both mods want a screen the moment you join a world. NeoOrigins shows the origin
picker because the server told the client to; Dragon Survival shows its
species-choice screen when its `start_with_dragon_choice` config is on. Whichever
one opens second replaces the first, and the usual casualty is the origin picker.

NeoOrigins resolves this in the picker's favour without discarding DS's screen.
The species choice is held back and reopened as soon as the picker closes,
whether you confirmed it, escaped it or abandoned it. The interception is symmetric,
so it works whichever mod wins the race.

Only DS's species screens are ever involved, and under the default behaviour only
while the origin picker is actually on screen: opening a species screen yourself,
from an altar block, the dragon inventory button or a command, behaves exactly as
it does without NeoOrigins installed. DS's appearance editor, skins, abilities and
dragon inventory are never touched under any setting.

The client config `compat.dragon_species_screens` picks the behaviour: `DEFER`
(the default, described above), `SUPPRESS` (cancel every DS species screen,
picker on screen or not, so the origin picker is the only way to choose a
species), or `ALLOW` (never interfere).
See [CLIENT_CONFIG.md](CLIENT_CONFIG.md). It is a per-client setting, so it needs
no change on the server or in DS's own config.

---

## FTB Quests

What a quest author can use differs by Minecraft version:

| Feature | 1.21.1 | 26.1.2 | 26.2 | 26.3 | 26.4 |
|---|---|---|---|---|---|
| "NeoOrigins: Grant Loot Pool" reward type (`neoorigins:loot_pool`) | Yes | Yes | No | No | No |
| `neoorigins_loot_pool_grant:<table_id>` quest tag | Yes | Yes | No | No | No |

- **1.21.1** registers the reward type at common setup and listens for quest
  completion through FTB Quests' `ObjectCompletedEvent`. Both are wired only
  when `ftbquests` is loaded.
- **26.1** registers the same reward type at common setup, against FTB Quests
  26.1's reward API. Completion for the tag marker is read from FTB Quests
  26.1's `FTBQuestsEvent.QuestProgress` (completed quests only).
- **26.2**, **26.3** and **26.4** have no working FTB Quests support. None of
  them compiles against FTB Quests, since none exists for those versions, and
  each keeps only a reflection hook for the older `ObjectCompletedEvent`, which
  FTB Quests' 26.x line no longer has. If FTB Quests is installed the hook finds
  nothing, logs that tag-marker rewards are inert, and no reward type exists.

The `neoorigins:loot_pool_grant` power is unaffected by any of this and works
on every version.

---

## Availability by Minecraft version

Not every integration is compiled into every build. "Yes" means the build
contains the integration's code; the other mod still has to exist for that
Minecraft version.

| Integration | 1.21.1 | 26.1.2 | 26.2 | 26.3 | 26.4 |
|---|---|---|---|---|---|
| Accessories | Yes | No | No | No | No |
| EMI | Yes | No | No | No | No |
| Sable | Yes | No | No | No | No |
| FTB Quests | Reward type and tag marker | Reward type and tag marker | No (see above) | No (see above) | No (see above) |
| FTB Ultimine | Yes | Yes | No: the `ultimine` power loads but is an inert marker, and vein-mining is left ungated | No: the `ultimine` power loads but is an inert marker, and vein-mining is left ungated | No: the `ultimine` power loads but is an inert marker, and vein-mining is left ungated |
| KubeJS | Yes | Yes | No: see [KUBEJS.md](KUBEJS.md#availability) | No: see [KUBEJS.md](KUBEJS.md#availability) | No: see [KUBEJS.md](KUBEJS.md#availability) |
| Everything else on this page | Yes | Yes | Yes | Yes | Yes |

---

## Scripting

| Mod | Mod id | What it adds |
|---|---|---|
| **KubeJS** | `kubejs` | **Not available on this build.** KubeJS publishes no 26.4 artifact, so the integration is not compiled in: no `NeoOrigins` / `NeoOriginsEvents` globals, no `kubejs_callback` action, no `js_custom` / `js_active` power types. See [KUBEJS.md](KUBEJS.md#availability). |
| **KeybindJS** | `keybindjs` | Client-side: when KeybindJS is loaded, a key mapping registered outside NeoOrigins under an active power's declared `key` name is used for that power instead of one of NeoOrigins' numbered hotkey slots, so the key is not bound twice. |

> **1.21.1 vs 26.x:** the KubeJS plugin ships on 1.21.1 and 26.1; 26.2, 26.3 and 26.4 have none, because KubeJS publishes no build for any of them.

---

## Recipe viewers

| Mod | Mod id | What it adds |
|---|---|---|
| **JEI** | `jei` | Adds an information panel for the Orb of Origin item. On NeoForge 26.2.0.81, JEI 30.11.0.68 logged a missing `ContainerScreenEvent$Render$Foreground` while registering its GUI plugin. The client continued to run. |
| **REI** | `roughlyenoughitems` | Adds the Orb of Origin to the item list. |

> **1.21.1 vs 26.x:** the EMI information panel ships on 1.21.1 only; the 26.x builds contain no EMI plugin, since EMI publishes no 26.x NeoForge build.

---

## Tooltips / probes

| Mod | Mod id | What it adds |
|---|---|---|
| **Jade** | `jade` | Shows the server-synced [mob origin](#jade-mob-origins) when looking at a non-player living entity. |
| **The One Probe** | `theoneprobe` | Shows the mob origin (from the Mob Origin System) of a looked-at living entity in the probe overlay. Player origins are not shown. |
| **AppleSkin** | `appleskin` | Makes the food tooltip and the held-food HUD preview show what a `modify_food_nutrition` power will actually give, rather than the item's vanilla value. |

**AppleSkin, in more detail.** `neoorigins:modify_food_nutrition` never
rewrites the item's food data. It lets vanilla eat the item and then corrects
the player's hunger and saturation server-side, so the numbers only become
right at the moment of eating. AppleSkin builds its preview by reading the food
data off the stack on the client, where the override does not exist, so without
this bridge every diet origin was previewed at vanilla values. The bridge
answers AppleSkin's own `FoodValuesEvent` with the origin-adjusted figures and
leaves the vanilla figure in place, so AppleSkin still draws its usual
struck-through comparison next to ours. Because that event fires on the client,
the configured overrides are synced down alongside the existing active-power
sync. Nothing here classloads when AppleSkin is absent.

---

### Jade mob origins

With Jade enabled, look at a mob with an assigned origin. The tooltip shows `Origin: namespace:id`, including for mobs you first see after they spawned. Players and unassigned mobs have no origin line. The [mob commands](COMMANDS.md) update nearby observers when an operator applies or clears an origin. Leaving tracking range or disconnecting clears the cached origin. The One Probe reads the server attachment directly.

Use a Jade build for your Minecraft version in `mods/`. On 26.1.2 and 26.2, older Jade builds can report `Failed to collect shearable blocks` during startup and reload. NeoOrigins supplies the current server loot tables when the older collector lacks them. We verified custom shears drops on Jade 26.1.1 and 26.2.8 and on the updated 26.1.12 and 26.2.10 builds. The updated collector needs no intervention.

For Minecraft 26.4 with NeoForge 26.4.0.9-beta, use Jade 26.4.2. We verified client startup and dedicated server reload with that build. Jade 26.4.1 passed a server check but crashed on the client while loading `CustomizeGuiOverlayEvent$BossEventProgress`. The 26.3.5 jar references an obsolete permission field and can stop a 26.4 server from starting.

---

## Caveats and known gaps

- **Pehkui's scale and origin scale are separate.** With Pehkui installed,
  NeoOrigins never touches Pehkui's scale: origin size powers use the vanilla
  `minecraft:scale` attribute and Pehkui's own `/scale` is the real command, so
  the two stack however Pehkui combines its scale with the vanilla attribute.
  Without Pehkui, the `/scale` stand-in adds its own non-saved modifier to
  `minecraft:scale` on top of the origin's, so it is lost on relog.
- **GeckoLib covers morph animations only.** Custom projectiles still render
  as items; NeoOrigins ships no GeckoLib projectile renderer.
- **Dragon Survival binds reflectively.** DS exposes no public addon API, so
  the bridge resolves its internal classes and methods by name at runtime. If a
  future DS release renames them, `become_dragon` logs one warning and stops
  transforming players (everything else keeps working). Report the DS version
  and the bridge gets re-pointed.
- **`origins:climbing` holds on sneak, not on `hold_condition`.** The translated
  power holds the player in place while they sneak against a wall, which is
  Apoli's default, and honours `allow_holding: false`. A `hold_condition` only
  keeps the power switched on after `condition` stops; it does not replace
  sneaking as the hold.
- **A conditioned `origins:climbing` stops 5 ticks late.** When `condition`
  fails mid-climb, the climb continues for up to 5 ticks (a quarter second)
  while the player is airborne and `hold_condition` passes. This smooths
  conditions that flicker, such as `collided_horizontally`. Apoli stops at
  once.
- **Apoli 2.12's `holding_condition` is not read yet.** On `origins:climbing`
  the translator reads only `hold_condition`, so a power that sets
  `holding_condition` behaves as if it had no hold condition.
- **`origins:explode`'s `damage_self` is not read.** The explosion always
  belongs to the player whose power it is, and never hurts them. In Origins,
  `damage_self` is true by default, so an `explode` there also hurts the
  player it goes off on, even when that is the power's owner.
- **`origins:entity_set`'s `action_on_add` and `action_on_remove` are not
  read.** Adding an entity to a set runs no action, and neither does an entry
  leaving it through `remove_from_set`, `clear_set` or an expired `time_limit`.
- **Lossy datapack translation.** Some Origins/Apoli modifier types translate
  with reduced fidelity, and a handful of types are unsupported. These are
  logged at reload. Check the log if an imported pack behaves unexpectedly.
