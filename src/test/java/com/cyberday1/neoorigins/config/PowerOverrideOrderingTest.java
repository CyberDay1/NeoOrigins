package com.cyberday1.neoorigins.config;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.power.builtin.ConditionPassivePower;
import com.cyberday1.neoorigins.rig.RealDatapack;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A {@code power_overrides.toml} multiplier on a {@code damage_in_water} power must
 * change the damage dealt. The alias remap consumes {@code multiplier}, so the
 * override has to land before it; applied after, it is a dead field.
 */
// hub: neoorigins/salvage-vs-alias.md
class PowerOverrideOrderingTest {

    private static final String POWER = "neoorigins:vampire_water_weakness";
    private final Map<String, ModConfigSpec.ConfigValue<?>> shipped = new HashMap<>();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void restore() {
        shipped.forEach((power, cv) -> PowerOverridesConfig.POWER_OVERRIDES.get(power).put("multiplier", cv));
        RealDatapack.restoreShipped();
    }

    @Test
    void multiplierOverrideScalesTheWaterDamage() {
        assertEquals(0.5f, damageWith(POWER, 0.5), 1e-6,
            "the multiplier override (0.5 x damage_per_second 1.0) did not reach the damage action");
    }

    @Test
    void multiplierOverrideOfZeroStopsTheWaterDamage() {
        assertEquals(0f, damageWith(POWER, 0.0), 0f,
            "the multiplier override of 0 did not disable the water damage");
    }

    /** The shipped rate at the default, half of it at 0.5. The classic power sits on classic-mode origins only. */
    @ParameterizedTest
    @CsvSource({"neoorigins:fire_mage_water_weakness, 1.0", "neoorigins:classic_water_vulnerability, 2.0"})
    void multiplierOverrideReachesEveryWaterWeakness(String power, float rate) {
        assertEquals(rate, damageWith(power, 1.0), 1e-6, power + " must keep its shipped rate at the default");
        assertEquals(rate / 2, damageWith(power, 0.5), 1e-6, power + " ignored its multiplier override");
        assertEquals(0f, damageWith(power, 0.0), 0f, power + " still hurts at multiplier 0");
    }

    /** Loads the shipped data with the override set, fires one interval, returns the damage (0 if none). */
    private float damageWith(String power, double multiplier) {
        @SuppressWarnings("unchecked")
        ModConfigSpec.ConfigValue<Object> cv = Mockito.mock(ModConfigSpec.ConfigValue.class);
        Mockito.when(cv.get()).thenReturn(multiplier);
        Mockito.when(cv.getDefault()).thenReturn(1.0);
        Map<String, ModConfigSpec.ConfigValue<?>> fields = PowerOverridesConfig.POWER_OVERRIDES.get(power);
        assertNotNull(fields, power + " has no power_overrides table");
        shipped.putIfAbsent(power, fields.get("multiplier"));
        fields.put("multiplier", cv);
        RealDatapack.restoreShipped();

        PowerHolder<?> holder = PowerDataManager.INSTANCE.getPower(ResourceLocation.parse(power));
        assertNotNull(holder, power + " did not load");
        var config = (ConditionPassivePower.Config) holder.config();

        ServerPlayer sp = Mockito.mock(ServerPlayer.class, Mockito.RETURNS_DEEP_STUBS);
        config.action().execute(sp);
        ArgumentCaptor<Float> amount = ArgumentCaptor.forClass(Float.class);
        Mockito.verify(sp, Mockito.atMost(1)).hurt(Mockito.<DamageSource>any(), amount.capture());
        return amount.getAllValues().isEmpty() ? 0f : amount.getValue();
    }
}
