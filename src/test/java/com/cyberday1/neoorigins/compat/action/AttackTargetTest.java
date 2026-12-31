package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.compat.CompatTickScheduler;
import com.cyberday1.neoorigins.config.GameplayConfig;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.cyberday1.neoorigins.service.MinionTracker;
import com.cyberday1.neoorigins.service.PetFixtures;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Who swings at whom. The caster always hits the target, wherever the action is written,
 * and a struck player never swings back. Damage, cooldown and shields run on the smoke server.
 */
class AttackTargetTest {

    private static final String ATTACK = "{\"type\":\"neoorigins:attack_target\"}";

    private MockedStatic<GameplayConfig> config;
    private MockedStatic<MinionTracker> minions;
    private ServerLevel level;
    private MinecraftServer server;
    private final AtomicInteger tick = new AtomicInteger();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void rig() {
        config = Mockito.mockStatic(GameplayConfig.class);
        config.when(GameplayConfig::ffProtectOwnedPets).thenReturn(true);
        config.when(GameplayConfig::ffProtectMinions).thenReturn(true);
        config.when(GameplayConfig::ffProtectVillagers).thenReturn(true);
        config.when(GameplayConfig::ffProtectIronGolems).thenReturn(true);
        minions = Mockito.mockStatic(MinionTracker.class);
        level = mock(ServerLevel.class);
        server = mock(MinecraftServer.class);
        when(level.getServer()).thenReturn(server);
        when(server.getTickCount()).thenAnswer(inv -> tick.get());
    }

    @AfterEach
    void tearDown() {
        minions.close();
        config.close();
    }

    private ServerPlayer player() {
        ServerPlayer player = mock(ServerPlayer.class);
        when(player.isAlive()).thenReturn(true);
        when(player.level()).thenReturn(level);
        when(player.getUUID()).thenReturn(UUID.randomUUID());
        when(player.position()).thenReturn(new Vec3(2, 0, 0));
        when(player.getBoundingBox()).thenReturn(new AABB(-0.3, 0, -0.3, 0.3, 1.8, 0.3));
        return player;
    }

    private <T extends Mob> T mob(Class<T> type) {
        T mob = PetFixtures.near(type);
        when(mob.level()).thenReturn(level);
        return mob;
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static EntityAction action(String s) {
        return ActionParser.parse(json(s), "test:attack");
    }

    private static void within(Object context, Runnable body) {
        Object prev = ActionContextHolder.set(context);
        try { body.run(); } finally { ActionContextHolder.restore(prev); }
    }

    private void inRange(LivingEntity... entities) {
        when(level.getEntitiesOfClass(eq(LivingEntity.class), any(AABB.class))).thenReturn(List.of(entities));
    }

    @Test
    void aPairSlotHitsTheTarget() {
        ServerPlayer caster = player();
        Zombie zombie = mob(Zombie.class);
        ServerPlayer victim = player();
        BiEntityAction pair = BiEntityActionParser.parse(json(ATTACK), "test:attack");
        pair.execute(caster, zombie);
        pair.execute(caster, victim);
        verify(caster).attack(zombie);
        verify(caster).attack(victim);
        verify(victim, never()).attack(any());
    }

    /** target_action runs the player form on a struck player and the mob form on a mob. Both hit from the caster. */
    @Test
    void targetActionHitsMobsAndPlayersFromTheCaster() {
        for (String wrapper : new String[] {"neoorigins:target_action", "origins:target_action"}) {
            String json = "{\"type\":\"" + wrapper + "\",\"action\":" + ATTACK + "}";
            ServerPlayer caster = player();
            Zombie zombie = mob(Zombie.class);
            ServerPlayer victim = player();
            BiEntityAction pair = BiEntityActionParser.parse(json(json), "test:attack");
            pair.execute(caster, zombie);
            pair.execute(caster, victim);
            verify(caster, times(1).description(wrapper + " on a mob")).attack(zombie);
            verify(caster, times(1).description(wrapper + " on a player")).attack(victim);
            verify(victim, never().description(wrapper + ": the victim swung")).attack(any());
        }
    }

    @Test
    void anAreaHitsEveryMobAndPlayerFromTheCaster() {
        for (String field : new String[] {"entity_action", "bientity_action"}) {
            ServerPlayer caster = player();
            when(caster.position()).thenReturn(Vec3.ZERO);
            Zombie zombie = mob(Zombie.class);
            ServerPlayer victim = player();
            inRange(caster, zombie, victim);
            action("{\"type\":\"neoorigins:area_of_effect\",\"radius\":8,\"include_source\":true,\"" + field + "\":"
                + ATTACK + "}").execute(caster);
            verify(caster, times(1).description(field)).attack(zombie);
            verify(caster, times(1).description(field)).attack(victim);
            verify(caster, never()).attack(caster);
            verify(victim, never()).attack(any());
        }
    }

    @Test
    void anAreaSparesWhatTheFriendlyFireFiltersProtect() {
        ServerPlayer caster = player();
        when(caster.position()).thenReturn(Vec3.ZERO);
        var pet = PetFixtures.wolf(caster.getUUID(), true);
        when(pet.level()).thenReturn(level);
        Zombie minion = mob(Zombie.class);
        minions.when(() -> MinionTracker.isTrackedMinionOf(minion, caster.getUUID())).thenReturn(true);
        List<Mob> spared = List.of(pet, minion, mob(Villager.class), mob(IronGolem.class));
        inRange(spared.toArray(LivingEntity[]::new));
        for (String field : new String[] {"entity_action", "bientity_action"}) {
            action("{\"type\":\"neoorigins:area_of_effect\",\"radius\":8,\"" + field + "\":" + ATTACK + "}")
                .execute(caster);
        }
        for (Mob mob : spared) verify(caster, never()).attack(mob);
        action("{\"type\":\"neoorigins:area_of_effect\",\"radius\":8,\"ignore_friendly_fire\":true,"
            + "\"entity_action\":" + ATTACK + "}").execute(caster);
        for (Mob mob : spared) verify(caster).attack(mob);
    }

    @Test
    void anEntityActionHitsTheContextTarget() {
        ServerPlayer caster = player();
        Zombie hit = mob(Zombie.class);
        Zombie dealt = mob(Zombie.class);
        Zombie attacker = mob(Zombie.class);
        Zombie shot = mob(Zombie.class);
        DamageSource source = mock(DamageSource.class);
        when(source.getEntity()).thenReturn(attacker);
        EntityAction attack = action(ATTACK);
        within(new EventPowerIndex.EntityInteractContext(hit), () -> attack.execute(caster));
        within(new EventPowerIndex.HitDealtContext(4f, dealt, source), () -> attack.execute(caster));
        within(new EventPowerIndex.HitTakenContext(4f, source), () -> attack.execute(caster));
        Arrow arrow = mock(Arrow.class);
        within(new EventPowerIndex.ProjectileHitContext(arrow, new EntityHitResult(shot)), () -> attack.execute(caster));
        for (Entity target : List.of(hit, dealt, attacker, shot)) verify(caster).attack(target);
    }

    /** A projectile on_hit_action written as target_action, on a struck player. */
    @Test
    void aProjectileTargetActionOnAPlayerHitsThatPlayer() {
        ServerPlayer caster = player();
        ServerPlayer victim = player();
        Arrow arrow = mock(Arrow.class);
        when(arrow.getOwner()).thenReturn(caster);
        within(new EventPowerIndex.ProjectileHitContext(arrow, new EntityHitResult(victim)),
            () -> action("{\"type\":\"neoorigins:target_action\",\"action\":" + ATTACK + "}").execute(caster));
        verify(caster).attack(victim);
        verify(victim, never()).attack(any());
    }

    /** A player who fired the caster's projectile is not the target; what it hit is. */
    @Test
    void aDelegatedShotHitsWhatTheProjectileHit() {
        ServerPlayer caster = player();
        ServerPlayer shooter = player();
        Zombie zombie = mob(Zombie.class);
        Arrow arrow = mock(Arrow.class);
        when(arrow.getOwner()).thenReturn(shooter);
        com.cyberday1.neoorigins.service.BlockPlacementGuard.onBehalfOf(caster, () -> within(
            new EventPowerIndex.ProjectileHitContext(arrow, new EntityHitResult(zombie)),
            () -> action(ATTACK).execute(shooter)));
        verify(caster).attack(zombie);
        verify(shooter, never()).attack(any());
    }

    @Test
    void noTargetASelfTargetOrAGoneTargetDoesNothing() {
        ServerPlayer caster = player();
        EntityAction attack = action(ATTACK);
        attack.execute(caster);
        within(new EventPowerIndex.EntityInteractContext(caster), () -> attack.execute(caster));
        BiEntityActionParser.parse(json(ATTACK), "test:attack").execute(caster, caster);
        Zombie dead = mob(Zombie.class);
        when(dead.isAlive()).thenReturn(false);
        Zombie removed = mob(Zombie.class);
        when(removed.isRemoved()).thenReturn(true);
        within(new EventPowerIndex.EntityInteractContext(dead), () -> attack.execute(caster));
        within(new EventPowerIndex.EntityInteractContext(removed), () -> attack.execute(caster));
        verify(caster, never()).attack(any());
    }

    /** The hit fires the caster's on-hit powers; one that attacks again must do nothing. */
    @Test
    void aNestedAttackFromTheSameCasterDoesNothing() {
        ServerPlayer caster = player();
        ServerPlayer other = player();
        Zombie zombie = mob(Zombie.class);
        EntityAction attack = action(ATTACK);
        Runnable again = () -> within(new EventPowerIndex.EntityInteractContext(zombie), () -> attack.execute(caster));
        AtomicInteger depth = new AtomicInteger();
        Mockito.doAnswer(inv -> {
            if (depth.incrementAndGet() > 3) return null;
            again.run();
            within(new EventPowerIndex.EntityInteractContext(zombie), () -> attack.execute(other));
            return null;
        }).when(caster).attack(zombie);
        again.run();
        verify(caster, times(1)).attack(zombie);
        verify(other, times(1).description("another caster's hit is its own")).attack(zombie);
    }

    @Test
    void theGuardClearsAfterAThrow() {
        ServerPlayer caster = player();
        Zombie zombie = mob(Zombie.class);
        EntityAction attack = action(ATTACK);
        Mockito.doThrow(new IllegalStateException("boom")).doNothing().when(caster).attack(zombie);
        within(new EventPowerIndex.EntityInteractContext(zombie), () -> {
            assertThrows(IllegalStateException.class, () -> attack.execute(caster));
            attack.execute(caster);
        });
        verify(caster, times(2)).attack(zombie);
    }

    /** delay schedules outside the hit, so an on-hit delay repeats; vanilla's damage cooldown is the only brake. */
    @Test
    void aDelayedAttackIsNotHeldByTheGuard() {
        ServerPlayer caster = player();
        Zombie zombie = mob(Zombie.class);
        EntityAction onHit = action("{\"type\":\"neoorigins:delay\",\"ticks\":12,\"action\":" + ATTACK + "}");
        Runnable fire = () -> within(new EventPowerIndex.EntityInteractContext(zombie), () -> onHit.execute(caster));
        Mockito.doAnswer(inv -> { fire.run(); return null; }).when(caster).attack(zombie);
        try {
            fire.run();
            for (int hits = 1; hits <= 3; hits++) {
                tick.addAndGet(12);
                CompatTickScheduler.tick(caster);
                verify(caster, times(hits)).attack(zombie);
            }
        } finally {
            CompatTickScheduler.clearPlayer(caster.getUUID());
        }
    }
}
