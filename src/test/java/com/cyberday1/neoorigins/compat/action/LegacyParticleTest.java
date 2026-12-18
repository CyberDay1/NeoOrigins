package com.cyberday1.neoorigins.compat.action;

import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LegacyParticleTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void leadSoundsKeepTheirNamespaceAndUseTheModernVanillaEvent() {
        assertSame(net.minecraft.sounds.SoundEvents.LEAD_TIED, ActionParser.actionSound("minecraft:entity.leash_knot.place"));
        assertSame(net.minecraft.sounds.SoundEvents.LEAD_UNTIED, ActionParser.actionSound("entity.leash_knot.break"));
        assertNull(ActionParser.actionSound("test:entity.leash_knot.break"));
    }

    @Test
    void legacyAndStructuredBlockParticlesResolveTheSameBlock() {
        for (var params : new String[]{ "\"snow_block\"", "{\"block_state\":{\"Name\":\"minecraft:snow_block\"}}" }) {
            var action = JsonParser.parseString("""
                {"particle":{"type":"minecraft:block","params":%s}}
                """.formatted(params)).getAsJsonObject();
            var particle = assertInstanceOf(BlockParticleOption.class, ActionParser.blockParticle(action));
            assertEquals(Blocks.SNOW_BLOCK.defaultBlockState(), particle.getState());
        }
    }
}
