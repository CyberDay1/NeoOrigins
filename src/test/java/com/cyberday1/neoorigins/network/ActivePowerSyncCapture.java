package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.data.OriginClaimsData;
import com.cyberday1.neoorigins.network.payload.SyncActivePowersPayload;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;

/** A joined player on a mocked connection, and the active-powers syncs sent to it. */
final class ActivePowerSyncCapture {

    private ActivePowerSyncCapture() {}

    static ServerPlayer join() {
        MinecraftServer server = Mockito.mock(MinecraftServer.class,
            Mockito.withSettings().defaultAnswer(ActivePowerSyncCapture::deepUnlessEntityArg));
        var playerList = Mockito.mock(net.minecraft.server.players.PlayerList.class,
            Mockito.withSettings().defaultAnswer(ActivePowerSyncCapture::deepUnlessEntityArg));
        Mockito.when(server.getPlayerList()).thenReturn(playerList);
        ServerLevel overworld = Mockito.mock(ServerLevel.class);
        SavedDataStorage storage = Mockito.mock(SavedDataStorage.class);
        Mockito.when(server.overworld()).thenReturn(overworld);
        Mockito.when(overworld.getDataStorage()).thenReturn(storage);
        Mockito.doReturn(new OriginClaimsData()).when(storage).computeIfAbsent(Mockito.any());
        Mockito.when(server.getPlayerList().getPlayers()).thenReturn(List.of());
        ServerPlayer sp = PlayerLifecycle.realPlayer(server);
        sp.connection = Mockito.mock(ServerGamePacketListenerImpl.class);
        sp.setId(1);
        return sp;
    }

    /**
     * Deep stubs, except for a call that takes an entity: 26.2+ Entity.equals() throws
     * before the level has assigned an ID (same rig as PowerGrantServiceTest).
     */
    private static Object deepUnlessEntityArg(org.mockito.invocation.InvocationOnMock inv) throws Throwable {
        for (Object arg : inv.getArguments()) {
            if (arg instanceof net.minecraft.world.entity.Entity) {
                Class<?> type = inv.getMethod().getReturnType();
                if (type.isPrimitive() || type == String.class) return Mockito.RETURNS_DEFAULTS.answer(inv);
                return Mockito.mock(type, Mockito.RETURNS_DEEP_STUBS);
            }
        }
        return Mockito.RETURNS_DEEP_STUBS.answer(inv);
    }

    static List<SyncActivePowersPayload> syncs(ServerPlayer sp) {
        return sent(sp, SyncActivePowersPayload.class);
    }

    static <T> List<T> sent(ServerPlayer sp, Class<T> type) {
        List<T> out = new ArrayList<>();
        for (var inv : Mockito.mockingDetails(sp.connection).getInvocations()) {
            if (!inv.getMethod().getName().equals("send")) continue;
            for (Object arg : inv.getArguments()) {
                Object p = arg instanceof ClientboundCustomPayloadPacket c ? c.payload() : arg;
                if (type.isInstance(p)) out.add(type.cast(p));
            }
        }
        return out;
    }

    static int syncCount(ServerPlayer sp) {
        return syncs(sp).size();
    }

    /** The capability set the client holds: the one in the last sync sent. */
    static Set<String> lastCaps(ServerPlayer sp) {
        List<SyncActivePowersPayload> all = syncs(sp);
        assertFalse(all.isEmpty(), "no SyncActivePowersPayload captured at all");
        return all.get(all.size() - 1).capabilities();
    }
}
