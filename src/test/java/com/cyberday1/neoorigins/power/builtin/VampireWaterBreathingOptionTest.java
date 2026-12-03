package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.config.GameplayConfig;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.rig.RealDatapack;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * {@code water_damage.vampire_water_breathing_protection} (#114). The shipped power
 * runs against the real config, so a mistyped config_flag key, which reads as true,
 * fails the default case.
 */
class VampireWaterBreathingOptionTest {

    @BeforeAll
    static void load() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        RealDatapack.load();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void byDefaultWaterBreathingMakesNoDifference(boolean rain) {
        assertFalse(GameplayConfig.VAMPIRE_WATER_BREATHING_PROTECTION.getDefault());
        assertEquals(1, hits("vampire_water_weakness", rain, false));
        assertEquals(1, hits("vampire_water_weakness", rain, true));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void switchedOnTheEffectStopsTheDamage(boolean rain) {
        try (MockedStatic<GameplayConfig> config = Mockito.mockStatic(GameplayConfig.class)) {
            config.when(GameplayConfig::vampireWaterBreathingProtection).thenReturn(true);
            assertEquals(1, hits("vampire_water_weakness", rain, false));
            assertEquals(0, hits("vampire_water_weakness", rain, true));
            assertEquals(1, hits("strider_water_weakness", rain, true), "the option is for the Vampire only");
        }
    }

    /** One interval in water, or in rain; the number of times the player is hurt. */
    private static long hits(String power, boolean rain, boolean waterBreathing) {
        PowerHolder<?> holder = PowerDataManager.INSTANCE.getPower(
            ResourceLocation.fromNamespaceAndPath("neoorigins", power));
        assertNotNull(holder, power + " did not load");
        ServerLevel level = Mockito.mock(ServerLevel.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(level.isRainingAt(Mockito.any(BlockPos.class))).thenReturn(rain);
        ServerPlayer sp = Mockito.mock(ServerPlayer.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.doReturn(level).when(sp).level();
        Mockito.when(sp.blockPosition()).thenReturn(BlockPos.ZERO);
        Mockito.when(sp.getBoundingBox()).thenReturn(new AABB(BlockPos.ZERO));
        Mockito.when(sp.getMainHandItem()).thenReturn(ItemStack.EMPTY);
        Mockito.when(sp.getOffhandItem()).thenReturn(ItemStack.EMPTY);
        Mockito.when(sp.isInWater()).thenReturn(!rain);
        Mockito.when(sp.hasEffect(MobEffects.WATER_BREATHING)).thenReturn(waterBreathing);
        holder.onTick(sp);
        return Mockito.mockingDetails(sp).getInvocations().stream()
            .filter(i -> i.getMethod().getName().startsWith("hurt")
                && i.getArguments().length > 0 && i.getArguments()[0] instanceof DamageSource)
            .count();
    }
}
