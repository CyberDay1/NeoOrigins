package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.api.origin.Impact;
import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.api.origin.OriginTierOverlay;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.cyberday1.neoorigins.service.EventPowerIndex.Event.CHOSEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.*;

class LegacyCallbackLifecycleTest {
    private final ServerPlayer player = PlayerLifecycle.player();

    @AfterEach
    void disconnect() {
        PlayerLifecycle.logout(player);
    }

    @ParameterizedTest
    @ValueSource(strings = {"origins", "apoli", "apace", "apugli"})
    void onlySelectionFiresChosenAndRepeatedGrantsReplaceTheHandler(String namespace) {
        var power = callback("gift", namespace, """
            {"entity_action_chosen":[{"type":"origins:heal","amount":1},{"type":"neoorigins:heal","amount":2}],
             "entity_action_gained":{"type":"neoorigins:heal","amount":3},
             "added_action":{"type":"neoorigins:heal","amount":4},
             "removed_action":{"type":"neoorigins:heal","amount":5}}
            """);
        PlayerLifecycle.grant(power, player);
        PlayerLifecycle.grant(power, player);
        verify(player, times(2)).heal(3f);
        verify(player, times(2)).heal(4f);
        verify(player, never()).heal(1f);
        assertEquals(1, EventPowerIndex.handlerCount(player, CHOSEN));
        PlayerLifecycle.logout(player);
        assertEquals(0, EventPowerIndex.handlerCount(player, CHOSEN));
        verify(player, never()).heal(5f);
        PlayerLifecycle.login(power, player);
        PlayerLifecycle.respawn(power, player);
        verify(player, times(3)).heal(3f);
        verify(player, times(3)).heal(4f);
        verify(player, never()).heal(1f);

        EventPowerIndex.dispatch(player, CHOSEN);
        var order = inOrder(player);
        order.verify(player).heal(1f);
        order.verify(player).heal(2f);
        PlayerLifecycle.revoke(power, player);
        verify(player).heal(5f);
        assertEquals(0, EventPowerIndex.handlerCount(player, CHOSEN));
        EventPowerIndex.dispatch(player, CHOSEN);
        verify(player).heal(1f);
        verify(player).heal(2f);
    }

    @Test
    void addedInitializesSettingsOnGrantAndLoginWithoutWaitingForChoice() {
        var power = callback("setup", "origins", """
            {"entity_action_added":{"type":"origins:heal","amount":1},
             "entity_action_chosen":{"type":"origins:heal","amount":2}}
            """);
        PlayerLifecycle.grant(power, player);
        verify(player).heal(1f);
        verify(player, never()).heal(2f);
        EventPowerIndex.dispatch(player, CHOSEN);
        PlayerLifecycle.relog(power, player);
        verify(player, times(2)).heal(1f);
        verify(player).heal(2f);
    }

    @Test
    void deferredChoiceFollowsTheOwningLayerAndCurrentTier() {
        var originId = id("origin");
        var classId = id("class");
        var powerId = id("gift");
        var power = callback("gift", "origins", """
            {"entity_action_chosen":{"type":"neoorigins:heal","amount":1}}
            """);
        var data = new PlayerOriginData();
        when(player.getData(OriginAttachments.originData())).thenReturn(data);
        var manager = OriginDataManager.INSTANCE;
        var saved = manager.getOrigins();
        try {
            manager.setClientData(Map.of(
                originId, origin(originId, List.of(powerId), List.of(new OriginTierOverlay(2, List.of(), List.of(powerId)))),
                classId, origin(classId, List.of(), List.of())));
            PlayerLifecycle.grant(power, player);
            EventPowerIndex.dispatch(player, CHOSEN, classId);
            EventPowerIndex.dispatch(player, CHOSEN, id("unknown"));
            verify(player, never()).heal(1f);
            EventPowerIndex.dispatch(player, CHOSEN, originId);
            verify(player).heal(1f);
            data.setEvolutionTier(2);
            EventPowerIndex.dispatch(player, CHOSEN, originId);
            verify(player).heal(1f);
        } finally {
            manager.setClientData(saved);
        }
    }

    @Test
    void optInUsesTheOldGrantOrderWithoutDoubleFiringOnChoice() {
        PowerHolder<?> power;
        try (var config = Mockito.mockStatic(AdminConfig.class)) {
            config.when(() -> AdminConfig.chosenOnGrant("test:old")).thenReturn(true);
            power = callback("old", "origins", """
                {"entity_action_chosen":{"type":"neoorigins:heal","amount":1},
                 "entity_action_gained":{"type":"neoorigins:heal","amount":2}}
                """);
        }
        PlayerLifecycle.grant(power, player);
        EventPowerIndex.dispatch(player, CHOSEN);
        PlayerLifecycle.relog(power, player);
        var order = inOrder(player);
        for (int i = 0; i < 2; i++) {
            order.verify(player).heal(1f);
            order.verify(player).heal(2f);
        }
        verify(player, times(2)).heal(1f);
        assertEquals(0, EventPowerIndex.handlerCount(player, CHOSEN));
    }

    @Test
    void respawnAndRemovalAliasesRemainIndependentOfChoice() {
        var power = callback("other", "apoli", """
            {"respawn_entity_action":{"type":"neoorigins:heal","amount":1},
             "respawn_action":{"type":"neoorigins:heal","amount":2},
             "entity_action_lost":{"type":"neoorigins:heal","amount":3},
             "entity_action_removed":{"type":"neoorigins:heal","amount":4},
             "removed_action":{"type":"neoorigins:heal","amount":5}}
            """);
        PlayerLifecycle.grant(power, player);
        assertEquals(0, EventPowerIndex.handlerCount(player, CHOSEN));
        PlayerLifecycle.respawn(power, player);
        PlayerLifecycle.revoke(power, player);
        var order = inOrder(player);
        for (int i = 1; i <= 5; i++) order.verify(player).heal((float) i);
    }

    private static PowerHolder<CompatPower.Config> callback(String path, String namespace, String fields) {
        var json = JsonParser.parseString(fields).getAsJsonObject();
        json.addProperty("type", namespace + ":action_on_callback");
        var config = OriginsCompatPowerLoader.compileForTest(id(path), OriginsFormatDetector.normalizePowerType(json), json);
        assertNotNull(config);
        return new PowerHolder<>(id(path), CompatPower.INSTANCE, config, Component.empty(), Component.empty());
    }

    private static Origin origin(ResourceLocation id, List<ResourceLocation> powers, List<OriginTierOverlay> overlays) {
        return new Origin(id, powers, ItemStack.EMPTY, Impact.NONE, 0, false, false, Component.empty(),
            Component.empty(), List.of(), Optional.empty(), overlays, Optional.empty(), Optional.empty());
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("test", path);
    }

    @ParameterizedTest
    @ValueSource(strings = {"origins", "apace"})
    void landingReadsSavedStateAndRunsNestedActionsBeforeReset(String namespace) {
        var key = id("landing");
        String marker = key + "/_airborne";
        var state = new CompatAttachments.ResourceState();
        state.set(marker, 1);
        when(player.getData(CompatAttachments.resourceState())).thenReturn(state);
        when(player.onGround()).thenReturn(true, true, false, false, true, true);
        doAnswer(call -> {
            assertEquals(1, state.get(marker, -1));
            return null;
        }).when(player).heal(2f);
        var json = JsonParser.parseString("""
            {"entity_action":{"type":"origins:and","actions":[
              {"type":"origins:heal","amount":2},{"type":"origins:heal","amount":3}
            ]}}
            """).getAsJsonObject();
        var config = OriginsCompatPowerLoader.compileForTest(key, namespace + ":action_on_land", json);
        assertNotNull(config);
        for (int expected : new int[]{0, 0, 1, 1, 0, 0}) {
            config.onTick().accept(player);
            assertEquals(expected, state.get(marker, -1));
        }
        var order = inOrder(player);
        order.verify(player).heal(2f);
        order.verify(player).heal(3f);
        order.verify(player).heal(2f);
        order.verify(player).heal(3f);
        verify(player, times(2)).heal(2f);
        verify(player, times(2)).heal(3f);
    }

    @Test
    void builtInFallbacksReturnFreshDefinitionsAcrossReloads() {
        var defaults = OriginsCompatPowerLoader.WELL_KNOWN;
        assertNotNull(defaults.get("origins:fresh_air"));
        defaults.forEach((name, create) -> {
            var first = create.get();
            var expected = first.deepCopy();
            first.addProperty("type", "test:replacement");
            assertEquals(expected, create.get(), name);
        });
    }
}
