package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RaycastPairActionTest {
    private static final String HIT = """
        {"type":"origins:and","actions":[
          {"type":"origins:damage","amount":0.5,"damage_type":"minecraft:player_attack"},
          {"type":"origins:target_action","action":{"type":"origins:set_on_fire","duration":60}}]}
        """;

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @SuppressWarnings("unchecked")
    private static ServerPlayer caster() {
        var actor = mock(ServerPlayer.class, RETURNS_DEEP_STUBS);
        when(actor.getEyePosition(1.0F)).thenReturn(Vec3.ZERO);
        when(actor.getViewVector(1.0F)).thenReturn(new Vec3(0, 0, 1));
        when(actor.getBoundingBox()).thenReturn(new AABB(0, 0, 0, 1, 2, 1));
        Holder.Reference<DamageType> type = mock(Holder.Reference.class);
        when(type.value()).thenReturn(mock(DamageType.class));
        when(actor.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolder(DamageTypes.PLAYER_ATTACK)).thenReturn(Optional.of(type));
        return actor;
    }

    private static void cast(ServerPlayer actor, LivingEntity target, String action) {
        var json = JsonParser.parseString("""
            {"type":"origins:raycast","entity":true,"block":false,"bientity_action":%s}
            """.formatted(action)).getAsJsonObject();
        Object previous = ActionContextHolder.get();
        try (var trace = mockStatic(ProjectileUtil.class)) {
            trace.when(() -> ProjectileUtil.getEntityHitResult(
                eq(actor), any(), any(), any(), any(), anyDouble()))
                .thenReturn(new EntityHitResult(target, new Vec3(0, 0, 2)));
            ActionParser.parse(json, "test:ray_pair").execute(actor);
        }
        assertSame(previous, ActionContextHolder.get());
    }

    private static void onlyTargetWasHurt(ServerPlayer actor, LivingEntity target) {
        verify(actor, never()).hurt(any(), anyFloat());
        var source = ArgumentCaptor.forClass(DamageSource.class);
        verify(target).hurt(source.capture(), eq(0.5F));
        assertSame(actor, source.getValue().getEntity());
        assertSame(actor, source.getValue().getDirectEntity());
        assertSame(actor.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolder(DamageTypes.PLAYER_ATTACK).orElseThrow(), source.getValue().typeHolder());
    }

    @Test
    void nestedDamageCreditsTheShooterAndIgnitesOnlyTheMob() {
        var actor = caster();
        var mob = mock(LivingEntity.class);
        cast(actor, mob, HIT);
        onlyTargetWasHurt(actor, mob);
        verify(mob).setRemainingFireTicks(60);
        verify(actor, never()).setRemainingFireTicks(anyInt());
    }

    @Test
    void arraysAndLegacyAliasesPassThePairToAPlayerTarget() {
        for (String ns : new String[]{"origins", "apoli", "apace"}) {
            var actor = caster();
            var victim = mock(ServerPlayer.class);
            cast(actor, victim, """
                [{"type":"%s:damage","amount":0.5,"damage_type":"minecraft:player_attack"},
                 {"type":"origins:actor_action","action":{"type":"origins:heal","amount":2}}]
                """.formatted(ns));
            onlyTargetWasHurt(actor, victim);
            verify(actor).heal(2.0F);
            verify(victim, never()).heal(anyFloat());
        }
    }

    @Test
    void explicitSelfDamageAndNativeEntityVerbsKeepTheirActorSubject() {
        var actor = caster();
        var mob = mock(LivingEntity.class);
        cast(actor, mob, """
            [{"type":"origins:actor_action","action":{"type":"origins:damage","amount":2}},
             {"type":"neoorigins:damage","amount":3}]
            """);
        verify(actor).hurt(any(), eq(2.0F));
        verify(actor).hurt(any(), eq(3.0F));
        verify(mob, never()).hurt(any(), anyFloat());
    }

    @Test
    void areaArrayUsesTheSamePairForDamageAndFollowup() {
        var actor = caster();
        var victim = mock(ServerPlayer.class);
        when(actor.position()).thenReturn(Vec3.ZERO);
        when(victim.position()).thenReturn(new Vec3(1, 0, 0));
        when(actor.level().getEntitiesOfClass(eq(LivingEntity.class), any(AABB.class)))
            .thenReturn(java.util.List.of(victim));
        var area = JsonParser.parseString("""
            {"type":"origins:area_of_effect","radius":3,"bientity_action":[
                {"type":"origins:damage","amount":0.5,"damage_type":"minecraft:player_attack"},
                {"type":"origins:target_action","action":{"type":"origins:heal","amount":1}}]}
            """).getAsJsonObject();
        ActionParser.parse(area, "test:pair_area").execute(actor);
        onlyTargetWasHurt(actor, victim);
        verify(victim).heal(1.0F);
    }
}
