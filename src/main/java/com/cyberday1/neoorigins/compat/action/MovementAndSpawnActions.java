package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.registry.FieldSpec;
import com.cyberday1.neoorigins.power.schemaform.FormFieldSpec;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

import static com.cyberday1.neoorigins.compat.action.BuiltinActions.define;

/** Movement, mount and entity creation actions in legacy registration order. */
final class MovementAndSpawnActions {
    private MovementAndSpawnActions() {}

    static void register() {
        // teleport_to_marker — teleport to absolute coords (`position`) or by a
        // dx/dy/dz offset. Lift-and-shift of parseTeleportToMarker. All fields
        // optional (offsets default 0); presence of `position` switches to
        // absolute mode.
        define("teleport_to_marker",
            (json, ctx) -> {
                final double dx = json.has("dx") ? json.get("dx").getAsDouble() : 0;
                final double dy = json.has("dy") ? json.get("dy").getAsDouble() : 0;
                final double dz = json.has("dz") ? json.get("dz").getAsDouble() : 0;
                final boolean absolute = json.has("position");
                final double px = absolute ? json.getAsJsonObject("position").get("x").getAsDouble() : 0;
                final double py = absolute ? json.getAsJsonObject("position").get("y").getAsDouble() : 0;
                final double pz = absolute ? json.getAsJsonObject("position").get("z").getAsDouble() : 0;
                return player -> {
                    if (absolute) {
                        player.teleportTo(px, py, pz);
                    } else {
                        // Relative offset off the player's world feet. A Sable rider's
                        // position() is already the visible WORLD position (re-derived
                        // from sable$plotPosition each tick), so the offset is anchored
                        // correctly; detach from the deck first so the move isn't
                        // snapped back next tick.
                        net.minecraft.world.phys.Vec3 base = player.position();
                        com.cyberday1.neoorigins.compat.sable.SableTeleportCompat.detachFromDeck(player);
                        player.teleportTo(base.x + dx, base.y + dy, base.z + dz);
                    }
                };
            },
            List.of(
                new FieldSpec("position", FormFieldSpec.Kind.OBJECT, false)
                    .doc("Absolute target {x, y, z}; when present, overrides the dx/dy/dz offset.")
                    .children(
                        new FieldSpec("x", FormFieldSpec.Kind.NUMBER, true)
                            .doc("Absolute X coordinate."),
                        new FieldSpec("y", FormFieldSpec.Kind.NUMBER, true)
                            .doc("Absolute Y coordinate."),
                        new FieldSpec("z", FormFieldSpec.Kind.NUMBER, true)
                            .doc("Absolute Z coordinate.")),
                new FieldSpec("dx", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("X offset from the player (default 0)."),
                new FieldSpec("dy", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Y offset from the player (default 0)."),
                new FieldSpec("dz", FormFieldSpec.Kind.NUMBER, false).def(0.0)
                    .doc("Z offset from the player (default 0).")));

        // random_teleport — try N random nearby positions and teleport to the
        // first air gap. Lift-and-shift of parseRandomTeleport. All fields
        // optional: horizontal_range (or `range` alias) default 16.0,
        // vertical_range default 8.0, attempts default 16.
        define("random_teleport",
            (json, ctx) -> {
                final double hRange = json.has("horizontal_range") ? json.get("horizontal_range").getAsDouble()
                                    : json.has("range") ? json.get("range").getAsDouble() : 16.0;
                final double vRange = json.has("vertical_range") ? json.get("vertical_range").getAsDouble() : 8.0;
                final int attempts = json.has("attempts") ? json.get("attempts").getAsInt() : 16;
                return player -> {
                    if (!(player.level() instanceof net.minecraft.server.level.ServerLevel level)) return;
                    var rng = player.getRandom();
                    // Scatter from the player's world feet. A Sable rider's position()
                    // is already the visible WORLD position (re-derived from
                    // sable$plotPosition each tick), so the base is correct; detach
                    // from the deck below so the move isn't snapped back next tick.
                    net.minecraft.world.phys.Vec3 base = player.position();
                    double px = base.x, py = base.y, pz = base.z;
                    for (int i = 0; i < attempts; i++) {
                        double tx = px + (rng.nextDouble() - 0.5) * hRange * 2;
                        double ty = py + (rng.nextDouble() - 0.5) * vRange * 2;
                        double tz = pz + (rng.nextDouble() - 0.5) * hRange * 2;
                        ty = Math.max(level.getMinBuildHeight(), Math.min(level.getMaxBuildHeight() - 2, ty));
                        var target = net.minecraft.core.BlockPos.containing(tx, ty, tz);
                        if (level.getBlockState(target).isAir() && level.getBlockState(target.above()).isAir()) {
                            com.cyberday1.neoorigins.compat.sable.SableTeleportCompat.detachFromDeck(player);
                            player.teleportTo(tx, ty, tz);
                            return;
                        }
                    }
                };
            },
            List.of(
                new FieldSpec("horizontal_range", FormFieldSpec.Kind.NUMBER, false).def(16.0).range(0.0, null)
                    .doc("Max horizontal teleport distance (or use the `range` alias; default 16.0)."),
                new FieldSpec("range", FormFieldSpec.Kind.NUMBER, false)
                    .doc("Alias for horizontal_range."),
                new FieldSpec("vertical_range", FormFieldSpec.Kind.NUMBER, false).def(8.0).range(0.0, null)
                    .doc("Max vertical teleport distance (default 8.0)."),
                new FieldSpec("attempts", FormFieldSpec.Kind.INTEGER, false).def(16).range(1.0, null)
                    .doc("Number of random positions tried before giving up (default 16).")));

        // mount — start riding the nearest unoccupied entity within `radius`.
        // Lift-and-shift of parseMount. `entity_type` optional (absent → any
        // entity); `radius` optional (parser default 5.0).
        define("mount",
            (json, ctx) -> {
                String entityId = json.has("entity_type") ? json.get("entity_type").getAsString() : null;
                double radius = json.has("radius") ? json.get("radius").getAsDouble() : 5.0;
                return player -> {
                    if (!(player.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
                    net.minecraft.world.phys.AABB box = player.getBoundingBox().inflate(radius);
                    for (var entity : sl.getEntities(player, box)) {
                        if (entityId != null && !net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType())
                                .equals(net.minecraft.resources.ResourceLocation.parse(entityId))) continue;
                        if (entity.isAlive() && !entity.isPassenger()) {
                            player.startRiding(entity, true);
                            return;
                        }
                    }
                };
            },
            List.of(
                new FieldSpec("entity_type", FormFieldSpec.Kind.STRING, false)
                    .doc("Entity type id to mount; omit to mount any nearby entity."),
                new FieldSpec("radius", FormFieldSpec.Kind.NUMBER, false).def(5.0).range(0.0, null)
                    .doc("Search radius around the player (default 5.0).")));

        // spawn_entity — spawn N copies of an entity type at the player. Lift-and-shift
        // of parseSpawnEntity. `entity_type` is the hard requirement (parser no-ops
        // without it); an unknown id resolves at parse time and no-ops with a warning.
        // `quantity` optional (parser default 1; <1 or non-integer warns + clamps to 1).
        // For quantity>1 each copy gets a ±0.5-block horizontal jitter.
        define("spawn_entity",
            (json, ctx) -> {
                String entityId = json.has("entity_type") ? json.get("entity_type").getAsString() : null;
                if (entityId == null) return EntityAction.noop();
                ResourceLocation eid = net.minecraft.resources.ResourceLocation.parse(entityId);
                var entityTypeOpt = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(eid);
                if (entityTypeOpt.isEmpty()) {
                    NeoOrigins.LOGGER.warn("[CompatB] spawn_entity: unknown entity type '{}' — action will no-op", eid);
                    return EntityAction.noop();
                }
                final net.minecraft.world.entity.EntityType<?> entityType = entityTypeOpt.get();
                int q = 1;
                if (json.has("quantity")) {
                    var qEl = json.get("quantity");
                    if (qEl.isJsonPrimitive() && qEl.getAsJsonPrimitive().isNumber()) {
                        int requested = qEl.getAsInt();
                        if (requested < 1) {
                            NeoOrigins.LOGGER.warn("[CompatB] spawn_entity: 'quantity' must be ≥1 (got {}), clamping to 1", requested);
                        } else {
                            q = requested;
                        }
                    } else {
                        NeoOrigins.LOGGER.warn("[CompatB] spawn_entity: 'quantity' must be an integer (got {}), clamping to 1", qEl);
                    }
                }
                final int quantity = q;
                return player -> {
                    if (!(player.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
                    for (int i = 0; i < quantity; i++) {
                        var entity = entityType.create(sl);
                        if (entity == null) continue;
                        double dx = 0.0, dz = 0.0;
                        if (quantity > 1) {
                            var rng = sl.getRandom();
                            dx = rng.nextDouble() - 0.5;
                            dz = rng.nextDouble() - 0.5;
                        }
                        entity.setPos(player.getX() + dx, player.getY(), player.getZ() + dz);
                        sl.addFreshEntity(entity);
                    }
                };
            },
            List.of(
                new FieldSpec("entity_type", FormFieldSpec.Kind.STRING, true)
                    .doc("Entity type id to spawn at the player's position."),
                new FieldSpec("quantity", FormFieldSpec.Kind.INTEGER, false).def(1).range(1.0, null)
                    .doc("Number of copies to spawn (default 1; >1 adds ±0.5-block jitter).")));

        // throw_target — find the entity under the player's crosshair within
        // `max_distance` and push it away. Lift-and-shift of parseThrowTarget. All
        // fields optional (force 1.5, vertical_lift 0.5, max_distance 5.0).
        define("throw_target",
            (json, ctx) -> {
                final float force        = json.has("force")         ? json.get("force").getAsFloat()         : 1.5f;
                final float verticalLift = json.has("vertical_lift") ? json.get("vertical_lift").getAsFloat() : 0.5f;
                final float maxDistance  = json.has("max_distance")  ? json.get("max_distance").getAsFloat()  : 5.0f;
                return player -> {
                    var eye  = player.getEyePosition();
                    var look = player.getLookAngle();
                    var end  = eye.add(look.scale(maxDistance));
                    var searchBox = player.getBoundingBox().expandTowards(look.scale(maxDistance)).inflate(1.0);
                    var hit = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(
                        player.level(), player, eye, end, searchBox,
                        e -> e != player && e.isAlive() && e instanceof net.minecraft.world.entity.LivingEntity);
                    if (hit == null) return;
                    if (!(hit.getEntity() instanceof net.minecraft.world.entity.LivingEntity target)) return;
                    double dx = target.getX() - player.getX();
                    double dz = target.getZ() - player.getZ();
                    double horiz = Math.sqrt(dx * dx + dz * dz);
                    if (horiz < 1.0e-4) {
                        dx = look.x;
                        dz = look.z;
                        horiz = Math.sqrt(dx * dx + dz * dz);
                        if (horiz < 1.0e-4) { dx = 1.0; dz = 0.0; horiz = 1.0; }
                    }
                    double ux = dx / horiz;
                    double uz = dz / horiz;
                    target.push(ux * force, verticalLift, uz * force);
                    target.hurtMarked = true;
                };
            },
            List.of(
                new FieldSpec("force", FormFieldSpec.Kind.NUMBER, false).def(1.5)
                    .doc("Horizontal push magnitude applied to the target (default 1.5)."),
                new FieldSpec("vertical_lift", FormFieldSpec.Kind.NUMBER, false).def(0.5)
                    .doc("Upward push applied to the target (default 0.5)."),
                new FieldSpec("max_distance", FormFieldSpec.Kind.NUMBER, false).def(5.0).range(0.0, null)
                    .doc("Max crosshair search distance for a target (default 5.0).")));

        // tame_target — tame the mob resolved from the active dispatch context (a
        // bientity target: the mob hit on_hit, the entity under a raycast's
        // bientity_action, ...), falling back to the mob under the player's
        // crosshair within max_distance. Reuses TameMobPower's taming behaviour so
        // action-tamed and power-tamed pets are identical (follow/defend goals,
        // persistence, MinionTracker despawn + death-damage). Honours the global
        // tame cap (max_tamed) and the boss/blacklist gates; a no-valid-target or
        // capped activation is a silent no-op (no actionbar spam — actions fire
        // from events, not a deliberate keybind). This is the action form Koopa's
        // pack expected when it nested `tame_mob` (the active power id) in an
        // entity_action field and got the unsupported-action no-op.
        define("tame_target",
            (json, ctx) -> {
                final int maxTamed       = json.has("max_tamed")    ? json.get("max_tamed").getAsInt()       : 4;
                final double maxDistance = json.has("max_distance") ? json.get("max_distance").getAsDouble() : 5.0;
                final int despawnTicks   = json.has("despawn_ticks")? json.get("despawn_ticks").getAsInt()   : 36000;
                final float deathDamage  = json.has("death_damage") ? json.get("death_damage").getAsFloat()   : 0.5f;
                final boolean hostileOnly = !json.has("hostile_only") || json.get("hostile_only").getAsBoolean();
                final java.util.List<String> blacklist = new java.util.ArrayList<>();
                if (json.has("entity_blacklist") && json.get("entity_blacklist").isJsonArray()) {
                    for (var el : json.getAsJsonArray("entity_blacklist")) {
                        if (el.isJsonPrimitive()) blacklist.add(el.getAsString());
                    }
                }
                return player -> {
                    int alive = com.cyberday1.neoorigins.service.MinionTracker.countAlive(
                        player.getUUID(),
                        com.cyberday1.neoorigins.power.builtin.TameMobPower.tamedMobKey());
                    if (alive >= maxTamed) return;

                    // Context target first (on-hit / raycast bientity), else crosshair.
                    net.minecraft.world.entity.LivingEntity ctxTarget =
                        ActionParser.extractBientityTarget(
                            com.cyberday1.neoorigins.service.ActionContextHolder.get());
                    net.minecraft.world.entity.Mob mob =
                        ctxTarget instanceof net.minecraft.world.entity.Mob m ? m
                            : com.cyberday1.neoorigins.power.builtin.TameMobPower.lookTargetMob(player, maxDistance);
                    if (mob == null) return;
                    if (!com.cyberday1.neoorigins.power.builtin.TameMobPower.isTameable(mob, hostileOnly, blacklist)) return;

                    com.cyberday1.neoorigins.power.builtin.TameMobPower.applyTame(
                        player, mob, despawnTicks, deathDamage);
                };
            },
            List.of(
                new FieldSpec("max_tamed", FormFieldSpec.Kind.INTEGER, false).def(4).range(0.0, null)
                    .doc("Max tamed mobs alive at once (shared with tame_mob via the MinionTracker) before this action no-ops. Default 4."),
                new FieldSpec("max_distance", FormFieldSpec.Kind.NUMBER, false).def(5.0).range(0.0, null)
                    .doc("Crosshair search distance used only when no context target resolves (default 5.0)."),
                new FieldSpec("despawn_ticks", FormFieldSpec.Kind.INTEGER, false).def(36000)
                    .doc("Ticks a tamed mob lasts before despawning (36000 = 30 min)."),
                new FieldSpec("death_damage", FormFieldSpec.Kind.NUMBER, false).def(0.5)
                    .doc("Damage dealt to the player when a tamed mob dies (half-hearts)."),
                new FieldSpec("hostile_only", FormFieldSpec.Kind.BOOLEAN, false).def(true)
                    .doc("When true (default), only mobs implementing Enemy can be tamed. Set false to allow any non-player Mob."),
                new FieldSpec("entity_blacklist", FormFieldSpec.Kind.ARRAY, false)
                    .itemPattern("^#?[A-Za-z0-9_.:/-]+$")
                    .doc("Entity ids (\"minecraft:warden\") and tag refs (\"#mymod:untameable\") this action can never tame. The Warden, Ender Dragon and Wither plus the tame_scare_entity_blacklist config list are always excluded.")));

        // spawn_effect_cloud — spawn an AreaEffectCloud at the player. Lift-and-shift
        // of parseSpawnEffectCloud. `effect` optional and dual-shape (a bare id
        // string, or an object {effect, duration, amplifier}); all numeric fields
        // optional (duration 200, amplifier 0, radius 3.0, wait_time 10). An unknown
        // effect id is silently skipped (cloud still spawns without an effect).
        define("spawn_effect_cloud",
            (json, ctx) -> {
                String effectId = null;
                int duration = json.has("duration") ? json.get("duration").getAsInt() : 200;
                int amplifier = json.has("amplifier") ? json.get("amplifier").getAsInt() : 0;
                if (json.has("effect")) {
                    var effectEl = json.get("effect");
                    if (effectEl.isJsonPrimitive()) {
                        effectId = effectEl.getAsString();
                    } else if (effectEl.isJsonObject()) {
                        var effectObj = effectEl.getAsJsonObject();
                        effectId = effectObj.has("effect") ? effectObj.get("effect").getAsString() : null;
                        if (effectObj.has("duration")) duration = effectObj.get("duration").getAsInt();
                        if (effectObj.has("amplifier")) amplifier = effectObj.get("amplifier").getAsInt();
                    }
                }
                float radius = json.has("radius") ? json.get("radius").getAsFloat() : 3.0f;
                int waitTime = json.has("wait_time") ? json.get("wait_time").getAsInt() : 10;
                final String fEffectId = effectId;
                final int fDuration = duration;
                final int fAmplifier = amplifier;
                return player -> {
                    if (!(player.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
                    var cloud = new net.minecraft.world.entity.AreaEffectCloud(sl, player.getX(), player.getY(), player.getZ());
                    cloud.setRadius(radius);
                    cloud.setDuration(fDuration);
                    cloud.setWaitTime(waitTime);
                    cloud.setOwner(player);
                    if (fEffectId != null) {
                        var eff = net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.getOptional(
                            net.minecraft.resources.ResourceLocation.parse(fEffectId));
                        if (eff.isPresent()) {
                            var holder = net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.wrapAsHolder(eff.get());
                            cloud.addEffect(new net.minecraft.world.effect.MobEffectInstance(holder, fDuration, fAmplifier));
                        }
                    }
                    sl.addFreshEntity(cloud);
                };
            },
            List.of(
                new FieldSpec("effect", FormFieldSpec.Kind.STRING, false)
                    .doc("Mob effect id (bare string) or object {effect, duration, amplifier}; omit for an empty cloud."),
                new FieldSpec("duration", FormFieldSpec.Kind.INTEGER, false).def(200).range(0.0, null)
                    .doc("Cloud + effect duration in ticks (default 200)."),
                new FieldSpec("amplifier", FormFieldSpec.Kind.INTEGER, false).def(0).range(0.0, null)
                    .doc("Effect amplifier level (default 0)."),
                new FieldSpec("radius", FormFieldSpec.Kind.NUMBER, false).def(3.0).range(0.0, null)
                    .doc("Cloud radius in blocks (default 3.0)."),
                new FieldSpec("wait_time", FormFieldSpec.Kind.INTEGER, false).def(10).range(0.0, null)
                    .doc("Ticks before the cloud starts applying its effect (default 10).")));
    }
}
