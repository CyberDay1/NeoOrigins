package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.ItemStackedOnOtherEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacyItemOnItemTest {
    private static final String RECIPE = """
        {"type":"origins:item_on_item",
         "using_item_condition":{"type":"origins:ingredient","ingredient":[
           {"item":"minecraft:glow_ink_sac"},{"item":"minecraft:glowstone_dust"}]},
         "on_item_condition":{"type":"origins:ingredient","ingredient":{"item":"minecraft:sweet_berries"}},
         "using_item_action":{"type":"origins:consume","amount":1},
         "on_item_action":{"type":"origins:consume","amount":1},
         "entity_action":{"type":"origins:add_xp","levels":1},
         %s}
        """;

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        LegacyPowerTypeAliases.bootstrap();
    }

    @AfterEach void reset() { LegacyItemOnItem.clear(); }

    @Test
    void rightClickConsumesOneOfEachAndAwardsOneResultAcrossBothFormats() {
        for (String result : new String[]{
                "\"result\":{\"item\":\"minecraft:glow_berries\",\"amount\":1}",
                "\"result_stack\":{\"id\":\"minecraft:glow_berries\",\"amount\":1}"}) {
            var player = mock(ServerPlayer.class);
            var inventory = mock(Inventory.class);
            when(player.getInventory()).thenReturn(inventory);
            var container = new SimpleContainer(2);
            var cursor = SlotAccess.forContainer(container, 0);
            cursor.set(new ItemStack(Items.GLOWSTONE_DUST, 3));
            var target = new Slot(container, 1, 0, 0);
            target.set(new ItemStack(Items.SWEET_BERRIES));
            String id = "pack:berry";
            var config = CompatCooldownBarTest.compile(id, RECIPE.formatted(result));
            var holder = new PowerHolder<>(ResourceLocation.parse(id), CompatPower.INSTANCE, config, Component.empty(), Component.empty());
            var event = new ItemStackedOnOtherEvent(cursor.get(), target.getItem(), target, ClickAction.SECONDARY, player, cursor);
            try (var powers = mockStatic(ActiveOriginService.class)) {
                LegacyItemOnItem.onClick(event);
                assertFalse(event.isCanceled(), "a player without this power gets the usual inventory action");
                powers.when(() -> ActiveOriginService.forEach(eq(player), any())).thenAnswer(call -> {
                    Consumer<PowerHolder<?>> consumer = call.getArgument(1);
                    consumer.accept(holder);
                    consumer.accept(holder);
                    return null;
                });
                var left = new ItemStackedOnOtherEvent(cursor.get(), target.getItem(), target, ClickAction.PRIMARY, player, cursor);
                LegacyItemOnItem.onClick(left);
                assertFalse(left.isCanceled());
                LegacyItemOnItem.onClick(event);
                assertTrue(event.isCanceled());
                assertEquals(2, cursor.get().getCount());
                assertTrue(target.getItem().isEmpty());
                verify(inventory).placeItemBackInInventory(argThat(stack -> stack.is(Items.GLOW_BERRIES) && stack.getCount() == 1));
                verify(player).giveExperienceLevels(1);
            }
        }
    }
}
