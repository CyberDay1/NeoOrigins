package com.cyberday1.neoorigins.command;

import com.cyberday1.neoorigins.compat.CompatAttachments;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealCommands;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.network.chat.Component;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ResourceOperationCommandTest {
    @Test
    void scoreboardOperatorsWorkInPowerCommands() throws Exception {
        var commands = RealCommands.fresh();
        OriginsCompatCommands.register(commands.getDispatcher());
        var server = RealCommands.server(commands);
        var board = new ServerScoreboard(server);
        when(server.getScoreboard()).thenReturn(board);
        var player = PlayerLifecycle.realPlayer(server);
        var rules = new net.minecraft.world.level.gamerules.GameRules(net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS);
        when(player.level().getGameRules()).thenReturn(rules);
        player.connection = mock(ServerGamePacketListenerImpl.class);
        var source = player.createCommandSourceStack().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER).withSuppressedOutput();
        var objective = board.addObjective("thorigins.thunder.struck", ObjectiveCriteria.DUMMY,
            Component.literal("Strikes"), ObjectiveCriteria.RenderType.INTEGER, false, null);
        var score = board.getOrCreatePlayerScore(player, objective);
        var resources = player.getData(CompatAttachments.resourceState());
        String key = "thorigins:thtransform_rolls";
        String command = "resource operation @s " + key + " %s @s thorigins.thunder.struck";
        for (var test : Map.of("=", 3, "+=", 11, "-=", 5, "*=", 24, "/=", 2, "%=", 2,
                "<", 3, ">", 8, "><", 3).entrySet()) {
            resources.set(key, 8);
            score.set(3);
            String op = test.getKey();
            assertEquals(test.getValue(), CommandScore.run(source, command.formatted(op)), op);
            assertEquals(test.getValue(), resources.get(key, -1), op);
            assertEquals("><".equals(op) ? 8 : 3, score.get(), op);
        }
        score.set(0);
        assertThrows(CommandSyntaxException.class, () -> CommandScore.run(source, command.formatted("/=")));
        assertFalse(OriginsCompatCommands.parsesCleanly(source, command.formatted("==")));
        assertFalse(OriginsCompatCommands.parsesCleanly(source.withPermission(net.minecraft.server.permissions.PermissionSet.NO_PERMISSIONS), command.formatted("=")));
        assertTrue(OriginsCompatCommands.parsesCleanly(source,
            "resource operation @s thorigins:fox/thhunger_food_level_resource = @s foodLevel"));
    }
}
