package com.cyberday1.neoorigins.rig;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.ParseContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.mockito.Mockito;

import java.util.function.Consumer;

/**
 * The game's own command dispatcher, with every vanilla command registered,
 * behind a mocked server. Enough to parse any command exactly as the game
 * would; a command that touches the world needs its own stubs.
 *
 * <p>26.4 parses against a {@link ParseContext} built from the source: its
 * level's enabled features and the server's reloadable registries. So the mocked
 * server answers {@code reloadableRegistries().lookup()} with the vanilla world
 * lookup, and every source here has a level that reports the vanilla features.
 */
public final class RealCommands {

    private static Commands commands;
    private static HolderLookup.Provider registries;

    private RealCommands() {}

    public static synchronized Commands commands() {
        if (commands == null) commands = fresh();
        return commands;
    }

    /** An unshared dispatcher. */
    public static Commands fresh() {
        return fresh(dispatcher -> {});
    }

    /**
     * An unshared dispatcher with {@code extra} commands. 26.4 copies the tree into
     * its parse tree when {@link Commands} is built, so a test's own commands have
     * to be registered here, not on a dispatcher afterwards.
     */
    public static Commands fresh(Consumer<CommandDispatcher<CommandSourceStack>> extra) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        CommandBuildContext context = Commands.createValidationContext();
        return new Commands(dispatcher -> {
            Commands.registerVanillaCommands(dispatcher, Commands.CommandSelection.DEDICATED, context);
            extra.accept(dispatcher);
        });
    }

    /** The vanilla world registries, as the parse context reads them. */
    public static synchronized HolderLookup.Provider registries() {
        if (registries == null) registries = VanillaRegistries.createWorldLookup();
        return registries;
    }

    /** A deep-stubbed server whose {@code getCommands()} is {@code commands}, with a real server source. */
    public static MinecraftServer server(Commands commands) {
        MinecraftServer server = Mockito.mock(MinecraftServer.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(server.getCommands()).thenReturn(commands);
        Mockito.when(server.reloadableRegistries().lookup()).thenReturn(registries());
        // The server's own source, owner level, as the game builds it.
        ServerLevel overworld = level(server);
        Mockito.when(server.createCommandSourceStack()).thenAnswer(inv -> new CommandSourceStack(
            CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, overworld, LevelBasedPermissionSet.OWNER,
            Component.literal("Server"), server));
        return server;
    }

    /** A deep-stubbed level on {@code server} that reports the vanilla feature flags. */
    public static ServerLevel level(MinecraftServer server) {
        ServerLevel level = Mockito.mock(ServerLevel.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(level.getServer()).thenReturn(server);
        Mockito.when(level.enabledFeatures()).thenReturn(FeatureFlags.VANILLA_SET);
        return level;
    }

    /** A permission-2 source on a server that parses with the real dispatcher. */
    public static CommandSourceStack source() {
        MinecraftServer server = server(commands());
        return new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, level(server),
            LevelBasedPermissionSet.GAMEMASTER, Component.literal("rig"), server);
    }
}
