package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.api.NeoOriginsAPI;
import com.cyberday1.neoorigins.api.power.CodePowerOptions;
import com.cyberday1.neoorigins.api.power.PowerDisplay;
import com.cyberday1.neoorigins.compat.CompatPower;
import com.cyberday1.neoorigins.compat.kubejs.KubeJSEventBridge;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.event.PlayerLifecycleEvents;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.event.PlayerLifecycleEvents;
import com.cyberday1.neoorigins.client.ClientPlayerPowers;
import com.cyberday1.neoorigins.network.payload.SyncPlayerPowersPayload;
import com.cyberday1.neoorigins.power.builtin.CobwebAffinityPower;
import com.cyberday1.neoorigins.power.builtin.EnhancedVisionPower;
import com.cyberday1.neoorigins.power.builtin.WalkOnFluidPower;
import com.cyberday1.neoorigins.power.builtin.WallClimbingPower;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.util.WallGrip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static com.cyberday1.neoorigins.network.ActivePowerSyncCapture.join;
import static com.cyberday1.neoorigins.network.ActivePowerSyncCapture.lastCaps;
import static com.cyberday1.neoorigins.network.ActivePowerSyncCapture.syncCount;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Client-read tags beyond the phasing set, behind a power_condition: a gate flip
 * reaches the client, a fast-flipping gate is throttled, and a movement tag still
 * resyncs at once inside the throttle window.
 */
class GatedClientTagResyncTest {

    private static final ResourceLocation WATER_WALK = ResourceLocation.fromNamespaceAndPath("testmod", "sneak_water_walk");
    private static final ResourceLocation NIGHT_EYES = ResourceLocation.fromNamespaceAndPath("testmod", "night_eyes");
    private static final ResourceLocation CLIMB = ResourceLocation.fromNamespaceAndPath("testmod", "gated_climb");
    private static final ResourceLocation WEB = ResourceLocation.fromNamespaceAndPath("testmod", "gated_web_climb");
    private static final ResourceLocation CLIMB_NO_HOLD = ResourceLocation.fromNamespaceAndPath("testmod", "climb_no_hold");
    private static final ResourceLocation HOLD = ResourceLocation.fromNamespaceAndPath("testmod", "gated_hold");
    private static final ResourceLocation SOURCE = ResourceLocation.fromNamespaceAndPath("testmod", "test");
    private static final AtomicInteger WATER_CHECKS = new AtomicInteger();
    private static final AtomicBoolean WATER_OPEN = new AtomicBoolean(true);
    private static final AtomicBoolean EYES_OPEN = new AtomicBoolean(true);
    private static final AtomicBoolean CLIMB_OPEN = new AtomicBoolean(true);
    private static final AtomicBoolean WEB_OPEN = new AtomicBoolean(true);
    private static final AtomicBoolean HOLD_OPEN = new AtomicBoolean(true);

    private static boolean loadedAdmin;
    private static boolean loadedToggles;

    @BeforeAll
    static void register() {
        RealDatapack.load();
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        loadedToggles = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
        NeoOriginsAPI.registerPower(WATER_WALK, new WalkOnFluidPower(), new WalkOnFluidPower.Config("water", ""),
            PowerDisplay.of(Component.literal("Water walk"), Component.literal("test")),
            CodePowerOptions.builder().condition(p -> {
                WATER_CHECKS.incrementAndGet();
                return WATER_OPEN.get();
            }).build());
        NeoOriginsAPI.registerPower(NIGHT_EYES, new EnhancedVisionPower(), new EnhancedVisionPower.Config(0.7F, ""),
            PowerDisplay.of(Component.literal("Night eyes"), Component.literal("test")),
            CodePowerOptions.builder().condition(p -> EYES_OPEN.get()).build());
        NeoOriginsAPI.registerPower(CLIMB, new WallClimbingPower(), new WallClimbingPower.Config(""),
            PowerDisplay.of(Component.literal("Climb"), Component.literal("test")),
            CodePowerOptions.builder().condition(p -> CLIMB_OPEN.get()).build());
        NeoOriginsAPI.registerPower(WEB, new CobwebAffinityPower(), new CobwebAffinityPower.Config(true, ""),
            PowerDisplay.of(Component.literal("Web climb"), Component.literal("test")),
            CodePowerOptions.builder().condition(p -> WEB_OPEN.get()).build());
        NeoOriginsAPI.registerPower(CLIMB_NO_HOLD, new WallClimbingPower(), new WallClimbingPower.Config(false, ""),
            PowerDisplay.of(Component.literal("Climb, no hold"), Component.literal("test")));
        NeoOriginsAPI.registerPower(HOLD, new WallClimbingPower(), new WallClimbingPower.Config(true, ""),
            PowerDisplay.of(Component.literal("Hold"), Component.literal("test")),
            CodePowerOptions.builder().condition(p -> HOLD_OPEN.get()).build());
    }

    @AfterAll
    static void unregister() {
        PowerDataManager.INSTANCE.unregisterCodePower(WATER_WALK);
        PowerDataManager.INSTANCE.unregisterCodePower(NIGHT_EYES);
        PowerDataManager.INSTANCE.unregisterCodePower(CLIMB);
        PowerDataManager.INSTANCE.unregisterCodePower(WEB);
        PowerDataManager.INSTANCE.unregisterCodePower(CLIMB_NO_HOLD);
        PowerDataManager.INSTANCE.unregisterCodePower(HOLD);
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
        if (loadedToggles) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
    }

    @BeforeEach
    void openEveryGate() {
        WATER_OPEN.set(true);
        EYES_OPEN.set(true);
        CLIMB_OPEN.set(true);
        WEB_OPEN.set(true);
        HOLD_OPEN.set(true);
    }

    @Test
    void legacyActionsStayInTheRosterAndAddonTagsRemainLive() {
        var action = ResourceLocation.fromNamespaceAndPath("testmod", "legacy_action");
        var addon = ResourceLocation.fromNamespaceAndPath("testmod", "addon_tags");
        var config = CompatPower.Config.builder().onTick(p -> {}).build();
        var display = PowerDisplay.of(Component.literal("Action"), Component.literal("test"));
        var enabled = new AtomicBoolean(false);
        var override = new CompatPower() {
            @Override public java.util.Set<String> capabilities(ServerPlayer player, Config config) {
                return enabled.get() ? java.util.Set.of("wall_climb") : java.util.Set.of();
            }
        };
        NeoOriginsAPI.registerPower(action, CompatPower.INSTANCE, config, display);
        try {
            NeoOriginsAPI.registerPower(addon, override, config, display);
            try {
                ServerPlayer player = join();
                NeoOriginsAPI.grantPower(player, action, SOURCE);
                NeoOriginsAPI.grantPower(player, addon, SOURCE);
                var initial = ActivePowerSyncCapture.syncs(player).getLast();
                assertEquals(Boolean.TRUE, initial.powers().get(action));
                assertEquals(Boolean.TRUE, initial.powers().get(addon));
                assertFalse(initial.capabilities().contains("wall_climb"));

                enabled.set(true);
                NeoOriginsNetwork.resyncIfPhaseGateFlipped(player);
                assertTrue(lastCaps(player).contains("wall_climb"));
                assertEquals(Boolean.TRUE, ActivePowerSyncCapture.syncs(player).getLast().powers().get(action));
                enabled.set(false);
                NeoOriginsNetwork.resyncIfPhaseGateFlipped(player);
                assertFalse(lastCaps(player).contains("wall_climb"));
            } finally {
                PowerDataManager.INSTANCE.unregisterCodePower(addon);
            }
        } finally {
            PowerDataManager.INSTANCE.unregisterCodePower(action);
        }
    }

    @Test
    void figuraClientQueriesDistinguishGrantToggleAndWaterCapability() {
        var player = join();
        var owner = player.getUUID();
        var stealth = ResourceLocation.parse("neoorigins:class_rogue_stealth");
        NeoOriginsAPI.grantPower(player, WATER_WALK, SOURCE);
        NeoOriginsAPI.grantPower(player, stealth, SOURCE);
        var data = player.getData(com.cyberday1.neoorigins.attachment.OriginAttachments.originData());
        try {
            for (boolean inWater : new boolean[] {true, false}) {
                WATER_OPEN.set(inWater);
                for (boolean enabled : new boolean[] {true, false}) {
                    data.setPowerToggledOff(stealth.toString(), !enabled);
                    var viewer = join();
                    PlayerLifecycleEvents.onStartTracking(new PlayerEvent.StartTracking(viewer, player));
                    var packet = ActivePowerSyncCapture.sent(viewer, SyncPlayerPowersPayload.class).getLast();
                    ClientPlayerPowers.set(packet.playerId(), packet.origins(), packet.powers(),
                        packet.capabilities(), packet.evolutionTier());
                    assertTrue(ClientPlayerPowers.isPowerActive(owner, WATER_WALK));
                    assertEquals(inWater, ClientPlayerPowers.hasCapability(owner, "walk_on_water"));
                    assertTrue(ClientPlayerPowers.hasPower(owner, stealth));
                    assertEquals(enabled, ClientPlayerPowers.isPowerActive(owner, stealth));
                }
            }
        } finally {
            ClientPlayerPowers.remove(owner);
        }
        assertFalse(ClientPlayerPowers.isPowerActive(owner, WATER_WALK));
    }

    @Test
    void trackingUsesOneLiveEvaluationOfAnAddonPower() {
        ServerPlayer tracked = join();
        ServerPlayer observer = join();
        NeoOriginsAPI.grantPower(tracked, WATER_WALK, SOURCE);
        WATER_CHECKS.set(0);
        PlayerLifecycleEvents.onStartTracking(new PlayerEvent.StartTracking(observer, tracked));
        assertEquals(1, WATER_CHECKS.get(), "all viewer packets share one evaluation");
        var packets = ActivePowerSyncCapture.sent(observer, SyncPlayerPowersPayload.class);
        assertEquals(1, packets.size());
        assertEquals(tracked.getUUID(), packets.getFirst().playerId());
        assertEquals(Boolean.TRUE, packets.getFirst().powers().get(WATER_WALK));
        assertTrue(packets.getFirst().capabilities().contains("walk_on_water"));

        // A later observer must see today's gate, even though membership hasn't changed.
        WATER_OPEN.set(false);
        ServerPlayer later = join();
        PlayerLifecycleEvents.onStartTracking(new PlayerEvent.StartTracking(later, tracked));
        var closed = ActivePowerSyncCapture.sent(later, SyncPlayerPowersPayload.class).getFirst();
        assertEquals(Boolean.TRUE, closed.powers().get(WATER_WALK));
        assertFalse(closed.capabilities().contains("walk_on_water"));
        assertEquals(2, WATER_CHECKS.get());
    }

    @Test
    void javaGrantAndRevokeBracketTheKubeTickEvenWhenTheWaterGateCloses() {
        var player = org.mockito.Mockito.spy(join());
        org.mockito.Mockito.doReturn(false).when(player).onClimbable();
        try (var bridge = org.mockito.Mockito.mockStatic(KubeJSEventBridge.class)) {
            bridge.when(KubeJSEventBridge::powerTickHasListeners).thenReturn(true);
            NeoOriginsAPI.grantPower(player, WATER_WALK, SOURCE);
            bridge.verify(() -> KubeJSEventBridge.firePowerGranted(player, WATER_WALK));
            var water = PowerDataManager.INSTANCE.getPower(WATER_WALK);
            assertTrue(water.isConditionSatisfied(player));
            WATER_OPEN.set(false);
            assertFalse(water.isConditionSatisfied(player));
            PlayerLifecycleEvents.onPlayerTick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Pre(player));
            bridge.verify(() -> KubeJSEventBridge.firePowerTick(player, WATER_WALK));
            bridge.verify(() -> KubeJSEventBridge.firePowerRevoked(player, WATER_WALK), org.mockito.Mockito.never());
            assertTrue(NeoOriginsAPI.revokePower(player, WATER_WALK, SOURCE));
            bridge.verify(() -> KubeJSEventBridge.firePowerRevoked(player, WATER_WALK));
            PlayerLifecycleEvents.onPlayerTick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Pre(player));
            bridge.verify(() -> KubeJSEventBridge.firePowerTick(player, WATER_WALK));
        }
    }

    @Test
    void idleChecksAndGateChangesKeepToggleStateSeparateFromConditions() {
        ServerPlayer sp = join();
        var stealth = ResourceLocation.fromNamespaceAndPath("neoorigins", "class_rogue_stealth");
        NeoOriginsAPI.grantPower(sp, WATER_WALK, SOURCE);
        NeoOriginsAPI.grantPower(sp, stealth, SOURCE);
        var data = sp.getData(com.cyberday1.neoorigins.attachment.OriginAttachments.originData());
        data.setPowerToggledOff(stealth.toString(), true);
        NeoOriginsNetwork.syncActivePowersToPlayer(sp);
        int before = syncCount(sp);
        WATER_CHECKS.set(0);
        for (int i = 0; i < 3; i++) {
            sp.tickCount++;
            NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        }
        assertEquals(before, syncCount(sp));
        assertEquals(3, WATER_CHECKS.get(), "addon gates stay live on quiet ticks");

        WATER_OPEN.set(false);
        sp.tickCount += 10;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertEquals(before + 1, syncCount(sp));
        var packet = ActivePowerSyncCapture.syncs(sp).getLast();
        assertEquals(Boolean.FALSE, packet.powers().get(stealth));
        assertEquals(Boolean.TRUE, packet.powers().get(WATER_WALK));
        assertFalse(packet.capabilities().contains("walk_on_water"));
        assertEquals(4, WATER_CHECKS.get());

        data.setPowerToggledOff(stealth.toString(), false);
        ServerPlayer observer = join();
        PlayerLifecycleEvents.onStartTracking(new PlayerEvent.StartTracking(observer, sp));
        var tracked = ActivePowerSyncCapture.sent(observer, SyncPlayerPowersPayload.class).getLast();
        assertEquals(Boolean.TRUE, tracked.powers().get(stealth));
        assertEquals(Boolean.FALSE, packet.powers().get(stealth), "earlier payload remains unchanged");
        assertEquals(5, WATER_CHECKS.get());
    }

    @Test
    void changedGateIsNotEvaluatedAgainWhenSendingTheUpdate() {
        ServerPlayer sp = join();
        NeoOriginsAPI.grantPower(sp, WATER_WALK, SOURCE);
        NeoOriginsNetwork.syncActivePowersToPlayer(sp);
        WATER_OPEN.set(false);
        WATER_CHECKS.set(0);
        int before = syncCount(sp);
        sp.tickCount = 100;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertEquals(before + 1, syncCount(sp));
        assertFalse(lastCaps(sp).contains("walk_on_water"));
        assertEquals(1, WATER_CHECKS.get());
    }

    @Test
    void walkOnWaterAndEnhancedVisionFollowTheirGates() {
        ServerPlayer sp = join();
        NeoOriginsAPI.grantPower(sp, WATER_WALK, SOURCE);
        NeoOriginsAPI.grantPower(sp, NIGHT_EYES, SOURCE);
        sp.tickCount = 0;
        NeoOriginsNetwork.syncActivePowersToPlayer(sp);
        assertTrue(lastCaps(sp).contains("walk_on_water"));
        assertTrue(lastCaps(sp).contains("enhanced_vision"));

        WATER_OPEN.set(false);
        int before = syncCount(sp);
        sp.tickCount = 100;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertEquals(before + 1, syncCount(sp), "the water gate shutting resyncs");
        assertFalse(lastCaps(sp).contains("walk_on_water"), "so the client stops walking on water");

        EYES_OPEN.set(false);
        sp.tickCount = 200;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertFalse(lastCaps(sp).contains("enhanced_vision"), "the vision gate shutting reaches the client");

        WATER_OPEN.set(true);
        EYES_OPEN.set(true);
        sp.tickCount = 300;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertTrue(lastCaps(sp).contains("walk_on_water"), "both gates reopening reach the client");
        assertTrue(lastCaps(sp).contains("enhanced_vision"));

        int settled = syncCount(sp);
        for (int t = 301; t < 400; t++) { sp.tickCount = t; NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp); }
        assertEquals(settled, syncCount(sp), "a gate that holds still sends nothing");

        NeoOriginsNetwork.clearPhaseGate(sp.getUUID());
    }

    @Test
    void aFastFlippingGateIsThrottledButAMovementTagIsNot() {
        ServerPlayer sp = join();
        NeoOriginsAPI.grantPower(sp, WATER_WALK, SOURCE);
        NeoOriginsAPI.grantPower(sp, CLIMB, SOURCE);
        sp.tickCount = 0;
        NeoOriginsNetwork.syncActivePowersToPlayer(sp);

        // Sneak, as a sneak-gated water walk would see it.
        WATER_OPEN.set(false);
        int base = syncCount(sp);
        sp.tickCount = 100;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertEquals(base + 1, syncCount(sp), "the first flip resyncs at once");

        // Unsneak on the next tick: inside the throttle window, so it waits.
        WATER_OPEN.set(true);
        sp.tickCount = 101;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertEquals(base + 1, syncCount(sp), "a flip inside the window waits");

        // wall_climb is client-predicted movement: it never waits.
        CLIMB_OPEN.set(false);
        sp.tickCount = 102;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertEquals(base + 2, syncCount(sp), "a movement tag resyncs inside the window");
        assertFalse(lastCaps(sp).contains("wall_climb"));
        assertTrue(lastCaps(sp).contains("walk_on_water"), "and the waiting flip rides along");

        // Sneak again: held back until the window from tick 102 has passed.
        WATER_OPEN.set(false);
        for (int t = 103; t < 102 + NeoOriginsNetwork.THROTTLED_RESYNC_TICKS; t++) {
            sp.tickCount = t;
            NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        }
        assertEquals(base + 2, syncCount(sp), "still inside the window");
        assertTrue(lastCaps(sp).contains("walk_on_water"));
        sp.tickCount = 102 + NeoOriginsNetwork.THROTTLED_RESYNC_TICKS;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertEquals(base + 3, syncCount(sp), "the waiting change lands once the window has passed");
        assertFalse(lastCaps(sp).contains("walk_on_water"));

        NeoOriginsNetwork.clearPhaseGate(sp.getUUID());
    }

    @Test
    void webClimbResyncsInsideTheWindow() {
        ServerPlayer sp = join();
        NeoOriginsAPI.grantPower(sp, WATER_WALK, SOURCE);
        NeoOriginsAPI.grantPower(sp, WEB, SOURCE);
        sp.tickCount = 0;
        NeoOriginsNetwork.syncActivePowersToPlayer(sp);
        assertTrue(lastCaps(sp).contains(CobwebAffinityPower.WEB_CLIMB));

        WATER_OPEN.set(false);
        int base = syncCount(sp);
        sp.tickCount = 100;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertEquals(base + 1, syncCount(sp), "the first flip opens the throttle window");

        // The client climbs webs from web_climb, so a stale copy rubber-bands like wall_climb.
        WEB_OPEN.set(false);
        sp.tickCount = 101;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertEquals(base + 2, syncCount(sp), "web_climb resyncs inside the window");
        assertFalse(lastCaps(sp).contains(CobwebAffinityPower.WEB_CLIMB));

        NeoOriginsNetwork.clearPhaseGate(sp.getUUID());
    }

    @Test
    void theHoldTagAloneResyncsInsideTheWindow() {
        ServerPlayer sp = join();
        NeoOriginsAPI.grantPower(sp, WATER_WALK, SOURCE);
        NeoOriginsAPI.grantPower(sp, CLIMB_NO_HOLD, SOURCE);
        NeoOriginsAPI.grantPower(sp, HOLD, SOURCE);
        sp.tickCount = 0;
        NeoOriginsNetwork.syncActivePowersToPlayer(sp);
        assertTrue(lastCaps(sp).contains(WallGrip.HOLD));

        WATER_OPEN.set(false);
        int base = syncCount(sp);
        sp.tickCount = 100;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertEquals(base + 1, syncCount(sp), "the first flip opens the throttle window");

        // wall_climb stays on from the other power, so only the hold tag flips.
        HOLD_OPEN.set(false);
        sp.tickCount = 101;
        NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp);
        assertEquals(base + 2, syncCount(sp), "the hold tag resyncs inside the window");
        assertFalse(lastCaps(sp).contains(WallGrip.HOLD));
        assertTrue(lastCaps(sp).contains("wall_climb"));

        NeoOriginsNetwork.clearPhaseGate(sp.getUUID());
    }
}
