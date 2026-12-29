package com.cyberday1.neoorigins.api;

import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The public condition surface: parseCondition and conditionCodec. */
class ApiConditionsTest {

    private static final String SUBMERGED = "{\"type\": \"neoorigins:submerged_in\", \"fluid\": \"minecraft:water\"}";

    @BeforeAll
    static void load() {
        RealDatapack.load();
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    record AddonConfig(Predicate<ServerPlayer> condition, int amount) {
        static final Codec<AddonConfig> CODEC = RecordCodecBuilder.create(i -> i.group(
            NeoOriginsAPI.conditionCodec().optionalFieldOf("condition", p -> true).forGetter(AddonConfig::condition),
            Codec.INT.fieldOf("amount").forGetter(AddonConfig::amount)
        ).apply(i, AddonConfig::new));
    }

    @Test
    void parsesAConditionAsAPlayerPredicate() {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        assertFalse(NeoOriginsAPI.parseCondition(json(SUBMERGED), "test").test(sp), "a dry player isn't submerged");
        JsonObject inverted = json(SUBMERGED);
        inverted.addProperty("inverted", true);
        assertTrue(NeoOriginsAPI.parseCondition(inverted, "test").test(sp));
    }

    @Test
    void anUnknownConditionFailsClosed() {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        assertFalse(NeoOriginsAPI.parseCondition(json("{\"type\": \"testmod:nope\"}"), "test").test(sp));
    }

    @Test
    void anAddonCodecDecodesAConditionFieldOrAnArrayOfThem() {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        AddonConfig absent = AddonConfig.CODEC.parse(JsonOps.INSTANCE, json("{\"amount\": 2}")).getOrThrow();
        assertTrue(absent.condition().test(sp));

        AddonConfig single = AddonConfig.CODEC.parse(JsonOps.INSTANCE,
            json("{\"amount\": 2, \"condition\": " + SUBMERGED + "}")).getOrThrow();
        assertFalse(single.condition().test(sp));

        AddonConfig all = AddonConfig.CODEC.parse(JsonOps.INSTANCE, json("{\"amount\": 2, \"condition\": ["
            + "{\"type\": \"neoorigins:constant\", \"value\": true}, " + SUBMERGED + "]}")).getOrThrow();
        assertFalse(all.condition().test(sp), "every condition in an array must pass");
    }

    @Test
    void aDecodedConditionEncodesBackToItsJson() {
        JsonElement source = json(SUBMERGED);
        Predicate<ServerPlayer> parsed = NeoOriginsAPI.conditionCodec().parse(JsonOps.INSTANCE, source).getOrThrow();
        assertEquals(source, NeoOriginsAPI.conditionCodec().encodeStart(JsonOps.INSTANCE, parsed).getOrThrow());
        assertTrue(NeoOriginsAPI.conditionCodec().encodeStart(JsonOps.INSTANCE, p -> true).isError());
    }

    @Test
    void aNonObjectIsADecodeError() {
        assertTrue(NeoOriginsAPI.conditionCodec().parse(JsonOps.INSTANCE, JsonParser.parseString("\"x\"")).isError());
    }

    @Test
    void malformedConditionsStayClosedThroughGroupsAndInversion() {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        for (String input : java.util.List.of(
                "{\"type\":null}", "{\"type\":[]}", "{\"type\":42,\"inverted\":true}",
                "{\"type\":\"neoorigins:swimming\",\"inverted\":{}}",
                "{\"type\":\"neoorigins:swimming\",\"inverted\":\"true\"}",
                "{\"type\":\"demo:missing\",\"inverted\":true}",
                "{\"type\":\"neoorigins:not\",\"condition\":{\"type\":null}}",
                "{\"type\":\"neoorigins:and\",\"conditions\":[false],\"inverted\":true}",
                "{\"type\":\"neoorigins:or\",\"conditions\":[{\"type\":{},\"inverted\":true}],\"inverted\":true}",
                "{\"type\":\"neoorigins:status_effect\",\"effect\":{},\"inverted\":true}",
                "[null]", "[{\"type\":\"neoorigins:constant\",\"value\":true},5]")) {
            var source = JsonParser.parseString(input);
            if (source.isJsonObject()) {
                assertFalse(NeoOriginsAPI.parseCondition(source.getAsJsonObject(), "test:bad").test(sp), input);
            }
            assertFalse(NeoOriginsAPI.conditionCodec().parse(JsonOps.INSTANCE, source).getOrThrow().test(sp), input);
        }
        assertTrue(NeoOriginsAPI.parseCondition(json(
            "{\"type\":\"neoorigins:constant\",\"value\":false,\"inverted\":true}"), "test:valid").test(sp));
    }

    @Test
    void malformedEffectStaysClosedUnderNotAndAnd() {
        var actor = PlayerLifecycle.realPlayer();
        var mob = org.mockito.Mockito.mock(net.minecraft.world.entity.LivingEntity.class);
        for (String bad : java.util.List.of(
                "{\"type\":\"neoorigins:has_effect\"}",
                "{\"type\":\"neoorigins:status_effect\",\"effect\":\"\"}",
                "{\"type\":\"neoorigins:status_effect\",\"effect\":[\"minecraft:strength\"]}",
                "{\"type\":\"neoorigins:has_effect\",\"effect\":12}",
                "{\"type\":\"neoorigins:has_effect\",\"effect\":\"minecraft:strength\",\"amplifier\":{}}",
                "{\"type\":\"neoorigins:has_effect\",\"effect\":\"minecraft:strength\",\"min_amplifier\":1.5}",
                "{\"type\":\"neoorigins:has_effect\",\"effect\":\"minecraft:strength\",\"max_amplifier\":[2]}",
                "{\"type\":null}",
                "{\"type\":\"neoorigins:constant\",\"inverted\":[]}")) {
            for (var source : java.util.List.of(
                    json("{\"type\":\"neoorigins:not\",\"condition\":" + bad + "}"),
                    json("{\"type\":\"neoorigins:and\",\"conditions\":[" + bad +
                        ",{\"type\":\"neoorigins:constant\",\"value\":true}]}"))) {
                assertFalse(NeoOriginsAPI.parseCondition(source, "test:bad").test(actor), source.toString());
                assertFalse(NeoOriginsAPI.conditionCodec().parse(JsonOps.INSTANCE, source)
                    .getOrThrow().test(actor), source.toString());
                var target = com.cyberday1.neoorigins.compat.condition.TargetConditionParser.parse(source, "test:bad");
                assertFalse(target.test(mob, actor), source.toString());
            }
        }
    }

    @Test
    void inclusiveAmplifierBoundsApplyToPlayersAndLivingTargets() {
        var actor = PlayerLifecycle.realPlayer();
        var player = PlayerLifecycle.realPlayer();
        var mob = org.mockito.Mockito.mock(net.minecraft.world.entity.LivingEntity.class);
        var strength = net.minecraft.world.effect.MobEffects.DAMAGE_BOOST;
        for (int amp : new int[] {-1, 0, 1}) {
            var effect = amp < 0 ? null : new net.minecraft.world.effect.MobEffectInstance(strength, 200, amp);
            if (effect != null) player.getActiveEffectsMap().put(strength, effect);
            org.mockito.Mockito.when(mob.getEffect(strength)).thenReturn(effect);
            org.mockito.Mockito.when(mob.hasEffect(strength)).thenReturn(effect != null);
            for (String verb : java.util.List.of("status_effect", "has_effect")) {
                for (String bound : java.util.List.of("", "min_amplifier", "max_amplifier", "amplifier")) {
                    var rule = new JsonObject();
                    rule.addProperty("type", "neoorigins:" + verb);
                    rule.addProperty("effect", "minecraft:strength");
                    if (!bound.isEmpty()) rule.addProperty(bound, bound.equals("max_amplifier") ? 0 : 1);
                    boolean expected = switch (bound) {
                        case "" -> amp >= 0;
                        case "max_amplifier" -> amp == 0;
                        default -> amp == 1;
                    };
                    var target = com.cyberday1.neoorigins.compat.condition.TargetConditionParser.parse(rule, "test");
                    assertEquals(expected, NeoOriginsAPI.parseCondition(rule, "test").test(player));
                    assertEquals(expected, target.test(player, actor));
                    assertEquals(expected, target.test(mob, actor));
                }
            }
        }
    }

    @Test
    void coverCountsFromAboveTheHeadAndStopsAtBuildHeight() {
        var player = PlayerLifecycle.realPlayer();
        var level = (net.minecraft.server.level.ServerLevel) player.level();
        var first = player.blockPosition().above(2);
        var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        org.mockito.Mockito.when(level.getMaxBuildHeight()).thenReturn(first.getY() + 2);
        org.mockito.Mockito.when(level.getBlockState(first)).thenReturn(stone);
        var rule = json("{\"type\":\"neoorigins:cover\",\"distance\":1}");
        var cover = NeoOriginsAPI.parseCondition(rule, "test");
        assertTrue(cover.test(player));
        player.setPose(net.minecraft.world.entity.Pose.CROUCHING);
        assertTrue(cover.test(player));
        org.mockito.Mockito.when(level.getBlockState(first)).thenReturn(air);
        org.mockito.Mockito.when(level.getBlockState(first.above())).thenReturn(stone);
        assertFalse(cover.test(player));
        rule.addProperty("distance", Integer.MAX_VALUE);
        assertTrue(NeoOriginsAPI.parseCondition(rule, "test").test(player));
        org.mockito.Mockito.when(level.getMaxBuildHeight()).thenReturn(first.getY() + 1);
        assertFalse(NeoOriginsAPI.parseCondition(rule, "test").test(player));
    }
}
