package com.cyberday1.neoorigins.compat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Legacy player-relative block predicates retain the permissive fallback for unsupported leaves. */
final class LegacyBlockPredicates {
    private LegacyBlockPredicates() {}

    static java.util.function.BiPredicate<ServerPlayer, net.minecraft.core.BlockPos> compile(
            JsonObject condJson, String contextId) {
        if (condJson == null) return null;
        var base = compileInner(condJson, contextId);
        // Apoli's generic `"inverted": true` flag applies to any condition node.
        if (condJson.has("inverted") && condJson.get("inverted").getAsBoolean()) {
            final var fBase = base;
            return (player, pos) -> !fBase.test(player, pos);
        }
        return base;
    }

    private static java.util.function.BiPredicate<ServerPlayer, net.minecraft.core.BlockPos> compileInner(
            JsonObject condJson, String contextId) {
        // Boolean combinators: { "type": "neoorigins:or", "conditions": [...] }
        // (and/or, with the Apoli 2.9+ all_of/any_of aliases). Recurse so nested
        // and typed-leaf block conditions are honoured against `pos` instead of
        // falling through to the match-all base case below.
        String type = condJson.has("type") ? condJson.get("type").getAsString() : "";
        String bareType = type.contains(":") ? type.substring(type.indexOf(':') + 1) : type;
        if ((bareType.equals("and") || bareType.equals("or")
                || bareType.equals("all_of") || bareType.equals("any_of"))
                && condJson.has("conditions")) {
            boolean isAnd = bareType.equals("and") || bareType.equals("all_of");
            java.util.List<java.util.function.BiPredicate<ServerPlayer, net.minecraft.core.BlockPos>> subs =
                new java.util.ArrayList<>();
            for (JsonElement el : com.cyberday1.neoorigins.compat.util.JsonHelpers.asArray(condJson, "conditions")) {
                if (!el.isJsonObject()) continue;
                var sub = compile(el.getAsJsonObject(), contextId);
                if (sub != null) subs.add(sub);
            }
            return (player, pos) -> {
                for (var c : subs) {
                    boolean r = c.test(player, pos);
                    if (isAnd && !r) return false;
                    if (!isAnd && r) return true;
                }
                return isAnd;
            };
        }

        // offset — evaluate the nested condition at pos + (x, y, z). The Apoli
        // structural wrapper (Chaotic Chemist checks "basin two blocks below
        // the mixer": offset{y:-2, condition: block create:basin}).
        if (bareType.equals("offset")) {
            final int ox = condJson.has("x") ? condJson.get("x").getAsInt() : 0;
            final int oy = condJson.has("y") ? condJson.get("y").getAsInt() : 0;
            final int oz = condJson.has("z") ? condJson.get("z").getAsInt() : 0;
            var inner = (condJson.has("condition") && condJson.get("condition").isJsonObject())
                ? compile(condJson.getAsJsonObject("condition"), contextId)
                : null;
            if (inner == null) {
                CompatWarningCollector.recordUnsupportedCondition(
                    "offset", contextId, "block_condition offset has no nested `condition` — matches all blocks");
                return (player, pos) -> true;
            }
            final var fInner = inner;
            return (player, pos) -> fInner.test(player, pos.offset(ox, oy, oz));
        }

        // block_state — one blockstate property, shared with the in_block
        // compiler so the matching rules stay identical while the two keep
        // their opposite fail directions. Origins++ Giant reads the bed's
        // `facing` to work out which half of it the player is lying on.
        if (bareType.equals("block_state")) {
            var statePred = com.cyberday1.neoorigins.compat.condition.ConditionParser
                .compileBlockStateProperty(condJson);
            if (statePred == null) {
                CompatWarningCollector.recordUnsupportedCondition(
                    type, contextId, "block_state names no `property` — matches ALL blocks");
                return (player, pos) -> true;
            }
            return (player, pos) -> statePred.test(player.level().getBlockState(pos));
        }

        // height — the checked block's own Y level.
        if (bareType.equals("height")) {
            var comparison = com.cyberday1.neoorigins.compat.condition.ComparisonType.fromString(
                condJson.has("comparison") ? condJson.get("comparison").getAsString() : ">=");
            double compareTo = condJson.has("compare_to") ? condJson.get("compare_to").getAsDouble() : 0.0;
            return (player, pos) -> comparison.test(pos.getY(), compareTo);
        }

        // adjacent — count the face neighbours matching `adjacent_condition`,
        // then compare (default >= 1). Origins++ Glacier refuses to sleep
        // unless at most two neighbouring blocks are snow or ice.
        if (bareType.equals("adjacent")) {
            var inner = condJson.has("adjacent_condition") && condJson.get("adjacent_condition").isJsonObject()
                ? compile(condJson.getAsJsonObject("adjacent_condition"), contextId)
                : null;
            if (inner == null) {
                CompatWarningCollector.recordUnsupportedCondition(
                    type, contextId, "adjacent has no nested `adjacent_condition` — matches ALL blocks");
                return (player, pos) -> true;
            }
            var comparison = com.cyberday1.neoorigins.compat.condition.ComparisonType.fromString(
                condJson.has("comparison") ? condJson.get("comparison").getAsString() : ">=");
            double compareTo = condJson.has("compare_to") ? condJson.get("compare_to").getAsDouble() : 1.0;
            final var fInner = inner;
            return (player, pos) -> {
                int count = 0;
                for (net.minecraft.core.Direction face : net.minecraft.core.Direction.values()) {
                    if (fInner.test(player, pos.relative(face))) count++;
                }
                return comparison.test(count, compareTo);
            };
        }

        // The world-reading leaves share the in_block compiler's leaf. It skips
        // `inverted`, which compileBlockPredicate applies, so it is negated once.
        if (bareType.equals("fluid") || bareType.equals("light_level")
                || bareType.equals("replaceable") || bareType.equals("replacable")
                || bareType.equals("exposed_to_sky") || bareType.equals("movement_blocking")
                || bareType.equals("active_beacon") || bareType.equals("bonemealable")) {
            var leaf = com.cyberday1.neoorigins.compat.condition.ConditionParser
                .compileBlockLeaf(condJson, contextId);
            if (leaf == null) {
                CompatWarningCollector.recordUnsupportedCondition(
                    type, contextId, "block condition could not be read — matches ALL blocks");
                return (player, pos) -> true;
            }
            return (player, pos) -> leaf.test(player.level(), pos);
        }

        String blockId = condJson.has("block") ? condJson.get("block").getAsString() : null;
        if (blockId == null) blockId = condJson.has("id") ? condJson.get("id").getAsString() : null;
        if (blockId != null) {
            ResourceLocation bid = ResourceLocation.parse(blockId);
            return (player, pos) -> {
                var block = player.level().getBlockState(pos).getBlock();
                return BuiltInRegistries.BLOCK.getKey(block).equals(bid);
            };
        }

        String tag = condJson.has("tag") ? condJson.get("tag").getAsString() : null;
        if (tag != null) {
            var tagKey = net.minecraft.tags.TagKey.create(
                net.minecraft.core.registries.Registries.BLOCK, ResourceLocation.parse(tag));
            return (player, pos) -> player.level().getBlockState(pos).is(tagKey);
        }

        // Unsupported leaf — fail OPEN (match all) so legacy powers keep firing,
        // but say so out loud: deduplicated into the reload summary during a
        // compat session, one-line WARN otherwise. Was a silent match-all.
        CompatWarningCollector.recordUnsupportedCondition(
            type.isEmpty() ? "(untyped block_condition)" : type, contextId,
            "unsupported block_condition leaf — matches ALL blocks");
        return (player, pos) -> true;
    }
}
