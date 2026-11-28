package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.rig.BlockEditLevel;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stone Wall placed cobblestone inside spawn protection and claims. A refused
 * placement must place nothing and return false, so no cooldown or cost is spent.
 */
// hub: neoorigins/block-placement-guard.md
class ActivePlaceBlockProtectionTest {

    private static final BlockPos WALL = new BlockPos(0, 64, 0);
    private static final BlockPos ABOVE = WALL.above();

    private static boolean loadedAdmin;
    private static boolean priorRespect;

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        priorRespect = AdminConfig.RESPECT_BUILD_PROTECTION.get();
        AdminConfig.RESPECT_BUILD_PROTECTION.set(true);
    }

    @AfterAll
    static void restore() {
        AdminConfig.RESPECT_BUILD_PROTECTION.set(priorRespect);
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
    }

    private static ActivePlaceBlockPower.Config stoneWall() {
        return new ActivePlaceBlockPower.Config("minecraft:cobblestone", 8.0, 100, 0, "", 0, "", "", true, false);
    }

    private static ServerPlayer lookingAtTheGround(BlockEditLevel world) {
        world.blocks.put(WALL, Blocks.STONE.defaultBlockState());
        ServerPlayer sp = world.player(true);
        Mockito.when(sp.pick(Mockito.anyDouble(), Mockito.anyFloat(), Mockito.anyBoolean()))
            .thenReturn(new BlockHitResult(Vec3.atCenterOf(ABOVE), Direction.UP, WALL, false));
        return sp;
    }

    @Test
    void insideSpawnProtectionNothingIsPlacedAndNothingIsSpent() {
        BlockEditLevel world = new BlockEditLevel();
        ServerPlayer sp = lookingAtTheGround(world);
        world.spawnProtected.add(ABOVE);

        assertFalse(new ActivePlaceBlockPower().execute(sp, stoneWall()), "a refusal must not spend the cooldown");
        assertTrue(world.at(ABOVE).isAir());
        ArgumentCaptor<Component> msg = ArgumentCaptor.forClass(Component.class);
        Mockito.verify(sp).displayClientMessage(msg.capture(), Mockito.eq(true));
        assertEquals("message.neoorigins.build_protected",
            ((TranslatableContents) msg.getValue().getContents()).getKey());
    }

    @Test
    void outsideItPlacesAsBefore() {
        BlockEditLevel world = new BlockEditLevel();
        ServerPlayer sp = lookingAtTheGround(world);
        assertTrue(new ActivePlaceBlockPower().execute(sp, stoneWall()));
        assertSame(Blocks.COBBLESTONE, world.at(ABOVE).getBlock());
        Mockito.verify(sp, Mockito.never()).displayClientMessage(Mockito.any(), Mockito.anyBoolean());
    }
}
