package com.cyberday1.neoorigins.event;

import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.rig.BlockEditLevel;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tree felling broke every log of a tree that reached into a claim or spawn protection. */
// hub: neoorigins/block-placement-guard.md
class TreeFellingProtectionTest {

    private static final BlockPos STUMP = new BlockPos(0, 64, 0);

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

    @BeforeEach
    void bindLogs() {
        applyTags(Map.of(BlockTags.LOGS, List.of(Blocks.OAK_LOG.builtInRegistryHolder())));
    }

    @AfterEach
    void unbindLogs() {
        applyTags(Map.of());
    }

    private static void applyTags(Map<TagKey<Block>, List<Holder<Block>>> tags) {
        BuiltInRegistries.BLOCK.prepareTagReload(new TagLoader.LoadResult<>(Registries.BLOCK, tags)).apply();
    }

    private static BlockEditLevel trunk() {
        BlockEditLevel world = new BlockEditLevel();
        for (int y = 1; y <= 5; y++) world.blocks.put(STUMP.above(y), Blocks.OAK_LOG.defaultBlockState());
        return world;
    }

    @Test
    void aClaimedLogStaysAndSoDoesEverythingAboveIt() {
        BlockEditLevel world = trunk();
        ServerPlayer sp = world.player(true);
        Consumer<BreakBlockEvent> claim = e -> {
            if (e.getPos().equals(STUMP.above(3))) e.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, BreakBlockEvent.class, claim);
        try {
            WorldPowerEvents.fellTree(world.level, sp, STUMP, 64);
        } finally {
            NeoForge.EVENT_BUS.unregister(claim);
        }
        assertTrue(world.at(STUMP.above(1)).isAir());
        assertTrue(world.at(STUMP.above(2)).isAir());
        for (int y = 3; y <= 5; y++) assertSame(Blocks.OAK_LOG, world.at(STUMP.above(y)).getBlock(), "log at +" + y);
    }

    @Test
    void spawnProtectionStopsTheFellingToo() {
        BlockEditLevel world = trunk();
        world.spawnProtected.add(STUMP.above(2));
        WorldPowerEvents.fellTree(world.level, world.player(true), STUMP, 64);
        assertTrue(world.at(STUMP.above(1)).isAir());
        for (int y = 2; y <= 5; y++) assertSame(Blocks.OAK_LOG, world.at(STUMP.above(y)).getBlock(), "log at +" + y);
    }
}
