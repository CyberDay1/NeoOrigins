package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.config.GameplayConfig;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #163: trigger_cooldown on an active ability's own id, and the action_on_hit cooldown. */
class TriggerCooldownTest {

    private ServerPlayer player;
    private PlayerOriginData data;
    private boolean loadedAdmin, loadedToggles, loadedGameplay;

    @BeforeEach
    void rig() {
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        loadedToggles = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
        loadedGameplay = InMemoryConfig.loadIfAbsent(GameplayConfig.SPEC);
        player = PlayerLifecycle.realPlayer();
        data = player.getData(OriginAttachments.originData());
    }

    @AfterEach
    void tearDown() {
        if (loadedGameplay) InMemoryConfig.unload(GameplayConfig.SPEC);
        if (loadedToggles) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static PowerHolder<?> ability(String id, int cooldownTicks, int triggered) {
        JsonObject config = json("{\"type\": \"neoorigins:active_ability\", \"cooldown_ticks\": " + cooldownTicks
            + ", \"entity_action\": {\"type\": \"neoorigins:trigger_cooldown\", \"power\": \"" + id
            + "\", \"cooldown\": " + triggered + "}}");
        var type = new ActiveAbilityPower();
        var parsed = type.codec().parse(JsonOps.INSTANCE, config).getOrThrow();
        return new PowerHolder<>(ResourceLocation.parse(id), type, parsed, Component.empty(), Component.empty());
    }

    @Test
    void aLongerSelfTriggeredCooldownIsKept() {
        ability("testpack:big_cast", 20, 300).onActivated(player);
        assertEquals(300, data.remainingCooldown("testpack:big_cast", player.tickCount));
    }

    @Test
    void aShorterSelfTriggerLeavesTheOwnCooldown() {
        ability("testpack:quick_cast", 200, 40).onActivated(player);
        assertEquals(200, data.remainingCooldown("testpack:quick_cast", player.tickCount));
    }

    private static ActionOnHitPower.Config onHit(String body) {
        return new ActionOnHitPower().codec().parse(JsonOps.INSTANCE, json(body)).getOrThrow();
    }

    @Test
    void actionOnHitHonoursATriggeredCooldownWithoutAFieldOfItsOwn() {
        var config = onHit("{\"type\": \"neoorigins:action_on_hit\", \"_power_id\": \"mypack:hearts\"}");
        assertEquals(0, config.cooldown());
        assertFalse(ActionOnHitPower.onCooldown(player, config));
        data.setCooldown("mypack:hearts", player.tickCount, 300);
        assertTrue(ActionOnHitPower.onCooldown(player, config));
        ActionOnHitPower.startCooldown(player, config);
        assertEquals(300, data.remainingCooldown("mypack:hearts", player.tickCount));
    }

    @Test
    void actionOnHitStartsItsOwnCooldown() {
        var config = onHit("{\"type\": \"neoorigins:action_on_hit\", \"_power_id\": \"mypack:hearts\", \"cooldown\": 100}");
        ActionOnHitPower.startCooldown(player, config);
        assertTrue(ActionOnHitPower.onCooldown(player, config));
        assertEquals(100, data.remainingCooldown("mypack:hearts", player.tickCount));
        player.tickCount += 100;
        assertFalse(ActionOnHitPower.onCooldown(player, config));
    }
}
