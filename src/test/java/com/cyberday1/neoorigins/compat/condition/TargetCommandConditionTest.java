package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.command.CommandPowerGuard;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.RealCommands;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;

/** #165: the command condition has a target form that runs as the target. */
class TargetCommandConditionTest {

    private static final String COMMAND = "execute if entity @s";

    private CommandDispatcher<CommandSourceStack> dispatcher;
    private Zombie zombie;
    private ServerPlayer actor;
    private boolean loadedAdmin;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void rig() {
        CommandPowerGuard.clearParseMemory();
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        Commands commands = Mockito.spy(RealCommands.commands());
        dispatcher = Mockito.spy(commands.getDispatcher());
        Mockito.doReturn(dispatcher).when(commands).getDispatcher();
        MinecraftServer server = RealCommands.server(commands);

        ServerLevel level = Mockito.mock(ServerLevel.class);
        Mockito.when(level.getServer()).thenReturn(server);
        zombie = Mockito.mock(Zombie.class);
        Mockito.when(zombie.level()).thenReturn(level);
        Mockito.when(zombie.createCommandSourceStackForNameResolution(level)).thenReturn(new CommandSourceStack(
            CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, LevelBasedPermissionSet.ALL,
            Component.literal("Zombie"), server).withEntity(zombie));
        actor = Mockito.mock(ServerPlayer.class);
    }

    @AfterEach
    void tearDown() {
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
        CommandPowerGuard.clearParseMemory();
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static ParseResults<CommandSourceStack> anyParse() {
        return any();
    }

    private static String condition(int compareTo) {
        return "{\"type\": \"origins:command\", \"command\": \"" + COMMAND + "\", \"compare_to\": " + compareTo + "}";
    }

    @Test
    void runsAsTheTarget() throws Exception {
        Mockito.doReturn(7).when(dispatcher).execute(anyParse());
        TargetCondition cond = TargetConditionParser.parse(json(condition(1)), "test");
        assertNotNull(cond);
        assertTrue(cond.test(zombie, actor));
        Mockito.verify(dispatcher).execute(argThat((ParseResults<CommandSourceStack> parse) -> {
            CommandSourceStack src = parse.getContext().getSource();
            return parse.getReader().getString().equals(COMMAND) && src.getEntity() == zombie
                && src.permissions() == LevelBasedPermissionSet.GAMEMASTER;
        }));
        Mockito.verify(actor, Mockito.never()).createCommandSourceStack();
    }

    @Test
    void comparesTheReturnedValue() throws Exception {
        Mockito.doReturn(7).when(dispatcher).execute(anyParse());
        assertFalse(TargetConditionParser.parse(json(condition(10)), "test").test(zombie, actor));
    }

    /** The reporter's shape: a command inside target_condition, read on a mob. */
    @Test
    void compilesInsideTargetCondition() throws Exception {
        Mockito.doReturn(1).when(dispatcher).execute(anyParse());
        TargetCondition cond = TargetConditionParser.parse(json(
            "{\"type\": \"neoorigins:target_condition\", \"condition\": " + condition(1) + "}"), "test");
        assertNotNull(cond);
        assertTrue(cond.test(zombie, actor));
    }

    @Test
    void aBlockedCommandDoesNotRun() throws Exception {
        TargetCondition cond = TargetConditionParser.parse(json(
            "{\"type\": \"neoorigins:command\", \"command\": \"op @s\"}"), "test");
        assertFalse(cond.test(zombie, actor));
        Mockito.verify(dispatcher, Mockito.never()).execute(anyParse());
    }
}
