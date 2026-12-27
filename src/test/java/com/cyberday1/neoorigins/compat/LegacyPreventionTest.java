package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.power.builtin.PreventEntityRenderPower;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacyPreventionTest {
    private static final Identifier ID = Identifier.parse("test:filter");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void taggedFireballFilterExcludesUnrelatedProjectilesAndDistantTargets() {
        var raw = JsonParser.parseString("""
            {"type":"origins:prevent_entity_render","bientity_condition":{"type":"origins:and","conditions":[
                {"type":"origins:distance","comparison":"<=","compare_to":2},
                {"type":"origins:target_condition","condition":{"type":"origins:entity_type","entity_type":"fireball"}},
                {"type":"origins:target_condition","condition":{"type":"origins:nbt","nbt":"{Tags:['shot']}"}}]}}
            """).getAsJsonObject();
        var json = OriginsPowerTranslator.translate(ID, raw).orElseThrow();
        var filter = PreventEntityRenderPower.Config.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().pair().orElseThrow();
        var player = mock(ServerPlayer.class);
        var shot = mock(Entity.class);
        when(player.position()).thenReturn(net.minecraft.world.phys.Vec3.ZERO);
        when(shot.position()).thenReturn(new net.minecraft.world.phys.Vec3(1, 0, 0));
        doReturn(EntityTypes.FIREBALL).when(shot).getType();
        var level = mock(net.minecraft.server.level.ServerLevel.class);
        when(level.registryAccess()).thenReturn(net.minecraft.core.RegistryAccess.EMPTY);
        when(shot.level()).thenReturn(level);
        assertFalse(filter.test(player, shot));
        doAnswer(call -> {
            call.<net.minecraft.world.level.storage.ValueOutput>getArgument(0)
                .store("Tags", com.mojang.serialization.Codec.STRING.listOf(), java.util.List.of("shot"));
            return null;
        }).when(shot).saveWithoutId(any());
        assertTrue(filter.test(player, shot));
        when(shot.position()).thenReturn(new net.minecraft.world.phys.Vec3(3, 0, 0));
        assertFalse(filter.test(player, shot));
    }

    @Test
    void suppressingPushesAloneDoesNotGrantProjectileImmunity() {
        var condition = JsonParser.parseString("""
            {"type":"origins:and","conditions":[
                {"type":"origins:target_condition","condition":{"type":"origins:entity_type","entity_type":"fireball"}},
                {"type":"origins:actor_condition","condition":{"type":"origins:constant","value":true}}]}
            """).getAsJsonObject();
        assertTrue(LegacyPrevention.filtersTarget(condition));
        assertFalse(LegacyPrevention.filtersTarget(condition.getAsJsonArray("conditions").get(1).getAsJsonObject()));
        condition.addProperty("type", "origins:or");
        assertFalse(LegacyPrevention.filtersTarget(condition));
    }

    @Test
    void singleAndMultipleHiddenFeaturesPreserveTheirGate() {
        var many = LegacyPrevention.features(ID, JsonParser.parseString("""
            {"features":["elytra","cape","held_item","head"],"condition":{"type":"origins:constant","value":false}}
            """).getAsJsonObject());
        assertEquals(Set.of("hide_feature_elytra","hide_feature_cape","hide_feature_held_item","hide_feature_head"),
            many.capabilities());
        assertTrue(CompatPower.INSTANCE.capabilities(null, many).isEmpty());
        var one = LegacyPrevention.features(ID, JsonParser.parseString("{\"feature\":\"cape\"}").getAsJsonObject());
        assertEquals(Set.of("hide_feature_cape"), CompatPower.INSTANCE.capabilities(null, one));
    }

    @Test
    void invertedTargetTagAndDamageAmountSurviveTranslation() {
        var json = OriginsPowerTranslator.translate(ID, JsonParser.parseString("""
            {"type":"origins:modify_damage_dealt","target_condition":{"type":"origins:in_tag","tag":"undead","inverted":true},
             "modifier":{"operation":"multiply_total_multiplicative","amount":-0.25}}
            """).getAsJsonObject()).orElseThrow();
        assertEquals("!minecraft:undead", json.get("target_group").getAsString());
        assertEquals(0.75f, json.get("multiplier").getAsFloat());
    }

    @Test
    void aClientStopsPushesOnItsOwnPlayerOnly() {
        var level = mock(net.minecraft.world.level.Level.class);
        when(level.isClientSide()).thenReturn(true);
        var self = mock(net.minecraft.world.entity.player.Player.class);
        when(self.level()).thenReturn(level);
        when(self.isLocalPlayer()).thenReturn(true);
        var someoneElse = mock(net.minecraft.world.entity.player.Player.class);
        when(someoneElse.level()).thenReturn(level);
        var mob = mock(Entity.class);
        when(mob.getId()).thenReturn(7);
        try {
            assertFalse(LegacyPrevention.prevents(self, mob));
            com.cyberday1.neoorigins.client.ClientUnpushableEntities.set(java.util.List.of(7));
            assertTrue(LegacyPrevention.prevents(self, mob));
            assertFalse(LegacyPrevention.prevents(someoneElse, mob));
        } finally {
            com.cyberday1.neoorigins.client.ClientUnpushableEntities.set(java.util.List.of());
        }
        assertFalse(LegacyPrevention.prevents(self, mob));
    }

    @Test
    void theUnpushableListSurvivesTheNetwork() {
        var codec = com.cyberday1.neoorigins.network.payload.SyncUnpushableEntitiesPayload.STREAM_CODEC;
        var sent = new com.cyberday1.neoorigins.network.payload.SyncUnpushableEntitiesPayload(java.util.List.of(3, 70000));
        var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        codec.encode(buf, sent);
        assertEquals(sent, codec.decode(buf));
    }
}
