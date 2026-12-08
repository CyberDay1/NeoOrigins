package com.cyberday1.neoorigins.compat;

import net.minecraft.core.particles.BubbleColumnUpParticleOptions;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.WaterCurrentDownParticleOptions;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;

/**
 * Particles that were plain (no-data) types on 26.3 and are not on 26.4, so a pack
 * naming one by bare id keeps the particle it got before.
 *
 * <ul>
 *   <li>{@code bubble_column_up} takes a pop chance; the 26.3 particle never popped,
 *       so 0, which is also the codec default.</li>
 *   <li>{@code current_down} takes a radius; 0.5 is the value vanilla's bubble
 *       column passes, where the old particle was used.</li>
 *   <li>{@code item_snowball} is gone; it was the snowball item-break particle, which
 *       is {@code minecraft:item} with a snowball.</li>
 * </ul>
 */
public final class LegacyParticleIds {

    private LegacyParticleIds() {}

    /** The 26.4 options for a particle that was a plain type on 26.3, or null. */
    @Nullable
    public static ParticleOptions plainOn263(Identifier id) {
        if (!Identifier.DEFAULT_NAMESPACE.equals(id.getNamespace())) return null;
        return switch (id.getPath()) {
            case "bubble_column_up" -> new BubbleColumnUpParticleOptions(0.0F);
            case "current_down" -> WaterCurrentDownParticleOptions.DEFAULT;
            case "item_snowball" -> new ItemParticleOption(ParticleTypes.ITEM, Items.SNOWBALL);
            default -> null;
        };
    }
}
