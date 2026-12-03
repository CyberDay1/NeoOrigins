package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.api.power.PowerConfiguration;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.api.power.PowerType;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The water walk-speed modifiers of {@code prevent_action: swim} and
 * {@code ignore_water} must not outlive their power (#149).
 */
class WaterWalkModifierCleanupTest {

    private static final ResourceLocation POWER = ResourceLocation.fromNamespaceAndPath("mypack", "sub/heavy");
    private static final String SWIM = "prevent_swim_mypack_sub_heavy_walk";
    private static final String IGNORE = "ignore_water_mypack_sub_heavy_speed";

    @ParameterizedTest
    @ValueSource(strings = {SWIM, IGNORE})
    void theModifierIsNotSaved(String modId) {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        grantAndTick(holder(modId), sp);
        assertEquals(1.0, sp.getAttributeValue(Attributes.WATER_MOVEMENT_EFFICIENCY), 1e-9);

        assertNull(copyAsSaved(water(sp)).getModifier(id(modId)), "the modifier was written to the player file");
    }

    /** A file from before the fix carries the modifier: the login replaces it, once. */
    @ParameterizedTest
    @ValueSource(strings = {SWIM, IGNORE})
    void aRelogClearsAnOldSavedCopyAndAddsOneBack(String modId) {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        water(sp).addPermanentModifier(
            new AttributeModifier(id(modId), 1.0, AttributeModifier.Operation.ADD_VALUE));
        PowerHolder<?> holder = holder(modId);

        for (int i = 0; i < 2; i++) {
            PlayerLifecycle.relog(holder, sp);
            holder.onTick(sp);
        }

        assertEquals(1, water(sp).getModifiers().size(), "one modifier, not a stack");
        assertNotNull(water(sp).getModifier(id(modId)));
        assertNull(copyAsSaved(water(sp)).getModifier(id(modId)), "the old saved copy survived the login");
    }

    @ParameterizedTest
    @ValueSource(strings = {SWIM, IGNORE})
    void theOriginChangeSweepRemovesItOnceThePowerIsGone(String modId) {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        grantAndTick(holder(modId), sp);

        AttributeModifierPower.purgeOriginModifiersExcept(sp, Set.of(POWER));
        assertNotNull(water(sp).getModifier(id(modId)), "the sweep took the modifier of an active power");

        AttributeModifierPower.purgeOriginModifiersExcept(sp, Set.of());
        assertNull(water(sp).getModifier(id(modId)), "the modifier outlived its power");
    }

    @Test
    void activeWhenTakesTheSwimWalkSpeedOff() {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        PowerHolder<?> holder = holder(new PreventActionPower(),
            "{ \"action\": \"swim\", \"active_when\": \"not_sneaking\" }");
        grantAndTick(holder, sp);
        assertNotNull(water(sp).getModifier(id(SWIM)));

        sp.setShiftKeyDown(true);
        holder.onTick(sp);
        assertNull(water(sp).getModifier(id(SWIM)));

        sp.setShiftKeyDown(false);
        holder.onTick(sp);
        assertNotNull(water(sp).getModifier(id(SWIM)));
    }

    private static void grantAndTick(PowerHolder<?> holder, ServerPlayer sp) {
        holder.onGranted(sp);
        holder.onTick(sp);
    }

    private static AttributeInstance water(ServerPlayer sp) {
        return sp.getAttribute(Attributes.WATER_MOVEMENT_EFFICIENCY);
    }

    /** What a save and load keeps of the attribute. */
    private static AttributeInstance copyAsSaved(AttributeInstance from) {
        AttributeInstance to = new AttributeInstance(Attributes.WATER_MOVEMENT_EFFICIENCY, i -> { });
        to.load(from.save());
        return to;
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("neoorigins", path);
    }

    private static PowerHolder<?> holder(String modId) {
        return modId.equals(SWIM)
            ? holder(new PreventActionPower(), "{ \"action\": \"swim\" }")
            : holder(new IgnoreWaterPower(), "{}");
    }

    private static <C extends PowerConfiguration> PowerHolder<C> holder(PowerType<C> type, String json) {
        C config = type.codec().parse(JsonOps.INSTANCE, JsonParser.parseString(json)).getOrThrow();
        return new PowerHolder<>(POWER, type, config, Component.empty(), Component.empty());
    }
}
