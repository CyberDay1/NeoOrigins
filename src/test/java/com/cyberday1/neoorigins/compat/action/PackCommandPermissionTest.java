package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.command.CommandPowerGuard;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.rig.RealCommands;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

/**
 * Pack commands run as the player at permission level 2, as on 1.21.1: enough
 * for /function, /effect and /give from a non-op player, but never the owner
 * level of the server's own source.
 */
class PackCommandPermissionTest {

    private static final String COMMAND = "say hi";

    private Commands commands;
    private ServerPlayer player;
    private MockedStatic<AdminConfig> admin;
    private MockedStatic<ContentTogglesConfig> toggles;

    @BeforeEach
    void rig() {
        CommandPowerGuard.clearParseMemory();
        admin = Mockito.mockStatic(AdminConfig.class);
        toggles = Mockito.mockStatic(ContentTogglesConfig.class);
        commands = Mockito.spy(RealCommands.commands());
        Mockito.doNothing().when(commands).performPrefixedCommand(any(), any());
        MinecraftServer server = RealCommands.server(commands);
        ServerLevel level = Mockito.mock(ServerLevel.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(level.getWorldBorder()).thenReturn(new WorldBorder());
        Mockito.when(level.getServer()).thenReturn(server);
        UUID uuid = UUID.randomUUID();
        player = new ServerPlayer(server, level, new GameProfile(uuid, "rig_" + uuid.toString().substring(0, 8)),
            ClientInformation.createDefault());
    }

    @AfterEach
    void tearDown() {
        toggles.close();
        admin.close();
        CommandPowerGuard.clearParseMemory();
    }

    private static JsonObject json(String body) {
        return JsonParser.parseString(body).getAsJsonObject();
    }

    private List<CommandSourceStack> sourcesRun() {
        ArgumentCaptor<CommandSourceStack> src = ArgumentCaptor.forClass(CommandSourceStack.class);
        Mockito.verify(commands, Mockito.atLeastOnce()).performPrefixedCommand(src.capture(), eq(COMMAND));
        return src.getAllValues();
    }

    private void assertPlayerAtLevel2(CommandSourceStack src) {
        assertSame(LevelBasedPermissionSet.GAMEMASTER, src.permissions(), "permission");
        assertSame(player, src.getEntity(), "@s");
        assertEquals(player.getPlainTextName(), src.getTextName(), "the source should be the player, not the server");
        assertSame(player.level(), src.getLevel());
        assertTrue(src.isSilent(), "output must stay suppressed");
    }

    @Test
    void executeCommand() {
        ActionParser.parse(json("{\"type\": \"origins:execute_command\", \"command\": \"" + COMMAND + "\"}"),
            "apack:cmd").execute(player);
        CommandSourceStack src = sourcesRun().get(0);
        assertPlayerAtLevel2(src);
        assertEquals(player.position(), src.getPosition());
    }

    @Test
    void raycastCommandAlongRay() {
        EntityAction action = ActionParser.parse(json("{\"type\": \"origins:raycast\", \"distance\": 3,"
            + " \"block\": false, \"entity\": false, \"command_along_ray\": \"" + COMMAND + "\"}"), "apack:beam");
        try {
            action.execute(player);
        } catch (RuntimeException ignored) {
            // The ray walk after the along-ray commands needs a real world.
        }
        List<CommandSourceStack> steps = sourcesRun();
        assertFalse(steps.isEmpty());
        for (CommandSourceStack src : steps) assertPlayerAtLevel2(src);
    }

    @Test
    void raycastCommandAtHit() {
        Vec3 hit = new Vec3(0.5, 64, 2.5);
        Mockito.when(player.level().clip(any())).thenReturn(
            new BlockHitResult(hit, Direction.UP, new BlockPos(0, 64, 2), false));
        EntityAction action = ActionParser.parse(json("{\"type\": \"origins:raycast\", \"distance\": 3,"
            + " \"block\": true, \"entity\": false, \"command_at_hit\": \"" + COMMAND + "\"}"), "apack:blink");
        try {
            action.execute(player);
        } catch (RuntimeException ignored) {
            // Anything past the hit command needs a real world.
        }
        CommandSourceStack src = sourcesRun().get(0);
        assertPlayerAtLevel2(src);
        assertEquals(hit, src.getPosition());
    }
}
