package com.cyberday1.neoorigins.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.ContextChain;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandResultCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.execution.CustomCommandExecutor;
import net.minecraft.commands.execution.CustomModifierExecutor;
import net.minecraft.commands.execution.ExecutionContext;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.world.level.gamerules.GameRules;

/** Runs a command and returns its result at once, for the {@code command} condition. */
public final class CommandScore {

    private CommandScore() {}

    /**
     * Brigadier runs a plain command: its result, or the number of successful
     * forks under an {@code execute}. {@code return}, {@code function} and
     * {@code execute if function} only run in an {@link ExecutionContext}.
     */
    public static int run(CommandSourceStack source, String command) throws CommandSyntaxException {
        CommandDispatcher<CommandSourceStack> dispatcher = source.getServer().getCommands().getDispatcher();
        ParseResults<CommandSourceStack> parse = dispatcher.parse(command, source);
        if (parse.getReader().canRead()) return dispatcher.execute(parse);
        CommandContext<CommandSourceStack> context = parse.getContext().build(command);
        ContextChain<CommandSourceStack> chain = ContextChain.tryFlatten(context).orElse(null);
        if (chain == null || !needsExecutionContext(context)) return dispatcher.execute(parse);
        return runInOwnContext(source, command, context, chain);
    }

    private static boolean needsExecutionContext(CommandContext<CommandSourceStack> context) {
        for (var c = context; c != null; c = c.getChild()) {
            if (c.getRedirectModifier() instanceof CustomModifierExecutor<?>
                || c.getCommand() instanceof CustomCommandExecutor<?>) return true;
        }
        return false;
    }

    /**
     * Uses a private context, not {@code Commands#executeCommandInContext}: that
     * one only queues while another command or function is running, and the
     * condition needs its answer now.
     */
    private static int runInOwnContext(CommandSourceStack source, String command,
                                       CommandContext<CommandSourceStack> context,
                                       ContextChain<CommandSourceStack> chain) {
        boolean forked = false;
        for (var c = context; c != null; c = c.getChild()) forked |= c.isForked();
        boolean countForks = forked && !(context.getLastChild().getCommand() instanceof CustomCommandExecutor<?>);

        Score score = new Score();
        CommandResultCallback perSource = forked
            ? (success, result) -> score.result += countForks ? (success ? 1 : 0) : result
            : (success, result) -> score.result = result;
        CommandResultCallback onReturn = (success, result) -> score.returned = result;

        GameRules rules = source.getLevel().getGameRules();
        int commandLimit = Math.max(1, rules.get(GameRules.MAX_COMMAND_SEQUENCE_LENGTH));
        int forkLimit = rules.get(GameRules.MAX_COMMAND_FORKS);
        try (var execution = new ExecutionContext<CommandSourceStack>(commandLimit, forkLimit, Profiler.get())) {
            ExecutionContext.queueInitialCommandExecution(
                execution, command, chain, source.withCallback(perSource), onReturn);
            execution.runCommandQueue();
        }
        return score.returned != null ? score.returned : score.result;
    }

    private static final class Score {
        int result;
        Integer returned;
    }
}
