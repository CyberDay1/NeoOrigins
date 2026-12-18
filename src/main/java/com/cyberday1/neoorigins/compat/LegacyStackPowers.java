package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.api.NeoOriginsAPI;
import com.cyberday1.neoorigins.service.PowerGrantService;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Apoli item powers from imported give commands. Every equipment slot owns only its own grants. */
public final class LegacyStackPowers {
    private LegacyStackPowers() {}

    record Entry(String slot, ResourceLocation power) {
        private static Codec<Entry> codec(String slotKey, String powerKey) {
            return RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf(slotKey).forGetter(Entry::slot),
                ResourceLocation.CODEC.fieldOf(powerKey).forGetter(Entry::power)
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
        NeoForge.EVENT_BUS.addListener(LegacyStackPowers::changed);
        NeoForge.EVENT_BUS.addListener(LegacyStackPowers::login);
        NeoForge.EVENT_BUS.addListener(LegacyStackPowers::respawn);
    }

    public static boolean has(ItemStack stack, ResourceLocation power) {
        var entries = stack.get(POWERS);
        if (entries != null) {
            for (var entry : entries) if (entry.power().equals(power)) return true;
        }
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

    static Set<ResourceLocation> matching(List<Entry> entries, String slot) {
        Set<ResourceLocation> grants = new LinkedHashSet<>();
        for (var entry : entries) {
            if (entry.slot().equals(slot)) grants.add(entry.power());
        }
        return grants;
    }

    private static void update(ServerPlayer player, EquipmentSlot slot, ItemStack stack) {
        String name = slot.getName();
        var source = ResourceLocation.fromNamespaceAndPath("neoorigins", "equipped/" + name);
        var previous = PowerGrantService.granted(player, source);
        var entries = stack.get(POWERS);
        if (entries == null && previous.isEmpty()) return;
        var next = entries == null ? Set.<ResourceLocation>of() : matching(entries, name);
        for (var power : previous) {
            if (!next.contains(power)) NeoOriginsAPI.revokePower(player, power, source);
        }
        for (var power : next) {
            if (!previous.contains(power)) NeoOriginsAPI.grantPower(player, power, source);
        }
    }
}
