package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.api.NeoOriginsAPI;
import com.cyberday1.neoorigins.service.PowerGrantService;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Apoli item powers from imported give commands and loot functions. Each slot owns its own grants. */
public final class LegacyStackPowers {
    private LegacyStackPowers() {}

    record Entry(String slot, Identifier power) {
        private static Codec<Entry> codec(String slotKey, String powerKey) {
            return RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf(slotKey).forGetter(Entry::slot),
                Identifier.CODEC.fieldOf(powerKey).forGetter(Entry::power)
            ).apply(i, Entry::new));
        }
    }

    static final Codec<List<Entry>> CODEC = Codec.withAlternative(
        Entry.codec("slot", "power").listOf(),
        Entry.codec("Slot", "Power").listOf().fieldOf("powers").codec());
    private static final DataComponentType<List<Entry>> POWERS =
        DataComponentType.<List<Entry>>builder().persistent(CODEC).build();

    public static void register(IEventBus bus) {
        var components = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, "neoorigins");
        components.register("stack_powers", () -> POWERS);
        components.register(bus);
        var functions = DeferredRegister.create(Registries.LOOT_FUNCTION_TYPE, "neoorigins");
        functions.register("add_power", () -> AddPower.MAP_CODEC);
        functions.register(bus);
        NeoForge.EVENT_BUS.addListener(LegacyStackPowers::changed);
        NeoForge.EVENT_BUS.addListener(LegacyStackPowers::login);
        NeoForge.EVENT_BUS.addListener(LegacyStackPowers::respawn);
    }

    /** A modifier may add several powers to the same item, including the same power in both hands. */
    static final class AddPower extends LootItemConditionalFunction {
        static final MapCodec<AddPower> MAP_CODEC =
            RecordCodecBuilder.mapCodec(i -> commonFields(i).and(i.group(
                EquipmentSlot.CODEC.fieldOf("slot").forGetter(f -> f.slot),
                Identifier.CODEC.fieldOf("power").forGetter(f -> f.power)
            )).apply(i, AddPower::new));

        private final EquipmentSlot slot;
        private final Identifier power;

        private AddPower(Optional<Holder<LootItemCondition>> condition, EquipmentSlot slot, Identifier power) {
            super(condition);
            this.slot = slot;
            this.power = power;
        }

        @Override public MapCodec<AddPower> codec() { return MAP_CODEC; }

        // Neither field refers to other loot data.
        @Override protected void validateCustom(net.minecraft.world.level.storage.loot.ValidationContext context) {}

        @Override protected ItemStack run(ItemStack stack, LootContext context) {
            var entry = new Entry(slot.getName(), power);
            var current = entries(stack);
            if (!current.contains(entry)) {
                var next = new ArrayList<>(current);
                next.add(entry);
                stack.set(POWERS, List.copyOf(next));
            }
            return stack;
        }
    }

    static List<Entry> entries(ItemStack stack) {
        return stack.getOrDefault(POWERS, List.of());
    }

    public static boolean has(ItemStack stack, Identifier power) {
        for (var entry : entries(stack)) if (entry.power().equals(power)) return true;
        return false;
    }

    private static void changed(LivingEquipmentChangeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && (event.getFrom().has(POWERS) || event.getTo().has(POWERS))) {
            update(player, event.getSlot(), event.getTo());
        }
    }

    private static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) refresh(player);
    }

    private static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) refresh(player);
    }

    private static void refresh(ServerPlayer player) {
        for (var slot : EquipmentSlot.values()) {
            if (slot.getName().equals("body") || slot.getName().equals("saddle")) continue;
            update(player, slot, player.getItemBySlot(slot));
        }
    }

    static Set<Identifier> matching(List<Entry> entries, String slot) {
        Set<Identifier> grants = new LinkedHashSet<>();
        for (var entry : entries) {
            if (entry.slot().equals(slot)) grants.add(entry.power());
        }
        return grants;
    }

    private static void update(ServerPlayer player, EquipmentSlot slot, ItemStack stack) {
        String name = slot.getName();
        var source = Identifier.fromNamespaceAndPath("neoorigins", "equipped/" + name);
        var previous = PowerGrantService.granted(player, source);
        var entries = entries(stack);
        if (entries.isEmpty() && previous.isEmpty()) return;
        var next = matching(entries, name);
        for (var power : previous) {
            if (!next.contains(power)) NeoOriginsAPI.revokePower(player, power, source);
        }
        for (var power : next) {
            if (!previous.contains(power)) NeoOriginsAPI.grantPower(player, power, source);
        }
    }
}
