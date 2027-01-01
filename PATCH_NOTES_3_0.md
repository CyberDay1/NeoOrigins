# NeoOrigins 3.0 — Patch Notes

## v3.0.5

> Changing from Shulk to another origin gives you back the items in Hoarder. If you have two inventory powers, each one keeps its own items. Water Mage's Healing Mist heals your pets, villagers and iron golems. Pack makers can have a power strike with the player's own weapon, and holding down a hotkey respects its cooldown.
>
> **Java 25** for Minecraft 26.1.2, 26.2, 26.3, 26.4 and 26.4.1 · **Java 21** for Minecraft 1.21.1

### Bug Fixes

- **Each inventory power has its own storage.** A player with two inventory powers used to see the same items in both. Each one now keeps its own. See [Extra inventory](docs/powers/items.md#neooriginsextra_inventory).

- **You get your items back when you lose an inventory power.** Changing from Shulk to another origin used to leave the items in Hoarder out of reach until you got an inventory power again. They now move to your inventory, and anything that doesn't fit drops at your feet. If you're dead at the time, you get them when you respawn. See [Extra inventory](docs/powers/items.md#neooriginsextra_inventory).

- **Healing areas reach friendly mobs.** The friendly fire settings also blocked healing, so Water Mage's Healing Mist skipped pets, villagers and iron golems. An area that only heals now reaches them. To keep skipping them, set `"ignore_friendly_fire": false` on the action. See [Area of effect](docs/actions/meta.md#neooriginsarea_of_effect).

- **Holding a hotkey respects the cooldown.** A `continuous` key ignored `cooldown` and ran its action every tick. It now waits for the cooldown between uses. If your action should run every tick, remove `cooldown`. See [Named keybinds](docs/concepts/keybinds.md#declaring-on-a-power).

- **`climbing` notices powder snow ([#192](https://github.com/CyberDay1/NeoOrigins/issues/192)).** It is true when your feet are inside powder snow and you can walk on it, with leather boots or the `minecraft:powder_snow_walkable_mobs` tag. Standing on top doesn't count. See [Climbing](docs/conditions/entity.md#neooriginsclimbing).

- **`drop_inventory` reads `slot`.** An action that named a single slot this way dropped the whole inventory. It now drops only that slot. See [Drop inventory](docs/actions/targeted.md#neooriginsdrop_inventory).

### New / Changed Powers, Actions & Conditions

- **`attack_target` hits with the player's weapon.** It works like a normal swing, with the weapon's damage and enchantments, critical hits, knockback and durability. Shields can block it, and the player gets credit for the kill. Every hit is full strength unless you set `use_attack_cooldown`. Powers granted to mobs can't use it. See [Attack target](docs/actions/targeted.md#neooriginsattack_target).

- **`drop_inventory` can empty an inventory power.** Set `inventory_type` to `power` and name the power in `power`. The player's other inventories keep their items. See [Drop inventory](docs/actions/targeted.md#neooriginsdrop_inventory).

- **Inventory powers accept `recoverable`.** Set it to `false` to keep the items stored when a player loses the power. They are there again if the player gets the same power back. See [Extra inventory](docs/powers/items.md#neooriginsextra_inventory).

### Breaking / Migration Notes

- **Shared items move into one power.** The next time a player logs in, everything in the old shared inventory goes to the first inventory power in their origin. Items that don't fit stay saved and move in once there is room. If the player has no inventory power, the items stay saved until they get one. Changing back to Shulk works. See [Extra inventory](docs/powers/items.md#neooriginsextra_inventory).

- **Back up your world before updating.** 3.0.4 can't read the new storage, so items in an inventory power won't show up if you go back.

- **Losing an inventory power now empties it.** If your pack takes the power away for a while and expects the items to stay inside, set `"recoverable": false`.

## v3.0.4

> Backing out of the class picker no longer costs you your class. An origin change the server turns down leaves your orb and XP alone, your own skeletons can't shoot you, and an Archer picked for you on first join gets their bow. Pack makers can end a glide in the middle of an attack. The in-game creators keep edits you make during a save, and the web editors can bring back your previous draft.
>
> **Java 25** for Minecraft 26.1.2, 26.2, 26.3, 26.4 and 26.4.1 · **Java 21** for Minecraft 1.21.1

### Bug Fixes

- **You keep your class until you choose a new one.** Closing the picker or disconnecting partway through used to remove your class powers. They now stay until the server accepts your new choice. If it turns the choice down, you keep your orb and XP. See [The Orb of Class](docs/CLASSES.md#the-orb-of-class).

- **A unique origin stays with its owner.** Random picks and automatic assignment skip an origin another player has claimed. Operators in Creative can no longer pick a claimed origin either. Changing origin frees your old claim, including claims on layers that depended on it. See [Unique origins](docs/ADMIN_CONFIG.md#unique_origin_layers-one-player-per-origin).

- **Starting gear arrives once.** A class assigned on first join now comes with its gear. On servers that reroll origins on death, a reroll keeps global powers and doesn't hand out the same gear again. Coming back from the End no longer counts as a death. See [Starting equipment](docs/powers/items.md#neooriginsstarting_equipment).

- **Surviving a lethal hit counts as surviving.** If a power cancels your death, you keep your items and minions, nothing drops, and your attacker gets no evolution credit.

- **Your minions can't hurt you.** Arrows from your own summoned skeletons do no damage to you. Other skeletons still can. See [Minions](docs/powers/mobs.md#neooriginssummon_minion).

- **Reflected damage doesn't bounce.** Two players with a thorns power no longer pass the same hit back and forth. See [Thorns](docs/powers/combat.md#neooriginsthorns_on_hit).

- **Enchanting powers use the player at the table.** A bystander could change the offers. Now only the player enchanting affects them, and a disabled option stays disabled.

- **Other players see your current look.** Coming back into view or changing dimension clears an old morph, hidden armor or wings.

- **`offset` works outside block events ([#191](https://github.com/CyberDay1/NeoOrigins/issues/191)).** The action and the condition shift from the targeted block, or from your own block when there isn't one. `offset` also works anywhere an entity condition does. See [Offset](docs/conditions/entity.md#neooriginsoffset).

- **An ability can't spend below a resource's minimum.** The cost is taken before the ability runs and returned if the ability does nothing. See [Resources](docs/powers/state.md#neooriginsresource).

- **A projectile's hit action runs once.** A projectile that fails to spawn no longer leaves its action waiting.

- **Reloading a pack doesn't leave old powers running.** Each changed power is replaced once, and a power you still hold from another source stays active. Dimension restrictions also apply to event powers after you reconnect or respawn, and one invalid restriction no longer switches off the rest. See [Dimension restrictions](docs/ADMIN_CONFIG.md#dimension_restrictions-per-power-dimension-deny-lists).

- **World settings survive an upgrade.** An existing world override takes priority over an older copy, and a file with a mistake in it stays where you can repair it. On 26.3 and 26.4, an override you delete no longer comes back on the next start. See [Content config](docs/CONTENT_CONFIG.md).

### New / Changed Powers, Actions & Conditions

- **`stop_fall_flying` ends a glide.** Use it on an attacker to fold their wings mid-attack. It works with an elytra and with `natural_glide`, `elytra_flight` and `flight`. The player keeps their momentum and fall distance and can glide again. Put it on `hit_dealt` if the attack does more damage while gliding, so the bonus applies first. See [Stop gliding](docs/actions/effects.md#neooriginsstop_fall_flying).

- **`has_effect` and `status_effect` check amplifiers the same way.** Both accept `amplifier`, `min_amplifier` and `max_amplifier` on players and mobs. See [Status effects](docs/conditions/entity.md#neooriginsstatus_effect).

### Web Editor & In-Game Creators

- **The in-game creators keep edits made during a save.** Changes you make while waiting for the server stay in the draft. Applying a template asks before it replaces unsaved work. See [Save, apply and test](docs/guides/editors.md#save-apply-and-test).

- **The web editors can restore your previous draft.** Choose **Restore previous** to go back, even if a power's JSON was unfinished. See [Recover a draft](docs/guides/editors.md#recover-a-draft).

- **New members go into the layer you selected.** The in-game creators add to the layer and leave its other entries alone. Saving again keeps the same power IDs, even when two powers started with the same name. See [Add a member to one existing layer](docs/PACK_FORMAT.md#add-a-member-to-one-existing-layer).

- **Previews show what will be saved.** They now include powers used only by an evolution tier. You can also import editable powers from a dedicated server, and the action bar tells you if you don't have permission. See [Edit in game](docs/guides/editors.md#edit-in-game).

- **The mob creator fits smaller screens.** The form scrolls, and the server checks that a spawn egg exists before giving you one.

- **ZIP imports keep more of your pack.** The web editors keep custom namespaces, conditional layer entries, translated text and zero values in mob settings. See [Check layer membership](docs/guides/editors.md#check-layer-membership).

- **Renaming a power updates its references.** Tier changes, nested actions and resource references follow the new ID. The same name in another namespace isn't touched. Check custom fields and other files yourself. See [Rename a power](docs/guides/editors.md#rename-a-power).

### Breaking / Migration Notes

- **An invalid condition can't switch a power on.** A condition NeoOrigins couldn't read counted as false, so `not` or `"inverted": true` turned it into true. The whole negated condition now fails. An `or` still skips a condition it can't read and checks the others. Look for condition warnings in the log if a power stops working. See [Conditions](docs/CONDITIONS.md).

- **Amplifiers now count in every effect check.** `has_effect` ignored them, and so did `status_effect` on a mob. A check for Strength II also matched Strength I.

- **`offset` with no targeted block now moves.** The action used to ignore `x`, `y` and `z` and run at your feet. Inside a shifted `offset`, the block replaces the event's target, so put `target_action` or `cancel_event` beside it. See [Offset](docs/actions/meta.md#neooriginsoffset).

- **`cover` checks one block higher.** A `distance` of `1` now means the block directly overhead. It used to check nothing. See [Cover](docs/conditions/entity.md#neooriginscover-alias-neooriginscovered_by_block).

- **An ability that reads its own cost resource sees the lower value.** The cost comes off before the action runs, so check for the amount left after paying.

- **The in-game creators save layer members in `origins/layer_additions`.** Older creator layer files still load. If you save the same origin again, check the older file for entries you still need before you remove it.

- **The `+26.1` jar needs Minecraft 26.1.2.** See [Choose the right build](docs/guides/upgrade.md#choose-the-right-build).

## v3.0.3

> A zombie killing a villager near a Stoneguard no longer crashes the server. Necromancer minions follow you between fights, and origin names show up in your own language on a server. Avian and Feline get evolution upgrades they can use. Fox Expanded's forms work, and you can eat while AFK without waking up.
>
> **Java 25** for Minecraft 26.1.x, 26.2, 26.3, 26.4 and 26.4.1 · **Java 21** for Minecraft 1.21.1

### Bug Fixes

- **Villagers can turn into zombie villagers near a Stoneguard ([#190](https://github.com/CyberDay1/NeoOrigins/issues/190)).** Stoneguard stops hostile mobs spawning nearby, and it treated the converted villager as a new spawn. On 1.21.1 that crashed the server. On newer versions the villager disappeared, as did a villager struck by lightning. Conversions now go through. New hostile spawns are still blocked.

- **Summoned minions follow you ([#188](https://github.com/CyberDay1/NeoOrigins/issues/188)).** A minion with nothing to fight walks to you from more than 8 blocks away and teleports from more than 24. It finishes a fight before following. See [Minions](docs/powers/mobs.md#neooriginssummon_minion).

- **Origins, classes and layers use each player's language on a server ([#189](https://github.com/CyberDay1/NeoOrigins/issues/189)).** The server was sending names and descriptions as finished text. It now sends the translation keys, so each client shows its own language.

- **The `moving` condition notices walking.** It could stay false while a player walked, which let AFK timers run out in the middle of a walk. It now counts walking as well as being pushed. Moving straight up or down still doesn't count.

### New / Changed Powers, Actions & Conditions

- **Avian's Evolved upgrade is now Strong Wings.** The old upgrade reduced fall damage, which Avian never takes, and made slow falling permanent. Strong Wings makes Feather Hop lift you higher and recharge in 2 seconds instead of 3. You keep the slow fall toggle. See [Evolution](docs/EVOLUTION.md).

- **Feline has two new upgrades.** Feline never takes fall damage either, so its two fall upgrades did nothing. Evolved now gives Swift Pounce, which costs 15 energy instead of 20 and recharges in 3 seconds instead of 4. Ascended now gives Sharp Claws, which adds 2 attack damage.

- **`using_item` can check the item.** Add an `item_condition` to tell eating apart from drawing a bow. Without one, it still matches any item. See [Entity conditions](docs/conditions/entity.md#neooriginsusing_item).

- **`entity_group` works as a condition.** It checks whether a player or mob counts as `undead`, `arthropod`, `illager`, `aquatic` or a custom group. See [Entity conditions](docs/conditions/entity.md#neooriginsentity_group).

- **`inventory` can look inside an inventory power.** Name the power in `power`, and use `slot` or `slots` to check particular slots. See [Entity conditions](docs/conditions/entity.md#neooriginsinventory).

- **The `power` condition finds every power a player holds.** It missed powers gained by evolving and powers given to everyone. It also accepts the ID of a `multiple` and matches if the player holds any power inside it.

### Compat Improvements

- **ThDilos Fox Origin Expanded 4.1.0 forms work.** Keep Fox 5.1.0 in `config/originpacks/` and add Fox Expanded next to it. Choose Fox, then earn the advancements for Fire, Ice, Lightning, Kitsune and Ninetails. Press Load Hotbar Activator (X by default) to change form. Some Expanded effects still do nothing to mobs, including Ice Fox's freeze. See [Fox Expanded](docs/COMPATIBILITY.md#fox-expanded-410).

- **Fox stays asleep while you eat.** With Fox 5.1.0, eating while AFK woke you up and left the sleeping fox at your feet. When you did walk away, the fox died in front of you. You can now eat without waking up, and the fox disappears when you leave.

- **Packs can lock a layer behind an advancement or resource.** The choice appears once the player meets the condition. A form layer can also stay separate from the main origin picker and reopen later. See [Unlock a choice](docs/SUB_ORIGINS.md#originsadvancement-and-originsresource--unlock-a-choice).

- **Three more Origins power types load.** `item_on_item` combines two stacks in an inventory, `prevent_entity_collision` stops entities pushing you, and `prevent_feature_render` hides a cape, elytra, armor, held item or head item. Update clients as well as the server for these. See [Apoli compatibility powers](docs/powers/apoli-compat.md#originsitem_on_item).

- **Imported damage powers check the whole condition.** An `invulnerability` with a condition NeoOrigins couldn't read used to block all damage. It now blocks only what the pack asked for, and a condition that still isn't supported stops the power from loading. `modify_damage_taken` and `modify_damage_dealt` also support more conditions and run their actions. See [Damage conditions](docs/powers/apoli-compat.md#originsmodify_damage_taken).

- **Imported powers can be granted to mobs.** `grant_power` works on a mob if everything the power does can run without a player. If any part needs a player, the mob skips it. See [Grant a power](docs/actions/effects.md#neooriginsgrant_power).

- **`prevent_entity_render` accepts a `bientity_condition`.** Packs can use it to hide projectiles and other entities that aren't alive. See [Vision and rendering](docs/powers/visuals.md#neooriginsprevent_entity_render).

- **More older pack files load.** NeoOrigins updates 1.20 item modifiers, `biome` checks in advancements and quoted `bold` values in `title` commands as it reads them. See [Imported advancements and items](docs/COMPATIBILITY.md#imported-advancements-and-items).

- **Packs can check a player's origin by command.** `/neoorigins has <players> <layer> <origin>` counts the players with that choice. Packs that use the original Origins version of the command work unchanged. `/resource operation` also accepts operators such as `+=` and `=`. See [Commands](docs/COMMANDS.md).

### Breaking / Migration Notes

These affect packs that use Origins or Apoli power types. Check them if you worked around the old behavior.

- **`target_action` means you when an `origins:` power reacts to a hit.** In `origins:action_when_hit` and `origins:modify_damage_taken`, `target_action` now runs on the player who was hit and `actor_action` runs on the attacker, as in Origins. The same applies to `apoli:` and `apace:`. Write the type as `neoorigins:` if you want `target_action` to run on the attacker. See [Hits you take](docs/actions/bientity.md#hits-you-take).

- **`attacker_action_when_hit` now affects the attacker.** It used to run on the player who was hit, so a poisonous origin poisoned itself.

- **`origins:add_velocity` between two entities now pushes the target.** Positive `z` pushes it away from the actor and negative `z` pulls it closer. `neoorigins:add_velocity` still moves the power's holder. See [`add_velocity`](docs/actions/bientity.md#add_velocity).

## v3.0.2

> If you die with 73 energy, you respawn with 73. If you spent it all, the bar stays empty. Powers that change your energy on death still work. Letting go of Sneak ends Fox Hunt, and you can finish Townstead's setup before choosing your origin.
>
> **Java 25** for Minecraft 26.1.x, 26.2, 26.3, 26.4 and 26.4.1 · **Java 21** for Minecraft 1.21.1

### Bug Fixes

- **Resources keep their value through death.** Respawning could put a resource back at its starting value, wiping out a kill count or refilling an empty bar. Both `neoorigins:resource` and imported `origins:resource` powers now use the saved amount, including zero. New grants still use the starting value. If an earlier version saved over a resource value, you'll need a backup to recover it.

- **Fox Hunt switches off when you let go of Sneak.** In ThDilos Fox Origin v5.1.0, Hunt could leave you invisible and show mobs through walls even when you weren't sneaking. Hunt now starts off, even if you already chose Fox. Double-tap Sneak and hold the second press to prepare Hunt. Release Sneak to clear its effects. If you see `fox.thdash.name` in the power list, enable the [matching Fox resource pack](docs/COMPATIBILITY.md#fox-origin-and-legacy-toggles) on each client.

- **The origin picker waits for Townstead ([#187](https://github.com/CyberDay1/NeoOrigins/issues/187)).** On first join, the picker could close another mod's one-time setup screen. If setup opens partway through your choices, the picker resumes where you left off once setup closes. Using an Orb of Origin still opens the picker immediately.

### Compat Improvements

- **The `+26.4` jar now supports Minecraft 26.4.1.**

- **Imported toggles follow the pack's settings.** `active_by_default` sets the starting state. If a pack also supplies `active`, that older setting takes precedence. With `"retain_state": false`, the toggle switches off and runs its `inactive_action` when its condition stops passing. Packs that omit `retain_state` keep the previous behavior.

- **Older saves keep the player's toggle settings.** An action could store `*:*_switch` as a separate switch. NeoOrigins now ignores those stray entries when loading a save. Outside a `multiple` power, that shorthand now works only if exactly one saved switch matches.

- **HUD previews skip fake players.** Fake players created by other mods can have no network connection. NeoOrigins now skips the connection check for these players when syncing resource bars.

- **The [addon scanner](docs/JAVA_API.md#scan-addon-ranges) checks 3.0.2 by default.** The standalone scanner and Gradle check now use the version they were built with unless you specify another one.

## v3.0.1

> If you have three resource bars above one another and the middle one disappears, the top one can now move down to take its place. You can edit a power as JSON in the web editor, switch back to the form or the blocks, and carry on with the same power. A raycast from an Origins pack stops drawing its trail when it hits the wall, and a power that lets you walk on water lets you swim back up if you get underneath it.
>
> **Supports:** Minecraft 26.1.x (Java 25) · Minecraft 26.2 (Java 25) · Minecraft 26.3 (Java 25) · Minecraft 26.4 (Java 25, beta) · Minecraft 1.21.1 (Java 21)

**You can keep your existing packs.** If your Origins, Apoli, Apace or Apugli pack worked on 2.2.48, try it as it is. You don't have to rename your powers, replace `origins:` with `neoorigins:` or start a new world. Most of the backwards compatibility work in 3.0.1 is for packs that already loaded but had a power that did nothing, ran twice or ran on the wrong player. If you worked around one of those, see **Breaking / Migration Notes** below.

**If you use addons, check the version range before updating.** We've kept the 2.2.48 addon API on each Minecraft version. An addon that tells NeoForge it needs a version below 3.0 will still stop the game loading. There's a [scanner](docs/JAVA_API.md#scan-addon-ranges) to check your jars and a [guide to which ones can go in `config/originpacks/`](docs/guides/upgrade.md#can-i-move-an-addon-to-the-compatibility-folder).

### Compat Improvements

- **A power in an older folder keeps its ID.** A pack can still put `oldpack:leap` in `data/oldpack/powers/leap.json` or `data/oldpack/origins/powers/leap.json`. If it supplies both, the second file wins. NeoOrigins also picks up missing definitions from the singular folders some Origins-NeoForge addons use, including Mythic Origins. Of the 31 files Mythic Origins 1.1.3 puts in `origins/power/`, 29 already had definitions in the preferred folders. The other two supply `illusion_magic` and the `kitsune_weakness` group. See [Imported power IDs](docs/COMPATIBILITY.md#imported-power-ids).

- **An addon's own actions and conditions still work inside another action.** If an addon registers `example:heal`, an `if_else` or an `and` that calls `example:heal` gets the addon's action. Without an exact match, `heal`, `origins:heal` and `apoli:heal` can all reach the built-in heal. Keep the namespace the pack came with, particularly on actions that have both a caster and a target. See [Legacy action and condition names](docs/COMPATIBILITY.md#legacy-action-and-condition-names).

- **A pack can refer to its own powers with `*:`.** A `change_resource` in a file from `mypack` that names `*:fox/timer` now changes `mypack:fox/timer`. The same lookup works in conditions. `*:*_timer` still refers to a child of the current `multiple` power, and a reference that names another pack still goes to that pack. Older resource and cooldown lookups such as `oldpack:bundle/inner_group/charge` still reach `oldpack:bundle_inner_group_charge`.

- **ThDilos Fox Origin can give you its settings book.** We tested Fox v5.1.0 with the original ZIPs in `config/originpacks/`. Choosing Fox now awards the root advancement. Equipping the book in the right slot grants its power and taking it out removes the grant. Both still work after `/reload`. The brush interaction now reads the Fox player's fur limit. Support is still partial. Check the overlays and the links in the book with the pack's assets installed. See [Legacy Origins packs](docs/COMPATIBILITY.md#legacy-origins-packs).

- **The Gladiator's second kill counter loads in Origins Classes Ex 1.0.1.** A missing comma in `kill_count_two.json` kept the power from loading. NeoOrigins recognizes that particular file and puts the comma back as it reads it. Your jar stays untouched. A higher-priority pack can still override the counter, so check for the old workaround if you've installed one. See [Classes Ex](docs/COMPATIBILITY.md#classes-ex-gladiator-counter).

- **The Retainer's sword keeps its name.** Origins Backgrounds supplies the name as a component object. `starting_equipment` now reads that as well as the SNBT string it already took. The Backgrounds book and Origins Fantasy TNT recipes also use the ingredient format of the Minecraft version you're playing. Fantasy's flat attribute bonuses work again. See [Starting equipment](docs/powers/items.md#neooriginsstarting_equipment) and [older recipes and attributes](docs/COMPATIBILITY.md#compatibility-additions-in-301).

### Mod Integrations

- **A Mermod tail granted by a power shows up in the water.** `mermod:tail_style` sends the style to the player wearing it and to the players looking at them. A tail with an RGB color now draws at full opacity, and an equipped necklace still takes precedence. We checked the tail appearing, going away and coming back with Mermod 3.3.2 on 1.21.1. You'll need Mermod and its dependencies in `mods/` on both sides. Rendering on 26.x still needs checking with a matching Mermod build. See [Mermod tail styles](docs/COMPATIBILITY.md#mermod-tail-styles).

- **Jade shows the origin of a mob that was already there when you arrived.** Walk up to a mob with an origin and its tooltip now shows the origin ID. Applying or clearing an origin updates the players watching it. On 26.1.x and 26.2 we've also fixed the `Failed to collect shearable blocks` warning older Jade builds could give on startup and reload, by supplying the current loot tables to the collector. See [Jade mob origins](docs/COMPATIBILITY.md#jade-mob-origins).

- **Mythic Origins' Valkyrie can require Divine Wings for the slam ([#164](https://github.com/CyberDay1/NeoOrigins/issues/164)).** Mythic Origins 1.1.3 checks whether you're airborne, so a second jump can set off Valkyrie's Wrath with the wings switched off. There's an [optional override](docs/COMPATIBILITY.md#optional-mythic-origins-valkyrie-fix) you can generate from your own jar to make the slam check the wings too. We've left the addon's behavior alone unless you install the override.

### New / Changed Powers, Actions & Conditions

- **`modify_type_tag` can let one player walk on powder snow.** A power with `"type": "origins:modify_type_tag"` and `"tag": "powder_snow_walkable_mobs"` lets its holder walk across the snow. Take the power away and the usual rules apply again. Other players still need their boots. An origin that disappeared from the picker because too few of its powers loaded can show up again now that this one loads. On 1.21.1 we've also covered underwater breathing, freezing, fall damage and several potion effects. A mod checking the shared entity type directly can still get the vanilla answer. See [Entity type tags and powder snow](docs/COMPATIBILITY.md#entity-type-tags-and-powder-snow).

- **An Apoli loot table can roll the table it replaced.** A fishing power can roll the ordinary fishing loot and add its own catch to it. `apoli:replaced_loot_table` now resolves to the original table when a replacement power selected the new one. Both the older `name` field and the newer `value` work. This also covers the virtual table references in Backgrounds and More Backgrounds. See [Replacing loot tables](docs/COMPATIBILITY.md#replacing-loot-tables).

- **Insomnia modifiers work together.** A power can change how long the phantom spawn check thinks you've been awake. NeoOrigins now reads a list of modifiers, combines them across your active powers and reads a resource's current value when a modifier uses one. Origins Fantasy's zero-insomnia power can keep phantoms away without resetting the time since you last slept. See [Modifying insomnia](docs/COMPATIBILITY.md#modifying-insomnia).

### Raycasts & Block Actions

- **An Origins ray stops drawing particles at the wall it hits.** A 20-block `origins:raycast` with `"command_step": 0.05` used to run `command_along_ray` 400 times even when the block action hit a wall four blocks away. With block hits enabled it now runs 80 times in that case. The trail and the hit action use the same nearest hit. A miss still uses the full distance. `apoli:`, `apace:` and `apugli:` raycasts follow the same rule. See [Raycast settings for older packs](docs/guides/raycasts.md#check-an-old-pack).

- **`add_block` places a block against the face you hit.** Aim at the side of a block of dirt and you can put glass beside it without losing the dirt. `set_block` still changes the dirt itself. The `replaceable` block condition also takes the older spelling `replacable`. An area action can check each position for a replaceable block and rule out fluids before placing anything. Fire picks up the burnable faces around it as soon as it's placed. See [Placing a block](docs/guides/raycasts.md#place-a-block-on-the-face-you-hit).

- **You can check what you're aiming at before paying for the ability ([#160](https://github.com/CyberDay1/NeoOrigins/issues/160)).** A `raycast` condition with both `"entity": true` and `"block": false` can check the nearest living target's type or whether it's in a set the caster keeps. If you want a zombie and a cow walks in front of it, the check fails. The ordinary block check still works with both fields left out. See [`raycast` as a condition](docs/conditions/entity.md#neooriginsraycast).

### Power Grants & Origin Changes

- **Clearing an origin leaves a new addon grant in place.** An addon listening for `PowerRevokedEvent` can grant a power as the old one goes away. The last part of clearing the origin could then strip the attribute modifier the addon had just given you. The new power now keeps its modifier. If two addons grant the same power, revoking one source still leaves the other in place. See [Granting powers at runtime](docs/JAVA_API.md#granting-powers-at-runtime).

- **Umbral keeps its Shadow Orbs when you lose Darkness Mage.** Both powers used the same list of anchors, so one could use up the other's limit or clear its orbs. Each power now keeps its own positions, dimension and limit. On an old save, the first Shadow Orb power to tick or place an orb takes over the old list in the current dimension. See [Shadow Orb](docs/powers/active.md#neooriginsshadow_orb).

### UI & Theming

- **Resource bars can move out of one another's way.** If you put a mana bar between stamina and heat, hiding mana used to leave a hole in the middle. In **Edit HUD**, select the bottom bar, click **Link** and pick the bar that goes above it. Link the third one the same way. When mana disappears, heat drops down beside stamina. When it comes back, heat moves up again. Your existing bars stay where you put them until you link them. See [Link resource bars](docs/concepts/cooldowns-and-hud.md#link-resource-bars-in-301).

- **You can move a bar before it shows up in play.** A resource waiting for its `hud_render.condition` used to be missing from the editor too. It now shows a dimmed preview you can resize, move and link. A cooldown that's ready when you open the editor keeps the place you picked for it in the stack. A bar explicitly switched off with `"should_render": false` stays out of the editor.

- **You can set the gap between linked bars.** Use **−** and **+** beside **Gap** to set the spacing for that stack from 0 to 32 GUI pixels. Click the number to go back to **Auto**. If you only want to line two bars up, hold **Shift** while dragging. They'll snap into alignment and you can still move them separately.

- **You can collapse a pack in the origin picker.** With **Class** sorting in the two-panel picker, click a pack's name to fold its origins away and click again to show them. Searching still finds an origin in a closed group. Clear the search and the groups go back the way you left them. There's also a scrollbar you can drag through a long list.

### Web Editor & In-Game Creators

- **A power has a JSON view alongside Form and Blocks.** In the [web editor](https://cyberday1.github.io/NeoOrigins/editor/) you can set up a power in the form, copy the JSON into another power, change a couple of values and go back to the blocks. **Duplicate** gives the copy its own ID. If you've left a brace out, you can finish the edit or restore the last valid JSON before switching views.

- **Two conditions fit straight into an `and` block.** The round `has_effect` and `fall_flying` blocks didn't fit the opening the editor gave you for a list of conditions. A new `and` or `or` starts with two condition slots. Drop one check into each, then add another slot if you need a third. Block and item conditions have their own slots too. See [Combine two checks](docs/guides/editors.md#combine-two-checks).

- **An evolution power survives a trip through the editor.** If only a later tier used a power, the editor kept the ID in `tier_powers` but left its file out of the exported ZIP. The file now goes back into the ZIP without giving the player that power at tier zero. Powers supplied by another pack keep their references. The editor also reads `min_format` and `max_format` when a pack leaves out `pack_format`. An export covers the selected origin or class, so keep the other files from your original pack. See [Importing an existing pack](docs/guides/editors.md#keep-an-existing-pack-intact).

- **Resizing the game keeps the edit you were making.** Changing GUI scale or resizing the window in an in-game creator keeps the draft, including unfinished JSON. You can scroll inside a long condition to reach fields at the bottom. The creators also catch two powers that would write to the same file before one overwrites the other.

- **The mob creator offers spawn reasons your version of Minecraft knows.** You can pick a trial spawner, and the editors check that you've picked one target, whether that's a type, tag or list of types. Both `spawn_egg` and `spawn_item_use` load. The web editor writes the spelling for the game you picked and points out 26.x-only reasons if you switch back to 1.21.1. See the [wolf example](docs/MOB_ORIGINS.md#file-shape).

### Bug Fixes

- **A raycast damages the player or mob you hit.** An `origins:damage` inside a raycast's `bientity_action` could hurt the caster as well as the target and leave the player who fired it without credit for the hit. It now damages the target and credits the caster, including when it's one of several actions inside `origins:and`. An area action keeps the two apart when it runs a list of actions too. Use `origins:actor_action` if the caster should take damage. See [Raycast damage and fire](docs/actions/targeted.md#neooriginsraycast).

- **A condition on another player checks that player's origin and resources ([#182](https://github.com/CyberDay1/NeoOrigins/issues/182)).** A nested target check can now read the other player's origin and resource value. A mob with no player resource fails that check, even if the value the power is looking for is zero.

- **Water walkers can cross seagrass and kelp ([#183](https://github.com/CyberDay1/NeoOrigins/issues/183)).** A player walking on the water could drop through where a plant reached the surface or get caught on a waterlogged trapdoor. The surface now carries the player across. A fence or wall sticking up through it still gets in the way.

- **You can swim back up through the surface ([#184](https://github.com/CyberDay1/NeoOrigins/issues/184)).** Walking into water from the side or teleporting into it could leave a player with `walk_on_fluid` trapped under the very surface they could stand on. Once your feet are in the water you can swim up through it again.

- **Powers that need a mod you haven't installed stay out of the origin description ([#185](https://github.com/CyberDay1/NeoOrigins/issues/185)).** A power skipped by `required_mods` could still turn up in the list of abilities, including the ones you'd get at a later tier. Both lists now leave it out. An unknown power ID still gets a fallback name so you can spot a missing file.

- **A jump gets the same push on Use, Attack and a skill key ([#186](https://github.com/CyberDay1/NeoOrigins/issues/186)).** A native active ability that ran `add_velocity` on Use or Attack applied its push early enough for movement that tick to take some of it away. It now gets the same initial push as the skill key. If you turned the value up to make up the difference, try the original value again.

- **Phasing no longer carries over to the next world.** The client could keep phasing while it waited for the next world's first update. The server could also remember an XP, food or crafting modifier after the player had lost the power that gave it. Disconnecting clears that state, including the short delay on named key presses on 26.1.x. Saved resources and cooldowns still survive a reconnect.

### Commands & Config

- **`/neoorigins diagnose` shows what finished loading.** A power can fail the first time NeoOrigins tries to read it and still load through a second handler. The command now gives operators the final counts. Try `/neoorigins diagnose origins_classes_ex:kill_count_two` to see which packs supply the Gladiator counter and in what order. The `FINAL` lines in [`logs/neoorigins-compat.log`](docs/COMPATIBILITY.md#reading-the-reload-report) separate powers recovered this way from missing dependencies and powers that never loaded.

- **Choosing an origin gives you its starting gift once.** On 26.x, an imported `entity_action_chosen` could give you another copy or teleport you again each time you logged in. It now runs when you choose the origin that owns it. Choosing a class doesn't repeat the origin's gift. If a power uses that action to set something up every time it's granted, list its power ID in `chosen_on_grant` under `[compat_callbacks]` in `config/neoorigins/admin.toml` and restart the server. That restores the old timing for just that power. See [Legacy callback timing](docs/ADMIN_CONFIG.md#legacy-callback-timing).

- **You can check addons before starting the game.** Run the [standalone addon scanner](docs/JAVA_API.md#scan-addon-ranges) on the whole `mods/` folder so it can see when one mod needs another. As well as checking the version range, it tells you which jars can move to `config/originpacks/`, which need to stay in `mods/` and which need a closer look. It flags malformed power JSON, duplicate files, virtual loot tables and custom power providers. It reads the files without launching Minecraft or moving the jars.

### Under the Hood

- **NeoOrigins spends less time looking up a player's powers.** Several parts of the same tick used to go back through the player's origins and grants to find out which powers they had. They now share that list and still check whether an earlier action took a power away.

- **The power loaders can share a trip through a pack.** When the native and compatibility loaders ask for the same files at the same time, they share the scan. Each gets its own JSON to work on, so translating a legacy power can't change the copy another loader is reading. Reloading also skips folders a ZIP doesn't contain, and the origin loader gets the files it needs in one listing.

- **The addon API and network formats stay compatible with 2.2.48.** We've split the sync code out of `NeoOriginsNetwork` and moved parts of the action and condition parsers into smaller classes. The public entry points, protocol version and packet formats stay the same. Each build checks its compiled API against that Minecraft version's 2.2.48 baseline. We also check the five builds against one another for differences in the aliases, parsers and schemas. See [Legacy parser entry points](docs/ARCHITECTURE.md#legacy-parser-entry-points), [cross-branch checks](DEVELOPMENT.md#cross-branch-compatibility) and [incremental builds](DEVELOPMENT.md#incremental-builds).

#### Benchmarks against 2.2.48

We ran 2.2.48 and the 3.0.1 development builds on local dedicated servers, with the same test addon compiled against 2.2.48 for each Minecraft version. Read each pair as **2.2.48 → 3.0.1**. Lower is better. We measured these builds during the performance pass, before the later HUD, raycast and editor fixes.

**50 players with eight powers each.** The median time NeoOrigins spent ticking the whole group fell by **54.5% to 61.3%**, depending on the Minecraft version. On 1.21.1 that saved about 0.28 ms per tick. The same code allocated about 94% fewer bytes on the server thread across all five versions.

| Minecraft | Median (ms) | Change | P95 (ms) | Bytes allocated per tick |
|---|---:|---:|---:|---:|
| 1.21.1 | 0.4669 → 0.1872 | -59.9% | 0.5988 → 0.2678 | 172,710 → 9,910 |
| 26.1.2 | 0.4252 → 0.1882 | -55.7% | 0.6052 → 0.2923 | 149,630 → 8,817 |
| 26.2 | 0.4265 → 0.1649 | -61.3% | 0.9048 → 0.2509 | 149,618 → 8,819 |
| 26.3 | 0.3599 → 0.1636 | -54.5% | 0.4857 → 0.2954 | 147,232 → 8,832 |
| 26.4 | 0.4744 → 0.1858 | -60.8% | 1.4022 → 0.5137 | 149,685 → 8,819 |

We used simulated players. Each player landed once every ten ticks, and each power ran five condition checks and an addon action on landing. P95 is the time at or below which 95% of the samples finished. The timer covers NeoOrigins' work for the whole group. It excludes client rendering, live connections and most of the server tick, so these percentages don't tell you how much your FPS or TPS will change.

**One player with eight powers, and clearing an origin.** The median time spent on that player came down on all five versions. The slower ticks were less consistent. Clearing an origin was a separate test on the same player, with 2,000 warmups and 1,000 measured clears per run.

| Minecraft | One player, median (ms) | One player, P95 (ms) | Clear origin, median (µs) |
|---|---:|---:|---:|
| 1.21.1 | 0.1956 → 0.1402 | 0.4021 → 0.3498 | 12.60 → 4.65 |
| 26.1.2 | 0.0416 → 0.0301 | 0.1865 → 0.2561 | 10.60 → 4.35 |
| 26.2 | 0.0421 → 0.0354 | 0.2081 → 0.3454 | 8.95 → 5.00 |
| 26.3 | 0.0524 → 0.0373 | 0.4802 → 1.0357 | 10.30 → 4.90 |
| 26.4 | 0.0481 → 0.0349 | 0.6797 → 0.3295 | 9.00 → 3.90 |

On 26.1.2 the one-player P95 went up in both short comparisons. We repeated that test with 300 measured ticks and it went the other way, from 0.9380 to 0.4773 ms. On 26.2 and 26.3 the two short comparisons disagreed on which build was faster at P95. Across all 30 combinations of player count, power count and Minecraft version with at least one player, 29 had a lower median in both comparisons, 20 had a lower P95 in both and all 30 allocated fewer bytes in both.

**Reloading an older pack.** These are repeat `/reload` times in milliseconds for ZIPs containing Origins, Apoli and Apugli powers. They include Minecraft, NeoForge and the other reload listeners. We timed the first load of each size separately and took the median of the next three reloads. The last column goes back to the small pack after loading the largest one.

| Minecraft | 100 files | 1,000 files | 5,000 files | 100 after 5,000 |
|---|---:|---:|---:|---:|
| 1.21.1 | 1,372.6 → 1,140.0 | 1,371.6 → 1,226.6 | 1,622.7 → 995.5 | 1,327.5 → 886.3 |
| 26.1.2 | 1,360.2 → 1,081.7 | 1,356.8 → 1,052.2 | 1,390.1 → 1,001.2 | 1,117.8 → 1,021.7 |
| 26.2 | 1,381.7 → 1,290.4 | 1,356.6 → 1,169.8 | 1,389.3 → 1,401.2 | 1,261.2 → 1,267.6 |
| 26.3 | 1,484.6 → 1,319.5 | 1,273.4 → 1,412.3 | 1,511.4 → 1,335.5 | 1,363.6 → 1,293.8 |
| 26.4 | 4,425.7 → 2,876.9 | 3,137.0 → 3,009.4 | 3,703.5 → 4,073.3 | 3,596.4 → 2,632.7 |

Repeat reloads took less time in 16 of the 20 comparisons. The 5,000-file pack went from 1.62 seconds to just under a second on 1.21.1, but took 0.9% longer on 26.2 and 10.0% longer on 26.4. The other increases were 10.9% for 1,000 files on 26.3 and 0.5% for the return to 100 files on 26.2. First loads could behave differently. On 26.4 the first load of 5,000 files went from 3.96 to 3.17 seconds.

For the main test we ran each build twice, reversing the order for the second pair. Each workload had 40 warmup ticks and 100 measured ticks. The tables give the median of each build's two results. We calculated percentages before rounding. The machine was busy during parts of the 26.4 tests. For each of the four slower reload results, one pair went each way. See [How to run the benchmarks](DEVELOPMENT.md#gameplay-benchmarks-against-2248).

The 3.0.1 builds measured here were 1.21.1 `d3b2e93c2`, 26.1.2 `9475bf0d5`, 26.2 `f66c098cf`, 26.3 `c0c477167`, 26.4 `beb25243c`.

### Documentation

- **There's a guide to bringing a 2.2.48 world across.** The [upgrade guide](docs/guides/upgrade.md) lists the [Minecraft and NeoForge versions](docs/guides/upgrade.md#choose-the-right-build), where each kind of pack goes and what to do if an addon blocks startup. The [testing checklist](docs/guides/testing.md) walks through checking a returning player, a fresh player, a reload and a reconnect.

- **You can follow a power from the editor into a world.** The [editor guide](docs/guides/editors.md) covers the form, blocks, JSON, ZIP imports and the in-game creators. The [raycast examples](docs/guides/raycasts.md) include placing a block and checking a living target. The [mob origin guide](docs/MOB_ORIGINS.md) now explains how a mob gets its origin, what happens when two origins match, how drops roll and which powers work on mobs.

### Breaking / Migration Notes

**Start with a backup of your world, mods, configs and packs.** Try the update on a copy with the same NeoOrigins build on the server and clients. Leave your working packs in place and keep their load order. Check a returning player's origin, class, powers and resources before choosing anything again.

- **An addon with an upper limit of 3.0.0 can block startup.** NeoForge reads `[2.0.0,3.0.0)` as including 2.0.0 and excluding 3.0.0 and everything later. On all five versions our test addon compiled against 2.2.48 failed that check. The same compiled code passed with a range that included 3.0.1. Check for an updated addon for your Minecraft version. See [Moving a 2.x addon to 3.0](docs/JAVA_API.md#moving-a-2x-addon-to-30).

- **Only move a jar if the pack can work without the mod.** The compatibility folder reads data and assets. It can't run Java handlers or supply a mod ID another mod requires. For example, the scanner identified Origins Fantasy 1.1.2 as a candidate for `config/originpacks/`, while Mythic Origins 1.1.3 needs its Java flight code in `mods/`. Keep one active copy. If you still use the old game-root `originpacks/` folder, remember it's a fallback. Once `config/originpacks/` contains packs, NeoOrigins uses that folder on its own. See [Tested addons](docs/COMPATIBILITY.md#addon-placement-examples).

- **Check raycasts that relied on the old range.** Set `"stop_at_hit": false` on an imported raycast to run the whole trail before targeting and give entities the old priority. Native `neoorigins:raycast` keeps that default. Set it to `true` for the nearest enabled hit. Keep block hits on if a wall should shield the target. Review inverted conditions and block actions that used to fail while unsupported.

- **An imported cooldown with no `hud_render` keeps time without showing a bar.** In 2.2.48 a standalone `origins:cooldown` with the field left out drew the native bar. Add `"hud_render": {}` if you want to see it. This also applies to `apoli:cooldown` and `apace:cooldown`. Native cooldowns keep their old default. See [Cooldown bars](docs/powers/apoli-compat.md#originscooldown).

- **Internal counters in a `multiple` power stay off the HUD.** An Origins or Apoli resource inside a `multiple` with neither `hidden` nor `hud_render` set on the child can still be read and changed. This keeps Fox's timers and jump counts from filling the screen. To display one, give that child `"hud_render": {"should_render": true}`. Standalone resources keep their previous default. See [Resource bars in older packs](docs/COMPATIBILITY.md#resource-bars-in-legacy-multiple-powers).

- **Check actions that used to run on every login.** Leave one-time rewards on `entity_action_chosen`. For an action that should run whenever the player gains the power, use `entity_action_gained` or the per-power `chosen_on_grant` setting above.

### Credits

Thanks to everyone who tested the 3.0.1 betas, sent in their packs and reported what happened in game. The examples of bars leaving gaps, conditions that wouldn't fit together and particles going straight through a wall gave us powers we could test the fixes against.

If an older pack still gives you trouble, please [open an issue](https://github.com/CyberDay1/NeoOrigins/issues) with the pack and Minecraft versions, the affected power ID and what you expected it to do. The output of `/neoorigins diagnose` and the relevant lines from `logs/neoorigins-compat.log` help us track it down.

---

[Earlier 2.2 releases](PATCH_NOTES_2_2.md) · [2.0 history](PATCH_NOTES_2_0.md)
