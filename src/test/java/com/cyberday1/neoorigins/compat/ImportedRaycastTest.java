package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealCommands;
import com.google.gson.JsonParser;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ImportedRaycastTest {
    // Light Warrior's full active_self action, including its two sibling resource writes.
    private static final String POWER = """
        {
          "type": "origins:active_self",
          "entity_action": {
            "type": "origins:raycast",
            "distance": 20,
            "block": true,
            "entity": true,
            "shape_type": "collider",
            "fluid_handling": "any",
            "bientity_action": {
              "type": "origins:and",
              "actions": [
                {
                  "type": "origins:damage",
                  "amount": 0.5,
                  "damage_type": "minecraft:player_attack"
                },
                {
                  "type": "origins:target_action",
                  "action": {
                    "type": "origins:set_on_fire",
                    "duration": 60
                  }
                }
              ]
            },
            "block_action": {
              "type": "origins:chance",
              "chance": 0.05,
              "action": {
                "type": "origins:add_block",
                "block": "minecraft:fire"
              }
            },
            "before_action": {
              "type": "origins:and",
              "actions": [
                {
                  "type": "origins:change_resource",
                  "resource": "deanos_origins:origins/light_warrior/brilliance_main",
                  "change": -1,
                  "operation": "add"
                },
                {
                  "type": "origins:set_resource",
                  "resource": "deanos_origins:origins/light_warrior/brilliance_cooldown",
                  "value": 50
                }
              ]
            },
            "command_along_ray": "/particle dust{color:[1.0,0.75,0.2],scale:1.5} ~ ~-0.5 ~ 0 0 0 0 0 force @a",
            "command_step": 0.05
          }
        }
        """;

    @Test
    void unchangedLightWarriorPowerUsesTheImportedDefault() {
        checkTrail(null, 400);
    }

    @Test
    void lightWarriorTrailStopsAtWallAndChargesOnce() {
        checkTrail(true, 80);
    }

    @Test
    void explicitFullRangeKeepsAllFourHundredSteps() {
        checkTrail(false, 400);
    }

    private static void checkTrail(Boolean stopAtHit, int steps) {
        boolean admin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        boolean toggles = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
        try (var packets = mockStatic(PacketDistributor.class);
             var trace = mockStatic(ProjectileUtil.class)) {
            var commands = spy(RealCommands.commands());
            doNothing().when(commands).performPrefixedCommand(any(), any());
            var player = PlayerLifecycle.realPlayer(RealCommands.server(commands));
            // The rig spawns players with a random yaw. Face the test wall along +Z.
            player.setYRot(0);
            player.setYHeadRot(0); // 1.21.1 getViewVector reads head yaw.
            player.setXRot(0);
            Vec3 eye = player.getEyePosition(1.0F);
            Vec3 wall = eye.add(0, 0, 4);
            when(player.level().clip(any())).thenReturn(
                new BlockHitResult(wall, Direction.NORTH, BlockPos.containing(wall), false));

            var power = JsonParser.parseString(POWER).getAsJsonObject();
            var ray = power.getAsJsonObject("entity_action");
            if (stopAtHit != null) ray.addProperty("stop_at_hit", stopAtHit);
            String command = ray.get("command_along_ray").getAsString();
            String prefix = "deanos_origins:origins/light_warrior/brilliance_";
            var state = player.getData(CompatAttachments.resourceState());
            state.set(prefix + "main", 10);
            var cfg = CompatCooldownBarTest.compile("testpack:light_warrior", power.toString());
            cfg.onActivated().accept(player);
            assertEquals(9, state.get(prefix + "main", -1));
            assertEquals(50, state.get(prefix + "cooldown", -1));
            var sources = ArgumentCaptor.forClass(CommandSourceStack.class);
            verify(commands, times(steps)).performPrefixedCommand(sources.capture(), eq(command));
            int step = 0;
            for (var source : sources.getAllValues()) {
                assertEquals(++step * 0.05, eye.distanceTo(source.getPosition()), 0.00001);
            }
        } finally {
            if (toggles) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
            if (admin) InMemoryConfig.unload(AdminConfig.SPEC);
        }
    }
}
