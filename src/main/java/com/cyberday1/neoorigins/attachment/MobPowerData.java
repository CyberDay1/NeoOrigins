package com.cyberday1.neoorigins.attachment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Powers a pack granted to a mob, who granted them, and the values of their resources. */
public final class MobPowerData {
    public static final MapCodec<MobPowerData> MAP_CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
        UUIDUtil.CODEC.optionalFieldOf("granter").forGetter(d -> d.granter),
        ResourceLocation.CODEC.listOf().optionalFieldOf("powers", List.of()).forGetter(d -> List.copyOf(d.powers)),
        Codec.unboundedMap(ResourceLocation.CODEC, Codec.INT).optionalFieldOf("resources", Map.of())
            .forGetter(d -> Map.copyOf(d.resources))
    ).apply(inst, (granter, powers, resources) -> {
        var data = new MobPowerData();
        data.granter = granter;
        data.powers.addAll(powers);
        data.resources.putAll(resources);
        return data;
    }));
    public static final Codec<MobPowerData> CODEC = MAP_CODEC.codec();

    public Optional<UUID> granter = Optional.empty();
    public final Set<ResourceLocation> powers = new LinkedHashSet<>();
    public final Map<ResourceLocation, Integer> resources = new HashMap<>();
}
