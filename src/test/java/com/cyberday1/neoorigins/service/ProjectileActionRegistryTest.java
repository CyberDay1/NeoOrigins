package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.compat.action.EntityAction;
import com.cyberday1.neoorigins.event.CombatPowerEvents;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProjectileActionRegistryTest {
    private ServerPlayer owner;
    private ServerLevel level;
    private Projectile shot;
    private EntityAction action;

    @BeforeAll static void load() { RealDatapack.load(); }

    @BeforeEach
    void prepare() {
        owner = PlayerLifecycle.realPlayer();
        level = (ServerLevel) owner.level();
        shot = mock(Projectile.class);
        action = mock(EntityAction.class);
        when(shot.getUUID()).thenReturn(UUID.randomUUID());
        when(shot.getOwner()).thenReturn(owner);
        when(shot.level()).thenReturn(level);
        when(level.getServer().getTickCount()).thenReturn(9003);
        when(level.addFreshEntity(shot)).thenReturn(true);
    }

    @AfterEach void cleanup() { ProjectileActionRegistry.clear(); }

    @Test
    void onlySuccessfulSpawnsRegisterAndAnImpactDrainsExactlyOnce() {
        when(level.addFreshEntity(shot)).thenReturn(false, true);
        assertFalse(ProjectileActionRegistry.spawn(level, shot, owner, action));
        assertEquals(0, ProjectileActionRegistry.size());
        assertTrue(ProjectileActionRegistry.spawn(level, shot, owner, action));
        assertEquals(1, ProjectileActionRegistry.size());
        var impact = mock(ProjectileImpactEvent.class);
        when(impact.getProjectile()).thenReturn(shot);
        CombatPowerEvents.onProjectileImpact(impact);
        CombatPowerEvents.onProjectileImpact(impact);
        verify(action, times(1)).execute(owner);
        assertEquals(0, ProjectileActionRegistry.size());
    }

    @Test
    void serverClockDrivesExpiryEvenForANewPlayerAndAcrossRollover() {
        owner.tickCount = 1;
        ProjectileActionRegistry.spawn(level, shot, owner, action);
        ProjectileActionRegistry.tick(10200);
        assertEquals(1, ProjectileActionRegistry.size());
        ProjectileActionRegistry.tick(10220);
        assertEquals(0, ProjectileActionRegistry.size());
        int start = Integer.MAX_VALUE - 100;
        ProjectileActionRegistry.register(shot.getUUID(), action, start);
        ProjectileActionRegistry.sweep(start + 1199);
        assertEquals(1, ProjectileActionRegistry.size());
        ProjectileActionRegistry.sweep(start + 1200);
        assertEquals(0, ProjectileActionRegistry.size());
        verifyNoInteractions(action);
    }

    @Test
    void despawnLogoutAndShutdownReleaseUnspentCallbacks() {
        ProjectileActionRegistry.spawn(level, shot, owner, action);
        var leave = mock(EntityLeaveLevelEvent.class);
        when(leave.getLevel()).thenReturn(level);
        when(leave.getEntity()).thenReturn(shot);
        CombatPowerEvents.onProjectileLeave(leave);
        assertEquals(0, ProjectileActionRegistry.size());
        ProjectileActionRegistry.spawn(level, shot, owner, action);
        ProjectileActionRegistry.playerLeft(UUID.randomUUID());
        assertEquals(1, ProjectileActionRegistry.size());
        ProjectileActionRegistry.playerLeft(owner.getUUID());
        assertEquals(0, ProjectileActionRegistry.size());
        var holder = PlayerLifecycle.realPlayer();
        BlockPlacementGuard.onBehalfOf(holder, () -> ProjectileActionRegistry.spawn(level, shot, owner, action));
        ProjectileActionRegistry.playerLeft(holder.getUUID());
        assertEquals(0, ProjectileActionRegistry.size());
        ProjectileActionRegistry.spawn(level, shot, owner, action);
        ProjectileActionRegistry.clear();
        assertEquals(0, ProjectileActionRegistry.size());
        verifyNoInteractions(action);
    }
}
