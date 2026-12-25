package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.power.builtin.TameMobPower.FollowOwnerGoal;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.LookControl;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Skeleton;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Summoned minions follow the summoner between fights (#188). */
class SummonedMinionFollowTest {

    private final UUID ownerId = UUID.randomUUID();
    private final ServerLevel level = mock(ServerLevel.class, Mockito.RETURNS_DEEP_STUBS);
    private final ServerPlayer owner = mock(ServerPlayer.class);
    private final Mob minion = mock(Mob.class);
    private final PathNavigation navigation = mock(PathNavigation.class);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void rig() {
        when(level.getServer().getPlayerList().getPlayer(ownerId)).thenReturn(owner);
        when(owner.getUUID()).thenReturn(ownerId);
        when(owner.isAlive()).thenReturn(true);
        when(owner.level()).thenReturn(level);
        when(minion.level()).thenReturn(level);
        when(minion.getNavigation()).thenReturn(navigation);
        when(minion.getLookControl()).thenReturn(mock(LookControl.class));
        when(minion.getRandom()).thenReturn(RandomSource.create(0));
    }

    private void distance(double blocks) {
        when(minion.distanceToSqr(owner)).thenReturn(blocks * blocks);
    }

    private FollowOwnerGoal goal(boolean yieldsToCombat) {
        return new FollowOwnerGoal(minion, ownerId, 24.0, 8.0, 1.0, yieldsToCombat);
    }

    @Test
    void summoningInstallsExactlyOneFollowGoal() {
        Skeleton skeleton = new Skeleton(EntityType.SKELETON, level);
        SummonMinionPower.rewriteAiForSummoner(skeleton, owner);
        assertEquals(1, skeleton.goalSelector.getAvailableGoals().stream()
            .filter(g -> g.getGoal() instanceof FollowOwnerGoal).count());
    }

    @Test
    void walksWhenOutOfReachAndTeleportsWhenLeftBehind() {
        FollowOwnerGoal goal = goal(true);
        distance(5);
        assertFalse(goal.canUse());

        distance(12);
        assertTrue(goal.canUse());
        goal.tick();
        verify(navigation).moveTo(owner, 1.0);
        verify(minion, never()).moveTo(anyDouble(), anyDouble(), anyDouble(), anyFloat(), anyFloat());

        distance(30);
        assertTrue(goal.canContinueToUse());
        goal.tick();
        verify(minion).moveTo(anyDouble(), eq(0.0), anyDouble(), anyFloat(), anyFloat());
    }

    @Test
    void aSummonFinishesItsFightFirstButATamedMobKeepsItsLeash() {
        LivingEntity target = mock(LivingEntity.class);
        when(target.isAlive()).thenReturn(true);
        when(minion.getTarget()).thenReturn(target);
        distance(30);
        assertFalse(goal(true).canUse());
        assertFalse(goal(true).canContinueToUse());
        assertTrue(goal(false).canUse());

        when(target.isAlive()).thenReturn(false);
        assertTrue(goal(true).canUse());
    }
}
