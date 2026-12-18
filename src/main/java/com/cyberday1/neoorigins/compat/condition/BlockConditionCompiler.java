package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.compat.condition.ConditionParser.BlockPosCondition;
import com.cyberday1.neoorigins.compat.util.JsonHelpers;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Block, fluid and state predicates. Unsupported leaves defer to the caller’s failure policy. */
final class BlockConditionCompiler {
    private BlockConditionCompiler() {}

    /** The six face neighbours Apoli's {@code adjacent} scans. */
    private static final net.minecraft.core.Direction[] FACES = net.minecraft.core.Direction.values();

    /**
     * Recursively compiles an {@code origins:in_block} block_condition node into
     * a {@link BlockPosCondition}. Self-contained on purpose — kept separate
     * from the {@code action_on_event} block-predicate compiler. Returns
     * {@code null} for an unrecognised leaf so callers can fall back to
     * always-true. Honours a per-node {@code inverted} flag.
     */
    /**
     * True for a beacon with at least one pyramid level and an unobstructed beam,
     * the same test vanilla runs before handing out its effects
     * ({@code BeaconBlockEntity#tick}: {@code levels > 0 && !beamSections.isEmpty()}).
     *
     * <p>Both halves are needed. The beam comes from an upward sky scan that never
     * reads the base, and a beacon block is itself a beam block, so a bare beacon
     * under open sky has a beam section with no pyramid under it.
     */
    static boolean isActiveBeacon(net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        if (!level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.BEACON)) return false;
        if (!(level.getBlockEntity(pos)
                instanceof net.minecraft.world.level.block.entity.BeaconBlockEntity beacon)) return false;
        int levels = ((com.cyberday1.neoorigins.mixin.BeaconBlockEntityLevelsAccessor) beacon).neoorigins$getLevels();
        return beaconGrantsEffects(levels, beacon.getBeamSections().isEmpty());
    }

    /** Vanilla's gate, apart from the block entity: a pyramid AND an unobstructed beam. */
    static boolean beaconGrantsEffects(int levels, boolean beamEmpty) {
        return levels > 0 && !beamEmpty;
    }


    static BlockPosCondition compileInBlockPredicate(JsonObject bc, String contextId) {
        boolean inverted = bc.has("inverted") && bc.get("inverted").getAsBoolean();
        BlockPosCondition base = compileInBlockLeaf(bc, contextId);
        if (base == null) return null;
        return inverted ? (level, pos) -> !base.test(level, pos) : base;
    }

    static BlockPosCondition compileBlockLeaf(JsonObject bc, String contextId) {
        return compileInBlockLeaf(bc, contextId);
    }

    private static BlockPosCondition compileInBlockLeaf(JsonObject bc, String contextId) {
        String type = bc.has("type") ? bc.get("type").getAsString() : "";
        String bare = type.contains(":") ? type.substring(type.indexOf(':') + 1) : type;

        String blockId = bc.has("block") ? bc.get("block").getAsString()
                       : bc.has("id") ? bc.get("id").getAsString() : null;
        if ((bare.equals("block") || blockId != null) && blockId != null && !blockId.isBlank()) {
            Identifier bid = Identifier.parse(
                com.cyberday1.neoorigins.compat.LegacyBlockIds.remap(blockId));
            return (level, pos) -> BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).equals(bid);
        }
        // A `block` node may carry `tag` instead of `block`, as the Route B compiler already reads it.
        if ((bare.equals("in_tag") || bare.equals("block")) && bc.has("tag")) {
            TagKey<Block> tag = ConditionParser.parseBlockTag(bc.get("tag").getAsString());
            return (level, pos) -> level.getBlockState(pos).is(tag);
        }
        // fluid — test the FLUID occupying the position rather than the block.
        // Waterlogged blocks are the reason this is not the same as a `block`
        // match: a waterlogged slab is `minecraft:oak_slab` as a block and
        // `minecraft:water` as a fluid, and a "am I wet" power means the latter.
        // No fluid_condition (or an empty one) means any fluid at all (#180).
        if (bare.equals("fluid")) {
            JsonElement raw = bc.get("fluid_condition");
            if (raw == null || raw.isJsonNull()
                    || (raw.isJsonObject() && raw.getAsJsonObject().size() == 0)) {
                return (level, pos) -> !level.getFluidState(pos).isEmpty();
            }
            if (!raw.isJsonObject()) return null;
            java.util.function.Predicate<FluidState> fluidPred =
                compileFluidPredicate(raw.getAsJsonObject(), contextId);
            if (fluidPred == null) return null;
            return (level, pos) -> fluidPred.test(level.getFluidState(pos));
        }
        // light_level / exposed_to_sky need the light engine, which a bare
        // BlockGetter does not carry — every real caller hands us the entity's
        // Level, so narrow to it and match nothing if some future caller does
        // not. Silently answering true would put the fail-open bug straight back.
        if (bare.equals("light_level")) {
            ComparisonType comparison = ComparisonType.fromString(
                bc.has("comparison") ? bc.get("comparison").getAsString() : ">=");
            int target = bc.has("compare_to") ? bc.get("compare_to").getAsInt() : 0;
            String lightType = bc.has("light_type") ? bc.get("light_type").getAsString() : "";
            return (level, pos) -> {
                if (!(level instanceof Level l)) return false;
                int light = switch (lightType) {
                    case "sky"   -> l.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos);
                    case "block" -> l.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos);
                    default      -> l.getMaxLocalRawBrightness(pos);
                };
                return comparison.test(light, target);
            };
        }
        if (bare.equals("replaceable") || bare.equals("replacable")) {
            return (level, pos) -> level.getBlockState(pos).canBeReplaced();
        }
        if (bare.equals("exposed_to_sky")) {
            return (level, pos) -> level instanceof Level l && l.canSeeSky(pos);
        }
        // movement_blocking — "is this block solid enough to stand in the way".
        // Not the same as "not air": a torch and tall grass are both non-air and
        // both non-blocking, which is exactly the distinction Giant's slam wants.
        if (bare.equals("movement_blocking")) {
            return (level, pos) -> level.getBlockState(pos).is(net.minecraft.tags.BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP);
        }
        // bonemealable — bone meal would be accepted here right now: the block
        // takes bone meal and is not fully grown. The same check grow makes before
        // it rolls, so gating on this skips the cost of a grow that cannot work
        // (issue #148). It cannot see that roll: a sapling still only grows
        // sometimes, exactly as it does with real bone meal.
        if (bare.equals("bonemealable")) {
            return (level, pos) -> {
                if (!(level instanceof net.minecraft.world.level.LevelReader reader)) return false;
                var state = reader.getBlockState(pos);
                return state.getBlock() instanceof net.minecraft.world.level.block.BonemealableBlock b
                    && b.isValidBonemealTarget(reader, pos, state,
                        net.minecraft.world.level.block.BonemealSource.INTERACTION);
            };
        }
        // active_beacon — a beacon that is actually lit: a pyramid under it and a
        // clear beam. A bare beacon block is decoration and must not count.
        if (bare.equals("active_beacon")) {
            return BlockConditionCompiler::isActiveBeacon;
        }
        if (bare.equals("and") || bare.equals("all_of") || bare.equals("or") || bare.equals("any_of")) {
            boolean isAnd = bare.equals("and") || bare.equals("all_of");
            JsonArray conditions = JsonHelpers.asArray(bc, "conditions");
            List<BlockPosCondition> subs = new ArrayList<>();
            for (JsonElement el : conditions) {
                if (!el.isJsonObject()) continue;
                var sub = compileInBlockPredicate(el.getAsJsonObject(), contextId);
                // Propagate, don't drop. Skipping an uncompilable branch silently
                // rewrites the author's condition: an `and` loses a clause and
                // gets BROADER, which is the fail-open direction. Treat the whole
                // node as uncompilable instead and let the caller fail closed.
                if (sub == null) return null;
                subs.add(sub);
            }
            return (level, pos) -> {
                for (var s : subs) {
                    boolean r = s.test(level, pos);
                    if (isAnd && !r) return false;
                    if (!isAnd && r) return true;
                }
                return isAnd;
            };
        }
        // offset — evaluate the nested condition at pos + (x, y, z). Already
        // supported by the action_on_event compiler; now that this one is
        // positional too it can honour the same structural wrapper.
        if (bare.equals("offset")) {
            int ox = bc.has("x") ? bc.get("x").getAsInt() : 0;
            int oy = bc.has("y") ? bc.get("y").getAsInt() : 0;
            int oz = bc.has("z") ? bc.get("z").getAsInt() : 0;
            JsonObject nested = bc.has("condition") && bc.get("condition").isJsonObject()
                ? bc.getAsJsonObject("condition") : null;
            if (nested == null) return null;
            BlockPosCondition sub = compileInBlockPredicate(nested, contextId);
            if (sub == null) return null;
            return (level, pos) -> sub.test(level, pos.offset(ox, oy, oz));
        }
        // block_state — match a single blockstate property. Origins++ gates its
        // Kelperet swim penalty on `waterlogged: true`, which used to drop out
        // here silently and leave the whole in_block matching nothing.
        if (bare.equals("block_state")) {
            var statePred = compileBlockStateProperty(bc);
            if (statePred == null) return null;
            return (level, pos) -> statePred.test(level.getBlockState(pos));
        }
        // height — the block's own Y, not the entity's. Fairytale's height
        // affinity checks "block_in_radius { height <= 63 }" to mean sea level.
        if (bare.equals("height")) {
            ComparisonType comparison = ComparisonType.fromString(
                bc.has("comparison") ? bc.get("comparison").getAsString() : ">=");
            double target = bc.has("compare_to") ? bc.get("compare_to").getAsDouble() : 0.0;
            return (level, pos) -> comparison.test(pos.getY(), target);
        }
        // adjacent — count the face neighbours matching `adjacent_condition`
        // and compare (default >= 1). Origins++ Glacier refuses to sleep unless
        // at most two neighbours are snow or ice.
        if (bare.equals("adjacent")) {
            JsonObject inner = bc.has("adjacent_condition") && bc.get("adjacent_condition").isJsonObject()
                ? bc.getAsJsonObject("adjacent_condition") : null;
            if (inner == null) return null;
            BlockPosCondition sub = compileInBlockPredicate(inner, contextId);
            if (sub == null) return null;
            ComparisonType comparison = ComparisonType.fromString(
                bc.has("comparison") ? bc.get("comparison").getAsString() : ">=");
            double target = bc.has("compare_to") ? bc.get("compare_to").getAsDouble() : 1.0;
            return (level, pos) -> {
                int count = 0;
                for (var face : FACES) {
                    if (sub.test(level, pos.relative(face))) count++;
                }
                return comparison.test(count, target);
            };
        }
        // Route through the collector, not a bare debug line. This used to log at
        // DEBUG only, with no WARN-level counterpart, so a headless pack gate that
        // reads the `[CompatB] Compatibility summary` block could report a clean
        // run while an unsupported block condition was live in the pack.
        com.cyberday1.neoorigins.compat.CompatWarningCollector.recordUnsupportedCondition(
            type.isEmpty() ? "<no type>" : type, contextId,
            "unsupported block_condition type — block condition matches nothing");
        return null;
    }

    /**
     * Compiles the {@code fluid_condition} sub-grammar carried by a {@code fluid}
     * block condition into a {@link FluidState} predicate.
     *
     * <p>Only {@code in_tag} is attested in the pack corpus (Mycelium Construct's
     * {@code hal:wet} gates on {@code minecraft:water}); the id / {@code empty} /
     * {@code still} leaves and the boolean combinators are the unambiguous
     * siblings, added so the common authorings do not each become a new gap. The
     * upstream Apoli verb list was NOT verified against the jar, so anything not
     * handled here fails closed and is reported rather than guessed at.
     *
     * @return the predicate, or {@code null} if the node is not compilable — the
     *         caller must treat that as match-none, never as match-all.
     */
    private static java.util.function.Predicate<FluidState> compileFluidPredicate(
            JsonObject fc, String contextId) {
        boolean inverted = fc.has("inverted") && fc.get("inverted").getAsBoolean();
        java.util.function.Predicate<FluidState> base = compileFluidLeaf(fc, contextId);
        if (base == null) return null;
        return inverted ? base.negate() : base;
    }

    /**
     * The {@code fluid} fluid condition: Apoli compares the state's fluid to the
     * named one. Up to 26.3 a flowing fluid was its own fluid, so
     * {@code minecraft:water} matched source water only and
     * {@code minecraft:flowing_water} the rest. 26.4 made source and flowing two
     * states of one fluid, so the split is kept by the {@code source} property: a
     * source id matches source states of a flowing-capable fluid, a legacy flowing
     * id ({@link com.cyberday1.neoorigins.compat.LegacyFluidIds}) the non-source ones,
     * and a fluid that does not flow matches on the fluid alone.
     */
    static java.util.function.Predicate<FluidState> fluidIdMatcher(Identifier named) {
        Identifier canonical = com.cyberday1.neoorigins.compat.LegacyFluidIds.canonical(named);
        var fluid = BuiltInRegistries.FLUID.getOptional(canonical).orElse(null);
        if (fluid == null) {
            return state -> BuiltInRegistries.FLUID.getKey(state.getType()).equals(named);
        }
        if (!(fluid instanceof net.minecraft.world.level.material.FlowingFluid)) {
            return state -> state.getType() == fluid;
        }
        boolean flowing = !canonical.equals(named);
        return state -> state.getType() == fluid && state.isSource() != flowing;
    }

    private static java.util.function.Predicate<FluidState> compileFluidLeaf(
            JsonObject fc, String contextId) {
        String type = fc.has("type") ? fc.get("type").getAsString() : "";
        String bare = type.contains(":") ? type.substring(type.indexOf(':') + 1) : type;

        if (bare.equals("in_tag") && fc.has("tag")) {
            String raw = fc.get("tag").getAsString();
            if (raw.startsWith("#")) raw = raw.substring(1);
            TagKey<net.minecraft.world.level.material.Fluid> tag =
                TagKey.create(Registries.FLUID, Identifier.parse(raw));
            return state -> state.is(tag);
        }
        String fluidId = fc.has("fluid") ? fc.get("fluid").getAsString()
                       : fc.has("id") ? fc.get("id").getAsString() : null;
        if ((bare.equals("fluid") || fluidId != null) && fluidId != null && !fluidId.isBlank()) {
            return fluidIdMatcher(Identifier.parse(fluidId));
        }
        if (bare.equals("empty")) return FluidState::isEmpty;
        if (bare.equals("still")) return FluidState::isSource;
        if (bare.equals("constant")) {
            boolean value = fc.has("value") && fc.get("value").getAsBoolean();
            return state -> value;
        }
        if (bare.equals("and") || bare.equals("all_of") || bare.equals("or") || bare.equals("any_of")) {
            boolean isAnd = bare.equals("and") || bare.equals("all_of");
            JsonArray conditions = JsonHelpers.asArray(fc, "conditions");
            List<java.util.function.Predicate<FluidState>> subs = new ArrayList<>();
            for (JsonElement el : conditions) {
                if (!el.isJsonObject()) continue;
                var sub = compileFluidPredicate(el.getAsJsonObject(), contextId);
                if (sub == null) return null;
                subs.add(sub);
            }
            return state -> {
                for (var s : subs) {
                    boolean r = s.test(state);
                    if (isAnd && !r) return false;
                    if (!isAnd && r) return true;
                }
                return isAnd;
            };
        }
        com.cyberday1.neoorigins.compat.CompatWarningCollector.recordUnsupportedCondition(
            type.isEmpty() ? "<no type>" : type, contextId,
            "unsupported fluid_condition type — fluid condition matches nothing");
        return null;
    }

    static java.util.function.Predicate<BlockState> compileBlockStateProperty(JsonObject bc) {
        if (bc == null || !bc.has("property")) return null;
        final String propName = bc.get("property").getAsString();

        final List<String> accepted = new ArrayList<>();
        for (String key : new String[] { "value", "enum" }) {
            if (!bc.has(key)) continue;
            JsonElement el = bc.get(key);
            if (el.isJsonArray()) {
                for (JsonElement e : el.getAsJsonArray()) {
                    if (e.isJsonPrimitive()) accepted.add(e.getAsString().toLowerCase(Locale.ROOT));
                }
            } else if (el.isJsonPrimitive()) {
                accepted.add(el.getAsString().toLowerCase(Locale.ROOT));
            }
        }
        final ComparisonType comparison = bc.has("comparison")
            ? ComparisonType.fromString(bc.get("comparison").getAsString()) : null;
        final double compareTo = bc.has("compare_to") ? bc.get("compare_to").getAsDouble() : 0.0;
        final List<String> finalAccepted = List.copyOf(accepted);

        return state -> {
            var prop = state.getBlock().getStateDefinition().getProperty(propName);
            if (prop == null) return false;
            String name = blockPropertyValueName(state, prop);
            if (comparison != null) {
                try {
                    return comparison.test(Double.parseDouble(name), compareTo);
                } catch (NumberFormatException e) {
                    return false;
                }
            }
            if (finalAccepted.isEmpty()) return false;
            return finalAccepted.contains(name.toLowerCase(Locale.ROOT));
        };
    }

    /** Stringifies a blockstate property value ("north", "true", "3") without its type. */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static String blockPropertyValueName(
            BlockState state, net.minecraft.world.level.block.state.properties.Property<?> prop) {
        net.minecraft.world.level.block.state.properties.Property raw = prop;
        return raw.getName(state.getValue(raw));
    }
}
