package com.cyberday1.neoorigins.power.registry;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.EffectImmunityPower;
import com.cyberday1.neoorigins.compat.registry.FieldSpec;
import com.cyberday1.neoorigins.power.builtin.*;
import com.cyberday1.neoorigins.power.schemaform.FormFieldSpec.Kind;
import net.minecraft.resources.ResourceLocation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Static, class-load-time field-spec table for built-in power types — the power
 * analogue of {@link com.cyberday1.neoorigins.compat.action.BuiltinActions}, and
 * the second half of the registry refactor (powers, after the action/condition
 * verbs).
 *
 * <p><b>What this is NOT.</b> Powers already deserialize through their own
 * {@code Codec<Config>} via {@code PowerDataManager}; this table does
 * <em>not</em> touch that parse path, any power {@code Codec}, or any
 * {@code Config} record. It is <b>metadata only</b>: the per-power
 * {@link FieldSpec} list that drives the JSON schema, the doc reference tables,
 * and both editors' forms — data that historically lived in four hand-maintained
 * side-tables ({@code power.schema.json}, {@code field_docs.json},
 * {@code EnumHints}, {@code PowerOverridesConfig} ranges) that silently drift.
 * Consolidating it here, beside a drift audit, is the permanent fix.
 *
 * <p><b>Why static, not the live registry?</b> Same reason as
 * {@code BuiltinActions}: {@link PowerTypes#get} reads the
 * {@code neoorigins:power_type} registry, which only populates after
 * {@code NewRegistryEvent} fires — i.e. never in the headless harnesses
 * ({@code compatTest}, {@code goldenMaster}, {@code schemaFormCheck}). This
 * table is available the moment the class loads, with or without a running
 * NeoForge, so it can back {@link com.cyberday1.neoorigins.power.schemaform.FormModel}
 * and the {@code auditPowerFieldSpecs} drift guard headlessly. Each descriptor
 * also carries its power's {@code Class<?>} so the audit can resolve the
 * {@code Config} record via {@link com.cyberday1.neoorigins.power.schemaform.PowerConfigClassResolver}
 * without the live registry.
 *
 * <p>Migration is power-by-power (mirrors the verb migration): each entry added
 * here lets {@code FormModel.forPower} prefer the declared spec over the
 * schema-branch / codec-reflection fallback, gated on the golden master and
 * {@code SchemaFormCheck} staying green.
 */
public final class BuiltinPowers {

    private BuiltinPowers() {}

    /**
     * One built-in power's declarative metadata.
     *
     * @param id         canonical {@code neoorigins:<type>} id (registry key).
     * @param powerClass the concrete {@code PowerType<C>} class — carried so the
     *                   drift audit can resolve the {@code Config} record headlessly
     *                   (the live registry is empty in the harnesses).
     * @param fields     declared config fields, in author-facing order. Empty for
     *                   marker-only powers (no config to author).
     */
    public record PowerSpec(ResourceLocation id, Class<?> powerClass, List<FieldSpec> fields) {
        public PowerSpec {
            fields = List.copyOf(fields);
        }
    }

    /** Insertion-ordered so registration/audit output is deterministic. */
    private static final Map<ResourceLocation, PowerSpec> DESCRIPTORS = new LinkedHashMap<>();
    /** Canonical {@code "neoorigins:<type>"} string → descriptor, for fast lookup. */
    private static final Map<String, PowerSpec> BY_KEY = new java.util.HashMap<>();

    /**
     * Schema {@code pattern} for resource-location-shaped STRING fields
     * ({@code namespace:path}). Restores the regex hint the hand-written schema
     * validated these fields against; surfaced by the web editor as a format hint.
     */
    private static final String RESOURCE_LOCATION_PATTERN = "^[a-z0-9_.-]+:[a-z0-9_./\\-]+$";

    /**
     * Schema {@code pattern} for a {@code hud_render} hex colour: 6 or 8 hex digits,
     * optional {@code #}. Mirrors {@code util.HexColor}, so both editors reject what
     * the loader would replace with the fallback colour.
     */
    private static final String HEX_COLOR_PATTERN = "^#?([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$";

    /**
     * Schema {@code pattern} for item and fluid selectors.
     * Widens {@link #RESOURCE_LOCATION_PATTERN} two ways the parser genuinely
     * accepts: a leading {@code #} for a tag, and an omitted namespace
     * (which the power fills in as {@code minecraft}).
     */
    private static final String ID_OR_TAG_PATTERN =
        "^#?([a-z0-9_.-]+:)?[a-z0-9_./\\-]+$";

    /**
     * Shared cooldown-HUD specs appended to every cooldown-gated active
     * (keybind) power type — the types whose cooldowns feed
     * {@code CooldownHudOverlay}. Declared once so the doc strings cannot
     * drift between the 19 actives.
     */
    private static final FieldSpec COOLDOWN_ICON_SPEC =
        new FieldSpec("cooldown_icon", Kind.STRING, false)
            .def("").doc("Optional HUD cooldown icon: an item id (e.g. 'minecraft:ender_pearl') rendered as the item, or a datapack texture path ending in '.png' (resolved under assets/<namespace>/textures/) drawn 16x16. When set, the HUD swaps this power's cooldown bar for the icon with a clock-style radial sweep; empty (default) keeps the plain bar.");
    private static final FieldSpec COOLDOWN_COUNTDOWN_SPEC =
        new FieldSpec("cooldown_countdown", Kind.BOOLEAN, false)
            .def(true).doc("If true, the remaining cooldown in whole seconds is drawn translucently on the cooldown_icon (default true). Only applies when cooldown_icon is set; players can suppress all countdown numbers via the show_cooldown_countdown client config and tune the text opacity via the cooldown_countdown_opacity client config.");
    private static final FieldSpec ALWAYS_SHOW_ICON_SPEC =
        new FieldSpec("always_show_icon", Kind.BOOLEAN, false)
            .def(false).doc("If true, this power's cooldown_icon stays on the ability HUD cluster even while the power is idle / off cooldown (default false: idle icons disappear). Only applies when cooldown_icon is set; players can force this for every power via the always_show_ability_icons client config.");
    /**
     * Toggle-power variant of {@link #COOLDOWN_ICON_SPEC}: same field name and
     * shape, but the icon signals on/off state (full-bright vs dimmed) instead
     * of a cooldown sweep.
     */
    private static final FieldSpec TOGGLE_ICON_SPEC =
        new FieldSpec("cooldown_icon", Kind.STRING, false)
            .def("").doc("Optional HUD icon: an item id (e.g. 'minecraft:elytra') rendered as the item, or a datapack texture path ending in '.png' (resolved under assets/<namespace>/textures/) drawn 16x16. When set, this toggleable power joins the ability HUD cluster: full-bright while toggled on, dimmed while off. Empty (default) keeps it off the HUD.");

    /**
     * Optional hotkey binding for active (keybind) powers. Read at load time by
     * {@code OriginsCompatPowerLoader.registerNativeActiveHotkeys}, which passes
     * the raw top-level {@code "key"} through {@code classifyKey}: a number N
     * becomes named-hotkey pool slot {@code key.neoorigins.hotkey.N}, a string is
     * taken as a translation key verbatim (skill slot, vanilla input key, or
     * pack-declared hotkey), and an object supplies {@code key} plus
     * {@code continuous}. The power Config codec never declares the field — hence
     * {@code readBy}, and hence {@code MIXED} over all three accepted shapes
     * rather than the integer-only subset the schema used to claim.
     */
    private static final FieldSpec KEY_SPEC =
        new FieldSpec("key", Kind.MIXED, false)
            .mixedTypes("integer", "string", "object")
            .readBy("com.cyberday1.neoorigins.compat.OriginsCompatPowerLoader#registerNativeActiveHotkeys")
            .doc("Optional hotkey this active power binds to. A plain number N pins it to named-hotkey pool slot 'Hotkey N' (1-64); several powers sharing the same N all fire from that one key. A string is a keybind translation key used as-is (e.g. 'key.jump', 'key.origins.primary_active'). An object takes {\"key\": <number or string>, \"continuous\": true} to fire every tick the key is held. Leave unset for no hotkey. (Client pool_size / slot_defaults live in the [hotkeys] client config.)");

    /**
     * The top-level {@code "enabled"} kill-switch, honoured by every power whose
     * config routes through {@link com.cyberday1.neoorigins.power.util.EnabledGate}
     * ({@code condition_passive}, {@code creative_flight}, {@code persistent_effect},
     * {@code water_breathing}). Absent means enabled; {@code false} collapses the
     * power to a no-op without removing it from the origin.
     *
     * <p>It is a genuinely authored field, not runtime toggle state: the
     * power_overrides system ({@code PowerOverridesConfig}, which exposes
     * {@code fb("enabled", true)} for dozens of powers) injects it into the power
     * JSON before the codec runs, and a datapack may write it by hand. Declaring
     * it here is what makes the per-power kill switch visible in the schema, the
     * three editors' forms and the doc reference tables.
     *
     * <p>{@code persistent_effect} needs the {@link #ENABLED_SPEC_JSON_READ}
     * variant instead: its hand-rolled codec reads the flag straight off the raw
     * {@code JsonObject} and never lifts it into a {@code Config} component, so
     * the component-existence audit needs the {@code readBy} declaration.
     */
    private static final FieldSpec ENABLED_SPEC =
        new FieldSpec("enabled", Kind.BOOLEAN, false)
            .def(true).doc("Kill switch for this power: when false the power stays attached to the origin but does nothing (no effects, no flight, no periodic action). Absent or true = active. Primarily written by the power_overrides config so a server admin can disable one power of an origin without editing the origin, but a datapack may set it directly.");

    /** {@link #ENABLED_SPEC} for codecs that read the flag off the raw JSON. */
    private static final FieldSpec ENABLED_SPEC_JSON_READ =
        ENABLED_SPEC.readBy("com.cyberday1.neoorigins.power.util.EnabledGate#isEnabled");

    /**
     * Cosmetic wing fields, shared by every power that puts the player into
     * fall-flight with an empty chest slot: {@code elytra_flight},
     * {@code natural_glide} and {@code flight}. All three encode the same two
     * capability tags, so an author draws wings by setting a field rather than by
     * switching power type.
     *
     * <p>The default differs on purpose. {@code elytra_flight} exists to mirror
     * Apoli's power, where wings are the norm, so it defaults on. The other two
     * shipped for years without wings, and turning them on by default would put
     * wings on every existing pack that used them, including packs whose origins
     * already carry their own wing model. So they default off and opt in.
     *
     * <p>{@code render_elytra} is a TRI-state spelled as a widened boolean, hence
     * {@code MIXED} over {@code boolean | string} — the two historical spellings keep
     * their exact meaning ({@code false} = {@code "never"}, {@code true} =
     * {@code "flying"}) and {@code "always"} is the new third value, so no existing
     * pack changes. SCHEMA = PARSER: those are precisely the arms
     * {@code ElytraFlightPower.WingRender.CODEC} accepts.
     *
     * <p>{@code options} ride the MIXED spec: {@code SchemaNodeBuilder} constrains the
     * STRING arm to them, which is what earns the field a dropdown in both editors
     * instead of a raw-JSON box. ORDER MATTERS — the first two options are the
     * {@code false} and {@code true} spellings, so a legacy boolean already on disk
     * loads onto the right entry (see {@code FormFieldSpec.isBooleanStringChoice}).
     */
    private static final FieldSpec RENDER_ELYTRA_ON_SPEC =
        new FieldSpec("render_elytra", Kind.MIXED, false)
            .mixedTypes("boolean", "string")
            .options("never", "flying", "always")
            .def(true).doc("When the cosmetic wings are drawn: \"never\" is no wings, \"flying\" is wings only while fall-flying, \"always\" is wings whenever the power is active, folded against the back when not gliding. Defaults to \"flying\". The legacy booleans still parse — false is \"never\", true is \"flying\". Flight works whichever you pick: this is purely cosmetic.");

    /** {@link #RENDER_ELYTRA_ON_SPEC} for the power types that default it off. */
    private static final FieldSpec RENDER_ELYTRA_OFF_SPEC =
        new FieldSpec("render_elytra", Kind.MIXED, false)
            .mixedTypes("boolean", "string")
            .options("never", "flying", "always")
            .def(false).doc("When the cosmetic wings are drawn: \"never\" is no wings, \"flying\" is wings only while fall-flying, \"always\" is wings whenever the power is active, folded against the back when not gliding. The legacy booleans still parse — false is \"never\", true is \"flying\". Defaults to \"never\", because this power type glides with no visible wings unless you ask for them; neoorigins:elytra_flight is the equivalent that defaults them on.");

    /** Custom texture for the drawn wings. Shared by all three flight power types. */
    private static final FieldSpec ELYTRA_TEXTURE_SPEC =
        new FieldSpec("texture_location", Kind.STRING, false)
            .pattern(RESOURCE_LOCATION_PATTERN)
            .doc("Optional custom texture id for the rendered elytra, e.g. mymod:textures/entity/my_wings.png. Only applies when render_elytra draws wings at all; the model is always the vanilla elytra (texture swap only). Omit to use the vanilla elytra texture.");

    /**
     * Looser hint for scalar-string lists whose entries are NOT strictly
     * {@code namespace:path}: bare keywords ({@code sprint}, {@code arrow},
     * {@code all}), vanilla camelCase msgIds ({@code inFire}, {@code fall}), an
     * optional {@code #} tag prefix, or a resource location. Matched
     * case-insensitively by the powers themselves, so a strict resource-location
     * pattern would wrongly flag valid entries. Still rejects whitespace/braces.
     */
    private static final String TOKEN_OR_ID_PATTERN = "^#?[A-Za-z0-9_.:/-]+$";

    /**
     * The shared toggle-upkeep fields. Toggle types do not carry them on their
     * Config records: {@code PowerDataManager.registerUpkeep} reads them off the
     * raw power JSON into {@code PowerUpkeep}'s table, hence {@code readBy}.
     * {@code effect_over_time} declares its own cost fields instead.
     */
    private static final String UPKEEP_READER = "com.cyberday1.neoorigins.power.util.PowerUpkeep#parse";
    private static final List<FieldSpec> TOGGLE_UPKEEP_SPECS = List.of(
        new FieldSpec("hunger_cost", Kind.INTEGER, false)
            .def(0).range(0.0, null).readBy(UPKEEP_READER)
            .doc("Upkeep: food points charged every upkeep_interval while the power is on (saturation first, as sprinting drains it). A toggle that can't pay switches itself off; a power with no toggle stops until it can pay again. Default 0 = free."),
        new FieldSpec("resource_cost", Kind.STRING, false)
            .def("").readBy(UPKEEP_READER)
            .doc("Upkeep: id of a neoorigins:resource power drained every upkeep_interval while the power is on; empty = no resource upkeep. Charged as hunger instead when resource bars are globally disabled."),
        new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
            .def(0).range(0.0, null).readBy(UPKEEP_READER)
            .doc("Upkeep: amount of the resource_cost resource drained each charge; default 0. Nothing is deducted unless the whole cost (this plus hunger_cost) can be paid."),
        new FieldSpec("upkeep_interval", Kind.INTEGER, false)
            .def(20).range(1.0, null).readBy(UPKEEP_READER)
            .doc("Ticks between upkeep charges (min 1; default 20 = 1s). Only matters when hunger_cost or resource_cost is set."),
        new FieldSpec("upkeep_condition", Kind.REF, false).ref("condition.schema.json").readBy(UPKEEP_READER)
            .doc("Optional EntityCondition: upkeep is charged only on charge ticks where it passes (default always-true). E.g. neoorigins:creative_flying charges a creative_flight only while the player is actually flying."));

    /** Shared by every toggle type, effect_over_time included; read into PowerUpkeep's table. */
    private static final FieldSpec TOGGLE_MESSAGES_SPEC =
        new FieldSpec("toggle_messages", Kind.BOOLEAN, false)
            .def(true).readBy("com.cyberday1.neoorigins.power.util.PowerUpkeep#parseToggleMessages")
            .doc("Whether switching the toggle on or off prints the green \"on\" / red \"off\" chat message (default true). false keeps the toggle silent, including when an upkeep it can't pay switches it off. A neoorigins:toggle has no key and prints only that upkeep off message.");

    private static void define(String path, Class<?> powerClass, List<FieldSpec> fields) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(NeoOrigins.MOD_ID, path);
        // Every toggle type except effect_over_time reads the shared upkeep fields
        // (OffFlagToggle#readsSharedUpkeep), so they are appended here rather than
        // repeated per type, and a new toggle type picks them up by construction.
        if (com.cyberday1.neoorigins.power.builtin.base.OffFlagToggle.class.isAssignableFrom(powerClass)
                || powerClass == TogglePower.class) {
            List<FieldSpec> shared = new java.util.ArrayList<>(fields);
            if (powerClass != EffectOverTimePower.class) shared.addAll(TOGGLE_UPKEEP_SPECS);
            shared.add(TOGGLE_MESSAGES_SPEC);
            fields = shared;
        }
        PowerSpec spec = new PowerSpec(id, powerClass, fields);
        DESCRIPTORS.put(id, spec);
        BY_KEY.put(id.toString(), spec);
    }

    /**
     * The {@code options} list for an enum field whose Codec decodes
     * case-insensitively — {@code Enum.valueOf(s.toUpperCase(Locale.ROOT))} with a
     * fallback on {@link IllegalArgumentException}. Emits the canonical lowercase
     * tokens first, then their SCREAMING_CASE twins.
     *
     * <p>Declaring only the lowercase half made the schema narrower than the parser
     * and flagged real, working content as invalid: NeoOrigins itself ships
     * {@code "action": "FALL_DAMAGE"} in ten {@code prevent_action} powers, and the
     * schema branch listed UPPERCASE tokens for years before it was canonicalised to
     * lowercase, so packs written against the old docs use uppercase too.
     *
     * <p>An {@code enum} rather than a case-insensitive {@code pattern} because all
     * three editors turn an {@code enum} into a dropdown and a {@code pattern} into a
     * free-text box: a closed thirteen-value vocabulary is worth far more as a picker
     * with author-time typo detection than as a regex. Lowercase comes first so the
     * dropdown leads with the canonical form, which is also what the Codec writes
     * back out ({@code a.name().toLowerCase(Locale.ROOT)}). This is still narrower
     * than the parser for mixed case ({@code Fall_Damage}), which no content uses.
     */
    private static String[] caseTolerantOptions(String... lowercase) {
        String[] out = new String[lowercase.length * 2];
        for (int i = 0; i < lowercase.length; i++) {
            out[i] = lowercase[i];
            out[lowercase.length + i] = lowercase[i].toUpperCase(java.util.Locale.ROOT);
        }
        return out;
    }

    /**
     * The 11 nested fields of {@link com.cyberday1.neoorigins.api.condition.LocationCondition},
     * shared by {@code attribute_modifier.location_condition} (Optional) and
     * {@code modify_player_spawn.location} (required). Names mirror the codec's JSON keys 1:1
     * (camel→snake of the record components), so the drift audit's "real OBJECT with children"
     * recursion resolves each child against {@code LocationCondition}'s own component map.
     * Returns a fresh array per call so the two parents don't alias the same builder chain.
     * The single non-scalar field {@code biomes} is a {@code List<ResourceLocation>}; until the
     * scalar-list widget lands it renders as a raw-JSON array child within the sub-form.
     */
    private static FieldSpec[] locationConditionChildren() {
        return new FieldSpec[] {
            new FieldSpec("dimension", Kind.STRING, false)
                .pattern(RESOURCE_LOCATION_PATTERN)
                .doc("Dimension the player must be in, e.g. minecraft:the_nether (combines with AND)."),
            new FieldSpec("biome", Kind.STRING, false)
                .pattern(RESOURCE_LOCATION_PATTERN)
                .doc("Exact biome id to match, e.g. minecraft:desert (biome fields OR-combine)."),
            new FieldSpec("biome_tag", Kind.STRING, false)
                .pattern(RESOURCE_LOCATION_PATTERN)
                .doc("Biome tag the current biome must be in, e.g. minecraft:is_forest (OR-combines with biome/biomes)."),
            new FieldSpec("biomes", Kind.ARRAY, false)
                .itemPattern(RESOURCE_LOCATION_PATTERN)
                .doc("List of biome ids; matching any one satisfies the biome requirement (OR-combines with biome/biome_tag)."),
            new FieldSpec("structure", Kind.STRING, false)
                .pattern(RESOURCE_LOCATION_PATTERN)
                .doc("Exact structure id the position must be inside, e.g. minecraft:village_plains (combines with AND)."),
            new FieldSpec("structure_tag", Kind.STRING, false)
                .pattern(RESOURCE_LOCATION_PATTERN)
                .doc("Structure tag the position must be inside, e.g. minecraft:village (combines with AND)."),
            new FieldSpec("allow_water_surface", Kind.BOOLEAN, false)
                .def(false).doc("When resolving a spawn, allow standing on the water surface (default false)."),
            new FieldSpec("allow_ocean_floor", Kind.BOOLEAN, false)
                .def(false).doc("When resolving a spawn, allow the ocean floor under water (default false)."),
            new FieldSpec("min_y", Kind.INTEGER, false)
                .doc("Minimum Y for the spawn/location search band (optional)."),
            new FieldSpec("max_y", Kind.INTEGER, false)
                .doc("Maximum Y for the spawn/location search band (optional)."),
            new FieldSpec("can_see_sky", Kind.BOOLEAN, false)
                .doc("Require open sky (true) or allow caves/underground (false). Default: true on overworld-like dimensions, false in ceiling dimensions like the Nether.")
        };
    }

    static {
        // ── Group M — marker-only powers ────────────────────────────────────
        // No config fields: the empty form is correct (nothing to author). These
        // are the lowest-risk entries — registering them only makes the drift
        // audit count them; FormModel still resolves an empty field list either
        // way (declared-empty here, or codec-reflection-empty before), so this is
        // behavior-neutral. The marker set is exactly SchemaFormCheck
        // .auditPowerFormCoverage's "marker-only" list; each Config is
        // `record Config(String type)` (type is internal plumbing, not a field).
        define("cobweb_affinity", CobwebAffinityPower.class, List.of(
            new FieldSpec("climb", Kind.BOOLEAN, false)
                .def(false).doc("If true, any cobweb the player is inside works as a ladder: jump to climb, sneak to hold (default false).")));
        define("conduit_power_on_land",    ConduitPowerOnLandPower.class,     List.of());
        define("like_air",                 LikeAirPower.class,                List.of());
        define("simple",                   SimplePower.class,                 List.of());
        // Marker power: grants FTB Ultimine vein-mining to active holders via the
        // ftbultimine soft-compat bridge. The restriction API exposes no setter for
        // block-count / require-tool / shape, so this power carries no config — those
        // follow FTB Ultimine's own server config. See docs/POWER_TYPES.md.
        define("ultimine",                 UltiminePower.class,               List.of());
        define("ender_gaze_immunity",      EnderGazeImmunityPower.class,      List.of());
        define("xeno_passive",             XenoPassivePower.class,            List.of());
        define("flight",                   FlightPower.class,                 List.of(
            TOGGLE_ICON_SPEC, ALWAYS_SHOW_ICON_SPEC,
            RENDER_ELYTRA_OFF_SPEC, ELYTRA_TEXTURE_SPEC));
        define("creative_flight",          CreativeFlightPower.class,         List.of(
            new FieldSpec("condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Optional EntityCondition gating the flight, re-tested every tick: while it fails the ability is stripped, so a player already airborne falls. Omit for unconditional flight."),
            new FieldSpec("toggleable", Kind.BOOLEAN, false)
                .def(true).doc("When true the power binds a keybind that switches the flight on/off. When false it takes no keybind slot and cannot be switched off: the player can fly whenever they hold the power, e.g. for a short burst granted by another power. Upkeep still applies; a charge it can't pay grounds the player until a later one is paid (default true)."),
            ENABLED_SPEC, TOGGLE_ICON_SPEC, ALWAYS_SHOW_ICON_SPEC));
        define("ignore_water",             IgnoreWaterPower.class,            List.of());
        // ignore_fluid: generalised successor to ignore_water. Both keys take a
        // single id or an array (authors reach for either), so `fluid` is MIXED
        // rather than STRING and both share the tag-tolerant pattern — the entries
        // accept `#namespace:path` fluid tags as well as plain fluid ids.
        define("ignore_fluid",             IgnoreFluidPower.class,            List.of(
            new FieldSpec("fluid", Kind.MIXED, false)
                .mixedTypes("string", "array")
                .doc("Fluid to ignore: a fluid id (\"minecraft:lava\"), a fluid tag (\"#c:milk\"), or an array of either. Omitting both fluid and fluids means water + lava."),
            new FieldSpec("fluids", Kind.ARRAY, false)
                .itemPattern(ID_OR_TAG_PATTERN)
                .doc("Array form of `fluid`, for authors who prefer the plural key. Both keys are read and their entries merged."),
            new FieldSpec("mode", Kind.ENUM, false)
                .options("full", "physics").def("full")
                .doc("full: the fluid stops existing for the player (no drowning, fog, overlay or in_water). physics: the fluid stays detected, so you still see it, drown in it and match in_water, but it no longer moves you: no current, buoyancy, drag or swimming, so you sink and walk the bottom at land speed.")));
        define("natural_glide",            NaturalGlidePower.class,           List.of(
            RENDER_ELYTRA_OFF_SPEC, ELYTRA_TEXTURE_SPEC));
        // elytra_flight: native mirror of apoli:elytra_flight. Reuses natural_glide
        // for the flight itself (capabilities() emits "natural_glide"); the two
        // fields here are cosmetic: whether to draw a vanilla elytra on the back
        // during flight, and an optional custom texture for it (model stays vanilla).
        // Both fields are shared with natural_glide and flight, which encode the same
        // capability tags; only the render_elytra default differs.
        define("elytra_flight",            ElytraFlightPower.class,            List.of(
            RENDER_ELYTRA_ON_SPEC, ELYTRA_TEXTURE_SPEC));
        define("no_natural_regen",         NoNaturalRegenPower.class,         List.of());
        define("no_projectile_divergence", NoProjectileDivergencePower.class, List.of());
        define("underwater_mining_speed",  UnderwaterMiningSpeedPower.class,  List.of());
        define("wall_climbing",            WallClimbingPower.class,           List.of(
            new FieldSpec("allow_holding", Kind.BOOLEAN, false)
                .def(true).doc("If true, sneaking while touching a wall holds the player in place; release sneak to drop (default true).")));
        // Not a marker despite sitting in this group: `record Config(String type,
        // boolean enabled)` carries the kill switch, and the empty field list used
        // to hide it from the schema AND silence the parity guard (which only warns
        // about un-specced components when the spec list is non-empty).
        define("water_breathing",          WaterBreathingPower.class,         List.of(
            ENABLED_SPEC));

        // ── Group R — record-reflectable single-knob powers ─────────────────
        // Plain-Config powers whose one user-facing field reflection already
        // sees by name+kind, but whose codec `optionalFieldOf` default and field
        // doc previously lived in the side-tables (field_docs.json). Declaring
        // the FieldSpec here carries name + optionality + default + doc in one
        // place; required=false mirrors the codec's optionalFieldOf, and the
        // collapsed field_docs.json entry is now sourced from the spec (see
        // SchemaFormCheck.auditFieldDocs / FormModel.enrich). Behavior-neutral:
        // the power still deserializes through its own Codec<Config>, untouched.
        define("break_speed_modifier", BreakSpeedModifierPower.class, List.of(
            new FieldSpec("multiplier", Kind.NUMBER, false)
                .def(2.0).doc("Mining-speed multiplier; stacks multiplicatively with other instances; default 2.0."),
            new FieldSpec("block_tag", Kind.STRING, false)
                .doc("Restrict the multiplier to blocks in this block tag, or matching this block id; a leading # forces tag-only. Omit to speed up every block."),
            new FieldSpec("effective_tool_only", Kind.BOOLEAN, false)
                .def(false).doc("Only apply while the main-hand item is a correct tool for the block (a pickaxe on stone). Default false.")));
        define("crop_harvest_bonus", CropHarvestBonusPower.class, List.of(
            new FieldSpec("extra_drops", Kind.INTEGER, false)
                .def(1).doc("Extra copies of the block's own loot when breaking crops/logs (default 1).")));
        define("dodge_chance", DodgeChancePower.class, List.of(
            new FieldSpec("chance", Kind.NUMBER, false)
                .def(0.15).doc("Probability 0.0-1.0 to fully cancel an incoming damage event (default 0.15).")));
        define("entity_group", EntityGroupPower.class, List.of(
            new FieldSpec("group", Kind.STRING, false)
                .def("undefined").doc("Entity-group id. Built-in: undead, arthropod, water, illager, piglin, skeleton. A bare name resolves to neoorigins:<name>; a datapack may define more via data/<ns>/neoorigins/entity_groups/<name>.json. Changes effect/enchant interactions and which mobs ignore, hunt, or flee you. undefined = no classification.")));
        define("hide_hud_bar", HideHudBarPower.class, List.of(
            new FieldSpec("bar", Kind.ENUM, false)
                .options("hunger", "food", "air", "oxygen", "breath")
                .def("hunger").doc("Which HUD bar to hide: hunger/food or air/oxygen/breath (default hunger).")));
        define("item_magnetism", ItemMagnetismPower.class, List.of(
            new FieldSpec("radius", Kind.NUMBER, false)
                .def(4.0).doc("Blocks around the player within which dropped items are pulled in (default 4.0)."),
            TOGGLE_ICON_SPEC, ALWAYS_SHOW_ICON_SPEC));
        define("lava_vision", LavaVisionPower.class, List.of(
            new FieldSpec("strength", Kind.NUMBER, false)
                .def(3.0).doc("Lava fog distance multiplier; higher sees farther in lava (default 3.0). Ignored for whichever plane sets start or end."),
            new FieldSpec("start", Kind.NUMBER, false)
                .doc("Absolute fog start in blocks; overrides strength for the near plane (Origins 's')."),
            new FieldSpec("end", Kind.NUMBER, false)
                .doc("Absolute fog end in blocks, i.e. how far you see through lava; overrides strength for the far plane (Origins 'v').")));
        define("more_smoker_xp", MoreSmokerXpPower.class, List.of(
            new FieldSpec("multiplier", Kind.NUMBER, false)
                .def(2.0).doc("Multiplier for smoker-cooking XP (default 2.0).")));
        define("sneaky", SneakyPower.class, List.of(
            new FieldSpec("detection_multiplier", Kind.NUMBER, false)
                .def(0.3).doc("Mob detection range multiplier; lower = sneakier (default 0.3).")));
        define("muffle_sound", MuffleSoundPower.class, List.of(
            new FieldSpec("strength", Kind.NUMBER, false)
                .def(1.0).doc("Fraction of emitted game-event vibrations suppressed (0.0-1.0); 1.0 = sculk sensors and wardens never hear you (default 1.0).")));
        define("tamed_potion_diffusal", TamedPotionDiffusalPower.class, List.of(
            new FieldSpec("radius", Kind.NUMBER, false)
                .def(16.0).doc("Block radius for sharing positive potion effects with tamed animals.")));
        define("tree_felling", TreeFellingPower.class, List.of(
            new FieldSpec("max_blocks", Kind.INTEGER, false)
                .def(64).doc("Maximum connected log blocks broken in one chop (default 64)."),
            new FieldSpec("require_axe", Kind.BOOLEAN, false)
                .def(true).doc("Fell only when the log is broken with an axe: an item that can do an axe's digging, or an empty hand with an axe bare_hand_tool (default true). false fells with any tool or none.")));
        define("twin_breeding", TwinBreedingPower.class, List.of(
            new FieldSpec("chance", Kind.NUMBER, false)
                .def(1.0).doc("Probability 0.0-1.0 of an extra baby when animals breed (default 1.0).")));

        // ── Group R (cont.) — multi-knob record-reflectable powers ──────────
        // Same contract as the single-knob block above, just with several
        // fields. Each FieldSpec mirrors the codec's `optionalFieldOf` default
        // (required=false) or its bare `fieldOf` (required=true); docs are the
        // collapsed field_docs.json entries. None of these had a structured
        // power.schema.json branch (their fields were reflection + field_docs
        // only), so registering them carries name+optionality+default+doc in one
        // place and the field_docs.json entry can be dropped. Behavior-neutral:
        // the power still deserializes through its own Codec<Config>, untouched.
        define("bare_hand_tool", BareHandToolPower.class, List.of(
            new FieldSpec("tool", Kind.STRING, false)
                .def("minecraft:stone_pickaxe").doc("Vanilla tool item id the empty hand emulates for tier/break speed; default stone_pickaxe.")));
        // Mirrors breath_in_fluid's priority ladder (see the note above that
        // power's define): two real components (drain_interval_ticks,
        // air_loss_per_second) plus the key-aliased drain_rate. There
        // is deliberately NO .def() on any of the three drain keys — omitting
        // all three resolves to BreathOutOfFluidPower.UNSET, which defers to the
        // `[ocean_origins] drain_rate_ticks` config rather than to a literal.
        // A literal default here would make the built-in *_dries_out JSONs stop
        // tracking that config and would regress issue #120.
        define("breath_out_of_fluid", BreathOutOfFluidPower.class, List.of(
            new FieldSpec("fluid", Kind.ENUM, false)
                .options("water", "lava")
                .def("water").doc("Fluid the player must stay in to breathe; drying on land drains air."),
            new FieldSpec("drain_interval_ticks", Kind.INTEGER, false)
                .range(1.0, null)
                .doc("Ticks between each 1-point air drain while out of the fluid; higher = slower drain (20 = 1s). Read second, after air_loss_per_second. When it and both aliases are omitted, the [ocean_origins] drain_rate_ticks config supplies the value."),
            new FieldSpec("air_loss_per_second", Kind.NUMBER, false)
                .range(0.0, null)
                .doc("Highest priority: air points lost per SECOND while out of the fluid (higher = faster drain). Air runs from 300 (full) to 0, so 20 empties a full bar in 15 seconds. Decimals work and the fraction carries over between ticks. When set above 0 it overrides drain_interval_ticks and drain_rate."),
            new FieldSpec("drain_rate", Kind.INTEGER, false).boundTo("drainIntervalTicks")
                .range(1.0, null)
                .doc("Legacy alias for drain_interval_ticks (ticks between drains, NOT units per second). Lowest priority: only read when neither air_loss_per_second nor drain_interval_ticks is set. Prefer drain_interval_ticks in new packs.")));
        define("burn", BurnPower.class, List.of(
            new FieldSpec("interval", Kind.INTEGER, false)
                .def(20).doc("Ticks between each fire application; <=0 disables (default 20)."),
            new FieldSpec("burn_duration", Kind.INTEGER, false)
                .def(100).doc("Ticks of fire set on the player each application (20 = 1s; default 100).")));
        define("command_pack", CommandPackPower.class, List.of(
            new FieldSpec("range", Kind.NUMBER, false)
                .def(32.0).doc("Max block distance of the look-targeted entity your tamed mobs attack (default 32)."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(40).doc("Ticks before this ability can be triggered again (default 40)."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("craft_amount_bonus", CraftAmountBonusPower.class, List.of(
            new FieldSpec("output_item", Kind.STRING, false)
                .def("minecraft:oak_planks").doc("Item id or #tag whose crafting triggers the bonus (default oak_planks)."),
            new FieldSpec("bonus_count", Kind.INTEGER, false)
                .def(4).doc("Extra copies of the output added per craft (default 4; skipped if <=0).")));
        define("crop_growth_accelerator", CropGrowthAcceleratorPower.class, List.of(
            new FieldSpec("radius", Kind.INTEGER, false)
                .def(4).doc("Cubic block radius around the player scanned for crops (default 4)."),
            new FieldSpec("tick_interval", Kind.INTEGER, false)
                .def(40).doc("Ticks between growth passes; <=0 disables (default 40)."),
            new FieldSpec("growths_per_interval", Kind.INTEGER, false)
                .def(1).doc("Number of random nearby crops bone-mealed each interval (default 1).")));
        define("elytra_boost", ElytraBoostPower.class, List.of(
            new FieldSpec("strength", Kind.NUMBER, false)
                .def(1.5).doc("Multiplier on the forward impulse applied while elytra gliding (default 1.5)."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(40).doc("Ticks before the boost can be triggered again (default 40)."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Food points spent per boost, saturation first (2 = 1 shank); default 0. A player who can't pay does not boost and consumes no cooldown."),
            new FieldSpec("resource_cost", Kind.STRING, false)
                .def("").doc("Optional resource power id whose value is spent per boost; empty = no resource cost. Falls back to hunger when resource bars are globally disabled."),
            new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Amount of the resource_cost resource spent per boost; default 0. A player who cannot pay the whole cost does not boost and consumes no cooldown."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("exhaustion_filter", ExhaustionFilterPower.class, List.of(
            new FieldSpec("sources", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Exhaustion sources to cancel: sprint, mining, jump, swim (default [sprint]).")));
        define("projectile_vulnerability", ProjectileVulnerabilityPower.class, List.of(
            new FieldSpec("projectiles", Kind.ARRAY, true)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Projectile entity ids or #entity-type tags that hurt the holder more, e.g. minecraft:snowball."),
            new FieldSpec("amount", Kind.NUMBER, false)
                .def(3.0).doc("Extra damage taken per hit, added even when the projectile normally deals none (default 3.0).")));
        define("extra_inventory", ExtraInventoryPower.class, List.of(
            new FieldSpec("size", Kind.INTEGER, false)
                .def(9).doc("Slot count, rounded to a multiple of 9 (min 9, max 54; default 9)."),
            new FieldSpec("drop_on_death", Kind.BOOLEAN, false)
                .def(false).doc("If true the extra inventory drops on death instead of persisting (default false)."),
            new FieldSpec("recoverable", Kind.BOOLEAN, false)
                .def(true).doc("If true (default), a player who loses this power gets its contents in their inventory, or at their feet when that is full. If false the contents stay saved until they have the power again."),
            new FieldSpec("title", Kind.STRING, false)
                .def("").doc("Optional literal title shown on the container screen when the inventory is opened. Blank/absent (default) uses the translatable 'container.neoorigins.extra_inventory'. Plain text, not a JSON text component."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Food points charged every upkeep_interval while the inventory is open (saturation first). The key does nothing while the player can't pay one charge, and the menu closes at the first charge they can't pay. Default 0 = free."),
            new FieldSpec("resource_cost", Kind.STRING, false)
                .def("").doc("Id of a neoorigins:resource power drained every upkeep_interval while the inventory is open; empty = no resource cost. Charged as hunger instead when resource bars are globally disabled."),
            new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Amount of the resource_cost resource drained each charge; default 0. Nothing is deducted unless the whole cost (this plus hunger_cost) can be paid."),
            new FieldSpec("upkeep_interval", Kind.INTEGER, false)
                .def(20).range(1.0, null).doc("Ticks between charges while the inventory is open (min 1; default 20 = 1s). Only matters when hunger_cost or resource_cost is set.")));
        define("fortune_when_effect", FortuneWhenEffectPower.class, List.of(
            new FieldSpec("effect", Kind.STRING, false)
                .def("minecraft:luck").doc("Mob effect that must be active on the player for the Fortune bonus."),
            new FieldSpec("level", Kind.INTEGER, false)
                .def(2).doc("Virtual Fortune level rolled via the vanilla ore-drops formula."),
            new FieldSpec("target", Kind.STRING, false)
                .def("#c:ores").doc("Block tag the bonus applies to (default #c:ores; ancient debris excluded).")));
        define("horde_regen", HordeRegenPower.class, List.of(
            new FieldSpec("heal_amount", Kind.NUMBER, false)
                .def(1.0).doc("Health restored to each eligible tamed mob per interval (default 1.0)."),
            new FieldSpec("interval_ticks", Kind.INTEGER, false)
                .def(120).doc("Ticks between each horde-healing pass (default 120 = 6s)."),
            new FieldSpec("combat_cooldown_ticks", Kind.INTEGER, false)
                .def(100).doc("Ticks a tamed mob must avoid damage before it can heal (default 100).")));
        define("invulnerability", InvulnerabilityPower.class, List.of(
            new FieldSpec("damage_types", Kind.ARRAY, false)
                .itemPattern(RESOURCE_LOCATION_PATTERN)
                .doc("Damage-type ids (e.g. minecraft:fall) whose damage is cancelled."),
            new FieldSpec("damage_tags", Kind.ARRAY, false)
                .itemPattern(RESOURCE_LOCATION_PATTERN)
                .doc("Damage-type tag ids (e.g. minecraft:is_fire) whose damage is cancelled."),
            new FieldSpec("msg_ids", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Vanilla damage msgId strings (e.g. inFire, fall) whose damage is cancelled.")));

        // ── Group R (cont.) — batch B ───────────────────────────────────────
        // More primitive/enum/list records. A bare `fieldOf` (no default) is a
        // hard-required field → required=true (e.g. light_level_effect.effect,
        // low_hp_threshold.effects); `Optional<>`-typed components stay
        // required=false with no default (modify_food_nutrition.food_item/tag,
        // no_slowdown.block_tag). enhanced_vision / keep_inventory / mount each
        // keep their power.schema.json branch, which the spec stays consistent
        // with (every schema field appears here); the field_docs.json entries
        // collapse onto the specs.
        define("enhanced_vision", EnhancedVisionPower.class, List.of(
            new FieldSpec("exposure", Kind.NUMBER, false)
                .def(0.7).range(0.0, 1.0).doc("Brightness 0-1 in darkness. Advisory: the client currently applies full brightness (1.0) whatever this is set to (default 0.7).")));
        define("keep_inventory", KeepInventoryPower.class, List.of(
            new FieldSpec("slots", Kind.ARRAY, false)
                .doc("Slot categories kept: hotbar, main, armor, offhand, or * for all (default *). "
                    + "Also accepts curio/accessory/trinket (all Curios+Accessories slots, when those "
                    + "mods are present) or a specific trinket slot id like ring or necklace."),
            new FieldSpec("items", Kind.ARRAY, false)
                .itemPattern(RESOURCE_LOCATION_PATTERN)
                .doc("Item ids to keep on death; empty (with empty tags) keeps everything."),
            new FieldSpec("tags", Kind.ARRAY, false)
                .itemPattern(RESOURCE_LOCATION_PATTERN)
                .doc("Item tag ids whose matching items are kept on death.")));
        define("less_item_use_slowdown", LessItemUseSlowdownPower.class, List.of(
            new FieldSpec("item_type", Kind.STRING, false)
                .def("any").doc("Item being used that gets reduced slowdown: any, bow, shield, or an id substring."),
            new FieldSpec("speed_multiplier", Kind.NUMBER, false)
                .def(0.5).doc("Movement-speed bonus while using the item, as a fraction of base (default 0.5).")));
        define("light_level_effect", LightLevelEffectPower.class, List.of(
            new FieldSpec("max_light_level", Kind.INTEGER, false)
                .def(4).doc("Highest light level at which the effect still applies (default 4)."),
            new FieldSpec("effect", Kind.STRING, true)
                .doc("Mob effect id applied at/below the light threshold (required)."),
            new FieldSpec("amplifier", Kind.INTEGER, false)
                .def(0).doc("Effect amplifier level, 0 = level I (default 0)."),
            new FieldSpec("ambient", Kind.BOOLEAN, false)
                .def(true).doc("Whether the applied effect is ambient (fainter particles; default true)."),
            new FieldSpec("show_particles", Kind.BOOLEAN, false)
                .def(false).doc("Whether the effect's ambient particles are shown (default false)."),
            new FieldSpec("show_icon", Kind.BOOLEAN, false)
                .def(false).doc("Whether the effect's HUD icon is shown (default false).")));
        define("low_hp_threshold", LowHPThresholdPower.class, List.of(
            new FieldSpec("threshold", Kind.NUMBER, false)
                .def(0.5).doc("Health fraction below which the effects activate (0.5 = 50%; default 0.5)."),
            new FieldSpec("effects", Kind.ARRAY, true)
                .doc("List of {effect, amplifier} entries applied while below the threshold.")));
        define("mobs_ignore_player", MobsIgnorePlayerPower.class, List.of(
            new FieldSpec("entity_types", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Entity ids or #tags of mobs that never aggro or target this player. Empty/omitted = matches every mob."),
            new FieldSpec("entity_blacklist", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Entity ids (\"minecraft:warden\") and tag refs (\"#mymod:relentless\") this power never affects — they target the player normally even when entity_types matches (including the empty match-all case). The tame_scare_entity_blacklist config list is always excluded, and the Warden, Ender Dragon and Wither are excluded unless include_boss_tier is set."),
            new FieldSpec("passive", Kind.BOOLEAN, false)
                .def(false).doc("When true, the ignore is unconditional — even hitting the mob does not provoke retaliation. Default false (the mob may target back briefly after being hit)."),
            new FieldSpec("include_boss_tier", Kind.BOOLEAN, false)
                .def(false).doc("When true, the Warden, Ender Dragon and Wither are no longer excluded: whichever of them entity_types matches (all three for an empty list) ignores the player like any other mob. Both blacklists still apply. Works fully on the Warden; the Wither's side heads and the Ender Dragon still attack.")));
        define("mobs_target_player", MobsTargetPlayerPower.class, List.of(
            new FieldSpec("entity_types", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Entity ids or #tags of mobs that proactively hunt this player (like wolves hunting a skeleton). Empty/omitted = every mob hunts the player."),
            new FieldSpec("entity_blacklist", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Entity ids (\"minecraft:warden\") and tag refs (\"#mymod:relentless\") this power never affects — they never hunt the player even when entity_types matches (including the empty match-all case). The Warden, Ender Dragon and Wither plus the tame_scare_entity_blacklist config list are always excluded regardless of this list."),
            new FieldSpec("range", Kind.NUMBER, false)
                .def(16.0).doc("How far (in blocks) a matching mob can be and still start hunting the player. Default 16.")));
        define("modify_food_nutrition", ModifyFoodNutritionPower.class, List.of(
            new FieldSpec("nutrition", Kind.INTEGER, false)
                .def(1).doc("Hunger points matching food gives, saturation scaled with it (default 1)."),
            new FieldSpec("food_item", Kind.STRING, false)
                .doc("Optional item id; only this food's nutrition is overridden."),
            new FieldSpec("food_tag", Kind.STRING, false)
                .doc("Optional item tag; only matching foods are overridden.")));
        define("mount", MountPower.class, List.of(
            new FieldSpec("range", Kind.NUMBER, false)
                .def(5.0).doc("Max distance in blocks to raycast for the entity to mount (default 5)."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(100).doc("Ticks before the mount ability can be reused (100 = 5s)."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .def(0).doc("Hunger consumed each time an entity is mounted."),
            new FieldSpec("allow_players", Kind.BOOLEAN, false)
                .def(true).doc("Whether this power can mount other players (default true)."),
            new FieldSpec("allow_mobs", Kind.BOOLEAN, false)
                .def(true).doc("Whether this power can mount mobs (default true)."),
            new FieldSpec("block_bosses", Kind.BOOLEAN, false)
                .def(true).doc("Prevent mounting boss mobs like the Ender Dragon or Wither (default true)."),
            new FieldSpec("mount_position", Kind.STRING, false)
                .def("centered").doc("Where the rider sits: 'centered' (on top) or 'shoulder' (offset to one side)."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("no_mob_spawns_nearby", NoMobSpawnsNearbyPower.class, List.of(
            new FieldSpec("radius", Kind.INTEGER, false)
                .def(24).doc("Block radius around the player where natural spawning is suppressed (default 24). Vanilla already blocks MONSTER-category natural spawns within 24 blocks of any player, so use a value above 24 to extend the safe zone meaningfully."),
            new FieldSpec("categories", Kind.ARRAY, false)
                .doc("Mob groups blocked: monster, creature, ambient, water_creature, or all (default monster)."),
            TOGGLE_ICON_SPEC, ALWAYS_SHOW_ICON_SPEC));
        define("no_slowdown", NoSlowdownPower.class, List.of(
            new FieldSpec("block_tag", Kind.STRING, false)
                .doc("Block tag to limit slowdown immunity to; omit for immunity to all slowdown.")));

        // ── Group R (cont.) — batch C ───────────────────────────────────────
        // Final batch of primitive/enum/list records. summon_minion and
        // tame_mob each kept a power.schema.json branch that only restated
        // their plain config + the universal name/description/hidden wrapper
        // fields; the spec fully represents the real config, so those branches
        // collapse here too (see batch B). split_max_hp / levels_per_hp /
        // max_bonus_hp match the keys their codecs actually parse; the Config
        // record components are named *Hp (not *HP) so the camel→snake
        // reflection fallback derives the same key instead of the bogus
        // HP → h_p form. mob equipment slots (head/chest/...) are
        // Optional<String> in the codec → required=false, no default.
        define("modify_lava_speed", ModifyLavaSpeedPower.class, List.of(
            new FieldSpec("operation", Kind.ENUM, false)
                .options("addition", "multiply_base", "multiply_total")
                .def("addition").doc("How value combines with the vanilla lava factor: addition, multiply_base, multiply_total."),
            new FieldSpec("value", Kind.NUMBER, true)
                .doc("Amount applied to lava movement speed (vanilla factor is 0.02; addition ~0.04 ≈ water-swim pace).")));
        define("modify_flight_speed", ModifyFlightSpeedPower.class, List.of(
            new FieldSpec("operation", Kind.ENUM, false)
                .options("addition", "multiply_base", "multiply_total")
                .def("multiply_base").doc("How value combines with the vanilla flight speed (base 0.05): addition, multiply_base, multiply_total."),
            new FieldSpec("value", Kind.NUMBER, true)
                .doc("Amount applied to creative/hover flight speed (vanilla base 0.05). multiply_base 1.0 doubles it, -0.5 halves it, -0.25 ≈ Pehkui flight scale 0.75. Does not affect elytra gliding.")));
        define("overlay", OverlayPower.class, List.of(
            new FieldSpec("texture", Kind.STRING, true)
                .doc("Resource location of the full-screen texture rendered over the view."),
            new FieldSpec("strength", Kind.NUMBER, false)
                .def(1.0).doc("Overlay opacity, 0.0 invisible to 1.0 opaque (default 1.0).")));
        define("phantom_form", PhantomFormPower.class, List.of(
            new FieldSpec("invisibility", Kind.BOOLEAN, false)
                .def(true).doc("If true the player gains Invisibility while in phantom form (default true)."),
            new FieldSpec("no_gravity", Kind.BOOLEAN, false)
                .def(true).doc("If true gravity is disabled so the player can free-fly (default true)."),
            TOGGLE_ICON_SPEC, ALWAYS_SHOW_ICON_SPEC));
        define("projectile_immunity", ProjectileImmunityPower.class, List.of(
            new FieldSpec("projectile_types", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Projectiles blocked: arrow, fireball, trident, all, or an entity id (default arrow)."),
            new FieldSpec("chance", Kind.NUMBER, false)
                .def(1.0).range(0.0, 1.0).doc("Probability 0.0-1.0 an incoming matching projectile is negated (default 1.0)."),
            new FieldSpec("teleport", Kind.BOOLEAN, false)
                .def(false).doc("If true a successful dodge triggers a short random teleport (default false)."),
            new FieldSpec("teleport_range", Kind.INTEGER, false)
                .def(16).doc("Max teleport distance in blocks on a dodge when enabled (default 16).")));
        define("quality_equipment", QualityEquipmentPower.class, List.of(
            new FieldSpec("bonus_mining_speed", Kind.NUMBER, false)
                .def(0.25).doc("Block break speed bonus for crafted tools while held in the main hand, as a fraction: 0.25 = +25% (default 0.25). Multiplies the final dig speed, so it stacks with Efficiency and Haste."),
            new FieldSpec("bonus_attack_damage", Kind.NUMBER, false)
                .def(0.20).doc("Fraction of base attack damage added to crafted weapons (default 0.20)."),
            new FieldSpec("bonus_armor_toughness", Kind.NUMBER, false)
                .def(1.0).doc("Flat armor toughness added to crafted/smithed armor (default 1.0)."),
            new FieldSpec("durability_multiplier", Kind.NUMBER, false)
                .def(0.10).doc("Fraction of base durability added to crafted items (default 0.10)."),
            new FieldSpec("intercept_menus", Kind.ARRAY, false)
                .itemPattern(RESOURCE_LOCATION_PATTERN)
                .doc("Menu-type ids whose result slot also grants the quality buff when the crafted item is taken (e.g. a modded smithing station). Unknown ids simply never match, so listing a menu from a mod that is absent is harmless. Empty (default) = the vanilla crafting/smithing paths only."),
            new FieldSpec("weapon_items", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Item ids or #tags that also get the attack-damage bonus, on top of auto-detection (swords, axes, tridents, the weapon item tags, and any non-tool whose default attributes add main-hand attack damage). Unknown ids and tags never match."),
            new FieldSpec("tool_items", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Item ids or #tags that also get the break-speed bonus, on top of auto-detection (pickaxes, axes, shovels, hoes, shears and the tool item tags). Unknown ids and tags never match."),
            new FieldSpec("armor_items", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Item ids or #tags that also get the armor-toughness bonus, on top of auto-detection (armor items and #c:armors). Toughness needs a head, chest, legs or feet slot; an item without one still gets the durability bonus. Unknown ids and tags never match."),
            new FieldSpec("excluded_items", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Item ids or #tags that never get any quality bonus, durability included. Wins over every other list and over auto-detection. Unknown ids and tags never match."),
            new FieldSpec("item_condition", Kind.REF, false).ref("item_condition.schema.json")
                .doc("Optional Apoli-style item condition (id / tag / nbt / enchantment, with and/or/not composition) limiting which items get any quality bonus, durability included. A stack that fails it is left alone; one that passes is still classified as tool / weapon / armor as usual. Omit to cover every recognised item.")));
        define("rare_wandering_loot", RareWanderingLootPower.class, List.of(
            new FieldSpec("master_slots", Kind.INTEGER, false)
                .def(3).doc("Random master-tier villager trades added to wandering traders (default 3)."),
            new FieldSpec("treasure_chance", Kind.NUMBER, false)
                .def(0.25).doc("Probability 0.0-1.0 a rare treasure trade is also offered (default 0.25).")));
        define("scare_entities", ScareEntitiesPower.class, List.of(
            new FieldSpec("entity_types", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Entity ids or #tags that flee the player within 8 blocks."),
            new FieldSpec("entity_blacklist", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Entity ids (\"minecraft:warden\") and tag refs (\"#mymod:fearless\") this power never scares, even when they match entity_types. The Warden, Ender Dragon and Wither plus the tame_scare_entity_blacklist config list are always excluded regardless of this list.")));
        define("shader", ShaderPower.class, List.of(
            new FieldSpec("shader", Kind.STRING, true)
                .doc("Resource location of the post shader to apply (e.g. minecraft:spider).")));
        define("shadow_orb", ShadowOrbPower.class, List.of(
            new FieldSpec("max_orbs", Kind.INTEGER, false)
                .def(4).doc("Max simultaneous orbs; placing past this removes the oldest (default 4)."),
            new FieldSpec("radius", Kind.NUMBER, false)
                .def(28.0).doc("Block radius around each orb given Darkness+Blindness (default 28)."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(100).doc("Ticks before the orb ability can be reused (20 = 1s; default 100)."),
            new FieldSpec("tick_interval", Kind.INTEGER, false)
                .def(20).doc("Ticks between each darkness pulse from orbs (20 = 1s; default 20)."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .def(0).doc("Hunger points consumed per activation (default 0)."),
            new FieldSpec("resource_cost", Kind.STRING, false)
                .def("").doc("Optional resource power id whose value is spent on a successful orb placement; empty = no resource cost. Falls back to hunger when resource bars are globally disabled."),
            new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Amount of the resource_cost resource spent per orb placed; default 0. A player who cannot pay the whole cost does nothing and consumes no cooldown."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("slime_death_save", SlimeDeathSavePower.class, List.of(
            new FieldSpec("moisture_threshold", Kind.NUMBER, false)
                .def(0.75).doc("Min slime moisture (0-1) to split instead of dying (default 0.75)."),
            new FieldSpec("teleport_distance", Kind.INTEGER, false)
                .def(50).doc("Blocks teleported in a random direction on split (default 50)."),
            new FieldSpec("teleport_y_range", Kind.INTEGER, false)
                .def(10).doc("Max +/- Y offset applied to the split teleport (default 10)."),
            new FieldSpec("split_max_hp", Kind.NUMBER, false)
                .def(4.0).doc("Max HP set right after splitting, in half-hearts (default 4.0)."),
            new FieldSpec("recovery_ticks", Kind.INTEGER, false)
                .def(2400).doc("Ticks for reduced max HP to ease back to normal (20 = 1s; default 2400).")));
        define("slime_level_hp", SlimeLevelHPPower.class, List.of(
            new FieldSpec("levels_per_hp", Kind.INTEGER, false)
                .def(10).doc("Experience levels needed per +1 max HP half-heart (default 10)."),
            new FieldSpec("max_bonus_hp", Kind.INTEGER, false)
                .def(20).doc("Cap on total bonus max HP granted, in half-hearts (default 20).")));
        define("slime_moisture", SlimeMoisturePower.class, List.of(
            new FieldSpec("drain_per_tick", Kind.NUMBER, false)
                .def(0.0004).doc("Moisture lost per tick when not in water/rain (default 0.0004)."),
            new FieldSpec("dry_biome_drain_multiplier", Kind.NUMBER, false)
                .def(3.0).doc("Drain multiplier in desert/savanna/badlands (default 3.0)."),
            new FieldSpec("fire_drain_multiplier", Kind.NUMBER, false)
                .def(10.0).doc("Drain multiplier while the player is on fire (default 10.0)."),
            new FieldSpec("water_refill_per_tick", Kind.NUMBER, false)
                .def(0.005).doc("Moisture regained per tick while in water, rain, a bubble column or a water cauldron (default 0.005)."),
            new FieldSpec("water_bottle_refill", Kind.NUMBER, false)
                .def(0.5).doc("Moisture (0-1) restored by drinking one water bottle (default 0.5). Set 0 to disable."),
            new FieldSpec("regen_threshold", Kind.NUMBER, false)
                .def(0.75).doc("Moisture (0-1) above which the player gets Regeneration (default 0.75)."),
            new FieldSpec("armor_penalty_threshold", Kind.NUMBER, false)
                .def(0.10).doc("Moisture (0-1) below which the player loses 4 armor (default 0.10)."),
            new FieldSpec("dot_threshold", Kind.NUMBER, false)
                .def(0.0).doc("Moisture (0-1) at/below which damage-over-time starts (default 0.0)."),
            new FieldSpec("dot_damage", Kind.NUMBER, false)
                .def(1.0).doc("Magic damage dealt per interval when moisture is too low (default 1.0)."),
            new FieldSpec("dot_interval", Kind.INTEGER, false)
                .def(40).doc("Ticks between drying-out damage ticks (20 = 1s; default 40).")));
        define("stealth", StealthPower.class, List.of(
            new FieldSpec("activation_ticks", Kind.INTEGER, false)
                .def(200).doc("Ticks of continuous sneaking before invisibility kicks in (200 = 10s)."),
            TOGGLE_ICON_SPEC, ALWAYS_SHOW_ICON_SPEC));
        define("summon_minion", SummonMinionPower.class, List.of(
            new FieldSpec("mob_type", Kind.STRING, true)
                .doc("Entity type id to summon, e.g. minecraft:zombie.")
                .pattern(RESOURCE_LOCATION_PATTERN),
            new FieldSpec("max_count", Kind.INTEGER, false)
                .def(3).doc("Max minions of this type alive at once before summoning is blocked."),
            new FieldSpec("quantity", Kind.INTEGER, false)
                .def(1).range(1.0, null)
                .doc("Minions summoned per activation (capped by remaining max_count headroom)."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(200).doc("Ticks before the summon ability can be reused (200 = 10s)."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .boundTo("hungerCostLegacy")
                .def(4).doc("Hunger consumed per activation, however many minions spawn; ignored when resource_cost is set with a resource_cost_amount above 0."),
            new FieldSpec("resource_cost", Kind.STRING, false)
                .boundTo("summonResourceId")
                .def("").doc("Optional resource power id spent PER activation, replacing hunger_cost entirely; empty = no resource cost (hunger_cost applies). When resource bars are globally disabled this amount is charged as hunger instead."),
            new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
                .boundTo("summonResourceAmount")
                .def(0).range(0.0, null).doc("Amount of the resource_cost resource spent per activation, however many minions spawn; default 0. A player who cannot pay summons nothing and consumes no cooldown."),
            new FieldSpec("despawn_ticks", Kind.INTEGER, false)
                .def(18000).doc("Ticks a minion lasts before despawning (18000 = 15 min)."),
            new FieldSpec("death_damage", Kind.NUMBER, false)
                .def(1.0).doc("Damage dealt to the player when a minion dies (half-hearts)."),
            new FieldSpec("head", Kind.MIXED, false)
                .doc("Helmet slot: an item id string (\"minecraft:diamond_helmet\", defaults to iron helmet) "
                    + "or an object {\"item\": \"...\", \"enchantments\": [{\"id\": \"...\", \"level\": N}]} to enchant it."),
            new FieldSpec("chest", Kind.MIXED, false)
                .doc("Chest slot: an item id string or an object {\"item\": \"...\", \"enchantments\": [...]} (optional)."),
            new FieldSpec("legs", Kind.MIXED, false)
                .doc("Leggings slot: an item id string or an object {\"item\": \"...\", \"enchantments\": [...]} (optional)."),
            new FieldSpec("feet", Kind.MIXED, false)
                .doc("Boots slot: an item id string or an object {\"item\": \"...\", \"enchantments\": [...]} (optional)."),
            new FieldSpec("mainhand", Kind.MIXED, false)
                .doc("Main hand slot: an item id string or an object {\"item\": \"...\", \"enchantments\": [...]} (optional)."),
            new FieldSpec("offhand", Kind.MIXED, false)
                .doc("Off hand slot: an item id string or an object {\"item\": \"...\", \"enchantments\": [...]} (optional)."),
            new FieldSpec("mount", Kind.STRING, false)
                .doc("Entity type id of an optional mount; each summoned minion is "
                    + "seated on its own copy of this entity (e.g. minecraft:hoglin so "
                    + "a piglin minion rides a hoglin). The mount is also owner-friendly, "
                    + "drops no loot, and despawns with its rider.")
                .pattern(RESOURCE_LOCATION_PATTERN),
            new FieldSpec("attributes", Kind.ARRAY, false)
                .doc("List of {attribute, amount, operation} modifiers applied to each summoned mob at "
                    + "spawn (e.g. raise minecraft:generic.max_health or minecraft:generic.attack_damage). "
                    + "operation is add_value, add_multiplied_base or add_multiplied_total (default add_value). "
                    + "A raised max_health spawns the mob at full HP."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("tame_mob", TameMobPower.class, List.of(
            new FieldSpec("range", Kind.NUMBER, false)
                .def(16.0).doc("Max distance in blocks to raycast for the mob to tame (default 16)."),
            new FieldSpec("max_tamed", Kind.INTEGER, false)
                .def(4).doc("Max tamed mobs alive at once before taming is blocked."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(200).doc("Ticks before the tame ability can be reused (200 = 10s)."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .boundTo("hungerCostLegacy")
                .def(3).doc("Hunger consumed each time a mob is tamed."),
            new FieldSpec("despawn_ticks", Kind.INTEGER, false)
                .def(36000).doc("Ticks a tamed mob lasts before despawning (36000 = 30 min)."),
            new FieldSpec("death_damage", Kind.NUMBER, false)
                .def(0.5).doc("Damage dealt to the player when a tamed mob dies (half-hearts)."),
            new FieldSpec("hostile_only", Kind.BOOLEAN, false)
                .def(true).doc("When true (default), only mobs implementing Enemy (zombies, skeletons, creepers, ...) can be tamed. Set false to allow taming any non-player Mob (animals, golems, villagers)."),
            new FieldSpec("entity_blacklist", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Entity ids (\"minecraft:warden\") and tag refs (\"#mymod:untameable\") this power can never tame. The Warden, Ender Dragon and Wither plus the tame_scare_entity_blacklist config list are always excluded regardless of this list."),
            new FieldSpec("targeting", Kind.ENUM, false)
                .options("raycast", "area")
                .def("raycast").doc("How targets are picked: \"raycast\" (default) tames the single mob you are looking at; \"area\" tames every eligible mob within `range`, nearest-first, up to the remaining max_tamed slots."),
            new FieldSpec("entity_whitelist", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("Area-mode only: entity ids (\"minecraft:zombie\") and tag refs (\"#mymod:tameable\") an area cast is restricted to. Empty (default) = any mob (still subject to hostile_only and the blacklists). Ignored in raycast mode."),
            new FieldSpec("resource_cost", Kind.STRING, false)
                .boundTo("tameResourceId")
                .def("").doc("Optional resource power id spent PER mob tamed; empty = no resource cost (falls back to hunger_cost). When resource bars are globally disabled this amount is charged as hunger instead."),
            new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
                .boundTo("tameResourceAmount")
                .def(0).range(0.0, null).doc("Amount of the resource_cost resource spent per mob tamed; default 0. Taming stops greedily once the player can no longer afford one more."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("tamed_animal_boost", TamedAnimalBoostPower.class, List.of(
            new FieldSpec("health_bonus", Kind.NUMBER, false)
                .def(4.0).doc("Flat max-health added to your tamed animals (half-hearts; default 4)."),
            new FieldSpec("speed_bonus", Kind.NUMBER, false)
                .def(0.1).doc("Flat movement-speed added to your tamed animals (default 0.1)."),
            new FieldSpec("radius", Kind.NUMBER, false)
                .def(32.0).doc("Block radius around the player scanned for tamed animals (default 32).")));
        define("thorns_on_hit", ThornsOnHitPower.class, List.of(
            new FieldSpec("damage", Kind.NUMBER, false)
                .def(2.0).doc("Damage reflected to a melee attacker when you are hit (half-hearts; default 2)."),
            new FieldSpec("fire_ticks", Kind.INTEGER, false)
                .def(0).doc("Ticks the attacker is set on fire on reflect (0 = none; 20 = 1s).")));
        define("trade_availability", TradeAvailabilityPower.class, List.of(
            new FieldSpec("scan_interval", Kind.INTEGER, false)
                .def(40).doc("Ticks between villager-trade refresh scans (40 = 2s)."),
            new FieldSpec("radius", Kind.NUMBER, false)
                .def(8.0).doc("Block radius around the player whose villager trades refresh (default 8).")));
        define("walk_on_fluid", WalkOnFluidPower.class, List.of(
            new FieldSpec("fluid", Kind.ENUM, false)
                .options("water", "lava", "both")
                .def("both").doc("Which fluid surface you can walk on: water, lava, or both (default both).")));
        define("wraith_phase", WraithPhasePower.class, List.of(
            new FieldSpec("blocked_blocks", Kind.ARRAY, false)
                .itemPattern(RESOURCE_LOCATION_PATTERN)
                .doc("Block ids that cannot be phased through (default obsidian/bedrock)."),
            new FieldSpec("exhaustion_per_tick", Kind.NUMBER, false)
                .def(0.15).doc("Food exhaustion added each tick while phasing in solids (default 0.15)."),
            new FieldSpec("always_on", Kind.BOOLEAN, false)
                .def(false).doc("If true phasing is always-active instead of a toggle key (default false)."),
            new FieldSpec("obscured_vision", Kind.BOOLEAN, false)
                .def(false).doc("If true, the player can't see through terrain while phasing: whenever the player's eyes are inside a solid block, thick dark fog closes in at phase_view_distance (default false = clear sight through walls)."),
            new FieldSpec("phase_view_distance", Kind.NUMBER, false)
                .def(1.5).range(0.0, null).doc("With obscured_vision, how far the player can see, in blocks, while the player's eyes are inside a solid block (default 1.5)."),
            TOGGLE_ICON_SPEC, ALWAYS_SHOW_ICON_SPEC));

        // ── Group R (cont.) — batch D ───────────────────────────────────────
        // Last two plain-record powers. action_on_hit's `action` is described
        // as an enum-ish string but has no EnumHints vocabulary, so it stays
        // Kind.STRING (free text) — promoting it to a dropdown would not be
        // behavior-neutral. Its effect/target_group/target_type/damage_type are
        // Optional<> → required=false. size_scaling keeps no schema branch (its
        // scale/modify_reach branch is collapsed like the other registered
        // powers, leaving only common wrapper fields the spec subsumes).
        define("action_on_hit", ActionOnHitPower.class, List.of(
            new FieldSpec("action", Kind.ENUM, false)
                .options("restore_health", "restore_hunger", "grant_effect", "target_effect")
                .def("restore_health").doc("Effect on dealing damage: restore_health, restore_hunger, grant_effect, or target_effect."),
            new FieldSpec("amount", Kind.NUMBER, false)
                .def(2.0).doc("Half-hearts healed (restore_health) or food points fed (restore_hunger); default 2.0."),
            new FieldSpec("effect", Kind.STRING, false)
                .doc("Mob effect id applied to self (grant_effect) or the victim (target_effect)."),
            new FieldSpec("duration", Kind.INTEGER, false)
                .def(100).doc("Effect duration in ticks for grant/target_effect (20 = 1s); default 100."),
            new FieldSpec("amplifier", Kind.INTEGER, false)
                .def(0).doc("Potion amplifier for grant_effect/target_effect (0 = level I); default 0."),
            new FieldSpec("min_damage", Kind.NUMBER, false)
                .def(0.0).doc("Minimum incoming damage required before the action triggers; default 0.0."),
            new FieldSpec("chance", Kind.NUMBER, false)
                .def(1.0).doc("Probability 0.0-1.0 the action triggers per qualifying hit; default 1.0."),
            new FieldSpec("target_group", Kind.STRING, false)
                .doc("Optional entity-group filter (undead, arthropod, ...) restricting which victims trigger it."),
            new FieldSpec("target_type", Kind.STRING, false)
                .doc("Optional specific entity-type id filter for the victim."),
            new FieldSpec("damage_type", Kind.STRING, false)
                .doc("Optional damage-type id filter; the action only fires for matching sources."),
            // The parsed bi-entity action the codec reads from `bientity_action`
            // OR its alias `entity_action` (ActionOnHitPower.parseOnHitAction).
            // Both are key-aliased onto the single `onHitAction` component. The
            // power generator widens an action.schema.json REF to
            // oneOf[ref, array-of-ref], which matches the parser exactly: it
            // accepts one action object or an array of them.
            new FieldSpec("bientity_action", Kind.REF, false).boundTo("onHitAction")
                .ref("action.schema.json")
                .doc("Action run with the holder as actor and the victim as target when a qualifying hit lands, in addition to the flat `action`. Accepts one action object or an array of them. Apoli wrappers (actor_action / target_action / and / chance / invert / damage / nothing) keep their actor-target routing; a bare verb is treated as a target action against the victim. NOTE: supplying this (or entity_action) with no explicit `action` flips the flat action's default from restore_health to none, so the parsed action stands alone."),
            new FieldSpec("entity_action", Kind.REF, false).boundTo("onHitAction")
                .ref("action.schema.json")
                .doc("Alias for `bientity_action`, read only when that key is absent — same shape and semantics. Prefer bientity_action in new packs; `entity_action` exists so packs written against the Apoli naming keep working."),
            new FieldSpec("cooldown", Kind.INTEGER, false)
                .def(0).range(0.0, null)
                .doc("Ticks after firing before the power can fire again (20 = 1s); default 0 (none). A trigger_cooldown on this power also stops it firing until that cooldown ends.")));
        define("size_scaling", SizeScalingPower.class, List.of(
            new FieldSpec("scale", Kind.NUMBER, false)
                .def(1.0).doc("Target scale multiplier; 0.5 = half, 2.0 = double (default 1.0)."),
            new FieldSpec("modify_reach", Kind.BOOLEAN, false)
                .def(true).doc("If true, reach scales with body size too (default true). For independent reach use attribute_modifier."),
            new FieldSpec("reach_bonus", Kind.NUMBER, false)
                .def(0.0).doc("Flat reach (blocks) added to both block and entity interaction range, on top of modify_reach scaling. Keeps shrunk origins usable (default 0).")));

        // pose: a clean RecordCodecBuilder, so every field below is a real Config
        // component and the drift audit resolves each one. `pose` is the single
        // required field and the only enum — three values, so it earns a dropdown
        // via caseTolerantOptions rather than a free-text box (the codec parses
        // case-insensitively, and the docs led with lowercase). The opt-in toggle
        // pair is persistent_effect's, defaults included, and `enabled` is the
        // ordinary component form (EnabledGate.field lifts it into the record),
        // not the raw-JSON variant.
        define("pose", PosePower.class, List.of(
            new FieldSpec("pose", Kind.ENUM, true)
                .options(caseTolerantOptions("standing", "crouching", "swimming"))
                .doc("Which pose to hold the player in. 'swimming' is the prone crawl (a 0.6x0.6 body, eye at 0.4) used for crawling under a one-block gap; 'crouching' is sneak height; 'standing' pins the player upright and stops them crouching or crawling at all. A forced crouch or land crawl walks at sneak pace (vanilla's slow-movement test reads the pose), but does not set the sneak flag, so there is no ledge-stop; a forced 'swimming' out of water is a crawl only and grants no swim propulsion. The pose is NOT clearance-checked, so it fits wherever its box fits, including gaps the player could not otherwise enter; balancing that is the pack's job. Releasing it hands the player back to vanilla, which does check clearance."),
            new FieldSpec("toggleable", Kind.BOOLEAN, false)
                .def(true).doc("When true the power binds a keybind that flips the pose on/off; off releases the player to their normal pose (default true)."),
            new FieldSpec("default_off", Kind.BOOLEAN, false)
                .def(false).doc("Toggleable powers only: when true the pose STARTS released so the player must opt in via the keybind (default false)."),
            ENABLED_SPEC, TOGGLE_ICON_SPEC, ALWAYS_SHOW_ICON_SPEC));

        // ── Group R (cont.) — batch E (JS bridge powers) ────────────────────
        // js_custom / js_active have a clean primitive RecordCodecBuilder
        // (js_id is `fieldOf` → required, matching the schema's required list).
        // Their power.schema.json branches only restated js_id + cooldown/hunger
        // plus the common wrapper fields, so they collapse; js_id's doc (which
        // previously lived only inline in the schema, not field_docs.json) is
        // carried onto the spec here so auditFieldDocs still sees it documented.
        define("js_custom", JsCustomPower.class, List.of(
            new FieldSpec("js_id", Kind.STRING, true)
                .doc("ID of the JS handler. Register from JS via NeoOrigins.registerPower(id, {onGranted, onRevoked, onTick}).")));
        define("js_active", JsCustomActivePower.class, List.of(
            new FieldSpec("js_id", Kind.STRING, true)
                .doc("ID of the JS handler. Register from JS via NeoOrigins.registerActivePower(id, {onUse, onGranted, onRevoked})."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(20).doc("Cooldown between uses in ticks (20 = 1s), consumed only when the JS onUse returns true; default 20."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .def(0).doc("Food/exhaustion points consumed on a successful activation (JS onUse returns true); default 0."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));

        // ── Group N — batch 1 (Active* primitive RecordCodecBuilder powers) ──
        // These Active* powers share the AbstractActivePower contract but, unlike
        // active_ability, deserialize through a plain RecordCodecBuilder of
        // primitives — every field is `optionalFieldOf` (required=false + the
        // codec default) and every JSON key equals its record component's
        // snake-case, so the spec is a faithful, behavior-neutral mirror. None
        // has a power.schema.json branch (only a `type`-enum entry), so there is
        // nothing to collapse; the field_docs.json entries fold onto the specs.
        // `type` is internal plumbing (not authored), so it is omitted.
        define("active_bolt", ActiveBoltPower.class, List.of(
            new FieldSpec("speed", Kind.NUMBER, false)
                .def(1.2).doc("Velocity of the launched wind charge along the look direction; default 1.2."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(80).doc("Cooldown between casts in ticks (20 = 1s); default 80."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("active_dash", ActiveDashPower.class, List.of(
            new FieldSpec("power", Kind.NUMBER, false)
                .def(1.5).doc("Magnitude of the dash velocity vector; default 1.5."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(40).doc("Cooldown between dashes in ticks (20 = 1s); default 40."),
            new FieldSpec("allow_vertical", Kind.BOOLEAN, false)
                .def(false).doc("If true the dash follows look pitch; if false it stays horizontal; default false."),
            new FieldSpec("set_velocity", Kind.BOOLEAN, false)
                .def(false).doc("If true replace the player's velocity; if false add to it; default false."),
            new FieldSpec("damage", Kind.NUMBER, false)
                .def(0.0).doc("Flat damage dealt to living entities near the dash path; the damage sweep runs when either this or weapon_damage_scale is above 0; default 0."),
            new FieldSpec("damage_radius", Kind.NUMBER, false)
                .def(2.0).doc("Radius around the dash path within which entities are hit when the damage sweep runs; default 2.0."),
            new FieldSpec("weapon_damage_scale", Kind.NUMBER, false)
                .def(0.0).doc("Adds this fraction of the held weapon's attack damage on top of 'damage' (1.0 = full weapon damage); default 0."),
            new FieldSpec("condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Optional EntityCondition gating the dash: while it fails the keypress does nothing and no cooldown is spent (default always-true)."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("active_fireball", ActiveFireballPower.class, List.of(
            new FieldSpec("speed", Kind.NUMBER, false)
                .def(1.5).doc("Velocity applied to each of the spread small fireballs; default 1.5."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(100).doc("Cooldown between casts in ticks (20 = 1s); default 100."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("active_phase", ActivePhasePower.class, List.of(
            new FieldSpec("max_depth", Kind.INTEGER, false)
                .def(16).doc("Maximum wall thickness in blocks the phase can pass through; default 16."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(40).doc("Cooldown between phases in ticks (20 = 1s); default 40."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .def(0).doc("Food/exhaustion points consumed on a successful phase; default 0."),
            new FieldSpec("resource_cost", Kind.STRING, false)
                .def("").doc("Optional resource power id whose value is spent on a successful phase; empty = no resource cost. Falls back to hunger when resource bars are globally disabled."),
            new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Amount of the resource_cost resource spent per phase; default 0. A player who cannot pay the whole cost does nothing and consumes no cooldown."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("active_place_block", ActivePlaceBlockPower.class, List.of(
            new FieldSpec("block_id", Kind.STRING, false)
                .def("minecraft:glowstone").doc("Block id placed at the targeted face; default minecraft:glowstone."),
            new FieldSpec("max_distance", Kind.NUMBER, false)
                .def(5.0).doc("Maximum ray-pick reach in blocks for the placement surface; default 5.0."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(100).doc("Cooldown between placements in ticks (20 = 1s); default 100."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .def(0).doc("Food/exhaustion points consumed on a successful placement; default 0."),
            new FieldSpec("resource_cost", Kind.STRING, false)
                .def("").doc("Optional resource power id whose value is spent on a successful placement; empty = no resource cost. Falls back to hunger when resource bars are globally disabled."),
            new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Amount of the resource_cost resource spent per placement; default 0. A player who cannot pay the whole cost does nothing and consumes no cooldown."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("active_recall", ActiveRecallPower.class, List.of(
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(600).doc("Cooldown in ticks (20 = 1s) between recalls to bed/spawn; default 600."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("personal_dimension", PersonalDimensionPower.class, List.of(
            new FieldSpec("size", Kind.INTEGER, false)
                .def(12).range(1.0, 64.0).doc("Usable interior of the player's box in the neoorigins:personal_space dimension: size x size wide and size tall, inside a bedrock floor and barrier walls and ceiling (1 to 64; default 12). A larger size grows the box on the next entry and keeps its contents; a smaller one never shrinks it."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(1200).doc("Cooldown in ticks (20 = 1s) after entering the box; default 1200 (1 minute). Leaving has no cooldown."),
            new FieldSpec("xp_levels_cost", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Experience levels taken on each entry (not charged in creative); default 0 = free. A player with fewer levels stays put and no cooldown starts. Leaving is always free."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));

        // ── Group N — batch 2 (more Active* powers + two clean JsonOps powers) ─
        // active_swap/teleport/ground_slam/tidal_wave are the same all-optional
        // RecordCodecBuilder shape as batch 1 (no schema branch to collapse).
        // model_color and breath_in_fluid are hand-rolled JsonOps decoders with
        // NO schema branch whose every authored field maps 1:1 to a record
        // component (snake-case), so the spec is behavior-neutral:
        //   • model_color.condition is Optional<EntityCondition> in the codec →
        //     a nested condition REF (.ref("condition.schema.json"),
        //     required=false). Unlike the action/condition combinators (which
        //     legitimately self-ref via "#" because they live IN the
        //     action/condition doc), a power field must point at the sibling
        //     condition schema so both editors render a nested condition form.
        //   • breath_in_fluid's codec ALSO accepts the alias input key
        //     drain_rate, which is not a record component. Reflection never
        //     surfaced it (or air_loss_per_second, an alias back then) as a form
        //     field, so both sat in field_docs.json as docs-only aliases, hiding
        //     air_loss_per_second from every editor although the power's own
        //     documented example uses it. Both are declared now: drain_rate as a
        //     key-aliased spec (.boundTo("drainIntervalTicks")), and
        //     air_loss_per_second as its own airLossPerSecond component.
        define("active_swap", ActiveSwapPower.class, List.of(
            new FieldSpec("range", Kind.NUMBER, false)
                .def(20.0).doc("Max distance in blocks to find the looked-at entity to swap with; default 20.0."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(80).doc("Cooldown between swaps in ticks (20 = 1s); default 80."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("active_teleport", ActiveTeleportPower.class, List.of(
            new FieldSpec("range", Kind.NUMBER, false)
                .def(32.0).doc("Maximum teleport distance in blocks; default 32.0."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(60).doc("Cooldown between teleports in ticks (20 = 1s); default 60."),
            new FieldSpec("mode", Kind.ENUM, false)
                .options("target", "random")
                .def("target").doc("\"target\" teleports to the looked-at spot, \"random\" to a nearby safe spot; default target."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .def(0).doc("Food/exhaustion points consumed on a successful teleport; default 0."),
            new FieldSpec("resource_cost", Kind.STRING, false)
                .def("").doc("Optional resource power id whose value is spent on a successful teleport; empty = no resource cost. Falls back to hunger when resource bars are globally disabled."),
            new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Amount of the resource_cost resource spent per teleport; default 0. A player who cannot pay the whole cost does not teleport and consumes no cooldown."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("ground_slam", ActiveGroundSlamPower.class, List.of(
            new FieldSpec("damage", Kind.NUMBER, false)
                .def(6.0).doc("Damage dealt to each entity caught in the slam (default 6.0)."),
            new FieldSpec("knockback_strength", Kind.NUMBER, false)
                .def(1.5).doc("Outward knockback pushing hit entities away (default 1.5)."),
            new FieldSpec("radius", Kind.NUMBER, false)
                .def(6.0).doc("Blocks around the player whose entities are hit (default 6.0)."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(120).doc("Ticks before the slam can be reused (default 120 = 6s)."),
            new FieldSpec("resource_cost", Kind.STRING, false)
                .def("").doc("Optional resource power id whose value is spent on a successful slam; empty = no resource cost. Falls back to hunger when resource bars are globally disabled."),
            new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Amount of the resource_cost resource spent per slam; default 0. A player who cannot pay the whole cost does nothing and consumes no cooldown."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("tidal_wave", ActiveTidalWavePower.class, List.of(
            new FieldSpec("damage", Kind.NUMBER, false)
                .def(4.0).doc("Damage dealt to each entity in the cone (half-hearts; default 4)."),
            new FieldSpec("knockback_strength", Kind.NUMBER, false)
                .def(2.0).doc("Forward push applied to hit entities (default 2)."),
            new FieldSpec("range", Kind.NUMBER, false)
                .def(8.0).doc("Max reach of the water cone in blocks (default 8)."),
            new FieldSpec("cone_angle", Kind.NUMBER, false)
                .def(60.0).doc("Total width in degrees of the forward damage cone (default 60)."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(100).doc("Ticks before the wave can be reused (100 = 5s)."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .def(0).doc("Hunger consumed per use (default 0)."),
            new FieldSpec("resource_cost", Kind.STRING, false)
                .def("").doc("Optional resource power id whose value is spent on a successful wave; empty = no resource cost. Falls back to hunger when resource bars are globally disabled."),
            new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Amount of the resource_cost resource spent per wave; default 0. A player who cannot pay the whole cost does nothing and consumes no cooldown."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));
        define("model_color", ModelColorPower.class, List.of(
            new FieldSpec("red", Kind.NUMBER, false)
                .def(1.0).range(0.0, 1.0).doc("Red channel of the player model tint, 0.0 to 1.0 (default 1.0)."),
            new FieldSpec("green", Kind.NUMBER, false)
                .def(1.0).range(0.0, 1.0).doc("Green channel of the player model tint, 0.0 to 1.0 (default 1.0)."),
            new FieldSpec("blue", Kind.NUMBER, false)
                .def(1.0).range(0.0, 1.0).doc("Blue channel of the player model tint, 0.0 to 1.0 (default 1.0)."),
            new FieldSpec("alpha", Kind.NUMBER, false)
                .def(1.0).range(0.0, 1.0).doc("Player model tint opacity, 0.0 transparent to 1.0 opaque (default 1.0)."),
            new FieldSpec("condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Only applies the tint while this DSL condition passes (optional)."),
            ENABLED_SPEC));
        // entity_model: every field is optional because a morph can be described
        // EITHER inline (entity_type + nbt + …) OR by referencing a named
        // definition (morph). When both are present the inline fields win, so a
        // pack can reuse a definition and tweak one detail — which only works if
        // "unset" is distinguishable from "set to the default".
        define("entity_model", EntityModelPower.class, List.of(
            new FieldSpec("morph", Kind.STRING, false)
                .doc("Named morph definition to use, e.g. neoorigins:sheep. A bare name resolves in the neoorigins namespace. Built-ins: slime, magma_cube, sheep, cat, villager, creeper, zombie, skeleton, enderman, spider — a datapack file at data/<ns>/neoorigins/morphs/<name>.json overrides one or adds your own. Any field set alongside this overrides the definition's value."),
            new FieldSpec("entity_type", Kind.STRING, false)
                .pattern(RESOURCE_LOCATION_PATTERN)
                .doc("Entity id whose model replaces the player's, e.g. minecraft:slime. Overrides the referenced morph's entity type. It also supplies the morph's voice and, unless hitbox is false, its collision box."),
            new FieldSpec("nbt", Kind.OBJECT, false)
                .doc("Partial NBT applied to the rendered stand-in to pick a variant, e.g. {\"Color\": 14} for a red sheep, {\"Size\": 2} for a bigger slime, {\"VillagerData\": {\"profession\": \"minecraft:librarian\"}}. Applied once when the morph appears, not per frame. The Team key is ignored (a render stand-in has no business joining a scoreboard team)."),
            new FieldSpec("scale", Kind.NUMBER, false)
                .def(1.0).doc("Uniform scale of the morph model (default 1.0). It resizes the collision box along with the model unless hitbox is false."),
            new FieldSpec("hitbox", Kind.BOOLEAN, false)
                .def(true).doc("Whether the player collides at entity_type's size instead of their own (default true). Set false for a look-only morph. Eye height follows the hitbox, so a small morph sees from lower down, and size_scaling still applies on top. A morph that would grow the player into blocks waits until there's room rather than pushing them through, so it can be applied in a tight space and simply won't take until they step clear."),
            new FieldSpec("render_held_item", Kind.BOOLEAN, false)
                .def(true).doc("Whether the player's held items are drawn on the morph, so others can see what they're carrying (default true). A morph with hands holds the item; one without floats it in front of the body instead."),
            new FieldSpec("render_armor", Kind.BOOLEAN, false)
                .def(true).doc("Whether the player's worn armour is drawn on the morph (default true). Only takes effect on morphs whose entity renders armour at all — zombies, skeletons and piglins do; sheep, slimes and villagers do not."),
            new FieldSpec("first_person", Kind.ENUM, false)
                .options("item", "arm", "hidden").def("item")
                .doc("What the morphed player sees in their own view. \"item\" draws the held item without the vanilla arm (default); \"arm\" additionally shows the morph's own arm when the hand is empty, the way vanilla shows yours; \"hidden\" draws nothing at all."),
            new FieldSpec("arm", Kind.STRING, false)
                .doc("Name of the bone to draw as the morph's arm in \"arm\" mode. Only needed when auto-detection picks the wrong one: humanoid mobs are found automatically, as are bones named right_arm / left_arm and the common variants. A name that doesn't exist on the model logs a warning and falls back to auto-detection."),
            new FieldSpec("skin", Kind.OBJECT, false)
                .doc("Reskin the player instead of replacing their model. Independent of entity_type — the player keeps their own body and only the textures on it change, so arms, animations and armour all still work. Each key is layered over the player's real skin, so anything left out is inherited rather than blanked.")
                .children(
                    new FieldSpec("texture", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Body texture, as an asset id: neoorigins:morph/fox resolves to the file at assets/neoorigins/textures/morph/fox.png. Must be a 64x64 player skin, not a mob texture."),
                    new FieldSpec("cape", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Cape texture, addressed the same way. Left alone when unset, so a reskin doesn't silently strip a player's real cape."),
                    new FieldSpec("elytra", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Elytra texture, addressed the same way. When unset the cape texture is used, exactly as vanilla does."),
                    new FieldSpec("model", Kind.ENUM, false)
                        .options("slim", "wide")
                        .doc("Arm width: \"slim\" for three-pixel arms, \"wide\" for four. Unset keeps the player's own, which is what a texture-only reskin usually wants.")),
            new FieldSpec("entity_sounds", Kind.BOOLEAN, false)
                .def(true).doc("Whether the player borrows the voice of entity_type — its hurt, death, fall and swim sounds (default true). Set false to look like the mob but still sound like yourself. Step sounds always come from the block underfoot, so they never change."),
            new FieldSpec("sounds", Kind.OBJECT, false)
                .doc("Explicit sound overrides, layered over the voice entity_type already supplies. Use this for a morph with no entity_type (a skin morph), for a custom pack sound, or to silence one sound a mob would otherwise make. Each value is a sound event id, not a file.")
                .children(
                    new FieldSpec("hurt", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Played when the player takes damage, e.g. minecraft:entity.fox.hurt."),
                    new FieldSpec("death", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Played once when the player dies."),
                    new FieldSpec("fall_small", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Landing from a short fall (four blocks or less)."),
                    new FieldSpec("fall_big", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Landing from a long fall. Set independently of fall_small — a morph can change only one."),
                    new FieldSpec("swim", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Looping sound while swimming."),
                    new FieldSpec("splash", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Entering or leaving water."),
                    new FieldSpec("splash_high_speed", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("The faster splash used when hitting water hard."))));
        // become_dragon: previously had NO define, so its schema branch (plus its
        // type-enum and fallback not-enum entries) were hand-edited back in after
        // every generatePowerSchema run. SCHEMA = PARSER: the codec reads
        // `species` (Codec.STRING.fieldOf — the only hard-fail, required=true)
        // and `stage` (optional, default dragonsurvival:newborn); `type` is
        // internal plumbing like everywhere else.
        define("become_dragon", BecomeDragonPower.class, List.of(
            new FieldSpec("species", Kind.STRING, true)
                .doc("Dragon Survival species id the holder becomes while this power is granted, e.g. dragonsurvival:cave_dragon. Reverts to human form when the power is revoked. Requires the Dragon Survival mod — pair with a top-level \"required_mods\": [\"dragonsurvival\"] so the power never loads without it."),
            new FieldSpec("stage", Kind.STRING, false)
                .def("dragonsurvival:newborn")
                .doc("Dragon Survival growth stage to start at, e.g. dragonsurvival:newborn. Optional; defaults to dragonsurvival:newborn.")));
        define("bounce_on_land", BounceOnLandPower.class, List.of(
            new FieldSpec("restitution", Kind.NUMBER, false)
                .def(0.8).range(0.0, 1.0).doc("Fraction of downward impact velocity reflected back up on landing; <1 damps so the player settles (default 0.8)."),
            new FieldSpec("min_velocity", Kind.NUMBER, false)
                .def(0.63).doc("Minimum downward speed (blocks/tick) needed to trigger a bounce, so jumps and short drops don't micro-bounce; 0.63 is the floor a 4-block fall clears and a 3-block fall does not (default 0.63)."),
            new FieldSpec("max_velocity", Kind.NUMBER, false)
                .def(1.6).doc("Cap on the upward launch speed (blocks/tick) so terminal-velocity falls don't fling the player absurdly high (default 1.6).")));
        define("breath_in_fluid", BreathInFluidPower.class, List.of(
            new FieldSpec("fluid", Kind.ENUM, false)
                .options("water", "lava")
                .def("water").doc("Fluid that suffocates the player, \"water\" or \"lava\"; default water."),
            new FieldSpec("drain_interval_ticks", Kind.INTEGER, false)
                .def(20).doc("Ticks between each 1-point air drain while submerged; higher = slower drain (20 = 1s). Air runs from 300 (full) to 0, so the default empties a full bar in 5 minutes. Read second, after air_loss_per_second; default 20."),
            // air_loss_per_second is its own record component (airLossPerSecond)
            // since it stopped being converted to whole ticks. drain_rate is still
            // an ALIAS key the codec reads into drainIntervalTicks, so it binds
            // there via .boundTo — otherwise the drift audit's clause (a) would
            // reject it.
            new FieldSpec("air_loss_per_second", Kind.NUMBER, false)
                .range(0.0, null)
                .doc("Highest priority: air points lost per SECOND while submerged (higher = faster drain). Air runs from 300 (full) to 0, and vanilla drowning loses 20 a second, so 20 empties a full bar in 15 seconds and 1 takes 5 minutes. Decimals work and the fraction carries over between ticks. When set above 0 it overrides drain_interval_ticks and drain_rate."),
            new FieldSpec("drain_rate", Kind.INTEGER, false).boundTo("drainIntervalTicks")
                .range(1.0, null)
                .doc("Legacy alias for drain_interval_ticks (ticks between drains, NOT units per second — the naming that caused the original confusion). Lowest priority: only read when neither air_loss_per_second nor drain_interval_ticks is set. Prefer drain_interval_ticks in new packs.")));

        // ── Group N — batch 3 (attribute_modifier: schema-branch collapse) ────
        // A hand-rolled JsonOps decoder that, unlike its siblings, agrees with
        // its power.schema.json branch on required-ness: the codec hard-fails
        // without `attribute` and `amount` (required=true), exactly the schema's
        // `required: [type, attribute, amount]`. Every other field defaults
        // (required=false). Each authored JSON key maps 1:1 to a record
        // component, so the spec is behavior-neutral and the schema branch
        // collapses (its name/description/hidden wrapper fields are subsumed by
        // FormModel's common handling). Field kinds mirror the collapsed branch
        // byte-for-byte: `operation` is the curated ENUM (also EnumHints-backed);
        // `condition` is the schema's MIXED (oneOf string|condition-REF);
        // equipment/location conditions are nested OBJECTs.
        define("attribute_modifier", AttributeModifierPower.class, List.of(
            new FieldSpec("attribute", Kind.STRING, true)
                .doc("Attribute id to modify, e.g. minecraft:generic.movement_speed or minecraft:block_interaction_range / entity_interaction_range for reach; required.")
                .pattern(RESOURCE_LOCATION_PATTERN),
            new FieldSpec("amount", Kind.NUMBER, true)
                .doc("Numeric value applied to the attribute under the chosen operation; required. Ignored while resource is set, which supplies the value instead."),
            new FieldSpec("resource", Kind.STRING, false)
                .pattern(RESOURCE_LOCATION_PATTERN)
                .doc("Power id of a resource whose current value becomes this modifier's value, re-applied every 5 ticks as the resource changes (Apoli's resource-driven modifier). A resource never written reads 0."),
            new FieldSpec("resource_scale", Kind.NUMBER, false).def(1.0)
                .doc("Multiply the resource value by this number before applying the modifier."),
            new FieldSpec("operation", Kind.ENUM, false)
                .options("add_value", "add_multiplied_base", "add_multiplied_total")
                .doc("How amount applies: add_value, add_multiplied_base, or add_multiplied_total."),
            new FieldSpec("condition", Kind.MIXED, false)
                .doc("Optional gate: a named-condition string (in_water/on_land/in_lava) or a DSL condition object; active only while it passes."),
            new FieldSpec("equipment_condition", Kind.OBJECT, false)
                .doc("Optional gate matching a worn item by id/tag in a slot; active only while worn.")
                .children(
                    new FieldSpec("slot", Kind.ENUM, false)
                        .options("mainhand", "offhand", "head", "chest", "legs", "feet", "body")
                        .def("mainhand")
                        .doc("Equipment slot to inspect (default mainhand)."),
                    new FieldSpec("item", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Exact item id the worn item must match (e.g. minecraft:elytra)."),
                    new FieldSpec("tag", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Item tag the worn item must be in (e.g. minecraft:swords).")),
            new FieldSpec("location_condition", Kind.OBJECT, false)
                .doc("Optional gate on dimension/biome/structure; active only while there.")
                .children(locationConditionChildren())));

        // ── Group A — batch 1 (key-aliased event hook: schema-branch collapse) ─
        // action_on_event is the first power whose JSON key set does NOT line up
        // with its Config record components 1:1, so it exercises the FieldSpec
        // key-alias (`.boundTo`): the codec reads its `EntityAction action`
        // component from the `entity_action` JSON key (see ActionOnEventPower
        // .Config.CODEC.decode), so the spec keeps the author-facing JSON name
        // `entity_action` and binds it to the `action` component for the drift
        // audit. Every other component's JSON key already equals camel→snake of
        // the component (condition, modifier, block_condition, effect,
        // effect_tag, immunity_ticks), so those need no alias. Required-ness is
        // read straight off the codec: `event` is the only field whose absence
        // hard-fails (valueOf on "" throws → required=true, matching the
        // schema's `required: [type, event]`); condition/action/modifier default
        // to always-true/noop/identity and the rest are `Optional<>` or default
        // to 0 → required=false. The codec accepts the FULL EventPowerIndex.Event
        // vocabulary case-insensitively, so the `event` options below are the
        // complete enum (lowercased) — the old schema branch's `event` enum had
        // drifted, omitting climb/craft_item/smelt_item/enchant_item/anvil_repair
        // /bonemeal/breed/tame/food_finished/advancement_earned/trade_completed
        // /villager_interact/mod_trade_price/mod_craft_amount/mod_fall_damage; the
        // spec now matches the codec. The power.schema.json branch and the
        // field_docs.json entry collapse onto this spec (behavior-neutral: the
        // power still deserializes through its own Codec<Config>, untouched).
        // A later repair added `hit_dealt`, the last remaining omission: the
        // attacker-side mirror of hit_taken is a real dispatched event
        // (CombatPowerEvents.onPlayerDealDamage → Event.HIT_DEALT) and is
        // documented in docs/EVENTS.md, but had never been listed here — so the
        // schema rejected valid content (asura_blood_tithe) that the codec
        // accepted. The options list is now a byte-for-byte lowercasing of
        // EventPowerIndex.Event; keep it that way.
        define("action_on_event", ActionOnEventPower.class, List.of(
            new FieldSpec("event", Kind.ENUM, true)
                .options("attack", "hit_taken", "hit_dealt", "kill", "death", "block_break", "block_place",
                    "item_use", "respawn", "tick", "dimension_change", "climb", "jump",
                    "projectile_hit", "craft_item", "smelt_item", "enchant_item", "anvil_repair",
                    "bonemeal", "breed", "tame", "food_eaten", "food_finished", "advancement_earned",
                    "trade_completed", "villager_interact", "gained", "lost", "chosen", "wake_up",
                    "land", "block_use", "entity_use", "item_pickup", "item_use_finish", "totem_use",
                    "power_activated",
                    "effect_applied", "mod_exhaustion", "mod_natural_regen", "mod_trade_price",
                    "mod_craft_amount", "mod_enchant_level", "mod_harvest_drops", "mod_teleport_range",
                    "mod_fall_damage", "mod_knockback", "mod_potion_duration", "mod_anvil_cost",
                    "mod_crafted_food_saturation", "mod_food_nutrition", "mod_bonemeal_extra",
                    // Compat spellings from CompatEventAliases. Published here on
                    // purpose: the loader accepts them, so withholding them would
                    // make the editors reject a pack the game loads.
                    "item_use_start")
                .doc("Case-insensitive event key that triggers this hook (e.g. food_eaten, block_break, mod_exhaustion). See docs/EVENTS.md."),
            new FieldSpec("condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Optional DSL condition gating the action/modifier; both only run while it passes (default always)."),
            new FieldSpec("entity_action", Kind.REF, false).boundTo("action").ref("action.schema.json")
                .doc("EntityAction run on the player as a side-effect when the configured event fires."),
            new FieldSpec("item_action", Kind.REF, false).ref("item_action.schema.json")
                .doc("Item action run on the event's stack, with the player as holder, just before entity_action (Apoli's action_on_item_use order). Item-carrying events only; skipped when the event carries no item. On item_use_finish the stack is a copy from before the use, so edits to it (consume, set_count) have no lasting effect."),
            new FieldSpec("modifier", Kind.MIXED, false)
                .doc("FloatModifier (or array) chained onto the event's value (e.g. exhaustion, regen)."),
            new FieldSpec("block_condition", Kind.REF, false).ref("block_condition.schema.json")
                .doc("Block-position filter for block events (block_break, block_place, block_use). Ignored on other events."),
            new FieldSpec("hands", Kind.MIXED, false)
                .doc("Hand filter for interaction events (block_use, entity_use, villager_interact) and totem_use: only fire for the listed hands. Array or single string of 'main_hand'/'off_hand'. Fails closed when the event carries no hand info; ignored elsewhere."),
            // `hand` is a documented singular ALIAS the codec reads into the same
            // `hands` component when `hands` is absent, so it binds there rather
            // than to a component of its own.
            new FieldSpec("hand", Kind.MIXED, false).boundTo("hands")
                .doc("Singular alias for `hands`, read only when `hands` is absent: a single 'main_hand'/'off_hand' string (an array is accepted here too). Matches Apoli's action_on_block_use shape."),
            new FieldSpec("item_condition", Kind.REF, false).ref("item_condition.schema.json")
                .doc("Item filter for item-carrying events (item_use, item_use_finish, totem_use, block_use, entity_use, villager_interact): the hook only fires when the used stack matches this Apoli item condition (id / tag / nbt / enchantment, with and/or/not composition). On the interaction events the stack tested is the one in the interacting hand. Fails closed when set but the event carries no item; ignored on events that never carry one."),
            new FieldSpec("effect", Kind.STRING, false)
                .doc("EFFECT_APPLIED filter: only fire for this exact mob-effect id (e.g. 'spore:mycelium_ef'). Ignored on other events."),
            new FieldSpec("effect_tag", Kind.STRING, false)
                .doc("EFFECT_APPLIED filter: only fire for effects in this tag (e.g. '#minecraft:harmful'). Combine with 'effect' (OR-matched). Ignored on other events."),
            new FieldSpec("power", Kind.MIXED, false).boundTo("powerFilter")
                .doc("POWER_ACTIVATED filter: only fire when the activated power's id matches. Single id string or array of ids (e.g. 'neoorigins:ground_slam'). Omit to fire on ANY power activation. Ignored on other events."),
            new FieldSpec("immunity_ticks", Kind.INTEGER, false)
                .def(0).range(0.0, null)
                .doc("EFFECT_APPLIED only: after a successful cleanse (action cancels the event), grant this many ticks of full immunity to the same effect id before re-rolling. 20 = 1s; default 0 (no grace)."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(0).range(0.0, null)
                .doc("After entity_action fires, suppress further firings of this power for this many ticks (20 = 1s); default 0 = no cooldown. Only gates the action path — modifier chains are unaffected.")));

        // ── Group A — batch 2 (required↔optional flips: schema disagreed) ─────
        // These three powers' hand-rolled codecs treat as OPTIONAL a field the
        // power.schema.json branch marked required — registering as the codec
        // (required=false, with the codec's default) collapses the branch and
        // corrects the drift. Every JSON key already equals camel→snake of its
        // record component, so no key-alias is needed.
        //   • mob_behavior: schema required [type, aggression], but the codec
        //     defaults aggression to NEUTRAL when absent (o.has("aggression") ?
        //     … : NEUTRAL) — not required. Every other field defaults too
        //     (retaliate=true, anger_linger_ticks=200, aggro_range=16.0,
        //     call_for_help=false); target_type is Optional<>. None required.
        //   • modify_damage: schema required [type, multiplier], but the codec
        //     defaults multiplier to 1.0f when absent — not required. direction
        //     defaults to IN; damage_type/target_group/condition are Optional<>.
        //   • entity_set: schema required [type, name], but `name` is
        //     optionalFieldOf("name", "") — not required.
        define("mob_behavior", MobBehaviorPower.class, List.of(
            new FieldSpec("aggression", Kind.ENUM, false)
                .options("neutral", "hostile", "conditional").def("neutral")
                .doc("neutral = vanilla AI unchanged (only retaliate applies); hostile = always target the target type on sight; conditional = target a player only while every hostile_when condition holds. Default neutral."),
            new FieldSpec("hostile_when", Kind.ARRAY, false)
                .doc("List of conditions (AND-ed) tested against the PROSPECTIVE PLAYER TARGET (piglin-style, e.g. 'player not wearing gold'), not the mob. Only used when aggression = conditional; empty list behaves like hostile."),
            new FieldSpec("retaliate", Kind.BOOLEAN, false)
                .def(true).doc("Also fight back against whatever damaged the mob (vanilla hurt-by-target). Default true."),
            new FieldSpec("anger_linger_ticks", Kind.INTEGER, false)
                .def(200).range(0.0, null).doc("Keep the target this many ticks after the trigger stops holding, so the mob calms down gradually instead of instantly (default 200 = 10s)."),
            new FieldSpec("aggro_range", Kind.NUMBER, false)
                .def(16.0).range(0.0, null).doc("Max distance to acquire a target (default 16.0)."),
            new FieldSpec("target_type", Kind.STRING, false)
                .doc("Entity type id to be hostile toward; omitted = players. Conditions only apply to player targets."),
            new FieldSpec("call_for_help", Kind.BOOLEAN, false)
                .def(false).doc("When retaliating, alert nearby same-type mobs (vanilla pack aggro). Default false.")));
        define("modify_damage", ModifyDamagePower.class, List.of(
            new FieldSpec("direction", Kind.ENUM, false)
                .options("in", "out").def("in")
                .doc("\"in\" scales damage taken, \"out\" scales damage dealt (default in)."),
            new FieldSpec("damage_type", Kind.STRING, false)
                .doc("Either a vanilla msg ID (e.g. 'onFire') or a tag prefixed with #."),
            new FieldSpec("multiplier", Kind.NUMBER, false)
                .def(1.0).doc("Factor applied to the damage; 0.5 halves, 2.0 doubles (default 1.0)."),
            new FieldSpec("target_group", Kind.STRING, false)
                .doc("Optional entity-group filter limiting which targets/attackers apply."),
            new FieldSpec("condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Only applies the multiplier while this DSL condition passes (optional)."),
            // The Apoli set/cap/floor stage trio the codec reads as
            // Optional<Float> components but the schema never declared. Config
            // .apply() runs them in this exact order AFTER the multiplier:
            //   v = amount * multiplier; if set_total → v = set_total;
            //   if max_total → v = min(v, max_total); if min_total → v = max(v, min_total)
            // so the clamps still bite a value set_total just wrote.
            new FieldSpec("set_total", Kind.NUMBER, false)
                .doc("Optional override applied AFTER the multiplier: replaces the damage with this exact value. max_total/min_total still clamp the result afterwards. Omit to keep the multiplied value."),
            new FieldSpec("max_total", Kind.NUMBER, false)
                .doc("Optional damage cap applied after multiplier and set_total (Apoli stage order: set, then cap, then floor). Omit for no cap."),
            new FieldSpec("min_total", Kind.NUMBER, false)
                .doc("Optional damage floor applied last, after multiplier, set_total and max_total. Omit for no floor.")));
        define("entity_set", EntitySetPower.class, List.of(
            new FieldSpec("name", Kind.STRING, false)
                .def("").doc("Named UUID set this power declares the player a member of; namespace it (e.g. 'mypack:kill_streak') to avoid collisions. Read/mutated by the in_set / add_to_set / remove_from_set / clear_set verbs.")));

        // ── Group B — phantom / renamed fields (schema named what the codec lacks) ─
        // For each of these the power.schema.json branch named a field the codec
        // does NOT read (a phantom), or named a real field under the wrong JSON
        // key. Register to match the codec — using the FieldSpec key-alias
        // (.boundTo) where the codec reads a component under a non-camel→snake
        // JSON key — then collapse the branch and drop the phantom field_docs.
        //   • toggle: the codec reads its `defaultValue` component from the
        //     `default` JSON key (Codec.BOOL.optionalFieldOf("default", false)),
        //     NOT `default_value` as the schema claimed; and it has NO `key`
        //     field at all (the schema's `key` enum was a phantom). The spec's
        //     JSON name is `default`, bound to the `defaultValue` component.
        //     No KEY_SPEC here, unlike active_ability: TogglePower does not
        //     override isActivePower(), so registerNativeActiveHotkeys skips it
        //     on the isActive() gate, and it does not override onActivated
        //     either, so a keypress would have nothing to run. Keybind a toggle
        //     with an active_ability whose entity_action is neoorigins:toggle.
        //   • active_ability: the codec reads its `action` component from the
        //     `entity_action` JSON key (bound), defaulting to noop → the schema's
        //     `required: [type, entity_action]` was wrong (not required). It also
        //     reads resource_cost / resource_cost_amount the schema omitted.
        //     cooldown_ticks / hunger_cost default; condition defaults to
        //     alwaysTrue. `key` is NOT on the codec but is still real: it is read
        //     out of the raw JSON by OriginsCompatPowerLoader#registerNativeActiveHotkeys,
        //     which is why KEY_SPEC belongs on this branch.
        //   • edible_item: the codec has NO item_condition / fast / meat fields
        //     (all three were schema phantoms) and DOES read consume_sound
        //     (Optional<>) which the schema omitted. Every real field defaults.
        //   • loot_pool_grant: the codec reads its `cooldownTicks` component from
        //     the `cooldown` JSON key (Codec.INT.optionalFieldOf("cooldown", 0)),
        //     bound here. grant_id / loot_table are bare fieldOf → required=true
        //     (matching the schema's required list); rolls / bonus_rolls / active
        //     default.
        define("toggle", TogglePower.class, List.of(
            new FieldSpec("default", Kind.BOOLEAN, false).boundTo("defaultValue")
                .def(false).doc("Initial boolean value before the toggle is first flipped (default false). 'true' declares 'on until flipped off' without a GAINED hook.")));
        define("active_ability", ActiveAbilityPower.class, List.of(
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(60).range(0.0, null).doc("Cooldown between uses in ticks (20 = 1s); default 60. Ignored when cooldown_resource is set."),
            new FieldSpec("cooldown_resource", Kind.STRING, false)
                .def("").doc("Optional variable/resource power id whose live value (in ticks) is used as the cooldown length on each activation, overriding cooldown_ticks; empty = fixed cooldown. Pair with a neoorigins:variable counter to make cooldowns scriptable."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Food/exhaustion points consumed per successful activation; default 0."),
            new FieldSpec("resource_cost", Kind.STRING, false)
                .def("").doc("Optional resource power id whose value is spent on activation; empty = no resource cost."),
            new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
                .def(0).doc("Amount of the resource_cost resource consumed per activation; default 0."),
            new FieldSpec("entity_action", Kind.REF, false).boundTo("action").ref("action.schema.json")
                .doc("EntityAction tree executed on the player when the keybind fires (defaults to noop)."),
            new FieldSpec("condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Optional DSL condition gating the ability; it only fires while this passes (default always)."),
            new FieldSpec("fail_action", Kind.REF, false).ref("action.schema.json")
                .doc("Optional EntityAction run when an activation attempt is blocked by `condition` — e.g. an execute_command tellraw telling the player why. Not fired on cooldown or hunger/resource-cost aborts. The blocked attempt never consumes the cooldown."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC,
            KEY_SPEC));
        define("edible_item", EdibleItemPower.class, List.of(
            new FieldSpec("items", Kind.ARRAY, false)
                .itemPattern(RESOURCE_LOCATION_PATTERN)
                .doc("List of item ids that become edible (matches items OR tags)."),
            new FieldSpec("tags", Kind.ARRAY, false)
                .itemPattern(RESOURCE_LOCATION_PATTERN)
                .doc("List of item-tag ids that become edible (matches items OR tags)."),
            // Array of fixed-shape objects: `children` on an ARRAY declares ONE
            // ELEMENT's shape (EdibleItemPower.Tier), so the schema validates each
            // entry and both editors render a repeatable sub-form rather than a
            // raw-JSON box. The per-key prose moves onto the children; the field
            // doc keeps only what the structure cannot state — match order and the
            // fallback rule.
            new FieldSpec("tiers", Kind.ARRAY, false)
                .children(
                    new FieldSpec("items", Kind.ARRAY, false)
                        .itemPattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Item ids this band claims. Also makes them edible, so a tier can add items the top-level lists never mention."),
                    new FieldSpec("tags", Kind.ARRAY, false)
                        .itemPattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Item-tag ids this band claims. Also makes them edible, so a tier can add tags the top-level lists never mention."),
                    new FieldSpec("nutrition", Kind.INTEGER, true)
                        .range(0.0, null)
                        .doc("Hunger points restored by an item in this band."),
                    new FieldSpec("saturation", Kind.NUMBER, false)
                        .doc("Saturation modifier for this band; omit to inherit the power's own saturation."))
                .doc("Optional value bands inside this edible set. The first tier whose "
                    + "items/tags claim the stack wins; anything unmatched uses the power's own "
                    + "nutrition/saturation. Use this to make a nugget worth less than an ingot "
                    + "and a storage block worth more."),
            new FieldSpec("nutrition", Kind.INTEGER, false)
                .def(4).range(0.0, null).doc("Hunger points restored when consumed (default 4). Fallback for items no tier claims."),
            new FieldSpec("saturation", Kind.NUMBER, false)
                .def(0.3).doc("Saturation modifier applied on consumption (default 0.3). Vanilla computes the saturation gain as nutrition * modifier * 2, so scaling nutrition per tier already scales saturation with it."),
            new FieldSpec("always_edible", Kind.BOOLEAN, false)
                .def(true).doc("If true the item can be eaten even at full hunger (default true)."),
            new FieldSpec("consume_sound", Kind.STRING, false)
                .doc("Optional sound-event id played on consumption; omit to use the default eat sound.")));
        define("loot_pool_grant", LootPoolGrantPower.class, List.of(
            new FieldSpec("grant_id", Kind.STRING, true)
                .doc("Unique id tracked so the bundle is granted only once per player. Dedups the whole pool, not individual rolled stacks. Shares the starting_equipment grant attachment so a /neoorigins reset clears both."),
            new FieldSpec("loot_table", Kind.STRING, true)
                .doc("ResourceLocation of the vanilla loot table to roll on activation (e.g. 'neoorigins:rewards/wood_starter'). Reuses the full vanilla loot infrastructure (weighted entries, conditions, functions, modifiers).")
                .pattern(RESOURCE_LOCATION_PATTERN),
            new FieldSpec("rolls", Kind.INTEGER, false)
                .def(1).range(0.0, null).doc("Number of times the table is rolled per activation; default 1. Combined with bonus_rolls; if both are zero the harness lints the power as a no-op."),
            new FieldSpec("bonus_rolls", Kind.INTEGER, false)
                .def(0).range(0.0, null).doc("Extra rolls added to `rolls` per activation; default 0. Mirrors vanilla loot-pool naming."),
            new FieldSpec("active", Kind.STRING, false)
                .def("").doc("Optional display-only translation key advertising which keybind slot the power expects (e.g. 'key.use_skill_1'). Actual dispatch is via the skill-slot system."),
            new FieldSpec("cooldown", Kind.INTEGER, false).boundTo("cooldownTicks")
                .def(0).range(0.0, null).doc("Cooldown in ticks between activations (20 = 1s); default 0."),
            COOLDOWN_ICON_SPEC,
            COOLDOWN_COUNTDOWN_SPEC,
            ALWAYS_SHOW_ICON_SPEC));

        // starting_equipment used to be one of the two branches PowerSchemaGenerator
        // spliced verbatim out of the committed schema, on the grounds that its shape
        // was unrepresentable. It is not: nothing here needs a shaped `oneOf` arm or
        // minItems/maxItems, only ARRAY children (one element's shape), which
        // SchemaNodeBuilder already emits. Declaring it here means the branch is
        // generated like every other power, so docFieldTableCheck can hold the doc
        // table to it. The remaining splice is particle alone.
        //
        // The Config's `type` component is deliberately undeclared: it is the power's
        // own discriminator key, swallowed so the Config codec tolerates it in the
        // same object, and never read. Declaring it would overwrite the branch's
        // `type` const with a bare string.
        define("starting_equipment", StartingEquipmentPower.class, List.of(
            new FieldSpec("grant_id", Kind.STRING, true)
                .doc("Unique id tracked so the bundle is granted only once per player. "
                   + "Dedups the whole bundle, not individual stacks, so a /neoorigins reset "
                   + "re-grants everything."),
            // No RESOURCE_LOCATION_PATTERN on the four id fields below, unlike most
            // sibling item specs. grantOneStack feeds both item and enchantment ids
            // straight to ResourceLocation.parse, which defaults a missing namespace
            // to minecraft: — so a bare "diamond" loads fine, and the pattern (which
            // requires a colon) would flag valid input. The hand-spliced branch this
            // descriptor replaces carried no patterns either; adding them here would
            // narrow the accepted surface rather than reproduce it.
            new FieldSpec("item", Kind.STRING, false)
                .def("")
                .doc("Singular shape: the one item id granted, e.g. 'minecraft:trident'. "
                   + "Optional only when `stacks` is supplied; with neither, the grant "
                   + "logs a warning and hands out nothing."),
            new FieldSpec("count", Kind.INTEGER, false)
                .def(1).range(1.0, null)
                .doc("Singular shape: stack size for `item`; default 1."),
            new FieldSpec("enchantments", Kind.ARRAY, false)
                .children(
                    new FieldSpec("id", Kind.STRING, true)
                        .doc("Enchantment id, e.g. 'minecraft:mending'."),
                    new FieldSpec("level", Kind.INTEGER, false)
                        .def(1).range(1.0, null)
                        .doc("Enchantment level; default 1."))
                .doc("Singular shape: enchantments applied to `item`. Applied directly, so "
                   + "levels above the enchantment's own maximum are allowed."),
            new FieldSpec("legacy_tag", Kind.STRING, false)
                .def("")
                .doc("Singular shape: Apoli-style flat SNBT (Potion, Enchantments, "
                   + "display.Name and friends) translated into data components at grant "
                   + "time. Unrecognised keys land in minecraft:custom_data."),
            new FieldSpec("components", Kind.MIXED, false)
                .def("")
                .doc("SNBT string or JSON component map applied to the granted item. "
                   + "Any registered component, vanilla or modded, parsed with registry "
                   + "context at grant time."),
            new FieldSpec("stacks", Kind.ARRAY, false)
                .children(
                    new FieldSpec("item", Kind.STRING, true)
                        .doc("Item id granted for this entry."),
                    new FieldSpec("count", Kind.INTEGER, false)
                        .def(1).range(1.0, null)
                        .doc("Stack size for this entry; default 1."),
                    new FieldSpec("enchantments", Kind.ARRAY, false)
                        .children(
                            new FieldSpec("id", Kind.STRING, true)
                                .doc("Enchantment id, e.g. 'minecraft:mending'."),
                            new FieldSpec("level", Kind.INTEGER, false)
                                .def(1).range(1.0, null)
                                .doc("Enchantment level; default 1."))
                        .doc("Enchantments applied to this entry's item."),
                    new FieldSpec("legacy_tag", Kind.STRING, false)
                        .def("")
                        .doc("Flat SNBT for this entry, same meaning as the root `legacy_tag`."),
                    new FieldSpec("components", Kind.MIXED, false)
                        .def("")
                        .doc("SNBT string or JSON component map for this entry, as for the root `components`."))
                .doc("Plural shape: entries granted in array order, each mirroring the "
                   + "singular root field names. When non-empty this WINS — the root "
                   + "item/count/enchantments/legacy_tag/components are ignored entirely "
                   + "rather than added alongside.")));

        // kill_loot_drops was registered in PowerTypes and documented in
        // POWER_TYPES.md but never declared here, so its id never reached
        // PowerSchemaGenerator.buildTypeEnum() (which sources type.enum from
        // BuiltinPowers.ids()): the web validator rejected valid packs using it
        // and no editor could offer the type. The descriptor mirrors the
        // hand-rolled Codec exactly — ONE author-facing key, `drops`, read from
        // the JSON and compiled into the `rules` component (hence .boundTo).
        // Not required: the codec yields an empty rule list when `drops` is
        // absent (the power is simply inert), it never hard-fails. Each entry's
        // inner shape (entity_type / entity_tag / entity_types + item + chance +
        // count) is parsed per-element by EntityTargetSpec.CODEC + parseRule, NOT
        // by a Config component — Rule's components are (target, item, chance,
        // count), so `entity_type` resolves to nothing there. That is exactly the
        // case FieldSpec.children on an ARRAY covers: children describe the
        // ELEMENT'S AUTHOR-FACING KEYS and are not audited against the owner's
        // record, so the four keys can finally be declared instead of only being
        // described in prose. The "exactly one of the three target forms" rule is
        // the one thing the structure cannot state, so it stays in the doc.
        define("kill_loot_drops", KillLootDropsPower.class, List.of(
            new FieldSpec("drops", Kind.ARRAY, false).boundTo("rules")
                .children(
                    new FieldSpec("entity_type", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Target a single entity-type id (e.g. 'minecraft:zombie')."),
                    new FieldSpec("entity_tag", Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Target every entity type in an entity-type tag (e.g. 'minecraft:skeletons')."),
                    new FieldSpec("entity_types", Kind.ARRAY, false)
                        .itemPattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Target an explicit list of entity-type ids."),
                    new FieldSpec("item", Kind.STRING, true)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Item id to drop. An entry whose item is missing or unknown is skipped with a load-time warning."),
                    new FieldSpec("chance", Kind.NUMBER, false)
                        .def(1.0).range(0.0, 1.0)
                        .doc("Probability the drop is added, 0.0-1.0 (default 1.0)."),
                    new FieldSpec("count", Kind.INTEGER, false)
                        .def(1).range(1.0, null)
                        .doc("How many to drop; clamped to at least 1 (default 1)."))
                .doc("List of kill->drop rules layered onto the vanilla loot of mobs the holder kills. Each entry must set EXACTLY ONE target form — entity_type, entity_tag or entity_types — and entries with no valid target are skipped with a load-time warning. Empty/absent (default) = the power drops nothing. Requires the global-loot-modifier carrier files described in docs/powers/work.md (kill_loot_drops).")));

        // ── Group C — shape-mismatch (nested object/array): schema STRUCTURE drifted ─
        // For these the power.schema.json branch's nested shape (objects/arrays)
        // disagreed with the Config record. Register to the codec, then collapse
        // the branch (the structure it named was a phantom) and drop the matching
        // field_docs entries (docs now live on the spec).
        //   • restrict_armor: the codec reads a SINGLE `restrictions` component —
        //     a List<SlotRestriction{slot,item,tag}> via
        //     SlotRestriction.CODEC.listOf().optionalFieldOf("restrictions",
        //     List.of()) — so it is NOT required (empty list when absent). The old
        //     schema branch instead named four per-slot OBJECT fields
        //     (head/chest/legs/feet) that the codec never reads (phantoms); the
        //     real per-slot data lives inside each array entry's `slot` string.
        //     One ARRAY spec matches the codec; the phantom branch collapses.
        define("restrict_armor", RestrictArmorPower.class, List.of(
            new FieldSpec("restrictions", Kind.ARRAY, false)
                .doc("List of slot restrictions, each {slot, item?, tag?}: when a matching item (by id and/or #tag) is equipped in that EquipmentSlot (head/chest/legs/feet/mainhand/offhand) it is ejected back to the inventory. An entry with neither item nor tag bars the whole slot. Empty list (default) restricts nothing.")));

        //   • restrict_items: one modular gate over equipping AND using items.
        //     Hand-rolled Codec (item_condition is parsed by ItemConditionParser,
        //     not a Codec). The Config record components are item_condition (REF),
        //     slots / hands (ARRAY of enum names), prevent_equip / prevent_use /
        //     deny (BOOLEAN), and condition (Optional<EntityCondition> → REF, not
        //     required). `type` is internal plumbing (excluded by the audit).
        define("restrict_items", RestrictItemsPower.class, List.of(
            new FieldSpec("item_condition", Kind.REF, false).ref("item_condition.schema.json")
                .doc("Apoli-style item condition (id / tag / nbt / enchantment / empty, with and/or/not composition) selecting which stacks the gate matches. Omit to match every stack (allow-list with no condition permits everything; blacklist with none forbids everything)."),
            new FieldSpec("slots", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("EquipmentSlot names the equip gate applies to: mainhand, offhand, head, chest, legs, feet, body. Empty (default) = all slots."),
            new FieldSpec("hands", Kind.ARRAY, false)
                .itemPattern(TOKEN_OR_ID_PATTERN)
                .doc("InteractionHand names the use gate applies to: mainhand, offhand. Empty (default) = both hands."),
            new FieldSpec("prevent_equip", Kind.BOOLEAN, false)
                .def(false).doc("When true, equipping a matched item into a gated slot is rejected (ejected back to the inventory). Default false."),
            new FieldSpec("prevent_use", Kind.BOOLEAN, false)
                .def(false).doc("When true, USING a matched item (right-click / raise: shields, totems, bows, food, ...) in a gated hand is cancelled — including stopping a totem of undying from saving the holder. Default false."),
            new FieldSpec("deny", Kind.BOOLEAN, false)
                .def(true).doc("true (default) = blacklist: matched items are forbidden. false = allow-list: ONLY matched items are permitted for the gated action; every other item is forbidden."),
            new FieldSpec("condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Optional EntityCondition gating the whole power: the gate is inert unless it passes (default always-true).")));

        //   • modify_player_spawn: the codec reads exactly two fields — a NESTED
        //     `location` LocationCondition object (fieldOf, no default → the only
        //     hard-fail, so required=true) and a top-level `override_bed` boolean
        //     (optionalFieldOf default false → not required). The old schema branch
        //     named four flat phantoms (dimension/biome/spawn_strategy/bed_override)
        //     the codec never reads: dimension/biome live INSIDE the nested
        //     `location` object (LocationCondition's own fields), spawn_strategy
        //     doesn't exist, and the bool is keyed `override_bed`, not
        //     `bed_override`. The branch collapses onto these two specs.
        define("modify_player_spawn", ModifyPlayerSpawnPower.class, List.of(
            new FieldSpec("location", Kind.OBJECT, true)
                .doc("Nested LocationCondition object resolving the respawn target (its own dimension/biome/biome_tag/biomes/structure/structure_tag/etc. fields). Required — the power has no respawn target without it.")
                .children(locationConditionChildren()),
            new FieldSpec("override_bed", Kind.BOOLEAN, false)
                .def(false).doc("When true also overrides the player's bed/respawn-anchor spawn point, not just the post-death respawn position (default false).")));

        //   • persistent_effect: a hand-rolled Codec whose Config record carries
        //     only FOUR user-facing components — effects (List<EffectSpec>, built
        //     from the `effects` array OR a single root-level effect shorthand;
        //     empty when absent → not required), condition (EntityCondition,
        //     defaults alwaysTrue → REF, not required), toggleable (bool default
        //     true) and defaultOff→`default_off` (bool default false). The old
        //     schema branch ALSO listed effect/amplifier/show_icon/show_particles
        //     /ambient (root-level shorthand + cascade-override hooks the codec
        //     folds INTO each EffectSpec, NOT separate Config components) and a
        //     `duration` field the codec never reads (phantom — effects apply at
        //     INFINITE_DURATION). Those non-components can't be FieldSpecs (the
        //     drift audit resolves each spec name to a record component), so the
        //     spec is the four real components plus the `enabled` kill switch,
        //     which the codec reads straight off the raw JsonObject and never
        //     lifts into a component — hence readBy. The branch collapses. (This
        //     also moves SchemaFormCheck's hardcoded structured sample off
        //     persistent_effect onto the still-branched `particle`.)
        define("persistent_effect", PersistentEffectPower.class, List.of(
            new FieldSpec("effects", Kind.ARRAY, false)
                .doc("List of effect entries, each {effect|id, amplifier?, ambient?, show_particles?, show_icon?}, applied at INFINITE_DURATION while active. A single effect may instead be authored as the root-level shorthand (effect/amplifier/... at the power root); root-level ambient/show_particles/show_icon/amplifier also cascade as defaults onto every entry that omits them. Empty list = no effect."),
            new FieldSpec("condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Optional EntityCondition gating the effects: they apply only while it passes and are cleared the moment it stops (default always-true)."),
            new FieldSpec("toggleable", Kind.BOOLEAN, false)
                .def(true).doc("When true the power binds a keybind that flips the effects on/off; off clears them (default true)."),
            new FieldSpec("default_off", Kind.BOOLEAN, false)
                .def(false).doc("Toggleable powers only: when true the effects START disabled so the player must opt in via the keybind (default false)."),
            // Root-level shorthand the codec reads off the raw JSON; see amplifier below.
            new FieldSpec("effect", Kind.STRING, false)
                .readBy("com.cyberday1.neoorigins.power.builtin.PersistentEffectPower#decode")
                .doc("Single-effect shorthand: a mob-effect id (e.g. 'minecraft:speed') applied as if it were a one-entry `effects` list. Read only when `effects` is absent. `id` is accepted as a synonym."),
            // readBy, not a component: the codec reads this off the raw JSON root
            // and folds it into the first EffectSpec, so nothing lifts it.
            //
            // Deliberately NOT described as a cascade, unlike its three neighbours.
            // ambient/show_particles/show_icon are read at the root and passed into
            // parseSpec as fallbacks for entries that omit them; `amplifier` is not
            // — parseSpec defaults it to 0 locally, and the root value is applied
            // afterwards to specs.get(0) alone, overwriting whatever that entry set.
            new FieldSpec("amplifier", Kind.INTEGER, false)
                .readBy("com.cyberday1.neoorigins.power.builtin.PersistentEffectPower#decode")
                .doc("Effect level minus one (0 = level I, 1 = level II) for the root-level "
                   + "single-effect shorthand; default 0. With an `effects` array present it "
                   + "instead overrides the FIRST entry's amplifier — winning even over an "
                   + "amplifier that entry sets itself, and leaving later entries untouched. "
                   + "It does not cascade the way root ambient/show_particles/show_icon do. "
                   + "That asymmetry is deliberate: it is the hook power_overrides uses to "
                   + "retune one effect's strength without rewriting the array."),
            new FieldSpec("ambient", Kind.BOOLEAN, false)
                .def(true)
                .readBy("com.cyberday1.neoorigins.power.builtin.PersistentEffectPower#decode")
                .doc("When true the effect renders as ambient (faint beacon-style particles); default true. Cascades onto `effects` entries that omit it."),
            new FieldSpec("show_particles", Kind.BOOLEAN, false)
                .def(false)
                .readBy("com.cyberday1.neoorigins.power.builtin.PersistentEffectPower#decode")
                .doc("When false the effect's swirling particles are suppressed; default false. Cascades onto `effects` entries that omit it."),
            new FieldSpec("show_icon", Kind.BOOLEAN, false)
                .def(true)
                .readBy("com.cyberday1.neoorigins.power.builtin.PersistentEffectPower#decode")
                .doc("When false the effect's HUD status icon is hidden; default true. Cascades onto `effects` entries that omit it."),
            ENABLED_SPEC_JSON_READ, TOGGLE_ICON_SPEC, ALWAYS_SHOW_ICON_SPEC));

        // effect_immunity lives in the compat package (com.cyberday1.neoorigins.compat),
        // not power.builtin, so SchemaFormCheck's power.builtin class-scan never flagged
        // it — it was registered in PowerTypes but missing here. Flat codec
        // (Codec.STRING.listOf optionalFieldOf "effects" default [] + BOOL "inverted"
        // default false), so it registers cleanly as ARRAY + BOOLEAN fields.
        define("effect_immunity", EffectImmunityPower.class, List.of(
            new FieldSpec("effects", Kind.ARRAY, false)
                .doc("Mob effect IDs (e.g. minecraft:poison) whose application to the player is cancelled. Empty list = no immunity (unless inverted)."),
            new FieldSpec("inverted", Kind.BOOLEAN, false)
                .def(false)
                .doc("When true, the list becomes an exception list: immune to every effect EXCEPT those listed. true with an empty list = immune to all effects.")));

        // invisibility: native replacement for the old compat status_effect rewrite,
        // carrying Apoli's render_armor field the rewrite used to drop. Single boolean
        // component (render_armor, default true) — registers as one BOOLEAN field.
        define("invisibility", InvisibilityPower.class, List.of(
            new FieldSpec("render_armor", Kind.BOOLEAN, false)
                .def(true).doc("When true (default) the player turns invisible but worn armor stays visible (vanilla behaviour). When false, worn armor is also hidden client-side for true invisibility. The base invisibility rides the vanilla invisibility effect, so it is gated by the power's top-level condition like any passive.")));

        // ── Group D — key-alias batch 2 (condition_passive / prevent_death) ──────
        // Both hand-rolled codecs read their `EntityAction action` component from
        // the `entity_action` JSON key (ConditionPassivePower / PreventDeathPower
        // .Config.CODEC.decode read `obj.getAsJsonObject("entity_action")` into
        // `action`), the exact key-alias action_on_event already exercises — so the
        // spec keeps the author-facing JSON name `entity_action` and `.boundTo`s it
        // to the `action` component. Required-ness is read straight off each codec:
        // every other field defaults, so nothing hard-fails on absence (required=
        // false throughout).
        //   • condition_passive: the codec reads interval (default 20), condition
        //     (default alwaysTrue), entity_action→action (default noop) and
        //     else_action→elseAction (default noop). else_action already camel→
        //     snakes to its component, so only entity_action needs the alias. The
        //     old schema branch named `interval_ticks` — a PHANTOM the codec never
        //     reads (only `interval`) — and omitted `else_action` entirely; both
        //     corrected here. The power.schema.json branch + field_docs entry
        //     collapse onto this spec (the power still deserializes via its own
        //     Codec<Config>, untouched). The opt-in toggle pair (toggleable /
        //     default_off, both default false in the codec) is specced here so
        //     generatePowerSchema emits it — it used to be a hand edit dropped
        //     on every regen. The `enabled` component is specced too: it is the
        //     authored kill switch power_overrides injects, not runtime toggle
        //     state as an earlier note here claimed, so leaving it unspecced hid
        //     the switch from the schema and all three editors (and left a
        //     standing un-specced-component WARN).
        define("condition_passive", ConditionPassivePower.class, List.of(
            new FieldSpec("interval", Kind.INTEGER, false)
                .def(20).range(1.0, null)
                .doc("Ticks between condition checks (min 1; default 20 = 1s)."),
            new FieldSpec("condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Optional EntityCondition gating the action: entity_action runs each interval only while it passes; else_action runs while it does not (default always-true)."),
            new FieldSpec("entity_action", Kind.REF, false).boundTo("action").ref("action.schema.json")
                .doc("EntityAction run on the player each interval while the condition passes (defaults to noop)."),
            new FieldSpec("else_action", Kind.REF, false).ref("action.schema.json")
                .doc("EntityAction run on the player each interval while the condition does NOT pass (defaults to noop)."),
            new FieldSpec("toggleable", Kind.BOOLEAN, false)
                .def(false)
                .doc("When true the power binds a keybind that flips its periodic action on/off; while off the interval action never runs (default false — condition_passive powers are passive unless opted in)."),
            new FieldSpec("default_off", Kind.BOOLEAN, false)
                .def(false)
                .doc("Toggleable powers only: when true the power STARTS disabled so the player must opt in via the keybind (default false)."),
            ENABLED_SPEC, TOGGLE_ICON_SPEC, ALWAYS_SHOW_ICON_SPEC));

        //   • effect_over_time: sustained aura type, one entity_action tree pulsed
        //     on an interval behind an `activation` selector. passive (default) =
        //     always-on; with toggleable:true it gains an on/off keybind and starts
        //     ON. active = keybind-toggled, starts OFF ("toggle" is an accepted
        //     alias for active). Any mode may carry a per-pulse upkeep: toggleable
        //     auras switch off when they can't pay, plain passives skip the pulse. The codec
        //     reads entity_action under the `entity_action` JSON key (bound to the
        //     `action` component), defaulting to noop; condition defaults to
        //     always-true. Every field defaults — nothing required. One-shot
        //     cooldown abilities belong on active_ability, not here.
        define("effect_over_time", EffectOverTimePower.class, List.of(
            new FieldSpec("activation", Kind.STRING, false)
                .def("passive").options("passive", "active")
                .doc("Aura mode (default passive). 'passive' pulses entity_action every interval while granted (add toggleable:true for an on/off keybind). 'active' binds a keybind that toggles the aura on/off and starts off. Either mode may pay an upkeep (hunger_cost/resource_cost) each pulse: a toggleable aura that can't pay switches itself off, a plain passive one skips the pulse. ('toggle' is accepted as an alias for active.)"),
            new FieldSpec("toggleable", Kind.BOOLEAN, false)
                .def(false)
                .doc("Passive mode only: when true the aura gains an on/off keybind and starts ON by default. Active auras are always toggleable and start OFF; this flag is ignored for them. Default false (plain always-on passive)."),
            new FieldSpec("interval", Kind.INTEGER, false)
                .def(20).range(1.0, null)
                .doc("Ticks between aura pulses, and so between upkeep charges (min 1; default 20 = 1s)."),
            new FieldSpec("condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Optional EntityCondition gate: entity_action pulses each interval only while it passes; else_action runs while it does not (default always-true). Upkeep is charged regardless of this condition; use upkeep_condition to gate the cost."),
            new FieldSpec("entity_action", Kind.REF, false).boundTo("action").ref("action.schema.json")
                .doc("EntityAction tree pulsed on the player each interval — typically an origins:area_of_effect applying damage/effects to nearby entities. Inside an area_of_effect, spawn_particles/apply_effect/damage/heal/clear_effect now run on each AFFECTED entity, so you can paint custom particles (and remove a potion's default ones via apply_effect show_particles:false) on everyone the aura touches (defaults to noop)."),
            new FieldSpec("else_action", Kind.REF, false).ref("action.schema.json")
                .doc("EntityAction pulsed on the player each interval while the condition does NOT pass (defaults to noop)."),
            new FieldSpec("hunger_cost", Kind.INTEGER, false)
                .def(0).range(0.0, null)
                .doc("Upkeep: food points drained each pulse. A toggleable aura (active, or passive with toggleable:true) switches itself off when the holder can't pay; a plain passive aura skips that pulse. Default 0 = free."),
            new FieldSpec("resource_cost", Kind.STRING, false)
                .def("").doc("Upkeep: optional resource power id drained each pulse, in any mode; empty = no resource upkeep. Charged as hunger instead when resource bars are globally disabled."),
            new FieldSpec("resource_cost_amount", Kind.INTEGER, false)
                .def(0).doc("Upkeep: amount of the resource_cost resource drained each pulse; default 0. Nothing is deducted unless the whole cost (this plus hunger_cost) can be paid."),
            new FieldSpec("upkeep_condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Optional EntityCondition: upkeep is charged only on pulses where it passes (default always-true). A pulse whose upkeep is waived still runs."),
            new FieldSpec("default_off", Kind.BOOLEAN, false)
                .doc("Override the initial on/off state of a toggleable aura. By default an active aura starts OFF (opt-in) and a toggleable passive starts ON; set this to force either. Ignored for plain (non-toggleable) passive auras."),
            COOLDOWN_ICON_SPEC, ALWAYS_SHOW_ICON_SPEC));

        //   • prevent_death: NO schema branch (already on the permissive fallback),
        //     so this is a pure register-to-codec + field_docs collapse. The codec
        //     reads damage_types (Optional<String>), invert (default false),
        //     set_health (default 1.0, clamped min 1), cooldown_ticks (default 0),
        //     entity_action→action (default noop) and condition (Optional<
        //     EntityCondition>). _power_id→powerId is injected internal plumbing
        //     (audit INTERNAL), not authored. Only entity_action needs the alias;
        //     every other JSON key already camel→snakes to its component. Nothing
        //     required.
        define("prevent_death", PreventDeathPower.class, List.of(
            new FieldSpec("damage_types", Kind.STRING, false)
                .doc("Comma-separated damage-type filter (msgIds, registry keys, or #tags); only matching killing blows are prevented. Omit to prevent every lethal hit."),
            new FieldSpec("invert", Kind.BOOLEAN, false)
                .def(false).doc("When true treat damage_types as a blacklist: prevent all deaths EXCEPT the listed types. Meaningless (ignored) without damage_types. Default false."),
            new FieldSpec("set_health", Kind.NUMBER, false)
                .def(1.0).range(1.0, null)
                .doc("Health the player is left at after a save; clamped to at least 1 so they don't re-die next tick (default 1.0)."),
            new FieldSpec("cooldown_ticks", Kind.INTEGER, false)
                .def(0).range(0.0, null)
                .doc("Ticks the power goes inert after a save (20 = 1s); default 0 = no cooldown (Origins behaviour, every lethal hit saved)."),
            new FieldSpec("entity_action", Kind.REF, false).boundTo("action").ref("action.schema.json")
                .doc("Optional EntityAction run on the player each time a lethal hit is prevented (defaults to noop)."),
            new FieldSpec("condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Optional EntityCondition gating the save: the power only prevents death while it passes (default always-true).")));
        define("prevent_item_damage", PreventItemDamagePower.class, List.of(
            new FieldSpec("items", Kind.ARRAY, false)
                .itemPattern(ID_OR_TAG_PATTERN)
                .doc("Item ids or #tags spared from durability loss; empty list (default) protects every damageable item the holder uses.")));
        define("attract_mobs", AttractMobsPower.class, List.of(
            new FieldSpec("radius", Kind.NUMBER, false)
                .def(8.0).range(0.0, null)
                .doc("Blocks around the holder within which mobs are pulled in (default 8)."),
            new FieldSpec("speed", Kind.NUMBER, false)
                .def(1.0).range(0.0, null)
                .doc("Movement-speed multiplier mobs path toward the holder at (default 1.0)."),
            new FieldSpec("entity_types", Kind.ARRAY, false)
                .itemPattern(RESOURCE_LOCATION_PATTERN)
                .doc("Entity ids or #tags drawn in; empty (default) pulls only animals (the vanilla follows-food set)."),
            new FieldSpec("entity_blacklist", Kind.ARRAY, false)
                .itemPattern(RESOURCE_LOCATION_PATTERN)
                .doc("Entity ids or #tags excluded from attraction even when entity_types (or the animal default) would select them.")));

        // ── Group E — reflection-fallback enum + condition doc adds ──────────────
        //   • tick_action: NO schema branch (permissive fallback). The codec reads
        //     interval (default 20) and action_type→actionType. action_type is a
        //     real Java ActionType enum, so the reflection extractor already sees
        //     it as ENUM — but with UPPERCASE constant names (TELEPORT_ON_DAMAGE/
        //     NONE), whereas the codec's xmap serializes LOWERCASE tokens. The spec
        //     declares the correct lowercase vocabulary directly, and an EnumHints
        //     `*|action_type` entry pins the same tokens for the reflection path the
        //     editor still uses for any not-yet-registered enum. field_docs entry
        //     collapses onto the spec. type is internal.
        define("tick_action", TickActionPower.class, List.of(
            new FieldSpec("interval", Kind.INTEGER, false)
                .def(20).range(1.0, null)
                .doc("Interval in ticks, parsed but inert: tick_action dispatches nothing on it (default 20). condition_passive takes the same interval field and does run."),
            new FieldSpec("action_type", Kind.ENUM, false)
                .options("teleport_on_damage", "none").def("none")
                .doc("Action name, parsed but inert: nothing is dispatched, teleport_on_damage included (default none). Use condition_passive's entity_action instead.")));

        //   • conditional: NO schema branch (permissive fallback). The codec reads
        //     condition (a Condition enum: climbing/in_water/on_ground/always,
        //     default always) and inner_power→innerPower (ResourceLocation.fieldOf,
        //     NO default → the only hard-fail, so required=true). condition gets a
        //     spec doc (the existing field_docs only documented inner_power, leaning
        //     on the `*` wildcard for condition); both move onto the spec and the
        //     field_docs entry collapses. type is internal.
        define("conditional", ConditionalPower.class, List.of(
            new FieldSpec("condition", Kind.ENUM, false)
                .options("climbing", "in_water", "on_ground", "always").def("always")
                .doc("Built-in player-state gate the inner power is active under: climbing, in_water, on_ground, or always (default always). Unknown values fall back to always."),
            new FieldSpec("inner_power", Kind.STRING, true)
                .doc("Required resource id of another power that is only active while this condition holds (e.g. 'neoorigins:flight').")));

        //   • prevent_action: HAS a schema branch (collapsed here). The codec reads
        //     action (Action enum, REQUIRED — fieldOf, no default → hard-fails on
        //     absence), active_when (ActiveWhen enum, default always), and the four
        //     ARMOR_EQUIP per-slot booleans head/chest/legs/feet (each default
        //     false). type is the internal discriminator (omitted). Both enums
        //     serialize LOWERCASE (their xmaps .toLowerCase on write) but DECODE
        //     case-insensitively (.toUpperCase on read), so both cases are declared
        //     via caseTolerantOptions — lowercase first because that is what the
        //     codec writes back and what the editors should offer, uppercase after
        //     because the schema branch listed UPPERCASE tokens for years and both
        //     this mod's own powers and packs written against those docs still use
        //     them. The old branch also listed only 8 of the 13 Action constants (it
        //     dropped eye_damage, water_damage, sleep, elytra, none); the full set is
        //     declared here. Unknown action/active_when tokens fall back to
        //     none/always respectively at decode. field_docs entry collapses onto the
        //     spec.
        define("prevent_action", PreventActionPower.class, List.of(
            new FieldSpec("action", Kind.ENUM, true)
                .options(caseTolerantOptions("fall_damage", "fire", "drown", "freeze", "sprint_food",
                         "armor_equip", "chestplate_equip", "eye_damage", "water_damage",
                         "swim", "sleep", "elytra", "none"))
                .doc("Required. The action this power blocks: fall_damage, fire, drown, freeze, sprint_food, armor_equip (per-slot via head/chest/legs/feet), chestplate_equip (legacy alias = armor_equip chest), eye_damage, water_damage, swim, sleep, elytra, or none. Case-insensitive, so the SCREAMING_CASE spelling is equally valid; lowercase is canonical and is what the mod writes back out. A value outside this list silently falls back to none, which disables the power, so the editors reject it rather than let it through."),
            new FieldSpec("active_when", Kind.ENUM, false)
                .options(caseTolerantOptions("always", "not_sneaking", "sneaking", "not_on_ground", "on_ground"))
                .def("always")
                .doc("Player-state gate the prevention applies under: always, not_sneaking, sneaking, not_on_ground, or on_ground (default always). E.g. not_sneaking lets a crouching Avian still take fall damage. Case-insensitive, with lowercase canonical. A value outside this list silently falls back to always, so the editors reject it rather than let it through."),
            new FieldSpec("head", Kind.BOOLEAN, false)
                .def(false)
                .doc("ARMOR_EQUIP only: when true, block equipping items in the helmet slot. Ignored for other actions (default false)."),
            new FieldSpec("chest", Kind.BOOLEAN, false)
                .def(false)
                .doc("ARMOR_EQUIP only: when true, block equipping items in the chestplate slot. Ignored for other actions (default false)."),
            new FieldSpec("legs", Kind.BOOLEAN, false)
                .def(false)
                .doc("ARMOR_EQUIP only: when true, block equipping items in the leggings slot. Ignored for other actions (default false)."),
            new FieldSpec("feet", Kind.BOOLEAN, false)
                .def(false)
                .doc("ARMOR_EQUIP only: when true, block equipping items in the boots slot. Ignored for other actions (default false).")));

        // prevent_entity_render mirrors Apoli's power of the same name: the holder
        // does not see entities matching `entity_condition`, which is the power's
        // only author-facing field.
        // The condition is written in the ordinary Apoli condition vocabulary, so
        // it refs condition.schema.json; what narrows it is the evaluation target
        // (an arbitrary entity, not the holder), which the doc string spells out.
        define("entity_glow", EntityGlowPower.class, List.of(
            new FieldSpec("entity_condition", Kind.REF, false).ref("condition.schema.json").boundTo("selection")
                .doc("Condition evaluated against each nearby LIVING entity: every one that satisfies it is drawn with the glowing outline for the holder only. Omit it to outline every living entity. Takes the same entity-general verbs as prevent_entity_render's entity_condition."),
            new FieldSpec("bientity_condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Optional pair condition with the holder as actor and the candidate entity as target; both conditions must pass. Pair verbs: can_see, distance, constant, target_condition/actor_condition, and and/or/not over those."),
            new FieldSpec("use_teams", Kind.BOOLEAN, false)
                .def(true).doc("If true, an entity on a coloured team is outlined in its team colour (default true)."),
            new FieldSpec("red", Kind.NUMBER, false).def(1.0).doc("Outline red channel, 0.0 to 1.0, used when the team colour does not apply (default 1.0)."),
            new FieldSpec("green", Kind.NUMBER, false).def(1.0).doc("Outline green channel, 0.0 to 1.0 (default 1.0)."),
            new FieldSpec("blue", Kind.NUMBER, false).def(1.0).doc("Outline blue channel, 0.0 to 1.0 (default 1.0).")));
        define("prevent_entity_render", PreventEntityRenderPower.class, List.of(
            new FieldSpec("bientity_condition", Kind.REF, false).ref("condition.schema.json").boundTo("pair")
                .doc("Filters targets relative to the holder. Type and NBT checks can also select projectiles."),
            new FieldSpec("entity_condition", Kind.REF, false).ref("condition.schema.json")
                .doc("Condition evaluated against each nearby LIVING entity: every one that satisfies it becomes invisible to the holder. Only living entities are candidates, so boats, minecarts, item frames, dropped items and projectiles are never hidden. Omit it to hide every living entity. An array is read as its members AND-combined. Because it is tested against an arbitrary entity rather than the holder, only entity-general verbs apply — entity_type, in_tag, target_group, living, on_fire, health, relative_health, status_effect/has_effect, nbt, in_block_anywhere, constant, and and/or/not over those. A condition using any other verb still loads, but warns and hides nothing rather than hiding everything.")));

        // ── neoorigins:resource — registered via nested-object (children) support ─
        // Its Codec reads a NESTED `hud_render` JSON object — { label, color,
        // should_render } — whose values are stored on the FLATTENED Config
        // components label/color/hidden. A VIRTUAL OBJECT wrapper (no backing
        // component of its own) carries those three as children, each .boundTo
        // its flat component (should_render→hidden, stored INVERTED). See
        // FieldSpec.virtualObject and the drift-audit "virtual wrapper" path.
        define("resource", ResourcePower.class, List.of(
            new FieldSpec("min", Kind.INTEGER, false).def(0).doc("Lower bound of the resource bar."),
            new FieldSpec("max", Kind.INTEGER, false).def(100).doc("Upper bound of the resource bar."),
            new FieldSpec("start_value", Kind.INTEGER, false).doc("Initial value on grant; defaults to max."),
            new FieldSpec("regen_rate", Kind.INTEGER, false).def(0).doc("Amount added each regen interval (0 = no regen)."),
            new FieldSpec("regen_interval", Kind.INTEGER, false).def(20).range(1.0, null).doc("Ticks between regen applications (min 1)."),
            new FieldSpec("regen_condition", Kind.REF, false).ref("condition.schema.json").doc("Optional EntityCondition gating regen; defaults always-true."),
            new FieldSpec("min_action", Kind.REF, false).ref("action.schema.json").doc("Optional EntityAction fired when the value reaches min."),
            new FieldSpec("max_action", Kind.REF, false).ref("action.schema.json").doc("Optional EntityAction fired when the value reaches max."),
            new FieldSpec("hidden", Kind.BOOLEAN, false).def(false).doc("When true, hides the power from the origin menu and the bar from the HUD (mechanics still apply). Set hud_render.should_render to true to keep the bar on the HUD while the menu row stays hidden."),
            new FieldSpec("backing", Kind.STRING, false).def("")
                .doc("Optional external pool that backs this bar's value instead of the internal store: the id of a registered backing. Built in: `irons_spellbooks:mana`, the player's Iron's Spells mana pool, where all writes ADD a delta (additive-only: absolute set_resource / operation:\"set\" are ignored). Other mods can register more through NeoOriginsAPI.registerResourceBacking. The bar runs from 0 to the backing's live max, falling back to the declared max while it cannot be read, and max_action fires at that live max. A backing registered as a per-bar factory receives this bar's min, max and start_value and can apply them itself; other backings ignore them. If the backing is unavailable (its mod is missing) the bar reads empty and writes no-op; an id no mod registers leaves the bar internally stored. Empty = internally stored (default)."),
            new FieldSpec("hud_render", Kind.OBJECT, false).virtualObject(
                new FieldSpec("label", Kind.STRING, false).boundTo("label").def("Resource").doc("Bar label shown on the HUD: a translation key is shown translated, other text as written."),
                new FieldSpec("color", Kind.STRING, false).boundTo("color").pattern(HEX_COLOR_PATTERN).def("#55AAFF").doc("Bar color, as #RRGGBB or #AARRGGBB hex, e.g. #55AAFF; any other value falls back to #55AAFF. With animated set, the fill shown when the style is not loaded."),
                new FieldSpec("should_render", Kind.BOOLEAN, false).boundTo("hidden").def(true).doc("When false, hides the bar. When set to true, shows the bar even if the power is hidden, so a resource can stay out of the origin menu and still have a HUD bar. Left unset, the bar follows hidden (stored inverted as hidden)."),
                new FieldSpec("animated", Kind.STRING, false).boundTo("animated").pattern(RESOURCE_LOCATION_PATTERN).def("").doc("Bar style (FX preset id): neoorigins:fire, water, wind, earth, soul, void or sculk for a scrolling themed fill, or neoorigins:tinted for a grey fill colored by tint (or by color when tint is empty). Empty = flat color fill."),
                new FieldSpec("tint", Kind.STRING, false).boundTo("tint").pattern(HEX_COLOR_PATTERN).def("").doc("Optional hex tint (#RRGGBB or #AARRGGBB, alpha ignored; any other value falls back to #55AAFF) multiplied over the bar style's art, e.g. #FF8800. Empty = untinted, except neoorigins:tinted, which then uses color."),
                new FieldSpec("tint_end", Kind.STRING, false).boundTo("tintEnd").pattern(HEX_COLOR_PATTERN).def("").doc("Optional second hex color for a style that does not scroll, such as neoorigins:tinted: the fill shades from tint (or color, on neoorigins:tinted) at the left edge of the bar to tint_end at the right. Ignored on a scrolling style. Empty = one flat tint."),
                new FieldSpec("always_render", Kind.BOOLEAN, false).boundTo("alwaysShow").def(false).doc("When true, keeps the bar on-screen even at full value (the HUD hides full bars by default)."),
                new FieldSpec("dynamic", Kind.BOOLEAN, false).boundTo("dynamic").def(false).doc("When true, stacks this bar above the non-dynamic ones in the default HUD column."),
                new FieldSpec("text_color", Kind.STRING, false).boundTo("textColor").pattern(HEX_COLOR_PATTERN).def("#CCCCCC").doc("Colour of the bar's label and value readout, as #RRGGBB or #AARRGGBB hex; any other value falls back to #CCCCCC (the default light grey)."),
                new FieldSpec("text_outline", Kind.BOOLEAN, false).boundTo("textOutline").def(false).doc("When true, draws a 1px dark outline around the label and value readout so they read on any background."),
                new FieldSpec("inverted", Kind.BOOLEAN, false).boundTo("inverted").def(false).doc("When true, the fill is drawn reversed, as Apoli does: empty at max, full at min. The value, readout and hide-when-full rule still follow the real value."))
                .doc("Nested HUD-render block; its keys map to flat label/color/hidden/animated/tint/tintEnd/alwaysShow/dynamic/textColor/textOutline/inverted components.")));

        // ── neoorigins:variable — an always-hidden integer counter ("local variable") ─
        // Same stored keyspace as resource (keyed by its own power id) so it is
        // read by the `resource` condition and written by `change_resource` /
        // `set_resource` with no extra wiring — but with no HUD, no regen, and no
        // per-tick cost. `start` doubles as the value reads fall back to before
        // the first write. Declare more than one (one power each) and list them
        // first in an origin's powers to have them "at the start of the stack".
        define("variable", com.cyberday1.neoorigins.power.builtin.VariablePower.class, List.of(
            new FieldSpec("start", Kind.INTEGER, false).def(0)
                .doc("Initial counter value seeded on grant; also the value reads fall back to before the first write. Default 0."),
            new FieldSpec("min", Kind.INTEGER, false)
                .doc("Lower clamp applied to additive (change_resource) writes; omit for an unbounded counter."),
            new FieldSpec("max", Kind.INTEGER, false)
                .doc("Upper clamp applied to additive (change_resource) writes; omit for an unbounded counter.")));
    }

    /** Descriptor for the given canonical {@code "neoorigins:<type>"} id, or {@code null}. */
    public static PowerSpec get(String canonicalType) {
        return BY_KEY.get(canonicalType);
    }

    /** Descriptor for the given power id, or {@code null} if not registered here. */
    public static PowerSpec get(ResourceLocation id) {
        return DESCRIPTORS.get(id);
    }

    /** True when a field-spec descriptor exists for {@code id}. */
    public static boolean isRegistered(ResourceLocation id) {
        return DESCRIPTORS.containsKey(id);
    }

    /**
     * Declared {@link FieldSpec}s for {@code id}, or {@code null} when no
     * descriptor is registered. A registered marker-only power returns an
     * empty list (distinct from {@code null} = "not declared here, fall back").
     */
    public static List<FieldSpec> fieldsFor(ResourceLocation id) {
        PowerSpec s = DESCRIPTORS.get(id);
        return s == null ? null : s.fields();
    }

    /** {@link FieldSpec}s for {@code id}, or {@code null} — string-keyed overload. */
    public static List<FieldSpec> fieldsFor(String canonicalType) {
        PowerSpec s = BY_KEY.get(canonicalType);
        return s == null ? null : s.fields();
    }

    /** All built-in power descriptors, in registration order. */
    public static Map<ResourceLocation, PowerSpec> descriptors() {
        return Collections.unmodifiableMap(DESCRIPTORS);
    }

    /** Canonical {@code neoorigins:<type>} id strings for every descriptor. */
    public static java.util.Set<String> ids() {
        java.util.Set<String> ids = new java.util.TreeSet<>();
        for (ResourceLocation rl : DESCRIPTORS.keySet()) ids.add(rl.toString());
        return ids;
    }
}
