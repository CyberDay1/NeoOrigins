package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.compat.CompatWarningCollector;
import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.compat.condition.ConditionParser;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.network.payload.SyncCooldownPayload;
import com.cyberday1.neoorigins.network.payload.SyncOriginsPayload;
import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import com.cyberday1.neoorigins.power.util.PowerFlight;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.network.PacketDistributor;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;

/**
 * The GitHub #176 / #177 pack: an active ability grants a timed creative_flight
 * plus the resource pool that pays for it, and the pool's min_action revokes both.
 */
class GrantedFlightRevokeTest {

    static final ResourceLocation KEY = ResourceLocation.parse("t_origins:ability_test_key");
    static final ResourceLocation FLY = ResourceLocation.parse("t_origins:ability_test_granted_fly");
    static final ResourceLocation POOL = ResourceLocation.parse("t_origins:ability_test_granted_pool");

    static final String ABILITY = """
        {
          "type": "neoorigins:multiple",
          "name": "TEST Brief Flight",
          "key": {
            "type": "neoorigins:active_ability",
            "always_show_icon": true,
            "cooldown_ticks": 400,
            "cooldown_icon": "minecraft:feather",
            "entity_action": {
              "type": "neoorigins:and",
              "actions": [
                { "type": "neoorigins:grant_power", "power": "t_origins:ability_test_granted_fly" },
                { "type": "neoorigins:grant_power", "power": "t_origins:ability_test_granted_pool" }
              ]
            }
          }
        }""";

    static final String GRANTED = """
        {
          "type": "neoorigins:multiple",
          "name": "TEST Granted Brief Flight",
          "pool": {
            "type": "neoorigins:resource",
            "max": 120,
            "min_action": {
              "type": "neoorigins:and",
              "actions": [
                { "type": "neoorigins:revoke_power", "power": "t_origins:ability_test_granted_fly" },
                { "type": "neoorigins:revoke_power", "power": "t_origins:ability_test_granted_pool" }
              ]
            },
            "hud_render": { "label": "Test", "color": "#FFFFFF" }
          },
          "fly": {
            "type": "neoorigins:creative_flight",
            %s
            "resource_cost": "t_origins:ability_test_granted_pool",
            "resource_cost_amount": 10,
            "upkeep_interval": 10
          }
        }""";

    @TempDir Path pack;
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
        packets = Mockito.mockStatic(PacketDistributor.class);
        packets.when(() -> PacketDistributor.sendToPlayer(any(ServerPlayer.class), any(CustomPacketPayload.class), any(CustomPacketPayload[].class)))
            .thenAnswer(inv -> { sent.add(inv.getArgument(1)); return null; });
        toggles = Mockito.mockStatic(ContentTogglesConfig.class);
    }

    @AfterEach
    void tearDown() {
        toggles.close();
        packets.close();
        RealDatapack.restoreShipped();
    }

    private void load(String flyExtra) throws Exception {
        Path powers = Files.createDirectories(pack.resolve("data/t_origins/origins/powers"));
        Files.writeString(powers.resolve("ability_test.json"), ABILITY);
        Files.writeString(powers.resolve("ability_test_granted.json"), GRANTED.formatted(flyExtra));
        RealDatapack.loadWith(pack);
    }

    private static ServerPlayer player() {
        ServerPlayer sp = PlayerLifecycle.realPlayerHolding(KEY.toString());
        sp.connection = Mockito.mock(ServerGamePacketListenerImpl.class);
        sp.setId(1);
        PowerDataManager.INSTANCE.getPower(KEY).onGranted(sp);
        return sp;
    }

    /** The power loop of the server player tick. */
    private static void tick(ServerPlayer sp) {
        sp.tickCount++;
        ActiveOriginService.forEach(sp, holder -> holder.onTick(sp));
    }

    private static boolean holds(ServerPlayer sp, ResourceLocation id) {
        return sp.getData(OriginAttachments.originData()).hasDynamicGrant(id);
    }

    /** Presses the key, then ticks until the pool's min_action has revoked both powers. */
    private static int flyUntilRevoked(ServerPlayer sp) {
        tick(sp);
        PowerDataManager.INSTANCE.getPower(KEY).onActivated(sp);
        assertTrue(holds(sp, FLY) && holds(sp, POOL), "the key did not grant the flight");
        int ticks = 0;
        while (holds(sp, FLY) && ticks < 400) {
            tick(sp);
            ticks++;
        }
        assertFalse(holds(sp, FLY), "the pool never emptied");
        assertFalse(holds(sp, POOL));
        return ticks;
    }

    @Test
    void thePoolIsTickedBeforeTheFlightItRevokes() throws Exception {
        // The order the bug needs: a holder revoked mid-pass that the pass has not reached yet.
        load("");
        ServerPlayer sp = player();
        tick(sp);
        PowerDataManager.INSTANCE.getPower(KEY).onActivated(sp);
        List<ResourceLocation> order = ActiveOriginService.allPowers(sp).stream().map(PowerHolder::id).toList();
        assertTrue(order.indexOf(POOL) < order.indexOf(FLY), "tick order: " + order);
    }

    @Test
    void revokedFlightDoesNotComeBack() throws Exception {
        load("");
        ServerPlayer sp = player();
        int ticks = flyUntilRevoked(sp);
        assertEquals(120, ticks, 10, "about six seconds of flight");

        assertFalse(PowerFlight.hasAny(sp), "the revoked creative_flight left its flight modifier on");
        assertFalse(sp.mayFly(), "the player could still fly after the power was revoked");
        for (int i = 0; i < 40; i++) tick(sp);
        assertFalse(sp.mayFly(), "flight came back after the revoke");
    }

    @Test
    void revokingAGrantedPowerResendsTheRunningCooldown() throws Exception {
        load("");
        ServerPlayer sp = player();
        int start = sp.tickCount + 1;
        flyUntilRevoked(sp);

        // The revoke's full sync makes the client drop every cooldown, so a running one
        // must be sent again after it.
        int clear = -1;
        for (int i = 0; i < sent.size(); i++) if (sent.get(i) instanceof SyncOriginsPayload) clear = i;
        assertTrue(clear >= 0, "the revoke sent no full sync");
        int slot = ActiveOriginService.activePowers(sp).stream().map(PowerHolder::id).toList().indexOf(KEY);
        SyncCooldownPayload resent = null;
        for (var p : sent.subList(clear, sent.size())) {
            if (p instanceof SyncCooldownPayload c && c.slot() == slot) resent = c;
        }
        assertTrue(resent != null, "the key's cooldown was not resent after the revoke cleared it");
        assertEquals(400, resent.totalTicks());
        assertEquals(400 - (sp.tickCount - start), resent.remainingTicks(), 1);
    }

    private static void run(String verb, ServerPlayer sp) {
        ActionParser.parse(JsonParser.parseString(
            "{\"type\":\"neoorigins:" + verb + "\",\"power\":\"" + FLY + "\"}").getAsJsonObject(), "test").execute(sp);
    }

    private static boolean powerActive(ServerPlayer sp) {
        return ConditionParser.parse(JsonParser.parseString(
            "{\"type\":\"neoorigins:power_active\",\"power\":\"" + FLY + "\"}").getAsJsonObject(), "test").test(sp);
    }

    @Test
    void aRegrantedFlightStartsSwitchedOn() throws Exception {
        load("");
        ServerPlayer sp = player();
        run("grant_power", sp);
        tick(sp);
        PowerHolder<?> fly = PowerDataManager.INSTANCE.getPower(FLY);
        fly.onActivated(sp);
        tick(sp);
        assertFalse(PowerFlight.hasAny(sp), "the key did not switch the flight off");

        run("revoke_power", sp);
        run("grant_power", sp);
        tick(sp);
        assertTrue(PowerFlight.hasAny(sp), "a re-granted flight kept the off state of the one revoked");
    }

    @Test
    void aKeylessFlightTakesNoSlotAndStillRunsOutOfPool() throws Exception {
        load("\"toggleable\": false,");
        ServerPlayer sp = player();
        tick(sp);
        PowerDataManager.INSTANCE.getPower(KEY).onActivated(sp);
        tick(sp);
        assertTrue(PowerFlight.hasAny(sp), "a keyless flight should fly as soon as it is granted");
        assertFalse(ActiveOriginService.activePowers(sp).stream().anyMatch(h -> h.id().equals(FLY)),
            "a keyless flight took a skill slot");

        // Pressing nothing can switch it off: activate_power and a stray keypress are ignored.
        PowerDataManager.INSTANCE.getPower(FLY).onActivated(sp);
        tick(sp);
        assertTrue(PowerFlight.hasAny(sp), "activating a keyless flight switched it off");
        assertTrue(powerActive(sp), "power_active read a held keyless flight as off");

        int ticks = 0;
        while (holds(sp, FLY) && ticks < 400) {
            tick(sp);
            ticks++;
        }
        assertFalse(holds(sp, FLY), "the keyless flight never paid its upkeep down to empty");
        assertFalse(PowerFlight.hasAny(sp));
    }

    @Test
    void aKeylessFlightThatCannotPayGroundsThePlayerUntilItCan() throws Exception {
        load("\"toggleable\": false,");
        ServerPlayer sp = player();
        run("grant_power", sp);   // the flight alone: no pool to pay from
        for (int i = 0; i < 10; i++) tick(sp);
        assertFalse(PowerFlight.hasAny(sp), "a keyless flight flew without paying its upkeep");
        assertTrue(holds(sp, FLY), "a missed charge must not take the power away");

        ActionParser.parse(JsonParser.parseString(
            "{\"type\":\"neoorigins:grant_power\",\"power\":\"" + POOL + "\"}").getAsJsonObject(), "test").execute(sp);
        for (int i = 0; i < 10; i++) tick(sp);
        assertTrue(PowerFlight.hasAny(sp), "the flight did not come back once a charge was paid");
    }

    /**
     * activate_power aimed at a keyless flight has nothing to activate. A pack can
     * fire it every tick, so the warning comes once per power per reload.
     */
    @Test
    void activatingAKeylessFlightWarnsOncePerReload() throws Exception {
        load("\"toggleable\": false,");
        ServerPlayer sp = player();
        tick(sp);
        PowerDataManager.INSTANCE.getPower(KEY).onActivated(sp);
        tick(sp);

        var logger = (org.apache.logging.log4j.core.Logger) LogManager.getLogger(NeoOrigins.class);
        List<String> warnings = new CopyOnWriteArrayList<>();
        AbstractAppender appender = new AbstractAppender("activate-power-warnings", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                String msg = event.getMessage().getFormattedMessage();
                if (event.getLevel() == Level.WARN && msg.contains(FLY + "' has no activation entry point")) warnings.add(msg);
            }
        };
        appender.start();
        logger.addAppender(appender);
        try {
            CompatWarningCollector.beginSession();
            CompatWarningCollector.emitSummaryAndEndSession();
            for (int i = 0; i < 20; i++) run("activate_power", sp);
            assertEquals(1, warnings.size(), "20 calls before a reload: " + warnings);

            CompatWarningCollector.beginSession();
            CompatWarningCollector.emitSummaryAndEndSession();
            for (int i = 0; i < 20; i++) run("activate_power", sp);
            assertEquals(2, warnings.size(), "a reload should let it warn once more: " + warnings);
        } finally {
            logger.removeAppender(appender);
            appender.stop();
        }
        assertTrue(PowerFlight.hasAny(sp), "activate_power switched a keyless flight off");
    }

    @Test
    void replacingDataAndInvalidatingDuringDispatchHonoursTheNewRoster() throws Exception {
        load("");
        ServerPlayer sp = PlayerLifecycle.realPlayerHolding(KEY.toString(), POOL.toString());
        try {
            var first = ActiveOriginService.allPowers(sp).getFirst().id();
            var seen = new java.util.ArrayList<ResourceLocation>();
            ActiveOriginService.forEach(sp, holder -> {
                seen.add(holder.id());
                if (seen.size() != 1) return;
                // Same version, same player. Only explicit invalidation changes.
                var replacement = new com.cyberday1.neoorigins.attachment.PlayerOriginData();
                replacement.addDynamicGrant(first);
                replacement.addDynamicGrant(FLY);
                var type = OriginAttachments.originData();
                assertEquals(sp.getData(type).version(), replacement.version());
                sp.setData(type, replacement);
                ActiveOriginService.invalidate(sp.getUUID());
            });
            assertEquals(List.of(first), seen);
            seen.clear();
            ActiveOriginService.forEach(sp, holder -> seen.add(holder.id()));
            assertEquals(2, seen.size());
            assertTrue(seen.containsAll(List.of(first, FLY)));
        } finally {
            ActiveOriginService.invalidate(sp.getUUID());
        }
    }

    @Test
    void nestedDispatchSeesNewGrantsWithoutChangingTheOuterSnapshot() throws Exception {
        load("");
        ServerPlayer sp = PlayerLifecycle.realPlayerHolding(KEY.toString(), POOL.toString());
        try {
            var outer = new java.util.ArrayList<ResourceLocation>();
            var nested = new java.util.ArrayList<ResourceLocation>();
            ActiveOriginService.forEach(sp, holder -> {
                outer.add(holder.id());
                if (outer.size() == 1) {
                    sp.getData(OriginAttachments.originData()).addDynamicGrant(FLY);
                    ActiveOriginService.forEach(sp, inner -> nested.add(inner.id()));
                }
            });
            assertEquals(2, outer.size());
            assertFalse(outer.contains(FLY));
            assertEquals(3, nested.size());
            assertTrue(nested.contains(FLY));
        } finally {
            ActiveOriginService.invalidate(sp.getUUID());
        }
    }
}
