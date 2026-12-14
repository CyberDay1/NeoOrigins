package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.client.ClientResourceState;
import com.cyberday1.neoorigins.client.ResourceBarVisibility;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.network.payload.SyncResourcePayload;
import com.cyberday1.neoorigins.power.builtin.ResourcePower;
import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

/**
 * hud_render.inverted draws the fill as 1 - fill, as Apoli's PowerHudRenderer
 * does; visibility keeps reading the real value (Deano 12-13).
 */
class HudRenderInvertedTest {

    static final String TIME = "deanos_origins:time";
    static final String TIME_JSON = """
        { "type": "origins:resource", "min": 0, "max": 300, "start_value": 0,
          "hud_render": { "should_render": true,
            "sprite_location": "origins:textures/gui/community/huang/resource_bar_01.png",
            "bar_index": 4, "inverted": true } }""";

    private MockedStatic<PacketDistributor> packets;
    private MockedStatic<ContentTogglesConfig> toggles;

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
            .thenAnswer(inv -> null);
        toggles = mockStatic(ContentTogglesConfig.class);
        ResourceBarVisibility.reset();
    }

    @AfterEach
    void tearDown() {
        toggles.close();
        packets.close();
        CompatAttachments.clearResourceMeta();
        CompatAttachments.clearCooldownDurations();
        ClientResourceState.clear();
        ResourceBarVisibility.reset();
    }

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

    private static boolean metaInverted(String id, String body) {
        CompatCooldownBarTest.compile(id, body);
        return CompatAttachments.getResourceMeta(id).inverted();
    }

    @Test
    void theReportersBarReachesTheClientWithItsFillFlipped() {
        var cfg = CompatCooldownBarTest.compile(TIME, TIME_JSON);
        ServerPlayer sp = PlayerLifecycle.realPlayerHolding(TIME);
        cfg.onGranted().accept(sp);

        var empty = clientBar(sp, TIME);
        assertTrue(empty.inverted(), "inverted survives meta, sync entry and wire codec");
        assertEquals(0.0f, empty.fraction(), 1e-6f);
        assertEquals(1.0f, empty.drawnFraction(), 1e-6f, "value 0 draws a full bar");

        sp.getData(CompatAttachments.resourceState()).set(TIME, 75);
        var quarter = clientBar(sp, TIME);
        assertEquals(0.75f, quarter.drawnFraction(), 1e-6f);
        assertEquals(75, quarter.value(), "the readout keeps the real value");
    }

    @Test
    void aResourceBarIsNotInvertedUnlessAsked() {
        assertFalse(metaInverted(TIME, TIME_JSON.replace(", \"inverted\": true", "")));
        tearDown(); rig();
        assertFalse(metaInverted(TIME, TIME_JSON.replace("\"inverted\": true", "\"inverted\": false")));
    }

    @Test
    void anApoliCooldownBarFillsAsTheTimerRunsUnlessInverted() {
        // The value is the ticks left; Apoli draws time elapsed, so the drawn fill is flipped.
        assertTrue(metaInverted("testpack:t", "{\"type\": \"origins:cooldown\", \"cooldown\": 40, \"hud_render\": {}}"));
        tearDown(); rig();
        assertFalse(metaInverted("testpack:t", "{\"type\": \"origins:cooldown\", \"cooldown\": 40, \"hud_render\": {\"inverted\": true}}"));
        tearDown(); rig();
        assertFalse(metaInverted("testpack:t", "{\"type\": \"origins:cooldown\", \"cooldown\": 40}"),
            "no hud_render keeps the native draining bar");
    }

    @Test
    void neoOriginsCooldownDrainsAndInvertedFlipsIt() {
        assertFalse(metaInverted("testpack:t", "{\"type\": \"neoorigins:cooldown\", \"cooldown\": 40, \"hud_render\": {}}"));
        tearDown(); rig();
        assertTrue(metaInverted("testpack:t", "{\"type\": \"neoorigins:cooldown\", \"cooldown\": 40, \"hud_render\": {\"inverted\": true}}"));
    }

    @Test
    void aReadyCooldownStaysHiddenThoughItsDrawnFillIsFull() {
        String id = "testpack:t";
        var cfg = CompatCooldownBarTest.compile(id, "{\"type\": \"origins:cooldown\", \"cooldown\": 40, \"hud_render\": {}}");
        ServerPlayer sp = PlayerLifecycle.realPlayerHolding(id);
        cfg.onGranted().accept(sp);
        var ready = clientBar(sp, id);
        assertEquals(1.0f, ready.drawnFraction(), 1e-6f);
        assertFalse(ResourceBarVisibility.shouldDraw(id, ready.alwaysShow(), ready.fraction(), ready.cooldownReady()),
            "visibility reads the real value: 0 ticks left is ready");
    }

    @Test
    void anActiveCooldownBarKeepsInvertedInItsValueNotTheMeta() {
        assertFalse(metaInverted(CompatCooldownBarTest.TRIGGER,
            CompatCooldownBarTest.TRIGGER_JSON.replace("\"bar_index\": 1", "\"bar_index\": 1, \"inverted\": true")),
            "the stored value is already flipped; a second flip would undo it");
    }

    @Test
    void theNativeResourceReadsInverted() {
        var json = JsonParser.parseString("""
            { "type": "neoorigins:resource", "min": 0, "max": 10, "hud_render": { "inverted": true } }""");
        var cfg = ResourcePower.Config.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertTrue(cfg.inverted());
        var plain = ResourcePower.Config.CODEC.parse(JsonOps.INSTANCE,
            JsonParser.parseString("{ \"type\": \"neoorigins:resource\", \"hud_render\": {} }")).getOrThrow();
        assertFalse(plain.inverted());
    }
}
