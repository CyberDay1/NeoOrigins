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

    /**
     * Stands in for a mod's fluid: never registered, so only the paths that read the
     * tracked fluid itself see it. A frozen registry can't build a new one, so it's a mock.
     */
    private static final Fluid MODDED = Mockito.mock(Fluid.class);
    private static final TagKey<Fluid> HOT = TagKey.create(Registries.FLUID, Identifier.parse("test:hot"));

    @BeforeEach
    void bindTag() {
        // The game binds the vanilla tags, and water and lava are read through them.
        // 26.4 has one fluid each: flowing water is a state of minecraft:water.
        applyTags(Map.of(HOT, List.of(Fluids.LAVA.builtInRegistryHolder()),
            FluidTags.LAVA, List.of(Fluids.LAVA.builtInRegistryHolder()),
            FluidTags.WATER, List.of(Fluids.WATER.builtInRegistryHolder())));
    }

    @AfterEach
    void unbindTags() {
        applyTags(Map.of());
    }

    private static void applyTags(Map<TagKey<Fluid>, List<Holder<Fluid>>> tags) {
        BuiltInRegistries.FLUID.prepareTagReload(new TagLoader.LoadResult<>(Registries.FLUID, tags)).apply();
    }

    /** Feet in {@code type} up to {@code height}; eyes in {@code eyes}. */
    private static ServerPlayer in(Fluid type, double height, Fluid eyes) {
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
            // 26.4 dropped wasTouchingWater/wasEyeInWater: isInWater() and
            // isUnderWater() read the tracker added above.
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        return sp;
    }

    private static Holder<Fluid> holderOf(Fluid type) {
        if (type == Fluids.WATER) return Fluids.WATER.builtInRegistryHolder();
        if (type == Fluids.LAVA) return Fluids.LAVA.builtInRegistryHolder();
        return Holder.direct(type);
    }

    private static ServerPlayer wading(Fluid type) {
        return in(type, 0.9, Fluids.EMPTY);
    }

    private static ServerPlayer under(Fluid type) {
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
        assertTrue(test(under(Fluids.WATER), ""));
        assertTrue(test(under(Fluids.LAVA), ""));
    }

    @Test
    void waterAndLavaAtTheFeetMatchOnlyThemselves() {
        ServerPlayer water = wading(Fluids.WATER);
        assertTrue(test(water, ", \"fluid\": \"minecraft:water\", \"at\": \"feet\""));
        assertFalse(test(water, ", \"fluid\": \"minecraft:water\""), "the eyes are dry");
        assertFalse(test(water, ", \"fluid\": \"minecraft:lava\", \"at\": \"feet\""));
        assertTrue(test(wading(Fluids.LAVA), ", \"fluid\": \"minecraft:lava\", \"at\": \"feet\""));
        assertFalse(test(wading(MODDED), ", \"fluid\": \"minecraft:water\", \"at\": \"feet\""));
    }

    @Test
    void aFluidThatIsNotWaterOrLavaMatchesOnlyWhatItNames() {
        ServerPlayer water = under(Fluids.WATER);
        assertFalse(test(water, ", \"fluid\": \"examplemod:honey\""), "an id naming no fluid matches nothing");
        assertFalse(test(water, ", \"fluid\": \"minecraft:flowing_lava\""));
        assertTrue(test(under(Fluids.LAVA), ", \"fluid\": \"minecraft:flowing_lava\""),
            "a legacy flowing id names its source fluid, as naming either covered the type on 26.3");
        assertTrue(test(under(Fluids.LAVA), ", \"fluid\": \"lava\""), "a bare path means minecraft:");
    }

    @Test
    void aFluidTagMatchesWithOrWithoutTheHash() {
        ServerPlayer lava = under(Fluids.LAVA);
        ServerPlayer water = under(Fluids.WATER);
        assertTrue(test(lava, ", \"fluid\": \"#test:hot\""));
        assertTrue(test(lava, ", \"fluid\": \"test:hot\""), "Apoli writes the tag without a #");
        assertFalse(test(water, ", \"fluid\": \"test:hot\""));
        assertFalse(test(water, ", \"fluid\": \"#test:hot\""));
        String origins = "{\"type\": \"origins:submerged_in\", \"fluid\": \"test:hot\"}";
        assertFalse(ConditionParser.parse(JsonParser.parseString(origins).getAsJsonObject(), "test").test(water),
            "the Apoli spelling reads the same way");
        assertTrue(test(wading(Fluids.LAVA), ", \"fluid\": \"test:hot\", \"at\": \"feet\""));
    }

    @Test
    void fluidHeightWithNoFluidReadsTheTallestFluid() {
        ServerPlayer sp = in(MODDED, 0.9, Fluids.EMPTY);
        assertTrue(height(sp, ", \"compare_to\": 0.8"));
        assertFalse(height(sp, ", \"compare_to\": 1.0"));
        assertFalse(height(sp, ", \"fluid\": \"minecraft:water\", \"compare_to\": 0.1"));
        assertFalse(height(PlayerLifecycle.realPlayer(), ", \"compare_to\": 0.1"));
    }

    @Test
    void fluidHeightReadsANamedTagOrFluid() {
        ServerPlayer sp = in(Fluids.LAVA, 0.5, Fluids.EMPTY);
        assertTrue(height(sp, ", \"fluid\": \"test:hot\", \"compare_to\": 0.5"));
        assertTrue(height(sp, ", \"fluid\": \"minecraft:flowing_lava\", \"compare_to\": 0.5"));
        assertTrue(height(sp, ", \"fluid\": \"minecraft:lava\", \"compare_to\": 0.5"));
        assertFalse(height(sp, ", \"fluid\": \"minecraft:water\", \"compare_to\": 0.1"));
    }
}
