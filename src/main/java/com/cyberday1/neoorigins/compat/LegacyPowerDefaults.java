package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.NeoOrigins;
import com.google.gson.JsonObject;

import java.util.Map;

/** Fresh definitions for built-in Origins powers referenced without a pack file. */
final class LegacyPowerDefaults {
    private LegacyPowerDefaults() {}

    static final Map<String, java.util.function.Supplier<JsonObject>> DEFINITIONS = Map.ofEntries(
            Map.entry("origins:elytra",              () -> json("neoorigins:natural_glide")),
            Map.entry("origins:fire_immunity",       () -> json("neoorigins:prevent_action", "action", "fire")),
            Map.entry("origins:fresh_air",           () -> freshAirJson()),
            Map.entry("origins:like_water",          () -> json("neoorigins:ignore_water")),
            Map.entry("origins:aquatic",             () -> json("neoorigins:entity_group", "group", "water")),
            Map.entry("origins:water_vision",        () -> waterVisionJson()),
            Map.entry("origins:aqua_affinity",       () -> json("neoorigins:underwater_mining_speed")),
            Map.entry("origins:conduit_power_on_land", () -> json("neoorigins:conduit_power_on_land")),
            Map.entry("origins:air_from_potions",    () -> json("neoorigins:water_breathing")),
            Map.entry("origins:water_breathing",     () -> json("neoorigins:water_breathing")),
            Map.entry("origins:swim_speed",          () -> json("neoorigins:attribute_modifier", "attribute", "minecraft:water_movement_efficiency", "amount", 0.5, "operation", "add_value")),
            Map.entry("origins:night_vision",        () -> nightVisionJson()),
            Map.entry("origins:slow_falling",        () -> json("neoorigins:prevent_action", "action", "fall_damage")),
            Map.entry("origins:climbing",            () -> json("neoorigins:wall_climbing")),
            Map.entry("origins:shulker_inventory",   () -> json("neoorigins:extra_inventory")),
            Map.entry("origins:phantomize",          () -> json("neoorigins:phantom_form")),
            Map.entry("origins:translucent",         () -> json("neoorigins:model_color", "red", 1.0, "green", 1.0, "blue", 1.0, "alpha", 0.5)),
            // ── Felvaxian / common addon references ──
            Map.entry("origins:carnivore",           () -> meatFoodsRestrictionJson(true)),
            Map.entry("origins:cat_vision",           () -> nightVisionJson()),
            Map.entry("origins:fall_immunity",        () -> json("neoorigins:attribute_modifier", "attribute", "minecraft:generic.safe_fall_distance", "amount", 1000.0, "operation", "add_value")),
            // strong_ankles: Feline "you take less fall damage" — real Origins
            // halves it (apoli:modify_fall_damage multiply_base_additive -0.5).
            // Route it through the native mod_fall_damage seam (same one
            // action_on_event/modify_fall_damage consume) so base*(1-0.5)=base*0.5.
            Map.entry("origins:strong_ankles",        () -> strongAnklesJson()),
            Map.entry("origins:launch_into_air",      () -> json("neoorigins:active_ability")),
            Map.entry("origins:light_armor",          () -> json("neoorigins:restrict_armor", "armor_class", "heavy")),
            Map.entry("origins:nine_lives",           () -> json("neoorigins:attribute_modifier", "attribute", "minecraft:generic.max_health", "amount", -2.0, "operation", "add_value")),
            Map.entry("origins:no_shield",            () -> json("neoorigins:prevent_action", "action", "shield")),
            Map.entry("origins:vegetarian",           () -> meatFoodsRestrictionJson(false)),
            Map.entry("origins:weak_arms",            () -> json("neoorigins:break_speed_modifier", "multiplier", 0.5)),
            // ── Rock/earthen addon references (e.g. "wou" rock_human) ──
            // strong_arms: real Origins lets bare hands mine tool-required
            // blocks as the proper tool would. bare_hand_tool maps exactly —
            // point it at a netherite pickaxe (stone/ore tier + speed).
            Map.entry("origins:strong_arms",          () -> json("neoorigins:bare_hand_tool", "tool", "minecraft:netherite_pickaxe")),
            // strong_arms_break_speed: the companion break-speed boost. The
            // break_speed_modifier codec field is "multiplier" (values >1 speed
            // up, <1 slow down — cf. weak_arms above at 0.5).
            Map.entry("origins:strong_arms_break_speed", () -> json("neoorigins:break_speed_modifier", "multiplier", 5.0)),
            Map.entry("origins:natural_armor",        () -> naturalArmorJson()),
            Map.entry("origins:more_exhaustion",      () -> moreExhaustionJson()),
            // master_of_webs is web movement and web climbing, not climbing every
            // wall; the bare id can only stand for one power, so it takes the movement.
            Map.entry("origins:master_of_webs",       () -> json("neoorigins:cobweb_affinity", "climb", true)),
            Map.entry("origins:arthropod",            () -> json("neoorigins:entity_group", "group", "arthropod")),
            Map.entry("origins:fragile",              () -> json("neoorigins:attribute_modifier", "attribute", "minecraft:generic.max_health", "amount", -6.0, "operation", "add_value")),
            // origins:phasing is Apoli's noclip-through-walls (gravity intact,
            // sneak-to-phase-down) — it does NOT grant flight. phantom_form
            // (origins:phantomize, line above) DOES arm creative flight, so it
            // was the wrong target: it let phasing players jump-fly. wraith_phase
            // is the velocity-driven, flight-free noclip purpose-built for this.
            Map.entry("origins:phasing",              () -> json("neoorigins:wraith_phase")),
            Map.entry("origins:burn_in_daylight",     () -> burnInDaylightJson()),
            Map.entry("origins:damage_from_potions",  () -> json("neoorigins:effect_immunity")),
            Map.entry("origins:more_kinetic_damage",  () -> json("neoorigins:attribute_modifier", "attribute", "minecraft:generic.safe_fall_distance", "amount", -2.0, "operation", "add_value")),
            Map.entry("origins:throw_ender_pearl",    () -> json("neoorigins:active_ability")),
            Map.entry("origins:pumpkin_hate",         () -> json("neoorigins:restrict_armor", "armor_class", "pumpkin")),
            Map.entry("origins:hotblooded",           () -> hotbloodedJson()),
            Map.entry("origins:water_vulnerability",  () -> waterVulnerabilityJson()),
            Map.entry("origins:flame_particles",      () -> json("neoorigins:particle", "particle", "minecraft:flame")),
            Map.entry("origins:damage_from_snowballs", () -> snowballDamageJson()),
            Map.entry("origins:nether_spawn",         () -> netherSpawnJson())
        );

    private static com.google.gson.JsonObject json(String type) {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("type", type);
        return o;
    }

    private static com.google.gson.JsonObject json(String type, String k1, String v1) {
        com.google.gson.JsonObject o = json(type);
        o.addProperty(k1, v1);
        return o;
    }

    private static com.google.gson.JsonObject json(String type, String k1, String v1, String k2, String v2) {
        com.google.gson.JsonObject o = json(type);
        o.addProperty(k1, v1); o.addProperty(k2, v2);
        return o;
    }

    private static com.google.gson.JsonObject json(String type, String k1, boolean v1) {
        com.google.gson.JsonObject o = json(type);
        o.addProperty(k1, v1);
        return o;
    }

    private static com.google.gson.JsonObject json(String type, String k1, double v1) {
        com.google.gson.JsonObject o = json(type);
        o.addProperty(k1, v1);
        return o;
    }

    private static com.google.gson.JsonObject json(String type, String k1, double v1, String k2, double v2, String k3, double v3, String k4, double v4) {
        com.google.gson.JsonObject o = json(type);
        o.addProperty(k1, v1); o.addProperty(k2, v2);
        o.addProperty(k3, v3); o.addProperty(k4, v4);
        return o;
    }

    private static com.google.gson.JsonObject json(String type, String k1, String v1, String k2, double v2, String k3, String v3) {
        com.google.gson.JsonObject o = json(type);
        o.addProperty(k1, v1); o.addProperty(k2, v2); o.addProperty(k3, v3);
        return o;
    }

    /**
     * origins:burn_in_daylight — Apoli's BURN(interval 20, 6s) under "exposed to the
     * sun and not invisible". A bare condition_passive stood in here, which has no
     * condition and no action and so did nothing at all. This is the same JSON the
     * mod's own classic Phantom ships as {@code classic_phantom_photoallergic}.
     */
    private static com.google.gson.JsonObject burnInDaylightJson() {
        com.google.gson.JsonObject o = json("neoorigins:burn");
        o.addProperty("interval", 20);
        o.addProperty("burn_duration", 120);
        com.google.gson.JsonObject inSun = new com.google.gson.JsonObject();
        inSun.addProperty("type", "neoorigins:exposed_to_sun");
        com.google.gson.JsonObject invisible = new com.google.gson.JsonObject();
        invisible.addProperty("type", "neoorigins:invisible");
        com.google.gson.JsonObject notInvisible = new com.google.gson.JsonObject();
        notInvisible.addProperty("type", "neoorigins:not");
        notInvisible.add("condition", invisible);
        com.google.gson.JsonArray conditions = new com.google.gson.JsonArray();
        conditions.add(inSun);
        conditions.add(notInvisible);
        com.google.gson.JsonObject and = new com.google.gson.JsonObject();
        and.addProperty("type", "neoorigins:and");
        and.add("conditions", conditions);
        o.add("condition", and);
        return o;
    }

    /**
     * origins:water_vulnerability — 2 damage a second in water or rain, as upstream's
     * damage_over_time configures it. Emitted in already-remapped
     * {@code condition_passive} form on purpose: {@code neoorigins:damage_in_water} is
     * a legacy alias, and the alias table is only consulted for powers that arrive as
     * files, so naming it here resolved to no type at all and the stand-in vanished
     * without a log line. Same reason as {@link #nightVisionJson()}.
     */
    private static com.google.gson.JsonObject waterVulnerabilityJson() {
        com.google.gson.JsonObject o = json("neoorigins:condition_passive");
        o.addProperty("interval", 20);
        com.google.gson.JsonObject inWater = new com.google.gson.JsonObject();
        inWater.addProperty("type", "neoorigins:in_water");
        com.google.gson.JsonObject inRain = new com.google.gson.JsonObject();
        inRain.addProperty("type", "neoorigins:in_rain");
        com.google.gson.JsonArray any = new com.google.gson.JsonArray();
        any.add(inWater);
        any.add(inRain);
        com.google.gson.JsonObject or = new com.google.gson.JsonObject();
        or.addProperty("type", "neoorigins:or");
        or.add("conditions", any);
        o.add("condition", or);
        com.google.gson.JsonObject damage = new com.google.gson.JsonObject();
        damage.addProperty("type", "neoorigins:damage");
        damage.addProperty("amount", 2.0);
        com.google.gson.JsonObject source = new com.google.gson.JsonObject();
        source.addProperty("name", "drown");
        damage.add("source", source);
        o.add("entity_action", damage);
        return o;
    }

    /**
     * origins:hotblooded — immunity to poison and hunger, as upstream configures it.
     * The stand-in was a bare effect_immunity, which lists no effect and so blocks
     * nothing; the mod's own classic Blazeling ships exactly these two.
     */
    private static com.google.gson.JsonObject hotbloodedJson() {
        com.google.gson.JsonObject o = json("neoorigins:effect_immunity");
        com.google.gson.JsonArray effects = new com.google.gson.JsonArray();
        effects.add("minecraft:poison");
        effects.add("minecraft:hunger");
        o.add("effects", effects);
        return o;
    }

    /** Blazeborn's +3 from snowballs; see OriginsPowerTranslator#projectileVulnerability. */
    private static com.google.gson.JsonObject snowballDamageJson() {
        com.google.gson.JsonObject o = json("neoorigins:projectile_vulnerability", "amount", 3.0);
        com.google.gson.JsonArray projectiles = new com.google.gson.JsonArray();
        projectiles.add("minecraft:snowball");
        o.add("projectiles", projectiles);
        return o;
    }

    /**
     * Generates an Origins-format {@code prevent_sleep} JSON with a height
     * block_condition. Vanilla Origins' fresh_air prevents sleep below Y 86.
     * Uses Origins type so it falls through to Route B's parsePreventSleep.
     */
    private static com.google.gson.JsonObject freshAirJson() {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("type", "origins:prevent_sleep");
        o.addProperty("set_spawn_point", true);
        com.google.gson.JsonObject blockCond = new com.google.gson.JsonObject();
        blockCond.addProperty("type", "origins:height");
        blockCond.addProperty("comparison", "<");
        blockCond.addProperty("compare_to", 86);
        o.add("block_condition", blockCond);
        return o;
    }

    /**
     * origins:nether_spawn — respawn in the Nether. modify_player_spawn requires
     * a nested location object; a flat json() overload cannot express it.
     */
    private static com.google.gson.JsonObject netherSpawnJson() {
        com.google.gson.JsonObject o = json("neoorigins:modify_player_spawn");
        com.google.gson.JsonObject loc = new com.google.gson.JsonObject();
        loc.addProperty("dimension", "minecraft:the_nether");
        o.add("location", loc);
        return o;
    }

    /**
     * origins:water_vision — clear sight underwater. Upstream this is not a
     * power type but a power instance: Origins' own water_vision.json is an
     * {@code origins:toggle_night_vision} gated on being submerged in water.
     *
     * <p>It was previously mapped onto {@code neoorigins:lava_vision}, which
     * keys off the camera's fluid and so never fired in water at all.
     */
    private static com.google.gson.JsonObject waterVisionJson() {
        com.google.gson.JsonObject o = nightVisionJson();
        com.google.gson.JsonObject cond = new com.google.gson.JsonObject();
        cond.addProperty("type", "neoorigins:submerged_in");
        cond.addProperty("fluid", "minecraft:water");
        o.add("condition", cond);
        return o;
    }

    /**
     * Always-on night vision in canonical {@code persistent_effect} form —
     * {@code neoorigins:night_vision} survives only as a legacy alias, so emit
     * what its remap would have produced instead of depending on the alias
     * table's retirement schedule. toggleable:false is load-bearing: the
     * dedicated night-vision keybind toggles it, off the ability-slot system.
     */
    private static com.google.gson.JsonObject nightVisionJson() {
        com.google.gson.JsonObject o = json("neoorigins:persistent_effect");
        o.addProperty("toggleable", false);
        com.google.gson.JsonObject eff = new com.google.gson.JsonObject();
        eff.addProperty("effect", "minecraft:night_vision");
        eff.addProperty("amplifier", 0);
        eff.addProperty("ambient", true);
        eff.addProperty("show_particles", false);
        eff.addProperty("show_icon", false);
        com.google.gson.JsonArray effects = new com.google.gson.JsonArray();
        effects.add(eff);
        o.add("effects", effects);
        return o;
    }

    /**
     * Meat-tag diet gate in canonical {@code action_on_event} form —
     * {@code neoorigins:food_restriction} survives only as a legacy alias, so
     * emit what its remap would have produced: cancel {@code food_eaten} when
     * the food is (vegetarian) / is not (carnivore) in the meat tag. The tag
     * nests {@code #neoorigins:fish_foods}, so carnivores may eat fish and vegetarians may not,
     * and the {@code ocean_origins.extra_fish_foods} config list counts the same way, so a
     * modded fish whitelisted there feeds a carnivore without a datapack edit.
     */
    // hub: neoorigins/diet-tags.md
    private static com.google.gson.JsonObject meatFoodsRestrictionJson(boolean whitelist) {
        com.google.gson.JsonObject inTag = new com.google.gson.JsonObject();
        inTag.addProperty("type", "neoorigins:food_item_in_tag");
        inTag.addProperty("tag", "#neoorigins:meat_foods");
        com.google.gson.JsonObject inConfigList = new com.google.gson.JsonObject();
        inConfigList.addProperty("type", "neoorigins:food_item_in_config_list");
        inConfigList.addProperty("key", "ocean_origins.extra_fish_foods");
        com.google.gson.JsonArray either = new com.google.gson.JsonArray();
        either.add(inTag);
        either.add(inConfigList);
        com.google.gson.JsonObject isMeat = new com.google.gson.JsonObject();
        isMeat.addProperty("type", "neoorigins:any_of");
        isMeat.add("conditions", either);
        com.google.gson.JsonObject match = isMeat;
        if (whitelist) {
            match = new com.google.gson.JsonObject();
            match.addProperty("type", "neoorigins:not");
            match.add("condition", isMeat);
        }
        com.google.gson.JsonObject cancel = new com.google.gson.JsonObject();
        cancel.addProperty("type", "neoorigins:cancel_event");
        com.google.gson.JsonObject gate = new com.google.gson.JsonObject();
        gate.addProperty("type", "neoorigins:if_else");
        gate.add("condition", match);
        gate.add("if_action", cancel);
        com.google.gson.JsonObject o = json("neoorigins:action_on_event");
        o.addProperty("event", "food_eaten");
        o.add("entity_action", gate);
        return o;
    }

    /**
     * origins:natural_armor — an always-on Resistance I (amplifier 0) via
     * persistent_effect, mirroring NeoOrigins' own *_natural_armor builtins
     * (e.g. golem_natural_armor). Referenced by ID by rock/earthen addon packs.
     */
    private static com.google.gson.JsonObject naturalArmorJson() {
        com.google.gson.JsonObject o = json("neoorigins:persistent_effect");
        o.addProperty("toggleable", false);
        com.google.gson.JsonObject eff = new com.google.gson.JsonObject();
        eff.addProperty("effect", "minecraft:resistance");
        eff.addProperty("amplifier", 0);
        eff.addProperty("ambient", true);
        eff.addProperty("show_particles", false);
        eff.addProperty("show_icon", false);
        com.google.gson.JsonArray effects = new com.google.gson.JsonArray();
        effects.add(eff);
        o.add("effects", effects);
        return o;
    }

    /**
     * origins:more_exhaustion — the player tires faster. Hooks the
     * {@code mod_exhaustion} value event and multiplies incoming exhaustion,
     * matching real Origins' apoli:modify_exhaustion drawback.
     */
    private static com.google.gson.JsonObject moreExhaustionJson() {
        com.google.gson.JsonObject o = json("neoorigins:action_on_event");
        o.addProperty("event", "mod_exhaustion");
        com.google.gson.JsonObject mod = new com.google.gson.JsonObject();
        mod.addProperty("operation", "multiply_total");
        mod.addProperty("value", 2.0);
        o.add("modifier", mod);
        return o;
    }

    /** origins:strong_ankles (Feline) — halved fall damage, via the native
     *  mod_fall_damage seam. multiply_base_additive -0.5 => base*(1-0.5). */
    private static com.google.gson.JsonObject strongAnklesJson() {
        com.google.gson.JsonObject o = json("neoorigins:action_on_event");
        o.addProperty("event", "mod_fall_damage");
        com.google.gson.JsonObject mod = new com.google.gson.JsonObject();
        mod.addProperty("operation", "multiply_base_additive");
        mod.addProperty("value", -0.5);
        o.add("modifier", mod);
        return o;
    }
}
