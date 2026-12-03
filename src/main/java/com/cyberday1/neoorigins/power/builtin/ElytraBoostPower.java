package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.power.builtin.base.AbstractActivePower;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Gives a firework-rocket-like speed burst while elytra gliding. */
public class ElytraBoostPower extends AbstractActivePower<ElytraBoostPower.Config> {

    public record Config(float strength, int cooldownTicks, int hungerCost, String resourceCost, int resourceCostAmount,
        String type, String cooldownIcon, boolean cooldownCountdown,
        boolean alwaysShowIcon) implements AbstractActivePower.Config {
        // Charged by AbstractActivePower#onActivated only when a boost fires.
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.FLOAT.optionalFieldOf("strength", 1.5f).forGetter(Config::strength),
            Codec.INT.optionalFieldOf("cooldown_ticks", 40).forGetter(Config::cooldownTicks),
            Codec.INT.optionalFieldOf("hunger_cost", 0).forGetter(Config::hungerCost),
            Codec.STRING.optionalFieldOf("resource_cost", "").forGetter(Config::resourceCost),
            Codec.INT.optionalFieldOf("resource_cost_amount", 0).forGetter(Config::resourceCostAmount),
            Codec.STRING.optionalFieldOf("type", "").forGetter(Config::type),
            Codec.STRING.optionalFieldOf("cooldown_icon", "").forGetter(Config::cooldownIcon),
            Codec.BOOL.optionalFieldOf("cooldown_countdown", true).forGetter(Config::cooldownCountdown),
            Codec.BOOL.optionalFieldOf("always_show_icon", false).forGetter(Config::alwaysShowIcon)
        ).apply(inst, Config::new));
    }

    @Override
    public Codec<Config> codec() { return Config.CODEC; }

    @Override
    protected boolean execute(ServerPlayer player, Config config) {
        if (!player.isFallFlying()) return false;

        Vec3 look = player.getLookAngle();
        Vec3 motion = player.getDeltaMovement();
        // Scale only the boost impulse, not the entire velocity — otherwise
        // high existing speed gets amplified exponentially.
        Vec3 boost = new Vec3(
            look.x * 0.1 + (look.x * 1.5 - motion.x) * 0.5,
            look.y * 0.1 + (look.y * 1.5 - motion.y) * 0.5,
            look.z * 0.1 + (look.z * 1.5 - motion.z) * 0.5
        );
        player.setDeltaMovement(motion.add(boost.scale(config.strength())));
        player.hurtMarked = true; // sync velocity to client
        return true;
    }
}
