package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.client.ClientResourceState;
import com.cyberday1.neoorigins.client.NeoOriginsClientConfig;
import com.cyberday1.neoorigins.client.ResourceBarVisibility;
import com.cyberday1.neoorigins.client.ResourceHudOverlay;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import net.minecraft.SharedConstants;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

/**
 * Apoli-format {@code origins:resource} bars: one with a hud_render block is
 * drawn at any value, full and spent included, as Apoli draws it, and reads
 * that block's label and color as origins:cooldown does since #161 (Deano 12-10).
 */
class CompatResourceBarTest {

    static final String MAIN = "deanos_origins:brilliance_main";
    static final String MAIN_JSON = """
        { "type": "origins:resource", "min": 0, "max": 250, "start_value": 250,
          "hud_render": { "should_render": true, "label": "", "sprite_location": "origins:textures/gui/community/huang/resource_bar_01.png", "bar_index": 14 } }""";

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
        ResourceBarVisibility.reset();
    }

    /** The bar a full sync sends for {@code body}, granted to a fresh player; null if none. */
    static com.cyberday1.neoorigins.network.payload.SyncResourcePayload.Entry grantAndSync(String id, String body) {
        var cfg = CompatCooldownBarTest.compile(id, body);
        ServerPlayer sp = PlayerLifecycle.realPlayerHolding(id);
        cfg.onGranted().accept(sp);
        return CompatAttachments.fullSyncEntries(sp).get(id);
    }

    private static boolean drawnFullAfterSpend(String key, com.cyberday1.neoorigins.network.payload.SyncResourcePayload.Entry e) {
        ResourceBarVisibility.observe(key, 0.5f);   // spent once
        return ResourceBarVisibility.shouldDraw(key, e.alwaysShow(), 1.0f, e.cooldownReady());
    }

    @Test
    void aRenderedResourceBarIsDrawnWhenFullAndSpent() {
        var entry = grantAndSync(MAIN, MAIN_JSON);
        assertNotNull(entry);
        assertTrue(entry.alwaysShow(), "hud_render that renders: always drawn, as in Apoli");
        assertTrue(drawnFullAfterSpend(MAIN, entry), "full and spent: still on screen");
    }

    @Test
    void aHudRenderWithNoShouldRenderFieldIsDrawnToo() {
        var entry = grantAndSync("testpack:mana", """
            { "type": "origins:resource", "min": 0, "max": 100, "start_value": 100, "hud_render": { "bar_index": 3 } }""");
        assertTrue(entry.alwaysShow(), "should_render defaults to true");
    }

    @Test
    void alwaysRenderFalseKeepsHideWhenFull() {
        var entry = grantAndSync("testpack:mana", """
            { "type": "origins:resource", "min": 0, "max": 100, "start_value": 100,
              "hud_render": { "bar_index": 3, "always_render": false } }""");
        assertFalse(entry.alwaysShow());
        assertFalse(drawnFullAfterSpend("testpack:mana", entry));
    }

    @Test
    void shouldRenderFalseStillHidesTheBar() {
        assertNull(grantAndSync("testpack:mana", """
            { "type": "origins:resource", "min": 0, "max": 100, "hud_render": { "should_render": false } }"""));
    }

    @Test
    void aResourceWithNoHudRenderKeepsTheNativeRule() {
        var entry = grantAndSync("testpack:mana", """
            { "type": "origins:resource", "min": 0, "max": 100, "start_value": 100 }""");
        assertFalse(entry.alwaysShow());
    }

    // ---- hud_render label and color ----

    @Test
    void anEmptyLabelDrawsNoNameLine() {
        var entry = grantAndSync(MAIN, MAIN_JSON);
        assertEquals("", entry.label(), "hud_render.label \"\" is the label");
        boolean loaded = InMemoryConfig.loadIfAbsent(NeoOriginsClientConfig.SPEC);
        try {
            var res = new ClientResourceState.ResourceEntry(entry.value(), entry.min(), entry.max(), entry.label(),
                entry.color(), entry.barIndex(), entry.iconIndex(), entry.spriteLocation(), entry.animated(),
                entry.tint(), entry.tintEnd(), entry.alwaysShow(), entry.dynamic(), entry.textColor(), entry.textOutline());
            assertFalse(ResourceHudOverlay.stackBar(MAIN, res, true).label(), "no name line is drawn or stacked");
        } finally {
            if (loaded) InMemoryConfig.unload(NeoOriginsClientConfig.SPEC);
        }
    }

    @Test
    void aLabelAndColourAreRead() {
        var entry = grantAndSync("testpack:mana", """
            { "type": "origins:resource", "min": 0, "max": 100, "hud_render": { "label": "Glow", "color": "#FF0000" } }""");
        assertEquals("Glow", entry.label());
        assertEquals(0xFFFF0000, entry.color());
    }

    @Test
    void noLabelFallsBackToTheFileName() {
        var entry = grantAndSync(MAIN, MAIN_JSON.replace("\"label\": \"\", ", ""));
        assertEquals("Brilliance Main", entry.label());
    }
}
