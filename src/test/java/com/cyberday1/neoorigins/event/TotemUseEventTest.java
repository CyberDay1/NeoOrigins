package com.cyberday1.neoorigins.event;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.power.builtin.ActionOnEventPower;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DeathProtection;
import net.neoforged.neoforge.event.entity.living.LivingUseTotemEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code totem_use} reaches action_on_event before the totem is spent, and cancel_event keeps it (#173). */
class TotemUseEventTest {

    static final ActionOnEventPower TYPE = new ActionOnEventPower();
    final List<Runnable> revokes = new ArrayList<>();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // 26.x binds item components at datapack reload, which the harness never runs.
        Items.TOTEM_OF_UNDYING.builtInRegistryHolder().bindComponents(DataComponentMap.builder()
            .set(DataComponents.DEATH_PROTECTION, DeathProtection.TOTEM_OF_UNDYING).build());
    }

    @AfterEach
    void cleanup() {
        revokes.forEach(Runnable::run);
    }

    ServerPlayer withPower(String extraFields) {
        var cfg = TYPE.codec().parse(JsonOps.INSTANCE, JsonParser.parseString(
            "{ \"event\": \"totem_use\", \"entity_action\": { \"type\": \"neoorigins:cancel_event\" }, "
                + extraFields + " \"_power_id\": \"test:keep_totem\" }").getAsJsonObject()).getOrThrow();
        var holder = new PowerHolder<>(Identifier.parse("test:keep_totem"), TYPE, cfg,
            Component.empty(), Component.empty(), false, null, PowerHolder.ConditionMode.DENY);
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        holder.onGranted(sp);
        revokes.add(() -> holder.onRevoked(sp));
        return sp;
    }

    static LivingUseTotemEvent useTotem(LivingEntity entity, InteractionHand hand) {
        var event = new LivingUseTotemEvent(entity, Mockito.mock(DamageSource.class),
            new ItemStack(Items.TOTEM_OF_UNDYING), hand);
        CombatPowerEvents.onLivingUseTotem(event);
        return event;
    }

    @Test
    void cancelEventKeepsTheTotem() {
        assertTrue(useTotem(withPower(""), InteractionHand.MAIN_HAND).isCanceled());
    }

    @Test
    void noPowerLeavesTheTotemAlone() {
        assertFalse(useTotem(PlayerLifecycle.realPlayer(), InteractionHand.MAIN_HAND).isCanceled());
    }

    @Test
    void itemConditionTestsTheTotem() {
        String totem = "\"item_condition\": { \"id\": \"minecraft:totem_of_undying\" },";
        String stick = "\"item_condition\": { \"id\": \"minecraft:stick\" },";
        assertTrue(useTotem(withPower(totem), InteractionHand.MAIN_HAND).isCanceled());
        assertFalse(useTotem(withPower(stick), InteractionHand.MAIN_HAND).isCanceled());
    }

    @Test
    void handsTestsTheHandHoldingTheTotem() {
        ServerPlayer sp = withPower("\"hands\": [\"off_hand\"],");
        assertFalse(useTotem(sp, InteractionHand.MAIN_HAND).isCanceled());
        assertTrue(useTotem(sp, InteractionHand.OFF_HAND).isCanceled());
    }

    @Test
    void nonPlayersAreIgnored() {
        LivingEntity mob = Mockito.mock(LivingEntity.class);
        assertDoesNotThrow(() -> assertFalse(useTotem(mob, InteractionHand.MAIN_HAND).isCanceled()));
    }
}
