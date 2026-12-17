package com.cyberday1.neoorigins.compat.jade;

import com.cyberday1.neoorigins.NeoOrigins;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.DefaultDataComponentsBoundEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;

/** Bridge the consecutive tag and component events in a server reload for older Jade builds. */
@EventBusSubscriber(modid = NeoOrigins.MOD_ID)
public final class JadeLootLookup {
    private static final ThreadLocal<HolderLookup.Provider> CURRENT = new ThreadLocal<>();

    private JadeLootLookup() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTags(TagsUpdatedEvent.ServerDataLoad event) {
        if (ModList.get().isLoaded("jade")) {
            CURRENT.set(event.getServerResources().fullRegistries().lookup());
        }
    }

    public static HolderLookup.Provider forCollector(HolderLookup.Provider supplied, boolean clientPacket) {
        if (supplied.lookup(Registries.LOOT_TABLE).isPresent()) return supplied;
        // The client receives Jade's server list in the handshake. It has no local tables to scan.
        if (clientPacket) return null;
        var current = CURRENT.get();
        return current != null ? current : supplied;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterComponents(DefaultDataComponentsBoundEvent event) {
        CURRENT.remove();
    }
}
