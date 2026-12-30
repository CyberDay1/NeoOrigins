package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.registry.ConditionType;
import com.cyberday1.neoorigins.compat.registry.FieldSpec;
import com.cyberday1.neoorigins.power.schemaform.FormFieldSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PowderSnowBlock;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The built-in {@link ConditionType} descriptors — the registry refactor's
 * static, class-load-time source of truth for condition verbs that have been
 * migrated off the {@code ConditionParser} switch. Condition analogue of
 * {@link com.cyberday1.neoorigins.compat.action.BuiltinActions}; see that type
 * for the full rationale.
 *
 * <p><b>Why static, not just the NeoForge registry?</b> {@link com.cyberday1.neoorigins.compat.registry.CompatRegistries}
 * exposes the verb set via {@code conditionKeys()}, but that reads the live
 * registry which only populates after {@code NewRegistryEvent} fires — i.e. never
 * in the headless harnesses ({@code compatTest}, {@code goldenMaster},
 * {@code schemaFormCheck}). This table is available the moment the class loads,
 * with or without a running NeoForge, so it can back both the parser's dispatch
 * and {@code KNOWN_TYPES} auditing headlessly. At mod init
 * {@code CompatRegistries.register} copies every entry into the DeferredRegister,
 * so runtime lookups and addon contributions see the same descriptors through the
 * registry.
 *
 * <p>Migration is verb-by-verb (locked decision D1): each entry added here lets
 * its {@code case} arm be deleted from {@code ConditionParser}, gated on the
 * golden-master staying byte-identical and {@code SchemaFormCheck} green.
 */
public final class BuiltinConditions {

    private BuiltinConditions() {}

    static boolean moving(net.minecraft.world.entity.LivingEntity entity) {
        return entity.getDeltaMovement().horizontalDistanceSqr() > 0
            || entity instanceof net.minecraft.server.level.ServerPlayer player
                && player.getKnownMovement().horizontalDistanceSqr() > 0;
    }

    /** Resource-location-shaped scalar-list hint ({@code namespace:path}). */
    private static final String RESOURCE_LOCATION_PATTERN = "^[a-z0-9_.-]+:[a-z0-9_./\\-]+$";
    /** Looser hint allowing an optional {@code #} tag prefix on a resource location. */
    private static final String TAG_OR_ID_PATTERN = "^#?[a-z0-9_.-]+:[a-z0-9_./\\-]+$";

    /** Shared {@code comparison} ENUM field (vanilla operator vocabulary). */
    private static FieldSpec comparison(String defaultOp, String doc) {
        return new FieldSpec("comparison", FormFieldSpec.Kind.ENUM, false)
            .options("==", "!=", ">", ">=", "<", "<=")
            .def(defaultOp)
            .doc(doc);
    }

    /** Shared {@code compare_to} threshold field. */
    private static FieldSpec compareTo(FormFieldSpec.Kind kind, Object def, String doc) {
        return new FieldSpec("compare_to", kind, false).def(def).doc(doc);
    }

    /** predicate's offsetX/Y/Z, as vanilla location_check reads them. */
    private static FieldSpec offsetField(String name) {
        return new FieldSpec(name, FormFieldSpec.Kind.INTEGER, false).def(0)
            .doc("Whole-block shift of the tested spot (default 0), as on vanilla location_check. Applies to location, block_state, fluid_state and biome; ignored by entity_properties and item. A value that is not a whole number makes the condition never match.");
    }

    /** Insertion-ordered so registration/audit output is deterministic. */
    private static final Map<ResourceLocation, ConditionType> DESCRIPTORS = new LinkedHashMap<>();
    /** Canonical {@code "neoorigins:<verb>"} string → descriptor, for hot-path dispatch. */
    private static final Map<String, ConditionType> BY_KEY = new java.util.HashMap<>();

    private static void define(String path, ConditionType.Factory factory, List<FieldSpec> fields) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(NeoOrigins.MOD_ID, path);
        ConditionType type = new ConditionType(id, factory, fields);
        DESCRIPTORS.put(id, type);
        BY_KEY.put(id.toString(), type);
    }

    /**
     * Define an aliased descriptor: {@code path} is the canonical id; every entry
     * in {@code aliasPaths} dispatches to the same factory. Only the canonical id
     * is registered ({@link #DESCRIPTORS} / the live registry) and counted toward
     * the type total — the aliases are known-verb synonyms (lift-and-shift of a
     * multi-label {@code case "a", "b" ->} switch arm), routed through
     * {@link #BY_KEY} so {@code ConditionParser} dispatch accepts them verbatim,
     * and surfaced to {@code SchemaFormCheck} via {@link #aliasIds()} so the
     * {@code KNOWN_TYPES} parity check treats them as handled.
     */
    private static void define(String path, List<String> aliasPaths,
                               ConditionType.Factory factory, List<FieldSpec> fields) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(NeoOrigins.MOD_ID, path);
        List<ResourceLocation> aliases = aliasPaths.stream()
            .map(p -> ResourceLocation.fromNamespaceAndPath(NeoOrigins.MOD_ID, p))
            .toList();
        ConditionType type = new ConditionType(id, factory, fields, aliases);
        DESCRIPTORS.put(id, type);
        BY_KEY.put(id.toString(), type);
        for (ResourceLocation alias : aliases) BY_KEY.put(alias.toString(), type);
    }

    static {
        // Descriptors are migrated here verb-by-verb off the ConditionParser
        // switch (locked decision D1). Each is the lift-and-shift of the old case
        // body; the parser dispatches through BuiltinConditions for migrated verbs.

        // ---- Zero-config marker conditions (no JSON fields read) ----
        // sneaking — player is crouching.
        define("sneaking", (json, ctx) -> p -> p.isShiftKeyDown(), List.of());
        // sprinting — player is sprinting.
        define("sprinting", (json, ctx) -> p -> p.isSprinting(), List.of());
        // on_ground — player is standing on ground.
        define("on_ground", (json, ctx) -> p -> p.onGround(), List.of());
        // in_water — player is in a water column.
        define("in_water", (json, ctx) -> p -> p.isInWater(), List.of());
        // swimming — player is in the swimming pose.
        define("swimming", (json, ctx) -> p -> p.isSwimming(), List.of());
        // submerged_in_water — player's eyes are underwater.
        define("submerged_in_water", (json, ctx) -> p -> p.isUnderWater(), List.of());
        // fall_flying — player is gliding with an elytra.
        define("fall_flying", (json, ctx) -> p -> p.isFallFlying(), List.of());
        // invisible — player has the invisibility flag set.
        define("invisible", (json, ctx) -> p -> p.isInvisible(), List.of());
        // using_item — player is actively using/charging an item, optionally one matching item_condition.
        define("using_item", (json, ctx) -> {
                if (!(json.get("item_condition") instanceof com.google.gson.JsonObject filter)) return p -> p.isUsingItem();
                var item = ItemConditionParser.parse(filter);
                return p -> p.isUsingItem() && item.test(p.getUseItem());
            },
            List.of(new FieldSpec("item_condition", FormFieldSpec.Kind.REF, false)
                .ref("item_condition.schema.json")
                .doc("Condition on the item being used; absent → any item.")));
        // ticking — player entity has not been removed.
        define("ticking", (json, ctx) -> p -> !p.isRemoved(), List.of());
        // exists — player is present and not removed.
        define("exists", (json, ctx) -> p -> p != null && !p.isRemoved(), List.of());
        // always_active — unconditional true. Apoli packs use it as an explicit
        // "no gate" marker on action_over_time / conditional wrappers; without a
        // descriptor those powers fail closed and never tick.
        define("always_active", (json, ctx) -> EntityCondition.alwaysTrue(), List.of());
        // living — player is alive.
        define("living", (json, ctx) -> p -> p.isAlive(), List.of());
        // tamed — Apoli parity; a player is never a pet. The mob form is in TargetConditionParser.
        define("tamed", (json, ctx) -> p -> com.cyberday1.neoorigins.service.PetOwnership.isTamed(p), List.of());
        // creative_flying — player's flying ability is active.
        define("creative_flying", (json, ctx) -> p -> p.getAbilities().flying, List.of());
        // creative_mode — player is in creative or spectator gamemode. MoR's
        // medievalorigins:creative_mode dispatches here via the parsers'
        // namespace fallback; required for Pixie-style "drain flight resource
        // unless creative" gates to evaluate correctly.
        define("creative_mode", (json, ctx) -> p -> p.isCreative() || p.isSpectator(), List.of());
        define("gamemode", (json, ctx) -> ConditionParser.parseGameMode(json),
            List.of(new FieldSpec("gamemode", FormFieldSpec.Kind.ENUM, true)
                .options("survival", "creative", "adventure", "spectator")
                .doc("Exact game mode. Creative and spectator are separate.")));
        define("attribute", (json, ctx) -> ConditionParser.parseAttribute(json),
            List.of(new FieldSpec("attribute", FormFieldSpec.Kind.STRING, true)
                        .doc("Attribute ID, including older generic. and player. spellings."),
                    comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Effective attribute value to compare.")));
        define("in_snow", (json, ctx) -> ConditionParser::inSnow, List.of());
        define("elytra_flight_possible", (json, ctx) -> ConditionParser::canStartGliding, List.of());
        // Vanilla movement checks powder snow at the feet separately from onClimbable().
        define("climbing", (json, ctx) -> p -> p.onClimbable()
            || (!p.isSpectator() && p.getInBlockState().is(Blocks.POWDER_SNOW)
                && PowderSnowBlock.canEntityWalkOnPowderSnow(p)), List.of());
        // Walking arrives in movement packets. Server velocity alone can stay
        // vertical for the entire walk, letting an AFK timer run while moving.
        define("moving", (json, ctx) -> BuiltinConditions::moving, List.of());
        // collided_horizontally — entity ran into a wall this tick (Apoli reads
        // the same Entity.horizontalCollision flag). Origins++'s conditioned
        // climbing powers gate on this inside their climbing_gate condition
        // (issue #110): without it the gate failed closed and the powers never
        // activated.
        define("collided_horizontally", (json, ctx) -> p -> p.horizontalCollision, List.of());
        // passenger / riding — player is riding a vehicle. `riding` is a synonym.
        define("passenger", List.of("riding"), (json, ctx) -> p -> p.isPassenger(), List.of());
        // on_fire / fire — player is on fire. `fire` is a synonym.
        define("on_fire", List.of("fire"), (json, ctx) -> p -> p.isOnFire(), List.of());
        // using_effective_tool — the player is mining a block RIGHT NOW and the
        // held item is the correct tool for its drops. Two halves, and the first
        // is the one packs get wrong: it is false whenever the player is not
        // mid-break, so it cannot be used to ask "am I holding a pickaxe" — only
        // "is the swing I am currently making a productive one". Matches Apoli
        // 2.12.0's field-less condition (verified from bytecode: registered with
        // ConditionConfiguration.simple, so it takes no config at all).
        define("using_effective_tool", (json, ctx) -> BuiltinConditions::usingEffectiveTool, List.of());

        // ---- World / time / weather conditions (read live world state) ----
        // constant — literal boolean. `value` optional (absent → false).
        define("constant",
            (json, ctx) -> json.has("value") && json.get("value").getAsBoolean()
                ? EntityCondition.alwaysTrue() : EntityCondition.alwaysFalse(),
            List.of(new FieldSpec("value", FormFieldSpec.Kind.BOOLEAN, false)
                .def(false)
                .doc("Constant result this condition always returns (default false).")));
        // block_collision — the entity's bounding box, shifted by offset_x/y/z
        // (Apoli semantics: multipliers of the box's own width/height/width),
        // intersects at least one matching block. With a `block_condition`, at
        // least one intersected block must match it; without one, any block
        // with a real collision shape counts. Previously an always-true
        // placeholder — Fairy Origin's irons_bane gates its burn on TWO of
        // these (±0.01 width offsets against #fairy:iron), which made the
        // whole `or` chain permanently hot.
        define("block_collision",
            (json, ctx) -> {
                final double offX = json.has("offset_x") ? json.get("offset_x").getAsDouble() : 0.0;
                final double offY = json.has("offset_y") ? json.get("offset_y").getAsDouble() : 0.0;
                final double offZ = json.has("offset_z") ? json.get("offset_z").getAsDouble() : 0.0;
                final var blockCond = (json.has("block_condition") && json.get("block_condition").isJsonObject())
                    ? com.cyberday1.neoorigins.compat.OriginsCompatPowerLoader
                        .compileBlockPredicate(json.getAsJsonObject("block_condition"), ctx)
                    : null;
                return p -> {
                    var box = p.getBoundingBox();
                    // Apoli scales the offsets by the box's own dimensions
                    // (X and Z by width, Y by height).
                    double dx = offX * (box.maxX - box.minX);
                    double dy = offY * (box.maxY - box.minY);
                    double dz = offZ * (box.maxZ - box.minZ);
                    var moved = box.move(dx, dy, dz);
                    var level = p.level();
                    int x0 = net.minecraft.util.Mth.floor(moved.minX);
                    int x1 = net.minecraft.util.Mth.floor(moved.maxX);
                    int y0 = net.minecraft.util.Mth.floor(moved.minY);
                    int y1 = net.minecraft.util.Mth.floor(moved.maxY);
                    int z0 = net.minecraft.util.Mth.floor(moved.minZ);
                    int z1 = net.minecraft.util.Mth.floor(moved.maxZ);
                    var cursor = new BlockPos.MutableBlockPos();
                    for (int x = x0; x <= x1; x++) {
                        for (int y = y0; y <= y1; y++) {
                            for (int z = z0; z <= z1; z++) {
                                cursor.set(x, y, z);
                                if (blockCond != null) {
                                    if (blockCond.test(p, cursor.immutable())) return true;
                                } else if (!level.getBlockState(cursor)
                                        .getCollisionShape(level, cursor).isEmpty()) {
                                    return true;
                                }
                            }
                        }
                    }
                    return false;
                };
            },
            List.of(
                new FieldSpec("offset_x", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Bounding-box X shift as a multiple of the entity's width (default 0)."),
                new FieldSpec("offset_y", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Bounding-box Y shift as a multiple of the entity's height (default 0)."),
                new FieldSpec("offset_z", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Bounding-box Z shift as a multiple of the entity's width (default 0)."),
                new FieldSpec("block_condition", FormFieldSpec.Kind.REF, false)
                    .ref("block_condition.schema.json")
                    .doc("Optional block filter; when present, at least one intersected block must match.")));
        // raycast — the block the player is looking at, traced exactly as the
        // raycast action traces it (same fields, same defaults), so an ability can
        // test its target before it fires. Gating active_ability's condition on
        // this is what keeps a raycast grow from charging for a miss (issue #148).
        // Entity-only mode is explicit. In particular a bare block:false or
        // bientity_condition must not silently turn into an unfiltered hit.
        define("raycast",
            (json, ctx) -> {
                boolean blockOff = json.has("block") && json.get("block").isJsonPrimitive()
                    && !json.get("block").getAsBoolean();
                boolean entityOn = json.has("entity") && json.get("entity").isJsonPrimitive()
                    && json.get("entity").getAsBoolean();
                boolean entities = blockOff && entityOn;
                if (entities ? json.has("block_condition")
                        : blockOff || entityOn || json.has("bientity_condition")) {
                    com.cyberday1.neoorigins.compat.CompatWarningCollector.recordUnsupportedCondition(
                        "raycast", ctx, "use entity:true and block:false together for entity conditions");
                    return p -> false;
                }
                var filter = entities && json.has("bientity_condition") && json.get("bientity_condition").isJsonObject()
                    ? TargetConditionParser.parseRaycastFilter(json.getAsJsonObject("bientity_condition"), ctx)
                    : null;
                if (json.has("bientity_condition") && filter == null) {
                    com.cyberday1.neoorigins.compat.CompatWarningCollector.recordUnsupportedCondition(
                        "raycast", ctx, "unreadable bientity_condition — never matches");
                    return p -> false;
                }
                final double distance = json.has("distance") ? json.get("distance").getAsDouble() : 10.0;
                if (entities && (!(distance > 0) || !Double.isFinite(distance))) return p -> false;
                final String shapeType = json.has("shape_type")
                    ? json.get("shape_type").getAsString().toLowerCase() : "visual";
                final String fluidHandling = json.has("fluid_handling")
                    ? json.get("fluid_handling").getAsString().toLowerCase() : "none";
                final var blockShape = switch (shapeType) {
                    case "collider" -> net.minecraft.world.level.ClipContext.Block.COLLIDER;
                    case "visual"   -> net.minecraft.world.level.ClipContext.Block.VISUAL;
                    default         -> net.minecraft.world.level.ClipContext.Block.OUTLINE;
                };
                final var fluidMode = switch (fluidHandling) {
                    case "any"         -> net.minecraft.world.level.ClipContext.Fluid.ANY;
                    case "source_only" -> net.minecraft.world.level.ClipContext.Fluid.SOURCE_ONLY;
                    default            -> net.minecraft.world.level.ClipContext.Fluid.NONE;
                };
                // The fail-closed compiler, as on_block uses: this gates whether a
                // cost is paid, so an unreadable block condition must not pass.
                final boolean hasBlockCond = json.has("block_condition") && json.get("block_condition").isJsonObject();
                final ConditionParser.BlockPosCondition blockCond = hasBlockCond
                    ? ConditionParser.compileInBlockPredicate(json.getAsJsonObject("block_condition"), ctx)
                    : null;
                if (hasBlockCond && blockCond == null) {
                    com.cyberday1.neoorigins.compat.CompatWarningCollector.recordUnsupportedCondition(
                        "raycast", ctx, "block_condition could not be read — never matches");
                    return p -> false;
                }
                return p -> {
                    var from = p.getEyePosition();
                    var to = from.add(p.getLookAngle().scale(distance));
                    var hit = p.level().clip(new net.minecraft.world.level.ClipContext(
                        from, to, blockShape, fluidMode, p));
                    if (entities) {
                        // A wall or a nearer non-matching mob occludes the requested target.
                        // Trace first, then run the predicate once, outside the world query.
                        var end = hit.getLocation();
                        var bounds = p.getBoundingBox().expandTowards(end.subtract(from)).inflate(1.0);
                        var found = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(
                            p, from, end, bounds,
                            e -> e != p && e instanceof net.minecraft.world.entity.LivingEntity
                                && e.isAlive() && !e.isSpectator(),
                            from.distanceToSqr(end));
                        return found != null && (filter == null || filter.test(p, found.getEntity()));
                    }
                    if (hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) return false;
                    return blockCond == null || blockCond.test(p.level(), hit.getBlockPos());
                };
            },
            List.of(
                new FieldSpec("block", FormFieldSpec.Kind.BOOLEAN, false).def(true)
                    .doc("Set false together with entity true to check living targets instead of blocks."),
                new FieldSpec("entity", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("With block false, test the nearest visible living target."),
                new FieldSpec("bientity_condition", FormFieldSpec.Kind.REF, false).ref("condition.schema.json")
                    .doc("Optional test on the player and the traced entity. Unsupported filters never match."),
                new FieldSpec("distance", FormFieldSpec.Kind.NUMBER, false).def(10.0)
                    .doc("How far to trace, in blocks (default 10, as on the raycast action)."),
                new FieldSpec("shape_type", FormFieldSpec.Kind.ENUM, false).def("visual")
                    .options("visual", "outline", "collider")
                    .doc("Block shape for the trace: visual (default), outline or collider. visual and collider pass through crops, saplings, short grass and flowers; use outline to hit them."),
                new FieldSpec("fluid_handling", FormFieldSpec.Kind.ENUM, false).def("none")
                    .options("none", "source_only", "any")
                    .doc("How fluids are treated (default none)."),
                new FieldSpec("block_condition", FormFieldSpec.Kind.REF, false)
                    .ref("block_condition.schema.json")
                    .doc("Condition on the block the trace hits. Without one, any block hit passes. Nothing hit within distance always fails.")));
        // daytime — vanilla day window (0–13000 of the 24000-tick day).
        define("daytime",
            (json, ctx) -> p -> p.level().getDayTime() % 24000L < 13000L, List.of());
        // night — vanilla night window (>= 13000 of the day).
        define("night",
            (json, ctx) -> p -> p.level().getDayTime() % 24000L >= 13000L, List.of());
        // in_rain: rain falling on the player, by vanilla's Entity.isInRain rule.
        // Umbrella-aware: an umbrella held in either hand or worn in a
        // Curios/Accessories slot shields the player from rain, mirroring
        // exposed_to_sun's sun shielding, so rain-damage origins (Wet Fur, True
        // Hydrophobia) stop hurting while carrying one. What counts as an umbrella
        // is decided by ConditionParser (the neoorigins:umbrellas item tag, plus
        // Vampires Need Umbrellas items when that mod is installed).
        define("in_rain", (json, ctx) -> p -> {
            if (!(p.level() instanceof ServerLevel sl)) return false;
            if (p.isPassenger()) return false;
            if (ConditionParser.neoorigins$isHoldingUmbrella(p)) return false;
            return ConditionParser.isRainedOn(sl, p);
        }, List.of());
        // exposed_to_sky: open sky directly above the player's feet block, or
        // the eye block with "at": "eyes" (issue #151). Any other "at" reads feet.
        define("exposed_to_sky", (json, ctx) -> {
            boolean eyes = json.has("at") && json.get("at").isJsonPrimitive()
                && "eyes".equalsIgnoreCase(json.get("at").getAsString());
            return p -> {
                if (!(p.level() instanceof ServerLevel sl)) return false;
                return sl.canSeeSky(eyes ? BlockPos.containing(p.getEyePosition()) : p.blockPosition());
            };
        }, List.of(
            new FieldSpec("at", FormFieldSpec.Kind.ENUM, false).def("feet")
                .options("feet", "eyes")
                .doc("Which block to test: feet (default) or eyes. Eye height follows pose (sneaking, swimming) and size changes (size_scaling, Pehkui); a very small entity's eyes can sit in its feet block, and then eyes answers the same as feet. Any other value reads feet.")));
        // thundering — thunderstorm with rain falling at the player's position.
        define("thundering", (json, ctx) -> p -> {
            if (!(p.level() instanceof ServerLevel sl)) return false;
            return sl.isThundering() && ConditionParser.isRainedOn(sl, p);
        }, List.of());

        // ---- Numeric comparison conditions (delegate to ConditionParser helpers) ----
        // Each delegates to the lifted package-private parse* helper so behaviour is
        // byte-identical; the FieldSpec list is transcribed from the helper's reads
        // and the hand-written schema (D2). All share the comparison/compare_to shape.
        define("health",
            (json, ctx) -> ConditionParser.parseHealth(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Health value threshold (default 0).")));
        // hardness — destroy-hardness of the block in context (raycast block_action
        // gate, or the looked-at block as fallback). Used by Mage spell_break etc.
        define("hardness",
            (json, ctx) -> ConditionParser.parseHardness(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Block hardness threshold (default 0).")));
        define("food_level", List.of("food"),
            (json, ctx) -> ConditionParser.parseFoodLevel(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Food-level threshold (default 0).")));
        define("saturation_level",
            (json, ctx) -> ConditionParser.parseSaturationLevel(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Saturation threshold (default 0).")));
        define("relative_health",
            (json, ctx) -> ConditionParser.parseRelativeHealth(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Health ratio threshold 0..1 (default 0).")));
        define("fall_distance",
            (json, ctx) -> ConditionParser.parseFallDistance(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Fall-distance threshold (default 0).")));
        // light_level and brightness share parseLightLevel but are BOTH first-class
        // picker entries (both in KNOWN_TYPES), so each is its own canonical
        // descriptor sharing the factory — not an alias-set (an alias would drop a
        // counted picker type). Same rationale for xp_level / xp_levels below.
        java.util.List<FieldSpec> lightFields = List.of(
            comparison(">=", "Comparison operator (default >=)."),
            compareTo(FormFieldSpec.Kind.INTEGER, 0, "Light-level threshold 0..15 (default 0)."),
            new FieldSpec("light_type", FormFieldSpec.Kind.ENUM, false)
                .options("sky", "block", "any").def("any")
                .doc("Which light layer to sample (default any/max local brightness)."));
        define("light_level", (json, ctx) -> ConditionParser.parseLightLevel(json), lightFields);
        define("brightness", (json, ctx) -> ConditionParser.parseLightLevel(json), lightFields);
        define("temperature",
            (json, ctx) -> ConditionParser.parseTemperature(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Biome base-temperature threshold (default 0).")));
        // body_temperature — compares a player's Cold Sweat (cold_sweat) temperature
        // reading against `compare_to`. SOFT dep: every Cold-Sweat-typed reference is
        // isolated in compat.coldsweat.ColdSweatBridge and only class-loaded behind the
        // ModList.isLoaded("cold_sweat") gate below. When Cold Sweat is absent the
        // condition fails CLOSED (always false) with a logged warning, so packs that
        // use it on servers without the mod degrade gracefully rather than crashing.
        // Gate the power with "required_mods":["cold_sweat"] to avoid loading it at all.
        // (Named body_temperature, not temperature, because neoorigins:temperature is
        // already the biome base-temperature condition above.)
        define("body_temperature",
            (json, ctx) -> {
                String traitName = json.has("trait") ? json.get("trait").getAsString() : "core";
                String comp = json.has("comparison") ? json.get("comparison").getAsString() : ">=";
                double target = json.has("compare_to") ? json.get("compare_to").getAsDouble() : 0.0;
                ComparisonType comparison = ComparisonType.fromString(comp);
                return player -> {
                    if (!net.neoforged.fml.ModList.get().isLoaded("cold_sweat")) {
                        NeoOrigins.LOGGER.warn(
                            "[Cold Sweat] body_temperature condition in '{}' requires Cold Sweat (cold_sweat), which isn't installed — condition is false. Gate it with \"required_mods\": [\"cold_sweat\"].",
                            ctx);
                        return false;
                    }
                    double reading = com.cyberday1.neoorigins.compat.coldsweat.ColdSweatBridge.get(player, traitName);
                    return comparison.test(reading, target);
                };
            },
            List.of(
                new FieldSpec("trait", FormFieldSpec.Kind.ENUM, false)
                    .options("core", "base", "world", "heat_resistance", "cold_resistance",
                             "heat_dampening", "cold_dampening", "freezing_point", "burning_point", "rate")
                    .def("core")
                    .doc("Which Cold Sweat temperature trait to read (default `core`). `core` is the player's body temp on a roughly -100 (freezing death) … +100 (burning death) scale, 0 = neutral. `base`/`world` use the ambient scale. `heat_resistance`/`cold_resistance`/`heat_dampening`/`cold_dampening` are 0..1-ish resistances. `freezing_point`/`burning_point` are the body-temp thresholds; `rate` is the change-rate multiplier."),
                comparison(">=", "Comparison operator (default >=)."),
                compareTo(FormFieldSpec.Kind.NUMBER, 0.0,
                    "The threshold the reading is compared against. For `core`, e.g. `compare_to: 50, comparison: \">=\"` is true once the player is getting dangerously hot; `compare_to: -50, comparison: \"<=\"` catches dangerous cold.")));
        define("armor_value",
            (json, ctx) -> ConditionParser.parseArmorValue(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Armor-value threshold (default 0).")));
        define("amount",
            (json, ctx) -> ConditionParser.parseAmount(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Threshold (standalone: compared against health; default 0).")));
        define("height",
            (json, ctx) -> ConditionParser.parseHeight(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "World Y-position threshold (default 0).")));
        // xp_level / xp_levels — both in KNOWN_TYPES, so both canonical (see note above).
        java.util.List<FieldSpec> xpLevelFields = List.of(
            comparison(">=", "Comparison operator (default >=)."),
            compareTo(FormFieldSpec.Kind.INTEGER, 0, "Experience-level threshold (default 0)."));
        define("xp_level", (json, ctx) -> ConditionParser.parseXpLevel(json), xpLevelFields);
        define("xp_levels", (json, ctx) -> ConditionParser.parseXpLevel(json), xpLevelFields);
        define("xp_points",
            (json, ctx) -> ConditionParser.parseXpPoints(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.INTEGER, 0, "Total-experience threshold (default 0).")));
        define("fluid_height",
            (json, ctx) -> ConditionParser.parseFluidHeight(json, ctx),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Fluid-height threshold (default 0)."),
                    new FieldSpec("fluid", FormFieldSpec.Kind.STRING, false)
                        .doc("Fluid to measure: a fluid id, fluid type id or fluid tag (#tag), modded ones included. Absent: the tallest fluid of any kind.")));

        // ---- Identifier / tag conditions (delegate to ConditionParser helpers) ----
        define("dimension",
            (json, ctx) -> ConditionParser.parseDimension(json),
            List.of(new FieldSpec("dimension", FormFieldSpec.Kind.STRING, false)
                .doc("Dimension id the player must be in (absent → always true).")));
        define("in_tag",
            (json, ctx) -> ConditionParser.parseInTag(json),
            List.of(new FieldSpec("tag", FormFieldSpec.Kind.STRING, false)
                .doc("A biome tag or a player tag granted through modify_type_tag. Omit to always pass.")));
        define("submerged_in",
            (json, ctx) -> ConditionParser.parseSubmergedIn(json, ctx),
            List.of(new FieldSpec("fluid", FormFieldSpec.Kind.STRING, false)
                        .doc("Fluid to test: a fluid id, fluid type id or fluid tag (#tag), modded ones included. Absent: any fluid."),
                    new FieldSpec("at", FormFieldSpec.Kind.ENUM, false).def("eyes")
                        .options("eyes", "feet")
                        .doc("Where the fluid must be: eyes (default) or feet, where any fluid in the hitbox counts, so wading in 1-deep fluid passes. Any other value reads eyes.")));
        define("entity_group",
            (json, ctx) -> {
                var group = TargetConditionParser.parseEntityGroup(json);
                return player -> group.test(player, player);
            },
            List.of(new FieldSpec("group", FormFieldSpec.Kind.STRING, true)
                .doc("Legacy mob group such as undead, including groups granted by entity_group powers.")));
        define("entity_type",
            (json, ctx) -> ConditionParser.parseEntityType(json),
            List.of(new FieldSpec("entity_type", FormFieldSpec.Kind.STRING, false)
                        .doc("Entity-type id or #tag. A bare id means minecraft:. The holder is always minecraft:player. Absent: always true."),
                    new FieldSpec("type_id", FormFieldSpec.Kind.STRING, false)
                        .doc("Alias for entity_type, read when entity_type is absent.")));
        define("enchantment",
            (json, ctx) -> ConditionParser.parseEnchantment(json),
            List.of(new FieldSpec("enchantment", FormFieldSpec.Kind.STRING, false)
                        .doc("Enchantment id to look for across equipped items (absent → always true)."),
                    comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.INTEGER, 1, "Enchantment-level threshold (default 1).")));

        // ---- Damage-source conditions (read DamageSource from HitTakenContext) ----
        define("from_fire", (json, ctx) -> ConditionParser.parseFromFire(), List.of());
        define("from_projectile", (json, ctx) -> ConditionParser.parseFromProjectile(), List.of());
        define("from_explosion", (json, ctx) -> ConditionParser.parseFromExplosion(), List.of());
        define("damage_type",
            (json, ctx) -> ConditionParser.parseDamageType(json),
            List.of(new FieldSpec("damage_type", FormFieldSpec.Kind.STRING, false)
                .doc("Damage-type id the incoming damage must match (absent → false).")));
        define("damage_tag",
            (json, ctx) -> ConditionParser.parseDamageTag(json),
            List.of(new FieldSpec("tag", FormFieldSpec.Kind.STRING, false)
                .doc("Damage-type tag the incoming damage must be in (absent → false).")));
        // damage_name / name — `name` is a synonym (not in KNOWN_TYPES → alias).
        define("damage_name", List.of("name"),
            (json, ctx) -> ConditionParser.parseDamageName(json),
            List.of(new FieldSpec("name", FormFieldSpec.Kind.STRING, false)
                .doc("Damage-source message id to match, case-insensitive (absent → false).")));

        // ---- Bientity conditions (read target from current dispatch context) ----
        define("distance",
            (json, ctx) -> ConditionParser.parseDistance(json),
            List.of(comparison("<=", "Comparison operator (default <=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Distance threshold to the target (default 0).")));
        // distance_from_coordinates — player's distance from a reference point
        // (world_origin/world_spawn) + offset, via cube/star/sphere metric.
        define("distance_from_coordinates",
            (json, ctx) -> ConditionParser.parseDistanceFromCoordinates(json),
            List.of(comparison("==", "Comparison operator (default ==)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Distance threshold (required in practice)."),
                    new FieldSpec("reference", FormFieldSpec.Kind.ENUM, false)
                        .options("world_origin", "world_spawn").def("world_origin")
                        .doc("Reference point: world_origin (0,0,0) or world_spawn (default world_origin)."),
                    new FieldSpec("offset", FormFieldSpec.Kind.STRING, false)
                        .doc("Per-axis {x,y,z} offset added to the reference point."),
                    new FieldSpec("shape", FormFieldSpec.Kind.ENUM, false)
                        .options("cube", "star", "sphere").def("cube")
                        .doc("Distance metric: cube (Chebyshev), star (Manhattan), sphere (Euclidean). Default cube."),
                    new FieldSpec("ignore_x", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                        .doc("Exclude the X axis from the distance (default false)."),
                    new FieldSpec("ignore_y", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                        .doc("Exclude the Y axis from the distance (default false)."),
                    new FieldSpec("ignore_z", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                        .doc("Exclude the Z axis from the distance (default false)."),
                    new FieldSpec("result_on_the_wrong_dimension", FormFieldSpec.Kind.NUMBER, false)
                        .doc("Distance value substituted when off the reference's dimension (absent → use real distance).")));
        define("can_see", (json, ctx) -> ConditionParser.parseCanSee(), List.of());
        define("equal", (json, ctx) -> ConditionParser.parseEqual(), List.of());
        define("owner", (json, ctx) -> ConditionParser.parseOwner(), List.of());
        define("target_type",
            (json, ctx) -> ConditionParser.parseTargetType(json),
            List.of(new FieldSpec("entity_type", FormFieldSpec.Kind.STRING, false)
                        .doc("Target entity-type id, or #tag (absent → false)."),
                    new FieldSpec("type_id", FormFieldSpec.Kind.STRING, false)
                        .doc("Alias for entity_type, read when entity_type is absent.")));
        define("target_group",
            (json, ctx) -> ConditionParser.parseTargetGroup(json),
            List.of(new FieldSpec("group", FormFieldSpec.Kind.STRING, false)
                .doc("Vanilla mob category/group the target must be in (absent → false).")));
        define("in_set",
            (json, ctx) -> ConditionParser.parseInSet(json, ctx),
            List.of(new FieldSpec("set", FormFieldSpec.Kind.STRING, true)
                .doc("Entity-set key on the actor; true iff the target's UUID is in it.")));

        // ---- Meta / world conditions (delegate to ConditionParser helpers) ----
        define("time_of_day",
            (json, ctx) -> ConditionParser.parseTimeOfDay(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.INTEGER, 0, "Day-time tick threshold 0..23999 (default 0).")));
        define("weather",
            (json, ctx) -> ConditionParser.parseWeather(json),
            List.of(new FieldSpec("state", FormFieldSpec.Kind.ENUM, false)
                        .options("clear", "rain", "raining", "thunder", "thundering").def("clear")
                        .doc("Weather state to match — rain/raining and thunder/thundering are synonyms (also accepts the `value` field; default clear)."),
                    new FieldSpec("value", FormFieldSpec.Kind.ENUM, false)
                        .options("clear", "rain", "raining", "thunder", "thundering")
                        .doc("Alias for state.")));
        define("moon_phase",
            (json, ctx) -> ConditionParser.parseMoonPhase(json),
            List.of(comparison("==", "Comparison operator (default ==)."),
                    compareTo(FormFieldSpec.Kind.INTEGER, 0, "Moon phase 0..7 (0 = full moon, 4 = new moon; default 0).")));
        define("nbt",
            (json, ctx) -> ConditionParser.parseNbt(json),
            List.of(new FieldSpec("nbt", FormFieldSpec.Kind.STRING, false)
                .doc("Key the player's persistent data must contain (absent → always true).")));
        define("scoreboard",
            (json, ctx) -> ConditionParser.parseScoreboard(json),
            List.of(new FieldSpec("objective", FormFieldSpec.Kind.STRING, false)
                        .doc("Scoreboard objective to read the player's score from (absent → false)."),
                    comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.INTEGER, 0, "Score threshold (default 0).")));
        define("statistic",
            (json, ctx) -> ConditionParser.parseStatistic(json, ctx),
            List.of(new FieldSpec("statistic", FormFieldSpec.Kind.MIXED, false)
                        .doc("Stat to read. Either a plain id — `minecraft:time_since_rest`, which implies the `minecraft:custom` category — or an object `{ \"type\": \"minecraft:killed\", \"stat\": \"minecraft:zombie\" }`. Categories: custom, mined, crafted, used, broken, picked_up, dropped, killed, killed_by. Absent or unresolvable → false."),
                    new FieldSpec("stat", FormFieldSpec.Kind.MIXED, false)
                        .doc("Alias for statistic (the Apoli field name); same plain-id or object shape."),
                    comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.INTEGER, 0, "Statistic threshold (default 0).")));
        define("command",
            (json, ctx) -> ConditionParser.parseCommand(json, ctx),
            List.of(new FieldSpec("command", FormFieldSpec.Kind.STRING, false)
                        .doc("Command to run; compared against its return value (blank → false)."),
                    comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.INTEGER, 1, "Threshold for the command's return value (default 1).")));
        define("air",
            (json, ctx) -> ConditionParser.parseAir(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Air-supply threshold 0..300 (default 0).")));
        var effectFields = List.of(
            new FieldSpec("effect", FormFieldSpec.Kind.STRING, true)
                .doc("Mob effect id required on the player or living target."),
            new FieldSpec("amplifier", FormFieldSpec.Kind.INTEGER, false)
                .doc("Exact zero-based amplifier. Overrides the lower and upper bounds."),
            new FieldSpec("min_amplifier", FormFieldSpec.Kind.INTEGER, false)
                .doc("Lowest acceptable amplifier, inclusive. Level I is 0."),
            new FieldSpec("max_amplifier", FormFieldSpec.Kind.INTEGER, false)
                .doc("Highest acceptable amplifier, inclusive. Omit for no upper limit."));
        define("status_effect", (json, ctx) -> ConditionParser.parseStatusEffect(json), effectFields);
        define("has_effect", (json, ctx) -> ConditionParser.parseHasEffect(json), effectFields);
        // replacable / replaceable — only `replacable` is in KNOWN_TYPES; `replaceable`
        // is a spelling synonym (not a picker entry) → alias, not a counted type.
        define("replacable", List.of("replaceable"),
            (json, ctx) -> ConditionParser.parseReplaceable(json), List.of());
        define("power",
            (json, ctx) -> ConditionParser.parsePower(json, ctx),
            List.of(new FieldSpec("power", FormFieldSpec.Kind.STRING, true)
                .doc("Power id the player must have been granted.")));
        // origin — true when the player currently has the given origin (optionally
        // scoped to one layer). Mirrors Apoli's origins:origin entity condition.
        define("origin",
            (json, ctx) -> ConditionParser.parseOrigin(json, ctx),
            List.of(new FieldSpec("origin", FormFieldSpec.Kind.STRING, true)
                        .doc("Origin id the player must currently have."),
                    new FieldSpec("layer", FormFieldSpec.Kind.STRING, false)
                        .doc("Restrict the match to a single origin layer (absent → any layer).")));

        // ---- Power / resource / cooldown conditions (delegate to ConditionParser) ----
        // resource / resource_level — compares a power's stored resource value.
        // `resource_level` is a true synonym (absent from KNOWN_TYPES) → alias.
        define("resource", List.of("resource_level"),
            (json, ctx) -> ConditionParser.parseResource(json, ctx),
            List.of(new FieldSpec("resource", FormFieldSpec.Kind.STRING, true)
                        .doc("Resource power id whose stored value to read."),
                    comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.INTEGER, 0, "Resource-value threshold (default 0).")));
        // cooldown — true when the named power is NOT on cooldown (absent power → always true).
        define("cooldown",
            (json, ctx) -> ConditionParser.parseCooldown(json),
            List.of(new FieldSpec("power", FormFieldSpec.Kind.STRING, false)
                .doc("Power id whose cooldown to test (absent → always true).")));
        // power_active — true when the named (or wildcard) toggle power is on.
        define("power_active",
            (json, ctx) -> ConditionParser.parsePowerActive(json, ctx),
            List.of(new FieldSpec("power", FormFieldSpec.Kind.STRING, true)
                .doc("Power id to test: true while the player has the power, it is switched on (for a toggle) and its conditions pass; a `*` wildcard suffix-matches toggle keys.")));
        // power_type — true when any granted power's type matches the given id.
        define("power_type",
            (json, ctx) -> ConditionParser.parsePowerType(json, ctx),
            List.of(new FieldSpec("power_type", FormFieldSpec.Kind.STRING, false)
                        .doc("Power-type id to match across granted powers (also accepts `id`; bare → origins: prefixed)."),
                    new FieldSpec("id", FormFieldSpec.Kind.STRING, false)
                        .doc("Alias for power_type.")));

        // ---- Block / position conditions (delegate to ConditionParser) ----
        // The nested block_condition / item_condition shapes are lifted as-is — the
        // descriptor factory carries the existing parse logic verbatim (no parser
        // normalization). FieldSpecs transcribe the hand-written schema branches.
        // on_block — block beneath the player matches the nested block_condition.
        define("on_block",
            (json, ctx) -> ConditionParser.parseOnBlock(json, ctx),
            List.of(new FieldSpec("block_condition", FormFieldSpec.Kind.REF, false)
                .ref("block_condition.schema.json")
                .doc("Nested block condition (block id / in_tag / and / or) tested against the block below; absent → on any ground.")));
        // block — block at the player's position matches an id or tag.
        define("block",
            (json, ctx) -> ConditionParser.parseBlockCondition(json, ctx),
            List.of(new FieldSpec("block_condition", FormFieldSpec.Kind.REF, false)
                        .ref("block_condition.schema.json")
                        .doc("Optional nested block condition wrapper; otherwise the fields are read off the root."),
                    new FieldSpec("block", FormFieldSpec.Kind.STRING, false)
                        .doc("Block id the block at the player's position must match (also accepts `id`)."),
                    new FieldSpec("tag", FormFieldSpec.Kind.STRING, false)
                        .doc("Block tag the block at the player's position must be in (absent block+tag → always true).")));
        // in_block — block at the player's position matches the nested condition.
        define("in_block",
            (json, ctx) -> ConditionParser.parseInBlock(json, ctx),
            List.of(new FieldSpec("block_condition", FormFieldSpec.Kind.REF, false)
                .ref("block_condition.schema.json")
                .doc("Nested block condition with `block`/`id`; absent → always true.")));
        // offset — a block condition tested at a shifted position.
        define("offset",
            (json, ctx) -> ConditionParser.parseOffset(json, ctx),
            List.of(new FieldSpec("condition", FormFieldSpec.Kind.REF, true)
                        .ref("block_condition.schema.json")
                        .doc("Block condition tested at the shifted position."),
                    new FieldSpec("x", FormFieldSpec.Kind.INTEGER, false).def(0)
                        .doc("X offset in blocks, from the targeted block or else the player's own block."),
                    new FieldSpec("y", FormFieldSpec.Kind.INTEGER, false).def(0)
                        .doc("Y offset in blocks, from the targeted block or else the player's own block."),
                    new FieldSpec("z", FormFieldSpec.Kind.INTEGER, false).def(0)
                        .doc("Z offset in blocks, from the targeted block or else the player's own block.")));
        // climbing_gate — internal state machine emitted by the compat translator
        // for conditioned origins:climbing powers (condition + hold_condition).
        define("climbing_gate",
            (json, ctx) -> ConditionParser.parseClimbingGate(json, ctx),
            List.of(new FieldSpec("condition", FormFieldSpec.Kind.REF, false)
                        .ref("condition.schema.json")
                        .doc("Entity condition that activates climbing; absent → always active."),
                    new FieldSpec("hold_condition", FormFieldSpec.Kind.REF, false)
                        .ref("condition.schema.json")
                        .doc("Entity condition that must also pass for the climb to continue during the 5-tick grace after `condition` fails (evaluated while airborne); absent → the grace runs its full 5 ticks."),
                    new FieldSpec("allow_holding", FormFieldSpec.Kind.BOOLEAN, false).def(true)
                        .doc("Whether an active climb gets the 5-tick grace after `condition` fails (default true). The climb continues for up to 5 ticks (a quarter second), which smooths conditions that flicker such as collided_horizontally; Apoli stops at once.")));
        // in_block_anywhere — Apoli semantics: count block positions overlapped by
        // the player's bounding box that match, compared via comparison/compare_to.
        define("in_block_anywhere",
            (json, ctx) -> ConditionParser.parseInBlockAnywhere(json, ctx),
            List.of(new FieldSpec("block_condition", FormFieldSpec.Kind.REF, false)
                        .ref("block_condition.schema.json")
                        .doc("Nested block condition tested against every block the player's hitbox overlaps; absent → always true."),
                    new FieldSpec("comparison", FormFieldSpec.Kind.ENUM, false)
                        .options("==", "!=", ">", ">=", "<", "<=").def(">=")
                        .doc("Comparison operator against the overlap count (default >=)."),
                    new FieldSpec("compare_to", FormFieldSpec.Kind.INTEGER, false).def(1)
                        .doc("Overlap-count threshold (default 1).")));
        // equipped_item — item in the given slot matches the nested item_condition.
        define("equipped_item",
            (json, ctx) -> ConditionParser.parseEquippedItem(json, ctx),
            List.of(new FieldSpec("equipment_slot", FormFieldSpec.Kind.ENUM, false)
                        .options("head", "chest", "legs", "feet", "mainhand", "offhand", "accessory").def("mainhand")
                        .doc("Equipment slot to inspect (default mainhand). `accessory` inspects equipped trinket slots from Curios and Accessories (Wisp Forest); both are soft deps."),
                    new FieldSpec("slot_type", FormFieldSpec.Kind.STRING, false)
                        .doc("Only used when equipment_slot is `accessory`: narrows to a named accessory/curio slot type (e.g. ring, belt, hands); absent → any accessory slot."),
                    new FieldSpec("item_condition", FormFieldSpec.Kind.REF, false)
                        .ref("item_condition.schema.json")
                        .doc("Nested item condition; absent → slot-presence check (any item present).")));
        // inventory — count inventory contents matching an item_condition and compare.
        define("inventory",
            (json, ctx) -> ConditionParser.parseInventory(json, ctx),
            List.of(new FieldSpec("inventory_types", FormFieldSpec.Kind.ARRAY, false)
                        .doc("Scan inventory, ender_chest or the named power inventory. Defaults to the player inventory."),
                    new FieldSpec("power", FormFieldSpec.Kind.STRING, false)
                        .doc("Inventory power whose stored items should be counted."),
                    new FieldSpec("slot", FormFieldSpec.Kind.STRING, false)
                        .doc("Limit a power inventory check to a slot such as container.4."),
                    new FieldSpec("slots", FormFieldSpec.Kind.ARRAY, false)
                        .doc("Count only these slots in a power inventory."),
                    new FieldSpec("process_mode", FormFieldSpec.Kind.ENUM, false)
                        .options("stacks", "items").def("stacks")
                        .doc("`stacks` counts matching stacks; `items` sums their stack counts."),
                    new FieldSpec("item_condition", FormFieldSpec.Kind.REF, false)
                        .ref("item_condition.schema.json")
                        .doc("Per-stack predicate; absent → any non-empty stack counts."),
                    new FieldSpec("comparison", FormFieldSpec.Kind.ENUM, false)
                        .options("==", "!=", ">", ">=", "<", "<=").def(">")
                        .doc("Comparison operator against the count (default >)."),
                    new FieldSpec("compare_to", FormFieldSpec.Kind.INTEGER, false).def(0)
                        .doc("Count threshold (default 0 — i.e. \"has at least one match\").")));
        // has_ingredient: a stack in range is crafted (up to `depth` levels) from the item/tag.
        define("has_ingredient",
            HasIngredientCondition::parse,
            List.of(new FieldSpec("item", FormFieldSpec.Kind.STRING, false)
                        .pattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Item id to look for among recipe inputs. Set exactly one of item or tag; neither or both never matches (logged)."),
                    new FieldSpec("tag", FormFieldSpec.Kind.STRING, false)
                        .pattern(TAG_OR_ID_PATTERN)
                        .doc("Item tag to look for among recipe inputs (an input accepting any item in the tag counts). Leading # optional."),
                    new FieldSpec("slot", FormFieldSpec.Kind.ENUM, false)
                        .options("held", "hotbar", "inventory").def("held")
                        .doc("Which stacks to check: `held` (main hand or offhand, default), `hotbar` (the 9 hotbar slots) or `inventory` (every main slot including the hotbar, plus the offhand). An unknown value is logged and reads held."),
                    new FieldSpec("depth", FormFieldSpec.Kind.INTEGER, false).def(1).range(1.0, 8.0)
                        .doc("Recipe levels to follow: 1 (default) checks a stack's own recipe inputs; higher values also follow those inputs' recipes. Clamped to 1 to 8; recipe cycles are safe."),
                    new FieldSpec("recipe_types", FormFieldSpec.Kind.ARRAY, false)
                        .itemPattern(RESOURCE_LOCATION_PATTERN)
                        .doc("Recipe type ids whose recipes count (default `[\"minecraft:crafting\"]`: shaped, shapeless and every other crafting-table recipe). Unknown ids are logged and skipped.")));
        // predicate — Apoli meta-wrapper compiling a vanilla MC predicate.
        define("predicate",
            (json, ctx) -> ConditionParser.parsePredicate(json, ctx),
            List.of(new FieldSpec("predicate_type", FormFieldSpec.Kind.ENUM, false)
                        .options("biome", "block_state", "entity_properties", "fluid_state", "item", "location", "damage")
                        .doc("Required for inline predicates. Omit for named predicates. Damage needs hit context."),
                    new FieldSpec("predicate", FormFieldSpec.Kind.MIXED, true)
                        .doc("A datapack predicate id or an inline object matching predicate_type."),
                    offsetField("offsetX"), offsetField("offsetY"), offsetField("offsetZ")));

        // ---- Context-aware conditions (read the active ActionContextHolder) ----
        // These fail closed (false) outside their event context; delegated as-is.
        // food_item_in_tag — current FOOD_EATEN stack is in the given tag (or matches id).
        define("food_item_in_tag",
            (json, ctx) -> ConditionParser.parseFoodItemInTag(json),
            List.of(new FieldSpec("tag", FormFieldSpec.Kind.STRING, false)
                .doc("Item tag (#-prefixed) the eaten stack must be in, or a bare item id to match exactly (absent → false).")));
        // food_item_id — current FOOD_EATEN stack matches the given item id exactly.
        define("food_item_id",
            (json, ctx) -> ConditionParser.parseFoodItemId(json),
            List.of(new FieldSpec("id", FormFieldSpec.Kind.STRING, false)
                .doc("Item id the eaten stack must match exactly (absent → false).")));
        // food_item_in_config_list — current FOOD_EATEN stack matches any id/#tag
        // in the named server config list (additive whitelist; e.g. modded fish).
        define("food_item_in_config_list",
            (json, ctx) -> ConditionParser.parseFoodItemInConfigList(json),
            List.of(new FieldSpec("key", FormFieldSpec.Kind.STRING, true)
                .doc("Config list key whose id/#tag entries the eaten stack must match "
                    + "(e.g. ocean_origins.extra_fish_foods); unknown key → false.")));
        // hit_taken_amount — current HIT_TAKEN damage amount vs a threshold.
        define("hit_taken_amount",
            (json, ctx) -> ConditionParser.parseHitTakenAmount(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Incoming-damage threshold (default 0).")));
        // hit_dealt_amount — current HIT_DEALT damage amount (most recent damage the
        // player dealt to a target) vs a threshold. Attacker-side mirror of hit_taken_amount.
        define("hit_dealt_amount",
            (json, ctx) -> ConditionParser.parseHitDealtAmount(json),
            List.of(comparison(">=", "Comparison operator (default >=)."),
                    compareTo(FormFieldSpec.Kind.NUMBER, 0.0, "Dealt-damage threshold (default 0).")));
        // no_minions_alive — player has no tracked minions of the given key.
        define("no_minions_alive",
            (json, ctx) -> ConditionParser.parseNoMinionsAlive(json),
            List.of(new FieldSpec("key", FormFieldSpec.Kind.STRING, false)
                .def("tamer:tamed")
                .doc("Minion-tracker key to count (default tamer:tamed).")));

        // ---- Proximity / combat / Origins++ conditions (delegate to ConditionParser) ----
        // cover / covered_by_block — a solid block within `distance` blocks above
        // the player (sky-blocked overhead). Apoli-parity pair: MoR Wood Elf uses
        // medievalorigins:cover via the namespace fallback. `covered_by_block` is
        // a true synonym → alias.
        define("cover", List.of("covered_by_block"),
            (json, ctx) -> ConditionParser.parseCovered(json),
            List.of(new FieldSpec("distance", FormFieldSpec.Kind.INTEGER, false).def(8)
                .doc("How many blocks above the player to scan for a non-air block (default 8, min 1).")));
        // close_to_ground — cover's downward twin: a collision-bearing block (or,
        // with include_fluid, any fluid) within `distance` blocks below the player.
        define("close_to_ground",
            (json, ctx) -> ConditionParser.parseCloseToGround(json),
            List.of(new FieldSpec("distance", FormFieldSpec.Kind.INTEGER, false).def(8)
                        .doc("How many blocks below the player's feet to scan for ground (default 8, min 1). The block the feet are in also counts."),
                    new FieldSpec("include_fluid", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                        .doc("When true, any fluid (water, lava, modded fluids, waterlogged blocks) also counts as ground.")));
        // near_block / block_in_radius — count matching blocks within radius and
        // compare against compare_to (Apoli defaults ">=" 1 = any match).
        // `block_in_radius` is a true synonym (absent from KNOWN_TYPES) → alias.
        define("near_block", List.of("block_in_radius"),
            (json, ctx) -> ConditionParser.parseNearBlock(json, ctx),
            List.of(new FieldSpec("radius", FormFieldSpec.Kind.INTEGER, false).def(4).range(1.0, 16.0)
                        .doc("Scan radius in blocks (default 4, clamped 1..16)."),
                    new FieldSpec("shape", FormFieldSpec.Kind.ENUM, false)
                        .options("cube", "star", "sphere").def("cube")
                        .doc("Scan volume shape (default cube)."),
                    new FieldSpec("block", FormFieldSpec.Kind.STRING, false)
                        .doc("Single block id to match."),
                    new FieldSpec("blocks", FormFieldSpec.Kind.ARRAY, false)
                        .itemPattern(RESOURCE_LOCATION_PATTERN)
                        .doc("List of block ids to match (any → counts)."),
                    new FieldSpec("tag", FormFieldSpec.Kind.STRING, false)
                        .doc("Single block tag to match (#-prefix optional)."),
                    new FieldSpec("tags", FormFieldSpec.Kind.ARRAY, false)
                        .itemPattern(TAG_OR_ID_PATTERN)
                        .doc("List of block tags to match (any → counts)."),
                    new FieldSpec("block_condition", FormFieldSpec.Kind.REF, false)
                        .ref("block_condition.schema.json")
                        .doc("Origins block_in_radius shape: nested block condition (block/in_tag/combinators/inverted). Requires at least one of block/blocks/tag/tags/block_condition."),
                    new FieldSpec("comparison", FormFieldSpec.Kind.ENUM, false)
                        .options("==", "!=", ">", ">=", "<", "<=").def(">=")
                        .doc("Comparison operator against the matching-block count (default >=)."),
                    new FieldSpec("compare_to", FormFieldSpec.Kind.INTEGER, false).def(1)
                        .doc("Count threshold (default 1 — i.e. \"any matching block nearby\").")));
        // near_entity — an entity of the given type/tag within distance (AABB scan).
        define("near_entity",
            (json, ctx) -> ConditionParser.parseNearEntity(json, ctx),
            List.of(new FieldSpec("entity_type", FormFieldSpec.Kind.STRING, true)
                        .doc("Entity-type id, or #tag, to look for nearby."),
                    new FieldSpec("distance", FormFieldSpec.Kind.NUMBER, false).def(8.0).range(1.0, 64.0)
                        .doc("Search distance in blocks (default 8, clamped 1..64).")));
        // nearby_entities — count nearby entities and compare the count. The
        // counting form of near_entity: same AABB scan, but it can express
        // "fewer than N" as well as "at least one".
        define("nearby_entities",
            (json, ctx) -> ConditionParser.parseNearbyEntities(json, ctx),
            List.of(new FieldSpec("entity_type", FormFieldSpec.Kind.STRING, false)
                        .doc("Entity-type id, or #tag, to count."),
                    new FieldSpec("entity_types", FormFieldSpec.Kind.ARRAY, false)
                        .itemPattern(TAG_OR_ID_PATTERN)
                        .doc("List of entity-type ids or #tags to count (any → counts)."),
                    new FieldSpec("bientity_condition", FormFieldSpec.Kind.REF, false)
                        .ref("#")
                        .doc("Condition evaluated as (player, nearby entity); only matching entities count. A verb that cannot apply to a non-player entity fails the condition closed."),
                    new FieldSpec("distance", FormFieldSpec.Kind.NUMBER, false).def(16.0).range(1.0, 64.0)
                        .doc("Search distance in blocks (default 16, clamped 1..64)."),
                    new FieldSpec("radius", FormFieldSpec.Kind.NUMBER, false).range(1.0, 64.0)
                        .doc("Apoli spelling of distance; takes precedence when both are present."),
                    new FieldSpec("comparison", FormFieldSpec.Kind.ENUM, false)
                        .options("==", "!=", ">", ">=", "<", "<=").def(">=")
                        .doc("Comparison operator against the matching-entity count (default >=)."),
                    new FieldSpec("compare_to", FormFieldSpec.Kind.NUMBER, false).def(1.0)
                        .doc("Count threshold (default 1 — i.e. \"any matching entity nearby\").")));
        // near_villager — a villager within distance. Fairytale Origins verb,
        // not an Apoli one; wandering traders and zombie villagers don't count.
        define("near_villager",
            (json, ctx) -> ConditionParser.parseNearVillager(json),
            List.of(new FieldSpec("distance", FormFieldSpec.Kind.NUMBER, false).def(16.0).range(1.0, 64.0)
                        .doc("Search distance in blocks (default 16, clamped 1..64)."),
                    new FieldSpec("comparison", FormFieldSpec.Kind.ENUM, false)
                        .options("==", "!=", ">", ">=", "<", "<=").def(">=")
                        .doc("Comparison operator against the villager count (default >=)."),
                    new FieldSpec("compare_to", FormFieldSpec.Kind.NUMBER, false).def(1.0)
                        .doc("Villager-count threshold (default 1).")));
        // out_of_combat — at least `ticks` elapsed since the player last took damage.
        define("out_of_combat",
            (json, ctx) -> ConditionParser.parseOutOfCombat(json),
            List.of(new FieldSpec("ticks", FormFieldSpec.Kind.INTEGER, false).def(100).range(0.0, null)
                .doc("Ticks since last damage required (default 100 = 5 s).")));
        // actor_condition — unwrap and evaluate the inner condition on the player.
        define("actor_condition",
            (json, ctx) -> ConditionParser.parseActorCondition(json, ctx),
            List.of(new FieldSpec("condition", FormFieldSpec.Kind.REF, true)
                .ref("#")
                .doc("Inner condition evaluated on the actor (the player).")));
        // target_condition: evaluate the inner condition on the context target.
        define("target_condition",
            (json, ctx) -> ConditionParser.parseTargetCondition(json, ctx),
            List.of(new FieldSpec("condition", FormFieldSpec.Kind.REF, true)
                .ref("#")
                .doc("Inner condition evaluated on the context target (the entity hit, struck, killed or interacted with). False when no target resolves.")));
        // advancement — player has completed the given advancement.
        define("advancement",
            (json, ctx) -> ConditionParser.parseAdvancement(json, ctx),
            List.of(new FieldSpec("advancement", FormFieldSpec.Kind.STRING, true)
                .doc("Advancement id the player must have completed.")));

        // ---- Config / environment conditions (delegate to ConditionParser) ----
        // config_flag — live value of a named config tunable (unknown key → true).
        define("config_flag",
            (json, ctx) -> ConditionParser.parseConfigFlag(json),
            List.of(new FieldSpec("key", FormFieldSpec.Kind.STRING, false)
                .doc("Config-flag key whose live boolean to return (unknown key → true, with a warning).")));
        // exposed_to_sun — player in open, unprotected daylight (umbrella/helmet aware).
        define("exposed_to_sun",
            (json, ctx) -> ConditionParser.parseExposedToSun(json),
            List.of());

        // biome — TRIPLE-SHAPE (lift-and-shift of parseBiome; NOT normalized — all
        // three shapes parse exactly as before). The factory delegates verbatim; the
        // FieldSpec list is the oneOf-style union of the shapes, mirroring the
        // apply_effect precedent:
        //   (1) `biome`     — exact biome id at the player's position.
        //   (2) `tag`/`biome_tag` — biome tag membership (`biome_tag` is a synonym
        //                     field read by frostborn/piglin/strider JSONs).
        //   (3) `condition` — nested sub-condition in its own small biome grammar
        //                     (see ConditionParser.parseBiomeSubCondition); unknown
        //                     sub-types fail closed.
        // Precedence (id > tag > condition > always-true) is enforced inside the
        // parser, not the schema. None of the shapes hard-fails → all optional.
        define("biome",
            (json, ctx) -> ConditionParser.parseBiome(json),
            List.of(
                new FieldSpec("biome", FormFieldSpec.Kind.STRING, false)
                    .doc("Exact biome id at the player's position (shape 1; highest precedence)."),
                new FieldSpec("tag", FormFieldSpec.Kind.STRING, false)
                    .doc("Biome tag the player's biome must be in (shape 2)."),
                new FieldSpec("biome_tag", FormFieldSpec.Kind.STRING, false)
                    .doc("Synonym for `tag` used by several built-in JSONs (shape 2)."),
                new FieldSpec("condition", FormFieldSpec.Kind.OBJECT, false)
                    .doc("Nested biome sub-condition (shape 3). Its own small grammar, separate from the "
                        + "entity conditions: `in_tag` (biome tag), `temperature` (comparison/compare_to on "
                        + "base temperature), `precipitation` (none/rain/snow at the player's block), "
                        + "`high_humidity` (downfall above 0.85), `biome` (nested exact-id or tag form), "
                        + "`constant`, and the `and`/`all_of`, `or`/`any_of`, `not` combinators. Each honours "
                        + "`inverted`. Anything else fails closed. Absent all of biome/tag/biome_tag/condition "
                        + "→ always true.")));

        // ---- Boolean combinators (recursive; delegate to ConditionParser) ----
        // These mirror the action side's and/if_else/choice combinators: pure
        // recursive delegators that parse() their sub-conditions. Block-condition
        // and/or is a SEPARATE code path (ConditionParser#compileInBlockPredicate).
        // The condition switch fully retires with these three.
        // and — every sub-condition in `conditions` must pass (empty/absent → true).
        // `all_of` is the Apoli 2.9+ rename of `and` (Origins 1.10+ packs use it);
        // alias, not a counted type — origins:all_of/apoli:all_of canonicalize to
        // neoorigins:all_of and dispatch here.
        define("and", List.of("all_of"),
            (json, ctx) -> ConditionParser.parseAnd(json, ctx),
            List.of(new FieldSpec("conditions", FormFieldSpec.Kind.REF, true)
                .ref("#").itemsRef("#")
                .doc("One condition or a list. All must pass. An empty list passes.")));
        // or — at least one sub-condition in `conditions` must pass (empty/absent → false).
        // `any_of` is the Apoli 2.9+ rename of `or` — alias, same factory.
        define("or", List.of("any_of"),
            (json, ctx) -> ConditionParser.parseOr(json, ctx),
            List.of(new FieldSpec("conditions", FormFieldSpec.Kind.REF, true)
                .ref("#").itemsRef("#")
                .doc("One condition or a list. At least one must pass. An empty list fails.")));
        // not — negate the single nested `condition` (missing condition fails closed).
        define("not",
            (json, ctx) -> ConditionParser.parseNot(json, ctx),
            List.of(new FieldSpec("condition", FormFieldSpec.Kind.REF, true)
                .ref("#")
                .doc("Nested condition whose result is negated.")));
        // delay — debounce the nested `condition` on world game time (stateful per player).
        define("delay",
            (json, ctx) -> ConditionParser.parseDelay(json, ctx),
            List.of(new FieldSpec("condition", FormFieldSpec.Kind.REF, true)
                        .ref("#")
                        .doc("Nested condition to debounce."),
                    new FieldSpec("delay_true_ticks", FormFieldSpec.Kind.INTEGER, false)
                        .def(0).range(0.0, null)
                        .doc("Ticks the nested condition must pass before this turns true (default 0: at once)."),
                    new FieldSpec("delay_false_ticks", FormFieldSpec.Kind.INTEGER, false)
                        .def(0).range(0.0, null)
                        .doc("Ticks this stays true after the nested condition stops passing (default 0: drops at once).")));
    }

    /** Descriptor for the given canonical {@code "neoorigins:<verb>"} id, or {@code null}. */
    public static ConditionType get(String canonicalType) {
        return BY_KEY.get(canonicalType);
    }

    /** All built-in condition descriptors, in registration order. */
    public static Map<ResourceLocation, ConditionType> descriptors() {
        return Collections.unmodifiableMap(DESCRIPTORS);
    }

    /**
     * Canonical {@code neoorigins:<verb>} id strings for every descriptor — the
     * type total the audit counts (aliases excluded, since an alias is not a
     * separate type).
     */
    public static java.util.Set<String> canonicalIds() {
        java.util.Set<String> ids = new java.util.TreeSet<>();
        for (ResourceLocation rl : DESCRIPTORS.keySet()) ids.add(rl.toString());
        return ids;
    }

    /**
     * Alias id strings across all descriptors (synonyms that dispatch to a
     * canonical verb). Surfaced so {@code SchemaFormCheck} can treat them as known
     * verbs in the {@code KNOWN_TYPES} parity check without counting them as
     * separate types.
     */
    public static java.util.Set<String> aliasIds() {
        java.util.Set<String> ids = new java.util.TreeSet<>();
        for (ConditionType t : DESCRIPTORS.values()) {
            for (ResourceLocation alias : t.aliases()) ids.add(alias.toString());
        }
        return ids;
    }

    /**
     * Backs {@code using_effective_tool}: is this player part-way through breaking
     * a block, holding the right tool to get its drops?
     *
     * <p>The mining half is read straight off {@code ServerPlayerGameMode} via
     * {@link com.cyberday1.neoorigins.mixin.ServerPlayerGameModeMiningAccessor} —
     * it is the only place the "currently destroying" flag and its position live.
     * Not mining is not an error, it is simply {@code false}: the condition asks
     * about a swing in progress, not about inventory contents.
     *
     * <p>The tool half is vanilla {@code Player#hasCorrectToolForDrops}, which is
     * also what Apoli calls, so blocks that need no tool at all answer true.
     *
     * <p>No null or type guard on the player: {@link EntityCondition} is declared
     * over {@code ServerPlayer}, and {@code ServerPlayer.gameMode} is a public
     * final field assigned in the constructor.
     */
    private static boolean usingEffectiveTool(net.minecraft.server.level.ServerPlayer player) {
        var mining = (com.cyberday1.neoorigins.mixin.ServerPlayerGameModeMiningAccessor)
            player.gameMode;
        if (!mining.neoorigins$isDestroyingBlock()) return false;
        return player.hasCorrectToolForDrops(
            player.level().getBlockState(mining.neoorigins$getDestroyPos()));
    }
}
