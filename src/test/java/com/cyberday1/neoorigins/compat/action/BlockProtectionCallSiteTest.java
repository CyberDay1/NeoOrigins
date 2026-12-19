package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.rig.BlockEditLevel;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.cyberday1.neoorigins.service.BlockPlacementGuard;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every block-changing action verb asks BlockPlacementGuard before it changes a block. */
// hub: neoorigins/block-placement-guard.md
class BlockProtectionCallSiteTest {

    private static final BlockPos POS = new BlockPos(0, 64, 0);

    private static boolean loadedAdmin;
    private static boolean priorRespect;

    private BlockEditLevel world;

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
    void freshWorld() {
        world = new BlockEditLevel();
    }

    private ServerPlayer actor(boolean mayBuild) {
        ServerPlayer sp = world.player(mayBuild);
        Mockito.when(sp.blockPosition()).thenReturn(POS);
        Mockito.when(sp.position()).thenReturn(Vec3.atCenterOf(POS));
        Mockito.when(sp.getBoundingBox()).thenReturn(new AABB(POS));
        Mockito.when(sp.getUUID()).thenReturn(UUID.randomUUID());
        Mockito.when(world.level.getEntitiesOfClass(Mockito.eq(LivingEntity.class), Mockito.any(AABB.class)))
            .thenReturn(List.of());
        return sp;
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    /** Runs an entity action with the block at {@code pos} as its target, as a projectile hit would. */
    private void onBlock(EntityAction action, ServerPlayer actor, BlockPos pos) {
        Object prev = ActionContextHolder.set(new EventPowerIndex.BlockHitContext(world.level, pos));
        try {
            action.execute(actor);
        } finally {
            ActionContextHolder.restore(prev);
        }
    }

    @Test
    void setBlockAtTheFeetIsRefusedInsideSpawnProtection() {
        EntityAction set = ActionParser.parse(json("{\"type\":\"neoorigins:set_block\",\"block\":\"minecraft:cobweb\"}"), "test");
        world.spawnProtected.add(POS);
        set.execute(actor(true));
        assertEquals(0, world.writes);

        world.spawnProtected.clear();
        set.execute(actor(true));
        assertSame(Blocks.COBWEB, world.at(POS).getBlock());
    }

    @Test
    void setBlockOnATargetedBlockIsRefusedInAdventure() {
        EntityAction set = ActionParser.parse(json("{\"type\":\"neoorigins:set_block\",\"block\":\"minecraft:air\"}"), "test");
        world.blocks.put(POS, Blocks.SCULK.defaultBlockState());
        onBlock(set, actor(false), POS);
        assertSame(Blocks.SCULK, world.at(POS).getBlock());
        onBlock(set, actor(true), POS);
        assertTrue(world.at(POS).isAir());
    }

    @Test
    void transformBlockIsRefusedInsideSpawnProtection() {
        EntityAction transform = ActionParser.parse(json(
            "{\"type\":\"neoorigins:transform_block\",\"from\":\"minecraft:stone\",\"to\":\"minecraft:gold_block\"}"), "test");
        world.blocks.put(POS, Blocks.STONE.defaultBlockState());
        world.spawnProtected.add(POS);
        onBlock(transform, actor(true), POS);
        assertSame(Blocks.STONE, world.at(POS).getBlock());
        world.spawnProtected.clear();
        onBlock(transform, actor(true), POS);
        assertSame(Blocks.GOLD_BLOCK, world.at(POS).getBlock());
    }

    @Test
    void theBlockTargetVerbsAreRefusedWithoutBuildRights() {
        ServerPlayer adventurer = actor(false);
        ServerPlayer builder = actor(true);
        String[][] cases = {
            {"strip", "minecraft:oak_log", "minecraft:stripped_oak_log"},
            {"till", "minecraft:dirt", "minecraft:farmland"},
            {"path", "minecraft:grass_block", "minecraft:dirt_path"},
            {"set_block\",\"block\":\"minecraft:glass", "minecraft:stone", "minecraft:glass"},
            {"transform_block\",\"to\":\"minecraft:glass", "minecraft:stone", "minecraft:glass"},
        };
        for (String[] c : cases) {
            BlockTargetAction verb = BlockTargetActionParser.parse(json("{\"type\":\"neoorigins:" + c[0] + "\"}"), "test");
            var from = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse(c[1]));
            var to = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse(c[2]));
            world.blocks.put(POS, from.defaultBlockState());
            verb.execute(world.level, POS, adventurer);
            assertSame(from, world.at(POS).getBlock(), c[0] + " ran without build rights");
            verb.execute(world.level, POS, builder);
            assertSame(to, world.at(POS).getBlock(), c[0] + " no longer works where building is allowed");
        }
    }

    private void seedWorldRandom() throws ReflectiveOperationException {
        Field random = Level.class.getDeclaredField("random");
        random.setAccessible(true);
        RandomSource rng = RandomSource.create(1L);
        random.set(world.level, rng);
        Mockito.when(world.level.getRandom()).thenReturn(rng);
    }

    @Test
    void growIsRefusedInsideSpawnProtection() throws ReflectiveOperationException {
        seedWorldRandom();
        BlockTargetAction grow = BlockTargetActionParser.parse(json("{\"type\":\"neoorigins:grow\"}"), "test");
        world.blocks.put(POS, Blocks.WHEAT.defaultBlockState());
        world.spawnProtected.add(POS);
        grow.execute(world.level, POS, actor(true));
        assertEquals(0, world.at(POS).getValue(CropBlock.AGE));
        world.spawnProtected.clear();
        grow.execute(world.level, POS, actor(true));
        assertTrue(world.at(POS).getValue(CropBlock.AGE) > 0);
    }

    @Test
    void raycastPlacesAgainstTheHitFaceAndChecksTheDestination() {
        ServerPlayer caster = actor(true);
        Vec3 hit = Vec3.atCenterOf(POS);
        Mockito.when(caster.getEyePosition(1.0F)).thenReturn(hit.add(3, 0, 0));
        Mockito.when(caster.getViewVector(1.0F)).thenReturn(new Vec3(-1, 0, 0));
        Mockito.when(world.level.clip(Mockito.any())).thenReturn(
            new net.minecraft.world.phys.BlockHitResult(hit, net.minecraft.core.Direction.EAST, POS, false));
        world.blocks.put(POS, Blocks.STONE.defaultBlockState());
        EntityAction ray = ActionParser.parse(json("""
            {"type":"origins:raycast","stop_at_hit":true,
             "block_action":{"type":"origins:add_block","block":"minecraft:glass"}}
            """), "test");
        Object previous = ActionContextHolder.get();
        world.spawnProtected.add(POS.east());
        ray.execute(caster);
        assertEquals(0, world.writes);
        world.spawnProtected.clear();
        world.blocks.put(POS.east(), Blocks.STONE.defaultBlockState());
        ray.execute(caster);
        assertEquals(0, world.writes);
        world.blocks.remove(POS.east());
        ray.execute(caster);
        assertSame(previous, ActionContextHolder.get());
        assertSame(Blocks.STONE, world.at(POS).getBlock());
        assertSame(Blocks.GLASS, world.at(POS.east()).getBlock());
        assertEquals(1, world.writes);
    }

    @Test
    void offsetPreservesTheFaceButPositionOnlyContextsDoNotInventOne() {
        EntityAction offset = ActionParser.parse(json("""
            {"type":"apoli:offset","y":1,"action":{"type":"neoorigins:block_target_action",
             "action":{"type":"apoli:add_block","block":"minecraft:glass"}}}
            """), "test");
        ServerPlayer caster = actor(true);
        onBlock(offset, caster, POS);
        assertEquals(0, world.writes);
        Object prev = ActionContextHolder.set(new ActionParser.RaycastBlockContext(POS, net.minecraft.core.Direction.NORTH));
        try {
            offset.execute(caster);
            assertSame(Blocks.GLASS, world.at(POS.above().north()).getBlock());
        } finally {
            ActionContextHolder.restore(prev);
        }
    }

    @Test
    void legacyAreaFiltersEachPositionForReplaceabilityAndFluid() throws ReflectiveOperationException {
        seedWorldRandom();
        Mockito.when(world.level.getFluidState(Mockito.any(BlockPos.class)))
            .thenAnswer(call -> world.at(call.getArgument(0)).getFluidState());
        world.blocks.put(POS, Blocks.STONE.defaultBlockState());
        world.blocks.put(POS.east(), Blocks.WATER.defaultBlockState());
        EntityAction area = ActionParser.parse(json("""
            {"type":"origins:area_of_effect","radius":2,"shape":"cube",
             "block_condition":{"type":"origins:and","conditions":[
                {"type":"origins:replaceable"},{"inverted":true,"type":"origins:fluid"}]},
             "block_action":{"type":"origins:set_block","block":"minecraft:fire"}}
            """), "test");
        ServerPlayer caster = actor(true);
        var alias = com.cyberday1.neoorigins.compat.OriginsCompatPowerLoader.compileBlockPredicate(
            json("""
                {"type":"apoli:replacable","inverted":true}
                """), "test");
        assertTrue(alias.test(caster, POS));
        assertFalse(alias.test(caster, POS.above()));
        onBlock(area, caster, POS);
        assertSame(Blocks.STONE, world.at(POS).getBlock());
        assertSame(Blocks.WATER, world.at(POS.east()).getBlock());
        assertSame(Blocks.FIRE, world.at(POS.above()).getBlock());
        assertEquals(123, world.writes);
    }

    @Test
    void anAreaOfEffectChecksEachPosition() {
        EntityAction aoe = ActionParser.parse(json("{\"type\":\"neoorigins:area_of_effect\",\"radius\":1,"
            + "\"block_action\":{\"type\":\"neoorigins:set_block\",\"block\":\"minecraft:glass\"}}"), "test");
        ServerPlayer caster = actor(true);
        world.spawnProtected.add(POS);
        aoe.execute(caster);
        assertTrue(world.at(POS).isAir(), "the protected centre was set");
        assertTrue(world.writes > 0, "the open positions around it should still be set");
    }

    @Test
    void flameBreathFireIsRoutedThroughTheGuard() {
        // The harness applies our mixins; a missing or mistargeted one leaves no merged handler.
        assertTrue(java.util.Arrays.stream(SmallFireball.class.getDeclaredMethods())
            .anyMatch(m -> m.getName().contains("guardPlayerFire")), "SmallFireballPowerFireMixin did not apply");
    }

    @Test
    void aDestructiveExplodeRunsWithItsOwnerRecorded() {
        ServerPlayer caster = actor(true);
        world.spawnProtected.add(POS);
        List<BlockPos> blast = new ArrayList<>(List.of(POS, POS.east()));
        Mockito.doAnswer(inv -> {
            BlockPlacementGuard.filterExplosion(world.level, blast);
            return null;
        }).when(world.level).explode(Mockito.any(), Mockito.anyDouble(), Mockito.anyDouble(), Mockito.anyDouble(),
            Mockito.anyFloat(), Mockito.anyBoolean(), Mockito.any(Level.ExplosionInteraction.class));
        ActionParser.parse(json("{\"type\":\"neoorigins:explode\",\"destruction_type\":\"break\"}"), "test").execute(caster);
        assertEquals(List.of(POS.east()), blast);
    }

    @Test
    void firePlacedByRaycastKnowsTheFlammableFaceOnItsFirstWrite() throws ReflectiveOperationException {
        seedWorldRandom();
        var hit = Vec3.atCenterOf(POS);
        ServerPlayer caster = actor(true);
        Mockito.when(caster.getEyePosition(1.0F)).thenReturn(hit.add(3, 0, 0));
        Mockito.when(caster.getViewVector(1.0F)).thenReturn(new Vec3(-1, 0, 0));
        Mockito.when(world.level.clip(Mockito.any())).thenReturn(
            new net.minecraft.world.phys.BlockHitResult(hit, net.minecraft.core.Direction.EAST, POS, false));
        world.blocks.put(POS, Blocks.OAK_PLANKS.defaultBlockState());
        var ray = ActionParser.parse(json("""
            {"type":"origins:raycast","stop_at_hit":true,
             "block_action":{"type":"origins:add_block","block":"minecraft:fire"}}
            """), "test:fire");
        world.spawnProtected.add(POS.east());
        ray.execute(caster);
        assertEquals(0, world.writes);
        world.spawnProtected.clear();
        ray.execute(caster);
        var fire = world.at(POS.east());
        assertSame(Blocks.FIRE, fire.getBlock());
        assertTrue(fire.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST));
        assertFalse(fire.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST));
        assertEquals(1, world.writes);
    }

    @Test
    void setBlockFireUsesAllAdjacentBurnableFacesAndLeavesFloorFireFlat() throws ReflectiveOperationException {
        seedWorldRandom();
        var set = BlockTargetActionParser.parse(json("""
            {"type":"apoli:set_block","block":"minecraft:fire"}
            """), "test:fire");
        world.blocks.put(POS.north(), Blocks.OAK_PLANKS.defaultBlockState());
        world.blocks.put(POS.above(), Blocks.OAK_PLANKS.defaultBlockState());
        world.blocks.put(POS.south(), Blocks.DIRT.defaultBlockState());
        set.execute(world.level, POS, actor(true));
        var fire = world.at(POS);
        assertTrue(fire.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.NORTH));
        assertTrue(fire.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.UP));
        assertFalse(fire.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SOUTH));
        world.blocks.put(POS.below(), Blocks.STONE.defaultBlockState());
        set.execute(world.level, POS, actor(true));
        assertSame(Blocks.FIRE.defaultBlockState(), world.at(POS));
    }
}
