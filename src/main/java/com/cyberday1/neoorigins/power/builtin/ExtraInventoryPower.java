package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.power.PowerConfiguration;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.api.power.PowerType;
import com.cyberday1.neoorigins.power.util.PowerUpkeep;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Gives the player an extra inventory (like the shulker_inventory from Origins).
 * The inventory is opened via the skill keybind (active power) and uses vanilla's
 * chest UI. Each power has its own storage, saved in the player's data under the power id.
 *
 * <p>An optional cost ({@code hunger_cost}, {@code resource_cost} +
 * {@code resource_cost_amount}) is charged every {@code upkeep_interval} ticks
 * while this power's menu is open, through {@link PowerUpkeep}. The key does
 * nothing when the player can't pay one charge, and the menu closes at the
 * first charge they can't pay. Items stay in the stored container either way.
 *
 * <pre>{@code
 * { "type": "neoorigins:extra_inventory", "size": 9 }
 * }</pre>
 */
public class ExtraInventoryPower extends PowerType<ExtraInventoryPower.Config> {

    /** The one list every inventory power used to share. Only read, to move its stacks out. */
    private static final String LEGACY_KEY = "neoorigins:extra_inventory";
    /** Power id to saved list. */
    private static final String NBT_KEY = "neoorigins:extra_inventories";
    /** Ids of revoked powers whose contents {@link #returnLost} still has to look at. */
    private static final String LOST_KEY = "neoorigins:lost_inventories";
    /** The open storages. Saved data is only read when one is created, so these are always the newer copy. */
    private static final Map<UUID, Map<Identifier, Storage>> CONTAINERS = new ConcurrentHashMap<>();

    /** One power's slots, plus the saved stacks no slot could take. */
    private static final class Storage extends SimpleContainer {
        private ListTag unplaced = new ListTag();

        Storage(int slots) { super(slots); }

        /** Puts each saved stack in its own slot, else a free one. Returns those left over, unreadable ones included. */
        ListTag place(ServerPlayer player, ListTag saved) {
            ListTag left = new ListTag();
            List<CompoundTag> displaced = new ArrayList<>();
            for (Tag entry : saved) {
                if (!(entry instanceof CompoundTag tag)) continue;
                int slot = tag.getByteOr("Slot", (byte) 0) & 0xFF;
                if (slot < getContainerSize() && getItem(slot).isEmpty()) {
                    if (!put(player, slot, tag)) left.add(tag);
                } else {
                    displaced.add(tag);
                }
            }
            for (CompoundTag tag : displaced) {
                int free = 0;
                while (free < getContainerSize() && !getItem(free).isEmpty()) free++;
                if (free == getContainerSize() || !put(player, free, tag)) left.add(tag);
            }
            return left;
        }

        private boolean put(ServerPlayer player, int slot, CompoundTag tag) {
            ItemStack stack = read(player, tag);
            if (stack.isEmpty()) return false;
            getItems().set(slot, stack);
            return true;
        }
    }

    /** The saved stack, or empty when it can't be read, as with an item from a missing mod. */
    private static ItemStack read(ServerPlayer player, CompoundTag tag) {
        return ItemStack.CODEC.parse(
            player.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE), tag)
            .result().orElse(ItemStack.EMPTY);
    }

    /** Evaluate a power-inventory condition without opening or creating a menu. */
    public static boolean matches(ServerPlayer player, Identifier power,
                                  java.util.function.Predicate<Container> predicate) {
        var container = heldContainer(player, power);
        return container != null && predicate.test(container);
    }

    /** The power's storage, or null unless the player holds {@code power} and it is an extra inventory. */
    private static Storage heldContainer(ServerPlayer player, Identifier power) {
        var holder = com.cyberday1.neoorigins.data.PowerDataManager.INSTANCE.getPower(power);
        return holder != null && holder.config() instanceof Config config
            && com.cyberday1.neoorigins.service.ActiveOriginService.activePowerIds(player).contains(power)
            ? storage(player, power, config) : null;
    }

    /** Drop the stacks of a held power inventory that pass {@code filter}; empty {@code slots} means every slot. */
    public static void dropContents(ServerPlayer player, Identifier power, java.util.Set<Integer> slots,
                                    java.util.function.Predicate<ItemStack> filter,
                                    boolean throwRandomly, boolean retainOwnership) {
        var container = heldContainer(player, power);
        if (container == null) return;
        boolean dropped = false;
        for (int i = 0; i < container.getContainerSize(); i++) {
            if (!slots.isEmpty() && !slots.contains(i)) continue;
            ItemStack stack = container.getItem(i);
            if (stack.isEmpty() || !filter.test(stack)) continue;
            container.setItem(i, ItemStack.EMPTY);
            com.cyberday1.neoorigins.util.ItemDrops.spawn(player, stack, throwRandomly, retainOwnership);
            dropped = true;
        }
        if (!dropped) return;
        save(player, power, container);
        player.containerMenu.broadcastChanges();
    }

    public record Config(int size, boolean dropOnDeath, String type, String title,
                         int hungerCost, String resourceCost, int resourceCostAmount,
                         int upkeepInterval, boolean recoverable) implements PowerConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.INT.optionalFieldOf("size", 9).forGetter(Config::size),
            Codec.BOOL.optionalFieldOf("drop_on_death", false).forGetter(Config::dropOnDeath),
            Codec.STRING.optionalFieldOf("type", "").forGetter(Config::type),
            Codec.STRING.optionalFieldOf("title", "").forGetter(Config::title),
            Codec.INT.optionalFieldOf("hunger_cost", 0).forGetter(Config::hungerCost),
            Codec.STRING.optionalFieldOf("resource_cost", "").forGetter(Config::resourceCost),
            Codec.INT.optionalFieldOf("resource_cost_amount", 0).forGetter(Config::resourceCostAmount),
            Codec.INT.optionalFieldOf("upkeep_interval", PowerUpkeep.Upkeep.DEFAULT_INTERVAL)
                .forGetter(Config::upkeepInterval),
            Codec.BOOL.optionalFieldOf("recoverable", true).forGetter(Config::recoverable)
        ).apply(inst, Config::new));

        /** No cost. */
        public Config(int size, boolean dropOnDeath, String type, String title) {
            this(size, dropOnDeath, type, title, 0, "", 0, PowerUpkeep.Upkeep.DEFAULT_INTERVAL, true);
        }

        /** The cost charged each interval while the menu is open. */
        public PowerUpkeep.Upkeep upkeep() {
            return new PowerUpkeep.Upkeep(hungerCost, resourceCost, resourceCostAmount, upkeepInterval, null);
        }
    }

    /**
     * The menu this power opens: a plain chest menu that remembers which power
     * opened it, so only that power charges for it. Closing it saves the contents.
     */
    static final class ExtraInventoryMenu extends ChestMenu {
        final Identifier powerId;

        ExtraInventoryMenu(MenuType<?> type, int windowId, Inventory playerInv, Container container,
                           int rows, Identifier powerId) {
            super(type, windowId, playerInv, container, rows);
            this.powerId = powerId;
        }

        @Override
        public void removed(net.minecraft.world.entity.player.Player player) {
            super.removed(player);
            if (player instanceof ServerPlayer sp) onPlayerSave(sp);
        }
    }

    @Override
    public Codec<Config> codec() { return Config.CODEC; }

    @Override
    public boolean isActivePower(Config config) { return true; }

    @Override
    public void onGranted(ServerPlayer player, Config config) {
        Identifier power = PowerHolder.currentDispatchId();
        storage(player, power, config);
        savedData(player).getCompound(LOST_KEY).orElseGet(CompoundTag::new).remove(power.toString());
    }

    @Override
    public void onRevoked(ServerPlayer player, Config config) {
        Identifier power = PowerHolder.currentDispatchId();
        // An open menu would go on editing the storage after it was saved.
        if (player.containerMenu instanceof ExtraInventoryMenu menu && power.equals(menu.powerId)) player.closeContainer();
        var open = CONTAINERS.get(player.getUUID());
        Storage storage = open == null ? null : open.remove(power);
        if (storage != null) save(player, power, storage);
        // A reload or an origin change may be about to grant it again, so only note it here.
        CompoundTag data = savedData(player);
        if (!data.getCompound(NBT_KEY).orElseGet(CompoundTag::new).contains(power.toString())) return;
        CompoundTag lost = data.getCompound(LOST_KEY).orElseGet(CompoundTag::new);
        lost.putBoolean(power.toString(), true);
        data.put(LOST_KEY, lost);
    }

    /**
     * Gives back what is in the recoverable powers a living player has lost. Runs every tick, by
     * which time a revoke and re-grant in one go has cleared its own note.
     */
    public static void returnLost(ServerPlayer player) {
        CompoundTag lost = savedData(player).getCompound(LOST_KEY).orElseGet(CompoundTag::new);
        if (lost.isEmpty() || !player.isAlive()) return;
        for (String id : List.copyOf(lost.keySet())) {
            Identifier power = Identifier.parse(id);
            var holder = com.cyberday1.neoorigins.data.PowerDataManager.INSTANCE.getPower(power);
            // No definition, no telling whether it was recoverable: the items stay saved.
            if (holder == null || !(holder.config() instanceof Config config)) continue;
            lost.remove(id);
            if (config.recoverable()
                    && !com.cyberday1.neoorigins.service.ActiveOriginService.activePowerIds(player).contains(power)) {
                giveContents(player, power);
            }
        }
    }

    /** Empties the power's saved copy first, then puts its stacks in the player's inventory or at their feet. */
    private static void giveContents(ServerPlayer player, Identifier power) {
        var open = CONTAINERS.get(player.getUUID());
        Storage storage = open == null ? null : open.remove(power);
        if (storage != null) save(player, power, storage);
        CompoundTag inventories = savedData(player).getCompound(NBT_KEY).orElseGet(CompoundTag::new);
        List<ItemStack> stacks = new ArrayList<>();
        ListTag unreadable = new ListTag();
        for (Tag entry : inventories.getList(power.toString()).orElseGet(ListTag::new)) {
            if (!(entry instanceof CompoundTag tag)) continue;
            ItemStack stack = read(player, tag);
            if (stack.isEmpty()) unreadable.add(tag);
            else stacks.add(stack);
        }
        if (unreadable.isEmpty()) inventories.remove(power.toString());
        else inventories.put(power.toString(), unreadable);
        for (ItemStack stack : stacks) player.getInventory().placeItemBackInInventory(stack, net.minecraft.util.Prediction.SERVER_ONLY);
    }

    /**
     * Charges the cost while this power's menu is the player's open container,
     * and closes it at the first charge the player can't pay. Closing goes
     * through the normal close path, so the stored items stay put and a stack
     * on the cursor goes back to the player's inventory.
     */
    @Override
    public void onTick(ServerPlayer player, Config config) {
        PowerUpkeep.Upkeep upkeep = config.upkeep();
        if (upkeep.isFree() || !player.isAlive()) return;
        if (!(player.containerMenu instanceof ExtraInventoryMenu menu)) return;
        if (!java.util.Objects.equals(menu.powerId, PowerHolder.currentDispatchId())) return;
        if (PowerUpkeep.chargeIfDue(player, upkeep) == PowerUpkeep.Outcome.SHORT) {
            player.closeContainer();
        }
    }

    @Override
    public void onActivated(ServerPlayer player, Config config) {
        // Opening is free, but only for a player who could pay the next charge.
        PowerUpkeep.Upkeep upkeep = config.upkeep();
        if (!upkeep.isFree() && !PowerUpkeep.Charge.of(upkeep.hungerCost(), upkeep.resourceCost(),
                upkeep.resourceCostAmount()).affordable(player)) {
            return;
        }
        Identifier powerId = PowerHolder.currentDispatchId();
        Storage container = storage(player, powerId, config);
        adoptLegacy(player, powerId, container);
        // Clamp to valid chest row counts (1-6 rows of 9)
        int rows = Math.max(1, Math.min(6, (config.size() + 8) / 9));
        Component title = (config.title() != null && !config.title().isBlank())
            ? Component.literal(config.title())
            : Component.translatable("container.neoorigins.extra_inventory");
        player.openMenu(new SimpleMenuProvider(
            (windowId, playerInv, p) -> new ExtraInventoryMenu(menuTypeForRows(rows), windowId, playerInv, container, rows, powerId),
            title
        ));
    }

    private static MenuType<ChestMenu> menuTypeForRows(int rows) {
        return switch (rows) {
            case 1 -> MenuType.GENERIC_9x1;
            case 2 -> MenuType.GENERIC_9x2;
            case 3 -> MenuType.GENERIC_9x3;
            case 4 -> MenuType.GENERIC_9x4;
            case 5 -> MenuType.GENERIC_9x5;
            case 6 -> MenuType.GENERIC_9x6;
            default -> MenuType.GENERIC_9x3;
        };
    }

    private static CompoundTag savedData(ServerPlayer player) {
        return player.getPersistentData().getCompound(NeoOrigins.MOD_ID).orElseGet(CompoundTag::new);
    }

    /** Writes every open storage into the player's data. */
    public static void onPlayerSave(ServerPlayer player) {
        var open = CONTAINERS.get(player.getUUID());
        if (open != null) open.forEach((power, storage) -> save(player, power, storage));
    }

    private static void save(ServerPlayer player, Identifier power, Storage storage) {
        ListTag items = new ListTag();
        var ops = player.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        for (int i = 0; i < storage.getContainerSize(); i++) {
            ItemStack stack = storage.getItem(i);
            if (stack.isEmpty()) continue;
            var encoded = ItemStack.CODEC.encodeStart(ops, stack).resultOrPartial(error -> NeoOrigins.LOGGER.error(
                "Could not save {} in {}: {}", stack, power, error));
            if (encoded.orElse(null) instanceof CompoundTag slot) {
                slot.putByte("Slot", (byte) i);
                items.add(slot);
            }
        }
        // After the slots, so a leftover never takes one that is in use.
        for (Tag tag : storage.unplaced) items.add(tag.copy());

        CompoundTag data = savedData(player);
        CompoundTag inventories = data.getCompound(NBT_KEY).orElseGet(CompoundTag::new);
        if (items.isEmpty()) inventories.remove(power.toString());
        else inventories.put(power.toString(), items);
        data.put(NBT_KEY, inventories);
        player.getPersistentData().put(NeoOrigins.MOD_ID, data);
    }

    /** The power's open storage, read from the player's data the first time. */
    private static Storage storage(ServerPlayer player, Identifier power, Config config) {
        var open = CONTAINERS.computeIfAbsent(player.getUUID(), uuid -> new ConcurrentHashMap<>());
        Storage storage = open.get(power);
        if (storage != null) return storage;
        // Clamp to multiples of 9, max 54 (6 rows)
        storage = new Storage(Math.min(54, Math.max(9, ((config.size() + 8) / 9) * 9)));
        CompoundTag data = savedData(player);
        CompoundTag inventories = data.getCompound(NBT_KEY).orElseGet(CompoundTag::new);
        storage.unplaced = storage.place(player, inventories.getList(power.toString()).orElseGet(ListTag::new));
        open.put(power, storage);
        adoptLegacy(player, power, storage);
        return storage;
    }

    /**
     * Moves the old shared list into the player's first inventory power.
     * Stacks that find no slot stay in the list and are tried again on the next login or opening.
     */
    private static void adoptLegacy(ServerPlayer player, Identifier power, Storage storage) {
        CompoundTag data = savedData(player);
        ListTag old = data.getList(LEGACY_KEY).orElseGet(ListTag::new);
        if (old.isEmpty() || !isFirstInventory(player, power)) return;
        ListTag left = storage.place(player, old);
        if (left.size() == old.size()) return;
        if (left.isEmpty()) data.remove(LEGACY_KEY);
        else data.put(LEGACY_KEY, left);
        save(player, power, storage);
    }

    /** The first by origin order. Powers granted at runtime have no order of their own, so those go by id. */
    private static boolean isFirstInventory(ServerPlayer player, Identifier power) {
        var data = player.getData(com.cyberday1.neoorigins.attachment.OriginAttachments.originData());
        Identifier first = null;
        for (PowerHolder<?> holder : com.cyberday1.neoorigins.service.ActiveOriginService.allPowers(player)) {
            if (!(holder.type() instanceof ExtraInventoryPower)) continue;
            if (com.cyberday1.neoorigins.service.ActiveOriginService.originGrants(data, holder.id())) {
                first = holder.id();
                break;
            }
            if (first == null || holder.id().compareTo(first) < 0) first = holder.id();
        }
        return first == null || first.equals(power);
    }

    /** Drop this power's contents on death if configured. Called from death event handler. */
    public static void onPlayerDeath(ServerPlayer player, Identifier power, Config config) {
        if (!config.dropOnDeath()) return;
        Storage storage = storage(player, power, config);
        for (int i = 0; i < storage.getContainerSize(); i++) {
            ItemStack stack = storage.getItem(i);
            if (stack.isEmpty()) continue;
            storage.setItem(i, ItemStack.EMPTY);
            com.cyberday1.neoorigins.util.ItemDrops.spawn(player, stack, true, false);
        }
        save(player, power, storage);
    }

    /** A new body starts without this data, so bring it along or a death would lose what no held power has open. */
    public static void onPlayerClone(ServerPlayer from, ServerPlayer to) {
        onPlayerSave(from);
        CompoundTag old = savedData(from);
        CompoundTag data = savedData(to);
        for (String key : new String[] {NBT_KEY, LEGACY_KEY, LOST_KEY}) {
            Tag saved = old.get(key);
            if (saved != null) data.put(key, saved.copy());
        }
        if (!data.isEmpty()) to.getPersistentData().put(NeoOrigins.MOD_ID, data);
    }

    /** Clean up on logout. */
    public static void onPlayerLogout(ServerPlayer player) {
        onPlayerSave(player);
        forget(player.getUUID());
    }

    /** Drops the open storages unsaved, so a login always reads that world's own data. */
    public static void forget(UUID player) {
        CONTAINERS.remove(player);
    }
}
