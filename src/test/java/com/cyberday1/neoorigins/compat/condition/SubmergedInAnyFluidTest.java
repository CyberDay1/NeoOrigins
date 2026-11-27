package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Constructor;
import java.util.List;
import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code submerged_in} with {@code "at": "feet"}, and both fluid conditions matching any
 * fluid, modded ones included, when {@code fluid} is absent (#157). The fluid state is
 * what the entity's own fluid scan records each tick: per fluid, a height measured up
 * from the feet and whether the eyes are inside it.
 */
class SubmergedInAnyFluidTest {

    /** Stands in for a mod's fluid: never registered, so only the type-based paths see it. */
    private static final FluidType MODDED = new FluidType(FluidType.Properties.create());
    /** 26.3 tracks fluids, not types; a frozen registry can't build a new one, so it's a mock. */
    private static final Fluid MODDED_FLUID = Mockito.mock(Fluid.class);
    static {
        Mockito.when(MODDED_FLUID.getFluidType()).thenReturn(MODDED);
    }
    private static final TagKey<Fluid> HOT = TagKey.create(Registries.FLUID, Identifier.parse("test:hot"));

    @BeforeEach
    void bindTag() {
        // The game binds the vanilla tags, and 26.3 reads water and lava through them.
        applyTags(Map.of(HOT, List.of(Fluids.LAVA.builtInRegistryHolder()),
            FluidTags.LAVA, List.of(Fluids.LAVA.builtInRegistryHolder(), Fluids.FLOWING_LAVA.builtInRegistryHolder()),
            FluidTags.WATER, List.of(Fluids.WATER.builtInRegistryHolder(), Fluids.FLOWING_WATER.builtInRegistryHolder())));
    }

    @AfterEach
    void unbindTags() {
        applyTags(Map.of());
    }

    private static void applyTags(Map<TagKey<Fluid>, List<Holder<Fluid>>> tags) {
        BuiltInRegistries.FLUID.prepareTagReload(new TagLoader.LoadResult<>(Registries.FLUID, tags)).apply();
    }

    /** Feet in {@code type} up to {@code height}; eyes in {@code eyes}. */
    private static ServerPlayer in(FluidType type, double height, FluidType eyes) {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        try {
            Field interaction = Entity.class.getDeclaredField("fluidInteraction");
            interaction.setAccessible(true);
            Field trackers = EntityFluidInteraction.class.getDeclaredField("fluidTrackers");
            trackers.setAccessible(true);
            @SuppressWarnings("unchecked")
            var list = (List<Object>) trackers.get(interaction.get(sp));
            Constructor<?> ctor = Class.forName(EntityFluidInteraction.class.getName() + "$Tracker")
                .getDeclaredConstructor(Holder.class);
            ctor.setAccessible(true);
            Object tracker = ctor.newInstance(holderOf(type));
            set(tracker, "height", height);
            set(tracker, "eyesInside", eyes == type);
            list.add(tracker);
            boolean water = type == NeoForgeMod.WATER_TYPE.value();
            set(sp, "wasTouchingWater", water);
            set(sp, "wasEyeInWater", water && eyes == type);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        return sp;
    }

    private static Holder<Fluid> holderOf(FluidType type) {
        if (type == NeoForgeMod.WATER_TYPE.value()) return Fluids.WATER.builtInRegistryHolder();
        if (type == NeoForgeMod.LAVA_TYPE.value()) return Fluids.LAVA.builtInRegistryHolder();
        return Holder.direct(MODDED_FLUID);
    }

    private static ServerPlayer wading(FluidType type) {
        return in(type, 0.9, NeoForgeMod.EMPTY_TYPE.value());
    }

    private static ServerPlayer under(FluidType type) {
        return in(type, 2.0, type);
    }

    private static void set(Object o, String name, Object value) throws ReflectiveOperationException {
        Class<?> c = o instanceof Entity ? Entity.class : o.getClass();
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        f.set(o, value);
    }

    private static boolean test(ServerPlayer sp, String fields) {
        String json = "{\"type\": \"neoorigins:submerged_in\"" + fields + "}";
        return ConditionParser.parse(JsonParser.parseString(json).getAsJsonObject(), "test").test(sp);
    }

    private static boolean height(ServerPlayer sp, String fields) {
        String json = "{\"type\": \"neoorigins:fluid_height\"" + fields + "}";
        return ConditionParser.parse(JsonParser.parseString(json).getAsJsonObject(), "test").test(sp);
    }

    @Test
    void feetPassesWhileWadingInAnyFluid() {
        ServerPlayer sp = wading(MODDED);
        assertTrue(test(sp, ", \"at\": \"feet\""));
        assertTrue(test(sp, ", \"at\": \"FEET\""));
        assertFalse(test(sp, ""), "eyes is the default, and the eyes are dry");
        assertFalse(test(sp, ", \"at\": \"knees\""), "an unknown value reads eyes");
        assertFalse(test(PlayerLifecycle.realPlayer(), ", \"at\": \"feet\""), "no fluid at all");
    }

    @Test
    void eyesWithNoFluidMatchesAModdedFluid() {
        assertTrue(test(under(MODDED), ""));
        assertTrue(test(under(NeoForgeMod.WATER_TYPE.value()), ""));
        assertTrue(test(under(NeoForgeMod.LAVA_TYPE.value()), ""));
    }

    @Test
    void waterAndLavaAtTheFeetMatchOnlyThemselves() {
        ServerPlayer water = wading(NeoForgeMod.WATER_TYPE.value());
        assertTrue(test(water, ", \"fluid\": \"minecraft:water\", \"at\": \"feet\""));
        assertFalse(test(water, ", \"fluid\": \"minecraft:water\""), "the eyes are dry");
        assertFalse(test(water, ", \"fluid\": \"minecraft:lava\", \"at\": \"feet\""));
        assertTrue(test(wading(NeoForgeMod.LAVA_TYPE.value()), ", \"fluid\": \"minecraft:lava\", \"at\": \"feet\""));
        assertFalse(test(wading(MODDED), ", \"fluid\": \"minecraft:water\", \"at\": \"feet\""));
    }

    @Test
    void aFluidThatIsNotWaterOrLavaMatchesOnlyWhatItNames() {
        ServerPlayer water = under(NeoForgeMod.WATER_TYPE.value());
        assertFalse(test(water, ", \"fluid\": \"examplemod:honey\""), "an id naming no fluid matches nothing");
        assertFalse(test(water, ", \"fluid\": \"minecraft:flowing_lava\""));
        assertTrue(test(under(NeoForgeMod.LAVA_TYPE.value()), ", \"fluid\": \"minecraft:flowing_lava\""),
            "a fluid id covers its whole fluid type");
        assertTrue(test(under(NeoForgeMod.LAVA_TYPE.value()), ", \"fluid\": \"lava\""), "a bare path means minecraft:");
    }

    @Test
    void aFluidTagMatchesWithOrWithoutTheHash() {
        ServerPlayer lava = under(NeoForgeMod.LAVA_TYPE.value());
        ServerPlayer water = under(NeoForgeMod.WATER_TYPE.value());
        assertTrue(test(lava, ", \"fluid\": \"#test:hot\""));
        assertTrue(test(lava, ", \"fluid\": \"test:hot\""), "Apoli writes the tag without a #");
        assertFalse(test(water, ", \"fluid\": \"test:hot\""));
        assertFalse(test(water, ", \"fluid\": \"#test:hot\""));
        String origins = "{\"type\": \"origins:submerged_in\", \"fluid\": \"test:hot\"}";
        assertFalse(ConditionParser.parse(JsonParser.parseString(origins).getAsJsonObject(), "test").test(water),
            "the Apoli spelling reads the same way");
        assertTrue(test(wading(NeoForgeMod.LAVA_TYPE.value()), ", \"fluid\": \"test:hot\", \"at\": \"feet\""));
    }

    @Test
    void fluidHeightWithNoFluidReadsTheTallestFluid() {
        ServerPlayer sp = in(MODDED, 0.9, NeoForgeMod.EMPTY_TYPE.value());
        assertTrue(height(sp, ", \"compare_to\": 0.8"));
        assertFalse(height(sp, ", \"compare_to\": 1.0"));
        assertFalse(height(sp, ", \"fluid\": \"minecraft:water\", \"compare_to\": 0.1"));
        assertFalse(height(PlayerLifecycle.realPlayer(), ", \"compare_to\": 0.1"));
    }

    @Test
    void fluidHeightReadsANamedTagOrFluid() {
        ServerPlayer sp = in(NeoForgeMod.LAVA_TYPE.value(), 0.5, NeoForgeMod.EMPTY_TYPE.value());
        assertTrue(height(sp, ", \"fluid\": \"test:hot\", \"compare_to\": 0.5"));
        assertTrue(height(sp, ", \"fluid\": \"minecraft:flowing_lava\", \"compare_to\": 0.5"));
        assertTrue(height(sp, ", \"fluid\": \"minecraft:lava\", \"compare_to\": 0.5"));
        assertFalse(height(sp, ", \"fluid\": \"minecraft:water\", \"compare_to\": 0.1"));
    }
}
