package com.cyberday1.neoorigins.power.capability;

import com.cyberday1.neoorigins.compat.LegacyFluidIds;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Runtime side of {@code neoorigins:ignore_fluid}: maps a live {@link FluidState}
 * to the capability tags that would suppress it, and answers "should this entity
 * pretend this fluid is not there?".
 *
 * <p><b>Why the split.</b> {@code IgnoreFluidPower.capabilities} must stay
 * registry-free: it runs during datapack load and login sync, and an unknown or
 * modded fluid id has to degrade to a no-op instead of throwing. So the power
 * emits the author's ids verbatim as {@code ignore_fluid:<id>} strings and the
 * reverse resolution (fluid instance → candidate tag strings) happens here,
 * game-side, where the registries are populated and frozen.
 *
 * <p><b>One fluid per kind, plus its legacy flowing id.</b> Up to 26.3, vanilla
 * water was two fluids, {@code minecraft:water} and {@code minecraft:flowing_water},
 * sharing one NeoForge {@code FluidType}, and naming either covered the type so a
 * poured bucket was ignored too. 26.4 merged them into one fluid with a
 * {@code source} property and NeoForge dropped {@code FluidType}, so a fluid is now
 * the whole kind, modded ones included. To keep 26.3 packs working, a fluid answers
 * to its own id and to its old {@code ns:flowing_<path>} id (see
 * {@link LegacyFluidIds#legacyFlowingAlias}).
 *
 * <p><b>Tags are not cached.</b> Fluid tags rebind on datapack reload, so the
 * tag arm reads {@code Holder#tags()} live. It is only reached for a player who
 * already answered yes to the {@link #MARKER} gate.
 */
public final class IgnoreFluidCapabilities {

    private IgnoreFluidCapabilities() {}

    /**
     * Cheap "does this player ignore <em>any</em> fluid at all" gate. Emitted
     * alongside the per-fluid tags so the hot mixins can bail with a single
     * capability lookup instead of resolving the fluid first.
     */
    public static final String MARKER = "ignore_fluid";

    /** Prefix of the per-fluid capability tags, e.g. {@code ignore_fluid:minecraft:lava}. */
    public static final String PREFIX = "ignore_fluid:";

    /**
     * {@code "mode": "physics"} counterparts of {@link #MARKER} and {@link #PREFIX}.
     * Kept as separate tags so the detection mixins never see a physics-mode power:
     * in that mode the fluid stays detected and only its movement effects go.
     */
    public static final String PHYSICS_MARKER = "ignore_fluid_physics";
    public static final String PHYSICS_PREFIX = "ignore_fluid_physics:";

    private static final String[] NO_IDS = new String[0];

    /**
     * Fluid → the ids that name it (its own and its legacy flowing alias),
     * unprefixed so both modes' tags can be formed from it. Built once, lazily, off
     * the frozen fluid registry. Volatile + benign-race: two threads may both build
     * it, but the result is identical and immutable.
     */
    private static volatile Map<Fluid, String[]> byFluid;

    /**
     * True if {@code entity} is a player who currently ignores {@code state}'s fluid.
     *
     * <p>Side-agnostic: {@link PowerCapabilities} resolves against the server-side
     * power service or the synced client capability set as appropriate, so
     * client-predicted physics agrees with the server and does not rubber-band.
     */
    public static boolean ignores(Entity entity, FluidState state) {
        if (state == null || state.isEmpty()) return false;
        if (!(entity instanceof Player player)) return false;
        // Single cheap lookup rejects every player without the power.
        if (!PowerCapabilities.hasActive(player, MARKER)) return false;
        return matches(player, state.getType(), PREFIX);
    }

    /**
     * True if {@code entity} is a player whose {@code "mode": "physics"} power
     * covers {@code fluid}: the fluid is still there for them, it just does not
     * move them.
     */
    public static boolean ignoresPhysics(Entity entity, Fluid fluid) {
        if (fluid == null || fluid == Fluids.EMPTY) return false;
        if (!(entity instanceof Player player)) return false;
        if (!PowerCapabilities.hasActive(player, PHYSICS_MARKER)) return false;
        return matches(player, fluid, PHYSICS_PREFIX);
    }

    /**
     * True if {@code entity} is in any fluid its physics-mode power covers. Reads
     * the body scan's fluid heights, so it agrees with {@code isInWater()} and the
     * other fluid checks.
     */
    public static boolean inPhysicsIgnoredFluid(Entity entity) {
        if (!(entity instanceof Player player)) return false;
        if (!PowerCapabilities.hasActive(player, PHYSICS_MARKER)) return false;
        return entity.isInFluidMatching((e, fluid, height) -> ignoresPhysics(entity, fluid.value()));
    }

    private static boolean matches(Player player, Fluid fluid, String prefix) {
        for (String id : idsFor(fluid)) {
            if (PowerCapabilities.hasActive(player, prefix + id)) return true;
        }
        return matchesFluidTag(player, fluid, prefix);
    }

    /** {@code "#c:milk"}-style entries, resolved live because tags rebind on reload. */
    private static boolean matchesFluidTag(Player player, Fluid fluid, String prefix) {
        Iterator<TagKey<Fluid>> tags;
        try {
            tags = fluid.builtInRegistryHolder().tags().iterator();
        } catch (RuntimeException e) {
            // Tags not bound yet (early world load) — nothing to match, not a crash.
            return false;
        }
        while (tags.hasNext()) {
            if (PowerCapabilities.hasActive(player, prefix + "#" + tags.next().location())) {
                return true;
            }
        }
        return false;
    }

    private static String[] idsFor(Fluid fluid) {
        if (!ensureBuilt()) return NO_IDS;
        String[] ids = byFluid.get(fluid);
        return ids == null ? NO_IDS : ids;
    }

    private static boolean ensureBuilt() {
        if (byFluid != null) return true;
        // A failed build is NOT cached — retry next call rather than pinning
        // an empty map for the rest of the session.
        return build();
    }

    private static boolean build() {
        Map<Fluid, String[]> out = new IdentityHashMap<>();
        try {
            for (Fluid fluid : BuiltInRegistries.FLUID) {
                Identifier key = BuiltInRegistries.FLUID.getKey(fluid);
                if (key == null) continue;
                Identifier alias = LegacyFluidIds.legacyFlowingAlias(key);
                out.put(fluid, alias == null
                    ? new String[] {key.toString()}
                    : new String[] {key.toString(), alias.toString()});
            }
        } catch (RuntimeException e) {
            // Registry unavailable (harness / very early boot): behave as "ignores
            // nothing" rather than taking the game down, and leave the cache unset
            // so a later call can still build it.
            return false;
        }
        byFluid = out;
        return true;
    }
}
