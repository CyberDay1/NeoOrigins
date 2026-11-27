package com.cyberday1.neoorigins.compat.condition;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * The {@code fluid} field of {@code submerged_in} and {@code fluid_height} when it
 * names something other than water or lava (#157). Entities track fluids by NeoForge
 * {@link FluidType}, so a name resolves to the types it covers: the fluid with that
 * id (and so its flowing form), the fluid type with that id, and every fluid in the
 * fluid tag with that id, which is how Apoli reads the field. A {@code #} prefix
 * names the tag alone.
 */
final class FluidMatch {

    private final ResourceLocation id;
    private final boolean tagOnly;
    private final TagKey<Fluid> tag;
    /** The id and type arms; the registries are frozen before any condition runs. */
    private Set<FluidType> byId;

    private FluidMatch(ResourceLocation id, boolean tagOnly) {
        this.id = id;
        this.tagOnly = tagOnly;
        this.tag = TagKey.create(Registries.FLUID, id);
    }

    /** Null when {@code raw} is not a resource location. A bare path means {@code minecraft:}. */
    static FluidMatch parse(String raw) {
        boolean tagOnly = raw.startsWith("#");
        ResourceLocation id = ResourceLocation.tryParse(tagOnly ? raw.substring(1) : raw);
        return id == null ? null : new FluidMatch(id, tagOnly);
    }

    /** The parsed id with any {@code #} dropped. */
    ResourceLocation id() { return id; }

    boolean tagOnly() { return tagOnly; }

    /** The fluid types this names now. The tag arm is read live, since tags rebind on reload. */
    Set<FluidType> types() {
        Set<FluidType> fromTag = tagTypes();
        Set<FluidType> fromId = idTypes();
        if (fromTag.isEmpty()) return fromId;
        Set<FluidType> out = Collections.newSetFromMap(new IdentityHashMap<>());
        out.addAll(fromId);
        out.addAll(fromTag);
        return out;
    }

    private Set<FluidType> idTypes() {
        if (tagOnly) return Set.of();
        Set<FluidType> cached = byId;
        if (cached != null) return cached;
        Set<FluidType> out = Collections.newSetFromMap(new IdentityHashMap<>());
        if (BuiltInRegistries.FLUID.containsKey(id)) add(out, BuiltInRegistries.FLUID.get(id).getFluidType());
        if (NeoForgeRegistries.FLUID_TYPES.containsKey(id)) add(out, NeoForgeRegistries.FLUID_TYPES.get(id));
        byId = out;
        return out;
    }

    private Set<FluidType> tagTypes() {
        var holders = BuiltInRegistries.FLUID.getTag(tag);
        if (holders.isEmpty()) return Set.of();
        Set<FluidType> out = Collections.newSetFromMap(new IdentityHashMap<>());
        holders.get().forEach(h -> add(out, h.value().getFluidType()));
        return out;
    }

    private static void add(Set<FluidType> out, FluidType type) {
        if (type != null && !type.isAir()) out.add(type);
    }
}
