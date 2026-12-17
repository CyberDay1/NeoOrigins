package com.cyberday1.neoorigins.compat.condition;

import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Old block-only packs must never pass just because a target or wall is nearby. */
class RaycastConditionEntityTest {

    /** A player whose look ray hits a block. */
    private static ServerPlayer lookingAtABlock() {
        ServerPlayer player = mock(ServerPlayer.class);
        ServerLevel level = mock(ServerLevel.class);
        when(player.getEyePosition()).thenReturn(new Vec3(0.5, 65.6, 0.5));
        when(player.getLookAngle()).thenReturn(new Vec3(0, -1, 0));
        when(player.level()).thenReturn(level);
        when(level.clip(any())).thenReturn(new BlockHitResult(
            new Vec3(0.5, 64.0, 0.5), Direction.UP, new BlockPos(0, 63, 0), false));
        return player;
    }

    private static boolean test(String json) {
        return ConditionParser.parse(JsonParser.parseString(json).getAsJsonObject(), "test")
            .test(lookingAtABlock());
    }

    @Test
    void aBlockHitMatches() {
        assertTrue(test("{\"type\": \"neoorigins:raycast\"}"));
        assertTrue(test("{\"type\": \"neoorigins:raycast\", \"entity\": false}"));
    }

    @Test
    void ambiguousEntityModeNeverMatches() {
        assertFalse(test("{\"type\": \"neoorigins:raycast\", \"entity\": true}"));
    }

    @Test
    void filtersRequireExplicitEntityModeAndParseableChildren() {
        for (String fields : java.util.List.of(
                "\"block\":false",
                "\"bientity_condition\":{\"type\":\"origins:constant\",\"value\":true}",
                "\"block\":false,\"entity\":true,\"block_condition\":{}",
                "\"block\":false,\"entity\":true,\"bientity_condition\":\"broken\"",
                "\"block\":false,\"entity\":true,\"bientity_condition\":{\"type\":\"unknown:test\"}",
                "\"block\":false,\"entity\":true,\"bientity_condition\":{\"type\":\"origins:in_set\"}",
                "\"block\":false,\"entity\":true,\"distance\":-1")) {
            assertFalse(test("{\"type\":\"origins:raycast\"," + fields + "}"), fields);
        }
    }

    @Test
    void actorSetLookupIsScopedToRaycasts() {
        var filter = JsonParser.parseString("""
            {"type":"apoli:in_set","set":"marked"}
            """).getAsJsonObject();
        org.junit.jupiter.api.Assertions.assertNull(TargetConditionParser.parse(filter, "legacy"));
        org.junit.jupiter.api.Assertions.assertNull(TargetConditionParser.parseBiEntity(filter, "legacy"));
        var actor = mock(ServerPlayer.class);
        when(actor.level()).thenReturn(mock(ServerLevel.class));
        var target = mock(net.minecraft.world.entity.LivingEntity.class);
        var data = new com.cyberday1.neoorigins.attachment.PlayerOriginData();
        when(target.getUUID()).thenReturn(java.util.UUID.randomUUID());
        when(actor.getData(com.cyberday1.neoorigins.attachment.OriginAttachments.originData())).thenReturn(data);
        var gate = TargetConditionParser.parseRaycastFilter(filter, "test");
        assertFalse(gate.test(actor, target));
        data.addToEntitySet(actor, "marked", target.getUUID());
        assertTrue(gate.test(actor, target));
        data.clearEntitySet("marked");
        assertFalse(gate.test(actor, target));
    }
}
