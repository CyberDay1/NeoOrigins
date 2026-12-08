package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.compat.LegacyFluidIds;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ids 26.4 removed, read the way 26.3 packs meant them. */
class LegacyIdsOn264Test {

    private static final FluidState SOURCE_WATER = Fluids.WATER.getSource();
    private static final FluidState FLOWING_WATER = Fluids.WATER.getFlowing(7);

    @AfterEach
    void unbindTags() {
        BuiltInRegistries.ENTITY_TYPE.prepareTagReload(new TagLoader.LoadResult<>(Registries.ENTITY_TYPE, Map.of())).apply();
    }

    @Test
    void aFlowingIdNamesItsSourceFluid() {
        assertEquals(Identifier.withDefaultNamespace("water"),
            LegacyFluidIds.canonical(Identifier.withDefaultNamespace("flowing_water")));
        assertEquals(Identifier.withDefaultNamespace("lava"),
            LegacyFluidIds.canonical(Identifier.withDefaultNamespace("flowing_lava")));
        assertEquals(Identifier.parse("mymod:flowing_oil"), LegacyFluidIds.canonical(Identifier.parse("mymod:flowing_oil")),
            "no source fluid registered, so the id stays as written");
        assertEquals(Identifier.withDefaultNamespace("flowing_water"),
            LegacyFluidIds.legacyFlowingAlias(Identifier.withDefaultNamespace("water")));
        assertNull(LegacyFluidIds.legacyFlowingAlias(Identifier.withDefaultNamespace("flowing_water")));
    }

    /** 26.3: minecraft:water was the source fluid only, flowing_water the rest. */
    @Test
    void theFluidConditionKeepsTheSourceAndFlowingSplit() {
        Predicate<FluidState> water = ConditionParser.fluidIdMatcher(Identifier.withDefaultNamespace("water"));
        Predicate<FluidState> flowing = ConditionParser.fluidIdMatcher(Identifier.withDefaultNamespace("flowing_water"));
        assertTrue(water.test(SOURCE_WATER));
        assertFalse(water.test(FLOWING_WATER));
        assertTrue(flowing.test(FLOWING_WATER));
        assertFalse(flowing.test(SOURCE_WATER));
        assertFalse(water.test(Fluids.LAVA.getSource()));
        assertFalse(ConditionParser.fluidIdMatcher(Identifier.parse("mymod:oil")).test(SOURCE_WATER));
    }

    /** A vanilla fluid predicate in a 26.3 pack keeps its meaning. */
    @Test
    void aLegacyFluidPredicateKeepsItsMeaning() {
        assertEquals(json("{\"fluids\":\"minecraft:water\",\"state\":{\"source\":\"false\"}}"),
            ConditionParser.legacyFluidPredicate(json("{\"fluids\":\"minecraft:flowing_water\"}")));
        assertEquals(json("{\"fluids\":[\"minecraft:lava\"],\"state\":{\"source\":\"true\"}}"),
            ConditionParser.legacyFluidPredicate(json("{\"fluids\":[\"minecraft:lava\"]}")));
        assertEquals(json("{\"fluids\":\"minecraft:water\"}"),
            ConditionParser.legacyFluidPredicate(json("{\"fluids\":[\"minecraft:water\",\"minecraft:flowing_water\"]}")),
            "both forms named: the whole fluid, as before");
        var tag = json("{\"fluids\":\"#minecraft:water\"}");
        assertTrue(tag == ConditionParser.legacyFluidPredicate(tag), "a tag already covered both forms");
        var tested = json("{\"fluids\":\"minecraft:water\",\"state\":{\"source\":\"false\"}}");
        assertTrue(tested == ConditionParser.legacyFluidPredicate(tested), "a pack that tests source is left alone");
    }

    /** Plain particles on 26.3 that take options on 26.4 still resolve from a bare id. */
    @Test
    void plainParticlesFrom263StillResolve() {
        var bubbles = com.cyberday1.neoorigins.compat.LegacyParticleIds.plainOn263(
            Identifier.withDefaultNamespace("bubble_column_up"));
        assertTrue(bubbles instanceof net.minecraft.core.particles.BubbleColumnUpParticleOptions b && b.popChance() == 0.0F);
        assertTrue(com.cyberday1.neoorigins.compat.LegacyParticleIds.plainOn263(
            Identifier.withDefaultNamespace("current_down")) instanceof net.minecraft.core.particles.WaterCurrentDownParticleOptions);
        assertTrue(com.cyberday1.neoorigins.compat.LegacyParticleIds.plainOn263(
            Identifier.withDefaultNamespace("item_snowball")) instanceof net.minecraft.core.particles.ItemParticleOption);
        assertNull(com.cyberday1.neoorigins.compat.LegacyParticleIds.plainOn263(Identifier.withDefaultNamespace("flame")));
    }

    private static com.google.gson.JsonElement json(String s) {
        return com.google.gson.JsonParser.parseString(s);
    }

    @Test
    void removedEntityTagsReadAsTheirReplacements() {
        bind(Map.of(
            tag("immune_to_freezing"), List.of(EntityTypes.STRAY),
            tag("immune_to_poison"), List.of(EntityTypes.ZOMBIE, EntityTypes.SPIDER),
            tag("immune_to_regeneration"), List.of(EntityTypes.ZOMBIE)));

        Predicate<EntityType<?>> freeze = EntityTypeMatcher.compile("#minecraft:freeze_immune_entity_types");
        assertTrue(freeze.test(EntityTypes.STRAY));
        assertFalse(freeze.test(EntityTypes.ZOMBIE));

        Predicate<EntityType<?>> poisonAndRegen = EntityTypeMatcher.compile("#minecraft:ignores_poison_and_regen");
        assertTrue(poisonAndRegen.test(EntityTypes.ZOMBIE), "in both new tags");
        assertFalse(poisonAndRegen.test(EntityTypes.SPIDER), "poison immunity alone was never this tag");

        assertTrue(EntityTypeMatcher.compile("#minecraft:immune_to_poison").test(EntityTypes.SPIDER),
            "a current tag is read as itself");
    }

    private static TagKey<EntityType<?>> tag(String path) {
        return TagKey.create(Registries.ENTITY_TYPE, Identifier.withDefaultNamespace(path));
    }

    private static void bind(Map<TagKey<EntityType<?>>, List<EntityType<?>>> tags) {
        Map<TagKey<EntityType<?>>, List<Holder<EntityType<?>>>> holders = new java.util.HashMap<>();
        tags.forEach((k, v) -> holders.put(k, v.stream()
            .<Holder<EntityType<?>>>map(t -> BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(t)).toList()));
        BuiltInRegistries.ENTITY_TYPE.prepareTagReload(new TagLoader.LoadResult<>(Registries.ENTITY_TYPE, holders)).apply();
    }
}
