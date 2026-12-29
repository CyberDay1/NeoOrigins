package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.client.ClientTemplateCache;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.service.CreatorAccess;
import com.cyberday1.neoorigins.service.OriginTemplates;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CreatorCatalogTest {
    @BeforeAll static void load() { RealDatapack.load(); }

    @Test
    void playerAndMobEditorsCanImportALoosePowerFromThisServerOnly() throws Exception {
        var manager = PowerDataManager.INSTANCE;
        var id = Identifier.parse("dedicated:server_only");
        var raw = manager.getClass().getDeclaredField("rawPowerJson");
        var all = manager.getClass().getDeclaredField("powers");
        var view = manager.getClass().getDeclaredField("allPowersView");
        for (var f : java.util.List.of(raw, all, view)) f.setAccessible(true);
        var oldRaw = raw.get(manager);
        var oldAll = all.get(manager);
        var oldView = view.get(manager);
        var body = new JsonObject();
        body.addProperty("type", "neoorigins:persistent_effect");
        body.addProperty("effect", "minecraft:luck");
        try {
            raw.set(manager, Map.of(id, body));
            all.set(manager, Map.of(id, manager.getAllPowers().values().iterator().next()));
            view.set(manager, null);
            for (boolean player : new boolean[] {true, false}) {
                var pages = OriginTemplates.creatorPages(player);
                pages.forEach(ClientTemplateCache::setFromJson);
                assertTrue(ClientTemplateCache.powerIds().contains(id.toString()));
                var copy = ClientTemplateCache.powerBody(id);
                assertEquals(body, copy);
                copy.remove("type");
                assertEquals(body, ClientTemplateCache.powerBody(id));
                ClientTemplateCache.setFromJson("{\"items\":[]}");
                assertNull(ClientTemplateCache.powerBody(id));
                pages.forEach(ClientTemplateCache::setFromJson);
                ClientTemplateCache.clear();
                assertTrue(ClientTemplateCache.powerIds().isEmpty());
            }
            // Two Unicode entries fit separately, but together exceed one packet in UTF-8.
            var second = Identifier.parse("dedicated:second");
            var holder = manager.getAllPowers().get(id);
            body.addProperty("description", "雪".repeat(185_000));
            raw.set(manager, Map.of(id, body, second, body));
            all.set(manager, Map.of(id, holder, second, holder));
            view.set(manager, null);
            var pages = OriginTemplates.creatorPages(false);
            assertEquals(2, pages.size());
            for (String page : pages) {
                assertTrue(page.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 1024 * 1024);
                ClientTemplateCache.setFromJson(page);
            }
            assertEquals(body, ClientTemplateCache.powerBody(id));
            assertEquals(body, ClientTemplateCache.powerBody(second));
            ClientTemplateCache.setFromJson("invalid");
            assertFalse(ClientTemplateCache.hasPowers());
        } finally {
            raw.set(manager, oldRaw);
            all.set(manager, oldAll);
            view.set(manager, oldView);
            ClientTemplateCache.clear();
        }
    }

    @Test
    void dedicatedCreativeIsDeniedVisiblyButIntegratedCreativeAndOperatorsCanOpen() {
        var server = mock(MinecraftServer.class, RETURNS_DEEP_STUBS);
        var player = spy(PlayerLifecycle.realPlayer(server));
        doReturn(true).when(player).isCreative();
        doReturn(net.minecraft.server.permissions.PermissionSet.NO_PERMISSIONS).when(player).permissions();
        when(server.isSingleplayer()).thenReturn(false);
        assertFalse(CreatorAccess.canUse(player));
        doNothing().when(player).sendOverlayMessage(any(Component.class));
        CreatorPayloadHandlers.openCreatorFor(player);
        CreatorPayloadHandlers.openMobCreatorFor(player);
        verify(player, times(2)).sendOverlayMessage(any(Component.class));
        when(server.isSingleplayer()).thenReturn(true);
        assertTrue(CreatorAccess.canUse(player));
        when(server.isSingleplayer()).thenReturn(false);
        doReturn(false).when(player).isCreative();
        doReturn(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER).when(player).permissions();
        assertTrue(CreatorAccess.canUse(player));
    }
}
