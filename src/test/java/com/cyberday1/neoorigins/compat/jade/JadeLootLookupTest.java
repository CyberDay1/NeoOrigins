package com.cyberday1.neoorigins.compat.jade;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JadeLootLookupTest {
    @Test
    void substitutesOnlyDuringServerReloadAndPreservesValidLookups() {
        var supplied = mock(HolderLookup.Provider.class);
        var valid = mock(HolderLookup.Provider.class);
        doReturn(Optional.of(mock(HolderLookup.RegistryLookup.class))).when(valid).lookup(Registries.LOOT_TABLE);
        var event = mock(TagsUpdatedEvent.ServerDataLoad.class, RETURNS_DEEP_STUBS);
        var current = event.getServerResources().fullRegistries().lookup();
        var mods = mock(ModList.class);
        when(mods.isLoaded("jade")).thenReturn(true);
        try (var modList = mockStatic(ModList.class)) {
            modList.when(ModList::get).thenReturn(mods);
            JadeLootLookup.onTags(event);
            assertSame(current, JadeLootLookup.forCollector(supplied, false));
            assertSame(valid, JadeLootLookup.forCollector(valid, false));
            assertSame(valid, JadeLootLookup.forCollector(valid, true));
            assertNull(JadeLootLookup.forCollector(supplied, true));
        } finally {
            JadeLootLookup.afterComponents(null);
        }
        assertSame(supplied, JadeLootLookup.forCollector(supplied, false));
    }
}
