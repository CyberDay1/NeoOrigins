package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.google.gson.JsonParser;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

/** {@code drop_inventory} with {@code "inventory_type": "power"} on an extra_inventory holding slots 0, 4 and 8. */
class DropPowerInventoryTest {
    private static final Identifier BAG = Identifier.parse("test:bag");
    private static final ExtraInventoryPower.Config CONFIG = new ExtraInventoryPower.Config(9, false, "", "");

    private record Drop(Item item, boolean randomly, boolean owned) {}

    private final ServerPlayer player = spy(PlayerLifecycle.realPlayer());
    private final PowerHolder<ExtraInventoryPower.Config> power =
        new PowerHolder<>(BAG, new ExtraInventoryPower(), CONFIG, Component.empty(), Component.empty());
    private final List<Drop> drops = new ArrayList<>();
    private Container bag;

    @BeforeEach
    void fillTheBag() {
        // In the headless harness the item components have not been loaded from data.
        for (Item item : List.of(Items.EMERALD, Items.DIAMOND)) {
            var holder = item.builtInRegistryHolder();
            if (!holder.areComponentsBound()) holder.bindComponents(DataComponentMap.EMPTY);
        }
        doReturn(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)).when(player).registryAccess();
        doAnswer(call -> {
            drops.add(new Drop(call.<ItemStack>getArgument(0).getItem(), call.getArgument(1), call.getArgument(2)));
            return null;
        }).when(player).createItemStackToDrop(any(ItemStack.class), anyBoolean(), anyBoolean());
        PowerDataManager.INSTANCE.registerCodePower(power);
        player.getData(OriginAttachments.originData()).addDynamicGrant(BAG);
        power.onGranted(player);
        findBag();
        bag.setItem(0, new ItemStack(Items.EMERALD));
        bag.setItem(4, new ItemStack(Items.DIAMOND));
        bag.setItem(8, new ItemStack(Items.EMERALD));
        // A saved copy that still lists all three, as after a relog.
        relog();
        assertEquals(List.of(0, 4, 8), filledSlots(), "a login restores the saved copy");
        player.getInventory().setItem(0, new ItemStack(Items.DIAMOND));
    }

    @AfterEach
    void cleanUp() {
        ExtraInventoryPower.onPlayerLogout(player);
        PowerDataManager.INSTANCE.unregisterCodePower(BAG);
        ActiveOriginService.invalidate(player.getUUID());
    }

    private void findBag() {
        assertTrue(ExtraInventoryPower.matches(player, BAG, stored -> {
            bag = stored;
            return true;
        }));
    }

    private void relog() {
        ExtraInventoryPower.onPlayerLogout(player);
        power.onLogin(player);
        findBag();
    }

    private void run(String fields) {
        ActionParser.parse(JsonParser.parseString("""
            {"type": "origins:drop_inventory", "inventory_type": "power"%s}
            """.formatted(fields)).getAsJsonObject(), "test:spill").execute(player);
    }

    private List<Item> dropped() {
        return drops.stream().map(Drop::item).toList();
    }

    private List<Integer> filledSlots() {
        List<Integer> filled = new ArrayList<>();
        for (int i = 0; i < bag.getContainerSize(); i++) if (!bag.getItem(i).isEmpty()) filled.add(i);
        return filled;
    }

    @Test
    void dropsEverythingOnceAndSavesTheEmptyBag() {
        run(", \"power\": \"test:bag\", \"slots\": []");
        assertEquals(List.of(Items.EMERALD, Items.DIAMOND, Items.EMERALD), dropped());
        assertEquals(List.of(), filledSlots());
        assertTrue(player.getInventory().getItem(0).is(Items.DIAMOND), "the player inventory is untouched");

        run(", \"power\": \"test:bag\"");
        assertEquals(3, drops.size(), "nothing is left for a second run");

        power.onRespawn(player);
        assertEquals(List.of(), filledSlots());
        relog();
        assertEquals(List.of(), filledSlots(), "reloading the saved copy must not bring items back");
    }

    @Test
    void slotsPickContainerSlots() {
        run(", \"power\": \"test:bag\", \"slots\": [\"container.4\", 8, \"nonsense\"]");
        assertEquals(List.of(Items.DIAMOND, Items.EMERALD), dropped());
        assertEquals(List.of(0), filledSlots());
        relog();
        assertEquals(List.of(0), filledSlots(), "the stack left behind is still saved");
    }

    @Test
    void onlyUnknownSlotsDropNothing() {
        run(", \"power\": \"test:bag\", \"slots\": [\"weapon.mainhand\"]");
        assertEquals(List.of(), drops);
        assertEquals(List.of(0, 4, 8), filledSlots());
    }

    @Test
    void aSingleSlotAddsToTheList() {
        run(", \"power\": \"test:bag\", \"slots\": [], \"slot\": \"container.4\"");
        assertEquals(List.of(Items.DIAMOND), dropped());
        run(", \"power\": \"test:bag\", \"slots\": [\"container.0\"], \"slot\": \"nonsense\"");
        assertEquals(List.of(8), filledSlots());
        run(", \"power\": \"test:bag\", \"slot\": \"nonsense\"");
        assertEquals(List.of(8), filledSlots(), "an unknown name alone drops nothing");
    }

    private void runOnPlayerInventory(String slots) {
        ActionParser.parse(JsonParser.parseString("""
            {"type": "origins:drop_inventory", "inventory_type": "inventory", %s}
            """.formatted(slots)).getAsJsonObject(), "test:offhand").execute(player);
    }

    /** Deano's Mobsmith offhand power writes both fields, with an empty list. */
    @Test
    void aSingleSlotLimitsThePlayerInventoryToo() {
        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.EMERALD));
        runOnPlayerInventory("\"slot\": \"nonsense\"");
        assertEquals(List.of(), drops);
        runOnPlayerInventory("\"slots\": [], \"slot\": \"weapon.offhand\"");
        assertEquals(List.of(Items.EMERALD), dropped());
        assertTrue(player.getInventory().getItem(0).is(Items.DIAMOND));
        runOnPlayerInventory("\"slots\": []");
        assertEquals(List.of(Items.EMERALD, Items.DIAMOND), dropped(), "naming no slot still means all of them");
        assertEquals(List.of(0, 4, 8), filledSlots(), "the bag is not part of the player inventory");
    }

    @Test
    void itemConditionFiltersStacks() {
        run("""
            , "power": "test:bag", "throw_randomly": false, "retain_ownership": true,
            "item_condition": {"type": "neoorigins:ingredient", "item": "minecraft:diamond"}""");
        assertEquals(List.of(new Drop(Items.DIAMOND, false, true)), drops);
        assertEquals(List.of(0, 8), filledSlots());
    }

    @Test
    void anOpenMenuShowsTheEmptiedBagAndKeepsTheCursor() {
        var menu = new ChestMenu(MenuType.GENERIC_9x1, 1, player.getInventory(), bag, 1);
        menu.setCarried(new ItemStack(Items.EMERALD));
        player.containerMenu = menu;
        run(", \"power\": \"test:bag\"");
        assertEquals(3, drops.size());
        for (int i = 0; i < 9; i++) assertTrue(menu.getSlot(i).getItem().isEmpty());
        assertTrue(menu.getCarried().is(Items.EMERALD));
    }

    @Test
    void aPowerThePlayerLacksIsLeftAlone() {
        player.getData(OriginAttachments.originData()).removeDynamicGrant(BAG);
        ActiveOriginService.invalidate(player.getUUID());
        run(", \"power\": \"test:bag\"");
        assertEquals(List.of(), drops);
        assertEquals(List.of(0, 4, 8), filledSlots());
    }

    @Test
    void aMissingOrInvalidPowerDoesNothing() {
        run("");
        run(", \"power\": \"Not An Id\"");
        run(", \"power\": \"test:unknown\"");
        assertEquals(List.of(), drops);
        assertEquals(List.of(0, 4, 8), filledSlots());
    }
}
