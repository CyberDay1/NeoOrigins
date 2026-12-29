package com.cyberday1.neoorigins.config;

import com.cyberday1.neoorigins.rig.InMemoryConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DimensionRestrictionTest {
    @Test
    void rejectsMalformedIdsAndKeepsIndependentValidRules() throws Exception {
        var validator = AdminConfig.class.getDeclaredMethod("validateRestrictionRule", Object.class);
        validator.setAccessible(true);
        String good = "test:flight = minecraft:the_nether, minecraft:the_end";
        String bad = "test:flight = minecraft:The_Nether";
        assertTrue((boolean) validator.invoke(null, good));
        for (String rule : List.of(bad, "TEST:x = minecraft:overworld", "test:x = ", "test:x = minecraft:a,")) {
            assertFalse((boolean) validator.invoke(null, rule), rule);
        }
        boolean loaded = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        var previous = AdminConfig.DIMENSION_RESTRICTIONS.get();
        var key = ResourceLocation.parse("test:flight");
        try {
            AdminConfig.DIMENSION_RESTRICTIONS.set(List.of(good, bad));
            int version = AdminConfig.restrictionsVersion();
            assertTrue(AdminConfig.isPowerRestrictedInDimension(key, Level.NETHER));
            assertTrue(AdminConfig.isPowerRestrictedInDimension(key, Level.END));
            assertFalse(AdminConfig.isPowerRestrictedInDimension(key, Level.OVERWORLD));
            assertEquals(version, AdminConfig.restrictionsVersion());
            AdminConfig.DIMENSION_RESTRICTIONS.set(List.of(bad));
            assertFalse(AdminConfig.isPowerRestrictedInDimension(key, Level.NETHER));
            assertNotEquals(version, AdminConfig.restrictionsVersion());
        } finally {
            AdminConfig.DIMENSION_RESTRICTIONS.set(previous);
            if (loaded) InMemoryConfig.unload(AdminConfig.SPEC);
        }
    }
}
