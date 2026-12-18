package com.cyberday1.neoorigins.compat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.advancements.predicates.ContextAwarePredicate;
import net.minecraft.advancements.predicates.entity.EntityPredicate;
import net.minecraft.advancements.triggers.SimpleCriterionTrigger;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Optional;

/** Trigger for imported Origins advancements. The service supplies the final, accepted choice. */
public final class OriginChoice extends SimpleCriterionTrigger<OriginChoice.Choice> {
    private static final OriginChoice INSTANCE = new OriginChoice();

    private OriginChoice() {}

    public static void register(IEventBus bus) {
        var triggers = DeferredRegister.create(Registries.TRIGGER_TYPE, "neoorigins");
        triggers.register("chose_origin", () -> INSTANCE);
        triggers.register(bus);
    }

    public static void chosen(ServerPlayer player, Identifier layer, Identifier origin) {
        INSTANCE.trigger(player, choice -> choice.matches(layer, origin));
    }

    @Override
    public Codec<Choice> codec() {
        return Choice.CODEC;
    }

    public record Choice(Optional<ContextAwarePredicate> player, Identifier origin,
                         Optional<Identifier> layer) implements SimpleCriterionTrigger.SimpleInstance {
        static final Codec<Choice> CODEC = RecordCodecBuilder.create(i -> i.group(
            EntityPredicate.ADVANCEMENT_CODEC.optionalFieldOf("player").forGetter(Choice::player),
            Identifier.CODEC.fieldOf("origin").forGetter(Choice::origin),
            Identifier.CODEC.optionalFieldOf("layer").forGetter(Choice::layer)
        ).apply(i, Choice::new));

        boolean matches(Identifier actualLayer, Identifier actualOrigin) {
            return origin.equals(actualOrigin) && (layer.isEmpty() || layer.get().equals(actualLayer));
        }
    }
}
