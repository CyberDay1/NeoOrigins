package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.api.origin.Impact;
import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

/**
 * Doubled and ghost resource bars on worlds from older versions (Discord, Akumu, 2.2.46).
 * Before 2.2.8 a sub-power of an origins:multiple was stored as "parent/subkey"; 2.2.8
 * renamed it "parent_subkey", so the first login after seeded a second value beside the
 * old one, and the slash key still found the bar's meta through the legacy-id alias. The
 * full sync sent every stored value with meta, owned or not, so the player saw the bar
 * twice (the old copy never moves) and kept a bar for an origin they had left.
 */
class StaleResourceBarTest {

    static final ResourceLocation LAYER = ResourceLocation.parse("origins:origin");
    static final ResourceLocation ORIGIN = ResourceLocation.parse("neo:blade_dancer");
    static final String CHARGES = "neo:blade_shot_charges";
    static final String CHARGES_PRE_228 = "neo:blade_shot/charges";
    static final String FLARE = "neo:soul_flare";
    static final String LEFT_ORIGIN_BAR = "neo:old_origin_mana";
    static final String CHARGES_JSON = """
        { "type": "origins:resource", "min": 0, "max": 10, "start_value": 10, "hud_render": { "bar_index": 2 } }""";

    private MockedStatic<PacketDistributor> packets;
    private MockedStatic<ContentTogglesConfig> toggles;
    private Map<ResourceLocation, Origin> shipped;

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
        shipped = OriginDataManager.INSTANCE.getOrigins();
        Map<ResourceLocation, Origin> withTest = new HashMap<>(shipped);
        withTest.put(ORIGIN, origin(ORIGIN, List.of(ResourceLocation.parse(CHARGES), ResourceLocation.parse(FLARE))));
        OriginDataManager.INSTANCE.setClientData(withTest);
        // Expanding the pack's origins:multiple registers this alias (expandMultiple).
        CompatAttachments.registerLegacySyntheticId(CHARGES_PRE_228, CHARGES);
    }

    @AfterEach
    void tearDown() {
        OriginDataManager.INSTANCE.setClientData(shipped);
        toggles.close();
        packets.close();
        CompatAttachments.clearLegacySyntheticIds();
        CompatAttachments.clearResourceMeta();
    }

    static Origin origin(ResourceLocation id, List<ResourceLocation> powers) {
        return new Origin(id, powers, ItemStack.EMPTY, Impact.NONE, 0, false, false,
            Component.literal(id.getPath()), Component.empty(), List.of(), Optional.empty(), List.of(),
            Optional.empty(), Optional.empty());
    }

    static PowerHolder<CompatPower.Config> power(String id, String body) {
        JsonObject json = JsonParser.parseString(body).getAsJsonObject();
        var config = OriginsCompatPowerLoader.compileForTest(ResourceLocation.parse(id), "origins:resource", json);
        return new PowerHolder<>(ResourceLocation.parse(id), CompatPower.INSTANCE, config,
            Component.empty(), Component.empty());
    }

    /** A player on the test origin whose saved resource_state holds {@code saved}, as the NBT load leaves it. */
    static ServerPlayer savedPlayer(Map<String, Integer> saved) {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        sp.getData(OriginAttachments.originData()).setOrigin(LAYER, ORIGIN);
        JsonObject root = new JsonObject();
        JsonObject values = new JsonObject();
        saved.forEach(values::addProperty);
        root.add("values", values);
        sp.setData(CompatAttachments.resourceState(),
            CompatAttachments.ResourceState.CODEC.parse(JsonOps.INSTANCE, root).getOrThrow());
        return sp;
    }

    static Map<String, Integer> stored(ServerPlayer sp) {
        return sp.getData(CompatAttachments.resourceState()).getAll();
    }

    /** The login order: stale-value cleanup, then each power's onLogin. */
    static void login(ServerPlayer sp, PowerHolder<?>... powers) {
        CompatAttachments.dropStaleResources(sp);
        for (var p : powers) p.onLogin(sp);
    }

    @Test
    void aPre228SubPowerValueDrawsOneBar() {
        var charges = power(CHARGES, CHARGES_JSON);
        ServerPlayer sp = savedPlayer(Map.of(CHARGES_PRE_228, 3));
        charges.onLogin(sp);   // seeds the current key beside the old one, as every login since 2.2.8 has

        var bars = CompatAttachments.fullSyncEntries(sp);
        assertEquals(Set.of(CHARGES), bars.keySet(), "the old slash key is drawn as a second Blade Shot Charges bar");
    }

    @Test
    void aBarForAPowerTheOriginNoLongerGrantsIsNotSent() {
        var charges = power(CHARGES, CHARGES_JSON);
        power(LEFT_ORIGIN_BAR, CHARGES_JSON);   // still loaded: another origin in the pack has it
        ServerPlayer sp = savedPlayer(Map.of(LEFT_ORIGIN_BAR, 4));
        charges.onLogin(sp);

        var bars = CompatAttachments.fullSyncEntries(sp);
        assertFalse(bars.containsKey(LEFT_ORIGIN_BAR), "a bar for a power the player does not hold");
        assertTrue(bars.containsKey(CHARGES));
    }

    @Test
    void loginMovesThePre228ValueOntoTheCurrentKey() {
        var charges = power(CHARGES, CHARGES_JSON);
        ServerPlayer sp = savedPlayer(Map.of(CHARGES_PRE_228, 3));
        login(sp, charges);

        assertEquals(Map.of(CHARGES, 3), stored(sp), "the player's 3 charges kept, not reset to start_value");
        assertEquals(3, CompatAttachments.fullSyncEntries(sp).get(CHARGES).value());
    }

    @Test
    void whenBothKeysAreStoredTheCurrentValueWins() {
        var charges = power(CHARGES, CHARGES_JSON);
        ServerPlayer sp = savedPlayer(Map.of(CHARGES_PRE_228, 3, CHARGES, 7));
        login(sp, charges);

        assertEquals(Map.of(CHARGES, 7), stored(sp));
    }

    @Test
    void loginDropsABarValueWhosePowerIsGoneAndKeepsOtherValues() {
        var charges = power(CHARGES, CHARGES_JSON);
        power(LEFT_ORIGIN_BAR, CHARGES_JSON);
        // A variable or a power whose pack is not loaded has no bar meta: left alone.
        ServerPlayer sp = savedPlayer(Map.of(LEFT_ORIGIN_BAR, 4, "neo:some_counter", 2, CHARGES, 5));
        login(sp, charges);

        assertEquals(Map.of("neo:some_counter", 2, CHARGES, 5), stored(sp));
    }

    @Test
    void aGatedPowerKeepsItsValue() {
        // soul_flare's power_condition fails right now: the origin still grants it.
        var flare = new PowerHolder<>(ResourceLocation.parse(FLARE), CompatPower.INSTANCE,
            power(FLARE, CHARGES_JSON).config(), Component.empty(), Component.empty(), false,
            player -> false, PowerHolder.ConditionMode.ALLOW);
        ServerPlayer sp = savedPlayer(Map.of(FLARE, 6));
        login(sp, flare);

        assertEquals(Map.of(FLARE, 6), stored(sp));
        assertEquals(6, CompatAttachments.fullSyncEntries(sp).get(FLARE).value());
    }

    @Test
    void nothingIsDroppedWhileTheOriginIsNotLoaded() {
        power(LEFT_ORIGIN_BAR, CHARGES_JSON);
        ServerPlayer sp = savedPlayer(Map.of(LEFT_ORIGIN_BAR, 4));
        sp.getData(OriginAttachments.originData()).setOrigin(LAYER, ResourceLocation.parse("neo:not_loaded"));
        CompatAttachments.dropStaleResources(sp);

        assertEquals(Map.of(LEFT_ORIGIN_BAR, 4), stored(sp));
    }

    @Test
    void aFreshWorldIsUnchanged() {
        var charges = power(CHARGES, CHARGES_JSON);
        ServerPlayer sp = savedPlayer(Map.of());
        charges.onGranted(sp);
        login(sp, charges);

        assertEquals(Map.of(CHARGES, 10), stored(sp));
        var bars = CompatAttachments.fullSyncEntries(sp);
        assertEquals(Set.of(CHARGES), bars.keySet());
        assertEquals("Blade Shot Charges", bars.get(CHARGES).label());
    }

    @Test
    void aChildEmbeddedInAHeldPowerOwnsItsBar() {
        assertTrue(CompatAttachments.ownsResourceKey(Set.of("neo:parent"), "neo:parent/_embedded/mana"));
        assertFalse(CompatAttachments.ownsResourceKey(Set.of("neo:parent"), "neo:other/_embedded/mana"));
        assertFalse(CompatAttachments.ownsResourceKey(Set.of("neo:parent"), "neo:parent_mana"));
    }
}
