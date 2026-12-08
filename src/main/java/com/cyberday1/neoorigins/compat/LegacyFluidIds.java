package com.cyberday1.neoorigins.compat;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

import javax.annotation.Nullable;

/**
 * Fluid ids that 26.4 merged away. Vanilla 26.4 folded {@code minecraft:flowing_water}
 * and {@code minecraft:flowing_lava} into {@code minecraft:water} and
 * {@code minecraft:lava} (one fluid with a {@code source} state property), and
 * NeoForge dropped {@code FluidType}, so a modded fluid is one registry entry too.
 *
 * <p>Packs written for 26.3 and earlier still name the flowing ids. Where a pack
 * names a fluid, {@code ns:flowing_<path>} reads as {@code ns:<path>} whenever the
 * flowing id is not itself registered and the source id is. That covers vanilla and
 * the usual modded naming; an id registered under its own name always wins, so a
 * mod that still ships a separate flowing fluid keeps it.
 */
public final class LegacyFluidIds {

    private static final String FLOWING_PREFIX = "flowing_";

    private LegacyFluidIds() {}

    /** {@code id}, or the source fluid it named before 26.4 merged flowing fluids. */
    public static Identifier canonical(Identifier id) {
        if (BuiltInRegistries.FLUID.containsKey(id)) return id;
        Identifier source = flowingSource(id);
        return source != null && BuiltInRegistries.FLUID.containsKey(source) ? source : id;
    }

    /**
     * The legacy flowing id that names {@code fluidId} on older packs, or null when
     * there is none: the path already reads {@code flowing_*}, or a fluid is
     * registered under that flowing id in its own right.
     */
    @Nullable
    public static Identifier legacyFlowingAlias(Identifier fluidId) {
        if (fluidId.getPath().startsWith(FLOWING_PREFIX)) return null;
        Identifier alias = Identifier.fromNamespaceAndPath(
            fluidId.getNamespace(), FLOWING_PREFIX + fluidId.getPath());
        return BuiltInRegistries.FLUID.containsKey(alias) ? null : alias;
    }

    /** {@code ns:flowing_x} → {@code ns:x}, by name only; null when the path has no prefix. */
    @Nullable
    static Identifier flowingSource(Identifier id) {
        String path = id.getPath();
        if (!path.startsWith(FLOWING_PREFIX) || path.length() == FLOWING_PREFIX.length()) return null;
        return Identifier.fromNamespaceAndPath(id.getNamespace(), path.substring(FLOWING_PREFIX.length()));
    }
}
