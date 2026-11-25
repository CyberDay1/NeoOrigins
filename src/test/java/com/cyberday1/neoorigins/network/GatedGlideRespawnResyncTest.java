package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.api.NeoOriginsAPI;
import com.cyberday1.neoorigins.api.power.CodePowerOptions;
import com.cyberday1.neoorigins.api.power.PowerDisplay;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.power.builtin.ElytraFlightPower;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.cyberday1.neoorigins.network.ActivePowerSyncCapture.join;
import static com.cyberday1.neoorigins.network.ActivePowerSyncCapture.lastCaps;
import static com.cyberday1.neoorigins.network.ActivePowerSyncCapture.syncCount;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An elytra_flight power gated by power_condition (ALLOW). A full sync taken while
 * the gate is shut, as the respawn sync is when the player dies in heavy armour or
 * in rain, drops natural_glide; when the gate reopens the client has to hear about
 * it, or it never sends START_FALL_FLYING.
 */
class GatedGlideRespawnResyncTest {

    private static final ResourceLocation WINGS = ResourceLocation.fromNamespaceAndPath("testmod", "fragile_wings");
    private static final ResourceLocation SOURCE = ResourceLocation.fromNamespaceAndPath("testmod", "test");
    private static final AtomicBoolean GATE_OPEN = new AtomicBoolean(true);

    private static boolean loadedAdmin;
    private static boolean loadedToggles;

    @BeforeAll
    static void register() {
        RealDatapack.load();
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        loadedToggles = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
        ElytraFlightPower.Config cfg = new ElytraFlightPower.Config(
            "neoorigins:elytra_flight", ElytraFlightPower.WingRender.ALWAYS, "");
        NeoOriginsAPI.registerPower(WINGS, new ElytraFlightPower(), cfg,
            PowerDisplay.of(Component.literal("Fragile Wings"), Component.literal("test")),
            CodePowerOptions.builder().condition(p -> GATE_OPEN.get()).build());
    }

    @AfterAll
    static void unregister() {
        PowerDataManager.INSTANCE.unregisterCodePower(WINGS);
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
        if (loadedToggles) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
    }

    @Test
    void aSyncTakenWhileGatedRecoversWhenTheGateReopens() {
        GATE_OPEN.set(true);
        ServerPlayer sp = join();
        NeoOriginsAPI.grantPower(sp, WINGS, SOURCE);
        NeoOriginsNetwork.syncActivePowersToPlayer(sp);
        assertTrue(lastCaps(sp).contains("natural_glide"), "an open gate publishes natural_glide");

        // The gate shuts mid-session: the client must drop its natural_glide.
        GATE_OPEN.set(false);
        int before = syncCount(sp);
        for (int t = 0; t < 40; t++) { sp.tickCount = 200 + t; NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp); }
        assertEquals(before + 1, syncCount(sp), "the gate shutting sends exactly one resync");
        assertFalse(lastCaps(sp).contains("natural_glide"), "and it drops natural_glide");
        assertFalse(ActiveOriginService.hasCapability(sp, "natural_glide"), "the server refuses while shut");

        // Death under the closed gate: the respawn sync runs with it shut.
        NeoOriginsNetwork.syncActivePowersToPlayer(sp);
        assertFalse(lastCaps(sp).contains("natural_glide"), "a sync under the closed gate drops natural_glide");

        // The gate reopens (armour off, rain stops).
        GATE_OPEN.set(true);
        assertTrue(ActiveOriginService.hasCapability(sp, "natural_glide"), "the power is live again");
        int afterRespawn = syncCount(sp);
        for (int t = 0; t < 200; t++) { sp.tickCount = 300 + t; NeoOriginsNetwork.resyncIfPhaseGateFlipped(sp); }
        assertEquals(afterRespawn + 1, syncCount(sp), "the gate reopening sends exactly one resync");
        Set<String> caps = lastCaps(sp);
        assertTrue(caps.contains("natural_glide"), "the client can glide again");
        assertTrue(caps.contains(ElytraFlightPower.CAP_RENDER_ELYTRA), "and its wings render again");

        assertNotEquals(NeoOriginsNetwork.phaseGateSignature(Set.of()),
            NeoOriginsNetwork.phaseGateSignature(Set.of("natural_glide",
                ElytraFlightPower.CAP_RENDER_ELYTRA, ElytraFlightPower.CAP_RENDER_ELYTRA_ALWAYS)),
            "the glide and wing tags move the resync signature");

        NeoOriginsNetwork.clearPhaseGate(sp.getUUID());
    }
}
