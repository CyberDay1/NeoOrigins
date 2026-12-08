package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.command.CommandPowerGuard;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.RealCommands;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.functions.CommandFunction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #165: what the command condition scores, on the game's own commands. */
class CommandConditionValueTest {

    private final List<String> ran = new ArrayList<>();
    private CommandDispatcher<CommandSourceStack> dispatcher;
    private Commands commands;
    /** What the {@code probe} command runs. */
    private java.util.function.IntSupplier probe = () -> 1;
    private MinecraftServer server;
    private ServerLevel level;
    private Zombie zombie;
    private boolean loadedAdmin;

    @BeforeEach
    void rig() {
        CommandPowerGuard.clearParseMemory();
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        // 26.4 snapshots the tree into its parse tree when Commands is built, so the
        // test commands go in at construction; the raw dispatcher is kept for the
        // Brigadier-only check below.
        commands = RealCommands.fresh(d -> {
            dispatcher = d;
            d.register(Commands.literal("seven").executes(c -> 7));
            d.register(Commands.literal("zero").executes(c -> 0));
            d.register(Commands.literal("explode").executes(c -> {
                throw new IllegalStateException("explode");
            }));
            d.register(Commands.literal("thrice").fork(d.getRoot(),
                c -> List.of(c.getSource(), c.getSource(), c.getSource())));
            d.register(Commands.literal("mark").then(Commands.literal("a").executes(c -> mark("a")))
                .then(Commands.literal("b").executes(c -> mark("b"))));
            d.register(Commands.literal("self").executes(c -> c.getSource().getEntity() == zombie ? 1 : 0));
            d.register(Commands.literal("probe").executes(c -> probe.getAsInt()));
        });

        server = RealCommands.server(commands);
        level = RealCommands.level(server);
        GameRules rules = new GameRules(FeatureFlags.DEFAULT_FLAGS);
        Mockito.when(level.getGameRules()).thenReturn(rules);
        zombie = Mockito.mock(Zombie.class);
        Mockito.when(zombie.level()).thenReturn(level);
        Mockito.when(zombie.createCommandSourceStackForNameResolution(level)).thenReturn(source());
        Mockito.when(server.getFunctions().get(Mockito.any())).thenReturn(Optional.empty());
    }

    @AfterEach
    void tearDown() {
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
        CommandPowerGuard.clearParseMemory();
    }

    private CommandSourceStack source() {
        return new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, level,
            LevelBasedPermissionSet.GAMEMASTER, Component.literal("Zombie"), server).withEntity(zombie);
    }

    private int mark(String name) {
        ran.add(name);
        return 1;
    }

    private void function(String id, String... lines) {
        Identifier key = Identifier.parse(id);
        // As ServerFunctionLibrary compiles a function on 26.4: through the parse tree.
        CommandFunction<CommandSourceStack> function = CommandFunction.fromLines(key,
            fid -> input -> commands.parseBox().parse(input, ParseContext.of(source())).unpack(),
            List.of(lines));
        Mockito.when(server.getFunctions().get(key)).thenReturn(Optional.of(function));
    }

    private boolean scores(String command, int value) {
        JsonObject json = new JsonObject();
        json.addProperty("type", "neoorigins:command");
        json.addProperty("command", command);
        json.addProperty("comparison", "==");
        json.addProperty("compare_to", value);
        return TargetConditionParser.parse(json, "test").test(zombie, Mockito.mock(ServerPlayer.class));
    }

    private void assertScores(int value, String command) {
        assertTrue(scores(command, value), () -> "'" + command + "' should score " + value);
    }

    /** Why CommandScore exists. */
    @Test
    void brigadierAloneCannotRunReturnOrFunction() {
        function("test:one", "return 1");
        assertThrows(UnsupportedOperationException.class, () -> dispatcher.execute("return 1", source()));
        assertThrows(UnsupportedOperationException.class, () -> dispatcher.execute("function test:one", source()));
    }

    @Test
    void returnScoresItsValue() {
        assertScores(1, "execute if entity @s run return 1");
        assertScores(5, "execute if entity @s run return 5");
        assertScores(0, "execute if entity @s run return 0");
        assertScores(3, "/return 3");
        assertScores(0, "return fail");
        assertScores(7, "return run seven");
        assertScores(0, "execute unless entity @s run return 1");
        assertScores(0, "return run execute unless entity @s run seven");
    }

    @Test
    void functionScoresWhatItReturns() {
        function("test:one", "mark a", "return 1", "mark b");
        function("test:five", "return 5");
        function("test:void", "mark b");
        function("test:nested", "return run function test:five");
        assertScores(1, "function test:one");
        assertEquals(List.of("a"), ran);
        assertScores(1, "execute if entity @s run function test:one");
        assertScores(5, "function test:nested");
        assertScores(5, "return run function test:five");
        assertScores(15, "thrice function test:five");
        assertScores(0, "function test:void");
        assertScores(0, "function test:missing");
    }

    @Test
    void ifFunctionGatesTheRest() {
        function("test:yes", "return 1");
        function("test:no", "return 0");
        assertScores(1, "execute if function test:yes run seven");
        assertScores(0, "execute if function test:no run seven");
    }

    @Test
    void theFunctionRunsAsTheEntity() {
        function("test:self", "return run self");
        assertScores(1, "function test:self");
        assertScores(1, "return run self");
    }

    @Test
    void plainCommandsKeepTheirScore() {
        assertScores(7, "seven");
        assertScores(0, "zero");
        assertScores(1, "execute if entity @s");
        assertScores(0, "execute unless entity @s");
        assertScores(1, "execute if entity @s run seven");
        assertScores(3, "thrice seven");
        assertScores(3, "thrice zero");
        assertScores(0, "explode");
        assertScores(0, "no_such_command");
        assertScores(0, "seven trailing");
        assertScores(0, "return run explode");
    }

    /** A condition read while a command or function is running still answers at once. */
    @Test
    void answersInsideARunningFunction() {
        function("test:one", "mark a", "return 1");
        List<Boolean> answers = new ArrayList<>();
        probe = () -> {
            answers.add(scores("function test:one", 1));
            answers.add(scores("return 5", 5));
            answers.add(scores("seven", 7));
            return 1;
        };
        function("test:outer", "probe", "mark b", "return 9");
        server.getCommands().performPrefixedCommand(source(), "function test:outer");
        assertEquals(List.of(true, true, true), answers);
        assertEquals(List.of("a", "b"), ran, "the outer function must carry on after the condition");
    }

    @Test
    void aBlockedRootBehindReturnDoesNotRun() {
        Mockito.clearInvocations(server);
        assertScores(0, "return run reload");
        assertScores(0, "execute if entity @s run return run reload");
        assertTrue(CommandPowerGuard.isBlocked("return run reload"));
        Mockito.verify(server, Mockito.never()).reloadResources(Mockito.any());
    }
}
