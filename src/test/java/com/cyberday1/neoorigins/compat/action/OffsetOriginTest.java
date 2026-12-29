package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.compat.condition.ConditionParser;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.rig.BlockEditLevel;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** offset shifts from the targeted block, or from the player's own block without one (issue #191). */
class OffsetOriginTest {

    private static final BlockPos FEET = new BlockPos(0, 64, 0);
    private static final BlockPos HIT = new BlockPos(10, 70, -4);
    private static final String STONE_BELOW = """
        {"type":"neoorigins:offset","y":-1,"action":{"type":"neoorigins:set_block","block":"minecraft:stone"}}""";
    private static final String WATER_BELOW = """
        {"type":"neoorigins:offset","y":-1,"condition":{"type":"neoorigins:block","block":"minecraft:water"}}""";

    private static boolean loadedAdmin;

    private BlockEditLevel world;
    private ServerPlayer player;

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
    }

    @AfterAll
    static void restore() {
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
    }

    @BeforeEach
    void freshWorld() {
        world = new BlockEditLevel();
        player = world.player(true);
        Mockito.when(player.blockPosition()).thenReturn(FEET);
    }

    private static JsonObject json(String body) {
        return JsonParser.parseString(body).getAsJsonObject();
    }

    private void run(String action, Object context) {
        Object previous = ActionContextHolder.set(context);
        try {
            ActionParser.parse(json(action), "test").execute(player);
            assertSame(context, ActionContextHolder.get());
        } finally {
            ActionContextHolder.restore(previous);
        }
    }

    private boolean check(String condition, Object context) {
        Object previous = ActionContextHolder.set(context);
        try {
            return ConditionParser.parse(json(condition), "test").test(player);
        } finally {
            ActionContextHolder.restore(previous);
        }
    }

    @Test
    void actionShiftsFromThePlayerWithoutABlockTarget() {
        run(STONE_BELOW, null);
        assertSame(Blocks.STONE, world.at(FEET.below()).getBlock());
        assertEquals(1, world.writes);
    }

    @Test
    void actionShiftsFromEveryKindOfBlockTarget() {
        run(STONE_BELOW, new ActionParser.RaycastBlockContext(HIT));
        assertSame(Blocks.STONE, world.at(HIT.below()).getBlock());
        run(STONE_BELOW.replace("-1", "2"), new EventPowerIndex.BlockHitContext(world.level, HIT));
        assertSame(Blocks.STONE, world.at(HIT.above(2)).getBlock());
        assertEquals(2, world.writes);
    }

    @Test
    void aHitInAnotherLevelIsNeverMovedIntoThePlayersLevel() {
        var elsewhere = new BlockEditLevel();
        run(STONE_BELOW, new EventPowerIndex.BlockHitContext(elsewhere.level, HIT));
        assertEquals(0, world.writes);
        assertSame(Blocks.STONE, elsewhere.at(HIT).getBlock());
        elsewhere.blocks.put(HIT.below(), Blocks.WATER.defaultBlockState());
        assertFalse(check(WATER_BELOW, new EventPowerIndex.BlockHitContext(elsewhere.level, HIT)));
    }

    @Test
    void aMissingActionStaysANoOp() {
        run("""
            {"type":"neoorigins:offset","y":-1,"condition":{"type":"neoorigins:set_block","block":"minecraft:stone"}}""", null);
        assertEquals(0, world.writes);
    }

    @Test
    void conditionReadsTheShiftedBlockWhereverAnEntityConditionGoes() {
        String here = WATER_BELOW.replace("\"y\":-1", "\"y\":0,\"x\":0,\"z\":0");
        assertFalse(check(here, null));
        assertFalse(check(WATER_BELOW, null));

        world.blocks.put(FEET, Blocks.WATER.defaultBlockState());
        assertTrue(check(here, null));
        assertFalse(check(WATER_BELOW, null));

        world.blocks.put(FEET.below(), Blocks.WATER.defaultBlockState());
        assertTrue(check(WATER_BELOW, null));
        assertTrue(check(WATER_BELOW.replace("neoorigins:offset", "origins:offset"), null));
        assertTrue(check("{\"type\":\"neoorigins:and\",\"conditions\":[" + WATER_BELOW + "]}", null));
        assertFalse(check(WATER_BELOW, new ActionParser.RaycastBlockContext(HIT)));
    }

    @Test
    void invertedAppliesOnceAndAnUnreadableConditionStaysFalse() {
        String inverted = WATER_BELOW.replace("\"y\":-1", "\"y\":-1,\"inverted\":true");
        assertTrue(check(inverted, null));
        world.blocks.put(FEET.below(), Blocks.WATER.defaultBlockState());
        assertFalse(check(inverted, null));
        assertFalse(check("{\"type\":\"neoorigins:offset\",\"y\":1,\"inverted\":true}", null));
    }

    @Test
    void aBranchAndItsActionUseTheSameBlock() {
        String branch = "{\"type\":\"neoorigins:if_else\",\"condition\":" + WATER_BELOW + ",\"if_action\":" + STONE_BELOW + "}";
        run(branch, null);
        assertEquals(0, world.writes);
        world.blocks.put(FEET.below(), Blocks.WATER.defaultBlockState());
        run(branch, null);
        assertSame(Blocks.STONE, world.at(FEET.below()).getBlock());
        assertNull(ActionContextHolder.get());
    }
}
