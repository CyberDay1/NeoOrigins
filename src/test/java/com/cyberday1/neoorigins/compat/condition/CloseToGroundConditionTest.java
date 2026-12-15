package com.cyberday1.neoorigins.compat.condition;

import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code close_to_ground} (#181): a collision-bearing block, or with
 * {@code include_fluid} any fluid, within {@code distance} blocks below the
 * feet block. Real block states, so "solid" is the game's own collision shape.
 */
class CloseToGroundConditionTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final int FEET_Y = 64;

    /** A player whose feet block is (0, feetY, 0) in a column holding only {@code blocks}. */
    private static ServerPlayer playerOver(int feetY, Map<Integer, Block> blocks) {
        Map<Integer, BlockState> column = new HashMap<>();
        blocks.forEach((y, b) -> column.put(y, b.defaultBlockState()));
        ServerLevel level = mock(ServerLevel.class);
        when(level.getMinY()).thenReturn(-64);
        when(level.getBlockState(any(BlockPos.class))).thenAnswer(i -> {
            BlockPos pos = i.getArgument(0);
            if (pos.getX() != 0 || pos.getZ() != 0) return Blocks.AIR.defaultBlockState();
            return column.getOrDefault(pos.getY(), Blocks.AIR.defaultBlockState());
        });
        ServerPlayer player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        when(player.blockPosition()).thenReturn(new BlockPos(0, feetY, 0));
        return player;
    }

    private static ServerPlayer over(Block block, int y) {
        return playerOver(FEET_Y, Map.of(y, block));
    }

    private static boolean test(ServerPlayer player, String fields) {
        String json = "{\"type\": \"neoorigins:close_to_ground\"" + fields + "}";
        return ConditionParser.parse(JsonParser.parseString(json).getAsJsonObject(), "test").test(player);
    }

    @Test
    void standingOnStoneIsCloseToGround() {
        assertTrue(test(over(Blocks.STONE, FEET_Y - 1), ""));
    }

    @Test
    void distanceIsCountedInBlocksBelowTheFeetBlock() {
        assertTrue(test(over(Blocks.STONE, FEET_Y - 8), ""), "8 below is within the default 8");
        assertFalse(test(over(Blocks.STONE, FEET_Y - 9), ""), "9 below is past the default 8");
        assertTrue(test(over(Blocks.STONE, FEET_Y - 9), ", \"distance\": 9"));
        assertFalse(test(over(Blocks.STONE, FEET_Y - 3), ", \"distance\": 2"));
    }

    @Test
    void openAirIsNotCloseToGround() {
        assertFalse(test(playerOver(FEET_Y, Map.of()), ""));
    }

    /** Soul sand's top is 14/16, so a player standing on it has their feet inside it. */
    @Test
    void theFeetBlockItselfCounts() {
        assertTrue(test(over(Blocks.SOUL_SAND, FEET_Y), ", \"distance\": 1"));
    }

    /** Grass and flowers have no collision shape: you cannot stand on them. */
    @Test
    void blocksWithoutCollisionAreNotGround() {
        assertFalse(test(over(Blocks.SHORT_GRASS, FEET_Y - 1), ""));
        assertFalse(test(over(Blocks.POPPY, FEET_Y - 1), ""));
    }

    @Test
    void fluidsCountOnlyWithIncludeFluid() {
        assertFalse(test(over(Blocks.WATER, FEET_Y - 1), ""));
        assertFalse(test(over(Blocks.LAVA, FEET_Y - 1), ""));
        assertFalse(test(over(Blocks.WATER, FEET_Y - 1), ", \"include_fluid\": false"));
        assertTrue(test(over(Blocks.WATER, FEET_Y - 1), ", \"include_fluid\": true"));
        assertTrue(test(over(Blocks.LAVA, FEET_Y - 1), ", \"include_fluid\": true"));
        assertFalse(test(over(Blocks.WATER, FEET_Y - 9), ", \"include_fluid\": true"),
            "include_fluid widens what counts, not how far it looks");
    }

    /** A swimming player has water in the feet block. */
    @Test
    void includeFluidCountsTheFluidTheFeetAreIn() {
        assertTrue(test(over(Blocks.WATER, FEET_Y), ", \"include_fluid\": true, \"distance\": 1"));
    }

    /** distance 0 or negative clamps to 1, as on cover, rather than always failing. */
    @Test
    void distanceBelowOneClampsToOne() {
        assertTrue(test(over(Blocks.STONE, FEET_Y - 1), ", \"distance\": 0"));
        assertFalse(test(over(Blocks.STONE, FEET_Y - 2), ", \"distance\": 0"));
        assertTrue(test(over(Blocks.STONE, FEET_Y - 1), ", \"distance\": -5"));
    }

    @Test
    void invertedIsTheComplement() {
        assertFalse(test(over(Blocks.STONE, FEET_Y - 1), ", \"inverted\": true"));
        assertTrue(test(over(Blocks.STONE, FEET_Y - 20), ", \"inverted\": true"));
    }

    /** The scan stops at the bottom of the world instead of reading below it. */
    @Test
    void theScanStopsAtTheWorldBottom() {
        assertFalse(test(playerOver(-63, Map.of(-70, Blocks.BEDROCK)), ", \"distance\": 20"));
        assertTrue(test(playerOver(-63, Map.of(-64, Blocks.BEDROCK)), ", \"distance\": 20"));
    }

    @Test
    void registeredUnderItsIdAndReachableFromOtherNamespaces() {
        assertNotNull(BuiltinConditions.get("neoorigins:close_to_ground"));
        assertTrue(ConditionParser.KNOWN_TYPES.contains("neoorigins:close_to_ground"));
        String json = "{\"type\": \"origins:close_to_ground\"}";
        assertTrue(ConditionParser.parse(JsonParser.parseString(json).getAsJsonObject(), "test")
            .test(over(Blocks.STONE, FEET_Y - 1)));
    }
}
