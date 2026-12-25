package com.cyberday1.neoorigins.compat.action;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacyLevelScoreTest {
    @Test void missingHolderOnlySeedsAReadOnlyLevelObjectiveWithTheActualLevel() {
        var board = new net.minecraft.server.ServerScoreboard(mock(net.minecraft.server.MinecraftServer.class, RETURNS_DEEP_STUBS));
        var player = mock(ServerPlayer.class);
        var level = mock(net.minecraft.server.level.ServerLevel.class, RETURNS_DEEP_STUBS);
        when(player.level()).thenReturn(level);
        var server = level.getServer();
        doReturn(board).when(server).getScoreboard();
        when(player.getScoreboardName()).thenReturn("Fox");
        player.experienceLevel = 27;
        var xp = board.addObjective("player.xp", ObjectiveCriteria.LEVEL, Component.literal("XP"),
            ObjectiveCriteria.RenderType.INTEGER, false, null);
        var other = board.addObjective("other", ObjectiveCriteria.DUMMY, Component.literal("Other"),
            ObjectiveCriteria.RenderType.INTEGER, false, null);

        assertTrue(BuiltinActions.initializeLevelScore(player, "/scoreboard players add player.xp 0"));
        assertEquals(27, board.getPlayerScoreInfo(player, xp).value());
        assertFalse(BuiltinActions.initializeLevelScore(player, "scoreboard players add @s player.xp 0"));
        assertFalse(BuiltinActions.initializeLevelScore(player, "scoreboard players add player.xp 1"));
        assertFalse(BuiltinActions.initializeLevelScore(player, "scoreboard players add other 0"));
        assertNull(board.getPlayerScoreInfo(player, other));
    }
}
