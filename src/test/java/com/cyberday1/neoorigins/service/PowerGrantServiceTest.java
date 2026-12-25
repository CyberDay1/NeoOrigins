package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.api.NeoOriginsAPI;
import com.cyberday1.neoorigins.api.event.PowerRevokedEvent;
import com.cyberday1.neoorigins.api.origin.OriginLayer;
import com.cyberday1.neoorigins.api.power.GrantPowerResult;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.command.OriginsCompatCommands;
import com.cyberday1.neoorigins.compat.OriginsMultipleExpander;
import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.compat.condition.ConditionParser;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.OriginClaimsData;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.storage.SavedDataStorage;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runtime power grants through the API: sources, layers, resets and persistence. */
class PowerGrantServiceTest {

    private static final Identifier ORIGIN = id("origin");
    private static final Identifier CLASS = id("class");
    private static final Identifier HUMAN = id("human");
    private static final Identifier ABYSSAL = id("abyssal");
    /** abyssal's own +4 max health. */
    private static final Identifier ABYSSAL_ARMOR = id("abyssal_natural_armor");
    private static final Identifier PLUS_SIX = id("abyssal_apex_hp");
    private static final Identifier OTHER_SIX = id("air_mage_apex_hp");
    private static final Identifier MOD_A = Identifier.fromNamespaceAndPath("mod_a", "reward");
    private static final Identifier MOD_B = Identifier.fromNamespaceAndPath("mod_b", "quest");

    private static Map<Identifier, OriginLayer> priorLayers;
    private static List<OriginLayer> priorSorted;
    private static boolean loadedAdmin;
    private static boolean loadedToggles;

    private MinecraftServer server;

    @BeforeAll
    static void loadWorld() {
        RealDatapack.load();
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        loadedToggles = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
        priorLayers = LayerDataManager.INSTANCE.getLayers();
        priorSorted = LayerDataManager.INSTANCE.getSortedLayers();
        var shipped = RealDatapack.layers();
        LayerDataManager.INSTANCE.setClientData(shipped.getLayers(), shipped.getSortedLayers());
    }

    @AfterAll
    static void restoreWorld() {
        LayerDataManager.INSTANCE.setClientData(priorLayers, priorSorted);
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
        if (loadedToggles) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
    }

    @BeforeEach
    void freshServer() {
        server = Mockito.mock(MinecraftServer.class, Mockito.withSettings().defaultAnswer(PowerGrantServiceTest::deepUnlessEntityArg));
        var playerList = Mockito.mock(net.minecraft.server.players.PlayerList.class,
            Mockito.withSettings().defaultAnswer(PowerGrantServiceTest::deepUnlessEntityArg));
        Mockito.when(server.getPlayerList()).thenReturn(playerList);
        ServerLevel overworld = Mockito.mock(ServerLevel.class);
        SavedDataStorage storage = Mockito.mock(SavedDataStorage.class);
        Mockito.when(server.overworld()).thenReturn(overworld);
        Mockito.when(overworld.getDataStorage()).thenReturn(storage);
        Mockito.doReturn(new OriginClaimsData()).when(storage).computeIfAbsent(Mockito.any());
        Mockito.when(server.getPlayerList().getPlayers()).thenReturn(List.of());
    }

    @Test
    void nestedMultiplesKeepLeafOrderAndVisitSharedLeavesOnlyOnce() {
        var map = OriginsMultipleExpander.MULTIPLE_EXPANSION_MAP;
        var root = id("test_multiple_root");
        var child = id("test_multiple_child");
        map.put(root, List.of(child, PLUS_SIX));
        map.put(child, List.of(OTHER_SIX, root, PLUS_SIX));
        try {
            assertEquals(List.of(PLUS_SIX, OTHER_SIX), PowerGrantService.expand(root));
            ServerPlayer sp = join();
            NeoOriginsAPI.grantPower(sp, root, MOD_A);
            NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_B);
            assertEquals(32.0, sp.getMaxHealth(), 1e-6);
            NeoOriginsAPI.revokePower(sp, root, MOD_A);
            assertEquals(26.0, sp.getMaxHealth(), 1e-6);
        } finally {
            map.remove(root);
            map.remove(child);
        }
    }

    @Test
    void legacyPowerCommandsExpandAllLeavesAndPreserveAddonGrants() throws Exception {
        ServerPlayer sp = join();
        Mockito.when(server.overworld().enabledFeatures()).thenReturn(FeatureFlags.VANILLA_SET);
        var source = new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, server.overworld(),
            LevelBasedPermissionSet.GAMEMASTER, "rig", Component.literal("rig"), server, sp);
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        OriginsCompatCommands.register(dispatcher);
        var parent = id("test_command_multiple");
        var map = OriginsMultipleExpander.MULTIPLE_EXPANSION_MAP;
        map.put(parent, List.of(PLUS_SIX, OTHER_SIX));
        try {
            NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A);
            assertEquals(1, dispatcher.execute("power grant @s " + parent + " pack:old", source));
            assertEquals(32.0, sp.getMaxHealth(), 1e-6);
            assertEquals(1, dispatcher.execute("power remove @s " + parent + " pack:other", source));
            assertEquals(26.0, sp.getMaxHealth(), 1e-6);
            assertEquals(1, dispatcher.execute("power has @s " + parent, source));
            NeoOriginsAPI.revokePower(sp, PLUS_SIX, MOD_A);
            assertEquals(0, dispatcher.execute("power has @s " + parent, source));
            assertEquals(1, dispatcher.execute("power revoke @s " + parent, source));
            assertEquals(20.0, sp.getMaxHealth(), 1e-6);
        } finally {
            map.remove(parent);
        }
    }

    @Test
    void legacyActionsAndPowerConditionResolveMultiplesAtExecutionTime() {
        ServerPlayer sp = join();
        var parent = id("test_action_multiple");
        var grant = ActionParser.parse(JsonParser.parseString("""
            {"type":"origins:grant_power","power":"%s","source":"test:settings"}
            """.formatted(parent)).getAsJsonObject(), "test");
        var revoke = ActionParser.parse(JsonParser.parseString("""
            {"type":"origins:revoke_power","power_id":"%s","source":"test:settings"}
            """.formatted(parent)).getAsJsonObject(), "test");
        var has = ConditionParser.parse(JsonParser.parseString("""
            {"type":"origins:power","power":"%s"}
            """.formatted(parent)).getAsJsonObject(), "test");

        var map = OriginsMultipleExpander.MULTIPLE_EXPANSION_MAP;
        map.put(parent, List.of(PLUS_SIX, OTHER_SIX));
        try {
            assertFalse(has.test(sp));
            grant.execute(sp);
            assertTrue(has.test(sp));
            assertEquals(32.0, sp.getMaxHealth(), 1e-6);
            revoke.execute(sp);
            assertFalse(has.test(sp));
            assertEquals(20.0, sp.getMaxHealth(), 1e-6);

            // The same parent still matches when an addon owns only one leaf.
            NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A);
            grant.execute(sp);
            revoke.execute(sp);
            assertTrue(has.test(sp));
            assertEquals(26.0, sp.getMaxHealth(), 1e-6);
            NeoOriginsAPI.revokePower(sp, PLUS_SIX, MOD_A);
            assertFalse(has.test(sp));
        } finally {
            map.remove(parent);
        }
    }

    @Test
    void mergingLeafIdsPreservesGrantOrderAndKeepsSharedOwners() {
        var multiple = id("shared_rewards");
        var map = OriginsMultipleExpander.MULTIPLE_EXPANSION_MAP;
        map.put(multiple, List.of(OTHER_SIX, PLUS_SIX));
        try {
            ServerPlayer sp = join();
            var data = sp.getData(OriginAttachments.originData());
            NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A);
            NeoOriginsAPI.grantPower(sp, multiple, MOD_A);
            NeoOriginsAPI.grantPower(sp, multiple, MOD_B);
            assertEquals(List.of(PLUS_SIX, OTHER_SIX), List.copyOf(PowerGrantService.grantedLeafIds(data)));
            var held = new java.util.LinkedHashSet<>(List.of(ABYSSAL_ARMOR, OTHER_SIX));
            PowerGrantService.addGrantedLeafIds(data, held);
            assertEquals(List.of(ABYSSAL_ARMOR, OTHER_SIX, PLUS_SIX), List.copyOf(held));
            NeoOriginsAPI.revokePower(sp, multiple, MOD_A);
            assertEquals(32.0, sp.getMaxHealth(), 1e-6);
            NeoOriginsAPI.revokePower(sp, multiple, MOD_B);
            assertEquals(26.0, sp.getMaxHealth(), 1e-6);
        } finally {
            map.remove(multiple);
        }
    }

    @Test
    void grantResultsAndUnknownPowers() {
        ServerPlayer sp = join();
        assertEquals(GrantPowerResult.UNKNOWN_POWER, NeoOriginsAPI.grantPower(sp, id("no_such_power"), MOD_A));
        assertTrue(NeoOriginsAPI.grantedPowers(sp, MOD_A).isEmpty(), "an unknown power must not be stored");

        assertEquals(GrantPowerResult.GRANTED, NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A));
        assertEquals(26.0, sp.getMaxHealth(), 1e-6);
        assertEquals(GrantPowerResult.ALREADY_GRANTED, NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A));
        assertEquals(GrantPowerResult.UPDATED, NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A, ORIGIN));
        assertEquals(26.0, sp.getMaxHealth(), 1e-6, "re-layering must not stack the modifier");
        assertTrue(NeoOriginsAPI.hasPower(sp, PLUS_SIX));
    }

    @Test
    void aPowerTwoSourcesGrantStaysUntilBothRevoke() {
        ServerPlayer sp = join();
        NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A);
        NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_B);
        assertEquals(26.0, sp.getMaxHealth(), 1e-6);

        assertTrue(NeoOriginsAPI.revokePower(sp, PLUS_SIX, MOD_A));
        assertFalse(NeoOriginsAPI.revokePower(sp, PLUS_SIX, MOD_A), "already revoked");
        assertEquals(26.0, sp.getMaxHealth(), 1e-6, "mod_b still grants it");
        assertTrue(NeoOriginsAPI.hasPower(sp, PLUS_SIX));

        assertTrue(NeoOriginsAPI.revokePower(sp, PLUS_SIX, MOD_B));
        assertEquals(20.0, sp.getMaxHealth(), 1e-6);
        assertFalse(NeoOriginsAPI.hasPower(sp, PLUS_SIX));
    }

    @Test
    void clearKeepsAnAddonGrantMadeDuringRevocation() {
        ServerPlayer sp = join();
        NeoOriginsAPI.setOrigin(sp, ORIGIN, ABYSSAL);
        Consumer<PowerRevokedEvent> listener = event -> {
            if (event.getEntity() == sp && event.getPowerId().equals(ABYSSAL_ARMOR)) {
                NeoOriginsAPI.grantPower(sp, OTHER_SIX, MOD_B);
            }
        };
        NeoForge.EVENT_BUS.addListener(PowerRevokedEvent.class, listener);
        try {
            assertTrue(NeoOriginsAPI.clearOrigin(sp, ORIGIN));
            assertEquals(Set.of(OTHER_SIX), NeoOriginsAPI.grantedPowers(sp, MOD_B));
            assertEquals(26.0, sp.getMaxHealth(), 1e-6, "keep the new modifier during the orphan sweep");
            assertTrue(NeoOriginsAPI.revokePower(sp, OTHER_SIX, MOD_B));
            assertEquals(20.0, sp.getMaxHealth(), 1e-6);
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
        }
    }

    @Test
    void aLayerGrantEndsWithItsLayerWhileAnUnattachedOneStays() {
        ServerPlayer sp = join();
        NeoOriginsAPI.setOrigin(sp, ORIGIN, HUMAN);
        NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A, ORIGIN);
        NeoOriginsAPI.grantPower(sp, OTHER_SIX, MOD_A);
        assertEquals(32.0, sp.getMaxHealth(), 1e-6);

        NeoOriginsAPI.setOrigin(sp, ORIGIN, ABYSSAL);
        assertEquals(Set.of(OTHER_SIX), NeoOriginsAPI.grantedPowers(sp, MOD_A), "the layer grant must end on change");
        assertEquals(30.0, sp.getMaxHealth(), 1e-6, "20 + abyssal's 4 + the unattached 6");

        NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A, ORIGIN);
        assertTrue(NeoOriginsAPI.clearOrigin(sp, ORIGIN));
        assertEquals(Set.of(OTHER_SIX), NeoOriginsAPI.grantedPowers(sp, MOD_A), "the layer grant must end on clear");
        assertEquals(26.0, sp.getMaxHealth(), 1e-6);
    }

    @Test
    void aGrantToAnEmptyLayerEndsAtItsNextChange() {
        ServerPlayer sp = join();
        NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A, CLASS);
        assertEquals(26.0, sp.getMaxHealth(), 1e-6);
        NeoOriginsAPI.setOrigin(sp, ORIGIN, HUMAN);
        assertEquals(Set.of(PLUS_SIX), NeoOriginsAPI.grantedPowers(sp, MOD_A), "another layer must not end it");
        NeoOriginsAPI.setOrigin(sp, CLASS, id("class_warrior"));
        assertTrue(NeoOriginsAPI.grantedPowers(sp, MOD_A).isEmpty());
        assertFalse(NeoOriginsAPI.hasPower(sp, PLUS_SIX));
    }

    @Test
    void aFullResetEndsLayerGrantsAndKeepsUnattachedOnesApplied() {
        ServerPlayer sp = join();
        NeoOriginsAPI.setOrigin(sp, ORIGIN, ABYSSAL);
        NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A, ORIGIN);
        NeoOriginsAPI.grantPower(sp, OTHER_SIX, MOD_B);
        assertEquals(36.0, sp.getMaxHealth(), 1e-6);

        OriginChangeService.clearAll(sp);
        assertTrue(NeoOriginsAPI.grantedPowers(sp, MOD_A).isEmpty());
        assertEquals(Set.of(OTHER_SIX), NeoOriginsAPI.grantedPowers(sp, MOD_B));
        assertEquals(26.0, sp.getMaxHealth(), 1e-6, "the unattached grant must survive the reset's modifier sweep");
    }

    @Test
    void anOriginPowerTheApiAlsoGrantsSurvivesTheOriginChanging() {
        ServerPlayer sp = join();
        NeoOriginsAPI.setOrigin(sp, ORIGIN, ABYSSAL);
        NeoOriginsAPI.grantPower(sp, ABYSSAL_ARMOR, MOD_A);
        assertEquals(24.0, sp.getMaxHealth(), 1e-6, "one power, applied once");

        NeoOriginsAPI.setOrigin(sp, ORIGIN, HUMAN);
        assertEquals(24.0, sp.getMaxHealth(), 1e-6, "the API grant still holds abyssal's armor");
        assertTrue(NeoOriginsAPI.hasPower(sp, ABYSSAL_ARMOR));

        NeoOriginsAPI.revokePower(sp, ABYSSAL_ARMOR, MOD_A);
        assertEquals(20.0, sp.getMaxHealth(), 1e-6);
    }

    @Test
    void thePredicateRevokeOnlyTouchesItsOwnSource() {
        ServerPlayer sp = join();
        NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A);
        NeoOriginsAPI.grantPower(sp, OTHER_SIX, MOD_A);
        NeoOriginsAPI.grantPower(sp, OTHER_SIX, MOD_B);

        assertEquals(1, NeoOriginsAPI.revokePowers(sp, MOD_A, holder -> holder.id().equals(PLUS_SIX)));
        assertEquals(Set.of(OTHER_SIX), NeoOriginsAPI.grantedPowers(sp, MOD_A));
        assertEquals(1, NeoOriginsAPI.revokePowers(sp, MOD_A));
        assertEquals(Set.of(OTHER_SIX), NeoOriginsAPI.grantedPowers(sp, MOD_B), "mod_b's grant must be untouched");
        assertEquals(26.0, sp.getMaxHealth(), 1e-6);
    }

    @Test
    void grantsRoundTripThroughTheSaveAndOldSavesLoadEmpty() {
        ServerPlayer sp = join();
        NeoOriginsAPI.setOrigin(sp, ORIGIN, HUMAN);
        NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A, ORIGIN);
        NeoOriginsAPI.grantPower(sp, OTHER_SIX, MOD_B);
        PlayerOriginData data = sp.getData(OriginAttachments.originData());

        Tag saved = PlayerOriginData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        assertTrue(((CompoundTag) saved).contains("origins"), "the saved map must stay flat");
        PlayerOriginData loaded = PlayerOriginData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        assertEquals(data.getPowerGrants(), loaded.getPowerGrants());
        assertEquals(data.getOrigins(), loaded.getOrigins());

        CompoundTag old = ((CompoundTag) saved).copy();
        old.remove("power_grants");
        PlayerOriginData fromOld = PlayerOriginData.CODEC.parse(NbtOps.INSTANCE, old).getOrThrow();
        assertTrue(fromOld.getPowerGrants().isEmpty());
        assertEquals(Map.of(ORIGIN, HUMAN), fromOld.getOrigins(), "an old save must still load its origins");
    }

    @Test
    void grantAndRevokeEventsCarryThePowersTypeAndConfig() {
        List<com.cyberday1.neoorigins.api.event.PowerGrantedEvent> granted = new java.util.ArrayList<>();
        List<com.cyberday1.neoorigins.api.event.PowerRevokedEvent> revoked = new java.util.ArrayList<>();
        java.util.function.Consumer<com.cyberday1.neoorigins.api.event.PowerGrantedEvent> onGrant = granted::add;
        java.util.function.Consumer<com.cyberday1.neoorigins.api.event.PowerRevokedEvent> onRevoke = revoked::add;
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(com.cyberday1.neoorigins.api.event.PowerGrantedEvent.class, onGrant);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(com.cyberday1.neoorigins.api.event.PowerRevokedEvent.class, onRevoke);
        try {
            ServerPlayer sp = join();
            var plusSix = com.cyberday1.neoorigins.data.PowerDataManager.INSTANCE.getPower(PLUS_SIX);
            NeoOriginsAPI.grantPower(sp, PLUS_SIX, MOD_A);
            var g = granted.stream().filter(e -> e.getPowerId().equals(PLUS_SIX)).findFirst().orElseThrow();
            assertTrue(g.getPower() == plusSix);
            assertTrue(g.getPowerType() == plusSix.type());
            assertTrue(g.getConfig() == plusSix.config());

            NeoOriginsAPI.revokePower(sp, PLUS_SIX, MOD_A);
            var r = revoked.stream().filter(e -> e.getPowerId().equals(PLUS_SIX)).findFirst().orElseThrow();
            assertTrue(r.getConfig() == plusSix.config(), "a revoke must still carry the config");

            // The origin-change path: abyssal's armor is granted, then revoked on a switch to human.
            var armor = com.cyberday1.neoorigins.data.PowerDataManager.INSTANCE.getPower(ABYSSAL_ARMOR);
            NeoOriginsAPI.setOrigin(sp, ORIGIN, ABYSSAL);
            assertTrue(granted.stream().anyMatch(e -> e.getPower() == armor && e.getConfig() == armor.config()));
            NeoOriginsAPI.setOrigin(sp, ORIGIN, HUMAN);
            assertTrue(revoked.stream().anyMatch(e -> e.getPower() == armor && e.getPowerType() == armor.type()));
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(onGrant);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(onRevoke);
        }
    }

    private ServerPlayer join() {
        ServerPlayer sp = PlayerLifecycle.realPlayer(server);
        // 26.2+ throws on getId() before the level assigns one; the morph sync reads it.
        sp.setId(++nextId);
        sp.connection = Mockito.mock(ServerGamePacketListenerImpl.class);
        return sp;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("neoorigins", path);
    }

    private int nextId = 0;

    /**
     * Deep stubs, except for a call that takes an entity: a recorded deep stub makes Mockito
     * compare the next player against the last with equals(), which throws on 26.2+ before the
     * level has assigned an ID. Those calls get a fresh, unrecorded deep mock (as UniqueOriginClaimsTest).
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
}
