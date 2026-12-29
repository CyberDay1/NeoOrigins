package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.network.payload.SyncAbilitySlotsPayload;
import com.cyberday1.neoorigins.network.payload.SyncActivePowersPayload;
import com.cyberday1.neoorigins.network.payload.SyncElytraFlightPayload;
import com.cyberday1.neoorigins.network.payload.SyncFoodNutritionPayload;
import com.cyberday1.neoorigins.network.payload.SyncInvisibilityArmorPayload;
import com.cyberday1.neoorigins.network.payload.SyncPlayerMorphPayload;
import com.cyberday1.neoorigins.network.payload.SyncNightVisionPayload;
import com.cyberday1.neoorigins.network.payload.SyncOriginsPayload;
import com.cyberday1.neoorigins.network.payload.SyncPlayerPowersPayload;
import com.cyberday1.neoorigins.network.payload.SyncResourcePayload;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.RealDatapack;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.cyberday1.neoorigins.network.ActivePowerSyncCapture.join;
import static com.cyberday1.neoorigins.network.ActivePowerSyncCapture.sent;
import static com.cyberday1.neoorigins.network.ActivePowerSyncCapture.syncCount;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.clearInvocations;

/** Contract at the public send methods, independent of how the network code is split. */
class NetworkSyncContractTest {
    private static boolean loadedAdmin;
    private static boolean loadedToggles;

    @BeforeAll
    static void load() {
        RealDatapack.load();
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        loadedToggles = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
    }

    @AfterAll
    static void unload() {
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
        if (loadedToggles) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
    }

    private static List<Class<?>> packets(ServerPlayer player) {
        return sent(player, CustomPacketPayload.class).stream().<Class<?>>map(Object::getClass).toList();
    }

    @Test
    void originResetPrecedesHudRestoreAndPowerRoster() {
        ServerPlayer player = join();
        try {
            clearInvocations(player.connection);
            NeoOriginsNetwork.syncOriginsOnlyToPlayer(player);
            assertEquals(List.of(SyncOriginsPayload.class, SyncResourcePayload.class), packets(player));

            clearInvocations(player.connection);
            NeoOriginsNetwork.syncToPlayer(player);
            // Tracking broadcasts are routed through the level, separate from direct owner sends.
            assertEquals(List.of(SyncOriginsPayload.class, SyncResourcePayload.class,
                SyncActivePowersPayload.class, SyncAbilitySlotsPayload.class,
                SyncFoodNutritionPayload.class, SyncNightVisionPayload.class), packets(player));
        } finally {
            NeoOriginsNetwork.clearPhaseGate(player.getUUID());
        }
    }

    @Test
    void trackingSendsExplicitCosmeticResetsWithoutConsumingTheOwnersFirstSync() {
        ServerPlayer owner = join();
        ServerPlayer viewer = join();
        try {
            NeoOriginsNetwork.clearPhaseGate(owner.getUUID());
            clearInvocations(owner.connection, viewer.connection);
            NeoOriginsNetwork.sendTrackingStateTo(viewer, owner);
            assertEmptyAppearance(viewer, owner);
            assertEquals(owner.getUUID(), sent(viewer, SyncPlayerPowersPayload.class).getFirst().playerId());
            assertEquals(0, syncCount(owner));
            NeoOriginsNetwork.resyncIfPhaseGateFlipped(owner);
            assertEquals(1, syncCount(owner));
        } finally {
            NeoOriginsNetwork.clearPhaseGate(owner.getUUID());
            NeoOriginsNetwork.clearPhaseGate(viewer.getUUID());
        }
    }

    @Test
    void clearingOneSessionResendsOnlyThatPlayersState() {
        ServerPlayer first = join();
        ServerPlayer second = join();
        try {
            NeoOriginsNetwork.syncActivePowersToPlayer(first);
            NeoOriginsNetwork.syncActivePowersToPlayer(second);
            clearInvocations(first.connection, second.connection);
            NeoOriginsNetwork.clearPhaseGate(first.getUUID());
            NeoOriginsNetwork.clearPhaseGate(first.getUUID());
            for (int tick = 0; tick < 10; tick++) {
                first.tickCount = second.tickCount = tick;
                NeoOriginsNetwork.resyncIfPhaseGateFlipped(first);
                NeoOriginsNetwork.resyncIfPhaseGateFlipped(second);
            }
            assertEquals(1, syncCount(first));
            assertEquals(0, syncCount(second));
        } finally {
            NeoOriginsNetwork.clearPhaseGate(first.getUUID());
            NeoOriginsNetwork.clearPhaseGate(second.getUUID());
        }
    }

    private static void assertEmptyAppearance(ServerPlayer viewer, ServerPlayer owner) {
        assertEquals(List.of(SyncPlayerMorphPayload.class, SyncInvisibilityArmorPayload.class,
            SyncElytraFlightPayload.class, SyncPlayerPowersPayload.class), packets(viewer));
        assertEquals(new SyncPlayerMorphPayload(owner.getId(), java.util.Optional.empty()),
            sent(viewer, SyncPlayerMorphPayload.class).getFirst());
        assertEquals(new SyncInvisibilityArmorPayload(owner.getId(), false),
            sent(viewer, SyncInvisibilityArmorPayload.class).getFirst());
        assertEquals(new SyncElytraFlightPayload(owner.getId(), false, false, ""),
            sent(viewer, SyncElytraFlightPayload.class).getFirst());
    }

    @Test
    void eachReturningViewerGetsFreshEquipmentAndMorphStateIndependently() {
        var tracked = join();
        var a = join();
        var b = join();
        for (var viewer : List.of(a, b)) {
            var other = viewer == a ? b : a;
            clearInvocations(viewer.connection, other.connection);
            com.cyberday1.neoorigins.event.PlayerLifecycleEvents.onStopTracking(
                new net.neoforged.neoforge.event.entity.player.PlayerEvent.StopTracking(viewer, tracked));
            clearInvocations(viewer.connection);
            com.cyberday1.neoorigins.event.PlayerLifecycleEvents.onStartTracking(
                new net.neoforged.neoforge.event.entity.player.PlayerEvent.StartTracking(viewer, tracked));
            assertEmptyAppearance(viewer, tracked);
            assertEquals(List.of(), packets(other));
        }
    }
}
