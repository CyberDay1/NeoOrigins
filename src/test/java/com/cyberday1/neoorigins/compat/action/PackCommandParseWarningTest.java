package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.command.CommandPowerGuard;
import com.cyberday1.neoorigins.compat.condition.ConditionParser;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.power.builtin.ActiveAbilityPower;
import com.cyberday1.neoorigins.rig.RealCommands;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

/**
 * A pack command that cannot parse used to fail without a trace: every power
 * runs commands on a suppressed-output source, so vanilla's own error went
 * nowhere. Each site that runs a pack command now logs it, naming the power.
 * Driven through the real actions and condition with the game's dispatcher.
 */
// hub: neoorigins/pack-command-parse-warning.md
class PackCommandParseWarningTest {

    private static final String BROKEN = "tellraw @s {\"Triggered\"}";

    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;
    private org.apache.logging.log4j.core.Logger logger;
    private Level previousLevel;
    private Commands commands;
    private MinecraftServer server;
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
        server = RealCommands.server(commands);
        player = realPlayer(server);

        logger = (org.apache.logging.log4j.core.Logger) LogManager.getLogger(NeoOrigins.class);
        previousLevel = logger.getLevel();
        logger.setLevel(Level.ALL);
        appender = new AbstractAppender("parse-warnings", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel() == Level.WARN) warnings.add(event.getMessage().getFormattedMessage());
            }
        };
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.removeAppender(appender);
        appender.stop();
        logger.setLevel(previousLevel);
        toggles.close();
        admin.close();
        CommandPowerGuard.clearParseMemory();
    }

    /** A genuine ServerPlayer whose level answers {@code getServer()} with {@code server}. */
    private static ServerPlayer realPlayer(MinecraftServer server) {
        ServerLevel level = Mockito.mock(ServerLevel.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(level.getWorldBorder()).thenReturn(new WorldBorder());
        Mockito.when(level.getServer()).thenReturn(server);
        UUID uuid = UUID.randomUUID();
        return new ServerPlayer(server, level, new GameProfile(uuid, "rig_" + uuid.toString().substring(0, 8)),
            ClientInformation.createDefault());
    }

    private List<String> parseWarnings() {
        return warnings.stream().filter(w -> w.contains("does not parse")).toList();
    }

    private static JsonObject json(String body) {
        return JsonParser.parseString(body).getAsJsonObject();
    }

    private static String commandJson(String command) {
        JsonObject o = new JsonObject();
        o.addProperty("c", command);
        return o.get("c").toString();
    }

    /** A native active ability whose action is {@code execute_command}, activated as a keypress would. */
    private PowerHolder<?> nativeAbility(String id, String command) {
        JsonObject config = json("{\"type\": \"neoorigins:active_ability\", \"cooldown_ticks\": 20,"
            + " \"entity_action\": {\"type\": \"neoorigins:execute_command\", \"command\": " + commandJson(command) + "}}");
        var type = new ActiveAbilityPower();
        var parsed = type.codec().parse(JsonOps.INSTANCE, config).getOrThrow();
        return new PowerHolder<>(Identifier.parse(id), type, parsed, Component.empty(), Component.empty());
    }

    @Test
    void brokenExecuteCommandNamesThePower() {
        nativeAbility("testpack:broken_trigger", BROKEN).onActivated(player);

        List<String> found = parseWarnings();
        assertEquals(1, found.size(), "expected one parse warning, got " + warnings);
        String w = found.get(0);
        assertTrue(w.contains("testpack:broken_trigger execute_command"), "the power id is missing: " + w);
        assertTrue(w.contains(BROKEN), "the command is missing: " + w);
        // Behaviour is otherwise unchanged: the command is still handed to vanilla.
        Mockito.verify(commands).performPrefixedCommand(any(), eq(BROKEN));
    }

    @Test
    void validExecuteChainDoesNotWarn() {
        nativeAbility("testpack:fine_trigger", "execute as @s run say hi").onActivated(player);
        assertEquals(List.of(), parseWarnings());
        Mockito.verify(commands).performPrefixedCommand(any(), eq("execute as @s run say hi"));
    }

    @Test
    void warnsOncePerPowerAndCommand() {
        var power = nativeAbility("testpack:broken_trigger", BROKEN);
        power.onActivated(player);
        player.tickCount += 100;
        power.onActivated(player);
        Mockito.verify(commands, Mockito.times(2)).performPrefixedCommand(any(), eq(BROKEN));
        assertEquals(1, parseWarnings().size(), "a repeating power must not flood the log: " + warnings);
    }

    @Test
    void apoliExecuteCommand() {
        EntityAction action = ActionParser.parse(json(
            "{\"type\": \"origins:execute_command\", \"command\": " + commandJson(BROKEN) + "}"), "apack:zap");
        action.execute(player);
        assertEquals(1, parseWarnings().size(), String.valueOf(warnings));
        assertTrue(parseWarnings().get(0).contains("apack:zap execute_command"), parseWarnings().get(0));
    }

    @Test
    void commandCondition() {
        var condition = ConditionParser.parse(json(
            "{\"type\": \"origins:command\", \"command\": " + commandJson(BROKEN) + "}"), "apack:gate");
        condition.test(player);
        assertEquals(1, parseWarnings().size(), String.valueOf(warnings));
        assertTrue(parseWarnings().get(0).contains("apack:gate command condition"), parseWarnings().get(0));
    }

    @Test
    void raycastCommandAlongRay() {
        EntityAction action = ActionParser.parse(json("{\"type\": \"origins:raycast\", \"distance\": 3,"
            + " \"block\": false, \"entity\": false, \"command_along_ray\": " + commandJson(BROKEN) + "}"), "apack:beam");
        try {
            action.execute(player);
        } catch (RuntimeException ignored) {
            // The ray walk after the along-ray commands needs a real world; the warning comes first.
        }
        assertEquals(1, parseWarnings().size(), String.valueOf(warnings));
        assertTrue(parseWarnings().get(0).contains("apack:beam command_along_ray"), parseWarnings().get(0));
    }

    @Test
    void nativeClippingRemainsOptInAndMissesUseFullRange() {
        Vec3 hit = player.getEyePosition().add(0, 0, 2.25);
        var block = new BlockHitResult(hit, Direction.NORTH, BlockPos.containing(hit), false);
        Mockito.when(player.level().clip(any())).thenReturn(block, block,
            BlockHitResult.miss(hit, Direction.NORTH, BlockPos.containing(hit)));
        JsonObject ray = json("""
            {"type":"neoorigins:raycast","distance":5,"command_step":0.5,"command_along_ray":"say trail"}
            """);
        ActionParser.parse(ray, "test:native").execute(player);
        Mockito.verify(commands, Mockito.times(10)).performPrefixedCommand(any(), eq("say trail"));
        ray.addProperty("stop_at_hit", true);
        EntityAction clipped = ActionParser.parse(ray, "test:clipped");
        clipped.execute(player);
        Mockito.verify(commands, Mockito.times(14)).performPrefixedCommand(any(), eq("say trail"));
        clipped.execute(player);
        Mockito.verify(commands, Mockito.times(24)).performPrefixedCommand(any(), eq("say trail"));
    }

    @Test
    void importedRaysUseNearestHitUnlessExplicitlyDisabled() {
        Vec3 eye = player.getEyePosition();
        Vec3 wall = eye.add(0, 0, 3.5);
        Mockito.when(player.level().clip(any())).thenReturn(
            new BlockHitResult(wall, Direction.NORTH, BlockPos.containing(wall), false));
        var target = Mockito.mock(net.minecraft.world.entity.LivingEntity.class);
        var far = new net.minecraft.world.phys.EntityHitResult(target, eye.add(0, 0, 4.5));
        var near = new net.minecraft.world.phys.EntityHitResult(target, eye.add(0, 0, 1.5));
        JsonObject ray = json("""
            {"type":"origins:raycast","entity":true,"distance":5,"command_along_ray":"say trail",
             "block_action":{"type":"origins:execute_command","command":"say block"},
             "bientity_action":{"type":"origins:execute_command","command":"say entity"}}
            """);
        try (var trace = Mockito.mockStatic(net.minecraft.world.entity.projectile.ProjectileUtil.class)) {
            trace.when(() -> net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(
                eq(player), any(), any(), any(), any(), Mockito.anyDouble())).thenReturn(far, far, near);
            ray.addProperty("stop_at_hit", false);
            ActionParser.parse(ray, "test:legacy").execute(player);
            Mockito.verify(commands).performPrefixedCommand(any(), eq("say entity"));
            Mockito.verify(player.level(), Mockito.never()).clip(any());
            ray.remove("stop_at_hit");
            EntityAction clipped = ActionParser.parse(ray, "test:clipped");
            clipped.execute(player);
            Mockito.verify(commands).performPrefixedCommand(any(), eq("say block"));
            clipped.execute(player);
            Mockito.verify(commands, Mockito.times(2)).performPrefixedCommand(any(), eq("say entity"));
            Mockito.verify(commands, Mockito.times(5 + 3 + 1)).performPrefixedCommand(any(), eq("say trail"));
        }
    }

    @Test
    void raycastDefaultsFollowTheActionIdAndMatchTheEditor() {
        var schema = com.cyberday1.neoorigins.power.schemaform.SchemaFormModel.loadFromClasspath(
            "/data/neoorigins/schema/action.schema.json");
        Vec3 hit = player.getEyePosition().add(0, 0, 2.25);
        var level = player.level();
        Mockito.when(level.clip(any())).thenReturn(
            new BlockHitResult(hit, Direction.NORTH, BlockPos.containing(hit), false));
        var imports = List.of("origins:raycast", "apoli:raycast", "apace:raycast", "apugli:raycast");
        for (String type : List.of("origins:raycast", "apoli:raycast", "apace:raycast", "apugli:raycast",
                "neoorigins:raycast", "raycast", "other_pack:raycast")) {
            boolean clipped = imports.contains(type);
            if (clipped || type.equals("neoorigins:raycast")) {
                var option = schema.formFor(type).stream()
                    .filter(f -> f.name().equals("stop_at_hit")).findFirst().orElseThrow();
                assertEquals(clipped, option.defaultValue(), type);
            }
            JsonObject ray = json("""
                {"type":"%s","distance":5,"command_along_ray":"say trail"}
                """.formatted(type));
            Mockito.clearInvocations(level, commands);
            ActionParser.parse(ray, "test:beam").execute(player);
            var order = Mockito.inOrder(level, commands);
            if (clipped) order.verify(level).clip(any());
            order.verify(commands, Mockito.times(clipped ? 2 : 5)).performPrefixedCommand(any(), eq("say trail"));
            if (!clipped) order.verify(level).clip(any());
            Mockito.verify(commands, Mockito.times(clipped ? 2 : 5)).performPrefixedCommand(any(), eq("say trail"));
        }
    }

    @Test
    void importedMissStillRunsTheWholeTrail() {
        Vec3 end = player.getEyePosition().add(0, 0, 5);
        Mockito.when(player.level().clip(any())).thenReturn(
            BlockHitResult.miss(end, Direction.NORTH, BlockPos.containing(end)));
        ActionParser.parse(json("""
            {"type":"apoli:raycast","distance":5,"command_step":0.5,"command_along_ray":"say trail",
             "miss_action":{"type":"origins:execute_command","command":"say miss"}}
            """), "test:miss").execute(player);
        Mockito.verify(commands, Mockito.times(10)).performPrefixedCommand(any(), eq("say trail"));
        Mockito.verify(commands).performPrefixedCommand(any(), eq("say miss"));
    }

    @Test
    void raycastCommandAtHit() {
        var level = player.level();
        Mockito.when(level.clip(any())).thenReturn(
            new BlockHitResult(new Vec3(0.5, 64, 2.5), Direction.UP, new BlockPos(0, 64, 2), false));
        EntityAction action = ActionParser.parse(json("{\"type\": \"origins:raycast\", \"distance\": 3,"
            + " \"block\": true, \"entity\": false, \"command_at_hit\": " + commandJson(BROKEN) + "}"), "apack:blink");
        try {
            action.execute(player);
        } catch (RuntimeException ignored) {
            // Anything past the hit command needs a real world.
        }
        assertEquals(1, parseWarnings().size(), String.valueOf(warnings));
        assertTrue(parseWarnings().get(0).contains("apack:blink command_at_hit"), parseWarnings().get(0));
    }

    @Test
    void projectileAction() {
        ServerLevel level = Mockito.mock(ServerLevel.class);
        Mockito.when(level.getServer()).thenReturn(server);
        BuiltinActions.applyProjectileAction(player, player,
            json("{\"type\": \"origins:execute_command\", \"command\": " + commandJson(BROKEN) + "}"), level);
        assertEquals(1, parseWarnings().size(), String.valueOf(warnings));
        assertTrue(parseWarnings().get(0).contains("projectile_action execute_command"), parseWarnings().get(0));
    }

    @Test
    void legacyCommandTheCommandEventRepairsIsNotReported() {
        // Fails to parse as written, parses once LegacyCommandRewriter#rewrite has run.
        String legacy = "particle minecraft:dust 1 0 0 1 ~ ~ ~ 0 0 0 0 1";
        var source = player.createCommandSourceStack().withSuppressedOutput().withPermission(LevelBasedPermissionSet.GAMEMASTER);
        assertTrue(CommandPowerGuard.checkParses(source, legacy, "apack:legacy", "command_at_hit", true));
        assertEquals(List.of(), parseWarnings());
        // The direct-dispatch condition gets no rewrite, so the same text is reported there.
        CommandPowerGuard.checkParses(source, legacy, "apack:legacy", "command condition", false);
        assertEquals(1, parseWarnings().size(), String.valueOf(warnings));
    }
}
