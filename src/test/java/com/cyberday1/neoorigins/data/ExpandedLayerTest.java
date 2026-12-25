package com.cyberday1.neoorigins.data;

import com.cyberday1.neoorigins.api.origin.OriginLayer;
import com.cyberday1.neoorigins.client.ClientOriginState;
import com.cyberday1.neoorigins.compat.CompatAttachments;
import com.cyberday1.neoorigins.network.payload.SyncLayerUnlocksPayload;
import com.cyberday1.neoorigins.network.payload.SyncOriginRegistryPayload;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExpandedLayerTest {
    private static final ResourceLocation MAIN = ResourceLocation.parse("neoorigins:origin");
    private static final ResourceLocation FORMS = ResourceLocation.parse("pack:origin");
    private static final ResourceLocation FOX = ResourceLocation.parse("pack:fox");
    private static final ResourceLocation BASE = ResourceLocation.parse("pack:default");
    private static final ResourceLocation FIRE = ResourceLocation.parse("pack:fire");
    private static final ResourceLocation ICE = ResourceLocation.parse("pack:ice");
    private static final ResourceLocation UNLOCK = ResourceLocation.parse("pack:unlock");

    @AfterEach
    void clearUnlocks() {
        ClientOriginState.setLayerUnlocks(Set.of());
    }

    private static JsonObject json(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    /** Both generations of the pack use the same layer path as the main origin. */
    private static LayerDataManager layers(int order) {
        var input = new HashMap<ResourceLocation, JsonObject>();
        input.put(MAIN, json("""
            {"order":1, "origins":["pack:fox","pack:element"]}
            """));
        input.put(ResourceLocation.parse("addon:origin"), json("""
            {"origins":["addon:other"]}
            """));
        String parent = """
            {"type":"origins:or","conditions":[
              {"type":"origins:origin","layer":"origins:origin","origin":"pack:fox"},
              {"type":"origins:origin","layer":"origins:origin","origin":"pack:element"}]}
            """;
        input.put(FORMS, json("""
            {"order":%d,"auto_choose":true,"origins":[
              {"origins":["pack:fire"],"condition":{"type":"origins:and","conditions":[
                {"type":"origins:advancement","advancement":"pack:unlock"},%s]}},
              {"origins":["pack:ice"],"condition":{"type":"origins:and","conditions":[
                {"type":"origins:or","conditions":[
                  {"type":"origins:advancement","advancement":"pack:unlock"},
                  {"type":"origins:resource","resource":"pack:lock","comparison":"==","compare_to":0}]},%s]}},
              {"origins":["pack:default"],"condition":%s}]}
            """.formatted(order, parent, parent, parent)));
        LayerDataManager.mergeForeignSamePathLayers(input);
        var manager = new LayerDataManager();
        manager.apply(input, null, null);
        return manager;
    }

    @Test
    void formsStaySeparateAndAfterTheParentWhileOrdinaryAddonsStillMerge() {
        for (int order : new int[]{1, 999}) {
            var manager = layers(order);
            var main = manager.getLayer(MAIN);
            var forms = manager.getLayer(FORMS);
            assertEquals(List.of(FOX, ResourceLocation.parse("pack:element"), ResourceLocation.parse("addon:other")),
                main.getAvailableOriginIds());
            assertNotNull(forms);
            assertTrue(forms.order() > main.order());
            assertTrue(forms.autoChoose());
            assertEquals(List.of(), forms.getAvailableOriginIds(Map.of()));
            assertEquals(List.of(BASE), forms.getAvailableOriginIds(Map.of(MAIN, FOX)));
        }
    }

    @Test
    void onlyThePlayersOwnUnlocksSurviveTheWireAndTheServerChecksAgainAtCommit() {
        var manager = layers(1);
        var forms = manager.getLayer(FORMS);
        var player = PlayerLifecycle.realPlayer();
        var achievement = mock(AdvancementHolder.class);
        when(player.server.getAdvancements().get(UNLOCK)).thenReturn(achievement);
        var progress = player.getAdvancements().getOrStartProgress(achievement);
        var choices = Map.of(MAIN, FOX);
        var state = player.getData(CompatAttachments.resourceState());
        assertEquals(List.of(BASE), forms.getAvailableOriginIds(choices, player), "an unset lock is not zero");
        state.set("pack:lock", 1);
        assertEquals(List.of(BASE), forms.getAvailableOriginIds(choices, player));
        state.set("pack:lock", 0);
        assertEquals(List.of(ICE, BASE), forms.getAvailableOriginIds(choices, player));
        state.set("pack:lock", 1);
        when(progress.isDone()).thenReturn(true);
        assertEquals(List.of(FIRE, ICE, BASE), forms.getAvailableOriginIds(choices, player));
        assertEquals(List.of(), forms.getAvailableOriginIds(Map.of(), player));

        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncOriginRegistryPayload.STREAM_CODEC.encode(buf, new SyncOriginRegistryPayload(
                Map.of(), List.of(forms), Map.of(), Map.of(), Map.of()));
            OriginLayer synced = SyncOriginRegistryPayload.STREAM_CODEC.decode(buf).sortedLayers().getFirst();
            assertEquals(List.of(BASE), synced.getAvailableOriginIds(choices));
            var unlocks = SyncLayerUnlocksPayload.capture(player, manager.getPlayerChecks());
            SyncLayerUnlocksPayload.STREAM_CODEC.encode(buf, unlocks);
            ClientOriginState.setLayerUnlocks(SyncLayerUnlocksPayload.STREAM_CODEC.decode(buf).passed());
            when(progress.isDone()).thenReturn(false);
            assertTrue(synced.origins().getFirst().isAvailable(choices, ClientOriginState::isUnlocked));
            assertEquals(List.of(BASE), forms.getAvailableOriginIds(choices, player));
            ClientOriginState.setLayerUnlocks(SyncLayerUnlocksPayload.capture(player, manager.getPlayerChecks()).passed());
            assertFalse(synced.origins().getFirst().isAvailable(choices, ClientOriginState::isUnlocked));
        } finally {
            buf.release();
        }
    }
}
