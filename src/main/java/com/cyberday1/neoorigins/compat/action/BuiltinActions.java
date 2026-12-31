package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.compat.condition.ConditionParser;
import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.cyberday1.neoorigins.compat.registry.ActionType;
import com.cyberday1.neoorigins.compat.registry.FieldSpec;
import com.cyberday1.neoorigins.network.NeoOriginsNetwork;
import com.cyberday1.neoorigins.power.schemaform.FormFieldSpec;
import com.cyberday1.neoorigins.power.keybind.VanillaKeyMotion;
import com.cyberday1.neoorigins.service.PowerGrantService;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Vector3f;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The built-in {@link ActionType} descriptors — the registry refactor's static,
 * class-load-time source of truth for action verbs that have been migrated off
 * the {@code ActionParser} switch.
 *
 * <p><b>Why static, not just the NeoForge registry?</b> {@link com.cyberday1.neoorigins.compat.registry.CompatRegistries}
 * exposes the verb set via {@code actionKeys()}, but that reads the live registry
 * which only populates after {@code NewRegistryEvent} fires — i.e. never in the
 * headless harnesses ({@code compatTest}, {@code goldenMaster}, {@code schemaFormCheck}).
 * This table is available the moment the class loads, with or without a running
 * NeoForge, so it can back both the parser's dispatch and {@code KNOWN_TYPES}
 * auditing headlessly. At mod init {@code CompatRegistries.register} copies every
 * entry into the DeferredRegister, so runtime lookups and addon contributions
 * see the same descriptors through the registry.
 *
 * <p>Migration is verb-by-verb (locked decision D1): each entry added here lets
 * its {@code case} arm be deleted from {@code ActionParser}, gated on the
 * golden-master staying byte-identical and {@code SchemaFormCheck} green.
 */
public final class BuiltinActions {

    private BuiltinActions() {}

    /** Insertion-ordered so registration/audit output is deterministic. */
    private static final Map<Identifier, ActionType> DESCRIPTORS = new LinkedHashMap<>();
    /** Canonical {@code "neoorigins:<verb>"} string → descriptor, for hot-path dispatch. */
    private static final Map<String, ActionType> BY_KEY = new java.util.HashMap<>();

    /** Recursion guard for {@code activate_power}: power ids currently being
     *  activated on this thread. A power whose action chain re-activates a power
     *  already in flight (directly or via a cycle) is blocked, not stack-overflowed. */
    private static final ThreadLocal<java.util.Set<Identifier>> ACTIVATE_IN_FLIGHT =
        ThreadLocal.withInitial(java.util.HashSet::new);

    /** explode calls allowed per player per tick. They all go off at the player and hurt
     *  immunity absorbs most of what the extra ones deal, so more than a few is mostly lag. */
    static final int EXPLOSIONS_PER_TICK = 4;
    private static final Map<java.util.UUID, long[]> EXPLOSIONS = new java.util.concurrent.ConcurrentHashMap<>();

    public static void clearPlayer(java.util.UUID playerId) {
        EXPLOSIONS.remove(playerId);
    }

    static boolean explosionAllowed(java.util.UUID player, long tick) {
        long[] slot = EXPLOSIONS.computeIfAbsent(player, k -> new long[] { tick, 0 });
        synchronized (slot) {
            if (slot[0] != tick) { slot[0] = tick; slot[1] = 0; }
            return ++slot[1] <= EXPLOSIONS_PER_TICK;
        }
    }

    /** Lifts an entity a cancelled death or kill spared to 1 HP, so later actions in the
     *  same chain see it alive: vanilla heal does nothing at 0 HP (#172). */
    static void liftSparedEntity(net.minecraft.world.entity.LivingEntity spared) {
        if (spared != null && spared.getHealth() <= 0.0f) spared.setHealth(1.0f);
    }

    static void define(String path, ActionType.Factory factory, List<FieldSpec> fields) {
        Identifier id = Identifier.fromNamespaceAndPath(NeoOrigins.MOD_ID, path);
        ActionType type = new ActionType(id, factory, fields);
        DESCRIPTORS.put(id, type);
        BY_KEY.put(id.toString(), type);
    }

    /**
     * Define an aliased descriptor: {@code path} is the canonical id; every entry
     * in {@code aliasPaths} dispatches to the same factory. Only the canonical id
     * is registered ({@link #DESCRIPTORS} / the live registry) and counted toward
     * the type total — the aliases are known-verb synonyms (lift-and-shift of a
     * multi-label {@code case "a", "b" ->} switch arm), routed through
     * {@link #BY_KEY} so {@code ActionParser} dispatch accepts them verbatim, and
     * surfaced to {@code SchemaFormCheck} via {@link #aliasIds()} so the
     * {@code KNOWN_TYPES} parity check treats them as handled.
     */
    static void define(String path, List<String> aliasPaths,
                               ActionType.Factory factory, List<FieldSpec> fields) {
        Identifier id = Identifier.fromNamespaceAndPath(NeoOrigins.MOD_ID, path);
        List<Identifier> aliases = aliasPaths.stream()
            .map(p -> Identifier.fromNamespaceAndPath(NeoOrigins.MOD_ID, p))
            .toList();
        ActionType type = new ActionType(id, factory, fields, aliases);
        DESCRIPTORS.put(id, type);
        BY_KEY.put(id.toString(), type);
        for (Identifier alias : aliases) BY_KEY.put(alias.toString(), type);
    }

    /**
     * Transform an {@code add_velocity} {@code (x,y,z)} authored in an Apoli "space"
     * into world-space delta movement.
     *
     * <p>Faithful port of {@code io.github.apace100.apoli.util.Space#toGlobal} — same matrix
     * construction, transpose-multiply, and length/normalize semantics — so packs that
     * authored {@code "space"} on add_velocity behave exactly as on real Apoli.
     *
     * <p>{@code world} (or unknown) returns the vector unchanged. {@code local*} uses the
     * player's look direction as the forward (+z) base; {@code velocity*} uses current
     * delta movement. {@code _horizontal} zeroes the base's Y; non-{@code _normalized}
     * scales the result by the base vector's length.
     */
    static Vec3 spaceToGlobal(String space, double x, double y, double z, net.minecraft.world.entity.Entity player) {
        if (space == null || space.equals("world")) return new Vec3(x, y, z);
        Vec3 base;
        boolean normalizeBase;
        switch (space) {
            case "local", "local_horizontal", "local_horizontal_normalized" -> {
                base = player.getLookAngle();
                if (!space.equals("local")) base = new Vec3(base.x, 0, base.z);
                normalizeBase = space.equals("local_horizontal_normalized");
            }
            case "velocity", "velocity_normalized",
                 "velocity_horizontal", "velocity_horizontal_normalized" -> {
                base = player.getDeltaMovement();
                if (space.equals("velocity_horizontal") || space.equals("velocity_horizontal_normalized"))
                    base = new Vec3(base.x, 0, base.z);
                normalizeBase = space.equals("velocity_normalized")
                    || space.equals("velocity_horizontal_normalized");
            }
            default -> { return new Vec3(x, y, z); }
        }
        return alongBase(base, x, y, z, player.getYRot(), normalizeBase);
    }

    /** Turns (x,y,z) so that +z follows {@code base}. Zero when {@code base} has no length. */
    static Vec3 alongBase(Vec3 base, double x, double y, double z, float yaw, boolean normalizeBase) {
        Vector3f vec = new Vector3f((float) x, (float) y, (float) z);
        transformVectorToBase(base, vec, yaw, normalizeBase);
        return new Vec3(vec.x(), vec.y(), vec.z());
    }

    /** Apoli {@code Space#transformVectorToBase} — rotate {@code vec} so +z follows {@code base}. */
    private static void transformVectorToBase(Vec3 base, Vector3f vec, float baseYaw, boolean normalizeBase) {
        double baseScaleD = base.length();
        if (baseScaleD <= 0.007D) {
            vec.zero();
            return;
        }
        float baseScale = (float) baseScaleD;
        Vec3 normalizedBase = base.normalize();
        Matrix3f m = baseTransformMatrix(normalizedBase, baseYaw);
        if (!normalizeBase) m.scale(baseScale, baseScale, baseScale);
        vec.mulTranspose(m);
    }

    /** Apoli {@code Space#getBaseTransformMatrixFromNormalizedDirectionVector}. */
    private static Matrix3f baseTransformMatrix(Vec3 vector, float yaw) {
        double xX, xZ, zX = 0.0D, zY = vector.y, zZ = 0.0D;
        if (Math.abs(zY) != 1.0F) {
            zX = vector.x;
            zZ = vector.z;
            xX = vector.z;
            xZ = -vector.x;
            float xFactor = (float) (1 / Math.sqrt(xX * xX + xZ * xZ));
            xX *= xFactor;
            xZ *= xFactor;
        } else {
            float trigonometricYaw = -yaw * 0.0174532925F;
            xX = Mth.cos(trigonometricYaw);
            xZ = -Mth.sin(trigonometricYaw);
        }
        Matrix3f res = new Matrix3f();
        res.set(0, 0, (float) xX);
        res.set(1, 0, 0.0F);
        res.set(2, 0, (float) xZ);
        res.set(0, 1, (float) (zY * xZ));
        res.set(1, 1, (float) (zZ * xX - zX * xZ));
        res.set(2, 1, (float) (-zY * xX));
        res.set(0, 2, (float) zX);
        res.set(1, 2, (float) zY);
        res.set(2, 2, (float) zZ);
        return res;
    }

    static {
        // nothing — explicit no-op. Lift-and-shift of `case "neoorigins:nothing"
        // -> EntityAction.noop()`. No config fields.
        define("nothing", (json, ctx) -> EntityAction.noop(), List.of());

        // extinguish — clear the player's fire. No config fields.
        define("extinguish", (json, ctx) -> player -> player.clearFire(), List.of());

        // dismount — stop riding the current vehicle. No config fields.
        define("dismount", (json, ctx) -> player -> player.stopRiding(), List.of());

        // Vanilla sets the flag before clearing it, so skip idle players to avoid a spurious update.
        define("stop_fall_flying", (json, ctx) -> player -> {
            if (player.isFallFlying()) player.stopFallFlying();
        }, List.of());

        // heal — restore health. Lift-and-shift of parseHeal. `amount` is
        // optional at parse time (parser falls back to 1.0), so it's modelled
        // optional-with-default rather than required — the FieldSpec reflects the
        // parser's actual contract, which collapses the two redundant schema
        // branches (shared "amount-only" vs. the per-verb branch) into one shape.
        define("heal",
            (json, ctx) -> {
                float amount = json.has("amount") ? json.get("amount").getAsFloat() : 1.0f;
                return player -> player.heal(amount);
            },
            List.of(new FieldSpec("amount", FormFieldSpec.Kind.NUMBER, false)
                .def(1.0)
                .doc("Health points to restore (1.0 = half a heart; default 1.0).")));

        // exhaust — add food exhaustion. Lift-and-shift of parseExhaust. `amount`
        // is optional at parse time (parser falls back to 1.0), so it is modelled
        // optional-with-default; the parser is the contract, not the schema's
        // shared amount-only `required` branch.
        define("exhaust",
            (json, ctx) -> {
                float amount = json.has("amount") ? json.get("amount").getAsFloat() : 1.0f;
                return player -> player.getFoodData().addExhaustion(amount);
            },
            List.of(new FieldSpec("amount", FormFieldSpec.Kind.NUMBER, false)
                .def(1.0)
                .range(0.0, null)
                .doc("Exhaustion points added (default 1.0).")));

        // gain_air — restore air supply, clamped to max. Lift-and-shift of
        // parseGainAir. `amount` optional (parser default 10).
        define("gain_air",
            (json, ctx) -> {
                int amount = json.has("amount") ? json.get("amount").getAsInt() : 10;
                return player -> player.setAirSupply(
                    Math.min(player.getMaxAirSupply(), player.getAirSupply() + amount));
            },
            List.of(new FieldSpec("amount", FormFieldSpec.Kind.INTEGER, false)
                .def(10)
                .doc("Air-supply ticks to add, clamped to max (default 10).")));

        // feed — eat food + saturation. Lift-and-shift of parseFeed. Both fields
        // optional (parser defaults food=1, saturation=0.0).
        define("feed",
            (json, ctx) -> {
                int food = json.has("food") ? json.get("food").getAsInt() : 1;
                float saturation = json.has("saturation") ? json.get("saturation").getAsFloat() : 0.0f;
                return player -> player.getFoodData().eat(food, saturation);
            },
            List.of(
                new FieldSpec("food", FormFieldSpec.Kind.INTEGER, false)
                    .def(1)
                    .range(0.0, null)
                    .doc("Food points added (default 1)."),
                new FieldSpec("saturation", FormFieldSpec.Kind.NUMBER, false)
                    .def(0.0)
                    .range(0.0, null)
                    .doc("Saturation points added (default 0.0).")));

        // set_fall_distance — overwrite the player's fall distance. Lift-and-shift
        // of parseSetFallDistance. `fall_distance` optional (parser default 0.0).
        define("set_fall_distance",
            (json, ctx) -> {
                float distance = json.has("fall_distance") ? json.get("fall_distance").getAsFloat() : 0.0f;
                return player -> player.fallDistance = distance;
            },
            List.of(new FieldSpec("fall_distance", FormFieldSpec.Kind.NUMBER, false)
                .def(0.0)
                .doc("New fall distance value (default 0.0 — resets fall damage).")));

        // set_on_fire — set remaining fire ticks. Lift-and-shift of parseSetOnFire.
        // `ticks` optional (parser default 20).
        define("set_on_fire",
            (json, ctx) -> {
                int ticks = json.has("ticks") ? json.get("ticks").getAsInt()
                          : json.has("duration") ? json.get("duration").getAsInt() : 20;
                return player -> player.setRemainingFireTicks(ticks);
            },
            List.of(new FieldSpec("ticks", FormFieldSpec.Kind.INTEGER, false)
                .def(20)
                .range(0.0, null)
                .doc("Fire duration in ticks (default 20 = 1s). Apoli `duration` is also accepted."),
                new FieldSpec("duration", FormFieldSpec.Kind.INTEGER, false)
                .range(0.0, null)
                .doc("Apoli alias for ticks.")));

        // trigger_cooldown — start a power's cooldown. Lift-and-shift of
        // parseTriggerCooldown. `power` is the only hard requirement (parser
        // no-ops when absent); `cooldown` optional (parser default 20).
        // Besides the active-power cooldown store, this also arms Apoli
        // origins:cooldown powers: those are countdown RESOURCES (0 == ready,
        // >0 == remaining), so any state key matching `power` (wildcards like
        // "*:*_timer" included) that has a registered cooldown duration is set
        // to that duration — the Chaotic Chemist immunity-shot pattern
        // (trigger_cooldown, then gate on `resource *:*_timer > 0`).
        define("trigger_cooldown",
            (json, ctx) -> {
                int cooldown = json.has("cooldown") ? json.get("cooldown").getAsInt() : 20;
                String powerId = json.has("power") ? json.get("power").getAsString() : null;
                if (powerId == null) return EntityAction.noop();
                return player -> {
                    var data = player.getData(com.cyberday1.neoorigins.attachment.OriginAttachments.originData());
                    data.setCooldown(powerId, player.tickCount, cooldown);
                    // Show it on the ability HUD when the power has a slot (#163).
                    com.cyberday1.neoorigins.network.NeoOriginsNetwork.syncCooldownForPower(player, powerId, cooldown);
                    var state = player.getData(
                        com.cyberday1.neoorigins.compat.CompatAttachments.resourceState());
                    boolean armed = false;
                    for (String k : state.matchingKeys(powerId)) {
                        Integer duration =
                            com.cyberday1.neoorigins.compat.CompatAttachments.cooldownDuration(k);
                        if (duration != null) {
                            state.set(k, duration);
                            armed = true;
                        }
                    }
                    if (armed) {
                        com.cyberday1.neoorigins.compat.CompatAttachments.syncResourceValuesToClient(player);
                    }
                };
            },
            List.of(
                new FieldSpec("power", FormFieldSpec.Kind.STRING, true)
                    .doc("Power id whose cooldown to start."),
                new FieldSpec("cooldown", FormFieldSpec.Kind.INTEGER, false)
                    .def(20)
                    .range(0.0, null)
                    .doc("Cooldown duration in ticks (20 = 1s; default 20).")));

        // add_velocity — push (or set) the player's delta movement. Lift-and-shift
        // of parseAddVelocity. All fields optional (x/y/z default 0, set false).
        // hurtMarked is set so the client doesn't discard the server velocity.
        define("add_velocity",
            (json, ctx) -> {
                double x = json.has("x") ? json.get("x").getAsDouble() : 0;
                double y = json.has("y") ? json.get("y").getAsDouble() : 0;
                double z = json.has("z") ? json.get("z").getAsDouble() : 0;
                boolean set = json.has("set") && json.get("set").getAsBoolean();
                String space = json.has("space") ? json.get("space").getAsString() : "world";
                return VanillaKeyMotion.afterTravelIfPolled(player -> {
                    Vec3 v = spaceToGlobal(space, x, y, z, player);
                    if (set) player.setDeltaMovement(v.x, v.y, v.z);
                    else player.push(v.x, v.y, v.z);
                    player.hurtMarked = true;
                });
            },
            List.of(
                new FieldSpec("x", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("X velocity component (default 0)."),
                new FieldSpec("y", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Y velocity component (default 0)."),
                new FieldSpec("z", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Z velocity component (default 0)."),
                new FieldSpec("set", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("If true, replaces delta movement instead of pushing additively."),
                new FieldSpec("space", FormFieldSpec.Kind.ENUM, false)
                    .options("world", "local", "local_horizontal", "local_horizontal_normalized",
                             "velocity", "velocity_normalized",
                             "velocity_horizontal", "velocity_horizontal_normalized")
                    .def("world")
                    .doc("Coordinate space for x/y/z. world = absolute axes (default); "
                       + "local = relative to look direction (+z = forward); "
                       + "velocity = relative to current movement direction. "
                       + "_horizontal variants ignore vertical look/velocity; "
                       + "_normalized variants ignore the base vector's length.")));

        // dash — impulse along the player's look vector. Lift-and-shift of
        // parseDash. All fields optional (strength 1.5, allow_vertical true,
        // set_velocity false).
        define("dash",
            (json, ctx) -> {
                float strength = json.has("strength") ? json.get("strength").getAsFloat() : 1.5f;
                boolean allowVertical = !json.has("allow_vertical") || json.get("allow_vertical").getAsBoolean();
                boolean setVelocity = json.has("set_velocity") && json.get("set_velocity").getAsBoolean();
                return player -> {
                    net.minecraft.world.phys.Vec3 look = player.getLookAngle();
                    double dx = look.x * strength;
                    double dy = allowVertical ? look.y * strength : 0.0;
                    double dz = look.z * strength;
                    if (setVelocity) {
                        player.setDeltaMovement(dx, dy, dz);
                    } else {
                        player.push(dx, dy, dz);
                    }
                    player.hurtMarked = true;
                };
            },
            List.of(
                new FieldSpec("strength", FormFieldSpec.Kind.NUMBER, false).def(1.5)
                    .doc("Impulse magnitude along player look vector (default 1.5)."),
                new FieldSpec("allow_vertical", FormFieldSpec.Kind.BOOLEAN, false).def(true)
                    .doc("If false, dash is pinned to horizontal (default true)."),
                new FieldSpec("set_velocity", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("If true, replaces delta movement instead of pushing additively.")));

        // swing_hand — animate the main-hand swing. Lift-and-shift of the inline
        // case arm. No config fields.
        define("swing_hand",
            (json, ctx) -> player -> player.swing(net.minecraft.world.InteractionHand.MAIN_HAND),
            List.of());

        // crafting_table — open a crafting menu at the player's position.
        // Lift-and-shift of the inline case arm. No config fields.
        define("crafting_table",
            (json, ctx) -> player -> player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (id, inv, p) -> new net.minecraft.world.inventory.CraftingMenu(
                    id, inv, net.minecraft.world.inventory.ContainerLevelAccess.create(p.level(), p.blockPosition())),
                net.minecraft.network.chat.Component.translatable("container.crafting"))),
            List.of());

        // invert — no-op: modifier inversion has no entity-action equivalent.
        // Lift-and-shift of the inline case arm. No config fields.
        define("invert", (json, ctx) -> EntityAction.noop(), List.of());

        // cancel_event — cancel the current dispatch if its context is cancellable.
        // Lift-and-shift of parseCancelEvent (reads ActionContextHolder, no JSON).
        define("cancel_event",
            (json, ctx) -> player -> {
                Object actionCtx = com.cyberday1.neoorigins.service.ActionContextHolder.get();
                if (actionCtx instanceof com.cyberday1.neoorigins.service.EventPowerIndex.FoodContext fc
                    && fc.event() != null) {
                    fc.event().setCanceled(true);
                    return;
                }
                if (actionCtx instanceof com.cyberday1.neoorigins.service.EventPowerIndex.EffectAppliedContext ec
                    && ec.event() != null) {
                    ec.event().setResult(net.neoforged.neoforge.event.entity.living.MobEffectEvent
                        .Applicable.Result.DO_NOT_APPLY);
                    return;
                }
                // EntityInteractContext / BlockInteractContext carry the
                // cancellable wrapper event for entity_use, villager_interact,
                // block_use, breed, tame and bonemeal dispatches (Discord
                // report: cancel_event was a no-op on villager_interact).
                if (actionCtx instanceof com.cyberday1.neoorigins.service.EventPowerIndex.EntityInteractContext eic
                    && eic.event() != null) {
                    eic.event().setCanceled(true);
                    return;
                }
                if (actionCtx instanceof com.cyberday1.neoorigins.service.EventPowerIndex.BlockInteractContext bic
                    && bic.event() != null) {
                    bic.event().setCanceled(true);
                    return;
                }
                // HitTakenContext / KillContext / ProjectileHitContext carry
                // the cancellable wrapper event for the hit_taken, kill and
                // projectile_hit dispatches. The death / land / attack /
                // block_break / block_place dispatches publish the NeoForge
                // event itself and are handled by the generic branch below.
                if (actionCtx instanceof com.cyberday1.neoorigins.service.EventPowerIndex.HitTakenContext htc
                    && htc.event() != null) {
                    htc.event().setCanceled(true);
                    return;
                }
                if (actionCtx instanceof com.cyberday1.neoorigins.service.EventPowerIndex.KillContext kc
                    && kc.event() != null) {
                    kc.event().setCanceled(true);
                    liftSparedEntity(kc.killed());
                    return;
                }
                if (actionCtx instanceof com.cyberday1.neoorigins.service.EventPowerIndex.ProjectileHitContext phc
                    && phc.event() != null) {
                    phc.event().setCanceled(true);
                    return;
                }
                if (actionCtx instanceof net.neoforged.bus.api.ICancellableEvent ce) {
                    ce.setCanceled(true);
                    if (actionCtx instanceof net.neoforged.neoforge.event.entity.living.LivingDeathEvent lde) {
                        liftSparedEntity(lde.getEntity());
                    }
                }
            },
            List.of());

        // explode — create an explosion at the player. Lift-and-shift of
        // parseExplode. All fields optional (power 3.0, destruction none, no fire).
        define("explode",
            (json, ctx) -> {
                float power = json.has("power") ? json.get("power").getAsFloat() : 3.0f;
                boolean destructive = json.has("destruction_type")
                    && !"none".equals(json.get("destruction_type").getAsString());
                boolean fire = json.has("create_fire") && json.get("create_fire").getAsBoolean();
                return player -> {
                    if (!(player.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
                    if (!explosionAllowed(player.getUUID(), sl.getGameTime())) return;
                    var blockInteraction = destructive
                        ? net.minecraft.world.level.Level.ExplosionInteraction.BLOCK
                        : net.minecraft.world.level.Level.ExplosionInteraction.NONE;
                    // Centred on the action's player, sourced from the power's holder so claim
                    // mods (and kill credit) see the caster when the action runs on someone else.
                    var owner = com.cyberday1.neoorigins.service.BlockPlacementGuard.holderOf(player);
                    if (!destructive && !fire) {
                        sl.explode(owner, player.getX(), player.getY(), player.getZ(), power,
                            fire, blockInteraction);
                        return;
                    }
                    // Protected blocks are dropped from the blast in WorldPowerEvents#onPowerExplosion.
                    com.cyberday1.neoorigins.service.BlockPlacementGuard.explodeAs(owner, () -> sl.explode(owner,
                        player.getX(), player.getY(), player.getZ(), power, fire, blockInteraction));
                };
            },
            List.of(
                new FieldSpec("power", FormFieldSpec.Kind.NUMBER, false).def(3.0).range(0.0, null)
                    .doc("Explosion strength (default 3.0; TNT = 4)."),
                new FieldSpec("destruction_type", FormFieldSpec.Kind.ENUM, false)
                    .options("none", "break", "destroy").def("none")
                    .doc("Block-interaction mode; 'none' is entity-only (default 'none')."),
                new FieldSpec("create_fire", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("Spawn fire on affected blocks (default false).")));

        // modify_food — one-shot food/saturation adjustment. Lift-and-shift of
        // parseModifyFood. All fields optional (deltas default 0), with the
        // food_component_* aliases the parser reads as fallbacks.
        define("modify_food",
            (json, ctx) -> {
                int foodDelta = json.has("food") ? json.get("food").getAsInt()
                              : json.has("food_component_food") ? json.get("food_component_food").getAsInt()
                              : 0;
                float satDelta = json.has("saturation") ? json.get("saturation").getAsFloat()
                               : json.has("food_component_saturation") ? json.get("food_component_saturation").getAsFloat()
                               : 0.0f;
                return player -> {
                    var food = player.getFoodData();
                    int newFood = Math.max(0, Math.min(20, food.getFoodLevel() + foodDelta));
                    float newSat = Math.max(0f, Math.min(newFood, food.getSaturationLevel() + satDelta));
                    food.setFoodLevel(newFood);
                    food.setSaturation(newSat);
                };
            },
            List.of(
                new FieldSpec("food", FormFieldSpec.Kind.INTEGER, false).def(0)
                    .doc("Food points delta."),
                new FieldSpec("food_component_food", FormFieldSpec.Kind.INTEGER, false)
                    .doc("Alias for food."),
                new FieldSpec("saturation", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Saturation delta."),
                new FieldSpec("food_component_saturation", FormFieldSpec.Kind.NUMBER, false)
                    .doc("Alias for saturation.")));

        // damage — hurt the player with a chosen damage source. Lift-and-shift of
        // parseDamage. `amount` optional (parser default 1.0); the source type is
        // read from a nested `source.name` string (parser default "" → generic).
        define("damage",
            (json, ctx) -> {
                float amount = json.has("amount") ? json.get("amount").getAsFloat() : 1.0f;
                // Apoli-style explicit damage-type id (e.g. minecraft:freeze). Takes
                // priority over the legacy `source.name` keyword. Resolved against the
                // DAMAGE_TYPE registry at runtime since it's a datapack registry.
                String dtStr = json.has("damage_type") ? json.get("damage_type").getAsString() : "";
                final net.minecraft.resources.Identifier dtId =
                    dtStr.isEmpty() ? null : net.minecraft.resources.Identifier.tryParse(dtStr);
                String sourceType = "";
                if (json.has("source") && json.get("source").isJsonObject()) {
                    var src = json.getAsJsonObject("source");
                    sourceType = src.has("name") ? src.get("name").getAsString() : "";
                }
                final String fSrc = sourceType;
                return player -> {
                    net.minecraft.world.damagesource.DamageSource dmgSrc = null;
                    if (dtId != null) {
                        var lookup = player.level().registryAccess()
                            .lookupOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE);
                        var holder = lookup.get(net.minecraft.resources.ResourceKey.create(
                            net.minecraft.core.registries.Registries.DAMAGE_TYPE, dtId));
                        if (holder.isPresent()) {
                            dmgSrc = new net.minecraft.world.damagesource.DamageSource(holder.get());
                        } else {
                            NeoOrigins.LOGGER.warn("[CompatB] damage: unknown damage_type '{}' — falling back to generic", dtId);
                        }
                    }
                    if (dmgSrc == null) {
                        dmgSrc = switch (fSrc) {
                            case "fire", "on_fire", "in_fire" -> player.level().damageSources().onFire();
                            case "lava"   -> player.level().damageSources().lava();
                            case "magic"  -> player.level().damageSources().magic();
                            case "starve" -> player.level().damageSources().starve();
                            case "drown"  -> player.level().damageSources().drown();
                            case "freeze" -> player.level().damageSources().freeze();
                            case "wither" -> player.level().damageSources().wither();
                            default       -> player.level().damageSources().generic();
                        };
                    }
                    player.hurt(dmgSrc, amount);
                };
            },
            List.of(
                new FieldSpec("amount", FormFieldSpec.Kind.NUMBER, false).def(1.0).range(0.0, null)
                    .doc("Damage dealt in half-hearts (default 1.0)."),
                new FieldSpec("damage_type", FormFieldSpec.Kind.STRING, false)
                    .doc("Damage-type id to attribute the hit to (e.g. minecraft:freeze, minecraft:magic). Takes priority over `source.name`; unknown ids warn and fall back to generic."),
                new FieldSpec("source", FormFieldSpec.Kind.MIXED, false)
                    .doc("Optional legacy damage source; reads `source.name` (fire/lava/magic/starve/drown/freeze/wither; default generic). Ignored when `damage_type` is set.")));

        // give — give an item stack to the player. Lift-and-shift of parseGive
        // (26.1: Identifier + lambda-internal BuiltInRegistries.ITEM.get lookup).
        // Item id (from `stack.item`/`item`) is the hard requirement; parser
        // no-ops without it. `count` optional (parser default 1).
        define("give",
            (json, ctx) -> {
                var stack = json.has("stack") ? json.getAsJsonObject("stack") : json;
                String itemId = stack.has("item") ? stack.get("item").getAsString()
                    : stack != json && stack.has("id") ? stack.get("id").getAsString() : null;
                if (itemId == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] give: missing item id — action will no-op");
                    return EntityAction.noop();
                }
                // Apoli/Origins item-stack objects use `amount`; accept that first,
                // then vanilla `count`, else default 1. Reading only `count` made
                // every Apoli-format give grant a single item.
                int count = stack.has("amount") ? stack.get("amount").getAsInt()
                          : stack.has("count") ? stack.get("count").getAsInt()
                          : 1;
                net.minecraft.resources.Identifier iid = net.minecraft.resources.Identifier.parse(itemId);
                return player -> {
                    var itemOpt = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(iid);
                    if (itemOpt.isEmpty()) return;
                    var itemStack = new net.minecraft.world.item.ItemStack(itemOpt.get(), count);
                    if (!player.getInventory().add(itemStack)) {
                        var drop = new net.minecraft.world.entity.item.ItemEntity(
                            player.level(), player.getX(), player.getY(), player.getZ(), itemStack);
                        player.level().addFreshEntity(drop);
                    }
                };
            },
            List.of(
                new FieldSpec("item", FormFieldSpec.Kind.STRING, false)
                    .doc("Item id to give (or place under `stack.item`)."),
                new FieldSpec("count", FormFieldSpec.Kind.INTEGER, false).def(1).range(1.0, null)
                    .doc("Stack size (default 1)."),
                new FieldSpec("stack", FormFieldSpec.Kind.OBJECT, false)
                    .doc("Optional nested item-stack object; its item/count override the flat fields.")
                    .children(
                        new FieldSpec("item", FormFieldSpec.Kind.STRING, false)
                            .doc("Item id for the stack (e.g. minecraft:diamond)."),
                        new FieldSpec("count", FormFieldSpec.Kind.INTEGER, false).def(1).range(1.0, null)
                            .doc("Stack size (default 1)."),
                        new FieldSpec("amount", FormFieldSpec.Kind.INTEGER, false).range(1.0, null)
                            .doc("Apoli alias for count (stack size)."))));

        // launch — push the player straight up. Lift-and-shift of parseLaunch.
        // `speed` optional (parser default 1.0).
        define("launch",
            (json, ctx) -> {
                float speed = json.has("speed") ? json.get("speed").getAsFloat() : 1.0f;
                return player -> {
                    player.push(0, speed, 0);
                    player.hurtMarked = true;
                };
            },
            List.of(new FieldSpec("speed", FormFieldSpec.Kind.NUMBER, false).def(1.0)
                .doc("Upward impulse magnitude (default 1.0).")));

        define("add_block",
            (json, ctx) -> blockTargetEntityAction(addBlockAction(json)),
            List.of(new FieldSpec("block", FormFieldSpec.Kind.STRING, true)
                .doc("Block to place in the replaceable space against the hit face. Requires a face.")));

        // set_block — place a block. Lift-and-shift of parseSetBlock (26.1:
        // Identifier + lambda-internal BuiltInRegistries.BLOCK.get().value()).
        // Block id is the hard requirement (parser no-ops without it). `keep`
        // optional (parser default false). Legacy code-registered Origins block
        // ids are remapped to their NeoOrigins equivalents.
        //
        // In Apoli set_block is a BLOCK action only (SetBlockBlockActionType; there
        // is no entity-side set_block), so its Apoli meaning is always "place at the
        // targeted position". Our translators flatten an action_on_block_use
        // `block_action` into the event's entity_action, so this registration is the
        // one a pack's block_action actually lands on — it therefore self-resolves
        // the context block first (same seam as strip/till/path/grow/transform_block
        // above) and only falls back to the actor's own position when no block
        // context is active, preserving the previous behaviour everywhere else.
        // Without this, Beholder Origin's carve placed air at the player's feet
        // instead of at the clicked sculk block.
        // The placement itself lives in applySetBlock so the block-target
        // registration in BlockTargetActionParser shares one implementation.
        define("set_block",
            (json, ctx) -> {
                net.minecraft.resources.Identifier bid = setBlockId(json);
                if (bid == null) return EntityAction.noop();
                boolean keep = json.has("keep") && json.get("keep").getAsBoolean();
                return player -> {
                    var block = lookupBlock(bid);
                    if (block == null) return;
                    net.minecraft.server.level.ServerLevel actorLevel =
                        player.level() instanceof net.minecraft.server.level.ServerLevel sl ? sl : null;
                    ActionParser.BlockTarget bt = ActionParser.extractBlockTarget(
                        com.cyberday1.neoorigins.service.ActionContextHolder.get(), actorLevel);
                    if (bt != null) applySetBlock(bt.level(), bt.pos(), block, keep, player);
                    else applySetBlock(player.level(), player.blockPosition(), block, keep, player);
                };
            },
            List.of(
                new FieldSpec("block", FormFieldSpec.Kind.STRING, true)
                    .doc("Block id to place. Placed at the targeted block when the action runs inside a block context (block_action, block_target_action, a projectile/raycast block hit), otherwise at the player's own position."),
                new FieldSpec("keep", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("If true, only place when the target position is air (default false).")));

        // clear_effect — remove one mob effect, or all when `effect` is absent.
        // Lift-and-shift of parseClearEffect (26.1: Identifier + MOB_EFFECT.get
        // returns the holder directly). An unknown id resolves at parse time and
        // no-ops with a warning.
        define("clear_effect",
            (json, ctx) -> {
                String effectId = json.has("effect") ? json.get("effect").getAsString() : null;
                if (effectId == null) {
                    return player -> player.removeAllEffects();
                }
                var effectHolder = net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT
                    .get(net.minecraft.resources.Identifier.parse(effectId)).orElse(null);
                if (effectHolder == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] clear_effect: unknown effect '{}' — action will no-op", effectId);
                    return EntityAction.noop();
                }
                return player -> player.removeEffect(effectHolder);
            },
            List.of(new FieldSpec("effect", FormFieldSpec.Kind.STRING, false)
                .doc("Mob effect id to remove; omit to clear all effects.")));

        // play_sound — play a sound at the player on the server. Lift-and-shift of
        // parsePlaySound (26.1: Identifier + SOUND_EVENT.get holder -> .value()).
        // `sound` is the hard requirement (parser no-ops without it);
        // `volume`/`pitch` optional (parser default 1.0 each).
        define("play_sound",
            (json, ctx) -> {
                String soundId = json.has("sound") ? json.get("sound").getAsString() : null;
                if (soundId == null) return EntityAction.noop();
                float volume = json.has("volume") ? json.get("volume").getAsFloat() : 1.0f;
                float pitch = json.has("pitch") ? json.get("pitch").getAsFloat() : 1.0f;
                var sound = ActionParser.actionSound(soundId);
                if (sound == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] play_sound: unknown sound '{}' — action will no-op", soundId);
                    return EntityAction.noop();
                }
                return player -> {
                    if (player.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                        sl.playSound(null, player.getX(), player.getY(), player.getZ(),
                            sound, net.minecraft.sounds.SoundSource.PLAYERS, volume, pitch);
                    }
                };
            },
            List.of(
                new FieldSpec("sound", FormFieldSpec.Kind.STRING, true)
                    .doc("Sound event id to play."),
                new FieldSpec("volume", FormFieldSpec.Kind.NUMBER, false).def(1.0).range(0.0, null)
                    .doc("Playback volume (default 1.0)."),
                new FieldSpec("pitch", FormFieldSpec.Kind.NUMBER, false).def(1.0).range(0.0, null)
                    .doc("Playback pitch (default 1.0).")));

        // emit_game_event — broadcast a vanilla game event from the player.
        // Lift-and-shift of parseEmitGameEvent (26.1: Identifier + GAME_EVENT.get
        // holder passed directly to level().gameEvent). The event id (from `event`
        // or the `game_event` alias) is the hard requirement (parser no-ops
        // without it); unknown ids resolve at parse time and no-op with a warning.
        define("emit_game_event",
            (json, ctx) -> {
                String eventId = json.has("event") ? json.get("event").getAsString()
                               : json.has("game_event") ? json.get("game_event").getAsString() : null;
                if (eventId == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] emit_game_event: missing event id — action will no-op");
                    return EntityAction.noop();
                }
                net.minecraft.resources.Identifier eid = net.minecraft.resources.Identifier.parse(eventId);
                var evOpt = net.minecraft.core.registries.BuiltInRegistries.GAME_EVENT.get(eid);
                if (evOpt.isEmpty()) {
                    NeoOrigins.LOGGER.warn("[CompatB] emit_game_event: unknown event '{}' — action will no-op", eid);
                    return EntityAction.noop();
                }
                final var gameEvent = evOpt.get();
                return player -> player.level().gameEvent(player, gameEvent, player.position());
            },
            List.of(
                new FieldSpec("event", FormFieldSpec.Kind.STRING, false)
                    .doc("Game event id to emit (or use the `game_event` alias)."),
                new FieldSpec("game_event", FormFieldSpec.Kind.STRING, false)
                    .doc("Alias for event.")));

        // trigger_morph_animation — play (or stop) a triggerable animation on the
        // dummy entity that `neoorigins:entity_model` is drawing for the player.
        //
        // The dummy is client-side only and every observer has their own copy, so
        // this verb resolves nothing here: it validates the JSON and broadcasts.
        // NeoOriginsNetwork checks ServerMorphState before it spends a packet, so
        // an un-morphed player is a map lookup and silence.
        //
        // Honest limit (documented in ACTIONS.md, not enforced here): GeckoLib's
        // tryTriggerAnimation only matches names the MOB'S OWN AUTHOR registered
        // via triggerableAnim(...). A pack author cannot invent an animation name,
        // and an unregistered one is indistinguishable from a working one at parse
        // time — the call returns void and does nothing.
        define("trigger_morph_animation",
            (json, ctx) -> {
                String animation = json.has("animation") ? json.get("animation").getAsString() : null;
                if (animation == null || animation.isEmpty()) {
                    NeoOrigins.LOGGER.warn("[CompatB] trigger_morph_animation: missing animation name — action will no-op");
                    return EntityAction.noop();
                }
                // Absent controller stays absent rather than becoming "" — the
                // libraries treat a null controller as "search every controller",
                // which is not the same as a controller literally named "".
                java.util.Optional<String> controller =
                    json.has("controller") && !json.get("controller").isJsonNull()
                        ? java.util.Optional.of(json.get("controller").getAsString())
                        : java.util.Optional.empty();
                boolean stop = json.has("stop") && json.get("stop").getAsBoolean();
                return player -> com.cyberday1.neoorigins.network.NeoOriginsNetwork
                    .sendMorphAnimation(player, controller, animation, stop);
            },
            List.of(
                new FieldSpec("animation", FormFieldSpec.Kind.STRING, true)
                    .doc("Triggerable animation name, as registered by the morph mob's own author "
                       + "via GeckoLib triggerableAnim(...). Names cannot be invented; an unknown "
                       + "name silently does nothing."),
                new FieldSpec("controller", FormFieldSpec.Kind.STRING, false)
                    .doc("Animation controller to search. Omit to let the library search every "
                       + "controller on the model."),
                new FieldSpec("stop", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("If true, stops the triggered animation instead of starting it "
                       + "(default false).")));

        // morph_entity_event — run handleEntityEvent(byte) on the morph dummy, the
        // same hook the server normally reaches through ClientboundEntityEventPacket.
        // This is what makes a morph react like the real mob: an iron golem's attack
        // swing, a villager's angry particles, a wolf's shake.
        //
        // Two authoring forms, both accepted: `event` names a vanilla constant
        // (discoverable, and re-read off Mojang's table each version), `id` is the
        // raw-byte escape hatch for modded mobs that define their own.
        //
        // SAFETY (not balance): byte 3 is refused, because LivingEntity case 3 calls
        // die() and fires LivingDeathEvent client-side for an entity that is not in
        // the world; and the id is range-checked to a signed byte so it cannot wrap
        // into a different event. Everything else is exposed unrestricted — rate and
        // appropriateness are the pack author's call.
        define("morph_entity_event",
            (json, ctx) -> {
                Byte resolved = null;
                if (json.has("event") && !json.get("event").isJsonNull()) {
                    String name = json.get("event").getAsString();
                    resolved = com.cyberday1.neoorigins.power.morph.MorphEntityEvents.byName(name);
                    if (resolved == null) {
                        NeoOrigins.LOGGER.warn(
                            "[CompatB] morph_entity_event: unknown event name '{}' — action will no-op."
                          + " Use one of {}, or the raw `id` field for a modded mob's own byte.",
                            name, com.cyberday1.neoorigins.power.morph.MorphEntityEvents.names());
                        return EntityAction.noop();
                    }
                } else if (json.has("id") && !json.get("id").isJsonNull()) {
                    int raw = json.get("id").getAsInt();
                    if (!com.cyberday1.neoorigins.power.morph.MorphEntityEvents.isDispatchable(raw)) {
                        if (raw == com.cyberday1.neoorigins.power.morph.MorphEntityEvents.DEATH) {
                            NeoOrigins.LOGGER.warn(
                                "[CompatB] morph_entity_event: id 3 (DEATH) is refused — it calls"
                              + " LivingEntity.die() on the client for an entity that is not in the"
                              + " world, firing a phantom LivingDeathEvent that other mods' listeners"
                              + " would see. Action will no-op.");
                        } else {
                            NeoOrigins.LOGGER.warn(
                                "[CompatB] morph_entity_event: id {} is outside signed-byte range"
                              + " ({}..{}) — action will no-op.",
                                raw, Byte.MIN_VALUE, Byte.MAX_VALUE);
                        }
                        return EntityAction.noop();
                    }
                    resolved = (byte) raw;
                } else {
                    NeoOrigins.LOGGER.warn("[CompatB] morph_entity_event: needs `event` or `id` — action will no-op");
                    return EntityAction.noop();
                }
                final byte event = resolved;
                return player -> com.cyberday1.neoorigins.network.NeoOriginsNetwork
                    .sendMorphEntityEvent(player, event);
            },
            List.of(
                new FieldSpec("event", FormFieldSpec.Kind.ENUM, false)
                    .options(com.cyberday1.neoorigins.power.morph.MorphEntityEvents.names()
                        .toArray(new String[0]))
                    .doc("Named vanilla entity event, lowercased from Minecraft's own EntityEvent "
                       + "constants. `death` is deliberately absent: it would fire a client-side "
                       + "LivingDeathEvent for an entity that is not in the world."),
                new FieldSpec("id", FormFieldSpec.Kind.INTEGER, false)
                    .range((double) Byte.MIN_VALUE, (double) Byte.MAX_VALUE)
                    .doc("Raw entity-event byte, for modded mobs that define their own. Ignored "
                       + "when `event` is present. 3 is refused for safety.")));

        // add_xp — grant experience points and/or levels. Lift-and-shift of
        // parseAddXp. Both fields optional (parser default 0); a zero value is
        // simply not applied.
        define("add_xp",
            (json, ctx) -> {
                int points = json.has("points") ? json.get("points").getAsInt() : 0;
                int levels = json.has("levels") ? json.get("levels").getAsInt() : 0;
                return player -> {
                    if (points != 0) player.giveExperiencePoints(points);
                    if (levels != 0) player.giveExperienceLevels(levels);
                };
            },
            List.of(
                new FieldSpec("points", FormFieldSpec.Kind.INTEGER, false).def(0)
                    .doc("Experience points to grant (default 0)."),
                new FieldSpec("levels", FormFieldSpec.Kind.INTEGER, false).def(0)
                    .doc("Experience levels to grant (default 0).")));

        // activate_power — programmatically trigger another power's activation,
        // exactly as if the player pressed its key: condition, cooldown, and
        // fail_action semantics all apply. Reaches onActivated-style powers
        // (active_self/toggle/launch on a skill slot) directly and hotkey-bound
        // powers via PowerKeybindRegistry. Powers driven purely by vanilla input
        // state (key.sneak etc., polled in onTick) have no activation entry point
        // and cannot be reached. The player must currently have the target power.
        define("activate_power",
            (json, ctx) -> {
                String powerId = json.has("power") ? json.get("power").getAsString() : null;
                if (powerId == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] activate_power: missing power id — action will no-op");
                    return EntityAction.noop();
                }
                final Identifier pid = Identifier.parse(powerId);
                return player -> {
                    java.util.Set<Identifier> inFlight = ACTIVATE_IN_FLIGHT.get();
                    if (!inFlight.add(pid)) {
                        NeoOrigins.LOGGER.warn("[CompatB] activate_power: recursive activation of '{}' blocked", pid);
                        return;
                    }
                    try {
                        // The player must actually have the power right now
                        // (origin gate + dimension restrictions + dynamic grants).
                        boolean has = false;
                        for (var h : com.cyberday1.neoorigins.service.ActiveOriginService.allPowers(player)) {
                            if (h.id().equals(pid)) { has = true; break; }
                        }
                        if (!has) return;
                        var holder = com.cyberday1.neoorigins.data.PowerDataManager.INSTANCE.getPower(pid);
                        if (holder != null && holder.isActive()) {
                            // Silent entry point deliberately: a pack is free to
                            // fire this from a per-tick trigger, and a suppression
                            // refusal must not announce itself twenty times a second.
                            holder.onActivated(player);
                        } else if (!com.cyberday1.neoorigins.power.keybind.PowerKeybindRegistry
                                .activateByPowerId(player, pid)) {
                            com.cyberday1.neoorigins.compat.CompatWarningCollector.recordActivateNoEntryPoint(pid.toString());
                        }
                    } finally {
                        inFlight.remove(pid);
                    }
                };
            },
            List.of(
                new FieldSpec("power", FormFieldSpec.Kind.STRING, true)
                    .doc("Power id to activate, as if its key were pressed — condition, "
                        + "cooldown, and fail_action of the target power all apply. "
                        + "The player must currently have the power.")));

        // grant_power accepts both legacy id fields and shares the /power flag.
        define("grant_power",
            (json, ctx) -> {
                String powerId = json.has("power") ? json.get("power").getAsString()
                               : json.has("power_id") ? json.get("power_id").getAsString() : null;
                if (powerId == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] grant_power: missing power id — action will no-op");
                    return EntityAction.noop();
                }
                final Identifier pid = Identifier.parse(powerId);
                return player -> {
                    var data = player.getData(OriginAttachments.originData());
                    // A referenced multiple can be loaded after this action is compiled.
                    boolean applied = false;
                    for (Identifier id : PowerGrantService.expand(pid)) {
                        var result = PowerGrantService.grantDynamic(player, data, id);
                        if (result == PowerGrantService.DynamicGrantResult.UNKNOWN && !data.hasDynamicGrant(id)) {
                            NeoOrigins.LOGGER.warn("[CompatB] grant_power: unknown power '{}'", id);
                        }
                        applied |= result == PowerGrantService.DynamicGrantResult.APPLIED;
                    }
                    if (applied) NeoOriginsNetwork.syncToPlayer(player);
                };
            },
            List.of(
                new FieldSpec("power", FormFieldSpec.Kind.STRING, false)
                    .doc("Power id to grant (or use the `power_id` alias)."),
                new FieldSpec("power_id", FormFieldSpec.Kind.STRING, false)
                    .doc("Alias for power."),
                new FieldSpec("source", FormFieldSpec.Kind.STRING, false)
                    .doc("Apoli-style 'source' label; accepted but ignored by this implementation.")));

        // revoke_power accepts both legacy id fields and shares the /power flag.
        define("revoke_power",
            (json, ctx) -> {
                String powerId = json.has("power") ? json.get("power").getAsString()
                               : json.has("power_id") ? json.get("power_id").getAsString() : null;
                if (powerId == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] revoke_power: missing power id — action will no-op");
                    return EntityAction.noop();
                }
                final Identifier pid = Identifier.parse(powerId);
                return player -> {
                    var data = player.getData(OriginAttachments.originData());
                    boolean changed = false;
                    for (Identifier id : PowerGrantService.expand(pid)) {
                        changed |= PowerGrantService.revokeDynamic(player, data, id);
                    }
                    if (changed) NeoOriginsNetwork.syncToPlayer(player);
                };
            },
            List.of(
                new FieldSpec("power", FormFieldSpec.Kind.STRING, false)
                    .doc("Power id to revoke (or use the `power_id` alias)."),
                new FieldSpec("power_id", FormFieldSpec.Kind.STRING, false)
                    .doc("Alias for power."),
                new FieldSpec("source", FormFieldSpec.Kind.STRING, false)
                    .doc("Apoli-style 'source' label; accepted but ignored by this implementation.")));

        MovementAndSpawnActions.register();

        // damage_attacker — hurt the attacker recorded in the current HIT_TAKEN
        // context. Lift-and-shift of parseDamageAttacker. All fields optional:
        // `amount` (default 2.0) is overridden when `amount_ratio` is present
        // (damage = incoming * ratio, min 0.5); the source type reads
        // `source.name` (default "magic"). No-ops outside a HitTakenContext.
        define("damage_attacker",
            (json, ctx) -> {
                final float amount = json.has("amount") ? json.get("amount").getAsFloat() : 2.0f;
                final boolean useRatio = json.has("amount_ratio");
                final float ratio = useRatio ? json.get("amount_ratio").getAsFloat() : 0f;
                final String srcName = json.has("source") && json.get("source").isJsonObject()
                    && json.getAsJsonObject("source").has("name")
                    ? json.getAsJsonObject("source").get("name").getAsString()
                    : "magic";
                return player -> {
                    Object actionCtx = com.cyberday1.neoorigins.service.ActionContextHolder.get();
                    if (!(actionCtx instanceof com.cyberday1.neoorigins.service.EventPowerIndex.HitTakenContext htc)) return;
                    var attacker = htc.source().getEntity();
                    if (!(attacker instanceof net.minecraft.world.entity.LivingEntity le)) return;
                    var ds = switch (srcName) {
                        case "fire", "on_fire", "in_fire" -> player.level().damageSources().onFire();
                        case "lava"    -> player.level().damageSources().lava();
                        case "magic"   -> player.level().damageSources().magic();
                        case "generic" -> player.level().damageSources().generic();
                        default        -> player.level().damageSources().magic();
                    };
                    float dmg = useRatio ? Math.max(0.5f, htc.amount() * ratio) : amount;
                    if (!Float.isFinite(dmg)) dmg = Float.MAX_VALUE;
                    le.hurt(ds, dmg);
                };
            },
            List.of(
                new FieldSpec("amount", FormFieldSpec.Kind.NUMBER, false).def(2.0).range(0.0, null)
                    .doc("Flat damage dealt to the attacker (default 2.0; ignored when amount_ratio is set)."),
                new FieldSpec("amount_ratio", FormFieldSpec.Kind.NUMBER, false)
                    .doc("If set, damage = incoming hit * this ratio (min 0.5), overriding amount."),
                new FieldSpec("source", FormFieldSpec.Kind.OBJECT, false)
                    .doc("Optional damage source; reads `source.name` (fire/lava/magic/generic; default magic).")
                    .children(
                        new FieldSpec("name", FormFieldSpec.Kind.STRING, false)
                            .doc("Damage source name: fire, lava, magic, or generic (default magic)."))));

        // attack_target — the caster swings at the context target (AttackTargetAction).
        define("attack_target",
            (json, ctx) -> AttackTargetAction.entityAction(
                json.has("use_attack_cooldown") && json.get("use_attack_cooldown").getAsBoolean()),
            List.of(
                new FieldSpec("use_attack_cooldown", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("Scale the hit by the caster's attack cooldown and reset it, like a normal swing "
                        + "(default false: always a full-strength hit that leaves the cooldown alone).")));

        // ignite_attacker — set the current HIT_TAKEN attacker on fire.
        // Lift-and-shift of parseIgniteAttacker. `ticks` optional (parser default
        // 60). No-ops outside a HitTakenContext or when the attacker is null.
        define("ignite_attacker",
            (json, ctx) -> {
                final int ticks = json.has("ticks") ? json.get("ticks").getAsInt() : 60;
                return player -> {
                    Object actionCtx = com.cyberday1.neoorigins.service.ActionContextHolder.get();
                    if (!(actionCtx instanceof com.cyberday1.neoorigins.service.EventPowerIndex.HitTakenContext htc)) return;
                    var attacker = htc.source().getEntity();
                    if (attacker == null) return;
                    attacker.setRemainingFireTicks(ticks);
                };
            },
            List.of(new FieldSpec("ticks", FormFieldSpec.Kind.INTEGER, false).def(60).range(0.0, null)
                .doc("Fire duration applied to the attacker in ticks (default 60).")));

        // effect_on_attacker — apply a mob effect to the current HIT_TAKEN attacker.
        // Lift-and-shift of parseEffectOnAttacker. `effect` is the hard requirement
        // (parser no-ops + warns without it); `duration` (default 100) and
        // `amplifier` (default 0) optional. Unknown ids resolve at parse time and
        // no-op with a warning. No-ops outside a HitTakenContext. (26.1:
        // BuiltInRegistries.MOB_EFFECT.get(Identifier).orElse(null) yields the
        // Holder directly — no getOptional/wrapAsHolder.)
        define("effect_on_attacker",
            (json, ctx) -> {
                String effectId = json.has("effect") ? json.get("effect").getAsString() : null;
                if (effectId == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] effect_on_attacker: missing effect id — no-op");
                    return EntityAction.noop();
                }
                final int duration = json.has("duration") ? json.get("duration").getAsInt() : 100;
                final int amplifier = json.has("amplifier") ? json.get("amplifier").getAsInt() : 0;
                var effectHolder = net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.get(
                    net.minecraft.resources.Identifier.parse(effectId)).orElse(null);
                if (effectHolder == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] effect_on_attacker: unknown effect '{}' — no-op", effectId);
                    return EntityAction.noop();
                }
                final var fEffectHolder = effectHolder;
                return player -> {
                    Object actionCtx = com.cyberday1.neoorigins.service.ActionContextHolder.get();
                    if (!(actionCtx instanceof com.cyberday1.neoorigins.service.EventPowerIndex.HitTakenContext htc)) return;
                    var attacker = htc.source().getEntity();
                    if (!(attacker instanceof net.minecraft.world.entity.LivingEntity le)) return;
                    le.addEffect(new net.minecraft.world.effect.MobEffectInstance(fEffectHolder, duration, amplifier));
                };
            },
            List.of(
                new FieldSpec("effect", FormFieldSpec.Kind.STRING, true)
                    .doc("Mob effect id to apply to the attacker."),
                new FieldSpec("duration", FormFieldSpec.Kind.INTEGER, false).def(100).range(0.0, null)
                    .doc("Effect duration in ticks (default 100)."),
                new FieldSpec("amplifier", FormFieldSpec.Kind.INTEGER, false).def(0).range(0.0, null)
                    .doc("Effect amplifier level (default 0).")));

        // toggle — flip (or set, if `value` is given) the toggle state for a power
        // id. Lift-and-shift of parseToggle. `power` is the hard requirement; a
        // missing/blank id records an unsupported-action warning (via
        // ActionParser.failNoop, contextId "root" to match the original) and no-ops.
        define("toggle",
            (json, ctx) -> {
                String powerId = json.has("power") ? json.get("power").getAsString() : null;
                if (powerId == null || powerId.isBlank()) {
                    return ActionParser.failNoop("neoorigins:toggle", "root", "missing 'power' field");
                }
                final Boolean explicit = json.has("value") ? json.get("value").getAsBoolean() : null;
                return player -> com.cyberday1.neoorigins.compat.Toggles.applyAction(player, powerId, explicit);
            },
            List.of(
                new FieldSpec("power", FormFieldSpec.Kind.STRING, true)
                    .doc("Power id whose toggle state to flip (or set)."),
                new FieldSpec("value", FormFieldSpec.Kind.BOOLEAN, false)
                    .doc("If present, sets the toggle to this value instead of flipping it.")));

        // add_to_set — add the current bientity target's UUID to a named entity-set
        // on the actor. Lift-and-shift of parseAddToSet. `set` is the hard
        // requirement; a missing/blank name records an unsupported-action warning
        // (via failNoop, using the dispatch contextId) and no-ops. Also no-ops when
        // no bientity context is active. `time_limit` (ticks, Apoli's field) makes
        // the entry expire; re-adding refreshes it, re-adding without one makes the
        // entry permanent (#158).
        define("add_to_set",
            (json, ctx) -> {
                String setName = json.has("set") ? json.get("set").getAsString() : null;
                if (setName == null || setName.isBlank()) {
                    return ActionParser.failNoop("neoorigins:add_to_set", ctx, "missing required field 'set'");
                }
                int limit = 0;
                if (json.has("time_limit")) {
                    var el = json.get("time_limit");
                    double ticks = el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber() ? el.getAsDouble() : 0;
                    if (ticks >= 1 && ticks <= Integer.MAX_VALUE && ticks == Math.rint(ticks)) {
                        limit = (int) ticks;
                    } else {
                        NeoOrigins.LOGGER.warn("[CompatB] add_to_set in {}: time_limit {} is not a whole"
                            + " number of ticks of at least 1, so entries are permanent", ctx, el);
                    }
                }
                final String key = setName;
                final int timeLimit = limit;
                return player -> {
                    var le = ActionParser.extractBientityTarget(com.cyberday1.neoorigins.service.ActionContextHolder.get());
                    if (le == null) return;
                    var data = player.getData(com.cyberday1.neoorigins.attachment.OriginAttachments.originData());
                    data.addToEntitySet(player, key, le.getUUID(), timeLimit);
                };
            },
            List.of(new FieldSpec("set", FormFieldSpec.Kind.STRING, true)
                        .doc("Name of the actor's entity-set to add the bientity target's UUID to."),
                    new FieldSpec("time_limit", FormFieldSpec.Kind.INTEGER, false).range(1.0, null)
                        .doc("Ticks until the entry expires. Re-adding refreshes the timer; re-adding without time_limit makes the entry permanent. Absent: permanent.")));

        // remove_from_set — remove the current bientity target's UUID from a named
        // entity-set on the actor. Lift-and-shift of parseRemoveFromSet. `set` is the
        // hard requirement; a missing/blank name records an unsupported-action
        // warning (via failNoop, using the dispatch contextId) and no-ops. Also
        // no-ops when no bientity context is active.
        define("remove_from_set",
            (json, ctx) -> {
                String setName = json.has("set") ? json.get("set").getAsString() : null;
                if (setName == null || setName.isBlank()) {
                    return ActionParser.failNoop("neoorigins:remove_from_set", ctx, "missing required field 'set'");
                }
                final String key = setName;
                return player -> {
                    // By UUID, so a delayed removal still lands after the target died or unloaded.
                    java.util.UUID id = ActionParser.extractBientityTargetUuid(com.cyberday1.neoorigins.service.ActionContextHolder.get());
                    if (id == null) return;
                    var data = player.getData(com.cyberday1.neoorigins.attachment.OriginAttachments.originData());
                    data.removeFromEntitySet(player, key, id);
                };
            },
            List.of(new FieldSpec("set", FormFieldSpec.Kind.STRING, true)
                .doc("Name of the actor's entity-set to remove the bientity target's UUID from.")));

        // clear_set — empty a named entity-set on the acting player (#158). Needs no
        // target, so it works from any action slot, a delay included.
        define("clear_set",
            (json, ctx) -> {
                String setName = json.has("set") ? json.get("set").getAsString() : null;
                if (setName == null || setName.isBlank()) {
                    return ActionParser.failNoop("neoorigins:clear_set", ctx, "missing required field 'set'");
                }
                final String key = setName;
                return player -> player.getData(com.cyberday1.neoorigins.attachment.OriginAttachments.originData())
                    .clearEntitySet(key);
            },
            List.of(new FieldSpec("set", FormFieldSpec.Kind.STRING, true)
                .doc("Name of the actor's entity-set to empty.")));

        NestedActions.register();

        // spawn_particles — broadcast particles from the player's position. Server-side
        // sendParticles, so all nearby clients see them. Simple (data-less) particle
        // types only — data-bearing particles (dust/block/item) aren't reachable from a
        // plain id and no-op with a warning. `force` is accepted but always-on here
        // (the server unconditionally broadcasts).
        define("spawn_particles",
            (json, ctx) -> {
                var particle = json.get("particle");
                int count = json.has("count") ? json.get("count").getAsInt() : 1;
                double speed = json.has("speed") ? json.get("speed").getAsDouble() : 0.0;
                double offsetY = json.has("offset_y") ? json.get("offset_y").getAsDouble() : 0.0;
                double sx = 0, sy = 0, sz = 0;
                if (json.has("spread") && json.get("spread").isJsonObject()) {
                    var sp = json.getAsJsonObject("spread");
                    sx = sp.has("x") ? sp.get("x").getAsDouble() : 0.0;
                    sy = sp.has("y") ? sp.get("y").getAsDouble() : 0.0;
                    sz = sp.has("z") ? sp.get("z").getAsDouble() : 0.0;
                }
                var options = particle == null ? net.minecraft.core.particles.ParticleTypes.POOF
                    : com.cyberday1.neoorigins.power.builtin.ParticlePower.Config.parseParticle(particle);
                if (options == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] spawn_particles: unsupported/unknown particle '{}' — no-op", particle);
                    return EntityAction.noop();
                }
                final net.minecraft.core.particles.ParticleOptions fOpts = options;
                final double fsx = sx, fsy = sy, fsz = sz, foffY = offsetY, fspeed = speed;
                final int fcount = count;
                return player -> {
                    if (!(player.level() instanceof net.minecraft.server.level.ServerLevel lvl)) return;
                    lvl.sendParticles(fOpts, player.getX(), player.getY() + foffY, player.getZ(),
                        fcount, fsx, fsy, fsz, fspeed);
                };
            },
            List.of(
                new FieldSpec("particle", FormFieldSpec.Kind.MIXED, false).def("minecraft:poof")
                    .doc("Simple particle id or a block particle object with a block id or block_state in params."),
                new FieldSpec("count", FormFieldSpec.Kind.INTEGER, false).def(1).range(0.0, null)
                    .doc("Number of particles (default 1)."),
                new FieldSpec("speed", FormFieldSpec.Kind.NUMBER, false).def(0.0).range(0.0, null)
                    .doc("Particle speed / extra-data scalar (default 0)."),
                new FieldSpec("force", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("Apoli force-render flag (accepted; the server always broadcasts)."),
                new FieldSpec("offset_y", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Vertical offset from the player's feet (default 0)."),
                new FieldSpec("spread", FormFieldSpec.Kind.OBJECT, false)
                    .doc("{x,y,z} per-axis gaussian spread radius (default 0).")));

        // drop_inventory — drop the holder's vanilla inventory, or a power inventory, as item entities.
        // The optional `item_condition` filters which stacks drop (Apoli semantics) —
        // e.g. a "drop totems" power passes an item_condition matching totems of
        // undying, so only those leave the inventory. Without a filter, all stacks
        // drop (Apoli treats an absent condition as "everything").
        // The optional `slots` and `slot` restrict the scan to the named Apoli/vanilla
        // slots (e.g. "weapon.mainhand", "weapon.offhand", "armor.head"); when neither
        // names one it means "every slot" (Apoli's default). Deano's totem_restrict power
        // relies on this to drop totems from the hands only, not the whole inventory.
        // For a power inventory the slots are that container's own (container.N).
        define("drop_inventory",
            (json, ctx) -> {
                String invType = json.has("inventory_type") ? json.get("inventory_type").getAsString() : "inventory";
                boolean throwRandomly = !json.has("throw_randomly") || json.get("throw_randomly").getAsBoolean();
                boolean retainOwnership = json.has("retain_ownership") && json.get("retain_ownership").getAsBoolean();
                boolean powerInventory = "power".equalsIgnoreCase(invType);
                if (!powerInventory && !"inventory".equalsIgnoreCase(invType)) {
                    NeoOrigins.LOGGER.warn("[CompatB] drop_inventory in {}: inventory_type '{}' unsupported (use 'inventory' or 'power') — no-op", ctx, invType);
                    return EntityAction.noop();
                }
                var itemCond = json.has("item_condition") && json.get("item_condition").isJsonObject()
                    ? com.cyberday1.neoorigins.compat.condition.ItemConditionParser.parse(json.getAsJsonObject("item_condition"))
                    : com.cyberday1.neoorigins.compat.condition.ItemCondition.alwaysTrue();
                if (powerInventory) return dropPowerInventory(json, ctx, itemCond, throwRandomly, retainOwnership);
                // null = no selector → scan the whole inventory; otherwise the resolved
                // command-slot ids (possibly empty if every listed name was unknown).
                final int[] slotIds = parseDropInventorySlots(json);
                return player -> {
                    boolean dropped = false;
                    if (slotIds == null) {
                        var inv = player.getInventory();
                        for (int i = 0; i < inv.getContainerSize(); i++) {
                            net.minecraft.world.item.ItemStack s = inv.getItem(i);
                            if (s.isEmpty() || !itemCond.test(s)) continue;
                            player.drop(s, throwRandomly, retainOwnership);
                            inv.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
                            dropped = true;
                        }
                    } else {
                        for (int id : slotIds) {
                            var acc = player.getSlot(id);
                            net.minecraft.world.item.ItemStack s = acc.get();
                            if (s.isEmpty() || !itemCond.test(s)) continue;
                            player.drop(s, throwRandomly, retainOwnership);
                            acc.set(net.minecraft.world.item.ItemStack.EMPTY);
                            dropped = true;
                        }
                    }
                    if (dropped) player.containerMenu.broadcastChanges();
                };
            },
            List.of(
                new FieldSpec("inventory_type", FormFieldSpec.Kind.STRING, false).def("inventory")
                    .doc("'inventory' (the vanilla player inventory) or 'power' (the inventory power named by `power`)."),
                new FieldSpec("power", FormFieldSpec.Kind.STRING, false)
                    .doc("With inventory_type 'power': id of the inventory power to empty. Does nothing if the player doesn't have it."),
                new FieldSpec("item_condition", FormFieldSpec.Kind.REF, false)
                    .ref("item_condition.schema.json")
                    .doc("Only drop stacks matching this item_condition. Omit to drop everything."),
                new FieldSpec("slots", FormFieldSpec.Kind.ARRAY, false)
                    .itemPattern("^[a-z0-9_.]+$")
                    .doc("Restrict to these vanilla/Apoli slot names (e.g. weapon.mainhand, weapon.offhand, armor.head). For a power inventory, use container.0, container.1 and so on. With neither slots nor slot naming one, every slot is scanned."),
                new FieldSpec("slot", FormFieldSpec.Kind.STRING, false)
                    .pattern("^[a-z0-9_.]*$")
                    .doc("A single slot name, added to any listed in slots."),
                new FieldSpec("throw_randomly", FormFieldSpec.Kind.BOOLEAN, false).def(true)
                    .doc("Scatter the dropped items (default true)."),
                new FieldSpec("retain_ownership", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("Tag drops with the thrower for pickup priority (default false).")));

        // offset — run the inner `action` with its block shifted by (x, y, z), published as a
        // RaycastBlockContext. See ActionParser.offsetOrigin for the starting block (#191).
        define("offset",
            (json, ctx) -> {
                if (!json.has("action")) {
                    NeoOrigins.LOGGER.warn("[CompatB] offset in {}: no 'action' field{} — action will no-op",
                        ctx, json.has("condition") ? " (the inner action goes in 'action', not 'condition')" : "");
                }
                EntityAction inner = ActionParser.parseField(json, "action", ctx);
                final int x = json.has("x") ? json.get("x").getAsInt() : 0;
                final int y = json.has("y") ? json.get("y").getAsInt() : 0;
                final int z = json.has("z") ? json.get("z").getAsInt() : 0;
                if (x == 0 && y == 0 && z == 0) return inner;
                return player -> {
                    net.minecraft.core.BlockPos base = ActionParser.offsetOrigin(player);
                    if (base == null) {
                        inner.execute(player);
                        return;
                    }
                    Object prev = com.cyberday1.neoorigins.service.ActionContextHolder.set(
                        new ActionParser.RaycastBlockContext(base.offset(x, y, z),
                            ActionParser.extractBlockFace(com.cyberday1.neoorigins.service.ActionContextHolder.get())));
                    try {
                        inner.execute(player);
                    } finally {
                        com.cyberday1.neoorigins.service.ActionContextHolder.restore(prev);
                    }
                };
            },
            List.of(
                new FieldSpec("action", FormFieldSpec.Kind.REF, false)
                    .ref("#")
                    .doc("Inner action to run at the offset block position."),
                new FieldSpec("x", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("X offset in blocks, from the targeted block or else the player's own block."),
                new FieldSpec("y", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Y offset in blocks, from the targeted block or else the player's own block."),
                new FieldSpec("z", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Z offset in blocks, from the targeted block or else the player's own block.")));

        // block_action_at — run `block_action` at the entity's current block position,
        // publishing that BlockPos to ActionContextHolder so nested verbs (e.g.
        // execute_command) resolve `~ ~ ~` to the block centre. Lift-and-shift of
        // parseBlockActionAt.
        define("block_action_at",
            (json, ctx) -> {
                if (!json.has("block_action")) {
                    NeoOrigins.LOGGER.warn("[CompatB] block_action_at in {}: no 'block_action' field{} — action will no-op",
                        ctx, json.has("action") ? " (the inner action goes in 'block_action', not 'action')" : "");
                }
                EntityAction blockAction = ActionParser.parseField(json, "block_action", ctx);
                return player -> {
                    net.minecraft.core.BlockPos pos = player.blockPosition();
                    Object prev = com.cyberday1.neoorigins.service.ActionContextHolder.set(
                        new ActionParser.RaycastBlockContext(pos));
                    try {
                        blockAction.execute(player);
                    } finally {
                        com.cyberday1.neoorigins.service.ActionContextHolder.restore(prev);
                    }
                };
            },
            List.of(new FieldSpec("block_action", FormFieldSpec.Kind.REF, false).ref("#")
                .doc("Action run at the entity's block position (BlockPos published to context).")));

        // kubejs_callback — hand the acting player to a callback a script
        // registered under `id` via NeoOrigins.registerCallback(id, fn).
        // Soft dep: with KubeJS absent nothing can ever be registered, so the
        // lookup misses and invoke() no-ops. Nothing KubeJS-typed is touched on
        // this path — KubeJSCallbacks holds plain Consumer<ServerPlayer>.
        define("kubejs_callback",
            (json, ctx) -> {
                if (!json.has("id")) {
                    return ActionParser.failNoop("neoorigins:kubejs_callback", ctx, "missing 'id'");
                }
                String id = json.get("id").getAsString();
                return player -> com.cyberday1.neoorigins.compat.kubejs.KubeJSCallbacks.invoke(id, player);
            },
            List.of(new FieldSpec("id", FormFieldSpec.Kind.STRING, true)
                .doc("Id the script passed to NeoOrigins.registerCallback.")));

        // swap_with_entity — swap positions (and look) with the nearest matching
        // living entity within `radius`. Lift-and-shift of parseSwapWithEntity.
        // `radius` optional (parser default 16); `target_condition` optional (parser
        // default always-true) and only applied to ServerPlayer candidates.
        define("swap_with_entity",
            (json, ctx) -> {
                final float radius = json.has("radius") ? json.get("radius").getAsFloat() : 16f;
                EntityCondition tgtCond = json.has("target_condition")
                    ? ConditionParser.parse(json.getAsJsonObject("target_condition"), ctx)
                    : EntityCondition.alwaysTrue();
                final EntityCondition fCond = tgtCond;
                return player -> {
                    var level = player.level();
                    var aabb = player.getBoundingBox().inflate(radius);
                    var candidates = level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, aabb,
                        e -> e != player && e.isAlive());
                    net.minecraft.world.entity.LivingEntity best = null;
                    double bestDist = Double.MAX_VALUE;
                    var origin = player.position();
                    for (var e : candidates) {
                        if (e instanceof net.minecraft.server.level.ServerPlayer sp && !fCond.test(sp)) continue;
                        double d = e.position().distanceToSqr(origin);
                        if (d < bestDist) { bestDist = d; best = e; }
                    }
                    if (best == null) return;
                    double px = player.getX(), py = player.getY(), pz = player.getZ();
                    float pyaw = player.getYRot(), ppitch = player.getXRot();
                    player.teleportTo(best.getX(), best.getY(), best.getZ());
                    player.setYRot(best.getYRot());
                    player.setXRot(best.getXRot());
                    best.teleportTo(px, py, pz);
                    best.setYRot(pyaw);
                    best.setXRot(ppitch);
                };
            },
            List.of(
                new FieldSpec("radius", FormFieldSpec.Kind.NUMBER, false).def(16.0).range(0.0, null)
                    .doc("Search radius for swap candidates (default 16)."),
                new FieldSpec("target_condition", FormFieldSpec.Kind.REF, false)
                    .ref("condition.schema.json")
                    .doc("Optional entity condition; applied to player candidates (default always-true).")));

        // swap_positions — dual-actor: atomically swap the actor and the resolved
        // context target's full transform (x,y,z,yaw,pitch). Unlike swap_with_entity
        // (a radius search around the holder), this uses the entity on the other side
        // of the interaction (ActionParser.extractBientityTarget) — e.g. the mob a
        // projectile hit across the room. Snapshot-first (the swap_with_entity
        // pattern): naïve sequential teleports collapse both entities to one point.
        // No-op if no target resolves. No config fields.
        define("swap_positions",
            (json, ctx) -> actor -> {
                net.minecraft.world.entity.LivingEntity target =
                    ActionParser.extractBientityTarget(
                        com.cyberday1.neoorigins.service.ActionContextHolder.get());
                if (target == null) return;
                // Snapshot BOTH transforms before moving either one.
                double ax = actor.getX(), ay = actor.getY(), az = actor.getZ();
                float ayaw = actor.getYRot(), apitch = actor.getXRot();
                double tx = target.getX(), ty = target.getY(), tz = target.getZ();
                float tyaw = target.getYRot(), tpitch = target.getXRot();
                actor.teleportTo(tx, ty, tz);
                actor.setYRot(tyaw);
                actor.setXRot(tpitch);
                target.teleportTo(ax, ay, az);
                target.setYRot(ayaw);
                target.setXRot(apitch);
            },
            List.of());

        // teleport_to_target — dual-actor: move the actor to the resolved context
        // target's position (and look). No-op if no target resolves. No config fields.
        define("teleport_to_target",
            (json, ctx) -> actor -> {
                net.minecraft.world.entity.LivingEntity target =
                    ActionParser.extractBientityTarget(
                        com.cyberday1.neoorigins.service.ActionContextHolder.get());
                if (target == null) return;
                actor.teleportTo(target.getX(), target.getY(), target.getZ());
                actor.setYRot(target.getYRot());
                actor.setXRot(target.getXRot());
            },
            List.of());

        // teleport_target_to_self — dual-actor: move the resolved context target to
        // the actor's position (and look). No-op if no target resolves. No config fields.
        define("teleport_target_to_self",
            (json, ctx) -> actor -> {
                net.minecraft.world.entity.LivingEntity target =
                    ActionParser.extractBientityTarget(
                        com.cyberday1.neoorigins.service.ActionContextHolder.get());
                if (target == null) return;
                target.teleportTo(actor.getX(), actor.getY(), actor.getZ());
                target.setYRot(actor.getYRot());
                target.setXRot(actor.getXRot());
            },
            List.of());

        // ── Item 4: entity-target spells (dual-actor) ───────────────────────────
        // Each resolves the "entity on the other side of the interaction" from the
        // active dispatch context (ActionParser.extractBientityTarget). They're
        // registered BOTH as context-resolving EntityActions here (so an author can
        // write {"type":"neoorigins:shear"} directly as an on_hit_action / target
        // action and have it hit the projectile's victim — the same shape as
        // swap_positions / teleport_to_target above) AND in TargetActionParser (so a
        // target_action wrapper reaches them on an arbitrary mob target). All no-op
        // cleanly when the target is null or not applicable.

        // shear — shear the resolved target the way vanilla/modded shears would,
        // via the NeoForge IShearable seam (sheep drop wool + set sheared, mooshroom
        // → cow + mushrooms, snow golem → drop pumpkin, bogged, modded shearables).
        // No-op when there's no target or the target isn't shearable (e.g. an already-
        // sheared sheep, or a non-shearable mob). No config fields.
        define("shear",
            (json, ctx) -> actor -> {
                net.minecraft.world.entity.LivingEntity target =
                    ActionParser.extractBientityTarget(
                        com.cyberday1.neoorigins.service.ActionContextHolder.get());
                shearTarget(target, actor);
            },
            List.of());

        // dye — set the colour of a dyeable resolved target. Field: `color` (a dye
        // colour name, e.g. "red"). Currently dyes a Sheep's wool colour; other mobs
        // (wolf/cat collars) expose no public colour setter on 26.1, so they no-op.
        // No-op when there's no target, the target is non-dyeable, or `color` is an
        // unknown dye name.
        define("dye",
            (json, ctx) -> {
                String colorName = json.has("color") ? json.get("color").getAsString() : null;
                net.minecraft.world.item.DyeColor color =
                    colorName == null ? null : net.minecraft.world.item.DyeColor.byName(colorName, null);
                if (colorName != null && color == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] dye: unknown dye colour '{}' — action will no-op", colorName);
                }
                final net.minecraft.world.item.DyeColor fColor = color;
                return actor -> {
                    if (fColor == null) return;
                    net.minecraft.world.entity.LivingEntity target =
                        ActionParser.extractBientityTarget(
                            com.cyberday1.neoorigins.service.ActionContextHolder.get());
                    dyeTarget(target, fColor);
                };
            },
            List.of(new FieldSpec("color", FormFieldSpec.Kind.STRING, false)
                .doc("Dye colour name to apply to the target (e.g. \"red\"). Dyes a sheep's wool; non-dyeable targets no-op.")));

        // force_drop — make the resolved target drop the item in a named equipment
        // slot as an item entity and clear the slot. Field: `slot`
        // (mainhand/offhand/head/chest/legs/feet; default mainhand). No-op when
        // there's no target or the slot is empty.
        define("force_drop",
            (json, ctx) -> {
                final net.minecraft.world.entity.EquipmentSlot slot = parseEquipmentSlotOrMain(
                    json.has("slot") ? json.get("slot").getAsString() : "mainhand", "force_drop");
                return actor -> {
                    net.minecraft.world.entity.LivingEntity target =
                        ActionParser.extractBientityTarget(
                            com.cyberday1.neoorigins.service.ActionContextHolder.get());
                    if (target == null) return;
                    // 26.1 delta: Entity.spawnAtLocation gained a leading ServerLevel arg.
                    if (!(target.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
                    net.minecraft.world.item.ItemStack stack = target.getItemBySlot(slot);
                    if (stack.isEmpty()) return;
                    target.setItemSlot(slot, net.minecraft.world.item.ItemStack.EMPTY);
                    target.spawnAtLocation(sl, stack);
                };
            },
            List.of(new FieldSpec("slot", FormFieldSpec.Kind.STRING, false).def("mainhand")
                .doc("Equipment slot to drop from: mainhand/offhand/head/chest/legs/feet (default mainhand).")));

        // steal_item — like force_drop, but transfer the dropped stack to the ACTOR
        // (the power holder): added to the actor's inventory, or dropped at the actor
        // if the inventory is full. Field: `slot` (default mainhand). No-op when
        // there's no target or the slot is empty.
        define("steal_item",
            (json, ctx) -> {
                final net.minecraft.world.entity.EquipmentSlot slot = parseEquipmentSlotOrMain(
                    json.has("slot") ? json.get("slot").getAsString() : "mainhand", "steal_item");
                return actor -> {
                    net.minecraft.world.entity.LivingEntity target =
                        ActionParser.extractBientityTarget(
                            com.cyberday1.neoorigins.service.ActionContextHolder.get());
                    if (target == null) return;
                    net.minecraft.world.item.ItemStack stack = target.getItemBySlot(slot);
                    if (stack.isEmpty()) return;
                    target.setItemSlot(slot, net.minecraft.world.item.ItemStack.EMPTY);
                    if (!actor.getInventory().add(stack)) {
                        actor.drop(stack, false);
                    }
                };
            },
            List.of(new FieldSpec("slot", FormFieldSpec.Kind.STRING, false).def("mainhand")
                .doc("Equipment slot to steal from: mainhand/offhand/head/chest/legs/feet (default mainhand). Item goes to the actor's inventory, or drops at the actor if full.")));

        // ── Item 5: block-target spells (block-target seam) ─────────────────────
        // Each resolves the impacted BLOCK on the other side of the interaction from
        // the active dispatch context (ActionParser.extractBlockTarget — reads the
        // BlockHitContext / a ProjectileHitContext with a block ray-trace result /
        // the raycast RaycastBlockContext). They're registered BOTH as context-
        // resolving EntityActions here (so an author can write
        // {"type":"neoorigins:strip"} directly as a projectile on_hit_action /
        // raycast block_action and have it hit the impacted block — same shape as the
        // item-4 entity spells above) AND in BlockTargetActionParser (so a
        // block_target_action wrapper reaches them). All no-op cleanly when no block
        // resolves or the block isn't applicable. The implementations live in the
        // applyStrip/applyTill/applyPath/applyGrow/applyTransformBlock helpers so
        // both registration paths share one body.

        // strip — log/wood → stripped (vanilla AxeItem.STRIPPABLES), preserving axis.
        // No fields. No-op when the block has no strip mapping.
        define("strip",
            (json, ctx) -> blockTargetEntityAction(BuiltinActions::applyStrip),
            List.of());

        // till — dirt/grass/coarse-dirt/rooted-dirt → farmland (coarse → dirt),
        // only when the block above is air (vanilla hoe rule). No fields.
        define("till",
            (json, ctx) -> blockTargetEntityAction(BuiltinActions::applyTill),
            List.of());

        // path — grass/dirt/podzol/mycelium → dirt path, only when the block above
        // is air (vanilla shovel rule). No fields.
        define("path",
            (json, ctx) -> blockTargetEntityAction(BuiltinActions::applyPath),
            List.of());

        // grow — bonemeal-style growth on a BonemealableBlock (crops/saplings/grass).
        // No fields. No-op when the block isn't bonemealable / not growable now.
        // "bonemeal" is the Apoli block-action name for the same verb (Fairy
        // Origin's verdant_touch authors `origins:bonemeal` inside area_of_effect).
        define("grow", List.of("bonemeal"),
            (json, ctx) -> blockTargetEntityAction(BuiltinActions::applyGrow),
            List.of());

        // transform_block — generic primitive: set the impacted block to `to`,
        // optionally gated on it currently being `from`. No-op when `to` is
        // missing/unknown or the `from` guard fails.
        define("transform_block",
            (json, ctx) -> {
                final net.minecraft.world.level.block.Block from =
                    resolveBlockOrNull(json.has("from") ? json.get("from").getAsString() : null, "transform_block.from");
                final net.minecraft.world.level.block.Block to =
                    resolveBlockOrNull(json.has("to") ? json.get("to").getAsString() : null, "transform_block.to");
                return blockTargetEntityAction((level, pos, actor) -> applyTransformBlock(level, pos, from, to, actor));
            },
            List.of(
                new FieldSpec("from", FormFieldSpec.Kind.STRING, false)
                    .doc("Optional block id guard; only transform when the impacted block matches (e.g. \"minecraft:stone\")."),
                new FieldSpec("to", FormFieldSpec.Kind.STRING, true)
                    .doc("Block id to set the impacted block to (e.g. \"minecraft:gold_block\").")));

        // block_target_action — block-side analogue of target_action. Resolves the
        // impacted block from the active dispatch context and runs the inner block-
        // target verb against that (level, pos, actor). No-op when no block context
        // resolves or the inner verb isn't a block-target verb (parsed by
        // BlockTargetActionParser). The actor remains the EntityAction `player` arg.
        define("block_target_action",
            (json, ctx) -> {
                if (!json.has("action") || !json.get("action").isJsonObject()) {
                    return EntityAction.noop();
                }
                BlockTargetAction inner = BlockTargetActionParser.parse(json.getAsJsonObject("action"), ctx);
                if (inner == null) return EntityAction.noop();
                return blockTargetEntityAction(inner);
            },
            List.of(new FieldSpec("action", FormFieldSpec.Kind.REF, false)
                .ref("#")
                .doc("Inner block-target verb to run on the resolved context block (strip/till/path/grow/set_block/add_block/transform_block).")));

        // change_resource / modify_resource — add to or set a resource-bar value.
        // Lift-and-shift of parseChangeResource. `modify_resource` is an alias
        // (lifts the two-label `case "change_resource","modify_resource" ->` arm).
        // `resource` is required-ish but the parser falls back to a silent no-op
        // when absent (mirrors grant_power's contract), so it is modelled optional.
        // `add` (default) clamps within the bar's [min,max]; `set` assigns directly.
        define("change_resource", List.of("modify_resource"),
            (json, ctx) -> {
                String resourceId = json.has("resource") ? json.get("resource").getAsString() : null;
                if (resourceId == null) return EntityAction.noop();
                // Apoli-derivative packs (Origins++, Medieval Origins Revival, etc.)
                // ship origins:modify_resource as a nested {"modifier": {"operation":
                // ..., "amount": ...}} shape rather than the flat {"operation",
                // "change"} we author internally. Accept both layouts so aliased
                // dispatch works without per-pack JSON edits.
                String operation;
                int change;
                if (json.has("modifier") && json.get("modifier").isJsonObject()) {
                    com.google.gson.JsonObject mod = json.getAsJsonObject("modifier");
                    operation = mod.has("operation") ? mod.get("operation").getAsString() : "add";
                    change = mod.has("amount") ? mod.get("amount").getAsInt()
                          : mod.has("value")  ? mod.get("value").getAsInt()
                          : 0;
                } else {
                    operation = json.has("operation") ? json.get("operation").getAsString() : "add";
                    change = json.has("change") ? json.get("change").getAsInt() : 0;
                }
                // Apoli's operation vocabulary maps onto our two ops. add_base_early /
                // add_base / addition / add_value / multiply_* all reduce to additive
                // for an integer resource (multipliers don't make sense at the bar
                // level — Origins authors fold scaling into the amount). set_total /
                // set / set_value snap to absolute. Anything else falls through to
                // additive.
                operation = switch (operation) {
                    case "set_total", "set_value", "set" -> "set";
                    default -> "add";
                };
                final int fChange = change;
                final String key = resourceId;
                // Wildcard write semantics: apply to every key currently matching
                // the selector (`*` glob; see ResourceState.matchingKeys). If no
                // key matches yet, the action is a no-op — pack authors should
                // ensure the matching resource power has been granted (and thus
                // seeded) before the wildcard write fires.
                final boolean wildcard = com.cyberday1.neoorigins.compat.CompatAttachments.ResourceState.isWildcard(key);
                if ("set".equals(operation)) {
                    return player -> {
                        // A backed resource takes the set through its backing, or ignores it
                        // (logged once) if the backing is additive-only. Not for wildcards.
                        if (!wildcard && com.cyberday1.neoorigins.compat.ResourceBackingRouter.handleAbsoluteSet(player, key, fChange)) {
                            return;
                        }
                        var state = player.getData(com.cyberday1.neoorigins.compat.CompatAttachments.resourceState());
                        if (wildcard) state.setAll(key, fChange);
                        else state.set(key, fChange);
                        com.cyberday1.neoorigins.compat.CompatAttachments.syncResourceValuesToClient(player);
                    };
                }
                return player -> {
                    // Backed resource: route the additive delta into its pool
                    // instead of the internal store. Not for wildcard selectors.
                    if (!wildcard && com.cyberday1.neoorigins.compat.ResourceBackingRouter.add(player, key, fChange)) {
                        com.cyberday1.neoorigins.compat.CompatAttachments.syncResourceValuesToClient(player);
                        return;
                    }
                    var state = player.getData(com.cyberday1.neoorigins.compat.CompatAttachments.resourceState());
                    if (wildcard) {
                        for (String k : state.matchingKeys(key)) {
                            clampedAddBounded(state, k, fChange);
                        }
                    } else {
                        clampedAddBounded(state, key, fChange);
                    }
                    com.cyberday1.neoorigins.compat.CompatAttachments.syncResourceValuesToClient(player);
                };
            },
            List.of(
                new FieldSpec("resource", FormFieldSpec.Kind.STRING, false)
                    .doc("Resource power id (matches the bar's defining power). `*` globs match any stored resource key."),
                new FieldSpec("operation", FormFieldSpec.Kind.ENUM, false).def("add")
                    .options("add", "set")
                    .doc("add (default) clamps within bar bounds; set assigns directly. Apoli synonyms (add_base, set_total, ...) are accepted."),
                new FieldSpec("change", FormFieldSpec.Kind.INTEGER, false).def(0)
                    .doc("Amount to add or value to set (default 0). Apoli's nested `modifier` {operation, amount} shape is also accepted.")));

        // set_resource — assign a resource-bar value directly (no clamp). Lift-and-
        // shift of parseSetResource. `resource` required-ish but parser silently
        // no-ops when absent → modelled optional. Value comes from `value`, falling
        // back to `change`, default 0.
        define("set_resource",
            (json, ctx) -> {
                String resourceId = json.has("resource") ? json.get("resource").getAsString() : null;
                if (resourceId == null) return EntityAction.noop();
                int value = json.has("value") ? json.get("value").getAsInt()
                           : json.has("change") ? json.get("change").getAsInt() : 0;
                final String key = resourceId;
                // `*` glob selectors write every matching stored key (no-op when
                // nothing matches yet) — see ResourceState.matchingKeys.
                final boolean wildcard = com.cyberday1.neoorigins.compat.CompatAttachments.ResourceState.isWildcard(key);
                return player -> {
                    // A backed resource takes the set through its backing, or ignores it
                    // (logged once) if the backing is additive-only. Not for wildcards.
                    if (!wildcard && com.cyberday1.neoorigins.compat.ResourceBackingRouter.handleAbsoluteSet(player, key, value)) {
                        return;
                    }
                    var state = player.getData(com.cyberday1.neoorigins.compat.CompatAttachments.resourceState());
                    if (wildcard) state.setAll(key, value);
                    else state.set(key, value);
                    com.cyberday1.neoorigins.compat.CompatAttachments.syncResourceValuesToClient(player);
                };
            },
            List.of(
                new FieldSpec("resource", FormFieldSpec.Kind.STRING, false)
                    .doc("Resource power id (matches the bar's defining power)."),
                new FieldSpec("value", FormFieldSpec.Kind.INTEGER, false).def(0)
                    .doc("Value to assign (falls back to `change`; default 0)."),
                new FieldSpec("change", FormFieldSpec.Kind.INTEGER, false)
                    .doc("Alias for value.")));

        // spawn_projectile / fire_projectile — spawn a projectile entity aimed
        // along the player's look. Lift-and-shift of parseSpawnProjectile.
        // `fire_projectile` is an alias (lifts the two-label switch arm). Accepts
        // Apoli synonyms: `projectile` (=entity_type), `divergence` (=inaccuracy),
        // `projectile_action` (=on_hit_action). entity_type/projectile is required-
        // ish but the parser warns + no-ops when absent → modelled optional.
        // (26.1: Identifier + BuiltInRegistries.ENTITY_TYPE.get(eid) -> Optional<Holder>
        // .get().value(); EntityType.create(sl, EntitySpawnReason.MOB_SUMMONED).)
        define("spawn_projectile", List.of("fire_projectile"),
            (json, ctx) -> {
                String entityId = json.has("entity_type") ? json.get("entity_type").getAsString()
                                : json.has("projectile") ? json.get("projectile").getAsString() : null;
                if (entityId == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] spawn_projectile: missing entity_type/projectile — no-op");
                    return EntityAction.noop();
                }
                net.minecraft.resources.Identifier eid = net.minecraft.resources.Identifier.parse(entityId);
                var entityTypeOpt = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.get(eid);
                if (entityTypeOpt.isEmpty()) {
                    NeoOrigins.LOGGER.warn("[CompatB] spawn_projectile: unknown entity '{}' — no-op", eid);
                    return EntityAction.noop();
                }
                final net.minecraft.world.entity.EntityType<?> entityType = entityTypeOpt.get().value();
                final float speed = json.has("speed") ? json.get("speed").getAsFloat() : 1.5f;
                final float inaccuracy = json.has("inaccuracy") ? json.get("inaccuracy").getAsFloat()
                    : json.has("divergence") ? json.get("divergence").getAsFloat() : 0f;
                final float verticalOffset = json.has("vertical_offset") ? json.get("vertical_offset").getAsFloat() : 0f;
                // on_hit_action: NeoOrigins extension — deferred until the
                // projectile impacts (registered in ProjectileActionRegistry).
                com.google.gson.JsonObject hitActionJson =
                    json.has("on_hit_action") && json.get("on_hit_action").isJsonObject()
                        ? json.getAsJsonObject("on_hit_action") : null;
                final EntityAction onHitAction = hitActionJson != null
                    ? ActionParser.parse(hitActionJson, ctx) : null;
                // projectile_action (Apoli): an entity_action applied IMMEDIATELY to
                // the spawned projectile (the projectile is the actor) — NOT on hit
                // and NOT on the shooter. Previously aliased to on_hit_action and run
                // against the firing player, which lit the player on fire instead of
                // the arrow. Kept as raw JSON; applied post-spawn via applyProjectileAction.
                final com.google.gson.JsonObject projectileActionJson =
                    json.has("projectile_action") && json.get("projectile_action").isJsonObject()
                        ? json.getAsJsonObject("projectile_action") : null;
                final String effectType = json.has("effect_type")
                    ? json.get("effect_type").getAsString() : null;
                // Data-driven visuals (2.1). COLOR_UNSET / SIZE_UNSET / -1 / null =
                // "not set in JSON" → the entity + renderer fall back to the
                // effect_type default, then the hardcoded default.
                final int orbColor = parseColor(json.get("orb_color"));
                final int glowColor = parseColor(json.get("glow_color"));
                final float size = json.has("size") ? json.get("size").getAsFloat()
                    : com.cyberday1.neoorigins.content.MagicOrbProjectile.SIZE_UNSET;
                final float glowSize = json.has("glow_size") ? json.get("glow_size").getAsFloat()
                    : com.cyberday1.neoorigins.content.MagicOrbProjectile.SIZE_UNSET;
                final int glowAlpha = json.has("glow_alpha") ? json.get("glow_alpha").getAsInt() : -1;
                final String shape = json.has("shape") ? json.get("shape").getAsString() : null;
                final String trailParticle = json.has("trail_particle") ? json.get("trail_particle").getAsString() : null;
                final int trailCount = json.has("count") ? json.get("count").getAsInt() : 2;
                final float trailSpread = json.has("spread") ? json.get("spread").getAsFloat() : 0.05f;
                final float trailSpeed = json.has("speed_particle") ? json.get("speed_particle").getAsFloat()
                    : json.has("trail_speed") ? json.get("trail_speed").getAsFloat() : 0.0f;
                final boolean noGravity = json.has("no_gravity") && json.get("no_gravity").getAsBoolean();
                // Apoli `count`: number of projectiles to spawn in one fire (shotgun
                // spread when combined with divergence). Only applies to plain
                // projectiles — for MagicOrb the `count` key keeps its trail-particle
                // meaning (one orb, N trail particles), so spell visuals are unchanged.
                final int rawCount = json.has("count") ? json.get("count").getAsInt() : 1;
                // Apoli `tag`: SNBT merged onto each spawned projectile (e.g.
                // "{pickup:1b}" so fired arrows can be picked back up).
                final String nbtTag = json.has("tag") ? json.get("tag").getAsString() : null;
                return player -> {
                    if (!(player.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
                    // Spatial origin: selector_action may publish a SourceEntityContext
                    // (e.g. an area_effect_cloud) that the projectile should fire FROM,
                    // using that entity's position + rotation. Owner stays the player so
                    // kill credit / arrow pickup ownership resolve to the caster.
                    Object fpCtx = com.cyberday1.neoorigins.service.ActionContextHolder.get();
                    final net.minecraft.world.entity.Entity origin =
                        fpCtx instanceof com.cyberday1.neoorigins.service.EventPowerIndex.SourceEntityContext sec
                            ? sec.sourceEntity() : player;
                    double ox = origin.getX();
                    double oy = (origin == player ? player.getEyeY() : origin.getY()) + verticalOffset;
                    double oz = origin.getZ();
                    float xRot = origin.getXRot();
                    float yRot = origin.getYRot();
                    var probe = entityType.create(sl, net.minecraft.world.entity.EntitySpawnReason.MOB_SUMMONED);
                    if (probe == null) return;
                    boolean isOrb = probe instanceof com.cyberday1.neoorigins.content.MagicOrbProjectile;
                    int shots = isOrb ? 1 : Math.max(1, rawCount);
                    for (int i = 0; i < shots; i++) {
                        var entity = (i == 0) ? probe : entityType.create(sl, net.minecraft.world.entity.EntitySpawnReason.MOB_SUMMONED);
                        if (entity == null) continue;
                        entity.setPos(ox, oy, oz);
                        // no_gravity: vanilla Entity flag — getGravity() returns 0 when set, so the
                        // projectile flies straight along its launch vector (drag still applies).
                        if (noGravity) entity.setNoGravity(true);
                        if (nbtTag != null) applyEntityTag(entity, nbtTag);
                        if (entity instanceof com.cyberday1.neoorigins.content.MagicOrbProjectile orb) {
                            if (effectType != null) orb.setEffectType(effectType);
                            if (orbColor != com.cyberday1.neoorigins.content.MagicOrbProjectile.COLOR_UNSET) orb.setOrbColor(orbColor);
                            if (glowColor != com.cyberday1.neoorigins.content.MagicOrbProjectile.COLOR_UNSET) orb.setGlowColor(glowColor);
                            if (size >= 0) orb.setSize(size);
                            if (glowSize >= 0) orb.setGlowSize(glowSize);
                            if (glowAlpha >= 0) orb.setGlowAlpha(glowAlpha);
                            if (shape != null && !shape.isEmpty()) orb.setShape(shape);
                            // Trail particle: explicit JSON id, else the effect_type shorthand default.
                            String resolvedTrail = trailParticle;
                            if ((resolvedTrail == null || resolvedTrail.isEmpty())) {
                                String d = com.cyberday1.neoorigins.api.content.vfx.VfxEffectTypes
                                    .defaults(orb.getEffectType()).trailParticle();
                                if (d != null) resolvedTrail = d;
                            }
                            if (resolvedTrail != null && !resolvedTrail.isEmpty()) orb.setTrailParticle(resolvedTrail);
                            orb.setTrailCount(Math.max(0, trailCount));
                            orb.setTrailSpread(trailSpread);
                            orb.setTrailSpeed(trailSpeed);
                        }
                        if (entity instanceof net.minecraft.world.entity.projectile.Projectile proj) {
                            proj.setOwner(player);
                            proj.shootFromRotation(origin, xRot, yRot, 0f, speed, inaccuracy);
                        } else {
                            var look = origin.getLookAngle();
                            entity.setDeltaMovement(look.x * speed, look.y * speed, look.z * speed);
                        }
                        if (!com.cyberday1.neoorigins.service.ProjectileActionRegistry.spawn(
                                sl, entity, player, onHitAction)) continue;
                        // Apoli projectile_action: run immediately on the spawned
                        // projectile (actor = projectile), e.g. set_on_fire lights the
                        // ARROW, not the shooter.
                        if (projectileActionJson != null) {
                            applyProjectileAction(entity, player, projectileActionJson, sl);
                        }
                    }
                };
            },
            List.of(
                new FieldSpec("entity_type", FormFieldSpec.Kind.STRING, false)
                    .doc("Projectile entity type id (e.g. minecraft:arrow)."),
                new FieldSpec("projectile", FormFieldSpec.Kind.STRING, false)
                    .doc("Alias for entity_type."),
                new FieldSpec("speed", FormFieldSpec.Kind.NUMBER, false).def(1.5)
                    .doc("Launch speed (default 1.5)."),
                new FieldSpec("inaccuracy", FormFieldSpec.Kind.NUMBER, false).def(0.0).range(0.0, null)
                    .doc("Random spread; 0 = perfect aim (default 0)."),
                new FieldSpec("divergence", FormFieldSpec.Kind.NUMBER, false).range(0.0, null)
                    .doc("Alias for inaccuracy."),
                new FieldSpec("vertical_offset", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Spawn-Y offset from eye height (default 0)."),
                new FieldSpec("on_hit_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Action run when the projectile hits something."),
                new FieldSpec("projectile_action", FormFieldSpec.Kind.REF, false).ref("#")
                    .doc("Entity action applied to the spawned projectile itself (actor = projectile), immediately on launch."),
                new FieldSpec("effect_type", FormFieldSpec.Kind.STRING, false)
                    .doc("Visual palette id for MagicOrb projectiles (client-side). Sets defaults for color/shape/trail_particle; explicit fields below override it."),
                new FieldSpec("orb_color", FormFieldSpec.Kind.MIXED, false)
                    .mixedTypes("string", "array")
                    .doc("Core orb color. Accepts an RGB array [r,g,b] (0-255) or a hex string \"#RRGGBB\". Overrides the effect_type color."),
                new FieldSpec("glow_color", FormFieldSpec.Kind.MIXED, false)
                    .mixedTypes("string", "array")
                    .doc("Outer-glow color (RGB array [r,g,b] or hex \"#RRGGBB\"). Defaults to the orb_color when omitted."),
                new FieldSpec("size", FormFieldSpec.Kind.NUMBER, false).range(0.0, null)
                    .doc("Core quad scale (renderer default 0.3)."),
                new FieldSpec("glow_size", FormFieldSpec.Kind.NUMBER, false).range(0.0, null)
                    .doc("Glow base scale (renderer default 0.7)."),
                new FieldSpec("glow_alpha", FormFieldSpec.Kind.INTEGER, false).range(0.0, 255.0)
                    .doc("Glow halo opacity 0-255 (renderer default 140)."),
                new FieldSpec("shape", FormFieldSpec.Kind.ENUM, false)
                    .options("cross", "cube", "ring", "sphere")
                    .doc("Procedural orb shape (default cross / effect_type default)."),
                new FieldSpec("trail_particle", FormFieldSpec.Kind.STRING, false)
                    .pattern("^[a-z0-9_.-]+:[a-z0-9_./-]+$")
                    .doc("Vanilla particle id for the flight trail (e.g. minecraft:witch). Overrides the effect_type trail."),
                new FieldSpec("count", FormFieldSpec.Kind.INTEGER, false).def(1).range(0.0, null)
                    .doc("Number of projectiles to fire (default 1; combine with divergence for a spread). "
                       + "For MagicOrb projectiles this keeps its legacy meaning: trail particles emitted per tick."),
                new FieldSpec("tag", FormFieldSpec.Kind.STRING, false)
                    .doc("SNBT compound merged onto each spawned projectile (e.g. \"{pickup:1b}\" so fired arrows can be picked up)."),
                new FieldSpec("spread", FormFieldSpec.Kind.NUMBER, false).def(0.05).range(0.0, null)
                    .doc("Trail particle position spread (default 0.05)."),
                new FieldSpec("trail_speed", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Trail particle speed/velocity (default 0)."),
                new FieldSpec("no_gravity", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("If true the projectile ignores gravity and flies straight along its launch vector (default false).")));

        // execute_command — run a command at server (permission level 2). Lift-and-
        // shift of parseExecuteCommand. `command` defaults to "" and a blank command
        // silently no-ops (parser does not hard-fail), so it is modelled optional.
        // When the dispatch context carries a BlockPos (BLOCK_BREAK/PLACE/USE or a
        // synthetic raycast hit), the command source is repositioned at that block's
        // centre so `~ ~ ~` resolves to "this block".
        // Aliased as `command`: the compat translator emits Apoli's verb name
        // (apoli:command, same field shape — a `command` string), which previously
        // fell through to the unsupported-action no-op. The alias dispatches the
        // SAME factory, so the CommandPowerGuard blacklist applies identically.
        define("execute_command", List.of("command"),
            (json, ctx) -> {
                String command = json.has("command") ? json.get("command").getAsString() : "";
                return player -> {
                    if (player.level().getServer() == null || command.isBlank()) return;
                    try {
                        net.minecraft.core.BlockPos blockPos = ActionParser.extractCommandBlockPos(
                            com.cyberday1.neoorigins.service.ActionContextHolder.get());
                        var pos = blockPos != null
                            ? net.minecraft.world.phys.Vec3.atCenterOf(blockPos)
                            : player.position();
                        var src = player.createCommandSourceStack()
                            .withSuppressedOutput()
                            .withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER)
                            .withEntity(player)
                            .withPosition(pos)
                            .withRotation(player.getRotationVector())
                            .withLevel((net.minecraft.server.level.ServerLevel) player.level());
                        // The source has to exist before the rewrite decision, because
                        // the decision is "does this already parse against it" — see
                        // rewriteIfBroken.
                        String finalCmd = rewriteIfBroken(src, command);
                        if (com.cyberday1.neoorigins.command.CommandPowerGuard.isBlocked(finalCmd)) {
                            com.cyberday1.neoorigins.command.CommandPowerGuard.warnBlocked(finalCmd, "execute_command");
                            return;
                        }
                        if (initializeLevelScore(player, finalCmd)) return;
                        com.cyberday1.neoorigins.command.CommandPowerGuard.checkParses(
                            src, finalCmd, ctx, "execute_command", true);
                        player.level().getServer().getCommands().performPrefixedCommand(src, finalCmd);
                    } catch (Exception e) {
                        NeoOrigins.LOGGER.warn("[CompatB] execute_command failed: {}", e.getMessage());
                    }
                };
            },
            List.of(new FieldSpec("command", FormFieldSpec.Kind.STRING, false).def("")
                .doc("Command to run at permission level 2; `~ ~ ~` resolves to the dispatch block when available.")));

        // drop_items — spawn one or more item stacks at the dispatch position.
        // Lift-and-shift of parseDropItems (see ActionParser's original javadoc for
        // the each/one_of semantics). `items` required-ish but the parser no-ops
        // silently when absent/empty → modelled optional.
        define("drop_items",
            (json, ctx) -> {
                if (!json.has("items") || !json.get("items").isJsonArray()) return EntityAction.noop();
                record Drop(net.minecraft.core.Holder<net.minecraft.world.item.Item> item,
                            int countMin, int countMax, float chance, int weight) {}
                List<Drop> drops = new java.util.ArrayList<>();
                for (com.google.gson.JsonElement el : json.getAsJsonArray("items")) {
                    if (!el.isJsonObject()) continue;
                    com.google.gson.JsonObject obj = el.getAsJsonObject();
                    if (!obj.has("item")) continue;
                    Identifier itemId = Identifier.parse(obj.get("item").getAsString());
                    var resolved = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(itemId).orElse(null);
                    if (resolved == null) {
                        NeoOrigins.LOGGER.warn("[CompatB] drop_items: unknown item '{}' — skipped", itemId);
                        continue;
                    }
                    int countMin = 1, countMax = 1;
                    if (obj.has("count")) {
                        com.google.gson.JsonElement cEl = obj.get("count");
                        if (cEl.isJsonArray() && cEl.getAsJsonArray().size() >= 2) {
                            countMin = cEl.getAsJsonArray().get(0).getAsInt();
                            countMax = cEl.getAsJsonArray().get(1).getAsInt();
                            if (countMax < countMin) { int t = countMin; countMin = countMax; countMax = t; }
                        } else if (cEl.isJsonPrimitive()) {
                            countMin = countMax = cEl.getAsInt();
                        }
                    }
                    float chance = obj.has("chance") ? obj.get("chance").getAsFloat() : 1.0f;
                    int weight = Math.max(1, obj.has("weight") ? obj.get("weight").getAsInt() : 1);
                    drops.add(new Drop(resolved, countMin, countMax, chance, weight));
                }
                if (drops.isEmpty()) return EntityAction.noop();

                String mode = json.has("mode") ? json.get("mode").getAsString().toLowerCase(java.util.Locale.ROOT) : "each";
                int rolls = Math.max(1, json.has("rolls") ? json.get("rolls").getAsInt() : 1);
                boolean oneOf = "one_of".equals(mode) || "single".equals(mode) || "weighted".equals(mode);
                int totalWeight = 0;
                for (Drop d : drops) totalWeight += d.weight();
                final int finalTotalWeight = totalWeight;
                final int finalRolls = rolls;
                return player -> {
                    net.minecraft.core.BlockPos blockPos = ActionParser.extractCommandBlockPos(
                        com.cyberday1.neoorigins.service.ActionContextHolder.get());
                    net.minecraft.world.phys.Vec3 spawn = blockPos != null
                        ? net.minecraft.world.phys.Vec3.atCenterOf(blockPos)
                        : player.position().add(0, 0.5, 0);
                    var random = player.getRandom();

                    if (oneOf) {
                        for (int r = 0; r < finalRolls; r++) {
                            int roll = random.nextInt(finalTotalWeight);
                            int cum = 0;
                            for (Drop d : drops) {
                                cum += d.weight();
                                if (roll < cum) {
                                    int count = d.countMin() == d.countMax() ? d.countMin()
                                        : d.countMin() + random.nextInt(d.countMax() - d.countMin() + 1);
                                    if (count > 0) {
                                        net.minecraft.world.entity.item.ItemEntity entity = new net.minecraft.world.entity.item.ItemEntity(player.level(),
                                            spawn.x, spawn.y, spawn.z, new net.minecraft.world.item.ItemStack(d.item(), count));
                                        entity.setDefaultPickUpDelay();
                                        player.level().addFreshEntity(entity);
                                    }
                                    break;
                                }
                            }
                        }
                    } else {
                        for (Drop d : drops) {
                            if (d.chance() < 1.0f && random.nextFloat() >= d.chance()) continue;
                            int count = d.countMin() == d.countMax() ? d.countMin()
                                : d.countMin() + random.nextInt(d.countMax() - d.countMin() + 1);
                            if (count <= 0) continue;
                            net.minecraft.world.entity.item.ItemEntity entity = new net.minecraft.world.entity.item.ItemEntity(player.level(),
                                spawn.x, spawn.y, spawn.z, new net.minecraft.world.item.ItemStack(d.item(), count));
                            entity.setDefaultPickUpDelay();
                            player.level().addFreshEntity(entity);
                        }
                    }
                };
            },
            List.of(
                new FieldSpec("mode", FormFieldSpec.Kind.ENUM, false).def("each")
                    .options("each", "one_of", "single", "weighted")
                    .doc("'each' rolls every entry independently; 'one_of' picks one weighted by 'weight'."),
                new FieldSpec("rolls", FormFieldSpec.Kind.INTEGER, false).def(1).range(1.0, null)
                    .doc("Number of weighted picks in one_of mode (default 1; ignored in each mode)."),
                new FieldSpec("items", FormFieldSpec.Kind.ARRAY, false)
                    .doc("Drop entries — each: {item, count (int|[min,max]), chance (each-mode), weight (one_of-mode)}.")));

        // apply_effect — add one or more mob effects. THREE SHAPES, all of which
        // Apoli accepts and which resolveEffectSpecs handles uniformly:
        //   (1) nested single-effect — "effect": {effect/id, duration, amplifier,
        //       is_ambient, show_particles, show_icon}. This is the shape Apoli
        //       itself documents and the one essentially every legacy pack writes.
        //   (2) effects[] array — every entry carries its own copy of those fields,
        //       and ALL of them are applied.
        //   (3) flat single-effect — effect/id plus the same fields on the root.
        // `effects[]` wins if both it and `effect` are present.
        define("apply_effect",
            (json, ctx) -> {
                List<EffectSpec> specs = resolveEffectSpecs(json, "apply_effect");
                if (specs.isEmpty()) return EntityAction.noop();
                if (specs.size() == 1) {
                    final EffectSpec only = specs.getFirst();
                    return player -> player.addEffect(only.toInstance());
                }
                final List<EffectSpec> all = List.copyOf(specs);
                return player -> {
                    for (EffectSpec spec : all) player.addEffect(spec.toInstance());
                };
            },
            List.of(
                // Shape 1/3 (nested or flat single-effect):
                new FieldSpec("effect", FormFieldSpec.Kind.MIXED, false)
                    .doc("The effect to apply, as either a bare effect id string or the nested "
                        + "object {effect/id, duration, amplifier, is_ambient, show_particles, "
                        + "show_icon}. Use this OR effects[]."),
                new FieldSpec("id", FormFieldSpec.Kind.STRING, false)
                    .doc("Alias for effect (flat shape)."),
                new FieldSpec("duration", FormFieldSpec.Kind.INTEGER, false).def(200).range(1.0, null)
                    .doc("Effect duration in ticks (default 200). Read off the root only in the "
                        + "flat shape; the nested object and effects[] entries carry their own."),
                new FieldSpec("amplifier", FormFieldSpec.Kind.INTEGER, false).def(0).range(0.0, null)
                    .doc("Effect amplifier (default 0 = level I). Read off the root only in the "
                        + "flat shape."),
                new FieldSpec("is_ambient", FormFieldSpec.Kind.BOOLEAN, false).def(false)
                    .doc("Reduced particle visibility (default false). Flat shape only."),
                new FieldSpec("show_particles", FormFieldSpec.Kind.BOOLEAN, false).def(true)
                    .doc("Show effect particles (default true). Flat shape only."),
                new FieldSpec("show_icon", FormFieldSpec.Kind.BOOLEAN, false).def(true)
                    .doc("Show HUD icon (default true). Flat shape only."),
                // Shape 2 (effects[] array). Wins if both it and `effect` are
                // present; every entry carries its own {effect/id, duration,
                // amplifier, is_ambient, show_particles, show_icon} and ALL are applied.
                new FieldSpec("effects", FormFieldSpec.Kind.ARRAY, false)
                    .doc("Array of {effect, duration, amplifier, is_ambient, show_particles, "
                        + "show_icon} objects; every entry is applied. Takes precedence over "
                        + "'effect' when both are present.")));

        DelegatedActions.register();

        // modify_temperature — write a player's body/ambient temperature via Cold
        // Sweat (cold_sweat). Every Cold-Sweat-typed reference is isolated in
        // compat.coldsweat.ColdSweatBridge and only class-loaded behind the
        // ModList.isLoaded("cold_sweat") gate below, so packs that use this action on
        // servers without Cold Sweat degrade to a logged no-op rather than a class-load
        // error. Cold Sweat is a SOFT dep compiled against a hand-written API stub
        // (src/apistubs/java/com/momosoftworks/coldsweat), never bundled. Gate the power
        // with "required_mods":["cold_sweat"] so it doesn't even load without the mod.
        define("modify_temperature",
            (json, ctx) -> {
                if (!json.has("amount")) {
                    NeoOrigins.LOGGER.warn(
                        "[Cold Sweat] modify_temperature in '{}' needs a numeric 'amount' — power does nothing", ctx);
                    return EntityAction.noop();
                }
                String trait = json.has("trait") ? json.get("trait").getAsString() : "core";
                double amount = json.get("amount").getAsDouble();
                String operation = json.has("operation") ? json.get("operation").getAsString() : "add";
                boolean set = "set".equalsIgnoreCase(operation);
                if (!net.neoforged.fml.ModList.get().isLoaded("cold_sweat")) {
                    NeoOrigins.LOGGER.warn(
                        "[Cold Sweat] modify_temperature in '{}' requires Cold Sweat (cold_sweat), which isn't installed — power does nothing. Gate it with \"required_mods\": [\"cold_sweat\"].",
                        ctx);
                    return EntityAction.noop();
                }
                return player ->
                    com.cyberday1.neoorigins.compat.coldsweat.ColdSweatBridge.modify(player, trait, amount, set);
            },
            List.of(
                new FieldSpec("trait", FormFieldSpec.Kind.ENUM, false)
                    .options("core", "base", "world", "heat_resistance", "cold_resistance",
                             "heat_dampening", "cold_dampening", "freezing_point", "burning_point", "rate")
                    .def("core")
                    .doc("Which Cold Sweat temperature trait to modify (default `core`). `core` is the player's body temp on a roughly -100 (freezing death) … +100 (burning death) scale, 0 = neutral. `base`/`world` use the ambient scale. `heat_resistance`/`cold_resistance`/`heat_dampening`/`cold_dampening` are 0..1-ish resistances. `freezing_point`/`burning_point` shift the body-temp thresholds; `rate` scales how fast body temp changes."),
                new FieldSpec("amount", FormFieldSpec.Kind.NUMBER, true)
                    .doc("How much to change the trait by. Positive warms, negative cools. For `core`, ±1 is a small nudge and ±100 spans the whole survivable band; for resistance/dampening traits keep it in the ~0..1 range."),
                new FieldSpec("operation", FormFieldSpec.Kind.ENUM, false)
                    .options("add", "set").def("add")
                    .doc("`add` (default) treats `amount` as a delta added to the current value; `set` overwrites the trait to `amount` outright.")));

        // Deferred pickers keep each current selection until a replacement passes validation.
        // Immediate mode deliberately clears the requested layers on opening.
        define("open_layer_picker",
            (json, ctx) -> {
                java.util.List<Identifier> layers = new java.util.ArrayList<>();
                if (json.has("layers") && json.get("layers").isJsonArray()) {
                    for (com.google.gson.JsonElement el : json.getAsJsonArray("layers")) {
                        if (!el.isJsonPrimitive()) continue;
                        Identifier id = Identifier.tryParse(el.getAsString());
                        if (id != null) layers.add(id);
                        else NeoOrigins.LOGGER.warn("[LayerPicker] open_layer_picker: bad layer id '{}' — skipped", el);
                    }
                }
                String mode = json.has("commit_mode") ? json.get("commit_mode").getAsString() : "deferred";
                boolean deferred = !"immediate".equalsIgnoreCase(mode);
                int cost = Math.max(0, json.has("cost") ? json.get("cost").getAsInt() : 0);
                String message = json.has("message") ? json.get("message").getAsString() : null;
                boolean consume = json.has("consume_item") && json.get("consume_item").getAsBoolean();
                if (layers.isEmpty()) return EntityAction.noop();
                java.util.List<Identifier> finalLayers = java.util.List.copyOf(layers);
                return player -> {
                    if (player instanceof net.minecraft.server.level.ServerPlayer sp) {
                        // consume_item removes one of the player's held item when the
                        // pick commits — capture it now (the item that triggered this).
                        net.minecraft.world.item.Item consumeItem = null;
                        if (consume) {
                            var held = sp.getMainHandItem();
                            if (!held.isEmpty()) consumeItem = held.getItem();
                        }
                        com.cyberday1.neoorigins.network.NeoOriginsNetwork.beginLayerPicker(
                            sp, finalLayers, deferred, cost, consumeItem, message);
                    }
                };
            },
            List.of(
                new FieldSpec("layers", FormFieldSpec.Kind.ARRAY, true)
                    .itemPattern("^[a-z0-9_.-]+:[a-z0-9_./-]+$")
                    .doc("Layer ids to reopen the picker for, e.g. `[\"neoorigins:origin\", \"neoorigins:class\"]`. Unknown or hidden layers are skipped; if none are valid the action does nothing."),
                new FieldSpec("commit_mode", FormFieldSpec.Kind.ENUM, false)
                    .options("deferred", "immediate").def("deferred")
                    .doc("`deferred` (default) keeps existing choices until approval and charges once on the first approved pick. Closing keeps confirmed changes. `immediate` clears the selected layers and charges XP on opening."),
                new FieldSpec("cost", FormFieldSpec.Kind.INTEGER, false)
                    .def(0).range(0.0, null)
                    .doc("XP levels charged when the player commits a pick (deferred) or immediately (immediate). 0 = free."),
                new FieldSpec("message", FormFieldSpec.Kind.STRING, false)
                    .doc("Optional chat line shown to the player when the picker opens. A translation key resolves against the active language; a plain string is shown as-is. Omit for no message."),
                new FieldSpec("consume_item", FormFieldSpec.Kind.BOOLEAN, false)
                    .def(false)
                    .doc("In deferred mode, remember the main-hand item type when opening and consume one matching item from inventory on the first approved pick. Creative players keep it. Default false.")));
    }

    /**
     * Clamped additive write that honours the key's declared bounds. Bounds
     * come from a resource's {@code ResourceMeta} when present, otherwise from a
     * {@code neoorigins:variable} declaration, otherwise unbounded. For a declared
     * variable not yet seeded for this player (grant-order race), the declared
     * start is seeded first so the result is {@code start + delta} rather than
     * {@code 0 + delta}.
     */
    private static void clampedAddBounded(
            com.cyberday1.neoorigins.compat.CompatAttachments.ResourceState state, String key, int delta) {
        com.cyberday1.neoorigins.power.builtin.ResourcePower.clampedAdd(state, key, delta);
    }

    /**
     * Resolve a mob-effect id from {@code effect} or the {@code id} synonym on the
     * given object. Lift-and-shift of {@code ActionParser.resolveEffectId} — used
     * by the multi-shape {@code apply_effect} descriptor for the nested
     * {@code effect} object, the flat root and each {@code effects[]} entry.
     *
     * <p>{@code effect} may be a bare id string OR the nested object Apoli
     * documents ({@code "effect": {"effect": "minecraft:speed", …}}), in which case
     * the id is read from inside it. Accepting only the primitive is what made
     * every nested-shape use in the wild resolve to nothing.
     */
    static String resolveEffectId(com.google.gson.JsonObject obj) {
        if (obj.has("effect")) {
            com.google.gson.JsonElement effect = obj.get("effect");
            if (effect.isJsonPrimitive()) return effect.getAsString();
            if (effect.isJsonObject()) return resolveEffectId(effect.getAsJsonObject());
        }
        if (obj.has("id") && obj.get("id").isJsonPrimitive()) {
            return obj.get("id").getAsString();
        }
        return null;
    }

    /**
     * One fully-resolved mob-effect application: a registered effect plus the five
     * {@link net.minecraft.world.effect.MobEffectInstance} flags read off the JSON.
     * Shared by the player-path {@code apply_effect} descriptor and the target-path
     * mirror in {@link TargetActionParser} so the two cannot drift apart again.
     */
    record EffectSpec(
        net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect,
        int duration,
        int amplifier,
        boolean ambient,
        boolean particles,
        boolean icon
    ) {
        net.minecraft.world.effect.MobEffectInstance toInstance() {
            return new net.minecraft.world.effect.MobEffectInstance(
                effect, duration, amplifier, ambient, particles, icon);
        }
    }

    /**
     * Resolve every mob effect an {@code apply_effect}-shaped object asks for, in
     * declaration order. Handles all three author shapes:
     *
     * <ul>
     *   <li>{@code "effects": [ … ]} — one spec per entry, ALL of them. Reading only
     *       {@code effects[0]} used to drop every effect after the first.</li>
     *   <li>{@code "effect": { … }} — Apoli's documented nested object; the id and
     *       the five flags all live inside it.</li>
     *   <li>{@code "effect": "minecraft:speed"} — flat, with the flags on the root.</li>
     * </ul>
     *
     * <p>Returns an empty list when nothing resolves, and warns when it does. The
     * silent empty return is what let a mis-shaped {@code apply_effect} look like a
     * working power for as long as it did.
     *
     * @param label verb name for the warning text ({@code apply_effect} /
     *              {@code apply_effect (target)})
     */
    static List<EffectSpec> resolveEffectSpecs(com.google.gson.JsonObject json, String label) {
        List<com.google.gson.JsonObject> entries = new java.util.ArrayList<>();
        if (json.has("effects") && json.get("effects").isJsonArray()) {
            for (com.google.gson.JsonElement el : json.getAsJsonArray("effects")) {
                if (el.isJsonObject()) entries.add(el.getAsJsonObject());
            }
        } else {
            entries.add(json);
        }

        List<EffectSpec> specs = new java.util.ArrayList<>(entries.size());
        for (com.google.gson.JsonObject entry : entries) {
            String effectId = resolveEffectId(entry);
            if (effectId == null) continue;
            // Cache mob effect holder at parse time — registry is static.
            var effectHolder = net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT
                .get(Identifier.parse(effectId)).orElse(null);
            if (effectHolder == null) {
                NeoOrigins.LOGGER.warn("[CompatB] {}: unknown mob effect '{}' — effect will be skipped",
                    label, effectId);
                continue;
            }
            // The nested `effect` object carries the instance flags; the flat and
            // effects[] shapes carry them on the entry itself.
            com.google.gson.JsonObject fields =
                entry.has("effect") && entry.get("effect").isJsonObject()
                    ? entry.getAsJsonObject("effect")
                    : entry;
            specs.add(new EffectSpec(
                effectHolder,
                fields.has("duration") ? fields.get("duration").getAsInt() : 200,
                fields.has("amplifier") ? fields.get("amplifier").getAsInt() : 0,
                fields.has("is_ambient") && fields.get("is_ambient").getAsBoolean(),
                !fields.has("show_particles") || fields.get("show_particles").getAsBoolean(),
                !fields.has("show_icon") || fields.get("show_icon").getAsBoolean()));
        }

        if (specs.isEmpty()) {
            NeoOrigins.LOGGER.warn(
                "[CompatB] {}: no effect resolved from {} — action will no-op. Expected either "
                + "\"effect\": \"<id>\", \"effect\": {\"effect\": \"<id>\", …} or \"effects\": [{…}].",
                label, json);
        }
        return specs;
    }

    /**
     * Parse a color JSON value into a packed {@code 0xRRGGBB} int. Accepts either
     * an RGB array {@code [r,g,b]} with components 0–255, or a hex string
     * {@code "#RRGGBB"} (the leading {@code #} is optional; 3-digit {@code #RGB}
     * shorthand is also expanded). Returns
     * {@link com.cyberday1.neoorigins.content.MagicOrbProjectile#COLOR_UNSET} for a
     * null/absent/unparseable value so callers can fall back to defaults.
     */
    static int parseColor(com.google.gson.JsonElement el) {
        final int UNSET = com.cyberday1.neoorigins.content.MagicOrbProjectile.COLOR_UNSET;
        if (el == null || el.isJsonNull()) return UNSET;
        try {
            if (el.isJsonArray()) {
                com.google.gson.JsonArray arr = el.getAsJsonArray();
                if (arr.size() < 3) return UNSET;
                int r = clamp255(arr.get(0).getAsInt());
                int g = clamp255(arr.get(1).getAsInt());
                int b = clamp255(arr.get(2).getAsInt());
                return (r << 16) | (g << 8) | b;
            }
            if (el.isJsonPrimitive()) {
                String s = el.getAsString().trim();
                if (s.startsWith("#")) s = s.substring(1);
                if (s.length() == 3) { // #RGB shorthand → #RRGGBB
                    s = "" + s.charAt(0) + s.charAt(0) + s.charAt(1) + s.charAt(1) + s.charAt(2) + s.charAt(2);
                }
                if (s.length() != 6) return UNSET;
                return Integer.parseInt(s, 16) & 0xFFFFFF;
            }
        } catch (RuntimeException e) {
            NeoOrigins.LOGGER.warn("[CompatB] spawn_projectile: bad color value '{}' — ignored", el);
        }
        return UNSET;
    }

    private static int clamp255(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    // ── Item 4 entity-target helpers (shared with TargetActionParser) ────────────

    /**
     * Shear {@code target} via the NeoForge {@link net.neoforged.neoforge.common.IShearable}
     * seam — the same path vanilla/modded shears use, so sheep drop wool + go bald,
     * mooshrooms convert to cows + drop mushrooms, snow golems lose their pumpkin,
     * and modded shearables behave correctly. {@code actor} is passed as the
     * triggering player (for sound source / loot attribution). No-op when the target
     * is null, not an {@link net.neoforged.neoforge.common.IShearable}, or not
     * currently shearable (e.g. an already-sheared sheep). Server-side only.
     *
     * <p>26.1 delta: {@code spawnShearedDrop} takes a {@link net.minecraft.server.level.ServerLevel}
     * (it was {@code Level} on 1.21.1), so we pass the resolved ServerLevel rather
     * than the raw {@code target.level()}.
     */
    static void shearTarget(net.minecraft.world.entity.LivingEntity target,
                            net.minecraft.server.level.ServerPlayer actor) {
        if (target == null) return;
        if (!(target.level() instanceof net.minecraft.server.level.ServerLevel serverLevel)) return;
        if (!(target instanceof net.neoforged.neoforge.common.IShearable shearable)) return;
        net.minecraft.core.BlockPos pos = target.blockPosition();
        net.minecraft.world.item.ItemStack tool = net.minecraft.world.item.ItemStack.EMPTY;
        if (!shearable.isShearable(actor, tool, serverLevel, pos)) return;
        java.util.List<net.minecraft.world.item.ItemStack> drops =
            shearable.onSheared(actor, tool, serverLevel, pos);
        for (net.minecraft.world.item.ItemStack drop : drops) {
            shearable.spawnShearedDrop(serverLevel, pos, drop);
        }
    }

    /**
     * Set the colour of a dyeable {@code target}. On 26.1 the only mob with a
     * public colour setter is {@link net.minecraft.world.entity.animal.sheep.Sheep}
     * (wool colour); wolf/cat collar setters are private, so those mobs no-op
     * cleanly. No-op when the target is null or non-dyeable.
     *
     * <p>26.1 delta: {@code Sheep} moved from {@code net.minecraft.world.entity.animal}
     * to {@code net.minecraft.world.entity.animal.sheep}.
     */
    static void dyeTarget(net.minecraft.world.entity.LivingEntity target,
                          net.minecraft.world.item.DyeColor color) {
        if (target == null || color == null) return;
        if (target instanceof net.minecraft.world.entity.animal.sheep.Sheep sheep) {
            sheep.setColor(color);
        }
        // Other dyeable mobs (wolf/cat collars) expose no public setter on 26.1 — no-op.
    }

    /**
     * Apply an Apoli {@code entity_action} immediately to a freshly-spawned
     * projectile entity, with the projectile as the action's actor — the correct
     * Apoli semantics for {@code fire_projectile.projectile_action}.
     *
     * <p>The projectile (e.g. an {@code Arrow}) is an {@link net.minecraft.world.entity.Entity}
     * but usually <b>not</b> a {@link net.minecraft.world.entity.LivingEntity}, so the
     * player-typed {@link EntityAction} path cannot carry it. The entity-general
     * verbs that touch only {@code Entity} methods ({@code set_on_fire},
     * {@code extinguish}, {@code add_velocity}, {@code execute_command} with
     * {@code @s} bound to the projectile, and {@code and}/{@code nothing}) are
     * handled here directly; any remaining generalizable verb is delegated to
     * {@link TargetActionParser} when the projectile happens to be a
     * {@code LivingEntity}. Unknown verbs are skipped (logged at debug) — never
     * re-routed onto the shooter, which was the bug.
     */
    private static final java.util.regex.Pattern MISSING_LEVEL_HOLDER = java.util.regex.Pattern.compile(
        "/?scoreboard players add ([A-Za-z0-9_.-]+) 0");

    /**
     * Some callbacks create a level objective after the player's last XP change, then try
     * to seed it with a zero-add missing the score holder. Vanilla updates that criterion
     * only on the next level change. Mirror that update for this player and objective.
     */
    static boolean initializeLevelScore(ServerPlayer player, String command) {
        if (!command.startsWith("scoreboard players add ") && !command.startsWith("/scoreboard players add ")) return false;
        var match = MISSING_LEVEL_HOLDER.matcher(command);
        if (!match.matches()) return false;
        var board = player.level().getServer().getScoreboard();
        var objective = board.getObjective(match.group(1));
        if (objective == null || objective.getCriteria() != net.minecraft.world.scores.criteria.ObjectiveCriteria.LEVEL) return false;
        board.getOrCreatePlayerScore(player, objective, true).set(player.experienceLevel);
        return true;
    }

    /**
     * Run the legacy command rewriter over {@code command} only when the command
     * is genuinely broken, and return the original otherwise.
     *
     * <p>{@code execute_command} used to call
     * {@link com.cyberday1.neoorigins.compat.LegacyCommandRewriter#rewrite}
     * unconditionally on every pack-authored string. That is the semantic tier:
     * a pile of heuristics that assume the command already failed to parse, so
     * firing them on a valid command corrupts it. The identical mistake on the
     * chat/mcfunction path took out vanilla attribute commands pack-wide (GitHub
     * #92), which is why
     * {@link com.cyberday1.neoorigins.command.OriginsCompatCommands#onCommand}
     * carries this same two-step gate: cheap {@code needsRewrite} prefilter,
     * then "does it already parse".
     *
     * <p>The dead item→{@code tag} path repair runs <em>ahead</em> of that gate,
     * unconditionally, because it is the one class of legacy syntax the gate can
     * never admit: {@code data get entity @s SelectedItem.tag.Foo} parses
     * perfectly and resolves to nothing, so "does it already parse" says yes to a
     * command that does nothing at all. See
     * {@link com.cyberday1.neoorigins.compat.LegacyCommandRewriter#rewriteDeadItemTagPaths}
     * for why that one is safe to fire without a gate and the semantic tier is not.
     */
    static String rewriteIfBroken(net.minecraft.commands.CommandSourceStack source,
                                  String command) {
        String repaired =
            com.cyberday1.neoorigins.compat.LegacyCommandRewriter.rewriteDeadItemTagPaths(command);
        if (!com.cyberday1.neoorigins.compat.LegacyCommandRewriter.needsRewrite(repaired)) return repaired;
        if (com.cyberday1.neoorigins.command.OriginsCompatCommands.parsesCleanly(source, repaired)) return repaired;
        return com.cyberday1.neoorigins.compat.LegacyCommandRewriter.rewrite(repaired);
    }

    static void applyProjectileAction(net.minecraft.world.entity.Entity projectile,
                                      net.minecraft.server.level.ServerPlayer actor,
                                      com.google.gson.JsonObject json,
                                      net.minecraft.server.level.ServerLevel sl) {
        if (projectile == null || json == null) return;
        String type = json.has("type") ? json.get("type").getAsString() : "";
        if (!type.isEmpty() && type.indexOf(':') < 0) {
            type = "neoorigins:" + type;
        } else if (type.startsWith("origins:") || type.startsWith("apoli:") || type.startsWith("apace:")) {
            type = "neoorigins:" + type.substring(type.indexOf(':') + 1);
        }
        switch (type) {
            case "neoorigins:nothing" -> { }
            case "neoorigins:and" -> {
                for (var el : com.cyberday1.neoorigins.compat.util.JsonHelpers.asArray(json, "actions")) {
                    if (el.isJsonObject()) applyProjectileAction(projectile, actor, el.getAsJsonObject(), sl);
                }
            }
            case "neoorigins:set_on_fire" -> {
                int ticks = json.has("ticks") ? json.get("ticks").getAsInt()
                          : json.has("duration") ? json.get("duration").getAsInt() : 20;
                projectile.setRemainingFireTicks(ticks);
            }
            case "neoorigins:extinguish" -> projectile.clearFire();
            case "neoorigins:add_velocity" -> {
                double x = json.has("x") ? json.get("x").getAsDouble() : 0;
                double y = json.has("y") ? json.get("y").getAsDouble() : 0;
                double z = json.has("z") ? json.get("z").getAsDouble() : 0;
                boolean set = json.has("set") && json.get("set").getAsBoolean();
                if (set) projectile.setDeltaMovement(x, y, z);
                else projectile.push(x, y, z);
                projectile.hurtMarked = true;
            }
            case "neoorigins:execute_command", "neoorigins:command" -> {
                String cmd = json.has("command") ? json.get("command").getAsString() : "";
                if (!cmd.isBlank() && sl.getServer() != null) {
                    try {
                        var src = projectile.createCommandSourceStackForNameResolution(sl).withSuppressedOutput()
                            .withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER);
                        String finalCmd = rewriteIfBroken(src, cmd);
                        if (com.cyberday1.neoorigins.command.CommandPowerGuard.isBlocked(finalCmd)) {
                            com.cyberday1.neoorigins.command.CommandPowerGuard.warnBlocked(finalCmd, "execute_command");
                        } else {
                            com.cyberday1.neoorigins.command.CommandPowerGuard.checkParses(
                                src, finalCmd, null, "projectile_action execute_command", true);
                            sl.getServer().getCommands().performPrefixedCommand(src, finalCmd);
                        }
                    } catch (Exception ignored) { }
                }
            }
            default -> {
                // Living-only verbs (apply_effect, heal, damage, …) — delegate to
                // TargetActionParser when the projectile is actually a LivingEntity.
                if (projectile instanceof net.minecraft.world.entity.LivingEntity le) {
                    TargetAction ta = TargetActionParser.parse(json, "projectile_action");
                    if (ta != null) { ta.execute(le, actor); return; }
                }
                NeoOrigins.LOGGER.debug(
                    "[CompatB] projectile_action: verb '{}' not applicable to a projectile — skipped", type);
            }
        }
    }

    /**
     * Merge an SNBT {@code tag} string (Apoli {@code fire_projectile.tag}) onto a
     * freshly-created entity before it is added to the world. Saves the entity's
     * current NBT, merges the parsed tag over it (so position/motion already set
     * are preserved unless the tag overrides them), then reloads — mirroring how
     * vanilla {@code /summon ... <tag>} applies its compound.
     *
     * <p>26.1 note: entity save/load now flows through {@code ValueOutput}/{@code ValueInput}
     * rather than raw {@code CompoundTag}; we bridge with {@code TagValueOutput}/{@code TagValueInput}
     * (registry-aware, discarding problem reporter) and {@code TagParser.parseCompoundFully}
     * (1.21.1's {@code TagParser.parseTag} is gone on 26.1).
     */
    static void applyEntityTag(net.minecraft.world.entity.Entity entity, String snbt) {
        if (entity == null || snbt == null || snbt.isBlank()) return;
        try {
            net.minecraft.nbt.CompoundTag parsed = net.minecraft.nbt.TagParser.parseCompoundFully(snbt);
            var provider = entity.level().registryAccess();
            var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(
                net.minecraft.util.ProblemReporter.DISCARDING, provider);
            entity.saveWithoutId(out);
            net.minecraft.nbt.CompoundTag full = out.buildResult();
            full.merge(parsed);
            entity.load(net.minecraft.world.level.storage.TagValueInput.create(
                net.minecraft.util.ProblemReporter.DISCARDING, provider, full));
        } catch (Exception e) {
            NeoOrigins.LOGGER.warn("[CompatB] fire_projectile: unparseable tag NBT '{}': {}", snbt, e.getMessage());
        }
    }

    /**
     * Map a slot name (mainhand/offhand/head/chest/legs/feet) to an
     * {@link net.minecraft.world.entity.EquipmentSlot}, defaulting to MAINHAND on an
     * empty/unknown name (with a one-shot warning for genuinely unknown names).
     */
    static net.minecraft.world.entity.EquipmentSlot parseEquipmentSlotOrMain(String name, String verb) {
        if (name == null || name.isEmpty()) return net.minecraft.world.entity.EquipmentSlot.MAINHAND;
        return switch (name.toLowerCase(java.util.Locale.ROOT)) {
            case "head"    -> net.minecraft.world.entity.EquipmentSlot.HEAD;
            case "chest"   -> net.minecraft.world.entity.EquipmentSlot.CHEST;
            case "legs"    -> net.minecraft.world.entity.EquipmentSlot.LEGS;
            case "feet"    -> net.minecraft.world.entity.EquipmentSlot.FEET;
            case "offhand" -> net.minecraft.world.entity.EquipmentSlot.OFFHAND;
            case "mainhand" -> net.minecraft.world.entity.EquipmentSlot.MAINHAND;
            default -> {
                NeoOrigins.LOGGER.warn("[CompatB] {}: unknown slot '{}' — defaulting to mainhand", verb, name);
                yield net.minecraft.world.entity.EquipmentSlot.MAINHAND;
            }
        };
    }

    /** {@code drop_inventory} with {@code "inventory_type": "power"}. */
    private static EntityAction dropPowerInventory(com.google.gson.JsonObject json, String ctx,
                                                   com.cyberday1.neoorigins.compat.condition.ItemCondition itemCond,
                                                   boolean throwRandomly, boolean retainOwnership) {
        String id = json.has("power") && json.get("power").isJsonPrimitive() ? json.get("power").getAsString() : "";
        var power = id.isBlank() ? null : net.minecraft.resources.Identifier.tryParse(id);
        if (power == null) {
            NeoOrigins.LOGGER.warn("[CompatB] drop_inventory in {}: missing or invalid 'power' id '{}' — no-op", ctx, id);
            return EntityAction.noop();
        }
        var names = dropInventorySlotNames(json);
        java.util.Set<Integer> slots = new java.util.HashSet<>();
        for (com.google.gson.JsonElement el : names) {
            int slot = el.isJsonPrimitive() ? com.cyberday1.neoorigins.compat.condition.ConditionParser.containerSlot(el) : -1;
            if (slot >= 0) slots.add(slot);
            else NeoOrigins.LOGGER.warn("[CompatB] drop_inventory in {}: unknown container slot {} — ignored", ctx, el);
        }
        // Every name was unknown: drop nothing rather than everything.
        if (slots.isEmpty() && !names.isEmpty()) return EntityAction.noop();
        return player -> com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.dropContents(
            player, power, slots, itemCond::test, throwRandomly, retainOwnership);
    }

    /** What {@code slots} and the singular {@code slot} name between them. Empty means every slot. */
    private static com.google.gson.JsonArray dropInventorySlotNames(com.google.gson.JsonObject json) {
        var names = new com.google.gson.JsonArray();
        if (json.has("slots") && json.get("slots").isJsonArray()) names.addAll(json.getAsJsonArray("slots"));
        var slot = json.get("slot");
        if (slot != null && slot.isJsonPrimitive() && !slot.getAsString().isBlank()) names.add(slot);
        return names;
    }

    /**
     * Resolve a {@code drop_inventory} slot selector to vanilla command-slot
     * ids ({@link net.minecraft.world.entity.Entity#getSlot(int)} numbering, shared
     * with Apoli's slot names via {@link net.minecraft.world.inventory.SlotRanges}).
     * Returns {@code null} when neither field names a slot (Apoli
     * treats that as "every slot"); otherwise the resolved ids, which may be empty if
     * every listed name was unknown (drop nothing — safer than falling back to all).
     */
    static int[] parseDropInventorySlots(com.google.gson.JsonObject json) {
        com.google.gson.JsonArray arr = dropInventorySlotNames(json);
        if (arr.isEmpty()) return null;
        it.unimi.dsi.fastutil.ints.IntList ids = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (com.google.gson.JsonElement el : arr) {
            if (!el.isJsonPrimitive()) continue;
            String name = el.getAsString();
            net.minecraft.world.inventory.SlotRange range =
                net.minecraft.world.inventory.SlotRanges.nameToIds(name);
            if (range == null) {
                NeoOrigins.LOGGER.warn("[CompatB] drop_inventory: unknown slot '{}' — ignored", name);
                continue;
            }
            ids.addAll(range.slots());
        }
        return ids.toIntArray();
    }

    // ── Item 5: block-target verb implementations ───────────────────────────
    // Shared by the context-resolving EntityAction registrations (so they can be
    // used directly as an on_hit_action and self-resolve the impacted block from
    // ActionContextHolder) and by BlockTargetActionParser (so block_target_action
    // reaches them). Each no-ops cleanly when the block isn't applicable.

    /**
     * Wrap a {@link BlockTargetAction} as a context-resolving {@link EntityAction}:
     * resolve the impacted block ({@link ActionParser#extractBlockTarget}) from the
     * active dispatch context — using the actor's level as the fallback level for
     * the raycast context — and run the verb against {@code (level, pos, actor)}.
     * No-op when no block context resolves. This is the bridge that lets every
     * block-target verb be used directly as a projectile {@code on_hit_action} /
     * raycast {@code block_action} (self-resolving the block) and is reused by the
     * {@code block_target_action} wrapper.
     */
    private static EntityAction blockTargetEntityAction(BlockTargetAction verb) {
        return actor -> {
            net.minecraft.server.level.ServerLevel actorLevel =
                actor.level() instanceof net.minecraft.server.level.ServerLevel sl ? sl : null;
            ActionParser.BlockTarget bt = ActionParser.extractBlockTarget(
                com.cyberday1.neoorigins.service.ActionContextHolder.get(), actorLevel);
            if (bt == null) return;
            verb.execute(bt.level(), bt.pos(), actor);
        };
    }

    static BlockTargetAction addBlockAction(com.google.gson.JsonObject json) {
        var id = setBlockId(json);
        return (level, pos, actor) -> {
            var face = ActionParser.extractBlockFace(com.cyberday1.neoorigins.service.ActionContextHolder.get());
            if (actor == null || face == null) return;
            var block = id == null ? null : lookupBlock(id);
            if (block == null) return;
            var destination = pos.relative(face);
            if (level.getBlockState(destination).canBeReplaced()) {
                com.cyberday1.neoorigins.service.BlockPlacementGuard.place(actor, level, destination,
                    placementState(level, destination, block), face, net.minecraft.world.level.block.Block.UPDATE_ALL);
            }
        };
    }

    /**
     * Resolve a block id string to a {@link net.minecraft.world.level.block.Block},
     * or {@code null} when the string is null/blank or unknown (one-shot warning
     * for genuinely-unknown ids). Used by {@code transform_block}'s from/to fields.
     *
     * <p>26.1: {@code BuiltInRegistries.BLOCK.get(Identifier)} returns an
     * {@code Optional<Holder<Block>>}, so unwrap via {@code .get().value()}
     * (1.21.1 returned the {@code Block} directly).
     */
    static net.minecraft.world.level.block.Block resolveBlockOrNull(String id, String where) {
        if (id == null || id.isBlank()) return null;
        id = com.cyberday1.neoorigins.compat.LegacyBlockIds.remap(id);
        net.minecraft.resources.Identifier rl = net.minecraft.resources.Identifier.tryParse(id);
        if (rl == null) {
            NeoOrigins.LOGGER.warn("[CompatB] {}: malformed block id '{}' — will no-op", where, id);
            return null;
        }
        var opt = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(rl);
        if (opt.isEmpty()) {
            NeoOrigins.LOGGER.warn("[CompatB] {}: unknown block '{}' — will no-op", where, id);
            return null;
        }
        return opt.get().value();
    }

    /**
     * Log/wood → stripped-variant map for {@code strip}. Vanilla's
     * {@code AxeItem.STRIPPABLES} is {@code protected} (not accessible), so this
     * mirrors it for the wood/log family (the strip case authors actually want).
     * Built lazily on first use. Axis/orientation is carried over by
     * {@link #applyStrip} so pillar logs keep their rotation.
     */
    private static java.util.Map<net.minecraft.world.level.block.Block, net.minecraft.world.level.block.Block> STRIP_MAP;

    private static java.util.Map<net.minecraft.world.level.block.Block, net.minecraft.world.level.block.Block> stripMap() {
        if (STRIP_MAP != null) return STRIP_MAP;
        var m = new java.util.HashMap<net.minecraft.world.level.block.Block, net.minecraft.world.level.block.Block>();
        // Vanilla wood family (logs + wood + mangrove roots).
        m.put(net.minecraft.world.level.block.Blocks.OAK_LOG, net.minecraft.world.level.block.Blocks.STRIPPED_OAK_LOG);
        m.put(net.minecraft.world.level.block.Blocks.SPRUCE_LOG, net.minecraft.world.level.block.Blocks.STRIPPED_SPRUCE_LOG);
        m.put(net.minecraft.world.level.block.Blocks.BIRCH_LOG, net.minecraft.world.level.block.Blocks.STRIPPED_BIRCH_LOG);
        m.put(net.minecraft.world.level.block.Blocks.JUNGLE_LOG, net.minecraft.world.level.block.Blocks.STRIPPED_JUNGLE_LOG);
        m.put(net.minecraft.world.level.block.Blocks.ACACIA_LOG, net.minecraft.world.level.block.Blocks.STRIPPED_ACACIA_LOG);
        m.put(net.minecraft.world.level.block.Blocks.DARK_OAK_LOG, net.minecraft.world.level.block.Blocks.STRIPPED_DARK_OAK_LOG);
        m.put(net.minecraft.world.level.block.Blocks.MANGROVE_LOG, net.minecraft.world.level.block.Blocks.STRIPPED_MANGROVE_LOG);
        m.put(net.minecraft.world.level.block.Blocks.CHERRY_LOG, net.minecraft.world.level.block.Blocks.STRIPPED_CHERRY_LOG);
        m.put(net.minecraft.world.level.block.Blocks.CRIMSON_STEM, net.minecraft.world.level.block.Blocks.STRIPPED_CRIMSON_STEM);
        m.put(net.minecraft.world.level.block.Blocks.WARPED_STEM, net.minecraft.world.level.block.Blocks.STRIPPED_WARPED_STEM);
        m.put(net.minecraft.world.level.block.Blocks.BAMBOO_BLOCK, net.minecraft.world.level.block.Blocks.STRIPPED_BAMBOO_BLOCK);
        // Wood (bark-on-all-sides) variants.
        m.put(net.minecraft.world.level.block.Blocks.OAK_WOOD, net.minecraft.world.level.block.Blocks.STRIPPED_OAK_WOOD);
        m.put(net.minecraft.world.level.block.Blocks.SPRUCE_WOOD, net.minecraft.world.level.block.Blocks.STRIPPED_SPRUCE_WOOD);
        m.put(net.minecraft.world.level.block.Blocks.BIRCH_WOOD, net.minecraft.world.level.block.Blocks.STRIPPED_BIRCH_WOOD);
        m.put(net.minecraft.world.level.block.Blocks.JUNGLE_WOOD, net.minecraft.world.level.block.Blocks.STRIPPED_JUNGLE_WOOD);
        m.put(net.minecraft.world.level.block.Blocks.ACACIA_WOOD, net.minecraft.world.level.block.Blocks.STRIPPED_ACACIA_WOOD);
        m.put(net.minecraft.world.level.block.Blocks.DARK_OAK_WOOD, net.minecraft.world.level.block.Blocks.STRIPPED_DARK_OAK_WOOD);
        m.put(net.minecraft.world.level.block.Blocks.MANGROVE_WOOD, net.minecraft.world.level.block.Blocks.STRIPPED_MANGROVE_WOOD);
        m.put(net.minecraft.world.level.block.Blocks.CHERRY_WOOD, net.minecraft.world.level.block.Blocks.STRIPPED_CHERRY_WOOD);
        m.put(net.minecraft.world.level.block.Blocks.CRIMSON_HYPHAE, net.minecraft.world.level.block.Blocks.STRIPPED_CRIMSON_HYPHAE);
        m.put(net.minecraft.world.level.block.Blocks.WARPED_HYPHAE, net.minecraft.world.level.block.Blocks.STRIPPED_WARPED_HYPHAE);
        STRIP_MAP = java.util.Collections.unmodifiableMap(m);
        return STRIP_MAP;
    }

    /**
     * strip — axe-strip the block at {@code pos} (log → stripped log, wood →
     * stripped wood) using {@link #stripMap()} (mirroring vanilla's protected
     * {@code AxeItem.STRIPPABLES}), preserving block state (axis/orientation).
     * No-op when the block has no strip mapping, or when {@code actor} may not edit it.
     */
    static void applyStrip(net.minecraft.server.level.ServerLevel level,
                           net.minecraft.core.BlockPos pos,
                           net.minecraft.server.level.ServerPlayer actor) {
        net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
        net.minecraft.world.level.block.Block block = state.getBlock();
        net.minecraft.world.level.block.Block stripped = stripMap().get(block);
        if (stripped == null) return;
        net.minecraft.world.level.block.state.BlockState out = stripped.defaultBlockState();
        // Preserve the rotational axis for pillar-style logs.
        if (state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS)
            && out.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS)) {
            out = out.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS,
                state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS));
        }
        if (!guardedSet(level, pos, out, actor)) return;
        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.AXE_STRIP,
            net.minecraft.sounds.SoundSource.BLOCKS, 1.0f, 1.0f);
    }

    /**
     * till — hoe-till dirt / grass / coarse-dirt / rooted-dirt → farmland (and
     * grass-path → dirt) at {@code pos}, but only when the block above is air
     * (vanilla tilling rule), matching hoe behaviour. No-op otherwise.
     */
    static void applyTill(net.minecraft.server.level.ServerLevel level,
                          net.minecraft.core.BlockPos pos,
                          net.minecraft.server.level.ServerPlayer actor) {
        net.minecraft.world.level.block.Block block = level.getBlockState(pos).getBlock();
        net.minecraft.world.level.block.state.BlockState out;
        if (block == net.minecraft.world.level.block.Blocks.GRASS_BLOCK
            || block == net.minecraft.world.level.block.Blocks.DIRT
            || block == net.minecraft.world.level.block.Blocks.DIRT_PATH
            || block == net.minecraft.world.level.block.Blocks.ROOTED_DIRT) {
            out = net.minecraft.world.level.block.Blocks.FARMLAND.defaultBlockState();
        } else if (block == net.minecraft.world.level.block.Blocks.COARSE_DIRT) {
            out = net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState();
        } else {
            return;
        }
        // Vanilla only tills when there's space above the block.
        if (!level.getBlockState(pos.above()).isAir()) return;
        if (!guardedSet(level, pos, out, actor)) return;
        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.HOE_TILL,
            net.minecraft.sounds.SoundSource.BLOCKS, 1.0f, 1.0f);
    }

    /**
     * path — shovel a grass block (and the other flattenables: dirt, podzol,
     * mycelium, coarse/rooted dirt) into a dirt path at {@code pos}, only when the
     * block above is air (vanilla shovel rule). No-op otherwise.
     */
    static void applyPath(net.minecraft.server.level.ServerLevel level,
                          net.minecraft.core.BlockPos pos,
                          net.minecraft.server.level.ServerPlayer actor) {
        net.minecraft.world.level.block.Block block = level.getBlockState(pos).getBlock();
        if (block != net.minecraft.world.level.block.Blocks.GRASS_BLOCK
            && block != net.minecraft.world.level.block.Blocks.DIRT
            && block != net.minecraft.world.level.block.Blocks.PODZOL
            && block != net.minecraft.world.level.block.Blocks.MYCELIUM
            && block != net.minecraft.world.level.block.Blocks.COARSE_DIRT
            && block != net.minecraft.world.level.block.Blocks.ROOTED_DIRT) {
            return;
        }
        if (!level.getBlockState(pos.above()).isAir()) return;
        if (!guardedSet(level, pos, net.minecraft.world.level.block.Blocks.DIRT_PATH.defaultBlockState(), actor)) return;
        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.SHOVEL_FLATTEN,
            net.minecraft.sounds.SoundSource.BLOCKS, 1.0f, 1.0f);
    }

    /**
     * grow — bonemeal-style growth on the block at {@code pos}: if it's a
     * {@link net.minecraft.world.level.block.BonemealableBlock} ready to grow,
     * apply one bonemeal tick (crops/saplings/grass/etc.) via the vanilla
     * {@code performBonemeal} path, with the green growth particles. No-op when
     * the block isn't bonemealable or isn't valid for growth right now.
     */
    static void applyGrow(net.minecraft.server.level.ServerLevel level,
                          net.minecraft.core.BlockPos pos,
                          net.minecraft.server.level.ServerPlayer actor) {
        net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof net.minecraft.world.level.block.BonemealableBlock bonemealable)) return;
        if (!bonemealable.isValidBonemealTarget(level, pos, state)) return;
        // Growth can place a whole tree, so it is asked about up front rather than captured.
        if (actor != null && !com.cyberday1.neoorigins.service.BlockPlacementGuard.mayChangeUncaptured(actor, level, pos)) return;
        if (!bonemealable.isBonemealSuccess(level, level.getRandom(), pos, state)) return;
        bonemealable.performBonemeal(level, level.getRandom(), pos, state);
        level.levelEvent(1505 /* BONEMEAL_USE growth particles */, pos, 15);
    }

    /**
     * transform_block — the generic primitive. When {@code from} is non-null, only
     * transform if the block at {@code pos} matches it; set the block to {@code to}.
     * No-op when {@code to} is null (unknown/missing) or the {@code from} guard
     * fails. Used as the fallback for any state swap not covered by the verbs above.
     */
    static void applyTransformBlock(net.minecraft.server.level.ServerLevel level,
                                    net.minecraft.core.BlockPos pos,
                                    net.minecraft.world.level.block.Block from,
                                    net.minecraft.world.level.block.Block to,
                                    net.minecraft.server.level.ServerPlayer actor) {
        if (to == null) return;
        if (from != null && level.getBlockState(pos).getBlock() != from) return;
        guardedSet(level, pos, placementState(level, pos, to), actor);
    }

    /**
     * set_block — place {@code block}'s default state at {@code pos}. Shared by
     * the entity-side {@code set_block} registration (which passes the player's
     * own position) and the block-side one in {@link BlockTargetActionParser}
     * (which passes the targeted position). {@code keep} makes it place only
     * into air. No-op when the block is null (unknown id, already warned) or
     * {@code actor} may not edit there.
     */
    /** set_block's {@code block} id, legacy ids remapped; null when absent. */
    static net.minecraft.resources.Identifier setBlockId(com.google.gson.JsonObject json) {
        String blockId = json.has("block") ? json.get("block").getAsString() : null;
        if (blockId == null) return null;
        return net.minecraft.resources.Identifier.parse(com.cyberday1.neoorigins.compat.LegacyBlockIds.remap(blockId));
    }

    /** The registered block for {@code id}, or null; looked up per run, as set_block always has. */
    static net.minecraft.world.level.block.Block lookupBlock(net.minecraft.resources.Identifier id) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(id).map(h -> h.value()).orElse(null);
    }

    // A neighbour notification cannot initialise the placed fire's own faces.
    // Resolve them at the destination before the one guarded write. Other
    // blocks and explicitly selected block IDs keep their existing semantics.
    private static net.minecraft.world.level.block.state.BlockState placementState(
            net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos,
            net.minecraft.world.level.block.Block block) {
        if (block == net.minecraft.world.level.block.Blocks.FIRE) {
            var state = net.minecraft.world.level.block.BaseFireBlock.getState(level, pos);
            if (state.is(block)) return state;
        }
        return block.defaultBlockState();
    }

    static void applySetBlock(net.minecraft.world.level.Level level,
                              net.minecraft.core.BlockPos pos,
                              net.minecraft.world.level.block.Block block,
                              boolean keep,
                              net.minecraft.server.level.ServerPlayer actor) {
        if (block == null) return;
        if (keep && !level.getBlockState(pos).isAir()) return;
        var state = placementState(level, pos, block);
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            guardedSet(sl, pos, state, actor);
        } else {
            level.setBlock(pos, state, 3);
        }
    }

    /**
     * Sets a block for {@code actor} through BlockPlacementGuard (build rights,
     * spawn protection, claim mods). False when refused. With no actor it sets
     * the block as before.
     */
    static boolean guardedSet(net.minecraft.server.level.ServerLevel level,
                              net.minecraft.core.BlockPos pos,
                              net.minecraft.world.level.block.state.BlockState state,
                              net.minecraft.server.level.ServerPlayer actor) {
        if (actor == null) {
            level.setBlockAndUpdate(pos, state);
            return true;
        }
        return com.cyberday1.neoorigins.service.BlockPlacementGuard.place(actor, level, pos, state) != com.cyberday1.neoorigins.service.BlockPlacementGuard.Result.REFUSED;
    }

    /** Descriptor for the given canonical {@code "neoorigins:<verb>"} id, or {@code null}. */
    public static ActionType get(String canonicalType) {
        return BY_KEY.get(canonicalType);
    }

    /** All built-in action descriptors, in registration order. */
    public static Map<Identifier, ActionType> descriptors() {
        return Collections.unmodifiableMap(DESCRIPTORS);
    }

    /**
     * Canonical {@code neoorigins:<verb>} id strings for every descriptor — the
     * type total the audit counts (aliases excluded, since an alias is not a
     * separate type).
     */
    public static java.util.Set<String> canonicalIds() {
        java.util.Set<String> ids = new java.util.TreeSet<>();
        for (Identifier rl : DESCRIPTORS.keySet()) ids.add(rl.toString());
        return ids;
    }

    /**
     * Alias id strings across all descriptors (synonyms that dispatch to a
     * canonical verb). Surfaced so {@code SchemaFormCheck} can treat them as known
     * verbs in the {@code KNOWN_TYPES} parity check without counting them as
     * separate types.
     */
    public static java.util.Set<String> aliasIds() {
        java.util.Set<String> ids = new java.util.TreeSet<>();
        for (ActionType t : DESCRIPTORS.values()) {
            for (Identifier alias : t.aliases()) ids.add(alias.toString());
        }
        return ids;
    }
}
