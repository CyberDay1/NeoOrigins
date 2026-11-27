package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonParser;
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code submerged_in} with {@code "at": "feet"}, and both fluid conditions matching any
 * fluid, modded ones included, when {@code fluid} is absent (#157). The fluid state is
 * what the entity's own body scan and eye check record each tick: a height per fluid
 * type, measured up from the feet, and the type at the eyes.
 */
class SubmergedInAnyFluidTest {

    /** Stands in for a mod's fluid: never registered, so only the type-based paths see it. */
    private static final FluidType MODDED = new FluidType(FluidType.Properties.create());
    private static final TagKey<Fluid> HOT = TagKey.create(Registries.FLUID, ResourceLocation.parse("test:hot"));

    @BeforeEach
    void bindTag() {
        BuiltInRegistries.FLUID.bindTags(Map.of(HOT, List.of(Fluids.LAVA.builtInRegistryHolder())));
    }

    @AfterEach
    void unbindTags() {
        BuiltInRegistries.FLUID.resetTags();
    }

    /** Feet in {@code type} up to {@code height}; eyes in {@code eyes}. */
    private static ServerPlayer in(FluidType type, double height, FluidType eyes) {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        try {
            Field heights = Entity.class.getDeclaredField("forgeFluidTypeHeight");
            heights.setAccessible(true);
            @SuppressWarnings("unchecked")
            var map = (Object2DoubleMap<FluidType>) heights.get(sp);
            map.put(type, height);
            set(sp, "forgeFluidTypeOnEyes", eyes);
            boolean water = type == NeoForgeMod.WATER_TYPE.value();
            set(sp, "wasTouchingWater", water);
            set(sp, "wasEyeInWater", water && eyes == type);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        return sp;
    }

    private static ServerPlayer wading(FluidType type) {
        return in(type, 0.9, NeoForgeMod.EMPTY_TYPE.value());
    }

    private static ServerPlayer under(FluidType type) {
        return in(type, 2.0, type);
    }

    private static void set(Entity e, String name, Object value) throws ReflectiveOperationException {
        Field f = Entity.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(e, value);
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
