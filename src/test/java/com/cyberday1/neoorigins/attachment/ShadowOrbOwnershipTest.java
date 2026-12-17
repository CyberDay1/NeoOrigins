package com.cyberday1.neoorigins.attachment;

import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ShadowOrbOwnershipTest {
    private static final ResourceLocation FIRST = ResourceLocation.parse("example:first");
    private static final ResourceLocation SECOND = ResourceLocation.parse("other:second");
    private static final ResourceLocation HOME = ResourceLocation.parse("minecraft:overworld");
    private static final ResourceLocation AWAY = ResourceLocation.parse("minecraft:the_nether");
    private static final BlockPos A = new BlockPos(1, 70, 1), B = new BlockPos(3, 71, 3);

    @Test
    void legacyListIsAdoptedOnceAndOlderReadersStillSeePositions() {
        var old = new PlayerOriginData();
        old.setShadowOrbs(List.of(A));
        var json = PlayerOriginData.CODEC.encodeStart(JsonOps.INSTANCE, old).getOrThrow().getAsJsonObject();
        assertFalse(json.has("shadow_orb_groups"));
        var data = PlayerOriginData.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(List.of(A), data.shadowOrbsFor(FIRST, HOME));
        assertTrue(data.shadowOrbsFor(SECOND, HOME).isEmpty());
        data.placeShadowOrb(SECOND, AWAY, B, 1);
        var saved = PlayerOriginData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow().getAsJsonObject();
        assertEquals(2, saved.getAsJsonArray("shadow_orbs").size());
        var loaded = PlayerOriginData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertEquals(2, loaded.getShadowOrbs().size());
        assertTrue(loaded.shadowOrbsFor(SECOND, HOME).isEmpty());
        assertEquals(List.of(B), loaded.shadowOrbsFor(SECOND, AWAY));
        loaded.removeShadowOrbs(SECOND);
        assertEquals(List.of(A), loaded.shadowOrbsFor(FIRST, HOME));
        loaded.setShadowOrbs(List.of(B));
        assertEquals(List.of(B), loaded.shadowOrbsFor(FIRST, HOME));
        loaded.clear();
        assertTrue(loaded.getShadowOrbs().isEmpty());
    }

    @Test
    void capAndDimensionChangesAffectOnlyThePlacingPower() {
        var data = new PlayerOriginData();
        data.placeShadowOrb(FIRST, HOME, A, 2);
        data.placeShadowOrb(FIRST, HOME, B, 2);
        data.placeShadowOrb(SECOND, HOME, A, 1);
        data.placeShadowOrb(SECOND, HOME, B, 1);
        assertEquals(List.of(A, B), data.shadowOrbsFor(FIRST, HOME));
        assertEquals(List.of(B), data.shadowOrbsFor(SECOND, HOME));
        data.placeShadowOrb(FIRST, AWAY, A, 2);
        assertTrue(data.shadowOrbsFor(FIRST, HOME).isEmpty());
        assertEquals(List.of(A), data.shadowOrbsFor(FIRST, AWAY));
        assertEquals(List.of(B), data.shadowOrbsFor(SECOND, HOME));
    }
}
