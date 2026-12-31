package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.condition.TargetCondition;
import com.cyberday1.neoorigins.compat.condition.TargetConditionParser;
import com.cyberday1.neoorigins.compat.util.JsonHelpers;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;

/**
 * Parses an entity-action JSON into a {@link TargetAction} for the subset of
 * verbs whose effect is <em>entity-general</em> — they call only
 * {@link net.minecraft.world.entity.LivingEntity}/{@code Entity} methods and
 * never a player-only subsystem (powers, xp, resources, food, inventory).
 * Commands are generalizable: they run as the mob. These can therefore run
 * against a non-player mob target. {@code set_block} places at the mob's block;
 * {@code block_action_at} runs its {@code block_action} as the actor, with the
 * mob's block as the context block.
 *
 * <p>Returns {@code null} for any verb that is NOT generalizable. The caller
 * ({@link BiEntityActionParser}) then keeps the existing player-only behaviour
 * for that verb: it runs when the bientity target is a player and is skipped on
 * a non-player target, exactly as before.
 *
 * <p><b>Additive by design.</b> This does not touch the player-targeted
 * {@link EntityAction} dispatch in {@link BuiltinActions}/{@link ActionParser},
 * so existing player-target behaviour is unchanged and the golden-master /
 * SchemaFormCheck audits over that path are unaffected. The per-verb JSON
 * contracts below mirror their {@code BuiltinActions} counterparts so an author
 * sees identical fields whether the target is a player or a mob.
 */
public final class TargetActionParser {

    private TargetActionParser() {}

    /**
     * @return a {@link TargetAction} for a generalizable verb, or {@code null}
     *         if the verb is not generalizable to a non-player target.
     */
    public static TargetAction parse(JsonObject json, String contextId) {
        if (json == null) return null;
        String type = json.has("type") ? json.get("type").getAsString() : "";
        // A registered addon action is player-only even if its name matches a mob verb.
        if (type.indexOf(':') >= 0 && !type.startsWith("neoorigins:")) {
            Identifier exactId = Identifier.tryParse(type);
            if (exactId != null && com.cyberday1.neoorigins.compat.registry.CompatRegistries.action(exactId) != null) {
                return null;
            }
        }
        type = JsonHelpers.canonicalVerb(type);

        return switch (type) {
            case "neoorigins:nothing"     -> (t, a) -> {};
            case "neoorigins:extinguish"  -> (t, a) -> t.clearFire();
            case "neoorigins:dismount"    -> (t, a) -> t.stopRiding();
            case "neoorigins:swing_hand"  -> (t, a) -> t.swing(InteractionHand.MAIN_HAND, t.getMainHandItem().getAttackAnimation(), false);

            case "neoorigins:heal" -> {
                float amount = json.has("amount") ? json.get("amount").getAsFloat() : 1.0f;
                yield (t, a) -> t.heal(amount);
            }
            case "neoorigins:set_fall_distance" -> {
                float distance = json.has("fall_distance") ? json.get("fall_distance").getAsFloat() : 0.0f;
                yield (t, a) -> t.fallDistance = distance;
            }
            case "neoorigins:set_on_fire" -> {
                int ticks = json.has("ticks") ? json.get("ticks").getAsInt()
                          : json.has("duration") ? json.get("duration").getAsInt() : 20;
                yield (t, a) -> t.setRemainingFireTicks(ticks);
            }
            case "neoorigins:add_velocity" -> {
                double x = json.has("x") ? json.get("x").getAsDouble() : 0;
                double y = json.has("y") ? json.get("y").getAsDouble() : 0;
                double z = json.has("z") ? json.get("z").getAsDouble() : 0;
                boolean set = json.has("set") && json.get("set").getAsBoolean();
                String space = json.has("space") ? json.get("space").getAsString() : "world";
                yield (t, a) -> {
                    var v = BuiltinActions.spaceToGlobal(space, x, y, z, t);
                    if (set) t.setDeltaMovement(v.x, v.y, v.z);
                    else t.push(v.x, v.y, v.z);
                    t.syncVelocity = true;
                };
            }

            // Null as well when the mob could not run the whole power, so the actions beside it
            // (which may rely on the power to undo them) are skipped with it.
            case "neoorigins:grant_power", "neoorigins:revoke_power" -> {
                TargetAction mobAction = type.equals("neoorigins:grant_power")
                    ? com.cyberday1.neoorigins.compat.LegacyMobPowers.grantAction(json)
                    : com.cyberday1.neoorigins.compat.LegacyMobPowers.revokeAction(json);
                if (mobAction == null) yield null;
                // Area and nested target actions can also visit players. Their grants must
                // use the normal dynamic ledger, including multiple expansion, hooks and sync.
                EntityAction playerAction = ActionParser.parse(json, contextId);
                yield (target, actor) -> {
                    if (target instanceof net.minecraft.server.level.ServerPlayer player) playerAction.execute(player);
                    else mobAction.execute(target, actor);
                };
            }

            case "neoorigins:apply_effect"    -> parseApplyEffect(json);
            case "neoorigins:clear_effect"    -> parseClearEffect(json);
            case "neoorigins:play_sound"      -> parsePlaySound(json);
            case "neoorigins:damage"          -> parseDamage(json);
            case "neoorigins:spawn_particles" -> parseSpawnParticles(json);

            // execute_command: runs as the target (@s = the mob), through the same
            // rewrite, block-list and parse log as every other command site.
            case "neoorigins:execute_command" -> {
                String command = json.has("command") ? json.get("command").getAsString() : "";
                if (command.isBlank()) yield (t, a) -> {};
                yield (t, a) -> {
                    if (!(t.level() instanceof ServerLevel sl)) return;
                    try {
                        var src = t.createCommandSourceStackForNameResolution(sl).withSuppressedOutput()
                            .withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER);
                        String finalCmd = BuiltinActions.rewriteIfBroken(src, command);
                        if (com.cyberday1.neoorigins.command.CommandPowerGuard.isBlocked(finalCmd)) {
                            com.cyberday1.neoorigins.command.CommandPowerGuard.warnBlocked(finalCmd, contextId);
                            return;
                        }
                        com.cyberday1.neoorigins.command.CommandPowerGuard.checkParses(
                            src, finalCmd, contextId, "target execute_command", true);
                        sl.getServer().getCommands().performPrefixedCommand(src, finalCmd);
                    } catch (Exception e) {
                        NeoOrigins.LOGGER.warn("[CompatB] execute_command (target): failed '{}' on {}: {}",
                            command, t.getName().getString(), e.getMessage());
                    }
                };
            }

            // set_block: at the mob's block, checked against the actor's build rights.
            case "neoorigins:set_block" -> {
                var block = BuiltinActions.resolveSetBlock(json, "set_block (target)");
                if (block == null) yield (t, a) -> {};
                boolean keep = json.has("keep") && json.get("keep").getAsBoolean();
                yield (t, a) -> BuiltinActions.applySetBlock(t.level(), t.blockPosition(), block, keep, a);
            }
            // block_action_at: a mob can't run player verbs, so block_action runs as the
            // actor with the mob's block published (@s in a command is the actor).
            case "neoorigins:block_action_at" -> {
                EntityAction blockAction = ActionParser.parseField(json, "block_action", contextId);
                yield (t, a) -> {
                    Object prev = com.cyberday1.neoorigins.service.ActionContextHolder.set(
                        new ActionParser.RaycastBlockContext(t.blockPosition()));
                    try {
                        blockAction.execute(a);
                    } finally {
                        com.cyberday1.neoorigins.service.ActionContextHolder.restore(prev);
                    }
                };
            }

            // and — compose child target-actions. Generalizable ONLY when every
            // child is generalizable; if any child is player-only we return null
            // so the caller keeps the player-only EntityAction path for the whole
            // `and` (players run the full list, mobs are skipped — legacy behaviour).
            // Without this, AoE powers that wrap their leaves in `and` (e.g. Golem
            // Ground Slam = and[damage, apply_effect]) produced a null TargetAction
            // and silently did nothing to mobs.
            case "neoorigins:and", "neoorigins:all_of" -> parseAnd(json, contextId);

            // Control flow: generalizable only when the condition and every branch are,
            // as with `and`; otherwise null keeps the whole verb on the player path.
            case "neoorigins:if_else"      -> parseIfElse(json, contextId);
            case "neoorigins:if_else_list" -> parseIfElseList(json, contextId);
            case "neoorigins:chance"       -> parseChance(json, contextId);
            case "neoorigins:choice"       -> parseChoice(json, contextId);

            // Item 4 entity-target spells. These are entity-general (they touch only
            // the LivingEntity target + the actor that TargetAction already supplies),
            // so target_action can run them on an arbitrary mob target. The actual
            // behaviour lives in BuiltinActions so the EntityAction-with-context
            // registration and this TargetAction registration share one implementation.
            case "neoorigins:shear" -> (t, a) -> BuiltinActions.shearTarget(t, a);
            // The caster hits the mob, as it hits a player target through the entity form.
            case "neoorigins:attack_target" -> AttackTargetAction.targetAction(
                json.has("use_attack_cooldown") && json.get("use_attack_cooldown").getAsBoolean());
            case "neoorigins:dye" -> {
                String colorName = json.has("color") ? json.get("color").getAsString() : null;
                net.minecraft.world.item.DyeColor color =
                    colorName == null ? null : net.minecraft.world.item.DyeColor.byName(colorName, null);
                if (colorName != null && color == null) {
                    NeoOrigins.LOGGER.warn("[CompatB] dye (target): unknown dye colour '{}' — action will no-op", colorName);
                }
                final net.minecraft.world.item.DyeColor fColor = color;
                yield (t, a) -> BuiltinActions.dyeTarget(t, fColor);
            }
            case "neoorigins:force_drop" -> {
                final net.minecraft.world.entity.EquipmentSlot slot = BuiltinActions.parseEquipmentSlotOrMain(
                    json.has("slot") ? json.get("slot").getAsString() : "mainhand", "force_drop");
                yield (t, a) -> {
                    // 26.1 delta: Entity.spawnAtLocation gained a leading ServerLevel arg.
                    if (!(t.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
                    net.minecraft.world.item.ItemStack stack = t.getItemBySlot(slot);
                    if (stack.isEmpty()) return;
                    t.setItemSlot(slot, net.minecraft.world.item.ItemStack.EMPTY);
                    t.spawnAtLocation(sl, stack);
                };
            }
            case "neoorigins:steal_item" -> {
                final net.minecraft.world.entity.EquipmentSlot slot = BuiltinActions.parseEquipmentSlotOrMain(
                    json.has("slot") ? json.get("slot").getAsString() : "mainhand", "steal_item");
                yield (t, a) -> {
                    net.minecraft.world.item.ItemStack stack = t.getItemBySlot(slot);
                    if (stack.isEmpty()) return;
                    t.setItemSlot(slot, net.minecraft.world.item.ItemStack.EMPTY);
                    if (!a.getInventory().add(stack)) {
                        a.drop(stack, false, net.minecraft.util.Prediction.SERVER_ONLY);
                    }
                };
            }

            // Not generalizable (player-only systems, or needs richer context) —
            // caller keeps the existing player-target / skip behaviour.
            default -> null;
        };
    }

    /** Runs a verb that needs no more than an {@link net.minecraft.world.entity.Entity}, such as a command, on a vehicle. */
    public static void onEntity(net.minecraft.world.entity.Entity entity, net.minecraft.server.level.ServerPlayer actor, JsonObject json) {
        if (entity.level() instanceof ServerLevel level) BuiltinActions.applyProjectileAction(entity, actor, json, level);
    }

    /**
     * Compose {@code neoorigins:and} into a single {@link TargetAction}. Returns
     * {@code null} unless EVERY child verb is itself generalizable — that keeps
     * the player-only path intact for any `and` containing a player-only verb
     * (the caller then runs the full list on players and skips mobs, as before).
     */
    private static TargetAction parseAnd(JsonObject json, String contextId) {
        return sequence(JsonHelpers.asArray(json, "actions"), contextId);
    }

    private static TargetAction sequence(JsonArray arr, String contextId) {
        java.util.List<TargetAction> children = new java.util.ArrayList<>(arr.size());
        for (var el : arr) {
            if (!el.isJsonObject()) return null;
            TargetAction child = parse(el.getAsJsonObject(), contextId);
            if (child == null) return null; // any non-generalizable child → stay player-only
            children.add(child);
        }
        if (children.isEmpty()) return null;
        final java.util.List<TargetAction> fChildren = children;
        return (t, a) -> {
            for (TargetAction c : fChildren) c.execute(t, a);
        };
    }

    private static final TargetAction NOOP = (t, a) -> {};

    /** A branch field, object or array as in ActionParser.parseField: absent is a no-op, null if not generalizable. */
    static TargetAction branch(JsonObject parent, String field, String contextId) {
        if (!parent.has(field)) return NOOP;
        var el = parent.get(field);
        if (el.isJsonObject()) return parse(el.getAsJsonObject(), contextId);
        if (el.isJsonArray()) {
            if (el.getAsJsonArray().isEmpty()) return NOOP;
            return sequence(el.getAsJsonArray(), contextId);
        }
        return NOOP;
    }

    /** The branch condition: absent is false, as on the entity side; null if not generalizable. */
    private static TargetCondition condition(JsonObject parent, String contextId) {
        JsonObject condition = JsonHelpers.branchCondition(parent);
        return condition == null ? (t, a) -> false : TargetConditionParser.parse(condition, contextId);
    }

    private static TargetAction parseIfElse(JsonObject json, String contextId) {
        TargetCondition cond = condition(json, contextId);
        TargetAction ifAction = branch(json, "if_action", contextId);
        TargetAction elseAction = branch(json, "else_action", contextId);
        if (cond == null || ifAction == null || elseAction == null) return null;
        return (t, a) -> {
            if (cond.test(t, a)) ifAction.execute(t, a);
            else elseAction.execute(t, a);
        };
    }

    private static TargetAction parseIfElseList(JsonObject json, String contextId) {
        JsonArray arr = JsonHelpers.asArray(json, "actions");
        java.util.List<TargetCondition> conds = new java.util.ArrayList<>();
        java.util.List<TargetAction> actions = new java.util.ArrayList<>();
        for (var el : arr) {
            if (!el.isJsonObject()) continue;
            TargetCondition cond = condition(el.getAsJsonObject(), contextId);
            TargetAction action = branch(el.getAsJsonObject(), "action", contextId);
            if (cond == null || action == null) return null;
            conds.add(cond);
            actions.add(action);
        }
        return (t, a) -> {
            for (int i = 0; i < conds.size(); i++) {
                if (conds.get(i).test(t, a)) { actions.get(i).execute(t, a); return; }
            }
        };
    }

    private static TargetAction parseChance(JsonObject json, String contextId) {
        float chance = json.has("chance") ? json.get("chance").getAsFloat() : 0.5f;
        TargetAction action = branch(json, "action", contextId);
        if (action == null) return null;
        return (t, a) -> { if (t.getRandom().nextFloat() < chance) action.execute(t, a); };
    }

    /** Entries are {element|action, weight}, `element` first, as in BuiltinActions.choice. */
    private static TargetAction parseChoice(JsonObject json, String contextId) {
        if (!json.has("actions") || !json.get("actions").isJsonArray()) return NOOP;
        java.util.List<TargetAction> actions = new java.util.ArrayList<>();
        java.util.List<Integer> weights = new java.util.ArrayList<>();
        int total = 0;
        for (var el : json.getAsJsonArray("actions")) {
            if (!el.isJsonObject()) continue;
            JsonObject entry = el.getAsJsonObject();
            TargetAction action = branch(entry, entry.has("element") ? "element" : "action", contextId);
            if (action == null) return null;
            int weight = entry.has("weight") ? entry.get("weight").getAsInt() : 1;
            actions.add(action);
            weights.add(weight);
            total += weight;
        }
        if (actions.isEmpty() || total <= 0) return NOOP;
        final int fTotal = total;
        return (t, a) -> {
            int roll = t.getRandom().nextInt(fTotal);
            int cumulative = 0;
            for (int i = 0; i < actions.size(); i++) {
                cumulative += weights.get(i);
                if (roll < cumulative) { actions.get(i).execute(t, a); return; }
            }
            actions.getLast().execute(t, a);
        };
    }

    /**
     * Mirrors {@code BuiltinActions.apply_effect} by sharing its resolver, so the
     * target path accepts the same three shapes — nested {@code effect} object,
     * {@code effects[]} (all entries), flat {@code effect}/{@code id} — and applies
     * every effect asked for rather than only the first.
     */
    private static TargetAction parseApplyEffect(JsonObject json) {
        var specs = BuiltinActions.resolveEffectSpecs(json, "apply_effect (target)");
        if (specs.isEmpty()) return (t, a) -> {};
        if (specs.size() == 1) {
            final var only = specs.getFirst();
            return (t, a) -> t.addEffect(only.toInstance());
        }
        final var all = java.util.List.copyOf(specs);
        return (t, a) -> {
            for (var spec : all) t.addEffect(spec.toInstance());
        };
    }

    /**
     * Mirrors {@code BuiltinActions.spawn_particles}, but emits at the TARGET's
     * position instead of the actor's. This is what lets an {@code area_of_effect}
     * aura paint custom particles onto every entity it touches (the player-path
     * version only ever draws on the holder). Same field contract as the
     * BuiltinActions counterpart: simple/data-less particles only.
     */
    private static TargetAction parseSpawnParticles(JsonObject json) {
        var block = ActionParser.blockParticle(json);
        String particleId = block == null ? ActionParser.simpleParticleId(json) : "minecraft:block";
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
        var options = block != null ? block : ActionParser.actionParticle(particleId);
        if (options == null) {
            NeoOrigins.LOGGER.warn("[CompatB] spawn_particles (target): unsupported/unknown particle '{}' — no-op", particleId);
            return (t, a) -> {};
        }
        final net.minecraft.core.particles.ParticleOptions fOpts = options;
        final double fsx = sx, fsy = sy, fsz = sz, foffY = offsetY, fspeed = speed;
        final int fcount = count;
        return (t, a) -> {
            if (t.level() instanceof ServerLevel lvl) {
                lvl.sendParticles(fOpts, t.getX(), t.getY() + foffY, t.getZ(),
                    fcount, fsx, fsy, fsz, fspeed);
            }
        };
    }

    /** Mirrors {@code BuiltinActions.clear_effect}: one effect, or all when absent. */
    private static TargetAction parseClearEffect(JsonObject json) {
        String effectId = json.has("effect") ? json.get("effect").getAsString() : null;
        if (effectId == null) {
            return (t, a) -> t.removeAllEffects();
        }
        var effectHolder = BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(effectId)).orElse(null);
        if (effectHolder == null) {
            NeoOrigins.LOGGER.warn("[CompatB] clear_effect (target): unknown mob effect '{}' — action will no-op", effectId);
            return (t, a) -> {};
        }
        return (t, a) -> t.removeEffect(effectHolder);
    }

    /** Mirrors {@code BuiltinActions.play_sound}, emitted at the target's position. */
    private static TargetAction parsePlaySound(JsonObject json) {
        String soundId = json.has("sound") ? json.get("sound").getAsString() : null;
        if (soundId == null) return (t, a) -> {};
        float volume = json.has("volume") ? json.get("volume").getAsFloat() : 1.0f;
        float pitch = json.has("pitch") ? json.get("pitch").getAsFloat() : 1.0f;
        var sound = ActionParser.actionSound(soundId);
        if (sound == null) {
            NeoOrigins.LOGGER.warn("[CompatB] play_sound (target): unknown sound event '{}' — action will no-op", soundId);
            return (t, a) -> {};
        }
        return (t, a) -> {
            if (t.level() instanceof ServerLevel sl) {
                sl.playSound(null, t.getX(), t.getY(), t.getZ(),
                    sound, SoundSource.PLAYERS, volume, pitch);
            }
        };
    }

    /** Mirrors {@code BuiltinActions.damage}, dealt to the target via its own level's sources. */
    private static TargetAction parseDamage(JsonObject json) {
        float amount = json.has("amount") ? json.get("amount").getAsFloat() : 1.0f;
        // Fraction of the actor's attack-damage attribute (folds in the held
        // weapon) added on top of `amount` when the actor is a player, so a
        // sharper sword makes the hit harder. 0 (default) = flat damage.
        final float weaponScale = json.has("weapon_damage_scale") ? json.get("weapon_damage_scale").getAsFloat() : 0f;
        String sourceType = "";
        if (json.has("source") && json.get("source").isJsonObject()) {
            var src = json.getAsJsonObject("source");
            sourceType = src.has("name") ? src.get("name").getAsString() : "";
        }
        final String fSrc = sourceType;
        return (t, a) -> {
            var sources = t.level().damageSources();
            float dealt = amount;
            if (weaponScale > 0f && a instanceof net.minecraft.world.entity.LivingEntity la) {
                double atk = la.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
                dealt += (float) (weaponScale * atk);
            }
            var dmgSrc = switch (fSrc) {
                case "fire", "on_fire", "in_fire" -> sources.onFire();
                case "lava"   -> sources.lava();
                case "magic"  -> sources.magic();
                case "starve" -> sources.starve();
                case "drown"  -> sources.drown();
                case "freeze" -> sources.freeze();
                case "wither" -> sources.wither();
                // Attribute unnamed damage to the actor when it's a player, so
                // AoE / single-target damage grants kill credit (mirrors the old
                // AoE fan-out hack, which used playerAttack(caster) on the default
                // arm). Falls back to generic() when the actor isn't a player.
                default       -> a instanceof net.minecraft.server.level.ServerPlayer sp
                    ? t.level().damageSources().playerAttack(sp)
                    : sources.generic();
            };
            t.hurt(dmgSrc, dealt);
        };
    }
}
