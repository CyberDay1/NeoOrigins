package com.cyberday1.neoorigins.power.builtin;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PackTargetingTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void picksNearestLiveHitEvenWhenListedLast() {
        LivingEntity nearest = target(3, true);
        ServerPlayer player = aimingAt(target(1, false), target(6, true), nearest);
        assertSame(nearest, PackTargeting.find(player, 8));
        assertNull(PackTargeting.find(player, 2));
    }

    @Test
    void pickRadiusExtendsTheHitBox() {
        LivingEntity target = target(4, true);
        when(target.getPickRadius()).thenReturn(0.5f);
        assertSame(target, PackTargeting.find(aimingAt(target), 3.75));
    }

    private static LivingEntity target(double x, boolean alive) {
        LivingEntity target = mock(LivingEntity.class);
        when(target.isAlive()).thenReturn(alive);
        when(target.getBoundingBox()).thenReturn(new AABB(x, -1, -1, x + 1, 1, 1));
        return target;
    }

    private static ServerPlayer aimingAt(Entity... entities) {
        ServerPlayer player = mock(ServerPlayer.class);
        ServerLevel level = mock(ServerLevel.class);
        when(player.level()).thenReturn(level);
        when(player.getBoundingBox()).thenReturn(new AABB(-1, -1, -1, 1, 1, 1));
        when(player.getEyePosition()).thenReturn(Vec3.ZERO);
        when(player.getLookAngle()).thenReturn(new Vec3(1, 0, 0));
        when(level.getEntities(same(player), any(AABB.class), any())).thenAnswer(call -> {
            Predicate<Entity> filter = call.getArgument(2);
            return List.of(entities).stream().filter(filter).toList();
        });
        return player;
    }
}
