package com.cyberday1.neoorigins.dev;

import com.cyberday1.neoorigins.compat.OriginsPowerTranslator;
import com.cyberday1.neoorigins.compat.registry.FieldSpec;
import com.cyberday1.neoorigins.power.registry.BuiltinPowers;
import com.cyberday1.neoorigins.power.registry.LegacyAliasPowerSpecs;
import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Headless generator for {@code docs/schema/power.schema.json} (Phase 2 / D3).
 *
 * <p>Emits a full per-power JSON-Schema from the {@link BuiltinPowers} FieldSpec
 * registry, replacing the thin hand-written file with one structured {@code oneOf}
 * branch per registered power. This is <b>editor-metadata only</b>: the power
 * {@code Codec} parse path never reads this file, so regeneration is
 * behavior-neutral at runtime.
 *
 * <p>Determinism contract (D3): both the top-level {@code type.enum} and the
 * per-power {@code oneOf} branches are sorted alphabetically by id (NOT
 * registration order), the whole tree is built with insertion-ordered
 * {@link JsonObject}/{@link JsonArray}, and serialization is fixed
 * ({@code setPrettyPrinting().disableHtmlEscaping()} + a single trailing LF).
 * Re-running the generator on its own output must be byte-identical.
 *
 * <p>The one unrepresentable branch ({@code neoorigins:particle}) is parsed out of
 * the CURRENT committed file as a {@link JsonObject} and spliced into the generated
 * {@code oneOf} at its sorted position, so it re-serializes through the SAME
 * pretty-printer (uniform formatting, byte-stable). Its field shape is never
 * hand-written or regenerated here.
 *
 * <p>Invoke via {@code ./gradlew generatePowerSchema} or:
 * <pre>./gradlew generatePowerSchema --args="docs/schema/power.schema.json"</pre>
 *
 * <p>A second argument names the file to read the header / preserved branches
 * FROM, letting the output go somewhere else — that is how {@code schemaDriftVerify}
 * regenerates into a temp file and byte-compares without touching the committed
 * one. Omitted, it is the output path itself (regenerate in place).
 */
public final class PowerSchemaGenerator {

    private PowerSchemaGenerator() {}

    private static final String DEFAULT_OUTPUT = "docs/schema/power.schema.json";

    /** The one id that exists in the enum by design but has no in-code descriptor. */
    private static final String ID_PARTICLE = "neoorigins:particle";
    // The sub-power container ids come from
    // OriginsMultipleExpander.MULTIPLE_TYPES: the compat layer owns that surface,
    // as it already owns SCHEMA_RECOGNIZED_IMPORT_IDS. They are expanded away at
    // datapack load and never register a runtime descriptor, so they have no
    // structured branch — they live in the enum and match the permissive fallback,
    // which is the right shape given their sub-power keys are arbitrary.
    // Hard-coding just the native id here left origins:multiple and apace:multiple
    // honoured at load but unauthorable in the editors.

    public static void main(String[] args) throws IOException {
        Path output = Path.of(args.length > 0 ? args[0] : DEFAULT_OUTPUT);
        Path headerSource = args.length > 1 ? Path.of(args[1]) : output;

        // The current committed file is the source for (a) the verbatim header,
        // (b) the verbatim `type` description + the three common-field fragments,
        // and (c) the two preserved branch objects (particle / starting_equipment).
        JsonObject current;
        try {
            current = JsonParser.parseString(Files.readString(headerSource, StandardCharsets.UTF_8))
                .getAsJsonObject();
        } catch (Exception e) {
            throw new IOException("Cannot read current schema at " + headerSource
                + " (needed for header + preserved branches): " + e.getMessage(), e);
        }
        JsonObject currentProps = current.getAsJsonObject("properties");
        JsonObject currentType = currentProps.getAsJsonObject("type");

        // ── 1. Header verbatim ───────────────────────────────────────────────
        JsonObject root = new JsonObject();
        root.add("$schema", current.get("$schema"));
        root.add("$id", current.get("$id"));
        root.add("title", current.get("title"));
        root.add("description", current.get("description"));
        root.addProperty("type", "object");
        JsonArray rootRequired = new JsonArray();
        rootRequired.add("type");
        root.add("required", rootRequired);

        // ── 2. properties ────────────────────────────────────────────────────
        JsonObject properties = new JsonObject();

        // type: full sorted id list.
        List<String> typeEnum = buildTypeEnum();
        JsonObject typeNode = new JsonObject();
        typeNode.addProperty("type", "string");
        typeNode.add("description", currentType.get("description")); // verbatim
        JsonArray enumArr = new JsonArray();
        for (String id : typeEnum) enumArr.add(id);
        typeNode.add("enum", enumArr);
        properties.add("type", typeNode);

        // name / description / hidden — the three common-field fragments VERBATIM.
        properties.add("name", currentProps.get("name"));
        properties.add("description", currentProps.get("description"));
        properties.add("hidden", currentProps.get("hidden"));

        // required_mods — universal soft-compat gate read by the datapack loader
        // for EVERY power type, so it is emitted as a fourth common property.
        // Constructed in code (not copied from the current file) because it used
        // to be a hand edit that every regen dropped.
        JsonObject requiredMods = new JsonObject();
        requiredMods.addProperty("description",
            "Array of mod ids that must ALL be loaded for this power to load at all. "
            + "If any listed mod is absent, the power is skipped at datapack load \u2014 it "
            + "never registers, syncs, or appears in the origin panel. Use for soft-compat "
            + "powers that drive another mod (e.g. [\"dragonsurvival\"]).");
        requiredMods.addProperty("type", "array");
        JsonObject requiredModsItems = new JsonObject();
        requiredModsItems.addProperty("type", "string");
        requiredMods.add("items", requiredModsItems);
        properties.add("required_mods", requiredMods);

        // power_condition / power_condition_mode: the whole-power gate the datapack
        // loader reads for EVERY power type, so both are common properties too.
        JsonObject powerCondition = new JsonObject();
        powerCondition.addProperty("description",
            "Whole-power gate: an entity condition checked whenever the power would act. "
            + "Works on every power type. Pair with power_condition_mode.");
        powerCondition.addProperty("$ref", "condition.schema.json");
        properties.add("power_condition", powerCondition);
        JsonObject powerConditionMode = new JsonObject();
        powerConditionMode.addProperty("description",
            "How power_condition gates: ALLOW makes the power active while the condition is "
            + "true. DENY (the default) disables it while the condition is true. Case-insensitive.");
        powerConditionMode.addProperty("type", "string");
        JsonArray modes = new JsonArray();
        modes.add("ALLOW");
        modes.add("DENY");
        // Validate imported spellings case-insensitively. Offer only canonical values in forms.
        powerConditionMode.addProperty("pattern", "^(?:[Aa][Ll][Ll][Oo][Ww]|[Dd][Ee][Nn][Yy])$");
        powerConditionMode.add("x-editor-options", modes);
        properties.add("power_condition_mode", powerConditionMode);

        root.add("properties", properties);

        // ── 3. oneOf — one branch per registered power, sorted by id, with the
        //       2 preserved branches spliced in and the fallback LAST. ─────────
        // Collect (id -> branch JsonObject) for every structured branch, keyed
        // so we can sort the whole set by id together.
        record Branch(String id, JsonObject node) {}
        List<Branch> branches = new ArrayList<>();

        // Generated branches from BuiltinPowers descriptors.
        for (var entry : BuiltinPowers.descriptors().entrySet()) {
            String id = entry.getKey().toString();
            JsonObject branch = buildPowerBranch(id, entry.getValue().fields());
            if (entry.getValue().fields().stream().noneMatch(f -> "condition".equals(f.name()))) {
                branch.getAsJsonObject("properties").add("condition", conditionAlias());
            }
            branches.add(new Branch(id, branch));
        }

        for (String ns : List.of("origins", "apace", "apoli", "apugli")) {
            String loot = ns + ":replace_loot_table";
            JsonObject branch = buildPowerBranch(loot, List.of());
            JsonObject props = branch.getAsJsonObject("properties");
            props.add("condition", conditionAlias());
            props.add("replace", com.google.gson.JsonParser.parseString("""
                {"type":"object","minProperties":1,"additionalProperties":{"type":"string"}}
                """));
            props.add("priority", com.google.gson.JsonParser.parseString("{\"type\":\"integer\"}"));
            branch.getAsJsonArray("required").add("replace");
            branches.add(new Branch(loot, branch));
            String tagId = ns + ":modify_type_tag";
            JsonObject tagPower = buildPowerBranch(tagId, List.of());
            tagPower.getAsJsonObject("properties").add("tag", com.google.gson.JsonParser.parseString("""
                {"type":"string","pattern":"^#?([a-z0-9_.-]+:)?[a-z0-9_./-]+$",
                 "description":"Entity type tag to add to the holder. A bare path uses the minecraft namespace."}
                """));
            tagPower.getAsJsonObject("properties").add("condition", conditionAlias());
            tagPower.getAsJsonArray("required").add("tag");
            branches.add(new Branch(tagId, tagPower));
            for (String path : List.of("item_on_item", "prevent_entity_collision", "prevent_feature_render", "invulnerability")) {
                String id = ns + ":" + path;
                branches.add(new Branch(id, legacyInteraction(id, path)));
            }
            for (String path : List.of("attribute_modifier", "modify_insomnia_ticks")) {
                String id = ns + ":" + path;
                branches.add(new Branch(id, legacyModifier(id, path.equals("modify_insomnia_ticks"))));
            }
        }

        // Generated branches for the 2.0 legacy alias ids. These are authorable
        // (LegacyPowerTypeAliases remaps them at load, so they run) but are not
        // power types: no PowerType class, no Config record, no PowerTypes
        // registration, hence a field-spec table of their own rather than an entry
        // in BuiltinPowers — see LegacyAliasPowerSpecs for why both gates that
        // guard that table would rightly reject them.
        for (var entry : LegacyAliasPowerSpecs.specs().entrySet()) {
            String id = entry.getKey().toString();
            branches.add(new Branch(id, buildPowerBranch(id, entry.getValue())));
        }

        // Preserved branch parsed out of the current committed file. particle is
        // hand-written because its shape is genuinely unrepresentable: `particle`
        // is a oneOf whose object arm has its OWN properties/required, and the
        // vec3 fields carry minItems/maxItems — none of which SchemaNodeBuilder
        // emits. Spliced back verbatim, so its field shape is never regenerated
        // here. (starting_equipment used to be spliced alongside it and is not
        // any more; it has a real BuiltinPowers descriptor now, which is what
        // lets docFieldTableCheck gate its doc table.)
        //
        // Splice ONLY if the source file actually has the branch, so regeneration
        // stays behavior-neutral rather than fabricating one that wasn't there;
        // absent, the id stays in the enum and matches the permissive fallback.
        for (String id : List.of(ID_PARTICLE)) {
            JsonObject preserved = findPreservedBranch(current, id);
            if (preserved != null) {
                branches.add(new Branch(id, preserved));
            }
        }

        // Sort ALL branches together, alphabetically by id.
        branches.sort(Comparator.comparing(Branch::id));

        // The set of branch ids that now have a structured branch — used both for
        // the fallback `not.enum` and the fail-fast assertion.
        Set<String> branchIds = new TreeSet<>();
        for (Branch b : branches) {
            if (!branchIds.add(b.id())) {
                throw new IOException("Duplicate structured branch for id " + b.id());
            }
        }

        JsonArray oneOf = new JsonArray();
        for (Branch b : branches) oneOf.add(b.node());

        // Fallback branch — always LAST, not sorted.
        JsonObject fallback = new JsonObject();
        fallback.addProperty("$comment",
            "Fallback branch \u2014 any registered type not exhaustively schema'd yet. "
            + "Allows extra fields permissively.");
        JsonObject fbType = new JsonObject();
        JsonObject not = new JsonObject();
        JsonArray notEnum = new JsonArray();
        for (String id : branchIds) notEnum.add(id); // TreeSet → sorted
        not.add("enum", notEnum);
        fbType.add("not", not);
        JsonObject fbProps = new JsonObject();
        fbProps.add("type", fbType);
        fallback.add("properties", fbProps);
        fallback.addProperty("additionalProperties", true);
        oneOf.add(fallback);

        // Fail-fast: the fallback's not.enum must EXACTLY equal the set of emitted
        // branch ids (minus the fallback itself).
        Set<String> notEnumSet = new TreeSet<>();
        for (JsonElement e : notEnum) notEnumSet.add(e.getAsString());
        if (!notEnumSet.equals(branchIds)) {
            throw new IOException("Fallback not.enum diverged from emitted branch ids.\n"
                + "  branchIds=" + branchIds + "\n  notEnum=" + notEnumSet);
        }

        root.add("oneOf", oneOf);

        // ── 4. Serialize ─────────────────────────────────────────────────────
        String json = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create()
            .toJson(root) + "\n";

        if (output.getParent() != null) Files.createDirectories(output.getParent());
        Files.writeString(output, json, StandardCharsets.UTF_8);

        System.out.println("power schema written to " + output.toAbsolutePath().normalize());
        System.out.println("  type.enum ids: " + typeEnum.size());
        System.out.println("  structured branches (incl. preserved, excl. fallback): "
            + branchIds.size());
    }

    /**
     * Assemble the sorted, de-duplicated full id list for {@code type.enum}:
     * {@code BuiltinPowers.ids()} ∪ the 1 unregistered-by-design id ∪
     * {@link LegacyPowerTypeAliases#aliasedTypeIds()} ∪
     * {@link OriginsPowerTranslator#SCHEMA_RECOGNIZED_IMPORT_IDS} ∪
     * {@link com.cyberday1.neoorigins.compat.OriginsFormatDetector#legacyPowerTypeSurface()}.
     *
     * <p>Every id is enumerated by some in-code table — there are no hard-coded
     * ids here. The legacy {@code origins:}/{@code apace:}/{@code apoli:}/
     * {@code apugli:} surface comes from the two compat dispatch switches, which own
     * it; everything else from {@code BuiltinPowers} and the alias table.
     *
     * <p>The legacy surface is the bulk of the enum and almost none of it has a
     * structured branch, because compat power types have no FieldSpec registry to
     * generate one from (only {@code BuiltinPowers} does). That is a real remaining
     * gap — the editors give these types a raw-JSON box — but it is strictly better
     * than the alternative it replaces, which was rejecting the file outright: before
     * this, 1088 of the 1427 power JSONs in the six-pack legacy corpus failed
     * validation on {@code /type} alone, so every legacy pack was 100% unauthorable.
     * {@code PowerEnumCheck} counts the unbranched legacy ids under a ratchet ceiling
     * so the gap is visible and can only shrink.
     */
    private static List<String> buildTypeEnum() {
        // The alias table is lazy — bootstrap it before reading aliasedTypeIds().
        LegacyPowerTypeAliases.bootstrap();

        Set<String> ids = new TreeSet<>(BuiltinPowers.ids());
        ids.add(ID_PARTICLE);
        ids.addAll(com.cyberday1.neoorigins.compat.OriginsMultipleExpander.MULTIPLE_TYPES);
        // Every alias source is authorable, INCLUDING the Apoli-family ones.
        // That is not free: canonicalizePowerType rewrites apoli:/apugli: ->
        // origins: and Route A runs before the alias pass, so an Apoli-family
        // alias key is gone by remap time. The two cross-mod entries with no
        // origins: counterpart — apugli:action_on_jump and
        // apugli:action_on_target_death — were dropped outright because of it,
        // and were withheld from this enum while that was true. They are not
        // withheld any more: PowerDataManager.resolvePowerType keeps the
        // authored id in reserve and hands it to the alias table when neither
        // dispatch switch claims the canonical form, so both now load. (The
        // other two, apoli:/apugli:edible_item, always loaded via
        // `origins:edible_item`'s Route A case and arrive via
        // legacyPowerTypeSurface() below regardless.)
        for (ResourceLocation rl : LegacyPowerTypeAliases.aliasedTypeIds()) {
            ids.add(rl.toString());
        }
        ids.addAll(OriginsPowerTranslator.SCHEMA_RECOGNIZED_IMPORT_IDS);
        ids.addAll(com.cyberday1.neoorigins.compat.OriginsFormatDetector.legacyPowerTypeSurface());
        return new ArrayList<>(ids); // TreeSet → alphabetical
    }

    /**
     * The top-level {@code condition} alias PowerDataManager accepts on a type that
     * does not claim {@code condition} itself. A single object only: the loader
     * ignores an array there, so it is not widened like a native condition field.
     */
    private static JsonObject conditionAlias() {
        JsonObject node = new JsonObject();
        node.addProperty("description",
            "Alias for power_condition with mode ALLOW: the power only acts while this "
            + "condition holds. Takes one condition object. Prefer power_condition in new packs.");
        node.addProperty("$ref", "condition.schema.json");
        return node;
    }

    private static JsonObject legacyInteraction(String id, String path) {
        JsonObject branch = buildPowerBranch(id, List.of());
        JsonObject props = branch.getAsJsonObject("properties");
        props.add("condition", conditionAlias());
        switch (path) {
            case "invulnerability" ->
                props.add("damage_condition", com.google.gson.JsonParser.parseString("""
                    {"type":"object","required":["type"],"properties":{"type":{"type":"string"}},
                     "description":"Restricts immunity to matching damage sources, including nested and/or predicates."}
                    """));
            case "prevent_entity_collision" ->
                props.add("bientity_condition", com.google.gson.JsonParser.parseString("""
                    {"type":"object","description":"The holder is the actor and the colliding entity is the target."}
                    """));
            case "prevent_feature_render" -> {
                props.add("feature", com.google.gson.JsonParser.parseString("""
                    {"type":"string","description":"Hide a cape, elytra, held_item, head or armor layer."}
                    """));
                props.add("features", com.google.gson.JsonParser.parseString("""
                    {"type":"array","items":{"type":"string"},"minItems":1}
                    """));
                branch.add("anyOf", com.google.gson.JsonParser.parseString("""
                    [{"required":["feature"]},{"required":["features"]}]
                    """));
            }
            case "item_on_item" -> {
                props.add("click_type", com.google.gson.JsonParser.parseString("""
                    {"enum":["primary","secondary",0,1],"default":"secondary"}
                    """));
                for (String key : List.of("using_item_condition", "on_item_condition")) {
                    props.add(key, com.google.gson.JsonParser.parseString("{\"$ref\":\"item_condition.schema.json\"}"));
                }
                for (String key : List.of("using_item_action", "on_item_action", "result_item_action")) {
                    props.add(key, com.google.gson.JsonParser.parseString("""
                        {"oneOf":[{"$ref":"item_action.schema.json"},{"type":"array","items":{"$ref":"item_action.schema.json"}}]}
                        """));
                }
                props.add("result_stack", com.google.gson.JsonParser.parseString("{\"type\":\"object\"}"));
                props.add("entity_action", com.google.gson.JsonParser.parseString("{\"$ref\":\"action.schema.json\"}"));
            }
            default -> throw new IllegalArgumentException(path);
        }
        return branch;
    }

    private static JsonObject legacyModifier(String id, boolean insomnia) {
        JsonObject branch = buildPowerBranch(id, List.of());
        JsonObject props = branch.getAsJsonObject("properties");
        props.add("condition", conditionAlias());
        if (insomnia) {
            JsonObject shape = com.google.gson.JsonParser.parseString("""
                {"oneOf":[{"type":"object","required":["operation"],"anyOf":[{"required":["value"]},{"required":["resource"]}]},
                          {"type":"array","minItems":1,"items":{"type":"object","required":["operation"],
                           "anyOf":[{"required":["value"]},{"required":["resource"]}]}}]}
                """).getAsJsonObject();
            props.add("modifier", shape);
            props.add("modifiers", shape);
            branch.add("anyOf", com.google.gson.JsonParser.parseString("""
                [{"required":["modifier"]},{"required":["modifiers"]}]
                """));
        } else {
            props.add("attribute", com.google.gson.JsonParser.parseString("{\"type\":\"string\"}"));
            props.add("modifier", com.google.gson.JsonParser.parseString("{\"type\":\"object\"}"));
            props.add("modifiers", com.google.gson.JsonParser.parseString("""
                {"type":"array","minItems":1,"items":{"type":"object"}}
                """));
            branch.add("anyOf", com.google.gson.JsonParser.parseString("""
                [{"required":["modifier"]},{"required":["modifiers"]},
                 {"required":["attribute","value"]},{"required":["attribute","amount"]}]
                """));
        }
        return branch;
    }

    /**
     * Build one structured {@code oneOf} branch for a registered power.
     *
     * <p>Shape: {@code {"$comment":"<id>","properties":{"type":{"const":"<id>"},
     * <field>:<node>...},"required":["type", <required field names>...]}}.
     * Marker-only powers (empty field list) emit just
     * {@code properties:{"type":{"const":id}}} with {@code required:["type"]}.
     */
    private static JsonObject buildPowerBranch(String id, List<FieldSpec> fields) {
        // A power matches a single id → const discriminator (List.of(id)). Field
        // nodes are emitted by the shared SchemaNodeBuilder (single source for all
        // three documents), so this stays byte-identical to the prior inline impl.
        return SchemaNodeBuilder.buildBranch(id, List.of(id), fields, true);
    }

    /**
     * Find the preserved branch object for {@code id} in the current committed
     * schema's {@code oneOf}, matched by either {@code $comment} prefix or
     * {@code properties.type.const}.
     */
    private static JsonObject findPreservedBranch(JsonObject current, String id) {
        JsonArray oneOf = current.getAsJsonArray("oneOf");
        if (oneOf == null) return null;
        for (JsonElement el : oneOf) {
            if (!el.isJsonObject()) continue;
            JsonObject branch = el.getAsJsonObject();
            // Prefer the const match (authoritative); fall back to $comment prefix.
            JsonObject props = branch.getAsJsonObject("properties");
            if (props != null && props.has("type") && props.get("type").isJsonObject()) {
                JsonObject t = props.getAsJsonObject("type");
                if (t.has("const") && id.equals(t.get("const").getAsString())) {
                    return branch;
                }
            }
            if (branch.has("$comment")) {
                String c = branch.get("$comment").getAsString();
                if (c.equals(id) || c.startsWith(id + " ") || c.startsWith(id + "\u2014")) {
                    return branch;
                }
            }
        }
        return null;
    }
}
