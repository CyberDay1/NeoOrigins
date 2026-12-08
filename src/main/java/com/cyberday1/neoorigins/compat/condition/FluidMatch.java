package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.compat.LegacyFluidIds;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * The {@code fluid} field of {@code submerged_in} and {@code fluid_height} when it
 * names something other than water or lava (#157). A name resolves to the fluids it
 * covers: the fluid with that id and every fluid in the fluid tag with that id,
 * which is how Apoli reads the field. A {@code #} prefix names the tag alone.
 *
 * <p>26.4 made each fluid one registry entry (NeoForge removed {@code FluidType} and
 * vanilla merged {@code flowing_water}/{@code flowing_lava} into {@code water}/
 * {@code lava}), so the fluid is now what the entity tracks. A legacy flowing id
 * resolves to its source fluid through {@link LegacyFluidIds#canonical}, which keeps
 * {@code "minecraft:flowing_lava"} matching lava as it did on 26.3, where naming
 * either fluid of a type covered the type.
 */
final class FluidMatch {

    private final Identifier id;
    private final boolean tagOnly;
    private final TagKey<Fluid> tag;
    /** The id arm; the fluid registry is frozen before any condition runs. */
    private Set<Fluid> byId;

    private FluidMatch(Identifier id, boolean tagOnly) {
        this.id = id;
        this.tagOnly = tagOnly;
        this.tag = TagKey.create(Registries.FLUID, id);
    }

    /** Null when {@code raw} is not a resource location. A bare path means {@code minecraft:}. */
    static FluidMatch parse(String raw) {
        boolean tagOnly = raw.startsWith("#");
        Identifier id = Identifier.tryParse(tagOnly ? raw.substring(1) : raw);
        return id == null ? null : new FluidMatch(id, tagOnly);
    }

    /** The parsed id with any {@code #} dropped. */
    Identifier id() { return id; }

    boolean tagOnly() { return tagOnly; }

    /** The fluids this names now. The tag arm is read live, since tags rebind on reload. */
    Set<Fluid> fluids() {
        Set<Fluid> fromTag = tagFluids();
        Set<Fluid> fromId = idFluids();
        if (fromTag.isEmpty()) return fromId;
        Set<Fluid> out = Collections.newSetFromMap(new IdentityHashMap<>());
        out.addAll(fromId);
        out.addAll(fromTag);
        return out;
    }

    private Set<Fluid> idFluids() {
        if (tagOnly) return Set.of();
        Set<Fluid> cached = byId;
        if (cached != null) return cached;
        Set<Fluid> out = Collections.newSetFromMap(new IdentityHashMap<>());
        BuiltInRegistries.FLUID.getOptional(LegacyFluidIds.canonical(id)).ifPresent(f -> add(out, f));
        byId = out;
        return out;
    }

    private Set<Fluid> tagFluids() {
        var holders = BuiltInRegistries.FLUID.get(tag);
        if (holders.isEmpty()) return Set.of();
        Set<Fluid> out = Collections.newSetFromMap(new IdentityHashMap<>());
        holders.get().forEach(h -> add(out, h.value()));
        return out;
    }

    private static void add(Set<Fluid> out, Fluid fluid) {
        if (fluid != null && fluid != Fluids.EMPTY) out.add(fluid);
    }
}
