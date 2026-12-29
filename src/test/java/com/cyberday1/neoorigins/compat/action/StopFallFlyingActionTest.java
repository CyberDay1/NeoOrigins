package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.event.CombatPowerEvents;
import com.cyberday1.neoorigins.power.builtin.ActionOnEventPower;
import com.cyberday1.neoorigins.power.util.PowerFlight;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StopFallFlyingActionTest {

    private static EntityAction stopGliding() {
        return ActionParser.parse(JsonParser.parseString("""
            {"type": "neoorigins:stop_fall_flying"}
            """).getAsJsonObject(), "test:swoop");
    }

    @Test
    void stoppingAnEquippedGlidePreservesMotionAndAllowsRelaunch() {
        var player = PlayerLifecycle.realPlayer();
        // In the headless harness the equipment components have not been loaded from data.
        var holder = Items.ELYTRA.builtInRegistryHolder();
        if (!holder.areComponentsBound()) holder.bindComponents(net.minecraft.core.component.DataComponentMap.EMPTY);
        var wings = new ItemStack(Items.ELYTRA);
        wings.set(net.minecraft.core.component.DataComponents.GLIDER, net.minecraft.util.Unit.INSTANCE);
        wings.set(net.minecraft.core.component.DataComponents.EQUIPPABLE,
            net.minecraft.world.item.equipment.Equippable.builder(EquipmentSlot.CHEST).build());
        // Equipment attribute updates normally happen in the server tick.
        player.getAttribute(net.neoforged.neoforge.common.NeoForgeMod.GLIDING_FLIGHT).setBaseValue(1);
        player.setItemSlot(EquipmentSlot.CHEST, wings);
        assertTrue(player.tryToStartFallFlying());
        player.setDeltaMovement(0.7, -0.2, 0.3);
        var velocity = player.getDeltaMovement();
        player.fallDistance = 6;

        stopGliding().execute(player);

        assertFalse(player.isFallFlying());
        assertSame(wings, player.getItemBySlot(EquipmentSlot.CHEST));
        assertEquals(velocity, player.getDeltaMovement());
        assertEquals(6, player.fallDistance);
        assertTrue(player.tryToStartFallFlying());
    }

    @Test
    void outsideAGlideLeavesCreativeFlightAndSyncedFlagsAlone() {
        var player = PlayerLifecycle.realPlayer();
        PowerFlight.grant(player, null);
        player.getAbilities().flying = true;
        player.getEntityData().packDirty();

        stopGliding().execute(player);

        assertTrue(player.mayFly());
        assertTrue(player.getAbilities().flying);
        assertFalse(player.getEntityData().isDirty(), "an idle stop must not pulse the fall-flying flag");
    }

    @Test
    void explicitTargetActionStopsTheOtherPlayer() {
        var actor = PlayerLifecycle.realPlayer();
        var target = PlayerLifecycle.realPlayer();
        actor.startFallFlying();
        target.startFallFlying();

        BiEntityActionParser.parse(JsonParser.parseString("""
            {"type": "apoli:target_action", "action": {"type": "neoorigins:stop_fall_flying"}}
            """).getAsJsonObject(), "test:intercept").execute(actor, target);

        assertTrue(actor.isFallFlying());
        assertFalse(target.isFallFlying());
    }

    @Test
    void swoopStopsOnlyTheAttackerBeforeTheNextAction() {
        RealDatapack.load();
        var attacker = PlayerLifecycle.realPlayerHolding("neoorigins:elytrian_flight");
        var target = PlayerLifecycle.realPlayer();
        assertTrue(attacker.tryToStartFallFlying());
        target.startFallFlying();
        attacker.fallDistance = 6;
        var power = new ActionOnEventPower();
        var config = power.codec().parse(JsonOps.INSTANCE, JsonParser.parseString("""
            {
              "type": "neoorigins:action_on_event", "event": "attack",
              "condition": {"type": "neoorigins:fall_flying"},
              "entity_action": {"type": "apoli:actor_action", "action": {
                "type": "neoorigins:and", "actions": [
                  {"type": "neoorigins:stop_fall_flying"},
                  {"type": "neoorigins:if_else", "condition": {"type": "neoorigins:fall_flying"},
                   "else_action": {"type": "neoorigins:set_fall_distance", "fall_distance": 0}}
                ]
              }}
            }
            """)).getOrThrow();
        power.onGranted(attacker, config);
        try {
            var attack = new AttackEntityEvent(attacker, target);
            CombatPowerEvents.onAttackEntity(attack);
            assertFalse(attack.isCanceled());
            assertFalse(attacker.isFallFlying());
            assertTrue(target.isFallFlying());
            assertEquals(0, attacker.fallDistance);
            assertTrue(attacker.tryToStartFallFlying(), "natural glide is still granted");
        } finally {
            power.onRevoked(attacker, config);
        }
    }
}
