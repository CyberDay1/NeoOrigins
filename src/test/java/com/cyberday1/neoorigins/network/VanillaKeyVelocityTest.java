package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.compat.CompatPlayerState;
import com.cyberday1.neoorigins.compat.OriginsCompatPowerLoader;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.event.PlayerLifecycleEvents;
import com.cyberday1.neoorigins.network.payload.ActivatePowerPayload;
import com.cyberday1.neoorigins.power.keybind.PowerKeybindRegistry;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VanillaKeyVelocityTest {
    private static boolean loadedConfig;

    @BeforeAll
    static void load(@TempDir Path pack) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        loadedConfig = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
        Path powers = Files.createDirectories(pack.resolve("data/hop/origins/powers"));
        for (String key : List.of("slot", "use", "attack")) {
            Files.writeString(powers.resolve(key + ".json"), """
                {"type":"neoorigins:active_ability","name":"Skill Slot or Right-Click to Hop Back",
                 "cooldown_ticks":5,"cooldown_icon":"minecraft:iron_sword","always_show_icon":true,
                 "%s":"key.%s","entity_action":{"type":"neoorigins:add_velocity",
                 "space":"local_horizontal_normalized","set":false,"z":-1.5,"y":0.3}}
                """.formatted(key.equals("slot") ? "key_DISABLED" : "key", key));
        }
        Files.writeString(powers.resolve("held.json"), """
            {"type":"neoorigins:active_ability","cooldown_ticks":0,
             "key":{"key":"key.use","continuous":true},
             "entity_action":{"type":"origins:and","actions":[
                {"type":"origins:add_velocity","set":true,"x":1},
                {"type":"neoorigins:add_velocity","x":0.5}
             ]}}
            """);
        RealDatapack.loadWith(pack);
        var apply = OriginsCompatPowerLoader.class.getDeclaredMethod("apply", Map.class,
            net.minecraft.server.packs.resources.ResourceManager.class, net.minecraft.util.profiling.ProfilerFiller.class);
        apply.setAccessible(true);
        apply.invoke(OriginsCompatPowerLoader.INSTANCE, Map.of(), null, net.minecraft.util.profiling.InactiveProfiler.INSTANCE);
        assertTrue(PowerKeybindRegistry.hasVanillaNative());
    }

    @AfterAll
    static void restore() {
        if (loadedConfig) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
        PowerKeybindRegistry.clear();
        RealDatapack.restoreShipped();
    }

    @Test
    void useAndAttackDeliverTheSameHopAsTheSkillSlot() {
        try (var network = mockStatic(PacketDistributor.class)) {
            Vec3 slot = hop("slot");
            assertEquals(-1.5, slot.z, 1e-6);
            assertAll(() -> assertEquals(slot, hop("use")), () -> assertEquals(slot, hop("attack")));
        }
    }

    @Test
    void continuousNestedSetAndPushRunOnceInOrderEachHeldTick() {
        ServerPlayer player = player("held");
        try (var network = mockStatic(PacketDistributor.class)) {
            for (boolean held : List.of(true, true, false)) {
                CompatPlayerState.setVanillaKeyState(player, held, false);
                player.setDeltaMovement(Vec3.ZERO);
                PlayerLifecycleEvents.onPlayerTick(new PlayerTickEvent.Pre(player));
                assertEquals(Vec3.ZERO, player.getDeltaMovement());
                player.travel(Vec3.ZERO);
                PlayerLifecycleEvents.onPlayerTickPost(new PlayerTickEvent.Post(player));
                assertEquals(held ? 1.5 : 0, player.getDeltaMovement().x, 1e-6);
                player.tickCount++;
            }
        } finally {
            CompatPlayerState.setVanillaKeyState(player, false, false);
            PlayerLifecycle.logout(player);
        }
    }

    private static ServerPlayer player(String key) {
        ServerPlayer player = spy(PlayerLifecycle.realPlayerHolding("hop:" + key));
        doReturn(1).when(player).getId();
        player.setXRot(0);
        player.setYRot(0);
        player.setYHeadRot(0);
        player.setOnGround(true);
        when(player.level().getBlockState(any(BlockPos.class))).thenReturn(Blocks.STONE.defaultBlockState());
        doReturn(false).when(player).onClimbable();
        doNothing().when(player).move(any(MoverType.class), any(Vec3.class));
        return player;
    }

    private static Vec3 hop(String key) {
        ServerPlayer player = player(key);
        boolean slot = key.equals("slot");
        assertEquals(slot ? 1 : 0, ActiveOriginService.activePowers(player).size());
        CompatPlayerState.setVanillaKeyState(player, key.equals("use"), key.equals("attack"));
        try {
            PlayerLifecycleEvents.onPlayerTick(new PlayerTickEvent.Pre(player));
            if (!slot) {
                assertEquals(5, player.getData(OriginAttachments.originData()).remainingCooldown("hop:" + key, player.tickCount));
            }
            player.travel(Vec3.ZERO);
            PlayerLifecycleEvents.onPlayerTickPost(new PlayerTickEvent.Post(player));
            if (slot) {
                var ctx = mock(IPayloadContext.class);
                when(ctx.player()).thenReturn(player);
                when(ctx.enqueueWork(any(Runnable.class))).thenAnswer(call -> {
                    call.getArgument(0, Runnable.class).run();
                    return java.util.concurrent.CompletableFuture.completedFuture(null);
                });
                PowerInputHandlers.handleActivatePower(new ActivatePowerPayload(0), ctx);
            }
            assertTrue(player.syncVelocity, key);
            return player.getDeltaMovement();
        } finally {
            CompatPlayerState.setVanillaKeyState(player, false, false);
            PlayerLifecycle.logout(player);
        }
    }
}
