package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.client.ClientResourceState;
import com.cyberday1.neoorigins.client.ResourceBarVisibility;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.network.NeoOriginsNetwork;
import com.cyberday1.neoorigins.network.payload.SyncCooldownPayload;
import com.cyberday1.neoorigins.network.payload.SyncResourcePayload;
import com.cyberday1.neoorigins.network.payload.SyncResourceValuesPayload;
import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

/**
 * Compat cooldown bars (an active power's hud_render, and origins:cooldown)
 * as the client sees them: a value on every tick the cooldown moves, as
 * Apoli's client-side progress does; on screen only while cooling down; and
 * no second bar in the ability cluster for a power that draws its own
 * (Deano 12-10).
 */
class CompatCooldownBarTest {

    static final String TRIGGER = "deanos_origins:multi_stanced_trigger";
    static final String TIMER = "testpack:shot_timer";

    static final String TRIGGER_JSON = """
        { "type": "origins:active_self",
          "entity_action": { "type": "origins:set_resource", "resource": "deanos_origins:multi_stanced_toggle", "value": 1 },
          "cooldown": 60,
          "hud_render": { "should_render": true, "sprite_location": "origins:textures/gui/community/huang/resource_bar_02.png", "bar_index": 1 } }""";

    static final String TIMER_JSON = """
        { "type": "origins:cooldown", "cooldown": 40, "hud_render": { "bar_index": 2 } }""";

    private MockedStatic<PacketDistributor> packets;
    private MockedStatic<ContentTogglesConfig> toggles;
    private final List<CustomPacketPayload> sent = new ArrayList<>();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        LegacyPowerTypeAliases.bootstrap();
    }

    @BeforeEach
    void rig() {
        packets = mockStatic(PacketDistributor.class);
        packets.when(() -> PacketDistributor.sendToPlayer(any(ServerPlayer.class), any(CustomPacketPayload.class), any(CustomPacketPayload[].class)))
            .thenAnswer(inv -> { sent.add(inv.getArgument(1)); return null; });
        toggles = mockStatic(ContentTogglesConfig.class);
    }

    @AfterEach
    void tearDown() {
        toggles.close();
        packets.close();
        CompatAttachments.clearResourceMeta();
        CompatAttachments.clearCooldownDurations();
    }

    static CompatPower.Config compile(String id, String body) {
        JsonObject json = JsonParser.parseString(body).getAsJsonObject();
        OriginsFormatDetector.canonicalizePowerType(json);
        String type = OriginsFormatDetector.salvageLegacyPowerSpelling(json);
        var cfg = OriginsCompatPowerLoader.compileForTest(Identifier.parse(id), type, json);
        assertNotNull(cfg, id + " did not compile");
        return cfg;
    }

    /** Ticks the power and returns the bar value each tick's value packet carried (null = none sent). */
    private List<Integer> tickAndCollect(CompatPower.Config cfg, ServerPlayer sp, String key, int ticks) {
        List<Integer> seen = new ArrayList<>();
        for (int t = 0; t < ticks; t++) {
            sp.tickCount++;
            cfg.onTick().accept(sp);
            Integer v = null;
            for (var p : sent) {
                if (p instanceof SyncResourceValuesPayload vp && vp.values().containsKey(key)) v = vp.values().get(key);
            }
            seen.add(v);
            sent.clear();
        }
        return seen;
    }

    @Test
    void anActiveCooldownBarReachesTheClientOnEveryTickItChanges() {
        var cfg = compile(TRIGGER, TRIGGER_JSON);
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        sp.tickCount = 1;
        cfg.onGranted().accept(sp);
        cfg.onTick().accept(sp);          // settle: ready, value at max
        sent.clear();
        sp.getData(OriginAttachments.originData()).setCooldown(TRIGGER, sp.tickCount, 60);

        List<Integer> seen = tickAndCollect(cfg, sp, TRIGGER, 70);
        for (int t = 0; t < 60; t++) {
            assertEquals(t + 1, seen.get(t), "tick " + (t + 1) + " of the cooldown: " + seen);
        }
        for (int t = 60; t < 70; t++) {
            assertEquals(null, seen.get(t), "nothing moves once ready, so nothing is sent: " + seen);
        }
    }

    @Test
    void omittedCooldownHudKeepsImportedTimersOutOfPlayAndTheEditor() {
        for (String ns : List.of("origins", "apoli", "apace")) {
            String key = "testpack:" + ns + "_timer";
            var cfg = compile(key, """
                {"type":"%s:cooldown","cooldown":40}""".formatted(ns));
            var player = PlayerLifecycle.realPlayerHolding(key);
            cfg.onGranted().accept(player);
            assertEquals(40, CompatAttachments.cooldownDuration(key));
            var state = player.getData(CompatAttachments.resourceState());
            state.set(key, 3);
            cfg.onGranted().accept(player); // re-grant must preserve time remaining
            var previews = new java.util.HashMap<String, SyncResourcePayload.Entry>();
            assertFalse(CompatAttachments.fullSyncEntries(player, previews).containsKey(key), ns);
            assertFalse(previews.containsKey(key), ns);
            sent.clear();
            cfg.onTick().accept(player);
            assertEquals(2, state.get(key, -1));
            assertTrue(sent.isEmpty(), "an invisible countdown alone should not send a value packet");
            tickAndCollect(cfg, player, key, 2);
            assertEquals(0, state.get(key, -1));
        }
    }

    @Test
    void nativeCooldownWithoutHudAndExplicitImportedBarsStayVisible() {
        for (String body : List.of(
                """
                {"type":"neoorigins:cooldown","cooldown":40}""",
                """
                {"type":"origins:cooldown","cooldown":40,"hud_render":{}}""",
                """
                {"type":"apoli:cooldown","cooldown":40,"hud_render":{"should_render":true}}""")) {
            var cfg = compile(TIMER, body);
            var player = PlayerLifecycle.realPlayerHolding(TIMER);
            cfg.onGranted().accept(player);
            player.getData(CompatAttachments.resourceState()).set(TIMER, 3);
            assertTrue(CompatAttachments.fullSyncEntries(player).containsKey(TIMER), body);
            assertEquals(List.of(2, 1, 0), tickAndCollect(cfg, player, TIMER, 3));
        }
    }

    @Test
    void anOriginsCooldownBarReachesTheClientOnEveryTickItChanges() {
        var cfg = compile(TIMER, TIMER_JSON);
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        cfg.onGranted().accept(sp);
        cfg.onTick().accept(sp);
        sent.clear();
        sp.getData(CompatAttachments.resourceState()).set(TIMER, 40);   // what trigger_cooldown arms

        List<Integer> seen = tickAndCollect(cfg, sp, TIMER, 45);
        for (int t = 0; t < 40; t++) {
            assertEquals(39 - t, seen.get(t), "tick " + (t + 1) + " of the countdown: " + seen);
        }
        for (int t = 40; t < 45; t++) {
            assertEquals(null, seen.get(t), seen.toString());
        }
    }

    // ---- one bar per power: the cluster stays out of a power with its own bar ----

    static final String PLAIN = "testpack:plain_blink";
    static final String PLAIN_JSON = """
        { "type": "origins:active_self", "entity_action": { "type": "origins:heal", "amount": 1 }, "cooldown": 60 }""";
    static final String HIDDEN = "testpack:hidden_bar_blink";
    static final String HIDDEN_JSON = """
        { "type": "origins:active_self", "entity_action": { "type": "origins:heal", "amount": 1 }, "cooldown": 60,
          "hud_render": { "should_render": false } }""";

    private static PowerHolder<?> holder(String id, CompatPower.Config cfg) {
        return new PowerHolder<>(Identifier.parse(id), CompatPower.INSTANCE, cfg,
            Component.literal(id), Component.empty());
    }

    /**
     * On 26.x the cluster sync finds a compat power's cooldown key by looking its
     * holder up in PowerDataManager's datapack map (1.21.1 reads holder.id()), so
     * the holders must be loaded there. Swaps the map in; close() restores it.
     */
    @SuppressWarnings("unchecked")
    private static AutoCloseable datapackPowers(List<PowerHolder<?>> holders) throws ReflectiveOperationException {
        var field = com.cyberday1.neoorigins.data.PowerDataManager.class.getDeclaredField("powers");
        field.setAccessible(true);
        var mgr = com.cyberday1.neoorigins.data.PowerDataManager.INSTANCE;
        var previous = (java.util.Map<net.minecraft.resources.Identifier, PowerHolder<?>>) field.get(mgr);
        var map = new java.util.HashMap<net.minecraft.resources.Identifier, PowerHolder<?>>(previous);
        for (PowerHolder<?> h : holders) map.put(h.id(), h);
        field.set(mgr, map);
        return () -> field.set(mgr, previous);
    }

    /** Slots of the cluster cooldowns sent when each power starts its cooldown. */
    private List<Integer> clusterCooldownsFor(ServerPlayer sp, String powerId) {
        sent.clear();
        sp.getData(OriginAttachments.originData()).setCooldown(powerId, sp.tickCount, 60);
        NeoOriginsNetwork.syncCooldownForPower(sp, powerId, 60);
        List<Integer> slots = new ArrayList<>();
        for (var p : sent) if (p instanceof SyncCooldownPayload c) slots.add(c.slot());
        return slots;
    }

    @Test
    void aPowerWithItsOwnBarSendsNoClusterCooldown() throws Exception {
        var withBar = compile(TRIGGER, TRIGGER_JSON);
        var plain = compile(PLAIN, PLAIN_JSON);
        var hidden = compile(HIDDEN, HIDDEN_JSON);
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        var holders = List.<PowerHolder<?>>of(holder(TRIGGER, withBar), holder(PLAIN, plain), holder(HIDDEN, hidden));
        try (var active = mockStatic(ActiveOriginService.class, CALLS_REAL_METHODS);
             var loaded = datapackPowers(holders)) {
            active.when(() -> ActiveOriginService.activePowers(sp)).thenReturn(holders);
            active.when(() -> ActiveOriginService.activeClassPowers(sp)).thenReturn(List.of());

            assertEquals(List.of(), clusterCooldownsFor(sp, TRIGGER), "the hud_render bar is the only bar");
            assertEquals(List.of(1), clusterCooldownsFor(sp, PLAIN), "no bar of its own: the cluster cell shows it");
            assertEquals(List.of(2), clusterCooldownsFor(sp, HIDDEN), "should_render false draws no bar, so the cluster does");
        }
    }

    // ---- shown only while cooling down ----

    /** The bar as the client holds it after a full sync, through the wire codec. */
    private static ClientResourceState.ResourceEntry clientBar(ServerPlayer sp, String key) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        SyncResourcePayload.STREAM_CODEC.encode(buf, new SyncResourcePayload(CompatAttachments.fullSyncEntries(sp)));
        ClientResourceState.clear();
        ClientResourceState.apply(SyncResourcePayload.STREAM_CODEC.decode(buf).resources());
        var bar = ClientResourceState.getResources().get(key);
        assertNotNull(bar, key + " reached the client");
        return bar;
    }

    private static boolean drawn(String key, ClientResourceState.ResourceEntry bar) {
        return ResourceBarVisibility.shouldDraw(key, bar.alwaysShow(), bar.fraction(), bar.cooldownReady());
    }

    @Test
    void anActiveCooldownBarIsHiddenWhenReadyAndShownWhileCooling() {
        var cfg = compile(TRIGGER, TRIGGER_JSON);
        ServerPlayer sp = PlayerLifecycle.realPlayerHolding(TRIGGER);
        sp.tickCount = 1;
        cfg.onGranted().accept(sp);

        var ready = clientBar(sp, TRIGGER);
        assertEquals(ResourceBarVisibility.READY_AT_MAX, ready.cooldownReady());
        assertFalse(drawn(TRIGGER, ready), "ready from login: no bar, even though it was never used");

        sp.getData(OriginAttachments.originData()).setCooldown(TRIGGER, sp.tickCount, 60);
        sp.tickCount += 10;
        cfg.onTick().accept(sp);
        assertTrue(drawn(TRIGGER, clientBar(sp, TRIGGER)), "cooling down: the bar shows");

        sp.tickCount += 60;
        cfg.onTick().accept(sp);
        assertFalse(drawn(TRIGGER, clientBar(sp, TRIGGER)), "ready again: hidden again");
    }

    @Test
    void anOriginsCooldownBarIsHiddenWhenReadyAndShownWhileCounting() {
        var cfg = compile(TIMER, TIMER_JSON);
        ServerPlayer sp = PlayerLifecycle.realPlayerHolding(TIMER);
        cfg.onGranted().accept(sp);

        var ready = clientBar(sp, TIMER);
        assertEquals(ResourceBarVisibility.READY_AT_MIN, ready.cooldownReady());
        assertFalse(drawn(TIMER, ready), "0 is ready: no bar");

        sp.getData(CompatAttachments.resourceState()).set(TIMER, 40);
        cfg.onTick().accept(sp);
        assertTrue(drawn(TIMER, clientBar(sp, TIMER)), "counting down: the bar shows");
    }

    @Test
    void anInvertedActiveBarIsReadyWhenEmpty() {
        compile(TRIGGER, TRIGGER_JSON.replace("\"bar_index\": 1", "\"bar_index\": 1, \"inverted\": true"));
        assertEquals(ResourceBarVisibility.READY_AT_MIN, CompatAttachments.getResourceMeta(TRIGGER).cooldownReady());
    }
}
