package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.api.power.PowerConfiguration;
import com.cyberday1.neoorigins.api.power.PowerType;
import com.cyberday1.neoorigins.util.WallGrip;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Set;

/**
 * Passive wall-climb: emits {@code "wall_climb"}, plus {@link WallGrip#HOLD} when
 * {@code allow_holding} is on. {@code LivingEntityClimbMixin} does the movement:
 * pushing into a wall climbs, sneaking against one holds.
 *
 * <p>Matches the upstream {@code origins:climbing} power: not a toggle, no skill slot.
 */
public class WallClimbingPower extends PowerType<WallClimbingPower.Config> {

    private static final Set<String> CAPS = Set.of("wall_climb", WallGrip.HOLD);
    private static final Set<String> CAPS_NO_HOLD = Set.of("wall_climb");

    public record Config(boolean allowHolding, String type) implements PowerConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.BOOL.optionalFieldOf("allow_holding", true).forGetter(Config::allowHolding),
            Codec.STRING.optionalFieldOf("type", "").forGetter(Config::type)
        ).apply(inst, Config::new));

        public Config(String type) { this(true, type); }
    }

    @Override
    public Codec<Config> codec() { return Config.CODEC; }

    @Override
    public Set<String> capabilities(Config config) { return config.allowHolding() ? CAPS : CAPS_NO_HOLD; }
}
