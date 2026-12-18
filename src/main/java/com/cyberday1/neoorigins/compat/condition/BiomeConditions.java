package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.util.JsonHelpers;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Biome matches and recursively nested biome subconditions. */
final class BiomeConditions {
    private BiomeConditions() {}

    static EntityCondition parseBiome(JsonObject json) {
        // Can check either "biome" (exact id) or "condition" (sub-condition on biome)
        String biomeId = json.has("biome") ? json.get("biome").getAsString() : null;
        if (biomeId != null) {
            ResourceKey<Biome> biomeKey = ResourceKey.create(Registries.BIOME, Identifier.parse(biomeId));
            return player -> {
                var biomeHolder = player.level().getBiome(player.blockPosition());
                return biomeHolder.is(biomeKey);
            };
        }
        // Tag-based check. Accept both "tag" (the original field) and "biome_tag"
        // (the more descriptive field used by several built-in JSONs — frostborn,
        // piglin, strider). Without the alias, "biome_tag"-using powers fell
        // through to alwaysTrue() and fired regardless of biome (issue #36:
        // Frostborn burned everywhere; piglin/strider buffs were always-on).
        String tag = json.has("tag") ? json.get("tag").getAsString()
                   : json.has("biome_tag") ? json.get("biome_tag").getAsString()
                   : null;
        if (tag != null) {
            TagKey<Biome> biomeTag = TagKey.create(Registries.BIOME, Identifier.parse(tag));
            return player -> player.level().getBiome(player.blockPosition()).is(biomeTag);
        }
        // Nested sub-condition form: {"type":"origins:biome","condition":{...}}.
        if (json.has("condition") && json.get("condition").isJsonObject()) {
            return parseBiomeSubCondition(json.getAsJsonObject("condition"));
        }
        return EntityCondition.alwaysTrue();
    }

    /**
     * The nested biome-condition grammar Apoli allows under
     * {@code origins:biome}'s {@code condition} field. Distinct from the
     * entity-condition grammar: {@code in_tag} here means "the biome is in this
     * biome tag", not "the entity is in this entity-type tag", and
     * {@code temperature}/{@code precipitation}/{@code high_humidity} read the
     * biome's climate rather than anything about the player.
     *
     * <p>Everything except the combinators reads the biome at the player's
     * current block position, which is what Apoli does: a biome condition that
     * cached the biome at power-grant time would go stale the moment the player
     * walked over a border.
     *
     * <p>Unrecognised sub-types still fail CLOSED. Failing open here would make
     * a biome-gated power fire in every biome, which is a far louder bug than a
     * power that never fires — and, unlike the entity-condition parser, this
     * grammar is small enough that an unknown verb really is a gap rather than
     * a niche we chose not to cover.
     */
    static EntityCondition parseBiomeSubCondition(JsonObject sub) {
        if (sub == null) return EntityCondition.alwaysFalse();
        String subType = sub.has("type") ? sub.get("type").getAsString() : "";
        String bare = subType.contains(":") ? subType.substring(subType.indexOf(':') + 1) : subType;
        boolean inverted = sub.has("inverted") && sub.get("inverted").getAsBoolean();

        EntityCondition inner;
        switch (bare) {
            case "and", "all_of" -> {
                List<EntityCondition> parts = parseBiomeSubList(sub);
                inner = player -> { for (EntityCondition c : parts) if (!c.test(player)) return false; return true; };
            }
            case "or", "any_of" -> {
                List<EntityCondition> parts = parseBiomeSubList(sub);
                inner = player -> { for (EntityCondition c : parts) if (c.test(player)) return true; return false; };
            }
            case "not" -> {
                EntityCondition negated = sub.has("condition") && sub.get("condition").isJsonObject()
                    ? parseBiomeSubCondition(sub.getAsJsonObject("condition"))
                    : EntityCondition.alwaysFalse();
                inner = player -> !negated.test(player);
            }
            case "constant" -> {
                boolean value = sub.has("value") && sub.get("value").getAsBoolean();
                inner = value ? EntityCondition.alwaysTrue() : EntityCondition.alwaysFalse();
            }
            case "biome" -> {
                // A nested exact-id / tag biome condition, e.g. an or-list whose
                // branches are themselves {"type":"origins:biome","biome":...}.
                inner = parseBiome(sub);
            }
            case "in_tag" -> {
                String subTag = sub.has("tag") ? sub.get("tag").getAsString() : null;
                if (subTag == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] biome sub-condition 'in_tag' has no 'tag' field — failing closed");
                    return EntityCondition.alwaysFalse();
                }
                TagKey<Biome> subBiomeTag = TagKey.create(Registries.BIOME, Identifier.parse(subTag));
                inner = player -> player.level().getBiome(player.blockPosition()).is(subBiomeTag);
            }
            case "temperature" -> {
                String comp = sub.has("comparison") ? sub.get("comparison").getAsString() : ">=";
                double target = sub.has("compare_to") ? sub.get("compare_to").getAsDouble() : 0.0;
                ComparisonType comparison = ComparisonType.fromString(comp);
                inner = player -> {
                    float temp = player.level().getBiome(player.blockPosition()).value().getBaseTemperature();
                    return comparison.test(temp, target);
                };
            }
            case "precipitation" -> {
                Biome.Precipitation want = parsePrecipitation(sub);
                if (want == null) return EntityCondition.alwaysFalse();
                inner = player -> {
                    BlockPos pos = player.blockPosition();
                    // Position-aware, not biome-wide: the same biome rains at sea
                    // level and snows on the peaks, and Apoli resolves it per-block.
                    // 26.1 takes the sea level explicitly, where 1.21.1 read it off
                    // a hardcoded 63 internally; pass the level's own so a datapack
                    // dimension with a raised sea level still answers correctly.
                    return player.level().getBiome(pos).value()
                        .getPrecipitationAt(pos, player.level().getSeaLevel()) == want;
                };
            }
            case "high_humidity" -> {
                // Apoli's threshold, kept verbatim so packs tuned against it agree.
                // getModifiedClimateSettings() is NeoForge's public accessor for the
                // otherwise-private climate record; it also honours biome modifiers,
                // which the raw constructor value would not.
                inner = player -> player.level().getBiome(player.blockPosition())
                    .value().getModifiedClimateSettings().downfall() > 0.85f;
            }
            default -> {
                NeoOrigins.LOGGER.warn("[CompatB] biome condition has unsupported sub-condition type '{}' — " +
                    "failing closed (power will not activate). Pack authors should use biome tags instead.", subType);
                return EntityCondition.alwaysFalse();
            }
        }
        return inverted ? player -> !inner.test(player) : inner;
    }

    private static List<EntityCondition> parseBiomeSubList(JsonObject sub) {
        // asArray, not getAsJsonArray: a single-child combinator is routinely
        // authored as a bare object in legacy packs.
        JsonArray arr = JsonHelpers.asArray(sub, "conditions");
        List<EntityCondition> parts = new ArrayList<>();
        for (JsonElement el : arr) if (el.isJsonObject()) parts.add(parseBiomeSubCondition(el.getAsJsonObject()));
        return parts;
    }

    /** {@code "none" | "rain" | "snow"} — Apoli's spelling of {@link Biome.Precipitation}. */
    static Biome.Precipitation parsePrecipitation(JsonObject sub) {
        String raw = sub.has("precipitation") ? sub.get("precipitation").getAsString() : null;
        if (raw == null) {
            NeoOrigins.LOGGER.warn("[CompatB] biome sub-condition 'precipitation' has no 'precipitation' field — failing closed");
            return null;
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "none" -> Biome.Precipitation.NONE;
            case "rain" -> Biome.Precipitation.RAIN;
            case "snow" -> Biome.Precipitation.SNOW;
            default -> {
                NeoOrigins.LOGGER.warn("[CompatB] biome sub-condition 'precipitation' has unknown value '{}' " +
                    "(expected none/rain/snow) — failing closed", raw);
                yield null;
            }
        };
    }
}
