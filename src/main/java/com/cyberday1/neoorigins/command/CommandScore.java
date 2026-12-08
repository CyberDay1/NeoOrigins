package com.cyberday1.neoorigins.command;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.ContextChain;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandResultCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ExecutionCommandSource;
import net.minecraft.commands.ParseBox;
import net.minecraft.commands.ParseContext;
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
     *
     * <p>26.4 parses against a {@link ParseContext} tree ({@code Commands#parseBox})
     * instead of the {@code CommandSourceStack} dispatcher, so the plain path runs
     * the flattened chain itself, exactly as {@code CommandDispatcher#execute} did:
     * {@link ContextChain#executeAll} with the dispatcher's result consumer.
     * {@link ParseBox.Result#unpack} throws the same syntax errors that
     * {@code execute} threw for an unparsable or incomplete command.
     */
    public static int run(CommandSourceStack source, String command) throws CommandSyntaxException {
        ParseBox.Result parse = source.getServer().getCommands().parseBox()
            .parse(command, ParseContext.of(source));
        ContextChain<CommandSourceStack> chain = parse.unpack();
        @SuppressWarnings("unchecked")
        CommandContext<CommandSourceStack> context = (CommandContext<CommandSourceStack>) (CommandContext<?>)
            parse.getParseResults().getContext().build(command);
        if (!needsExecutionContext(context)) {
            return chain.executeAll(source, ExecutionCommandSource.resultConsumer());
        }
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
