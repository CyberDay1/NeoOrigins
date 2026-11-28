package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.rig.BlockEditLevel;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Powers placed and broke blocks inside spawn protection and land claims: no
 * build-rights check and no place or break event for claim mods to cancel.
 */
// hub: neoorigins/block-placement-guard.md
class BlockPlacementGuardTest {

    private static final BlockPos POS = new BlockPos(3, 64, 3);
    private static final BlockState STONE = Blocks.COBBLESTONE.defaultBlockState();

    private static boolean loadedAdmin;
    private static boolean priorRespect;

    private BlockEditLevel world;
    private ServerPlayer player;
    private final List<BlockEvent.EntityPlaceEvent> places = new ArrayList<>();
    private final List<BreakBlockEvent> breaks = new ArrayList<>();
    private final List<Boolean> probingSeen = new ArrayList<>();
    /** Positions a stand-in claim mod refuses. */
    private final Set<BlockPos> claimed = new HashSet<>();

    private final Consumer<BlockEvent.EntityPlaceEvent> placeListener = e -> {
        places.add(e);
        probingSeen.add(BlockPlacementGuard.isProbing());
        if (claimed.contains(e.getPos())) e.setCanceled(true);
    };
    private final Consumer<BreakBlockEvent> breakListener = e -> {
        breaks.add(e);
        probingSeen.add(BlockPlacementGuard.isProbing());
        if (claimed.contains(e.getPos())) e.setCanceled(true);
    };

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        priorRespect = AdminConfig.RESPECT_BUILD_PROTECTION.get();
    }

    @AfterAll
    static void restore() {
        AdminConfig.RESPECT_BUILD_PROTECTION.set(priorRespect);
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
    }

    @BeforeEach
    void hook() {
        AdminConfig.RESPECT_BUILD_PROTECTION.set(true);
        world = new BlockEditLevel();
        player = world.player(true);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, BlockEvent.EntityPlaceEvent.class, placeListener);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, BreakBlockEvent.class, breakListener);
    }

    @AfterEach
    void unhook() {
        NeoForge.EVENT_BUS.unregister(placeListener);
        NeoForge.EVENT_BUS.unregister(breakListener);
    }

    @Test
    void anOpenSpotIsPlacedAndOfferedToClaimMods() {
        assertEquals(BlockPlacementGuard.Result.CHANGED, BlockPlacementGuard.place(player, world.level, POS, STONE));
        assertSame(STONE, world.at(POS));
        assertEquals(1, places.size());
        assertSame(player, places.get(0).getEntity(), "claim mods only act on a player entity");
        assertSame(STONE, places.get(0).getPlacedBlock(), "the event fires with the new block in place");
        Mockito.verify(world.level).markAndNotifyBlock(Mockito.eq(POS), Mockito.any(), Mockito.any(), Mockito.eq(STONE),
            Mockito.anyInt(), Mockito.eq(512));
    }

    @Test
    void spawnProtectionRefusesWithoutTouchingTheWorld() {
        world.spawnProtected.add(POS);
        assertEquals(BlockPlacementGuard.Result.REFUSED, BlockPlacementGuard.place(player, world.level, POS, STONE));
        assertEquals(0, world.writes);
        assertTrue(places.isEmpty());
        assertFalse(BlockPlacementGuard.mayEdit(player, world.level, POS));
    }

    @Test
    void adventureModeRefuses() {
        ServerPlayer adventurer = world.player(false);
        assertEquals(BlockPlacementGuard.Result.REFUSED, BlockPlacementGuard.place(adventurer, world.level, POS, STONE));
        assertFalse(BlockPlacementGuard.canBreak(adventurer, world.level, POS, STONE));
        assertEquals(0, world.writes);
    }

    @Test
    void aClaimVetoRollsThePlacementBack() {
        claimed.add(POS);
        assertEquals(BlockPlacementGuard.Result.REFUSED, BlockPlacementGuard.place(player, world.level, POS, STONE));
        assertTrue(world.at(POS).isAir(), "the refused block must be rolled back");
        assertEquals(1, places.size());
        Mockito.verify(world.level, Mockito.never()).markAndNotifyBlock(Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.any(), Mockito.anyInt(), Mockito.anyInt());
    }

    @Test
    void aBlockEntityIsAskedAboutBeforeItIsReplaced() {
        // Replacing first would run the chest's onRemove (dropping its items) before a rollback restored it.
        world.blocks.put(POS, Blocks.CHEST.defaultBlockState());
        claimed.add(POS);
        assertEquals(BlockPlacementGuard.Result.REFUSED, BlockPlacementGuard.place(player, world.level, POS, STONE));
        assertEquals(0, world.writes, "a refused replacement of a block entity must never set the block");
        assertSame(Blocks.CHEST, world.at(POS).getBlock());
    }

    @Test
    void settingAirIsABreakNotAPlace() {
        world.blocks.put(POS, STONE);
        claimed.add(POS);
        BlockState air = Blocks.AIR.defaultBlockState();
        assertEquals(BlockPlacementGuard.Result.REFUSED, BlockPlacementGuard.place(player, world.level, POS, air));
        assertEquals(0, world.writes);
        assertEquals(1, breaks.size());
        assertTrue(places.isEmpty());

        claimed.clear();
        assertEquals(BlockPlacementGuard.Result.CHANGED, BlockPlacementGuard.place(player, world.level, POS, air));
        assertTrue(world.at(POS).isAir());
    }

    @Test
    void canBreakAsksBuildRightsThenTheBreakEvent() {
        assertTrue(BlockPlacementGuard.canBreak(player, world.level, POS, STONE));
        claimed.add(POS);
        assertFalse(BlockPlacementGuard.canBreak(player, world.level, POS, STONE));
        assertEquals(2, breaks.size());

        world.spawnProtected.add(POS.above());
        assertFalse(BlockPlacementGuard.canBreak(player, world.level, POS.above(), STONE));
        assertEquals(2, breaks.size(), "a vanilla refusal posts no event");
    }

    @Test
    void growthIsProbedBeforeItHappens() {
        assertTrue(BlockPlacementGuard.mayChangeUncaptured(player, world.level, POS));
        claimed.add(POS);
        assertFalse(BlockPlacementGuard.mayChangeUncaptured(player, world.level, POS));
        world.spawnProtected.add(POS.above());
        assertFalse(BlockPlacementGuard.mayChangeUncaptured(player, world.level, POS.above()));
        assertEquals(0, world.writes);
    }

    @Test
    void insideAnotherCaptureItAsksFirst() {
        world.level.captureBlockSnapshots = true;
        claimed.add(POS);
        assertEquals(BlockPlacementGuard.Result.REFUSED, BlockPlacementGuard.place(player, world.level, POS, STONE));
        assertEquals(0, world.writes);
        assertTrue(world.level.captureBlockSnapshots, "another mod's capture is left as it was");
    }

    @Test
    void ourListenersSeeTheProbeAndStandAside() {
        world.blocks.put(POS, Blocks.OAK_LOG.defaultBlockState());
        BlockPlacementGuard.canBreak(player, world.level, POS, Blocks.OAK_LOG.defaultBlockState());
        BlockPlacementGuard.place(player, world.level, POS.east(), STONE);
        assertEquals(List.of(true, true), probingSeen);
        assertFalse(BlockPlacementGuard.isProbing());
        // WorldPowerEvents' break and place handlers dispatch powers by UUID; a probe must not reach them.
        Mockito.verify(player, Mockito.never()).getUUID();
    }

    @Test
    void anExplosionKeepsWhatItsOwnerCouldNotBuildAt() {
        world.spawnProtected.add(POS);
        List<BlockPos> blast = new ArrayList<>(List.of(POS, POS.east(), POS.west()));
        BlockPlacementGuard.filterExplosion(world.level, blast);
        assertEquals(3, blast.size(), "an explosion no power set off is left alone");

        BlockPlacementGuard.explodeAs(player, () -> BlockPlacementGuard.filterExplosion(world.level, blast));
        assertEquals(List.of(POS.east(), POS.west()), blast);
    }

    @Test
    void switchedOffEverythingIsAllowedAndNothingIsAsked() {
        AdminConfig.RESPECT_BUILD_PROTECTION.set(false);
        world.spawnProtected.add(POS);
        claimed.add(POS);
        ServerPlayer adventurer = world.player(false);
        assertEquals(BlockPlacementGuard.Result.CHANGED, BlockPlacementGuard.place(adventurer, world.level, POS, STONE));
        assertTrue(BlockPlacementGuard.canBreak(adventurer, world.level, POS, STONE));
        assertTrue(BlockPlacementGuard.mayChangeUncaptured(adventurer, world.level, POS));
        List<BlockPos> blast = new ArrayList<>(List.of(POS));
        BlockPlacementGuard.explodeAs(adventurer, () -> BlockPlacementGuard.filterExplosion(world.level, blast));
        assertEquals(List.of(POS), blast);
        assertTrue(places.isEmpty() && breaks.isEmpty());
    }
}
