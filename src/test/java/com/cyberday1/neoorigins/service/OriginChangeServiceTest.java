package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.api.NeoOriginsAPI;
import com.cyberday1.neoorigins.api.event.OriginChangedEvent;
import com.cyberday1.neoorigins.api.origin.OriginLayer;
import com.cyberday1.neoorigins.api.origin.SetOriginResult;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.compat.kubejs.KubeJSEventBridge;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.data.GlobalPowerSetDataManager;
import com.cyberday1.neoorigins.event.PlayerLifecycleEvents;
import com.cyberday1.neoorigins.config.GameplayConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.OriginClaimsData;
import com.cyberday1.neoorigins.network.NeoOriginsNetwork;
import com.cyberday1.neoorigins.network.payload.ChooseOriginPayload;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.storage.SavedDataStorage;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shared origin-change path behind the API, /neoorigins set and reset, and the picker. */
class OriginChangeServiceTest {

    private static final Identifier ORIGIN = id("origin");
    private static final Identifier CLASS = id("class");
    private static final Identifier HUMAN = id("human");
    private static final Identifier MERLING = id("merling");
    private static final Identifier WARRIOR = id("class_warrior");

    private static Map<Identifier, OriginLayer> priorLayers;
    private static List<OriginLayer> priorSorted;
    private static List<? extends String> priorUnique;
    private static boolean loadedAdmin;
    private static boolean loadedToggles;

    private MinecraftServer server;
    private OriginClaimsData claims;
    private final List<OriginChangedEvent> events = new ArrayList<>();
    private boolean cancelAll;
    private Identifier redirect;
    private final Consumer<OriginChangedEvent> listener = e -> {
        events.add(e);
        if (redirect != null) e.setNewOrigin(redirect);
        if (cancelAll) e.setCanceled(true);
    };

    @BeforeAll
    static void loadWorld() {
        RealDatapack.load();
        // In 26.x the reload normally supplies components after bare bootstrap.
        var empty = net.minecraft.core.component.DataComponentMap.EMPTY;
        com.cyberday1.neoorigins.content.ModItems.ORB_OF_ORIGIN.get().builtInRegistryHolder().bindComponents(empty);
        com.cyberday1.neoorigins.content.ModItems.ORB_OF_CLASS.get().builtInRegistryHolder().bindComponents(empty);
        net.minecraft.world.item.Items.EMERALD.builtInRegistryHolder().bindComponents(empty);
        // The archer replacement also grants its starting equipment.
        net.minecraft.world.item.Items.BOW.builtInRegistryHolder().bindComponents(empty);
        net.minecraft.world.item.Items.ARROW.builtInRegistryHolder().bindComponents(
            net.minecraft.core.component.DataComponentMap.builder()
                .set(net.minecraft.core.component.DataComponents.MAX_STACK_SIZE, 64).build());
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        loadedToggles = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
        priorUnique = List.copyOf(AdminConfig.UNIQUE_ORIGIN_LAYERS.get());
        priorLayers = LayerDataManager.INSTANCE.getLayers();
        priorSorted = LayerDataManager.INSTANCE.getSortedLayers();
        var shipped = RealDatapack.layers();
        LayerDataManager.INSTANCE.setClientData(shipped.getLayers(), shipped.getSortedLayers());
    }

    @AfterAll
    static void restoreWorld() {
        LayerDataManager.INSTANCE.setClientData(priorLayers, priorSorted);
        AdminConfig.UNIQUE_ORIGIN_LAYERS.set(priorUnique);
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
        if (loadedToggles) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
    }

    @BeforeEach
    void freshServer() {
        server = Mockito.mock(MinecraftServer.class, Mockito.RETURNS_DEEP_STUBS);
        claims = new OriginClaimsData();
        ServerLevel overworld = Mockito.mock(ServerLevel.class);
        SavedDataStorage storage = Mockito.mock(SavedDataStorage.class);
        Mockito.when(server.overworld()).thenReturn(overworld);
        Mockito.when(overworld.getDataStorage()).thenReturn(storage);
        Mockito.doReturn(claims).when(storage).computeIfAbsent(Mockito.any());
        Mockito.when(server.getPlayerList().getPlayers()).thenReturn(List.of());
        AdminConfig.UNIQUE_ORIGIN_LAYERS.set(List.of());
        NeoForge.EVENT_BUS.addListener(OriginChangedEvent.class, listener);
    }

    @AfterEach
    void unhook() {
        NeoForge.EVENT_BUS.unregister(listener);
    }

    @Test
    void setOriginSetsTheLayerAndFiresTheEvent() {
        ServerPlayer sp = join();
        assertEquals(Optional.empty(), NeoOriginsAPI.getOrigin(sp, ORIGIN));

        assertEquals(SetOriginResult.SUCCESS, NeoOriginsAPI.setOrigin(sp, ORIGIN, HUMAN));
        assertEquals(Optional.of(HUMAN), NeoOriginsAPI.getOrigin(sp, ORIGIN));
        assertEquals(1, events.size(), "setOrigin must fire OriginChangedEvent");
        assertEquals(HUMAN, events.get(0).getNewOrigin());

        assertEquals(SetOriginResult.UNCHANGED, NeoOriginsAPI.setOrigin(sp, ORIGIN, HUMAN));
        assertEquals(SetOriginResult.UNKNOWN_LAYER, NeoOriginsAPI.setOrigin(sp, id("no_such_layer"), HUMAN));
        assertEquals(SetOriginResult.UNKNOWN_ORIGIN, NeoOriginsAPI.setOrigin(sp, ORIGIN, id("no_such_origin")));
        assertThrows(UnsupportedOperationException.class, () -> NeoOriginsAPI.getOrigins(sp).clear(),
            "getOrigins must not expose the live map");
    }

    @Test
    void aListenerCancelsANormalChangeButNotAnAdminOne() {
        ServerPlayer sp = join();
        cancelAll = true;

        assertEquals(SetOriginResult.CANCELLED, NeoOriginsAPI.setOrigin(sp, ORIGIN, HUMAN));
        assertEquals(Optional.empty(), NeoOriginsAPI.getOrigin(sp, ORIGIN));

        assertEquals(SetOriginResult.SUCCESS, OriginChangeService.set(sp, ORIGIN, HUMAN, OriginChangeService.Mode.ADMIN));
        assertEquals(Optional.of(HUMAN), NeoOriginsAPI.getOrigin(sp, ORIGIN), "an admin set was cancelled");
        assertEquals(2, events.size(), "the admin set must still fire the event");
    }

    @Test
    void aClaimedUniqueOriginIsRefusedUnlessAdmin() {
        AdminConfig.UNIQUE_ORIGIN_LAYERS.set(List.of(ORIGIN.toString()));
        UUID rival = UUID.randomUUID();
        claims.claim(ORIGIN, MERLING, rival);
        ServerPlayer sp = join();

        assertEquals(SetOriginResult.CLAIMED, NeoOriginsAPI.setOrigin(sp, ORIGIN, MERLING));
        assertEquals(rival, claims.getOwner(ORIGIN, MERLING));

        assertEquals(SetOriginResult.SUCCESS, OriginChangeService.set(sp, ORIGIN, MERLING, OriginChangeService.Mode.ADMIN));
        assertEquals(sp.getUUID(), claims.getOwner(ORIGIN, MERLING), "an admin set takes over the claim");

        assertEquals(SetOriginResult.SUCCESS, NeoOriginsAPI.setOrigin(sp, ORIGIN, HUMAN));
        assertEquals(null, claims.getOwner(ORIGIN, MERLING), "leaving a unique origin must release it");
    }

    @Test
    void anUpgradeDoesNotTakeAUniqueOriginAnotherPlayerHolds() {
        AdminConfig.UNIQUE_ORIGIN_LAYERS.set(List.of(ORIGIN.toString()));
        UUID rival = UUID.randomUUID();
        claims.claim(ORIGIN, MERLING, rival);
        ServerPlayer sp = join();
        NeoOriginsAPI.setOrigin(sp, ORIGIN, HUMAN);

        // Advancement upgrades go through change(NORMAL).
        var outcome = OriginChangeService.change(sp, ORIGIN, MERLING, OriginChangeService.Mode.NORMAL, true);
        assertEquals(SetOriginResult.CLAIMED, outcome.result());
        assertEquals(null, outcome.origin());
        assertEquals(Optional.of(HUMAN), NeoOriginsAPI.getOrigin(sp, ORIGIN));
        assertEquals(rival, claims.getOwner(ORIGIN, MERLING), "the upgrade took another player's claim");
        assertEquals(sp.getUUID(), claims.getOwner(ORIGIN, HUMAN), "the refused upgrade dropped the player's own claim");
    }

    @Test
    void clearingOneLayerKeepsTheOtherLayerAndDynamicGrants() {
        ServerPlayer sp = join();
        NeoOriginsAPI.setOrigin(sp, ORIGIN, HUMAN);
        NeoOriginsAPI.setOrigin(sp, CLASS, WARRIOR);
        PlayerOriginData data = sp.getData(OriginAttachments.originData());
        Identifier granted = id("test_dynamic_grant");
        data.addDynamicGrant(granted);

        assertTrue(NeoOriginsAPI.clearOrigin(sp, CLASS));
        assertEquals(Map.of(ORIGIN, HUMAN), NeoOriginsAPI.getOrigins(sp));
        assertTrue(data.getDynamicGrantedPowers().contains(granted), "a single-layer clear dropped a dynamic grant");
        assertFalse(NeoOriginsAPI.clearOrigin(sp, CLASS), "an empty layer reports nothing cleared");

        OriginChangeService.clearAll(sp);
        assertTrue(NeoOriginsAPI.getOrigins(sp).isEmpty());
        assertFalse(data.getDynamicGrantedPowers().contains(granted), "a full reset keeps wiping dynamic grants");
    }

    @Test
    void thePickerStillSetsTheOriginThroughTheService() throws Exception {
        ServerPlayer sp = join();
        choose(sp, ORIGIN, HUMAN);
        assertEquals(Optional.of(HUMAN), NeoOriginsAPI.getOrigin(sp, ORIGIN), "the picker no longer sets the origin");
        assertEquals(1, events.size(), "the picker must fire OriginChangedEvent exactly once");

        cancelAll = true;
        events.clear();
        ServerPlayer other = join();
        choose(other, ORIGIN, HUMAN);
        assertEquals(Optional.empty(), NeoOriginsAPI.getOrigin(other, ORIGIN), "a listener could not cancel a pick");
    }

    @Test
    void deferredPickerKeepsEquippedClassAndAddonThroughSaveAndCancel() throws Exception {
        var sp = join();
        var data = sp.getData(OriginAttachments.originData());
        data.setOrigin(ORIGIN, HUMAN);
        data.setOrigin(CLASS, WARRIOR);
        data.setHadAllOrigins(true);
        var grant = new PlayerOriginData.PowerGrant(id("air_mage_mana"), id("addon"), CLASS);
        data.addPowerGrant(grant);
        NeoOriginsNetwork.beginLayerPicker(sp, List.of(CLASS), true, 2, null, null);

        var ops = com.mojang.serialization.JsonOps.INSTANCE;
        var record = PlayerOriginData.CODEC.encodeStart(ops, data).getOrThrow();
        var saved = PlayerOriginData.CODEC.parse(ops, record).getOrThrow();
        assertEquals(WARRIOR, saved.getOrigin(CLASS));
        assertTrue(saved.isHadAllOrigins());
        assertEquals(List.of(grant), saved.getPowerGrants());
        assertFalse(saved.isPendingAdminReselect());

        choose(sp, ORIGIN, MERLING); // A scoped picker cannot authorize a different layer.
        assertTrue(events.isEmpty());
        PlayerLifecycle.logout(sp);
        assertFalse(data.isPendingAdminReselect());
        assertFalse(data.isPendingLayerPickerCommit());
        assertEquals(WARRIOR, data.getOrigin(CLASS));
        assertEquals(List.of(grant), data.getPowerGrants());
        assertEquals(HUMAN, data.getOrigin(ORIGIN));
    }

    @Test
    void rejectedOrbPreservesOriginClaimsEvolutionAndPayment() throws Exception {
        AdminConfig.UNIQUE_ORIGIN_LAYERS.set(List.of(ORIGIN.toString()));
        var sp = join();
        var data = sp.getData(OriginAttachments.originData());
        data.setOrigin(ORIGIN, HUMAN);
        data.setHadAllOrigins(true);
        data.setEvolutionTier(2);
        claims.claim(ORIGIN, HUMAN, sp.getUUID());
        sp.experienceLevel = 10;
        var orbs = new net.minecraft.world.item.ItemStack(
            com.cyberday1.neoorigins.content.ModItems.ORB_OF_ORIGIN.get(), 2);
        sp.getInventory().setItem(0, orbs);
        data.setPendingOrbCommit(true);
        cancelAll = true;
        choose(sp, ORIGIN, MERLING);
        assertEquals(HUMAN, events.getFirst().getOldOrigin());
        cancelAll = false;
        redirect = id("avian");
        claims.claim(ORIGIN, redirect, UUID.randomUUID());
        choose(sp, ORIGIN, MERLING);
        assertEquals(HUMAN, data.getOrigin(ORIGIN));
        assertEquals(sp.getUUID(), claims.getOwner(ORIGIN, HUMAN));
        assertEquals(2, data.getEvolutionTier());
        assertEquals(10, sp.experienceLevel);
        assertEquals(0, data.getOrbUseCount());
        assertEquals(2, orbs.getCount());
        assertTrue(data.isPendingOrbCommit());

        redirect = null;
        choose(sp, ORIGIN, MERLING);
        assertEquals(MERLING, data.getOrigin(ORIGIN));
        assertEquals(HUMAN, events.getLast().getOldOrigin());
        assertEquals(0, data.getEvolutionTier());
        assertEquals(1, data.getOrbUseCount());
        assertEquals(1, orbs.getCount());
        assertFalse(data.isPendingOrbCommit());
        assertEquals(null, claims.getOwner(ORIGIN, HUMAN));
        assertEquals(sp.getUUID(), claims.getOwner(ORIGIN, MERLING));
    }

    @Test
    void uniqueClassReplacementReleasesOldClaimOnlyAfterApproval() throws Exception {
        AdminConfig.UNIQUE_ORIGIN_LAYERS.set(List.of(CLASS.toString()));
        var sp = join();
        var data = sp.getData(OriginAttachments.originData());
        data.setOrigin(CLASS, WARRIOR);
        data.setHadAllOrigins(true);
        claims.claim(CLASS, WARRIOR, sp.getUUID());
        sp.experienceLevel = 6;
        var costItem = net.minecraft.world.item.Items.EMERALD;
        var items = new net.minecraft.world.item.ItemStack(costItem, 2);
        sp.getInventory().setItem(0, items);
        var archer = id("class_archer");
        NeoOriginsNetwork.beginLayerPicker(sp, List.of(CLASS), true, 2, costItem, null);
        cancelAll = true;
        choose(sp, CLASS, archer);
        assertEquals(WARRIOR, data.getOrigin(CLASS));
        assertEquals(sp.getUUID(), claims.getOwner(CLASS, WARRIOR));
        assertEquals(2, items.getCount());
        assertEquals(6, sp.experienceLevel);
        cancelAll = false;
        choose(sp, CLASS, archer);
        assertEquals(WARRIOR, events.getLast().getOldOrigin());
        assertEquals(archer, data.getOrigin(CLASS));
        assertEquals(sp.getUUID(), claims.getOwner(CLASS, archer));
        assertEquals(null, claims.getOwner(CLASS, WARRIOR));
        var next = join();
        choose(next, CLASS, WARRIOR);
        assertEquals(next.getUUID(), claims.getOwner(CLASS, WARRIOR));
        var ops = com.mojang.serialization.JsonOps.INSTANCE;
        var record = OriginClaimsData.CODEC.encodeStart(ops, claims).getOrThrow();
        var restored = OriginClaimsData.CODEC.parse(ops, record).getOrThrow();
        assertEquals(next.getUUID(), restored.getOwner(CLASS, WARRIOR));
        assertEquals(sp.getUUID(), restored.getOwner(CLASS, archer));
        assertEquals(1, items.getCount());
        assertEquals(4, sp.experienceLevel);
        assertFalse(data.isPendingAdminReselect());
        assertFalse(data.isPendingLayerPickerCommit());
    }

    @Test
    void missingDeferredPaymentCannotChangeClass() throws Exception {
        var sp = join();
        var data = sp.getData(OriginAttachments.originData());
        data.setOrigin(CLASS, WARRIOR);
        data.setHadAllOrigins(true);
        sp.experienceLevel = 4;
        NeoOriginsNetwork.beginLayerPicker(sp, List.of(CLASS), true, 2, net.minecraft.world.item.Items.EMERALD, null);
        choose(sp, CLASS, id("class_archer"));
        assertEquals(WARRIOR, data.getOrigin(CLASS));
        assertEquals(4, sp.experienceLevel);
        assertFalse(data.isPendingAdminReselect());
    }

    @Test
    void anImmediateRepickClearsOnlyItsLayerAndKeepsPriorCompletion() throws Exception {
        var sp = join();
        var data = sp.getData(OriginAttachments.originData());
        data.setOrigin(ORIGIN, MERLING);
        data.setOrigin(CLASS, WARRIOR);
        data.setHadAllOrigins(true);
        NeoOriginsNetwork.beginLayerPicker(sp, List.of(CLASS), false, 0, null, null);
        assertTrue(data.isHadAllOrigins());
        assertFalse(data.hasOriginForLayer(CLASS));
        try (var spawn = Mockito.mockStatic(OriginSpawnService.class)) {
            choose(sp, CLASS, WARRIOR);
            assertEquals(WARRIOR, data.getOrigin(CLASS));
            assertEquals(MERLING, data.getOrigin(ORIGIN));
            spawn.verifyNoInteractions();
        }
    }

    @Test
    void multiLayerPickerPaysOnceAndCancelsOnlyUnconfirmedChoices() throws Exception {
        var sp = join();
        var data = sp.getData(OriginAttachments.originData());
        data.setOrigin(ORIGIN, HUMAN);
        data.setOrigin(CLASS, WARRIOR);
        data.setHadAllOrigins(true);
        var item = net.minecraft.world.item.Items.EMERALD;
        var stack = new net.minecraft.world.item.ItemStack(item, 3);
        sp.getInventory().setItem(0, stack);
        sp.experienceLevel = 10;
        NeoOriginsNetwork.beginLayerPicker(sp, List.of(ORIGIN, CLASS), true, 2, item, null);
        choose(sp, ORIGIN, MERLING);
        assertFalse(data.isPendingAdminReselect(ORIGIN));
        assertTrue(data.isPendingAdminReselect(CLASS));
        choose(sp, CLASS, id("class_archer"));
        assertEquals(MERLING, data.getOrigin(ORIGIN));
        assertEquals(id("class_archer"), data.getOrigin(CLASS));
        assertFalse(data.isPendingAdminReselect());
        assertEquals(8, sp.experienceLevel);
        assertEquals(2, stack.getCount());

        NeoOriginsNetwork.beginLayerPicker(sp, List.of(ORIGIN, CLASS), true, 2, item, null);
        choose(sp, ORIGIN, HUMAN);
        data.cancelPicker();
        assertEquals(HUMAN, data.getOrigin(ORIGIN));
        assertEquals(id("class_archer"), data.getOrigin(CLASS));
        assertFalse(data.isPendingAdminReselect());
        assertEquals(6, sp.experienceLevel);
        assertEquals(1, stack.getCount());
    }

    @Test
    void aParentChangeReleasesAnUnavailableDependentClaimAndEndsTheScope() throws Exception {
        AdminConfig.UNIQUE_ORIGIN_LAYERS.set(List.of(CLASS.toString()));
        var layers = LayerDataManager.INSTANCE;
        var before = layers.getLayers();
        var order = layers.getSortedLayers();
        var parent = layers.getLayer(ORIGIN);
        var condition = new com.cyberday1.neoorigins.api.origin.OriginCondition.OriginCheck(ORIGIN, HUMAN, false);
        var child = new com.cyberday1.neoorigins.api.origin.ConditionedOrigin(WARRIOR, Optional.of(condition));
        var layer = new OriginLayer(CLASS, parent.order() + 1, List.of(child), true,
            net.minecraft.network.chat.Component.literal("Class"), true, Optional.empty(), false, false, List.of());
        try {
            layers.setClientData(Map.of(ORIGIN, parent, CLASS, layer), List.of(parent, layer));
            var sp = join();
            var data = sp.getData(OriginAttachments.originData());
            data.setOrigin(ORIGIN, HUMAN);
            data.setOrigin(CLASS, WARRIOR);
            data.setHadAllOrigins(true);
            claims.claim(CLASS, WARRIOR, sp.getUUID());
            NeoOriginsNetwork.beginLayerPicker(sp, List.of(ORIGIN, CLASS), true, 0, null, null);
            choose(sp, ORIGIN, MERLING);
            assertEquals(MERLING, data.getOrigin(ORIGIN));
            assertFalse(data.hasOriginForLayer(CLASS));
            assertEquals(null, claims.getOwner(CLASS, WARRIOR));
            assertFalse(data.isPendingAdminReselect());
        } finally {
            layers.setClientData(before, order);
        }
    }

    @Test
    void originChosenTracksEmptyLayersAcrossOrbUsesCancellationAndRelog() throws Exception {
        var sp = join();
        var data = sp.getData(OriginAttachments.originData());
        try (var bridge = Mockito.mockStatic(KubeJSEventBridge.class)) {
            choose(sp, ORIGIN, HUMAN);
            choose(sp, CLASS, WARRIOR);
            bridge.verify(() -> KubeJSEventBridge.fireOriginChosen(sp, ORIGIN, HUMAN));
            bridge.verify(() -> KubeJSEventBridge.fireOriginChosen(sp, CLASS, WARRIOR));
            bridge.clearInvocations();
            data.setHadAllOrigins(true);
            NeoOriginsNetwork.beginLayerPicker(sp, List.of(CLASS), true, 0, null, null);
            data.cancelPicker();
            var ops = com.mojang.serialization.JsonOps.INSTANCE;
            var saved = PlayerOriginData.CODEC.encodeStart(ops, data).getOrThrow();
            var back = join();
            var loaded = PlayerOriginData.CODEC.parse(ops, saved).getOrThrow();
            back.setData(OriginAttachments.originData(), loaded);
            assertEquals(WARRIOR, loaded.getOrigin(CLASS));
            assertFalse(loaded.isPendingAdminReselect());

            back.experienceLevel = 10;
            var items = com.cyberday1.neoorigins.content.ModItems.ORB_OF_ORIGIN.get();
            back.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(items));
            loaded.setPendingOrbCommit(true);
            choose(back, ORIGIN, MERLING);
            var orb = com.cyberday1.neoorigins.content.ModItems.ORB_OF_CLASS.get();
            back.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(orb));
            NeoOriginsNetwork.beginLayerPicker(back, List.of(CLASS), true, 0, orb, null);
            choose(back, CLASS, id("class_archer"));
            assertEquals(MERLING, loaded.getOrigin(ORIGIN));
            assertEquals(id("class_archer"), loaded.getOrigin(CLASS));
            bridge.verify(() -> KubeJSEventBridge.fireOriginChosen(
                Mockito.any(), Mockito.any(), Mockito.any()), Mockito.never());

            // Explicit immediate mode clears the layer. A successful UI pick can fire again.
            NeoOriginsNetwork.beginLayerPicker(back, List.of(CLASS), false, 0, null, null);
            cancelAll = true;
            choose(back, CLASS, WARRIOR);
            bridge.verify(() -> KubeJSEventBridge.fireOriginChosen(back, CLASS, WARRIOR), Mockito.never());
            cancelAll = false;
            choose(back, CLASS, WARRIOR);
            bridge.verify(() -> KubeJSEventBridge.fireOriginChosen(back, CLASS, WARRIOR));
        }
    }

    @Test
    void forcedArcherReceivesOneBowAndRetainsGlobalPowerAcrossDeathRerolls() throws Exception {
        var layers = LayerDataManager.INSTANCE;
        var before = layers.getLayers();
        var order = layers.getSortedLayers();
        var archer = id("class_archer");
        var child = new com.cyberday1.neoorigins.api.origin.ConditionedOrigin(archer, Optional.empty());
        var layer = new OriginLayer(CLASS, 1, List.of(child), true,
            net.minecraft.network.chat.Component.literal("Class"), true, Optional.empty(), false, false, List.of());
        var global = id("avian_evolved_hp");
        var manager = GlobalPowerSetDataManager.INSTANCE;
        var previous = manager.getSets();
        var field = manager.getClass().getDeclaredField("sets");
        field.setAccessible(true);
        boolean loaded = InMemoryConfig.loadIfAbsent(GameplayConfig.SPEC);
        var mode = GameplayConfig.RANDOM_MODE.get();
        boolean skip = GameplayConfig.SKIP_INITIAL_SELECTION.get();
        boolean auto = GameplayConfig.AUTO_HUMAN.get();
        try (var ignored = Mockito.mockStatic(OriginSpawnService.class)) {
            layers.setClientData(Map.of(CLASS, layer), List.of(layer));
            field.set(manager, List.of(new com.cyberday1.neoorigins.api.global_power.GlobalPowerSet(
                id("test_global"), List.of(), List.of(global), 0)));
            GameplayConfig.SKIP_INITIAL_SELECTION.set(false);
            GameplayConfig.AUTO_HUMAN.set(false);
            GameplayConfig.RANDOM_MODE.set(GameplayConfig.RandomMode.FIRST_JOIN);
            var player = Mockito.spy(join());
            Mockito.doReturn(true).when(player).addItem(Mockito.any());
            GlobalPowerService.reconcilePlayer(player);
            var check = PlayerLifecycleEvents.class.getDeclaredMethod("checkAndPromptOrigin", ServerPlayer.class);
            check.setAccessible(true);
            check.invoke(null, player);
            var data = player.getData(OriginAttachments.originData());
            assertEquals(archer, data.getOrigin(CLASS));
            assertTrue(data.isHadAllOrigins());
            assertTrue(data.hasGrantedEquipment("class_archer_starting_bow"));
            assertTrue(data.hasGlobalGrant(global));
            GameplayConfig.RANDOM_MODE.set(GameplayConfig.RandomMode.EVERY_DEATH);
            var respawn = Mockito.mock(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent.class);
            Mockito.when(respawn.getEntity()).thenReturn(player);
            for (int i = 0; i < 2; i++) {
                PlayerLifecycleEvents.onPlayerRespawn(respawn);
                assertEquals(archer, data.getOrigin(CLASS));
                assertTrue(data.isHadAllOrigins());
                assertTrue(data.hasGlobalGrant(global));
                assertTrue(data.hasDynamicGrant(global));
                assertTrue(ActiveOriginService.activePowerIds(player).contains(global));
            }
            check.invoke(null, player);
            Mockito.verify(player, Mockito.times(1)).addItem(Mockito.argThat(
                item -> item.getItem() == net.minecraft.world.item.Items.BOW));
        } finally {
            field.set(manager, previous);
            layers.setClientData(before, order);
            GameplayConfig.RANDOM_MODE.set(mode);
            GameplayConfig.SKIP_INITIAL_SELECTION.set(skip);
            GameplayConfig.AUTO_HUMAN.set(auto);
            if (loaded) InMemoryConfig.unload(GameplayConfig.SPEC);
        }
    }

    @Test
    void partialAdminSelectionDefersEquipmentUntilTheLastDecision() throws Exception {
        var player = Mockito.spy(join());
        Mockito.doReturn(true).when(player).addItem(Mockito.any());
        var data = player.getData(OriginAttachments.originData());
        assertEquals(SetOriginResult.SUCCESS, OriginChangeService.set(player, CLASS, id("class_archer"),
            OriginChangeService.Mode.ADMIN));
        assertTrue(!data.isHadAllOrigins());
        assertTrue(!data.hasGrantedEquipment("class_archer_starting_bow"));
        var check = PlayerLifecycleEvents.class.getDeclaredMethod("checkAndPromptOrigin", ServerPlayer.class);
        check.setAccessible(true);
        check.invoke(null, player);
        assertTrue(!data.hasGrantedEquipment("class_archer_starting_bow"));
        assertEquals(SetOriginResult.SUCCESS, OriginChangeService.set(player, ORIGIN, HUMAN,
            OriginChangeService.Mode.ADMIN));
        assertTrue(data.isHadAllOrigins());
        assertTrue(data.hasGrantedEquipment("class_archer_starting_bow"));
        OriginChangeService.completeSelection(player);
        Mockito.verify(player, Mockito.times(1)).addItem(Mockito.argThat(
            item -> item.getItem() == net.minecraft.world.item.Items.BOW));
    }

    @Test
    void automaticChoicesCannotTransferClaimsToCreativeOperators() throws Exception {
        var layers = LayerDataManager.INSTANCE;
        var before = layers.getLayers();
        var order = layers.getSortedLayers();
        var child = new com.cyberday1.neoorigins.api.origin.ConditionedOrigin(HUMAN, Optional.empty());
        var layer = new OriginLayer(ORIGIN, 1, List.of(child), true,
            net.minecraft.network.chat.Component.literal("Origin"), true, Optional.empty(), false, false, List.of());
        AdminConfig.UNIQUE_ORIGIN_LAYERS.set(List.of(ORIGIN.toString()));
        var owner = UUID.randomUUID();
        claims.claim(ORIGIN, HUMAN, owner);
        try {
            layers.setClientData(Map.of(ORIGIN, layer), List.of(layer));
            for (String assignment : List.of("assignAutoHuman", "assignRandomOrigins")) {
                var player = Mockito.spy(join());
                Mockito.doReturn(true).when(player).isCreative();
                Mockito.doReturn(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER).when(player).permissions();
                var assign = PlayerLifecycleEvents.class.getDeclaredMethod(assignment, ServerPlayer.class);
                assign.setAccessible(true);
                assign.invoke(null, player);
                assertEquals(owner, claims.getOwner(ORIGIN, HUMAN), assignment);
                var data = player.getData(OriginAttachments.originData());
                assertTrue(!data.hasOriginForLayer(ORIGIN), assignment);
                if (assignment.equals("assignAutoHuman")) assertTrue(!data.isHadAllOrigins());
            }
        } finally {
            layers.setClientData(before, order);
        }
    }

    @Test
    void ordinaryAndCreativeOperatorPicksRespectClaimsUntilAnAdminSet() throws Exception {
        AdminConfig.UNIQUE_ORIGIN_LAYERS.set(List.of(ORIGIN.toString()));
        var rival = UUID.randomUUID();
        claims.claim(ORIGIN, MERLING, rival);
        var player = Mockito.spy(join());
        choose(player, ORIGIN, MERLING);
        assertEquals(rival, claims.getOwner(ORIGIN, MERLING));
        Mockito.doReturn(true).when(player).isCreative();
        Mockito.doReturn(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER).when(player).permissions();
        choose(player, ORIGIN, MERLING);
        assertEquals(rival, claims.getOwner(ORIGIN, MERLING));
        assertEquals(null, player.getData(OriginAttachments.originData()).getOrigin(ORIGIN));
        var dispatcher = new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
        com.cyberday1.neoorigins.command.OriginCommand.register(dispatcher);
        Mockito.when(player.level().getGameRules()).thenReturn(
            new net.minecraft.world.level.gamerules.GameRules(net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
        var source = player.createCommandSourceStack().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER).withSuppressedOutput();
        dispatcher.execute("neoorigins set @s neoorigins:origin neoorigins:merling", source);
        assertEquals(player.getUUID(), claims.getOwner(ORIGIN, MERLING));
    }

    @Test
    void documentedCommandSetsADisabledAutomatonWithoutReplacingTheClass() throws Exception {
        var toggle = ContentTogglesConfig.ORIGIN_TOGGLES.get("automaton");
        boolean prior = toggle.get();
        try {
            toggle.set(false);
            var player = join();
            var data = player.getData(OriginAttachments.originData());
            data.setOrigin(CLASS, WARRIOR);
            assertTrue(ContentTogglesConfig.isOriginDisabled(id("automaton")));
            var dispatcher = new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
            com.cyberday1.neoorigins.command.OriginCommand.register(dispatcher);
            Mockito.when(player.level().getGameRules()).thenReturn(
                new net.minecraft.world.level.gamerules.GameRules(net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
            var source = player.createCommandSourceStack().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER).withSuppressedOutput();
            dispatcher.execute("neoorigins set @s neoorigins:origin neoorigins:automaton", source);
            assertEquals(id("automaton"), data.getOrigin(ORIGIN));
            assertEquals(WARRIOR, data.getOrigin(CLASS));
        } finally {
            toggle.set(prior);
        }
    }

    private ServerPlayer join() {
        ServerPlayer sp = PlayerLifecycle.realPlayer(server);
        sp.connection = Mockito.mock(ServerGamePacketListenerImpl.class);
        return sp;
    }

    /** The real pick handler, run the way the network thread would run it. */
    private static void choose(ServerPlayer sp, Identifier layer, Identifier origin) throws Exception {
        IPayloadContext ctx = Mockito.mock(IPayloadContext.class);
        Mockito.when(ctx.player()).thenReturn(sp);
        Mockito.when(ctx.enqueueWork(Mockito.any(Runnable.class))).thenAnswer(inv -> {
            ((Runnable) inv.getArgument(0)).run();
            return CompletableFuture.completedFuture(null);
        });
        Method handler = NeoOriginsNetwork.class.getDeclaredMethod(
            "handleChooseOrigin", ChooseOriginPayload.class, IPayloadContext.class);
        handler.setAccessible(true);
        handler.invoke(null, new ChooseOriginPayload(layer, origin), ctx);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("neoorigins", path);
    }
}
