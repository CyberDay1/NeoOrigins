package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.compat.condition.TargetConditionParser;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacyAreaConditionTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static JsonObject json(String body) {
        return JsonParser.parseString(body).getAsJsonObject();
    }

    @Test
    @SuppressWarnings("unchecked")
    void areaBranchesDamageTheMovingTargetAndExcludePassengers() {
        var actor = mock(ServerPlayer.class, RETURNS_DEEP_STUBS);
        var target = mock(LivingEntity.class);
        when(actor.position()).thenReturn(Vec3.ZERO);
        when(actor.getBoundingBox()).thenReturn(new AABB(0, 0, 0, 1, 2, 1));
        when(actor.getVehicle()).thenReturn(null);
        when(actor.level().getEntitiesOfClass(eq(LivingEntity.class), any(AABB.class))).thenReturn(List.of(target));
        Holder.Reference<DamageType> type = mock(Holder.Reference.class);
        when(type.value()).thenReturn(mock(DamageType.class));
        when(actor.level().registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).get(DamageTypes.CACTUS))
            .thenReturn(Optional.of(type));
        when(target.position()).thenReturn(Vec3.ZERO);
        when(target.getDeltaMovement()).thenReturn(new Vec3(0.1, 0, 0));
        when(target.isSprinting()).thenReturn(true, false);
        var action = ActionParser.parse(json("""
            {"type":"origins:area_of_effect","radius":0.8,"ignore_friendly_fire":true,
             "bientity_condition":{"type":"origins:and","conditions":[
               {"type":"origins:riding","inverted":true},
               {"type":"origins:invert","condition":{"type":"origins:riding","inverted":true}}]},
             "bientity_action":{"type":"origins:if_else_list","actions":[
               {"condition":{"type":"origins:target_condition","condition":{"type":"origins:sprinting"}},
                "action":{"type":"origins:damage","amount":2,"damage_type":"minecraft:cactus"}},
               {"condition":{"type":"origins:target_condition","condition":{"type":"origins:moving"}},
                "action":{"type":"origins:chance","chance":1,
                  "success_action":{"type":"origins:damage","amount":1,"damage_type":"minecraft:cactus"}}}]}}
            """), "test:spines");
        action.execute(actor);
        action.execute(actor);
        when(target.getVehicle()).thenReturn(actor);
        action.execute(actor);
        verify(target).hurt(any(), eq(2f));
        verify(target).hurt(any(), eq(1f));
        verify(actor, never()).hurt(any(), anyFloat());
    }

    @Test
    void recursiveRidingChecksBothDirectionsAndReadsTheVehicleTag() throws Exception {
        var filter = TargetConditionParser.parseBiEntity(json("""
            {"type":"origins:and","conditions":[
              {"type":"origins:riding_recursive","inverted":true},
              {"type":"origins:invert","condition":{"type":"origins:riding_recursive","inverted":true}},
              {"type":"origins:target_condition","condition":{"type":"origins:riding",
                "bientity_condition":{"type":"origins:target_condition",
                  "condition":{"type":"origins:nbt","nbt":"{Tags:['sleepin']}"}}}}]}
            """), "test:fur");
        assertNotNull(filter);
        var actor = mock(ServerPlayer.class);
        var target = mock(LivingEntity.class);
        var mount = mock(Entity.class);
        when(target.getVehicle()).thenReturn(mount);
        var level = mock(ServerLevel.class);
        when(level.registryAccess()).thenReturn(net.minecraft.core.RegistryAccess.EMPTY);
        when(mount.level()).thenReturn(level);
        doNothing().doAnswer(call -> {
            call.<net.minecraft.world.level.storage.ValueOutput>getArgument(0)
                .store("Tags", com.mojang.serialization.Codec.STRING.listOf(), List.of("sleepin"));
            return null;
        }).when(mount).saveWithoutId(any());
        assertFalse(filter.test(actor, target));
        assertTrue(filter.test(actor, target));
        when(mount.getVehicle()).thenReturn(actor);
        assertFalse(filter.test(actor, target));
        when(mount.getVehicle()).thenReturn(null);
        when(actor.getVehicle()).thenReturn(target);
        assertFalse(filter.test(actor, target));
    }

    @Test
    void offsetBranchChecksAboveTheRaycastHitAndRestoresItsPosition() {
        var actor = mock(ServerPlayer.class);
        var level = mock(ServerLevel.class);
        when(actor.level()).thenReturn(level);
        var hit = new BlockPos(10, 42, -4);
        when(level.getBlockState(hit.above())).thenReturn(Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState());
        var branch = ActionParser.parse(json("""
            {"type":"origins:if_else",
             "condition":{"type":"origins:offset","y":1,"condition":{"type":"origins:block","block":"air"}},
             "if_action":{"type":"origins:offset","y":1,"action":{"type":"origins:heal","amount":2}}}
            """), "test:laser");
        doAnswer(call -> {
            assertEquals(hit.above(), ActionParser.extractCommandBlockPos(ActionContextHolder.get()));
            return null;
        }).when(actor).heal(2f);
        var context = new ActionParser.RaycastBlockContext(hit);
        var previous = ActionContextHolder.set(context);
        try {
            branch.execute(actor);
            verify(actor, never()).heal(2f);
            branch.execute(actor);
            verify(actor).heal(2f);
            assertSame(context, ActionContextHolder.get());
            // Without a targeted block both halves start from the player's own.
            ActionContextHolder.set(null);
            when(actor.blockPosition()).thenReturn(hit.north());
            when(level.getBlockState(hit.north().above())).thenReturn(Blocks.STONE.defaultBlockState());
            branch.execute(actor);
            verify(actor).heal(2f);
        } finally {
            ActionContextHolder.restore(previous);
        }
    }
}
