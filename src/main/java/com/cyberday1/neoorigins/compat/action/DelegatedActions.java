package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.registry.FieldSpec;
import com.cyberday1.neoorigins.power.schemaform.FormFieldSpec;

import java.util.List;

import static com.cyberday1.neoorigins.compat.action.BuiltinActions.define;

/** Schemas and bindings for compound actions parsed by ActionParser. */
final class DelegatedActions {
    private DelegatedActions() {}

    static void register() {
        // area_of_effect — run entity_action on every entity in radius, fanning out
        // apply_effect/damage leaves to mobs. `radius` required-ish (schema requires
        // it) but parser defaults to 16 and never hard-fails → modelled optional.
        define("area_of_effect",
            (json, ctx) -> ActionParser.parseAreaOfEffect(json, ctx),
            List.of(
                new FieldSpec("radius", FormFieldSpec.Kind.NUMBER, false).def(16.0).range(0.0, null)
                    .doc("AoE radius in blocks (default 16)."),
                new FieldSpec("entity_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Action run on every caught entity."),
                new FieldSpec("bientity_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Apoli form: bientity action run as (caster, caught entity). Takes precedence over entity_action."),
                new FieldSpec("entity_condition", FormFieldSpec.Kind.REF, false).ref("condition.schema.json")
                    .doc("Optional filter — only entities matching are hit."),
                new FieldSpec("bientity_condition", FormFieldSpec.Kind.REF, false).ref("condition.schema.json")
                    .doc("Apoli form: filter evaluated as (caster, caught entity). A filter that cannot be evaluated against a non-player entity skips the entity fan-out entirely."),
                new FieldSpec("shape", FormFieldSpec.Kind.MIXED, false).def("sphere")
                    .mixedTypes("string", "object")
                    .options("sphere", "cube")
                    .doc("AoE shape (default sphere). May also be an object — { \"type\": \"cone\", \"angle\": 60 } restricts the sphere to a cone of that full width around the caster's look direction."),
                new FieldSpec("include_source", FormFieldSpec.Kind.BOOLEAN, false).def(true)
                    .doc("Include the caster in the AoE. Defaults true for the entity_action form, false for the bientity_action form (Apoli's default)."),
                new FieldSpec("include_target", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("Apoli spelling of include_source."),
                new FieldSpec("ignore_friendly_fire", FormFieldSpec.Kind.BOOLEAN, false)
                    .doc("Skip the server's friendly-fire filters (protect_owned_pets, protect_minions, protect_animals, protect_villagers, protect_iron_golems in gameplay.toml) so this AoE hits those mobs too. Left out, it is false unless entity_condition or bientity_condition passes only the caster's own pets (owner, or an and with owner in it): those pets were picked on purpose, so they are not skipped. The same goes for an action that only heals its targets. Write false to keep the filters on even then. Does not change whether the caster is included (see include_source)."),
                new FieldSpec("block_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Apoli block fan-out: action run at every BLOCK position in radius (centered on the context block when one resolves, else the source's feet), each published as the context block. Sweep radius is radius when set (capped at 16), else 2."),
                new FieldSpec("block_condition", FormFieldSpec.Kind.REF, false).ref("block_condition.schema.json")
                    .doc("Optional block filter for the block fan-out — only positions matching it run block_action. Only used with block_action.")));

        // raycast — cast a ray from the eyes; run block/bientity/miss actions.
        define("raycast",
            (json, ctx) -> ActionParser.parseRaycast(json, ctx),
            List.of(
                new FieldSpec("distance", FormFieldSpec.Kind.NUMBER, false).def(10.0).range(0.0, null)
                    .doc("Max ray length in blocks (default 10)."),
                new FieldSpec("block", FormFieldSpec.Kind.BOOLEAN, false).def(true)
                    .doc("Test for block collisions (default true)."),
                new FieldSpec("entity", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("Test for entity collisions (default false)."),
                new FieldSpec("fluid_handling", FormFieldSpec.Kind.ENUM, false).def("none")
                    .options("none", "source_only", "any")
                    .doc("How fluids are treated (default none)."),
                new FieldSpec("shape_type", FormFieldSpec.Kind.ENUM, false).def("visual")
                    .options("visual", "outline", "collider")
                    .doc("Block shape for the trace: visual (default), outline or collider. visual and collider pass through blocks with no collision (crops, saplings, short grass, flowers); use outline, the crosshair's shape, to hit those."),
                new FieldSpec("block_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Action when a block is hit; ~ ~ ~ resolves to the hit block."),
                new FieldSpec("bientity_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Action when an entity is hit (with the hit entity as target context)."),
                new FieldSpec("miss_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Action when nothing is hit within range."),
                new FieldSpec("before_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Entity action run once before the ray is cast, regardless of hit outcome (e.g. consume a reagent)."),
                new FieldSpec("command_along_ray", FormFieldSpec.Kind.STRING, false)
                    .doc("Optional command run at each step along the ray (fires regardless of hit)."),
                new FieldSpec("command_step", FormFieldSpec.Kind.NUMBER, false).def(1.0).range(0.0, null)
                    .doc("Block increment between command_along_ray executions (default 1)."),
                new FieldSpec("stop_at_hit", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("Stop at the nearest enabled hit. Defaults to true for imported raycasts and false for native ones. False runs the full trail before targeting and prioritizes entities. Misses use the full distance."),
                new FieldSpec("command_at_hit", FormFieldSpec.Kind.STRING, false)
                    .doc("Optional command run at the precise impact point when the ray hits a block or entity.")));

        // equipped_item_action — read a slot's stack and run an ItemAction on it.
        define("equipped_item_action",
            (json, ctx) -> ActionParser.parseEquippedItemAction(json),
            List.of(
                new FieldSpec("equipment_slot", FormFieldSpec.Kind.ENUM, false).def("mainhand")
                    .options("mainhand", "offhand", "head", "chest", "legs", "feet")
                    .doc("Equipment slot to read the stack from (default mainhand)."),
                new FieldSpec("item_action", FormFieldSpec.Kind.REF, false)
                    .ref("item_action.schema.json")
                    .doc("ItemAction to run on the stack (consume, damage, set-NBT, etc.). Legacy key \"action\" is also accepted."),
                new FieldSpec("reset_repair_cost", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("Handed to a remove_enchantment item_action: also clear the stack's anvil repair cost. Packs write it here; the item action's own field is read too.")));

        // modify_inventory — filter inventory stacks and run an ItemAction on each.
        define("modify_inventory",
            (json, ctx) -> ActionParser.parseModifyInventory(json),
            List.of(
                new FieldSpec("item_condition", FormFieldSpec.Kind.REF, false)
                    .ref("item_condition.schema.json")
                    .doc("Optional ItemCondition filtering which stacks to process."),
                new FieldSpec("item_action", FormFieldSpec.Kind.REF, false)
                    .ref("item_action.schema.json")
                    .doc("ItemAction run on each matching stack."),
                new FieldSpec("process_mode", FormFieldSpec.Kind.ENUM, false).def("items")
                    .options("items", "stacks")
                    .doc("items (default) counts individual items; stacks counts whole stacks toward the limit."),
                new FieldSpec("limit", FormFieldSpec.Kind.INTEGER, false).def(0).range(0.0, null)
                    .doc("Cap on items/stacks processed; 0 = no limit (default 0)."),
                new FieldSpec("slot", FormFieldSpec.Kind.STRING, false)
                    .doc("Restrict to a single slot: mainhand, offhand, head, chest, legs, feet, or a raw inventory index. All slots if absent.")));

        // spawn_lingering_area — spawn a recurring effect-cloud entity.
        define("spawn_lingering_area",
            (json, ctx) -> ActionParser.parseSpawnLingeringArea(json, ctx),
            List.of(
                new FieldSpec("radius", FormFieldSpec.Kind.NUMBER, false).def(3.0)
                    .doc("Effect cloud radius (default 3.0)."),
                new FieldSpec("duration_ticks", FormFieldSpec.Kind.INTEGER, false).def(100).range(1.0, null)
                    .doc("Lifetime in ticks (default 100)."),
                new FieldSpec("interval_ticks", FormFieldSpec.Kind.INTEGER, false).def(20).range(1.0, null)
                    .doc("Ticks between entity_action firings (default 20)."),
                new FieldSpec("effect_type", FormFieldSpec.Kind.STRING, false)
                    .doc("Visual effect palette id (client-side; optional)."),
                new FieldSpec("particle_type", FormFieldSpec.Kind.STRING, false).def("minecraft:witch")
                    .doc("Particle id rendered (default minecraft:witch)."),
                new FieldSpec("entity_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Action run every interval against caught entities.")));

        // spawn_black_hole — spawn a pull-and-damage entity.
        define("spawn_black_hole",
            (json, ctx) -> ActionParser.parseSpawnBlackHole(json, ctx),
            List.of(
                new FieldSpec("radius", FormFieldSpec.Kind.NUMBER, false).def(6.0)
                    .doc("Pull radius (default 6.0)."),
                new FieldSpec("duration_ticks", FormFieldSpec.Kind.INTEGER, false).def(100).range(1.0, null)
                    .doc("Lifetime (default 100)."),
                new FieldSpec("pull_strength", FormFieldSpec.Kind.NUMBER, false).def(1.5)
                    .doc("Per-tick pull magnitude (default 1.5)."),
                new FieldSpec("damage_per_tick", FormFieldSpec.Kind.NUMBER, false).def(2.0)
                    .doc("Damage applied per tick to caught entities (default 2.0)."),
                new FieldSpec("effect_type", FormFieldSpec.Kind.STRING, false)
                    .doc("Visual palette id (client-side; optional).")));

        // spawn_tornado — spawn a pull/lift/spin vortex entity.
        define("spawn_tornado",
            (json, ctx) -> ActionParser.parseSpawnTornado(json, ctx),
            List.of(
                new FieldSpec("radius", FormFieldSpec.Kind.NUMBER, false).def(5.0)
                    .doc("Vortex radius (default 5.0)."),
                new FieldSpec("duration_ticks", FormFieldSpec.Kind.INTEGER, false).def(100).range(1.0, null)
                    .doc("Lifetime (default 100)."),
                new FieldSpec("pull_strength", FormFieldSpec.Kind.NUMBER, false).def(1.0)
                    .doc("Horizontal pull magnitude (default 1.0)."),
                new FieldSpec("lift_strength", FormFieldSpec.Kind.NUMBER, false).def(0.5)
                    .doc("Upward lift magnitude (default 0.5)."),
                new FieldSpec("spin_strength", FormFieldSpec.Kind.NUMBER, false).def(0.5)
                    .doc("Tangential spin magnitude (default 0.5)."),
                new FieldSpec("damage_per_interval", FormFieldSpec.Kind.NUMBER, false).def(2.0)
                    .doc("Damage per interval (default 2.0)."),
                new FieldSpec("damage_interval_ticks", FormFieldSpec.Kind.INTEGER, false).def(10).range(1.0, null)
                    .doc("Ticks between damage applications (default 10)."),
                new FieldSpec("move_speed", FormFieldSpec.Kind.NUMBER, false).def(0.2).range(0.0, null)
                    .doc("Blocks/tick the funnel drifts forward along the caster's facing (0 = stationary; default 0.2)."),
                new FieldSpec("gravity", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("When true the funnel falls under gravity until its base hits the ground, so a tornado spawned in mid-air drops while it drifts forward (default false = hovers at spawn height)."),
                new FieldSpec("impact_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Composable action run on each damage-interval tick against every entity caught inside the funnel's inner radius. When set it REPLACES the built-in damage_per_interval; omit to keep the default damage."),
                new FieldSpec("effect_type", FormFieldSpec.Kind.STRING, false)
                    .doc("Visual palette id (client-side; optional).")));

        // spawn_projectile_rain — rain projectiles down across a disk: real
        // entities (projectile field) or choreographed baked-mesh blades (model
        // field, default a spectral sword). Kept under the legacy alias
        // spawn_sword_rain so existing packs keep working.
        define("spawn_projectile_rain",
            List.of("spawn_sword_rain"),
            (json, ctx) -> ActionParser.parseSpawnProjectileRain(json, ctx),
            List.of(
                new FieldSpec("radius", FormFieldSpec.Kind.NUMBER, false).def(6.0)
                    .doc("Radius of the disk the projectiles rain across (default 6.0)."),
                new FieldSpec("duration_ticks", FormFieldSpec.Kind.INTEGER, false).def(70).range(1.0, null)
                    .doc("How long the storm lingers before fading (default 70)."),
                new FieldSpec("count", FormFieldSpec.Kind.INTEGER, false).def(16).range(1.0, null)
                    .doc("Number of projectiles in the storm (default 16). Legacy alias: sword_count."),
                new FieldSpec("damage_per_impact", FormFieldSpec.Kind.NUMBER, false).def(4.0)
                    .doc("Damage each landing projectile deals to foes near it (default 4.0). Legacy alias: damage_per_sword. Ignored when impact_action is set."),
                new FieldSpec("knockup", FormFieldSpec.Kind.NUMBER, false).def(0.5)
                    .doc("Upward velocity applied to struck foes (default 0.5)."),
                new FieldSpec("impact_radius", FormFieldSpec.Kind.NUMBER, false).def(2.0)
                    .doc("Horizontal radius of each projectile's hit (default 2.0)."),
                new FieldSpec("telegraph_ticks", FormFieldSpec.Kind.INTEGER, false).def(14).range(0.0, null)
                    .doc("Lead-in ticks the ground telegraph shows before the first projectile lands (default 14; 0 = no lead-in)."),
                new FieldSpec("weapon_damage_scale", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Per-blade bonus = this × the caster's attack-damage attribute (folds in the held weapon), captured at cast time. 0 = flat damage."),
                new FieldSpec("impact_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Composable action run at each blade's landing point against entities within impact_radius. When set it REPLACES the built-in damage/knockup; omit to keep the default damage."),
                new FieldSpec("model", FormFieldSpec.Kind.STRING, false).def("sword")
                    .doc("Which falling-blade model the client renders. Built-in: 'sword' (spectral blade). Unknown ids fall back to 'sword'. Ignored when 'projectile' is set (real entities draw themselves)."),
                new FieldSpec("projectile", FormFieldSpec.Kind.STRING, false)
                    .doc("Real entity-type id to rain instead of the baked-mesh blade (e.g. minecraft:arrow, minecraft:trident). Each scatter point spawns this ACTUAL entity from the sky to fall under real physics; impact_action becomes its on-hit (caster-owned). Unknown/unset id keeps the spectral-blade visual."),
                new FieldSpec("projectile_speed", FormFieldSpec.Kind.NUMBER, false).def(1.0).range(0.0, null)
                    .doc("Initial downward launch speed of each rained entity; gravity then accelerates it (default 1.0). Only used when 'projectile' is set."),
                new FieldSpec("spawn_height", FormFieldSpec.Kind.NUMBER, false).def(18.0).range(0.0, null)
                    .doc("Blocks above each scatter point the entity spawns from (default 18.0). Only used when 'projectile' is set."),
                new FieldSpec("tag", FormFieldSpec.Kind.STRING, false)
                    .doc("SNBT compound merged onto each rained entity (e.g. \"{pickup:1b}\" so fired arrows can be picked up). Only used when 'projectile' is set."),
                new FieldSpec("follow_terrain", FormFieldSpec.Kind.BOOLEAN, false).def(true)
                    .doc("When true (default) each blade/projectile lands on the surface Y under its own scatter point (MOTION_BLOCKING heightmap), so the storm follows hills/stairs instead of all dropping on one flat plane. Set false to lock every drop to the storm center's Y."),
                new FieldSpec("origin", FormFieldSpec.Kind.STRING, false).def("self")
                    .doc("Where the storm centers: 'self' (around caster), 'look' (what the caster aims at), or 'impact' (projectile hit point)."),
                new FieldSpec("effect_type", FormFieldSpec.Kind.STRING, false)
                    .doc("Visual palette id (client-side; optional).")));

        // spawn_telegraph — a particle-only ground danger marker (contracting
        // reticle) that optionally fires a composable action when it expires.
        define("spawn_telegraph",
            (json, ctx) -> ActionParser.parseSpawnTelegraph(json, ctx),
            List.of(
                new FieldSpec("radius", FormFieldSpec.Kind.NUMBER, false).def(3.0)
                    .doc("Radius of the marked danger zone (default 3.0)."),
                new FieldSpec("duration_ticks", FormFieldSpec.Kind.INTEGER, false).def(20).range(1.0, null)
                    .doc("Wind-up length: ticks the reticle takes to contract before it expires (default 20)."),
                new FieldSpec("on_expire", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Composable action run once when the wind-up ends, against entities within radius (caster excluded). Omit for a pure dodge cue with no payoff."),
                new FieldSpec("origin", FormFieldSpec.Kind.STRING, false).def("self")
                    .doc("Where the marker centers: 'self' (at caster), 'look' (what the caster aims at), or 'impact' (projectile hit point)."),
                new FieldSpec("effect_type", FormFieldSpec.Kind.STRING, false)
                    .doc("Visual palette id (client-side; optional).")));

        // chain_to_nearest — pull the player toward the nearest matching entity.
        define("chain_to_nearest",
            (json, ctx) -> ActionParser.parseChainToNearest(json, ctx),
            List.of(
                new FieldSpec("radius", FormFieldSpec.Kind.NUMBER, false).def(16.0)
                    .doc("Search radius (default 16)."),
                new FieldSpec("speed", FormFieldSpec.Kind.NUMBER, false).def(1.0)
                    .doc("Pull speed (default 1.0)."),
                new FieldSpec("target_condition", FormFieldSpec.Kind.REF, false).ref("condition.schema.json")
                    .doc("Optional filter — only entities matching are valid targets.")));

        // pull_entities — pull nearby entities toward the caster.
        define("pull_entities",
            (json, ctx) -> ActionParser.parsePullEntities(json, ctx),
            List.of(
                new FieldSpec("radius", FormFieldSpec.Kind.NUMBER, false).def(8.0)
                    .doc("Pull radius (default 8)."),
                new FieldSpec("strength", FormFieldSpec.Kind.NUMBER, false).def(0.5)
                    .doc("Pull magnitude per entity (default 0.5)."),
                new FieldSpec("include_players", FormFieldSpec.Kind.BOOLEAN, false).def(true)
                    .doc("Whether to pull other players (default true)."),
                new FieldSpec("entity_condition", FormFieldSpec.Kind.REF, false).ref("condition.schema.json")
                    .doc("Optional filter on which entities to pull.")));

        // cast_spell — cast an inline author-baked Build A Spell (buildaspell)
        // spell as the player. Every BaS-typed reference is isolated in
        // compat.buildaspell.BuildASpellBridge and only class-loaded behind the
        // ModList.isLoaded("buildaspell") gate below, so packs that use this
        // action on servers without BaS degrade to a logged no-op rather than a
        // class-load error. The Spell is built ONCE here at parse time (a reusable
        // POJO per the BaS contract) and captured in the returned action; each
        // dispatch is a single cast. Cost is charged on the NeoOrigins power, so the
        // BaS mana pool is never touched (consumeMana=false). Gate the power with
        // "required_mods": ["buildaspell"] so it doesn't even load without BaS.
        define("cast_spell",
            (json, ctx) -> {
                String delivery = json.has("delivery") ? json.get("delivery").getAsString() : "";
                List<String> components = new java.util.ArrayList<>();
                if (json.has("components") && json.get("components").isJsonArray()) {
                    for (com.google.gson.JsonElement el : json.getAsJsonArray("components")) {
                        if (el.isJsonPrimitive()) components.add(el.getAsString());
                    }
                }
                if (delivery.isBlank() || components.isEmpty()) {
                    NeoOrigins.LOGGER.warn(
                        "[BaS] cast_spell in '{}' needs a non-blank 'delivery' and a non-empty 'components' list — power does nothing",
                        ctx);
                    return EntityAction.noop();
                }
                if (!net.neoforged.fml.ModList.get().isLoaded("buildaspell")) {
                    NeoOrigins.LOGGER.warn(
                        "[BaS] cast_spell in '{}' requires Build A Spell (buildaspell), which isn't installed — power does nothing. Gate it with \"required_mods\": [\"buildaspell\"].",
                        ctx);
                    return EntityAction.noop();
                }
                return com.cyberday1.neoorigins.compat.buildaspell.BuildASpellBridge.castSpell(delivery, components, ctx);
            },
            List.of(
                new FieldSpec("delivery", FormFieldSpec.Kind.ENUM, true)
                    .options("rune", "sight", "self", "cast", "tracking")
                    .doc("How the spell is delivered. One of Build A Spell's 5 delivery methods: `rune`, `sight`, `self`, `cast`, `tracking`."),
                new FieldSpec("components", FormFieldSpec.Kind.ARRAY, true)
                    .itemPattern("^(compat:)?[a-z0-9_.]+$")
                    .doc("The ordered component list, EFFECT-FIRST: each effect id is followed by the modifier ids that apply to it (a modifier binds to the PRECEDING effect; one before the first effect is silently dropped). Effect/modifier ids come from Build A Spell; `compat:*` ids pass through verbatim. Easiest path: build the spell in-game and use BaS's \"Export to Power\" button, which emits this list in the correct order.")));

        // cast_iron_spell — cast a spell from Iron's Spells 'n Spellbooks
        // (irons_spellbooks) as the player. Every Iron's-typed reference is isolated
        // in compat.irons_spellbooks.IronsSpellsBridge and only class-loaded behind
        // the ModList.isLoaded("irons_spellbooks") gate below, so packs that use this
        // action on servers without Iron's Spells degrade to a logged no-op rather
        // than a class-load error. Iron's Spells is a SOFT dep compiled against a
        // hand-written API stub (src/apistubs/java/io/redspace/ironsspellbooks), never
        // bundled. Cost is charged on the NeoOrigins power by default (consume_mana=
        // false), so the Iron's mana pool is untouched; set consume_mana=true to draw
        // from and gate on it. Gate the power with "required_mods":["irons_spellbooks"]
        // so it doesn't even load without the mod.
        define("cast_iron_spell",
            (json, ctx) -> {
                String spellId = json.has("spell") ? json.get("spell").getAsString() : "";
                if (spellId.isBlank()) {
                    NeoOrigins.LOGGER.warn(
                        "[Iron's Spells] cast_iron_spell in '{}' needs a non-blank 'spell' id — power does nothing",
                        ctx);
                    return EntityAction.noop();
                }
                int level = json.has("level") ? json.get("level").getAsInt() : 1;
                boolean consumeMana = json.has("consume_mana") && json.get("consume_mana").getAsBoolean();
                boolean triggerCooldown = !json.has("trigger_cooldown") || json.get("trigger_cooldown").getAsBoolean();
                String mode = json.has("mode") ? json.get("mode").getAsString() : "instant";
                if (!net.neoforged.fml.ModList.get().isLoaded("irons_spellbooks")) {
                    NeoOrigins.LOGGER.warn(
                        "[Iron's Spells] cast_iron_spell in '{}' requires Iron's Spells 'n Spellbooks (irons_spellbooks), which isn't installed — power does nothing. Gate it with \"required_mods\": [\"irons_spellbooks\"].",
                        ctx);
                    return EntityAction.noop();
                }
                return com.cyberday1.neoorigins.compat.irons_spellbooks.IronsSpellsBridge.castSpell(
                    spellId, level, consumeMana, triggerCooldown, mode, ctx);
            },
            List.of(
                new FieldSpec("spell", FormFieldSpec.Kind.STRING, true)
                    .pattern("^[a-z0-9_.-]+:[a-z0-9_./-]+$")
                    .doc("The Iron's Spells 'n Spellbooks spell id to cast, e.g. `irons_spellbooks:fireball`, `irons_spellbooks:magic_missile`, `irons_spellbooks:heal`, `irons_spellbooks:teleport`, `irons_spellbooks:chain_lightning`. Unknown ids resolve to a no-op with a logged warning."),
                new FieldSpec("level", FormFieldSpec.Kind.INTEGER, false)
                    .def(1).range(1.0, null)
                    .doc("Spell level (power). Clamped to at least 1 and to the spell's own max level. Default 1."),
                new FieldSpec("consume_mana", FormFieldSpec.Kind.BOOLEAN, false)
                    .def(false)
                    .doc("When true the cast draws from the player's Iron's Spells mana pool and is refused (logged no-op) if there isn't enough — creative players bypass the check. When false (default) the mana pool is untouched; charge cost on the NeoOrigins power instead."),
                new FieldSpec("trigger_cooldown", FormFieldSpec.Kind.BOOLEAN, false)
                    .def(true)
                    .doc("Whether to apply the spell's Iron's Spells cooldown after casting. Default true."),
                new FieldSpec("mode", FormFieldSpec.Kind.ENUM, false)
                    .options("instant", "channel").def("instant")
                    .doc("`instant` fires the spell's effect directly in one shot (good for keybind/on-hit triggers). `channel` runs the full animated cast — INSTANT spells complete inline, LONG/CONTINUOUS spells channel over time. Default `instant`.")));
    }
}
