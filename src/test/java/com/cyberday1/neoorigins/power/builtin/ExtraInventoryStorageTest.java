package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.origin.Impact;
import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.compat.condition.ConditionParser;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.google.gson.JsonParser;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

/** Each inventory power stores its own items, and the old shared list moves into the first of them once. */
class ExtraInventoryStorageTest {
    // The ids sort the other way round from the origin below.
    private static final PowerHolder<ExtraInventoryPower.Config> SMALL = bag("test:z_small", 9, false);
    private static final PowerHolder<ExtraInventoryPower.Config> LARGE = bag("test:a_large", 54, true);
    private static final Identifier ORIGIN = Identifier.parse("test:collector");
    private static final String LEGACY = "neoorigins:extra_inventory";

    private final List<Item> drops = new ArrayList<>();
    private final UUID uuid = UUID.randomUUID();
    private ServerPlayer player = body();
    private Map<Identifier, Origin> origins;

    private static PowerHolder<ExtraInventoryPower.Config> bag(String id, int size, boolean dropOnDeath) {
        return new PowerHolder<>(Identifier.parse(id), new ExtraInventoryPower(),
            new ExtraInventoryPower.Config(size, dropOnDeath, "", ""), Component.empty(), Component.empty());
    }

    private ServerPlayer body() {
        ServerPlayer body = spy(PlayerLifecycle.realPlayer());
        doReturn(uuid).when(body).getUUID();
        doReturn(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)).when(body).registryAccess();
        doAnswer(call -> {
            drops.add(call.<ItemStack>getArgument(0).getItem());
            return null;
        }).when(body).createItemStackToDrop(any(ItemStack.class), anyBoolean(), anyBoolean());
        body.connection = mock(ServerGamePacketListenerImpl.class);
        return body;
    }

    @BeforeEach
    void register() {
        // In the headless harness the item components have not been loaded from data.
        for (Item item : List.of(Items.EMERALD, Items.DIAMOND)) {
            var holder = item.builtInRegistryHolder();
            if (!holder.areComponentsBound()) holder.bindComponents(DataComponentMap.EMPTY);
        }
        PowerDataManager.INSTANCE.registerCodePower(SMALL);
        PowerDataManager.INSTANCE.registerCodePower(LARGE);
    }

    /** An origin listing the small bag first. */
    private void chooseOrigin() {
        origins = OriginDataManager.INSTANCE.getOrigins();
        OriginDataManager.INSTANCE.setClientData(Map.of(ORIGIN, new Origin(ORIGIN, List.of(SMALL.id(), LARGE.id()),
            ItemStack.EMPTY, Impact.NONE, 0, false, false, Component.empty(), Component.empty(), List.of(),
            Optional.empty(), List.of(), Optional.empty(), Optional.empty())));
        player.getData(OriginAttachments.originData()).setOrigin(Identifier.parse("neoorigins:origin"), ORIGIN);
    }

    @AfterEach
    void cleanUp() {
        if (origins != null) OriginDataManager.INSTANCE.setClientData(origins);
        ExtraInventoryPower.forget(uuid);
        PowerDataManager.INSTANCE.unregisterCodePower(SMALL.id());
        PowerDataManager.INSTANCE.unregisterCodePower(LARGE.id());
        ActiveOriginService.invalidate(uuid);
    }

    @SafeVarargs
    private void hold(PowerHolder<ExtraInventoryPower.Config>... powers) {
        for (var power : powers) player.getData(OriginAttachments.originData()).addDynamicGrant(power.id());
        for (var power : powers) power.onGranted(player);
    }

    private void lose(PowerHolder<?> power) {
        player.getData(OriginAttachments.originData()).removeDynamicGrant(power.id());
        power.onRevoked(player);
    }

    private void relog() {
        ExtraInventoryPower.onPlayerLogout(player);
        ActiveOriginService.allPowers(player).forEach(holder -> holder.onLogin(player));
    }

    private void respawn() {
        ServerPlayer next = body();
        var data = next.getData(OriginAttachments.originData());
        player.getData(OriginAttachments.originData()).getDynamicGrantedPowers().forEach(data::addDynamicGrant);
        player.getData(OriginAttachments.originData()).getOrigins().forEach(data::setOrigin);
        ExtraInventoryPower.onPlayerClone(player, next);
        player = next;
        ActiveOriginService.allPowers(player).forEach(holder -> holder.onRespawn(player));
    }

    private Container storage(PowerHolder<?> power) {
        Container[] found = new Container[1];
        assertTrue(ExtraInventoryPower.matches(player, power.id(), stored -> {
            found[0] = stored;
            return true;
        }));
        return found[0];
    }

    private List<Item> items(PowerHolder<?> power) {
        List<Item> items = new ArrayList<>();
        Container stored = storage(power);
        for (int i = 0; i < stored.getContainerSize(); i++) {
            if (!stored.getItem(i).isEmpty()) items.add(stored.getItem(i).getItem());
        }
        return items;
    }

    private static CompoundTag saved(ServerPlayer body) {
        return body.getPersistentData().getCompound(NeoOrigins.MOD_ID).orElseGet(CompoundTag::new);
    }

    /** The old shared list: one stack in each of the first {@code count} slots. */
    private void legacy(int count, Item item) {
        ListTag list = new ListTag();
        for (int i = 0; i < count; i++) {
            CompoundTag tag = new CompoundTag();
            tag.putString("id", BuiltInRegistries.ITEM.getKey(item).toString());
            tag.putInt("count", 1);
            tag.putByte("Slot", (byte) i);
            list.add(tag);
        }
        CompoundTag data = new CompoundTag();
        data.put(LEGACY, list);
        player.getPersistentData().put(NeoOrigins.MOD_ID, data);
    }

    private int legacyLeft() {
        return saved(player).get(LEGACY) instanceof ListTag list ? list.size() : 0;
    }

    @Test
    void twoPowersKeepSeparateStoragesOfTheirOwnSize() {
        hold(SMALL, LARGE);
        assertEquals(9, storage(SMALL).getContainerSize());
        assertEquals(54, storage(LARGE).getContainerSize());
        storage(SMALL).setItem(0, new ItemStack(Items.EMERALD));
        storage(LARGE).setItem(0, new ItemStack(Items.DIAMOND));
        relog();
        assertEquals(List.of(Items.EMERALD), items(SMALL));
        assertEquals(List.of(Items.DIAMOND), items(LARGE));
        respawn();
        assertEquals(List.of(Items.EMERALD), items(SMALL));
        assertEquals(List.of(Items.DIAMOND), items(LARGE));

        var holdsDiamond = ConditionParser.parse(JsonParser.parseString("""
            {"type": "origins:inventory", "power": "test:z_small",
             "item_condition": {"type": "neoorigins:ingredient", "item": "minecraft:diamond"}}
            """).getAsJsonObject(), "test:has");
        assertFalse(holdsDiamond.test(player), "the condition reads only the named power");
    }

    @Test
    void droppingOneLeavesTheOther() {
        hold(SMALL, LARGE);
        storage(SMALL).setItem(0, new ItemStack(Items.EMERALD));
        storage(LARGE).setItem(0, new ItemStack(Items.DIAMOND));
        ActionParser.parse(JsonParser.parseString("""
            {"type": "origins:drop_inventory", "inventory_type": "power", "power": "test:a_large"}
            """).getAsJsonObject(), "test:drop").execute(player);
        assertEquals(List.of(Items.DIAMOND), drops);
        relog();
        assertEquals(List.of(Items.EMERALD), items(SMALL));
        assertEquals(List.of(), items(LARGE));
    }

    @Test
    void dropOnDeathEmptiesOnlyThePowerThatAsksForIt() {
        hold(SMALL, LARGE);
        storage(SMALL).setItem(0, new ItemStack(Items.EMERALD));
        storage(LARGE).setItem(0, new ItemStack(Items.DIAMOND));
        for (var power : List.of(SMALL, LARGE)) ExtraInventoryPower.onPlayerDeath(player, power.id(), power.config());
        assertEquals(List.of(Items.DIAMOND), drops);
        respawn();
        relog();
        assertEquals(List.of(Items.EMERALD), items(SMALL));
        assertEquals(List.of(), items(LARGE));
    }

    @Test
    void losingOnePowerKeepsItsItemsThroughADeathAndLeavesTheOtherOpen() {
        hold(SMALL, LARGE);
        var small = storage(SMALL);
        small.setItem(0, new ItemStack(Items.EMERALD));
        storage(LARGE).setItem(5, new ItemStack(Items.DIAMOND));
        player.containerMenu = new ExtraInventoryPower.ExtraInventoryMenu(
            MenuType.GENERIC_9x6, 1, player.getInventory(), storage(LARGE), 6, LARGE.id());
        lose(LARGE);
        assertSame(player.inventoryMenu, player.containerMenu, "its open menu closes");
        assertFalse(ExtraInventoryPower.matches(player, LARGE.id(), stored -> true));
        assertSame(small, storage(SMALL));

        respawn();
        relog();
        assertEquals(List.of(Items.EMERALD), items(SMALL));
        hold(LARGE);
        assertEquals(List.of(Items.DIAMOND), items(LARGE), "the same power finds its items again");
    }

    @Test
    void aSmallerSizeKeepsTheStacksThatNoLongerFit() {
        hold(LARGE);
        for (int i = 0; i < 12; i++) storage(LARGE).setItem(i, new ItemStack(Items.DIAMOND));
        ExtraInventoryPower.onPlayerLogout(player);
        var shrunk = bag("test:a_large", 9, false);
        PowerDataManager.INSTANCE.unregisterCodePower(LARGE.id());
        PowerDataManager.INSTANCE.registerCodePower(shrunk);
        relog();
        assertEquals(9, items(shrunk).size());
        storage(shrunk).clearContent();
        relog();
        assertEquals(3, items(shrunk).size(), "the rest move in once there is room");
    }

    @Test
    void theOldSharedListMovesIntoOnePowerOnce() {
        legacy(3, Items.EMERALD);
        hold(LARGE);
        assertEquals(3, items(LARGE).size());
        assertEquals(0, legacyLeft());
        relog();
        relog();
        respawn();
        assertEquals(3, items(LARGE).size(), "a later login must not add them again");
    }

    @Test
    void withSeveralPowersTheFirstInTheOriginGetsTheOldList() {
        legacy(3, Items.EMERALD);
        chooseOrigin();
        LARGE.onLogin(player);
        assertEquals(3, legacyLeft(), "whichever loads first, only the origin's first may take it");
        SMALL.onLogin(player);
        assertEquals(3, items(SMALL).size());
        assertEquals(0, items(LARGE).size());
        assertEquals(0, legacyLeft());
    }

    @Test
    void amongPowersGrantedAtRuntimeTheLowestIdGetsTheOldList() {
        legacy(3, Items.EMERALD);
        for (var power : List.of(SMALL, LARGE)) {
            player.getData(OriginAttachments.originData()).addDynamicGrant(power.id());
        }
        SMALL.onLogin(player);
        assertEquals(3, legacyLeft());
        LARGE.onLogin(player);
        assertEquals(3, items(LARGE).size());
        assertEquals(0, legacyLeft());
    }

    @Test
    void oldItemsThatDoNotFitStaySavedAndMoveInLater() {
        chooseOrigin();
        storage(SMALL).setItem(4, new ItemStack(Items.DIAMOND));
        ExtraInventoryPower.onPlayerLogout(player);
        CompoundTag inventories = saved(player).copy();
        legacy(20, Items.EMERALD);
        saved(player).merge(inventories);

        relog();
        assertEquals(9, items(SMALL).size());
        assertTrue(storage(SMALL).getItem(4).is(Items.DIAMOND), "its own stack keeps its slot");
        assertEquals(12, legacyLeft());
        assertEquals(0, items(LARGE).size());
        respawn();
        assertEquals(12, legacyLeft(), "a death keeps what is still waiting");

        storage(SMALL).clearContent();
        relog();
        assertEquals(9, items(SMALL).size());
        assertEquals(3, legacyLeft());
    }

    @Test
    void withNoInventoryPowerTheOldListWaitsForOne() {
        legacy(3, Items.EMERALD);
        relog();
        respawn();
        relog();
        assertEquals(3, legacyLeft());
        hold(LARGE);
        assertEquals(3, items(LARGE).size());
        assertEquals(0, legacyLeft());
    }
}
