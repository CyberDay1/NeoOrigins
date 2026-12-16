package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.compat.condition.TargetConditionParser;
import com.cyberday1.neoorigins.compat.registry.CompatRegistries;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.cyberday1.neoorigins.service.BlockPlacementGuard;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.MapCodec;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NestedVerbCompatibilityTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static JsonObject json(String body) {
        return JsonParser.parseString(body).getAsJsonObject();
    }

    @Test
    void aSingleChildIsTestedForBothTargetAndPairConditions() {
        var actor = mock(ServerPlayer.class);
        var target = mock(LivingEntity.class);
        var all = json("""
            {"type":"apoli:all_of","conditions":{"type":"origins:constant","value":false}}
            """);
        var any = json("""
            {"type":"medievalorigins:any_of","conditions":{"type":"constant","value":true}}
            """);
        assertFalse(TargetConditionParser.parse(all, "pack").test(target, actor));
        assertFalse(TargetConditionParser.parseBiEntity(all, "pack").test(actor, target));
        assertTrue(TargetConditionParser.parse(any, "pack").test(target, actor));
        assertTrue(TargetConditionParser.parseBiEntity(any, "pack").test(actor, target));
        assertTrue(TargetConditionParser.selectsOnlyActorsPets(json("""
            {"type":"and","conditions":{"type":"origins:owner"}}
            """)));
    }

    @Test
    void pairBranchesKeepActionOrderAndRestoreTheOuterContext() {
        var actor = mock(ServerPlayer.class);
        var mob = mock(LivingEntity.class);
        var action = BiEntityActionParser.parse(json("""
            {"type":"apoli:if_else",
             "condition":[{"type":"constant","value":true},{"type":"constant","value":false,"inverted":true}],
             "if_action":[
               {"type":"origins:actor_action","action":[{"type":"apugli:heal","amount":2},{"type":"heal","amount":3}]},
               {"type":"apace:target_action","action":[{"type":"origins:heal","amount":4},{"type":"heal","amount":5}]}],
             "else_action":{"type":"heal","amount":99}}
            """), "pack");
        var outer = new Object();
        var previous = ActionContextHolder.set(outer);
        try {
            action.execute(actor, mob);
            var order = inOrder(actor, mob);
            order.verify(actor).heal(2f);
            order.verify(actor).heal(3f);
            order.verify(mob).heal(4f);
            order.verify(mob).heal(5f);
            verify(actor, never()).heal(99f);
            assertSame(outer, ActionContextHolder.get());
        } finally {
            ActionContextHolder.restore(previous);
        }
    }

    @Test
    void addonNamesWinInsideBranchesAndPlayerOnlyActionsNeverPartiallyRunOnMobs() {
        var actor = mock(ServerPlayer.class);
        var target = mock(ServerPlayer.class);
        var mob = mock(LivingEntity.class);
        var actionId = ResourceLocation.parse("nestedtest:heal");
        var conditionId = ResourceLocation.parse("nestedtest:constant");
        var calls = new ArrayList<ServerPlayer>();
        CompatRegistries.registerEntityAction(actionId, MapCodec.unit(0).codec(), (p, config) -> calls.add(p));
        CompatRegistries.registerEntityCondition(conditionId, MapCodec.unit(0).codec(), (p, config) -> true);
        try {
            var action = ActionParser.parse(json("""
                {"type":"apoli:if_else_list","actions":[
                  {"condition":[{"type":"nestedtest:constant"},{"type":"constant","value":true}],
                   "action":{"type":"apugli:target_action","action":[
                     {"type":"origins:heal","amount":4},{"type":"nestedtest:heal"}]}},
                  {"condition":{"type":"constant","value":true},"action":{"type":"heal","amount":99}}]}
                """), "pack");
            var previous = ActionContextHolder.set(new EventPowerIndex.EntityInteractContext(target));
            try {
                action.execute(actor);
                assertEquals(List.of(target), calls);
                verify(target).heal(4f);
                verify(actor, never()).heal(99f);
                ActionContextHolder.set(new EventPowerIndex.EntityInteractContext(mob));
                action.execute(actor);
                verify(mob, never()).heal(anyFloat());
                assertEquals(1, calls.size());
            } finally {
                ActionContextHolder.restore(previous);
            }
        } finally {
            CompatRegistries.unregisterAddonAction(actionId);
            CompatRegistries.unregisterAddonCondition(conditionId);
        }
    }

    @Test
    void missingEmptyAndMalformedBranchConditionsStillTakeTheElsePath() {
        var actor = mock(ServerPlayer.class);
        for (String condition : List.of("null", "[]", "[false]", "[{},true]", "42")) {
            var action = ActionParser.parse(json("""
                {"type":"if_else","condition":%s,
                 "if_action":{"type":"heal","amount":99},"else_action":{"type":"heal","amount":1}}
                """.formatted(condition)), "pack");
            action.execute(actor);
        }
        verify(actor, times(5)).heal(1f);
        verify(actor, never()).heal(99f);
    }

    @Test
    void failedChanceAndInvertRunTheWholeSequenceWithSwappedPlayers() {
        var actor = mock(ServerPlayer.class);
        var target = mock(ServerPlayer.class);
        when(actor.getRandom()).thenReturn(mock(net.minecraft.util.RandomSource.class));
        BiEntityActionParser.parse(json("""
            {"type":"origins:chance","chance":0,"action":{"type":"heal","amount":99},
             "fail_action":[{"type":"heal","amount":1},
               {"type":"apoli:invert","action":[{"type":"heal","amount":2},
                 {"type":"apace:target_action","action":{"type":"heal","amount":3}}]}]}
            """), "pack").execute(actor, target);
        var order = inOrder(actor, target);
        order.verify(actor).heal(1f);
        order.verify(target).heal(2f);
        order.verify(actor).heal(3f);
        verify(actor, never()).heal(99f);
    }

    @Test
    void targetFailureRestoresTheOuterInteractionAndBuildHolder() {
        var actor = mock(ServerPlayer.class);
        var target = mock(ServerPlayer.class);
        var outer = new Object();
        var previous = ActionContextHolder.set(outer);
        try {
            doAnswer(call -> {
                assertSame(actor, ((EventPowerIndex.EntityInteractContext) ActionContextHolder.get()).target());
                assertSame(actor, BlockPlacementGuard.holderOf(target));
                throw new IllegalStateException("nested failure");
            }).when(target).heal(2f);
            var action = BiEntityActionParser.parse(json("""
                {"type":"apoli:target_action","action":[{"type":"heal","amount":2},{"type":"heal","amount":3}]}
                """), "pack");
            assertThrows(IllegalStateException.class, () -> action.execute(actor, target));
            verify(target, never()).heal(3f);
            assertSame(outer, ActionContextHolder.get());
            assertSame(target, BlockPlacementGuard.holderOf(target));
        } finally {
            ActionContextHolder.restore(previous);
        }
    }

    @Test
    void itemBranchesForwardTheHolderAndOnlyRunTheFirstMatchingEntry() {
        var actor = mock(ServerPlayer.class);
        var stack = mock(ItemStack.class);
        ItemActionParser.parse(json("""
            {"type":"origins:if_else_list","actions":[
              {"condition":[{"type":"constant","value":false}],"action":{"type":"set_count","count":99}},
              {"action":[{"type":"origins:set_count","count":2},
                         {"type":"holder_action","action":[{"type":"heal","amount":4},{"type":"heal","amount":5}]}]},
              {"action":{"type":"set_count","count":98}}]}
            """)).execute(stack, actor);
        verify(stack).setCount(2);
        verify(stack, never()).setCount(99);
        verify(stack, never()).setCount(98);
        var order = inOrder(actor);
        order.verify(actor).heal(4f);
        order.verify(actor).heal(5f);
    }
}
