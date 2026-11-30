package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.rig.BlockEditLevel;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #162: set_block and block_action_at inside target_action act at a mob target's block. */
class TargetSetBlockTest {

    private static final BlockPos ACTOR_POS = new BlockPos(0, 64, 0);
    private static final BlockPos MOB_POS = new BlockPos(5, 64, 3);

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
        Mockito.when(sp.blockPosition()).thenReturn(ACTOR_POS);
        Mockito.when(sp.position()).thenReturn(Vec3.atCenterOf(ACTOR_POS));
        Mockito.when(sp.getBoundingBox()).thenReturn(new AABB(ACTOR_POS));
        Mockito.when(sp.getUUID()).thenReturn(UUID.randomUUID());
        Mockito.when(world.level.getEntitiesOfClass(Mockito.eq(LivingEntity.class), Mockito.any(AABB.class)))
            .thenReturn(List.of());
        return sp;
    }

    private Zombie mob() {
        Zombie z = Mockito.mock(Zombie.class);
        Mockito.when(z.level()).thenReturn(world.level);
        Mockito.when(z.blockPosition()).thenReturn(MOB_POS);
        return z;
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void setBlockPlacesAtTheMob() {
        TargetAction set = TargetActionParser.parse(json(
            "{\"type\":\"neoorigins:set_block\",\"block\":\"minecraft:cobweb\",\"keep\":true}"), "test");
        assertNotNull(set);
        set.execute(mob(), actor(true));
        assertSame(Blocks.COBWEB, world.at(MOB_POS).getBlock());
        assertTrue(world.at(ACTOR_POS).isAir());
    }

    @Test
    void setBlockOnAMobChecksTheActorsBuildRights() {
        TargetAction set = TargetActionParser.parse(json(
            "{\"type\":\"neoorigins:set_block\",\"block\":\"minecraft:cobweb\"}"), "test");
        set.execute(mob(), actor(false));
        assertTrue(world.at(MOB_POS).isAir());
    }

    /** The shipped classic Arachnid webbing shape. */
    @Test
    void blockActionAtRunsItsBlockActionAtTheMob() {
        TargetAction at = TargetActionParser.parse(json("""
            {"type": "neoorigins:block_action_at",
             "block_action": {"type": "neoorigins:set_block", "block": "minecraft:cobweb", "keep": true}}"""), "test");
        assertNotNull(at);
        at.execute(mob(), actor(true));
        assertSame(Blocks.COBWEB, world.at(MOB_POS).getBlock());
        assertTrue(world.at(ACTOR_POS).isAir());
    }

    @Test
    void anAndOfBlockVerbsStaysOnTheMobPath() {
        assertNotNull(TargetActionParser.parse(json("""
            {"type": "neoorigins:and", "actions": [
              {"type": "neoorigins:set_block", "block": "minecraft:cobweb"},
              {"type": "neoorigins:block_action_at", "block_action": {"type": "neoorigins:nothing"}}]}"""), "test"));
    }
}
