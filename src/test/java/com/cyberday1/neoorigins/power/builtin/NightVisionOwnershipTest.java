package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.api.power.PowerConfiguration;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.api.power.PowerType;
import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.effect.MobEffect;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the ownership test behind the "Toggle Night Vision" keybind.
 *
 * <p>The night-vision flag is read by {@code minecraft:night_vision} effect specs
 * and by the client's {@code enhanced_vision} boost. Without this test the keybind
 * flipped a value nothing would ever read and told the player, in green, that it
 * had worked; and once it checked, it refused the classes whose only night vision
 * is {@code enhanced_vision}.
 */
class NightVisionOwnershipTest {

    /** A keyed holder with no registry behind it — {@code unwrapKey} is all the gate reads. */
    private static Holder<MobEffect> effect(String path) {
        HolderOwner<MobEffect> owner = new HolderOwner<>() {};
        return Holder.Reference.createStandAlone(owner,
            ResourceKey.create(Registries.MOB_EFFECT, Identifier.withDefaultNamespace(path)));
    }

    private static PowerHolder<?> persistentEffect(String id, String... effectPaths) {
        List<PersistentEffectPower.EffectSpec> specs = new java.util.ArrayList<>();
        for (String path : effectPaths) {
            specs.add(new PersistentEffectPower.EffectSpec(effect(path), 0, true, false, true));
        }
        PersistentEffectPower.Config config = new PersistentEffectPower.Config(
            specs, EntityCondition.alwaysTrue(), false, false,
            "neoorigins:persistent_effect", "", false);
        return new PowerHolder<>(Identifier.fromNamespaceAndPath("neoorigins", id),
            new PersistentEffectPower(), config, Component.empty(), Component.empty());
    }

    private static PowerHolder<?> enhancedVision(String id) {
        return new PowerHolder<>(Identifier.fromNamespaceAndPath("neoorigins", id),
            new EnhancedVisionPower(), new EnhancedVisionPower.Config(0.7F, "neoorigins:enhanced_vision"),
            Component.empty(), Component.empty());
    }

    /** Stands in for any non-persistent_effect power the origin also carries. */
    private record Cfg() implements PowerConfiguration {}

    private static PowerHolder<?> otherType(String id) {
        PowerType<Cfg> type = new PowerType<>() {
            @Override public Codec<Cfg> codec() { return MapCodec.unit(Cfg::new).codec(); }
        };
        return new PowerHolder<>(Identifier.fromNamespaceAndPath("neoorigins", id),
            type, new Cfg(), Component.empty(), Component.empty());
    }

    @Test
    void anOriginWithANightVisionPowerOwnsTheToggle() {
        assertTrue(PersistentEffectPower.grantsNightVision(List.of(
            otherType("water_breathing_marker"),
            persistentEffect("siren_night_vision", "night_vision")), true));
    }

    /**
     * The reported case: most built-in origins land here, and used to be told the
     * toggle had worked.
     */
    @Test
    void anOriginWithNoNightVisionAnywhereDoesNot() {
        assertFalse(PersistentEffectPower.grantsNightVision(List.of(
            otherType("aquatic_depth_strider"),
            persistentEffect("merling_water_breathing", "water_breathing")), true));
    }

    /**
     * Night vision is usually bundled with other effects rather than granted
     * alone — Merling's tier-2 conduit is water_breathing + night_vision + haste.
     * The scan has to look at every spec on the power, not just the first.
     */
    @Test
    void nightVisionIsFoundBesideOtherEffectsOnTheSamePower() {
        assertTrue(PersistentEffectPower.grantsNightVision(List.of(
            persistentEffect("merling_ascended_conduit",
                "water_breathing", "night_vision", "haste")), true));
    }

    @Test
    void anEmptyPowerSetOwnsNothing() {
        assertFalse(PersistentEffectPower.grantsNightVision(List.of(), true));
    }

    /** A persistent_effect that the config kill-switch collapsed to no effects. */
    @Test
    void aDisabledNightVisionPowerNoLongerCounts() {
        assertFalse(PersistentEffectPower.grantsNightVision(List.of(
            persistentEffect("caveborn_night_vision")), true));
    }

    /** The reported case: a Miner's only night vision is Deep Sense. */
    @Test
    void aClassWithOnlyEnhancedVisionOwnsTheToggle() {
        assertTrue(PersistentEffectPower.grantsNightVision(List.of(
            otherType("class_miner_ultimine"),
            enhancedVision("class_miner_deep_sense")), true));
    }

    /** Under disable_enhanced_vision the boost is withheld, so the key has nothing to switch. */
    @Test
    void enhancedVisionDoesNotCountWhenTheServerWithholdsIt() {
        assertFalse(PersistentEffectPower.grantsNightVision(List.of(
            otherType("class_miner_ultimine"),
            enhancedVision("class_miner_deep_sense")), false));
    }

    @Test
    void nightVisionEffectStillCountsWhenEnhancedVisionIsWithheld() {
        assertTrue(PersistentEffectPower.grantsNightVision(List.of(
            enhancedVision("classic_feline_nocturnal"),
            persistentEffect("feline_night_vision", "night_vision")), false));
    }
}
