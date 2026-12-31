package com.cyberday1.neoorigins.event;

import com.cyberday1.neoorigins.config.GameplayConfig;
import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.EffectImmunityPower;
import com.cyberday1.neoorigins.power.builtin.*;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;

@EventBusSubscriber(modid = NeoOrigins.MOD_ID)
public class CombatPowerEvents {

    // (Previously held a ThreadLocal re-entry guard for the longer-potions
    // re-add path. Removed — the handler now mutates the incoming effect
    // instance in place via update() instead of calling addEffect recursively,
    // which sidesteps the race documented in onMobEffectAdded below.)

    // Filter-string caches for the hot matcher helpers below. Filter strings
    // come from pack JSON (ModifyDamagePower damage_type, ActionOnHit target_type,
    // ScareEntities entity_types, etc.) and have low cardinality — a few tens
    // of distinct strings per loaded pack. Pre-cached so damage events don't
    // re-parse identifiers and allocate TagKeys on every hit.
    private static final java.util.concurrent.ConcurrentHashMap<String, TagKey<net.minecraft.world.damagesource.DamageType>> DAMAGE_TAG_CACHE =
        new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, TagKey<EntityType<?>>> ENTITY_TAG_CACHE =
        new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, ResourceLocation> IDENTIFIER_CACHE =
        new java.util.concurrent.ConcurrentHashMap<>();

    // Run at HIGH so our ModifyDamagePower multipliers apply before other mods' handlers,
    // and so VitalsGuards (at LOWEST) stays the final sanitizer regardless of mod order.
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLivingDamage(LivingIncomingDamageEvent event) {
        if (com.cyberday1.neoorigins.compat.LegacyMobPowers.handleDamage(event.getEntity(), event.getSource(), event.getAmount())) {
            event.setCanceled(true);
            return;
        }
        // Player-as-attacker OUT-direction modifiers must fire regardless of
        // whether the victim is a player — ModifyDamagePower{direction:out}
        // powers like Gravity Mage Frail, Water Mage Fragile, and Monster
        // Tamer Lone Weakness exist to reduce damage the player deals, which
        // is almost always dealt to mobs, not other players. Running this
        // before the ServerPlayer-victim early-return catches the mob-victim
        // case that the PvP-only block below would miss.
        if (event.getSource().getEntity() instanceof ServerPlayer outAttacker
            && outAttacker != event.getEntity()) {
            LivingEntity outTarget = event.getEntity();
            ActiveOriginService.forEachOfType(outAttacker, com.cyberday1.neoorigins.compat.CompatPower.class, cfg -> {
                if (!event.isCanceled() && cfg.onOutgoingDamage() != null) cfg.onOutgoingDamage().accept(outAttacker, event);
            });
            if (event.isCanceled()) return;
            ActiveOriginService.forEachOfType(outAttacker, ModifyDamagePower.class, config -> {
                if (config.direction() != ModifyDamagePower.Direction.OUT) return;
                if (config.condition().isPresent() && !config.condition().get().test(outAttacker)) return;
                if (config.damageType().isPresent()
                        && !matchesDamageType(event.getSource(), config.damageType().get())) return;
                if (config.targetGroup().isPresent() && !matchesEntityGroup(outTarget, config.targetGroup().get())) return;
                float scaled = config.apply(event.getAmount());
                event.setAmount(scaled);
            });

            // A hit the victim's damage cooldown will drop fires no on-hit reactions.
            if (!DamageCooldownGate.discards(outTarget, event.getSource(), event.getAmount())) {
                // ActionOnHitPower — fire when the attacker's filters match any target (mob or player).
                final float outHitAmount = event.getAmount();
                ActiveOriginService.forEachOfType(outAttacker, ActionOnHitPower.class, config -> {
                    if (outHitAmount < config.minDamage()) return;
                    if (config.damageType().isPresent()
                            && !matchesDamageType(event.getSource(), config.damageType().get())) return;
                    if (config.targetGroup().isPresent() && !matchesEntityGroup(outTarget, config.targetGroup().get())) return;
                    if (config.targetType().isPresent()
                            && !matchesEntityIdOrTag(outTarget, config.targetType().get())) return;
                    if (ActionOnHitPower.onCooldown(outAttacker, config)) return;
                    if (!ActionOnHitPower.rollChance(config)) return;
                    ActionOnHitPower.execute(outAttacker, config, outTarget);
                    // Documented Apoli-style path: a parsed bientity_action /
                    // entity_action runs against the victim (actor = attacker),
                    // gated by the same filters that just passed above. Backward-
                    // compatible: powers using only the flat `action` schema leave
                    // this at noop().
                    if (config.onHitAction() != com.cyberday1.neoorigins.compat.action.BiEntityAction.noop()) {
                        config.onHitAction().execute(outAttacker, outTarget);
                    }
                    ActionOnHitPower.startCooldown(outAttacker, config);
                });

                // Legacy action_on_hit needs the damage source and post-modifier
                // amount before it can spend cooldown. Nested attacks restore this hit.
                var hit = new com.cyberday1.neoorigins.service.EventPowerIndex.HitDealtContext(
                    outHitAmount, outTarget, event.getSource());
                Object previous = com.cyberday1.neoorigins.service.ActionContextHolder.set(hit);
                try {
                    ActiveOriginService.forEachOfType(outAttacker,
                        com.cyberday1.neoorigins.compat.CompatPower.class, cfg -> {
                            if (cfg.onDealDamage() != null) cfg.onDealDamage().accept(outAttacker, outTarget);
                        });
                } finally {
                    com.cyberday1.neoorigins.service.ActionContextHolder.restore(previous);
                }
            }
        }

        if (!(event.getEntity() instanceof ServerPlayer sp)) return;

        // Record "last damaged" tick for the out_of_combat condition gate
        // (explorer campfire rest, future vampire peaceful-feed, etc.).
        // Runs before any damage-cancel checks so even cancelled damage
        // counts as being attacked — players in a fight shouldn't get
        // out-of-combat buffs just because invulnerability consumed the hit.
        com.cyberday1.neoorigins.service.CombatTracker.markDamaged(sp);

        // First-pick invulnerability — the player is still choosing their
        // origin/class on first login. Cancel damage so they can't die or get
        // shoved around while the picker is open. Orb-of-Origin re-picks
        // (orbUseCount > 0) don't qualify — they chose to re-enter the flow.
        // If the player dismissed the picker without committing any origin,
        // `pickerAbandoned` is set by the client and invulnerability drops so
        // they can't stay immortal forever by escaping.
        //
        // Invuln covers the ENTIRE initial pick — every layer (origin THEN
        // class, etc.), not just up to the first committed layer. Keying off
        // hadAllOrigins alone means a player on a multi-layer server stays
        // protected while they're still choosing their class. The two edge
        // cases are handled elsewhere: the post-pick grace window below keeps
        // them safe for a few seconds after the pick truly completes (so the
        // handleChooseOrigin allFilled signal doesn't have to race the live
        // damage check), and `pickerAbandoned` (set by the client when the
        // picker is escaped with an incomplete pick) drops invuln so a player
        // can't escape the picker and stay immortal forever.
        com.cyberday1.neoorigins.attachment.PlayerOriginData pod =
            sp.getData(com.cyberday1.neoorigins.attachment.OriginAttachments.originData());
        boolean stillFirstPicking = !pod.isHadAllOrigins();
        if (stillFirstPicking && pod.getOrbUseCount() == 0 && !pod.isPickerAbandoned()) {
            event.setCanceled(true);
            return;
        }

        // 5-second post-pick grace: keep the player invulnerable briefly after they
        // finish the initial on-join pick so they don't eat a hit the instant they
        // spawn in (e.g. teleported into a hostile spawn_location). Orb re-picks
        // don't qualify (grace is only granted on the initial join flow).
        if (com.cyberday1.neoorigins.service.FirstPickGraceTracker.isActive(sp)) {
            event.setCanceled(true);
            return;
        }

        // Immunity to the player's own minions: guardians / skeletons / wolves
        // that the player summoned shouldn't be able to damage them, including
        // via THORNS (Guardian's "aura of thorns" reflect). Covers direct
        // attacks and any indirect owner damage like thorn/AoE reflects.
        var directEntity = event.getSource().getDirectEntity();
        var causingEntity = event.getSource().getEntity();
        if (com.cyberday1.neoorigins.service.MinionTracker.isTrackedMinionOf(directEntity, sp.getUUID())
                || (causingEntity != directEntity
                    && com.cyberday1.neoorigins.service.MinionTracker.isTrackedMinionOf(causingEntity, sp.getUUID()))) {
            event.setCanceled(true);
            return;
        }

        // Native InvulnerabilityPower — cancels damage whose source matches configured filters.
        // Runs before any other damage logic so the event is short-circuited cleanly.
        if (ActiveOriginService.has(sp, InvulnerabilityPower.class,
                cfg -> cfg.matches(event.getSource()))) {
            event.setCanceled(true);
            return;
        }

        // DodgeChancePower — percentage chance to avoid damage entirely
        final boolean[] dodged = {false};
        ActiveOriginService.forEachOfType(sp, DodgeChancePower.class, cfg -> {
            if (!dodged[0] && sp.getRandom().nextFloat() < cfg.chance()) {
                dodged[0] = true;
            }
        });
        if (dodged[0]) {
            event.setCanceled(true);
            return;
        }

        // Fire immunity is asked as the whole minecraft:is_fire tag rather than a
        // hand-listed set of damage types. The old four-way check missed CAMPFIRE
        // and both FIREBALL types, so a fire-immune origin still burned on a
        // campfire and took full damage from a blaze (#129). The tag is also what
        // the equivalent condition already uses (ConditionParser, is_fire), and it
        // picks up modded fire damage types for free.
        if (event.getSource().is(DamageTypeTags.IS_FIRE)) {
            if (ActiveOriginService.has(sp, PreventActionPower.class,
                    config -> config.action() == PreventActionPower.Action.FIRE
                           && PreventActionPower.isGateOpen(sp, config))) {
                event.setCanceled(true);
                return;
            }
        }
        if (event.getSource().is(DamageTypes.DROWN)) {
            if (ActiveOriginService.has(sp, PreventActionPower.class,
                    config -> config.action() == PreventActionPower.Action.DROWN
                           && PreventActionPower.isGateOpen(sp, config))) {
                event.setCanceled(true);
                return;
            }
        }
        if (event.getSource().is(DamageTypes.FREEZE)) {
            if (ActiveOriginService.has(sp, PreventActionPower.class,
                    config -> config.action() == PreventActionPower.Action.FREEZE
                           && PreventActionPower.isGateOpen(sp, config))) {
                event.setCanceled(true);
                return;
            }
        }

        // Route B conditioned_modify_damage — compiled lambdas that can gate on
        // arbitrary conditions, so they run before the un-conditioned native pass.
        ActiveOriginService.forEachOfType(sp, com.cyberday1.neoorigins.compat.CompatPower.class, cfg -> {
            if (cfg.onIncomingDamage() != null) cfg.onIncomingDamage().accept(event);
        });
        if (event.isCanceled()) return;

        // EntityGroupPower damage integration: a player tagged as an entity
        // group should take the corresponding enchantment bonus from the
        // attacker's weapon. Vanilla only consults EntityType tags, so the
        // player never qualifies without this hook. Generalized from the
        // hardcoded bane/smite/impaling trio: for each of the player's active
        // group defs, every enchant it declares vulnerable_enchants for is read
        // off the weapon and summed; the total adds sum*2.5 damage (the exact
        // per-level number preserved from the original). Bane of Arthropods
        // additionally applies the vanilla slowness-on-hit.
        int baneSlowLvl = 0;
        if (event.getSource().getEntity() instanceof LivingEntity groupAttacker) {
            var weapon = groupAttacker.getMainHandItem();
            if (!weapon.isEmpty()) {
                var enchLookup = sp.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
                // Collect the distinct enchant ids any active group def marks
                // the player vulnerable to (de-duplicated across groups so an
                // enchant shared by two groups isn't counted twice).
                java.util.Set<String> vulnEnchants = new java.util.LinkedHashSet<>();
                ActiveOriginService.forEachOfType(sp, EntityGroupPower.class,
                    cfg -> vulnEnchants.addAll(cfg.groupDef().vulnerableEnchants()));
                int totalLvl = 0;
                int baneLvl = 0;
                for (String enchId : vulnEnchants) {
                    ResourceLocation rl = ResourceLocation.tryParse(enchId);
                    if (rl == null) continue;
                    int lvl = enchLookup.get(net.minecraft.resources.ResourceKey.create(
                            net.minecraft.core.registries.Registries.ENCHANTMENT, rl))
                        .map(h -> net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(h, weapon))
                        .orElse(0);
                    if (lvl <= 0) continue;
                    totalLvl += lvl;
                    if ("minecraft:bane_of_arthropods".equals(enchId)) baneLvl = lvl;
                }
                if (totalLvl > 0) {
                    event.setAmount(event.getAmount() + totalLvl * 2.5f);
                }
                baneSlowLvl = baneLvl;
            }
        }

        ActiveOriginService.forEachOfType(sp, ModifyDamagePower.class, config -> {
            if (config.direction() == ModifyDamagePower.Direction.IN) {
                if (config.condition().isPresent() && !config.condition().get().test(sp)) return;
                if (config.damageType().isEmpty() ||
                        matchesDamageType(event.getSource(), config.damageType().get())) {
                    // Clamp the result to Float.MAX_VALUE. If we let the
                    // multiplication overflow to +Infinity (which happens
                    // when /kill deals Float.MAX_VALUE damage to a player
                    // whose multiplier is >1), vanilla's damage pipeline
                    // produces NaN absorption/health from `Infinity -
                    // Infinity`, and the player ends up stuck in a
                    // shaking, undying state with NaN health persisted
                    // to NBT — the save-bricking bug reported against
                    // Feline on v1.3.0.
                    float scaled = config.apply(event.getAmount());
                    if (scaled <= 0.0f) {
                        event.setCanceled(true);
                        return;
                    }
                    event.setAmount(scaled);
                }
            }
        });

        if (!event.isCanceled()) {
            float amount = event.getAmount();
            // Vanilla drops a hit inside the damage cooldown after this event: no reactions for it.
            if (DamageCooldownGate.discards(sp, event.getSource(), amount)) return;
            if (baneSlowLvl > 0) {
                // Vanilla Bane applies slowness IV for 1–1.5s at level 1+.
                sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN, 20 + 10 * baneSlowLvl, 3));
            }
            // Publish HitTakenContext to ActionContextHolder around the legacy
            // CompatPower.onHit dispatch path so Route B action_on_being_hit /
            // attacker_action_when_hit lambdas can resolve the attacker via
            // their parsed bientity_action — that path doesn't go through
            // EventPowerIndex.dispatch and previously had no context wiring.
            // Pass the cancellable LivingIncomingDamageEvent through the context
            // so neoorigins:cancel_event can negate the hit (tester report:
            // cancel_event was a no-op on hit_taken).
            var hitCtx = new com.cyberday1.neoorigins.service.EventPowerIndex.HitTakenContext(
                amount, event.getSource(), event);
            Object prevCtx = com.cyberday1.neoorigins.service.ActionContextHolder.set(hitCtx);
            try {
                ActiveOriginService.forEach(sp, holder -> holder.onHit(sp, amount));
            } finally {
                com.cyberday1.neoorigins.service.ActionContextHolder.restore(prevCtx);
            }
            com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
                sp,
                com.cyberday1.neoorigins.service.EventPowerIndex.Event.HIT_TAKEN,
                hitCtx);
            // A HIT_TAKEN handler may have cancelled the event via
            // neoorigins:cancel_event — the hit never landed, so skip the
            // post-hit reactions (thorns) too.
            if (event.isCanceled()) return;
            // thorns_aura moved to action_on_event with a damage_attacker
            // entity_action (reads HitTakenContext.amount × amount_ratio).
            // The HIT_TAKEN dispatch above runs any such powers.

            // Reflected damage reaches this handler synchronously, before vanilla's cooldown.
            // Let ordinary hit callbacks see the hit, but never reflect thorns back at its source.
            if (!event.getSource().is(DamageTypes.THORNS)
                    && event.getSource().getEntity() instanceof LivingEntity attacker && attacker != sp) {
                ActiveOriginService.forEachOfType(sp, ThornsOnHitPower.class, cfg -> {
                    attacker.hurt(sp.damageSources().thorns(sp), cfg.damage());
                    if (cfg.fireTicks() > 0) attacker.setRemainingFireTicks(cfg.fireTicks());
                });
            }
        }
    }

    /**
     * Matches an entity against an Origins-style "entity group" name (e.g. "undead",
     * "arthropod", "illager", "aquatic") by looking up {@code minecraft:<group>} as
     * a vanilla entity-type tag. Vanilla 1.21 ships these tags so the canonical
     * Origins groups translate directly.
     */
    private static boolean matchesEntityGroup(LivingEntity target, String group) {
        boolean inverted = group.startsWith("!");
        String name = inverted ? group.substring(1) : group;
        TagKey<EntityType<?>> tag = ENTITY_TAG_CACHE.computeIfAbsent(name, k -> {
            ResourceLocation id = ResourceLocation.tryParse(k);
            return id == null ? null : TagKey.create(Registries.ENTITY_TYPE, id);
        });
        if (tag == null) return false;
        boolean matches = target.getType().is(tag) || target instanceof net.minecraft.world.entity.player.Player player
            && com.cyberday1.neoorigins.compat.TypeTagPower.adds(player, tag);
        return matches != inverted;
    }

    /**
     * Matches a DamageSource against a damage-type filter string. Supports both
     * the vanilla msgId string ({@code "onFire"}, {@code "lava"}) for backwards
     * compatibility and damage-type-tag references ({@code "#minecraft:is_fire"},
     * {@code "#minecraft:is_projectile"}) — tags are the right tool for
     * "immune/vulnerable to fire" powers because they aggregate IN_FIRE +
     * ON_FIRE + LAVA + HOT_FLOOR + FIREBALL + CAMPFIRE in one filter.
     */
    public static boolean matchesDamageType(net.minecraft.world.damagesource.DamageSource source, String filter) {
        if (filter == null || filter.isEmpty()) return true;
        // Support comma-separated damage types: "spear,trident" matches either
        if (filter.contains(",")) {
            for (String part : filter.split(",")) {
                if (matchesDamageType(source, part.trim())) return true;
            }
            return false;
        }
        if (filter.startsWith("#")) {
            var tag = DAMAGE_TAG_CACHE.computeIfAbsent(filter, f -> TagKey.create(
                Registries.DAMAGE_TYPE, ResourceLocation.parse(f.substring(1))));
            return source.is(tag);
        }
        var typeKey = source.typeHolder().unwrapKey();
        // If the filter explicitly specifies a namespace (e.g.
        // "irons_spellbooks:fire_magic"), compare against the full registry-key
        // ResourceLocation so cross-mod damage types match unambiguously. A bare
        // path like "fire_magic" would otherwise be silently dropped. Detect an
        // explicit namespace by the presence of a ':' BEFORE parsing, since
        // ResourceLocation.parse would inject the default "minecraft:" namespace.
        if (filter.indexOf(':') >= 0) {
            var parsed = ResourceLocation.tryParse(filter);
            return parsed != null
                && typeKey.isPresent()
                && typeKey.get().location().equals(parsed);
        }
        // Bare path: match against both the msgId (camelCase, e.g. "flyIntoWall")
        // and the registry key path (snake_case, e.g. "fly_into_wall") so pack
        // authors can use either convention.
        if (source.getMsgId().equalsIgnoreCase(filter)) return true;
        return typeKey.isPresent()
            && typeKey.get().location().getPath().equalsIgnoreCase(filter);
    }

    /**
     * Matches an entity against a target identifier string. Supports both raw IDs
     * ({@code "minecraft:zombie"}) and tag references ({@code "#mymod:my_tag"}).
     */
    public static boolean matchesEntityIdOrTag(LivingEntity target, String idOrTag) {
        if (idOrTag.startsWith("#")) {
            TagKey<EntityType<?>> tag = ENTITY_TAG_CACHE.computeIfAbsent(idOrTag, f -> TagKey.create(
                Registries.ENTITY_TYPE, ResourceLocation.parse(f.substring(1))));
            return target.getType().is(tag);
        }
        ResourceLocation id = IDENTIFIER_CACHE.computeIfAbsent(idOrTag, ResourceLocation::parse);
        return id.equals(BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()));
    }

    /**
     * Attacker-side HIT_DEALT dispatch. The HIGH-priority {@link #onLivingDamage}
     * runs first and applies any modify_damage_dealt scaling, so reading the
     * amount here (LOW priority) gives the final damage the player actually dealt
     * to the victim. Fires for ANY living victim (player-vs-mob included), keyed
     * on the attacker being a ServerPlayer — the mirror of HIT_TAKEN, which is
     * keyed on the victim. Feeds {@code neoorigins:hit_dealt_amount}.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onPlayerDealDamage(LivingIncomingDamageEvent event) {
        if (event.isCanceled()) return;
        if (!(event.getSource().getEntity() instanceof ServerPlayer attacker)) return;
        if (DamageCooldownGate.discards(event.getEntity(), event.getSource(), event.getAmount())) return;
        var hitDealt = new com.cyberday1.neoorigins.service.EventPowerIndex.HitDealtContext(
            event.getAmount(), event.getEntity(), event.getSource());
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
            attacker,
            com.cyberday1.neoorigins.service.EventPowerIndex.Event.HIT_DEALT,
            hitDealt);
    }

    /**
     * TOTEM_USE dispatch (#173). Vanilla consumes the totem in
     * {@code checkTotemDeathProtection} before {@code LivingDeathEvent} fires, so a
     * death power never sees a totem-saved death. NeoForge posts this event once per
     * hand holding a totem, before it is consumed; the event is the context, so
     * cancel_event keeps the totem and the player goes on to the normal death path.
     * A restrict_items prevent_use gate returns from that method at HEAD, before
     * this event is posted, so the two never both act on one death.
     */
    @SubscribeEvent
    public static void onLivingUseTotem(net.neoforged.neoforge.event.entity.living.LivingUseTotemEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.TOTEM_USE, event);
    }

    /**
     * Vanilla-pet persistence for tamed mobs (tame_mob / tame_target). Goal
     * selectors are never saved to entity NBT, and the MinionTracker is
     * in-memory only — so every load from disk (chunk reload, logout+login,
     * server restart) used to hand the pet back to its vanilla hostile AI and
     * silently orphan it. The persistent {@code minion_owner} attachment
     * stamped at tame time lets us rebuild both here: re-register the pet with
     * the tracker and reinstall the owner-follow/defend goals (which resolve
     * the owner lazily by UUID, so an offline tamer is fine — the pet waits).
     * Summoned minions are intentionally NOT rehydrated; they stay
     * session-scoped and die with their summoner's logout/death.
     */
    @SubscribeEvent
    public static void onEntityJoinLevel(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (!(event.getEntity() instanceof net.minecraft.world.entity.Mob mob)) return;
        com.cyberday1.neoorigins.service.MinionTracker.rehydrateTamed(mob);
        // mobs_target_player: give every joining mob a goal that proactively
        // hunts any nearby player carrying a matching mobs_target_player power.
        // Injected here (not reactively) because nothing fires when a mob is NOT
        // targeting the player. The goal self-gates on power-holder presence, so
        // the cost is negligible when no one has the power.
        com.cyberday1.neoorigins.power.builtin.MobsTargetPlayerPower.injectGoal(mob);
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.isCanceled()) return;

        // Slime death save — if the player has the power and enough moisture,
        // cancel the death and trigger the split mechanic instead.
        if (event.getEntity() instanceof ServerPlayer dyingSp) {
            final boolean[] saved = {false};
            ActiveOriginService.forEachOfType(dyingSp,
                com.cyberday1.neoorigins.power.builtin.SlimeDeathSavePower.class, cfg -> {
                    if (!saved[0] && com.cyberday1.neoorigins.power.builtin.SlimeDeathSavePower
                            .shouldPreventDeath(dyingSp, cfg)) {
                        saved[0] = true;
                    }
                });
            if (saved[0]) {
                event.setCanceled(true);
                return;
            }
        }

        // Native prevent_death — cancel the lethal blow if the player has the
        // power and its condition / damage-type filter / cooldown all allow it.
        if (event.getEntity() instanceof ServerPlayer dyingSp) {
            final boolean[] saved = {false};
            ActiveOriginService.forEachOfType(dyingSp,
                com.cyberday1.neoorigins.power.builtin.PreventDeathPower.class, cfg -> {
                    if (!saved[0] && com.cyberday1.neoorigins.power.builtin.PreventDeathPower
                            .shouldPreventDeath(dyingSp, cfg, event.getSource())) {
                        saved[0] = true;
                    }
                });
            if (saved[0]) {
                event.setCanceled(true);
                return;
            }
        }

        // Dispatch DEATH event for the dying player (if applicable). The
        // cancellable LivingDeathEvent itself is the context, so
        // neoorigins:cancel_event can veto the death (tester report: the
        // dispatch used to carry no context, making cancel_event a silent
        // no-op on event=death).
        if (event.getEntity() instanceof ServerPlayer dyingSp) {
            com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
                dyingSp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.DEATH, event);
            if (event.isCanceled()) {
                // Death was vetoed but the player is still at <= 0 HP — patch
                // health to a small positive value (totem/prevent_death
                // pattern, see PreventDeathPower.shouldPreventDeath) so they
                // don't sit dead-at-0 and re-die next tick. cancel_event lifts
                // them itself so a later heal in its chain lands (#172); this
                // is the fallback for any other canceller.
                if (dyingSp.getHealth() <= 0.0f) dyingSp.setHealth(1.0f);
                return;
            }
        }

        var killer = event.getSource().getEntity();
        if (!(killer instanceof ServerPlayer sp)) return;
        LivingEntity killed = event.getEntity();
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
            sp,
            com.cyberday1.neoorigins.service.EventPowerIndex.Event.KILL,
            new com.cyberday1.neoorigins.service.EventPowerIndex.KillContext(killed, event));
        // A KILL handler may have spared the victim via cancel_event — patch
        // its health like the DEATH path above (fallback; cancel_event already
        // lifts it) and skip the kill bookkeeping.
        if (event.isCanceled() && killed.getHealth() <= 0.0f) killed.setHealth(1.0f);
    }

    /** Both DEATH and KILL can veto the same hit. Commit side effects only after those decisions. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onConfirmedDeath(LivingDeathEvent event) {
        if (event.isCanceled()) return;
        LivingEntity killed = event.getEntity();
        com.cyberday1.neoorigins.service.MinionTracker.onEntityDeath(killed);
        if (killed instanceof ServerPlayer player) handleExtraInventoryDeath(player);

        if (!(event.getSource().getEntity() instanceof ServerPlayer sp)) return;
        ActiveOriginService.forEach(sp, holder -> holder.onKill(sp, killed));
        // ── Essence Evolution: track mob kills ─────────────────────────
        if (!(killed instanceof net.minecraft.world.entity.player.Player)
                && GameplayConfig.isEvolutionEnabled()) {
            com.cyberday1.neoorigins.evolution.EssenceEvolutionManager.onMobKill(sp);
        }
    }

    private static void handleExtraInventoryDeath(ServerPlayer dyingPlayer) {
        ActiveOriginService.forEach(dyingPlayer, holder -> {
            if (holder.config() instanceof com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.Config cfg
                    && holder.isConditionSatisfied(dyingPlayer)) {
                com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.onPlayerDeath(dyingPlayer, holder.id(), cfg);
            }
        });
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLivingKnockBack(LivingKnockBackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        // knockback_modifier moved to action_on_event (MOD_KNOCKBACK). A
        // multiplier <= 0 cancels the knockback outright; otherwise scale
        // event.getStrength(). Clamp non-finite to MAX_VALUE.
        float chained = com.cyberday1.neoorigins.service.EventPowerIndex.dispatchModifier(
            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.MOD_KNOCKBACK, null, event.getStrength());
        if (chained != event.getStrength()) {
            if (chained <= 0.0f) { event.setCanceled(true); return; }
            if (!Float.isFinite(chained)) chained = Float.MAX_VALUE;
            event.setStrength(chained);
        }
    }

    @SubscribeEvent
    public static void onProjectileLeave(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel
                && event.getEntity() instanceof net.minecraft.world.entity.projectile.Projectile projectile) {
            com.cyberday1.neoorigins.service.ProjectileActionRegistry.discard(projectile.getUUID());
        }
    }

    @SubscribeEvent
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        var proj = event.getProjectile();

        // Dispatch PROJECTILE_HIT to the projectile's owning player (if any).
        if (proj.getOwner() instanceof ServerPlayer ownerSp) {
            com.cyberday1.neoorigins.service.EventPowerIndex.ProjectileHitContext ctx =
                new com.cyberday1.neoorigins.service.EventPowerIndex.ProjectileHitContext(
                    proj, event.getRayTraceResult(), event);

            com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
                ownerSp,
                com.cyberday1.neoorigins.service.EventPowerIndex.Event.PROJECTILE_HIT,
                ctx);

            // Drain any on_hit_action registered by spawn_projectile when this
            // projectile was fired. Invoked with the ProjectileHitContext installed
            // on ActionContextHolder so area_of_effect can center on the impact
            // point rather than the (now-stale) player position.
            //
            // The on_hit path fires for BOTH entity and block impacts. On a block
            // impact the ray-trace result is a BlockHitResult, which doubles as the
            // block-target seam (item 5): ActionParser.extractBlockTarget reads the
            // impacted BlockPos straight off this ProjectileHitContext, so the
            // block-target verbs (strip/till/path/grow/transform_block) and the
            // block_target_action wrapper resolve the hit block when used directly
            // as an on_hit_action — no separate on_block_hit_action plumbing needed.
            var onHit = com.cyberday1.neoorigins.service.ProjectileActionRegistry.drain(proj.getUUID());
            if (onHit != null) {
                Object prev = com.cyberday1.neoorigins.service.ActionContextHolder.set(ctx);
                try {
                    onHit.execute(ownerSp);
                } finally {
                    com.cyberday1.neoorigins.service.ActionContextHolder.restore(prev);
                }
            }
        } else if (proj.level() instanceof net.minecraft.server.level.ServerLevel) {
            com.cyberday1.neoorigins.service.ProjectileActionRegistry.discard(proj.getUUID());
        }

        if (!(event.getRayTraceResult() instanceof EntityHitResult ehr)) return;
        if (!(ehr.getEntity() instanceof ServerPlayer sp)) return;
        final boolean[] handled = {false};
        ActiveOriginService.forEachOfType(sp, ProjectileImmunityPower.class, cfg -> {
            if (handled[0]) return;
            if (!cfg.blocks(proj)) return;
            if (cfg.chance() < 1.0f && sp.getRandom().nextFloat() >= cfg.chance()) return;
            event.setCanceled(true);
            handled[0] = true;
            if (cfg.teleport()) {
                // Enderman-style random teleport on successful dodge. Try up to
                // 16 candidate positions within the configured range; first safe
                // one wins. Silently no-op if nothing works — the dodge already
                // cancelled the damage, so the teleport is pure flavour.
                var random = sp.getRandom();
                double baseX = sp.getX();
                double baseY = sp.getY();
                double baseZ = sp.getZ();
                int range = cfg.teleportRange();
                for (int attempt = 0; attempt < 16; attempt++) {
                    double nx = baseX + (random.nextDouble() - 0.5) * 2 * range;
                    double ny = baseY + (random.nextInt(range) - range / 2);
                    double nz = baseZ + (random.nextDouble() - 0.5) * 2 * range;
                    if (sp.randomTeleport(nx, ny, nz, true)) {
                        sp.level().playSound(null, baseX, baseY, baseZ,
                            net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT,
                            net.minecraft.sounds.SoundSource.PLAYERS, 1.0f, 1.0f);
                        break;
                    }
                }
            }
        });
    }

    @SubscribeEvent
    public static void onAttackEntity(net.neoforged.neoforge.event.entity.player.AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        // AttackEntityEvent is cancellable, so wrap target + event in an
        // EntityInteractContext (the established cancellable-context shape) —
        // this both lets neoorigins:cancel_event veto the swing and lets
        // bientity target_action resolve the attacked entity. Non-living
        // targets (boats, item frames) fall back to the raw event so
        // cancel_event still works via the generic ICancellableEvent branch.
        Object ctx = event.getTarget() instanceof LivingEntity livingTarget
            ? new com.cyberday1.neoorigins.service.EventPowerIndex.EntityInteractContext(livingTarget, event)
            : event;
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
            sp,
            com.cyberday1.neoorigins.service.EventPowerIndex.Event.ATTACK,
            ctx);
    }

    @SubscribeEvent
    public static void onLivingJump(net.neoforged.neoforge.event.entity.living.LivingEvent.LivingJumpEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(
            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.JUMP);
    }

    @SubscribeEvent
    public static void onLivingExperienceDrop(LivingExperienceDropEvent event) {
        // Summoned minions must not be an XP farm.
        if (com.cyberday1.neoorigins.service.MinionTracker.isAnyTrackedMinion(event.getEntity())) {
            event.setDroppedExperience(0);
        }
    }

    @SubscribeEvent
    public static void onLivingDrops(LivingDropsEvent event) {
        // Summoned/tamed minions never leave loot — their gear and drops were
        // conjured for free, so letting them drop would let the summoner farm
        // iron helmets (Necromancer skeletons) or infinite meat (Abyssal guardians).
        if (com.cyberday1.neoorigins.service.MinionTracker.isAnyTrackedMinion(event.getEntity())) {
            event.setCanceled(true);
            return;
        }

        var killer = event.getSource().getEntity();
        if (!(killer instanceof ServerPlayer sp)) return;
        LivingEntity killed = event.getEntity();
        if (!(killed instanceof Animal)) return;

        float mult = com.cyberday1.neoorigins.service.EventPowerIndex.dispatchModifier(
            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.MOD_HARVEST_DROPS, killed, 1.0f);

        int extraCopies = Math.max(0, Math.round(mult) - 1);
        if (extraCopies <= 0) return;

        for (var copy : scavengedCopies(event.getDrops(),
                com.cyberday1.neoorigins.service.LootTableDrops.of(killed), extraCopies)) {
            event.getDrops().add(new net.minecraft.world.entity.item.ItemEntity(
                killed.level(), killed.getX(), killed.getY(), killed.getZ(), copy));
        }
    }

    /**
     * The extra stacks a MOD_HARVEST_DROPS multiplier adds: {@code extraCopies} of each
     * drop that came from the loot table. Equipment, saddles, horse armor and chest
     * contents share the drops list but are not loot, so copying them was a dupe.
     */
    static java.util.List<net.minecraft.world.item.ItemStack> scavengedCopies(
            java.util.Collection<net.minecraft.world.entity.item.ItemEntity> drops,
            java.util.Set<net.minecraft.world.entity.item.ItemEntity> lootTableDrops, int extraCopies) {
        var copies = new java.util.ArrayList<net.minecraft.world.item.ItemStack>();
        for (var drop : drops) {
            if (!lootTableDrops.contains(drop)) continue;
            for (int i = 0; i < extraCopies; i++) copies.add(drop.getItem().copy());
        }
        return copies;
    }

    @SubscribeEvent
    public static void onMobEffectAdded(MobEffectEvent.Added event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        MobEffectInstance inst = event.getEffectInstance();
        if (inst == null) return;

        // longer_potions moved to action_on_event (MOD_POTION_DURATION).
        float dMult = com.cyberday1.neoorigins.service.EventPowerIndex.dispatchModifier(
            sp, com.cyberday1.neoorigins.service.EventPowerIndex.Event.MOD_POTION_DURATION, inst, 1.0f);

        // modify_status_effect_amplifier (Route B) — boost amplifier for matching effects.
        var effectKey = BuiltInRegistries.MOB_EFFECT.getKey(inst.getEffect().value());
        int ampBoost = effectKey != null
            ? com.cyberday1.neoorigins.compat.OriginsCompatPowerLoader.getAmplifierBoost(sp.getUUID(), effectKey) : 0;

        if (dMult != 1.0f || ampBoost != 0) {
            int newDuration = (int)(inst.getDuration() * dMult);
            int newAmplifier = inst.getAmplifier() + ampBoost;
            // MobEffectEvent.Added fires *before* vanilla LivingEntity#addEffect
            // puts the instance into activeEffects (LivingEntity.java:956-958).
            // Re-calling sp.addEffect(new MobEffectInstance(...)) from here would
            // run the nested put first, then be overwritten by the outer call's
            // put with the original (un-extended) instance — which is exactly
            // what made the first-dose extension silently fail while subsequent
            // doses worked through the merge/update path.
            //
            // Mutating `inst` in place via update() avoids the race entirely:
            // vanilla's subsequent put() / update() sees the already-extended
            // duration and stores it. MobEffectInstance.update only strengthens
            // (longer duration, higher amplifier), so duration modifiers < 1.0
            // or negative amp boosts are silently ignored — matches the
            // longer_potions / amplifier_boost intent.
            inst.update(new MobEffectInstance(inst.getEffect(), newDuration,
                newAmplifier, inst.isAmbient(), inst.isVisible()));
        }

        // TamedPotionDiffusalPower — share positive effects with the player's pets in range
        if (inst.getEffect().value().getCategory() == MobEffectCategory.BENEFICIAL) {
            ActiveOriginService.forEachOfType(sp, TamedPotionDiffusalPower.class, cfg -> {
                for (LivingEntity animal : com.cyberday1.neoorigins.service.PetOwnership.petsNear(sp, cfg.radius())) {
                    animal.addEffect(new MobEffectInstance(inst.getEffect(),
                        inst.getDuration(), inst.getAmplifier(), inst.isAmbient(), inst.isVisible()));
                }
            });
        }
    }

    @SubscribeEvent
    public static void onMobEffectApplicable(MobEffectEvent.Applicable event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        MobEffectInstance effectInstance = event.getEffectInstance();
        if (effectInstance == null) return;
        Holder<MobEffect> effectHolder = effectInstance.getEffect();
        var effectKey = BuiltInRegistries.MOB_EFFECT.getKey(effectHolder.value());
        if (effectKey == null) return;
        String effectId = effectKey.toString();
        // blocks() = list membership XOR inverted, so `inverted: true` with an
        // empty list (Apoli exception-list form) means immunity to ALL effects.
        if (ActiveOriginService.has(sp, EffectImmunityPower.class,
                config -> config.blocks(effectId))) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
            return;
        }
        // Entity-group effect immunity — a group def's immune_effects list blocks
        // those effects from applying. Built-in undead blocks poison/regeneration
        // (vanilla undead behaviour); custom groups block whatever they declare.
        // Instant Health/Damage inversion is handled separately by the
        // isInvertedHealAndHarm mixin (LivingEntityUndeadPotionMixin) since instant
        // effects bypass addEffect() and never reach this event.
        if (ActiveOriginService.has(sp, EntityGroupPower.class,
                config -> config.groupDef().immuneTo(effectId))) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
            return;
        }
        // Post-cleanse grace window: if a prior action_on_event cleanse opened
        // a per-effect immunity window via `immunity_ticks`, short-circuit
        // here so the user's condition (e.g. random_chance) doesn't roll again
        // until the window closes. Keeps probabilistic resistance from feeling
        // like a per-tick coin-flip.
        long now = sp.level().getGameTime();
        if (com.cyberday1.neoorigins.service.EventPowerIndex.hasEffectGrace(
                sp.getUUID(), effectKey, now)) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
            return;
        }
        // Generic action_on_event hook — fires AFTER hard-coded immunity rules
        // above so pack authors only see effects those rules let through, and
        // can apply probabilistic or conditional cancellation via cancel_event.
        com.cyberday1.neoorigins.service.EventPowerIndex.dispatch(sp,
            com.cyberday1.neoorigins.service.EventPowerIndex.Event.EFFECT_APPLIED,
            new com.cyberday1.neoorigins.service.EventPowerIndex.EffectAppliedContext(
                effectInstance, effectKey, event));
    }
}
