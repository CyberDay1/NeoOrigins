package com.cyberday1.neoorigins.event;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.EntityAttachments;
import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower;
import com.cyberday1.neoorigins.power.builtin.KeepInventoryPower;
import com.cyberday1.neoorigins.service.MinionTracker;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonParser;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A heal after cancel_event on death or kill lands, because the cancel lifts the entity to 1 HP first (#172). */
class CancelDeathThenHealTest {

    static final String CANCEL = "{\"type\": \"neoorigins:cancel_event\"}";
    static final String HEAL = "{\"type\": \"neoorigins:heal\", \"amount\": 10}";

    final List<ServerPlayer> players = new ArrayList<>();

    @AfterEach
    void cleanup() {
        players.forEach(p -> EventPowerIndex.clearAll(p.getUUID()));
    }

    ServerPlayer player() {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        players.add(sp);
        return sp;
    }

    static String and(String... actions) {
        return "{\"type\": \"neoorigins:and\", \"actions\": [" + String.join(", ", actions) + "]}";
    }

    static void on(ServerPlayer sp, EventPowerIndex.Event event, String json) {
        var action = ActionParser.parse(JsonParser.parseString(json).getAsJsonObject(), "test");
        EventPowerIndex.register(sp, event, (p, ctx) -> action.execute(p));
    }

    static LivingDeathEvent die(ServerPlayer victim, ServerPlayer killer) {
        victim.setHealth(0.0f);
        DamageSource source = Mockito.mock(DamageSource.class);
        Mockito.when(source.getEntity()).thenReturn(killer);
        var event = new LivingDeathEvent(victim, source);
        CombatPowerEvents.onLivingDeath(event);
        // Explicitly drive both LOWEST subscribers, even for cancelled events.
        PlayerLifecycleEvents.onLivingDeath(event);
        CombatPowerEvents.onConfirmedDeath(event);
        return event;
    }

    @Test
    void cancelThenHealOnDeathEndsAtElevenHealth() {
        ServerPlayer sp = player();
        on(sp, EventPowerIndex.Event.DEATH, and(CANCEL, HEAL));
        var event = die(sp, null);
        assertTrue(event.isCanceled());
        assertEquals(11.0f, sp.getHealth());
    }

    @Test
    void healBeforeCancelOnDeathIsLostAndLeavesOneHealth() {
        ServerPlayer sp = player();
        on(sp, EventPowerIndex.Event.DEATH, and(HEAL, CANCEL));
        var event = die(sp, null);
        assertTrue(event.isCanceled());
        assertEquals(1.0f, sp.getHealth());
    }

    @Test
    void deathWithoutCancelIsLeftAlone() {
        ServerPlayer sp = player();
        on(sp, EventPowerIndex.Event.DEATH, HEAL);
        var event = die(sp, null);
        assertFalse(event.isCanceled());
        assertEquals(0.0f, sp.getHealth());
    }

    @Test
    void cancellingAKillPreservesKeptSlotsAndExtraStorageUntilARealDeath() throws Exception {
        var killer = player();
        var victim = Mockito.spy(player());
        var extraId = Identifier.parse("test:death_pack");
        var keepId = Identifier.parse("test:death_keep");
        var extra = new ExtraInventoryPower.Config(9, true, "", "");
        var keep = new KeepInventoryPower.Config(List.of("*"), List.of(), List.of(), "");
        var powers = PowerDataManager.INSTANCE;
        powers.registerCodePower(new PowerHolder<>(extraId, new ExtraInventoryPower(), extra, Component.empty(), Component.empty()));
        powers.registerCodePower(new PowerHolder<>(keepId, new KeepInventoryPower(), keep, Component.empty(), Component.empty()));
        var data = victim.getData(com.cyberday1.neoorigins.attachment.OriginAttachments.originData());
        data.addDynamicGrant(extraId);
        data.addDynamicGrant(keepId);
        var layer = Identifier.parse("neoorigins:class");
        var warrior = Identifier.parse("neoorigins:class_warrior");
        var addon = new com.cyberday1.neoorigins.attachment.PlayerOriginData.PowerGrant(
            Identifier.parse("test:bonus"), Identifier.parse("test:addon"), layer);
        data.setOrigin(layer, warrior);
        data.addPowerGrant(addon);
        data.setPendingAdminReselect(java.util.List.of(layer));
        data.setPendingLayerPickerCommit(true);
        var method = ExtraInventoryPower.class.getDeclaredMethod("getOrCreateContainer", ServerPlayer.class,
            ExtraInventoryPower.Config.class);
        method.setAccessible(true);
        var bag = (SimpleContainer) method.invoke(null, victim, extra);
        var stash = PlayerLifecycleEvents.class.getDeclaredField("KEPT_STASH");
        stash.setAccessible(true);
        var kept = (java.util.Map<?, ?>) stash.get(null);
        Items.EMERALD.builtInRegistryHolder().bindComponents(net.minecraft.core.component.DataComponentMap.EMPTY);
        try {
            var stack = new ItemStack(Items.EMERALD);
            bag.setItem(0, stack);
            victim.getInventory().setItem(0, stack.copy());
            Mockito.doReturn(null).when(victim).createItemStackToDrop(stack, true, false);
            on(killer, EventPowerIndex.Event.KILL, CANCEL);
            assertTrue(die(victim, killer).isCanceled());
            assertFalse(bag.isEmpty());
            assertFalse(victim.getInventory().getItem(0).isEmpty());
            assertFalse(kept.containsKey(victim.getUUID()));
            assertTrue(data.isPendingLayerPickerCommit(), "a spared player can continue picking");
            Mockito.verify(victim, Mockito.never()).createItemStackToDrop(stack, true, false);

            EventPowerIndex.clearAll(killer.getUUID());
            assertFalse(die(victim, killer).isCanceled());
            assertTrue(bag.isEmpty());
            assertTrue(victim.getInventory().getItem(0).isEmpty());
            assertTrue(kept.containsKey(victim.getUUID()));
            assertFalse(data.isPendingLayerPickerCommit());
            assertFalse(data.isPendingAdminReselect());
            assertEquals(warrior, data.getOrigin(layer));
            assertTrue(data.getPowerGrants().contains(addon));
            Mockito.verify(victim).createItemStackToDrop(stack, true, false);
        } finally {
            kept.remove(victim.getUUID());
            bag.clearContent();
            ExtraInventoryPower.onPlayerLogout(victim);
            powers.unregisterCodePower(extraId);
            powers.unregisterCodePower(keepId);
        }
    }

    @Test
    void cancellingAKillKeepsTheTrackedMinionAndSparesItsOwner() {
        var killer = player();
        var victim = player();
        var owner = Mockito.spy(player());
        var server = victim.level().getServer();
        Mockito.when(server.getPlayerList().getPlayer(owner.getUUID())).thenReturn(owner);
        Mockito.doAnswer(call -> {
            owner.setHealth(owner.getHealth() - (float) call.getArgument(1));
            return true;
        }).when(owner).hurt(Mockito.any(), Mockito.anyFloat());
        float health = owner.getHealth();
        MinionTracker.track(owner, victim, "test:minion", 0, 100, 4);
        // Inspect the live tracker, independently of the persistent ownership hint.
        victim.removeData(EntityAttachments.minionOwner());
        try {
            on(killer, EventPowerIndex.Event.KILL, CANCEL);
            assertTrue(die(victim, killer).isCanceled());
            assertTrue(MinionTracker.isTrackedMinionOf(victim, owner.getUUID()));
            assertEquals(health, owner.getHealth());

            EventPowerIndex.clearAll(killer.getUUID());
            assertFalse(die(victim, killer).isCanceled());
            assertFalse(MinionTracker.isTrackedMinionOf(victim, owner.getUUID()));
            assertEquals(health - 4, owner.getHealth());
        } finally {
            MinionTracker.clearAll(owner.getUUID());
        }
    }

    @Test
    void cancelThenHealTheVictimOnKillEndsAtElevenHealth() {
        ServerPlayer killer = player();
        ServerPlayer victim = player();
        on(killer, EventPowerIndex.Event.KILL,
            and(CANCEL, "{\"type\": \"neoorigins:target_action\", \"action\": " + HEAL + "}"));
        var event = die(victim, killer);
        assertTrue(event.isCanceled());
        assertEquals(11.0f, victim.getHealth());
    }
}
