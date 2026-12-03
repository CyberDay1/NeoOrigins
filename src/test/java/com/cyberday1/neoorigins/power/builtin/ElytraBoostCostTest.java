package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** elytra_boost's optional cost: paid when a boost fires, never for a press that does nothing. */
class ElytraBoostCostTest {

    private static final ResourceLocation ID = ResourceLocation.parse("neoorigins:test_wing_flap");

    private static boolean loadedToggles;

    @BeforeAll
    static void loadConfig() {
        loadedToggles = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
    }

    @AfterAll
    static void unloadConfig() {
        if (loadedToggles) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
    }

    private static PowerHolder<ElytraBoostPower.Config> holder(String body) {
        var config = new ElytraBoostPower().codec()
            .parse(JsonOps.INSTANCE, JsonParser.parseString(body)).getOrThrow();
        return new PowerHolder<>(ID, new ElytraBoostPower(), config, Component.empty(), Component.empty());
    }

    private static ServerPlayer player(int food, boolean gliding) {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        sp.connection = Mockito.mock(ServerGamePacketListenerImpl.class);
        sp.getFoodData().setFoodLevel(food);
        sp.getFoodData().setSaturation(0f);
        if (gliding) sp.startFallFlying();
        return sp;
    }

    private static boolean onCooldown(ServerPlayer sp) {
        return sp.getData(OriginAttachments.originData()).isOnCooldown(ID.toString(), sp.tickCount);
    }

    @Test
    void costKeysDefaultToFree() {
        var c = new ElytraBoostPower().codec().parse(JsonOps.INSTANCE, JsonParser.parseString("{}")).getOrThrow();
        assertEquals(0, c.hungerCost());
        assertEquals("", c.resourceCost());
        assertEquals(0, c.resourceCostAmount());
    }

    @Test
    void aBoostSpendsTheHungerCostAndStartsTheCooldown() {
        ServerPlayer sp = player(20, true);

        holder("{\"hunger_cost\": 3}").onActivated(sp);

        assertEquals(17, sp.getFoodData().getFoodLevel());
        assertTrue(onCooldown(sp));
    }

    @Test
    void aPressWhileNotGlidingCostsNothingAndStartsNoCooldown() {
        ServerPlayer sp = player(20, false);

        holder("{\"hunger_cost\": 3}").onActivated(sp);

        assertEquals(20, sp.getFoodData().getFoodLevel());
        assertFalse(onCooldown(sp));
    }

    @Test
    void aPlayerWhoCannotPayDoesNotBoost() {
        ServerPlayer sp = player(2, true);

        holder("{\"hunger_cost\": 3}").onActivated(sp);

        assertEquals(2, sp.getFoodData().getFoodLevel());
        assertFalse(onCooldown(sp));
        assertEquals(0.0, sp.getDeltaMovement().lengthSqr(), "no impulse without payment");
    }
}
