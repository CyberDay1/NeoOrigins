package com.cyberday1.neoorigins.event;

import com.cyberday1.neoorigins.attachment.EntityAttachments;
import com.cyberday1.neoorigins.attachment.MobOriginData;
import com.cyberday1.neoorigins.client.ClientMobOriginCache;
import com.cyberday1.neoorigins.network.payload.SyncMobOriginPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MobOriginTrackingTest {
    private static final ResourceLocation ORIGIN = ResourceLocation.parse("test:sea_cow");

    @Test
    void newObserverReceivesOnlyAssignedNonPlayerOrigins() {
        var observer = mock(ServerPlayer.class);
        var mob = mock(Mob.class);
        var type = EntityAttachments.mobOriginData();
        var data = new MobOriginData();
        when(mob.getId()).thenReturn(42);
        when(mob.getData(type)).thenReturn(data);
        var tracking = new PlayerEvent.StartTracking(observer, mob);
        try (var packets = mockStatic(PacketDistributor.class)) {
            MobOriginEventHandler.onStartTracking(new PlayerEvent.StartTracking(observer, mock(ServerPlayer.class)));
            MobOriginEventHandler.onStartTracking(tracking);
            verify(mob, never()).getData(type);
            when(mob.hasData(type)).thenReturn(true);
            MobOriginEventHandler.onStartTracking(tracking);
            packets.verifyNoInteractions();
            data.setOriginId(ORIGIN);
            MobOriginEventHandler.onStartTracking(tracking);
            packets.verify(() -> PacketDistributor.sendToPlayer(observer, new SyncMobOriginPayload(42, Optional.of(ORIGIN))));
            packets.verifyNoMoreInteractions();
        }
    }

    @Test
    void clientDropsRemovedEntitiesAndSessionState() {
        try {
            ClientMobOriginCache.set(42, Optional.of(ORIGIN));
            ClientMobOriginCache.set(43, Optional.of(ORIGIN));
            ClientMobOriginCache.remove(42);
            assertNull(ClientMobOriginCache.get(42));
            assertEquals(ORIGIN, ClientMobOriginCache.get(43));
            ClientMobOriginCache.set(43, Optional.empty());
            assertNull(ClientMobOriginCache.get(43));
            ClientMobOriginCache.set(43, Optional.of(ORIGIN));
        } finally {
            ClientMobOriginCache.clear();
        }
        assertNull(ClientMobOriginCache.get(43));
    }
}
