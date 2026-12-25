package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.condition.LocationCondition;
import com.cyberday1.neoorigins.api.power.PowerConfiguration;
import com.cyberday1.neoorigins.api.power.PowerType;
import com.cyberday1.neoorigins.compat.condition.ConditionParser;
import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/**
 * Scales an attribute while the player satisfies all configured gates.
 *
 * <p>Three optional gates, AND'd at tick time:
 * <ul>
 *   <li>{@code condition} — either a legacy shorthand string
 *       ({@code "in_water"}, {@code "on_land"}, {@code "in_lava"}) or a
 *       full origins/apoli condition DSL JSON object
 *       (e.g. {@code { "type": "origins:biome", ... }}).</li>
 *   <li>{@code equipment_condition} — matches a worn item by ID or tag
 *       in a given slot.</li>
 *   <li>{@code location_condition} — matches dimension / biome / biome tag /
 *       structure / structure tag.</li>
 * </ul>
 *
 * <p>Unconditional powers apply at {@code onGranted} and stay on for the
 * power's lifetime. Gated powers are edge-triggered every 5 ticks — the
 * modifier is added/removed only on state change.
 */
public class AttributeModifierPower extends PowerType<AttributeModifierPower.Config> {

    /** Shared leading segment of every modifier id this power type attaches. */
    static final String MOD_ID_PREFIX = "power_";

    public record EquipmentCondition(
        String slot,
        Optional<Identifier> item,
        Optional<Identifier> tag
    ) {}

    public record Config(
        Identifier attribute,
        double amount,
        // Apoli's resource-driven modifier: the value is read from this resource
        // power every few ticks instead of staying at `amount`.
        Optional<String> resource,
        double resourceScale,
        AttributeModifier.Operation operation,
        Optional<EntityCondition> condition,
        Optional<EquipmentCondition> equipmentCondition,
        Optional<LocationCondition> locationCondition,
        String type
    ) implements PowerConfiguration {
        public Config(Identifier attribute, double amount, Optional<String> resource,
                      AttributeModifier.Operation operation, Optional<EntityCondition> condition,
                      Optional<EquipmentCondition> equipmentCondition, Optional<LocationCondition> locationCondition,
                      String type) {
            this(attribute, amount, resource, 1.0, operation, condition, equipmentCondition, locationCondition, type);
        }

        private static AttributeModifier.Operation parseOp(String s) {
            return switch (s) {
                case "add_value" -> AttributeModifier.Operation.ADD_VALUE;
                case "add_multiplied_base" -> AttributeModifier.Operation.ADD_MULTIPLIED_BASE;
                case "add_multiplied_total" -> AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
                default -> AttributeModifier.Operation.ADD_VALUE;
            };
        }

        private static Optional<EntityCondition> parseCondition(JsonElement el, String contextId) {
            if (el == null || el.isJsonNull()) return Optional.empty();
            if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
                String s = el.getAsString();
                EntityCondition c = switch (s) {
                    case "in_water" -> p -> p.isInWater();
                    case "on_land"  -> p -> !p.isInWater()
                        && !p.hasEffect(net.minecraft.world.effect.MobEffects.CONDUIT_POWER);
                    case "in_lava"  -> p -> p.isInLava();
                    default -> {
                        NeoOrigins.LOGGER.warn(
                            "attribute_modifier condition string '{}' is unknown — expected one of in_water, on_land, in_lava, or use a DSL condition object. Treating as always-on.",
                            s);
                        yield p -> true;
                    }
                };
                return Optional.of(c);
            }
            if (el.isJsonObject()) {
                return Optional.of(ConditionParser.parse(el.getAsJsonObject(), contextId));
            }
            return Optional.empty();
        }

        private static Optional<EquipmentCondition> parseEquipment(JsonObject obj) {
            if (!obj.has("equipment_condition") || !obj.get("equipment_condition").isJsonObject()) {
                return Optional.empty();
            }
            JsonObject ec = obj.getAsJsonObject("equipment_condition");
            String slot = ec.has("slot") ? ec.get("slot").getAsString() : "mainhand";
            Optional<Identifier> item = ec.has("item")
                ? Optional.of(Identifier.parse(ec.get("item").getAsString()))
                : Optional.empty();
            Optional<Identifier> tag = ec.has("tag")
                ? Optional.of(Identifier.parse(ec.get("tag").getAsString()))
                : Optional.empty();
            return Optional.of(new EquipmentCondition(slot, item, tag));
        }

        private static Optional<LocationCondition> parseLocation(JsonObject obj) {
            if (!obj.has("location_condition") || !obj.get("location_condition").isJsonObject()) {
                return Optional.empty();
            }
            DataResult<LocationCondition> parsed = LocationCondition.CODEC.parse(
                JsonOps.INSTANCE, obj.get("location_condition"));
            return parsed.result();
        }

        public static final Codec<Config> CODEC = new Codec<>() {
            @Override
            public <T> DataResult<Pair<Config, T>> decode(DynamicOps<T> ops, T input) {
                JsonElement json;
                try {
                    json = ops.convertTo(JsonOps.INSTANCE, input);
                } catch (Exception e) {
                    return DataResult.error(() -> "attribute_modifier: could not convert to JSON: " + e.getMessage());
                }
                if (!json.isJsonObject()) {
                    return DataResult.error(() -> "attribute_modifier: expected JSON object");
                }
                JsonObject obj = json.getAsJsonObject();
                if (!obj.has("attribute") || !obj.has("amount")) {
                    return DataResult.error(() -> "attribute_modifier: missing required fields (attribute, amount)");
                }
                Identifier attr = Identifier.parse(obj.get("attribute").getAsString());
                double amount = obj.get("amount").getAsDouble();
                AttributeModifier.Operation op = obj.has("operation")
                    ? parseOp(obj.get("operation").getAsString())
                    : AttributeModifier.Operation.ADD_VALUE;
                String t = obj.has("type") ? obj.get("type").getAsString() : "";
                Optional<String> resource = obj.has("resource")
                    && obj.get("resource").isJsonPrimitive()
                    ? Optional.of(obj.get("resource").getAsString())
                    : Optional.empty();
                Optional<EntityCondition> cond = parseCondition(obj.get("condition"), t);
                Optional<EquipmentCondition> eq = parseEquipment(obj);
                Optional<LocationCondition> loc = parseLocation(obj);
                return DataResult.success(Pair.of(
                    new Config(attr, amount, resource, obj.has("resource_scale") ? obj.get("resource_scale").getAsDouble() : 1.0,
                        op, cond, eq, loc, t),
                    ops.empty()));
            }

            @Override
            public <T> DataResult<T> encode(Config input, DynamicOps<T> ops, T prefix) {
                return DataResult.success(prefix);
            }
        };
    }

    @Override
    public Codec<Config> codec() { return Config.CODEC; }

    @Override
    public void onGranted(ServerPlayer player, Config config) {
        if (isUnconditional(config)) {
            applyModifier(player, config, true);
        }
    }

    @Override
    public void onRevoked(ServerPlayer player, Config config) {
        applyModifier(player, config, false);
    }

    @Override
    public void onTick(ServerPlayer player, Config config) {
        if (player.tickCount % 5 != 0) return;
        if (config.resource().isEmpty()) {
            if (isUnconditional(config)) {
                // onGranted attached it, but a top-level power_condition that
                // closed since then took it off in onTickBlocked: put it back
                // now the gate is open again.
                if (!hasActiveModifier(player, config)) applyModifier(player, config, true);
                return;
            }
            boolean shouldBeActive = evaluateAll(player, config);
            boolean isActive = hasActiveModifier(player, config);
            if (shouldBeActive && !isActive) applyModifier(player, config, true);
            else if (!shouldBeActive && isActive) applyModifier(player, config, false);
            return;
        }
        // Resource-driven: the gates still decide whether the modifier is attached,
        // and an ungated one is simply always attached, but either way the attached
        // value has to follow the resource rather than stay at whatever it was when
        // the power was granted.
        boolean shouldBeActive = isUnconditional(config) || evaluateAll(player, config);
        boolean isActive = hasActiveModifier(player, config);
        if (shouldBeActive && !isActive) applyModifier(player, config, true);
        else if (!shouldBeActive && isActive) applyModifier(player, config, false);
        else if (shouldBeActive) resyncResourceValue(player, config);
    }

    /**
     * A top-level {@code power_condition} that is closed stops {@link #onTick} from
     * running at all, so without this the modifier {@link #onGranted} attached (or
     * the last open tick left on) would stay for as long as the gate stayed shut.
     */
    @Override
    public void onTickBlocked(ServerPlayer player, Config config) {
        if (player.tickCount % 5 != 0) return;
        if (hasActiveModifier(player, config)) applyModifier(player, config, false);
    }

    /**
     * Re-attaches the modifier when the resource has moved. A vanilla
     * {@link AttributeModifier} is immutable, so following a value means removing and
     * re-adding it under the same id; the id hashes the declared {@code amount}, not
     * the live one, so it stays stable while the value changes.
     */
    private void resyncResourceValue(ServerPlayer player, Config config) {
        ResolvedAttribute resolved = resolveAttribute(config);
        if (resolved == null) return;
        AttributeInstance instance = player.getAttribute(resolved.holder);
        if (instance == null) return;
        Identifier modId = modIdFor(resolved.id, config);
        AttributeModifier current = instance.getModifier(modId);
        if (current == null) return;
        double want = amountFor(player, config);
        if (current.amount() == want) return;
        instance.removeModifier(modId);
        instance.addPermanentModifier(new AttributeModifier(modId, want, config.operation()));
    }

    /**
     * The value the modifier should carry right now: the resource's current value for
     * a resource-driven modifier, otherwise the declared {@code amount}.
     *
     * <p>A resource that has never been written reads 0, the same floor the
     * {@code resource} condition compares against, so a power whose counter has not
     * started yet contributes nothing rather than its declared amount.
     */
    private static double amountFor(ServerPlayer player, Config config) {
        if (config.resource().isEmpty()) return config.amount();
        String key = config.resource().get();
        if (com.cyberday1.neoorigins.compat.CompatAttachments.ResourceState.isWildcard(key)) {
            if (warnOnce(config.attribute(), "wildcard_resource")) {
                NeoOrigins.LOGGER.warn(
                    "attribute_modifier on '{}' names the resource '{}', which is a wildcard "
                    + "selector. An attribute takes one value, so name a single resource power "
                    + "id. Treating it as 0. Further reports for this attribute are suppressed.",
                    config.attribute(), key);
            }
            return 0.0;
        }
        return config.resourceScale() * player.getData(
            com.cyberday1.neoorigins.compat.CompatAttachments.resourceState()).get(key, 0);
    }

    private static boolean isUnconditional(Config config) {
        return config.condition().isEmpty()
            && config.equipmentCondition().isEmpty()
            && config.locationCondition().isEmpty();
    }

    private static boolean evaluateAll(ServerPlayer player, Config config) {
        if (config.condition().isPresent() && !config.condition().get().test(player)) return false;
        if (config.equipmentCondition().isPresent() && !evaluateEquipment(config.equipmentCondition().get(), player)) return false;
        if (config.locationCondition().isPresent() && !config.locationCondition().get().test(player)) return false;
        return true;
    }

    private static boolean evaluateEquipment(EquipmentCondition cond, ServerPlayer player) {
        EquipmentSlot slot;
        try {
            slot = EquipmentSlot.byName(cond.slot());
        } catch (IllegalArgumentException ex) {
            NeoOrigins.LOGGER.warn("attribute_modifier equipment_condition.slot '{}' is unknown — expected one of mainhand, offhand, head, chest, legs, feet, body.", cond.slot());
            return false;
        }
        ItemStack stack = player.getItemBySlot(slot);
        if (stack.isEmpty()) return false;

        if (cond.item().isPresent()) {
            var itemHolder = BuiltInRegistries.ITEM.get(cond.item().get());
            if (itemHolder.isPresent() && stack.is(itemHolder.get())) return true;
        }
        if (cond.tag().isPresent()) {
            TagKey<Item> tagKey = TagKey.create(Registries.ITEM, cond.tag().get());
            if (stack.is(tagKey)) return true;
        }
        return cond.item().isEmpty() && cond.tag().isEmpty();
    }

    private boolean hasActiveModifier(ServerPlayer player, Config config) {
        ResolvedAttribute resolved = resolveAttribute(config);
        if (resolved == null) return false;
        AttributeInstance instance = player.getAttribute(resolved.holder);
        if (instance == null) return false;
        return instance.getModifier(modIdFor(resolved.id, config)) != null;
    }

    /**
     * Attribute ids already reported as unresolvable or unattached, so a
     * misconfigured power warns once per server run instead of once per tick.
     *
     * <p>{@link #onTick} edge-triggers on {@code shouldBeActive && !isActive}, but
     * a modifier that can never be attached leaves {@code isActive} false forever —
     * so the warn below is not an edge at all, it re-fires every 5 ticks for as
     * long as the player holds the power. One live report of {@code minecraft:haste}
     * (a mob effect, not an attribute) put 1472 identical lines into a server log,
     * 77% of the whole file, at roughly four a second.
     */
    private static final java.util.Set<String> WARNED_ATTRIBUTES =
        java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** True the first time this (attribute, failure) pair is seen; false after. */
    private static boolean warnOnce(Identifier attribute, String failure) {
        return WARNED_ATTRIBUTES.add(attribute + "|" + failure);
    }

    private void applyModifier(ServerPlayer player, Config config, boolean add) {
        ResolvedAttribute resolved = resolveAttribute(config);
        if (resolved == null) {
            if (add && warnOnce(config.attribute(), "unresolved")) {
                NeoOrigins.LOGGER.warn(
                    "attribute_modifier power references unknown attribute '{}' — tried with no prefix, 'generic.', and 'player.' variants. If that id is a mob effect (haste, night_vision, …) it is not an attribute: grant it with an apply_effect action instead. Further reports for this id are suppressed.",
                    config.attribute());
            }
            return;
        }
        AttributeInstance instance = player.getAttribute(resolved.holder);
        if (instance == null) {
            if (add && warnOnce(resolved.id, "unattached")) {
                NeoOrigins.LOGGER.warn(
                    "attribute_modifier power references attribute '{}' which exists in the registry but is not attached to the player — no-op. Further reports for this id are suppressed.",
                    resolved.id);
            }
            return;
        }
        Identifier modId = modIdFor(resolved.id, config);
        if (add) {
            purgeStaleModifiers(instance, resolved.id, modId);
            if (instance.getModifier(modId) == null) {
                instance.addPermanentModifier(
                    new AttributeModifier(modId, amountFor(player, config), config.operation()));
            }
        } else {
            instance.removeModifier(modId);
        }
    }

    private static final java.util.Set<String> OPERATION_PREFIXES;
    static {
        java.util.Set<String> s = new java.util.HashSet<>();
        for (AttributeModifier.Operation op : AttributeModifier.Operation.values()) {
            s.add(op.name().toLowerCase(java.util.Locale.ROOT));
        }
        OPERATION_PREFIXES = java.util.Set.copyOf(s);
    }

    /**
     * Removes legacy-format modifiers for this attribute whose IDs predate the
     * powerKey-prefixed format. Two earlier formats existed:
     * <ul>
     *   <li>{@code power_<attrpath>_<hex>} — pre-3279c03, hashed the enum (JVM-unstable),
     *       so every login orphaned the previous session's modifier in NBT and stacked.</li>
     *   <li>{@code power_<attrpath>_<opname>_<hex>} — 3279c03, JVM-stable but keyed only
     *       on (attr, op, amount), so two powers with the same triple silently de-duped.</li>
     * </ul>
     *
     * <p>The current format is {@code power_<powerKey>_<attrpath>_<opname>_<hex>} where
     * {@code powerKey} starts with a namespace (typically {@code neoorigins}). All legacy
     * IDs match the {@code power_<attrpath>_*} prefix and are safe to purge — no current
     * power produces an ID starting with {@code power_<attrpath>_} (the powerKey segment
     * always intervenes).
     */
    private static void purgeStaleModifiers(AttributeInstance instance, Identifier attrId, Identifier keep) {
        String legacyPrefix = "power_" + attrId.getPath() + "_";
        // Also purge same-power modifiers with a different amount hash — this
        // happens when a JSON value changes between versions (e.g. evolved HP
        // updated from 1.0 to 2.0). The current-format ID embeds the power key
        // before the attribute path, so we match on the power key + attr prefix
        // and remove any ID that isn't the exact `keep` ID.
        String currentPowerPrefix = null;
        String keepPath = keep.getPath();
        int attrStart = keepPath.indexOf("_" + attrId.getPath() + "_");
        if (attrStart > 0) {
            currentPowerPrefix = keepPath.substring(0, attrStart + 1 + attrId.getPath().length() + 1);
        }
        java.util.List<Identifier> stale = new java.util.ArrayList<>();
        for (AttributeModifier m : instance.getModifiers()) {
            Identifier id = m.id();
            if (!"neoorigins".equals(id.getNamespace())) continue;
            if (id.equals(keep)) continue;
            if (id.getPath().startsWith(legacyPrefix)) { stale.add(id); continue; }
            if (currentPowerPrefix != null && id.getPath().startsWith(currentPowerPrefix)) stale.add(id);
        }
        for (Identifier id : stale) instance.removeModifier(id);
    }

    /**
     * Wholesale sweep: removes every {@code neoorigins:power_*} modifier from
     * every attribute attached to the entity. Belt-and-suspenders cleanup for
     * the {@code /neoorigins reset} path — catches:
     * <ul>
     *   <li>Stale legacy-format IDs in NBT that don't match the current
     *       {@link #modIdFor} format and would otherwise survive a per-power
     *       {@code removeModifier(currentModId)}.</li>
     *   <li>Modifiers from origins whose JSON has been removed/edited since
     *       the grant — the per-power revoke path skips those because
     *       {@code OriginDataManager.getOrigin(...)} returns null.</li>
     * </ul>
     * Safe to call after per-power {@code onRevoked} as a sweeper; current-
     * format modifiers are already gone by then, so this is a no-op in the
     * happy path.
     */
    public static void purgeAllOriginModifiers(net.minecraft.world.entity.LivingEntity entity) {
        purgeOriginModifiersExcept(entity, java.util.Set.of());
    }

    /**
     * Layer-aware orphan sweep. Removes every modifier in the swept id families
     * ({@link #SWEPT_ID_PREFIXES}) whose owning power is NOT in
     * {@code activePowerIds}, leaving modifiers from still-active powers untouched.
     *
     * <p>This is the safe counterpart to {@link #purgeAllOriginModifiers} for the
     * per-layer grant/revoke path ({@code ActiveOriginService.applyOriginPowers}).
     * A player can hold origins on several layers at once (origin + class), but
     * that method only re-grants the layer it just changed, so a blanket wipe
     * there silently dropped the other layers' modifiers until the next relog.
     * Passing the player's full active set across all layers keeps cross-layer
     * modifiers while still catching genuine orphans (power JSON edited/removed
     * since the grant).
     *
     * <p>The {@code keep} test mirrors the id formats: each active power contributes
     * one prefix per swept family ({@code power_<powerKey>_},
     * {@code size_<powerKey>_}); a modifier survives iff its path starts with one of
     * those prefixes. Both families build {@code <powerKey>} through
     * {@link #powerKeyFor}, so the prefixes cannot drift from the emitted ids.
     */
    public static void purgeOriginModifiersExcept(net.minecraft.world.entity.LivingEntity entity,
            java.util.Set<Identifier> activePowerIds) {
        java.util.Set<String> keepPrefixes = activePowerIds.isEmpty()
            ? java.util.Set.of() : keepPrefixesFor(activePowerIds);
        // Use the registry's live holder view, including addon attributes.
        // Looking up the holder again for every value adds a lookup per attribute.
        BuiltInRegistries.ATTRIBUTE.listElements().forEach(holder -> {
            if (holder != null) purgeInstanceExcept(entity.getAttribute(holder), keepPrefixes);
        });
    }

    /**
     * Every {@code neoorigins:} modifier-id family the sweepers above own. Each entry
     * is a power type that attaches attribute modifiers keyed as
     * {@code <prefix><powerKey>_<suffix>}, so the sweepers can tell which power owns
     * an id. A new modifier-emitting power type only has to be listed here.
     */
    private static final java.util.List<String> SWEPT_ID_PREFIXES =
        java.util.List.of(MOD_ID_PREFIX, SizeScalingPower.MOD_ID_PREFIX,
            PreventActionPower.SWIM_WALK_ID_PREFIX, IgnoreWaterPower.MOD_ID_PREFIX);

    /** True when {@code id} belongs to one of the swept modifier-id families. */
    static boolean isSweptId(Identifier id) {
        if (!"neoorigins".equals(id.getNamespace())) return false;
        for (String prefix : SWEPT_ID_PREFIXES) {
            if (id.getPath().startsWith(prefix)) return true;
        }
        return false;
    }

    /**
     * Builds the keep-set for {@link #purgeOriginModifiersExcept}: one id prefix per
     * (active power, modifier family) pair. Both families derive their key segment
     * from {@link #powerKeyFor}, so a prefix built here matches the ids those powers
     * actually emit.
     */
    static java.util.Set<String> keepPrefixesFor(java.util.Set<Identifier> activePowerIds) {
        java.util.Set<String> keep = new java.util.HashSet<>();
        for (Identifier id : activePowerIds) {
            String key = powerKeyFor(id);
            for (String prefix : SWEPT_ID_PREFIXES) keep.add(prefix + key + "_");
        }
        return keep;
    }

    /** The keep/remove decision: a swept id survives only while its owning power is active. */
    static boolean isOrphanId(Identifier id, java.util.Set<String> keepPrefixes) {
        if (!isSweptId(id)) return false;
        for (String prefix : keepPrefixes) {
            if (id.getPath().startsWith(prefix)) return false;
        }
        return true;
    }

    /** Applies {@link #isOrphanId} to a single attribute. */
    static void purgeInstanceExcept(AttributeInstance instance, java.util.Set<String> keepPrefixes) {
        if (instance == null) return;
        // Most attributes have nothing to purge. Collect only actual removals,
        // then mutate the instance after iteration so live modifier views are safe.
        var modifiers = instance.getModifiers();
        if (modifiers.isEmpty()) return;
        java.util.List<Identifier> stale = null;
        for (AttributeModifier m : modifiers) {
            if (!isOrphanId(m.id(), keepPrefixes)) continue;
            if (stale == null) stale = new java.util.ArrayList<>();
            stale.add(m.id());
        }
        if (stale != null) {
            for (Identifier id : stale) instance.removeModifier(id);
        }
    }

    /** Resolves the attribute with prefix tolerance. 26.1 registers attributes
     *  without the generic./player. prefix; 1.21.1 registers them with. Try
     *  both directions so pack JSON is portable. */
    private ResolvedAttribute resolveAttribute(Config config) {
        return resolveAttribute(config.attribute());
    }

    /** Apply the same cross-version attribute lookup to legacy conditions as to modifiers. */
    public static net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> conditionAttribute(Identifier id) {
        var resolved = resolveAttribute(id);
        return resolved == null ? null : resolved.holder();
    }

    private static ResolvedAttribute resolveAttribute(Identifier raw) {
        var holder = BuiltInRegistries.ATTRIBUTE.get(raw);
        if (holder.isPresent()) return new ResolvedAttribute(raw, holder.get());

        // Try with prefixes added (for packs authored against 1.21.1)
        Identifier withGeneric = Identifier.fromNamespaceAndPath(raw.getNamespace(), "generic." + raw.getPath());
        holder = BuiltInRegistries.ATTRIBUTE.get(withGeneric);
        if (holder.isPresent()) return new ResolvedAttribute(withGeneric, holder.get());

        Identifier withPlayer = Identifier.fromNamespaceAndPath(raw.getNamespace(), "player." + raw.getPath());
        holder = BuiltInRegistries.ATTRIBUTE.get(withPlayer);
        if (holder.isPresent()) return new ResolvedAttribute(withPlayer, holder.get());

        // Try with prefixes stripped (for packs authored against 26.1 running on 1.21.1)
        String path = raw.getPath();
        if (path.startsWith("generic.") || path.startsWith("player.")) {
            Identifier stripped = Identifier.fromNamespaceAndPath(raw.getNamespace(),
                path.substring(path.indexOf('.') + 1));
            holder = BuiltInRegistries.ATTRIBUTE.get(stripped);
            if (holder.isPresent()) return new ResolvedAttribute(stripped, holder.get());
        }

        // NeoForge-added attributes (entity_reach, block_reach, ...) live under
        // the `neoforge:` namespace, but legacy Forge-era packs still write
        // `forge:`. Re-try the same prefix combinations under neoforge: before
        // giving up.
        if ("forge".equals(raw.getNamespace())) {
            String basePath = path.startsWith("generic.") || path.startsWith("player.")
                ? path.substring(path.indexOf('.') + 1)
                : path;
            for (String candidatePath : new String[] { basePath, "generic." + basePath, "player." + basePath }) {
                Identifier rebrand = Identifier.fromNamespaceAndPath("neoforge", candidatePath);
                holder = BuiltInRegistries.ATTRIBUTE.get(rebrand);
                if (holder.isPresent()) return new ResolvedAttribute(rebrand, holder.get());
            }
        }
        return null;
    }

    /**
     * True if {@code raw} resolves to a registered attribute under the same
     * prefix tolerance {@link #resolveAttribute} applies at load (raw,
     * {@code generic.}, {@code player.}, the stripped form, and the
     * forge→neoforge rebrand). Exposed so the Save-time validator
     * ({@code DraftSanity}) accepts exactly the attribute ids the loader
     * accepts. 26.1 registers vanilla attributes de-prefixed so the raw lookup
     * usually wins, but keeping the tolerance here matches the loader for packs
     * that still write the generic./player. form.
     */
    public static boolean attributeResolvable(Identifier raw) {
        if (BuiltInRegistries.ATTRIBUTE.get(raw).isPresent()) return true;
        String ns = raw.getNamespace();
        String path = raw.getPath();
        if (BuiltInRegistries.ATTRIBUTE.get(
                Identifier.fromNamespaceAndPath(ns, "generic." + path)).isPresent()) return true;
        if (BuiltInRegistries.ATTRIBUTE.get(
                Identifier.fromNamespaceAndPath(ns, "player." + path)).isPresent()) return true;
        if ((path.startsWith("generic.") || path.startsWith("player."))
                && BuiltInRegistries.ATTRIBUTE.get(
                    Identifier.fromNamespaceAndPath(ns, path.substring(path.indexOf('.') + 1))).isPresent()) {
            return true;
        }
        if ("forge".equals(ns)) {
            String basePath = path.startsWith("generic.") || path.startsWith("player.")
                ? path.substring(path.indexOf('.') + 1) : path;
            for (String candidatePath : new String[] { basePath, "generic." + basePath, "player." + basePath }) {
                if (BuiltInRegistries.ATTRIBUTE.get(
                        Identifier.fromNamespaceAndPath("neoforge", candidatePath)).isPresent()) return true;
            }
        }
        return false;
    }

    private record ResolvedAttribute(Identifier id, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> holder) {}

    private Identifier modIdFor(Identifier attrId, Config config) {
        // Hash must be JVM-stable: enum hashCode() varies per-process, so we
        // serialize the operation by its name and hash only the amount. The
        // power's own ID is folded in so two different powers with the same
        // (attribute, operation, amount) -- e.g. Kraken Pressure Armor and
        // Golem Natural Armor both granting +6 armor ADD_VALUE -- produce
        // distinct modifier IDs and stack instead of de-duping.
        Identifier powerId = com.cyberday1.neoorigins.api.power.PowerHolder.currentDispatchId();
        String powerKey = powerKeyFor(powerId);
        int h = Double.hashCode(config.amount());
        return Identifier.fromNamespaceAndPath(
            "neoorigins",
            MOD_ID_PREFIX + powerKey + "_" + attrId.getPath() + "_"
                + config.operation().name().toLowerCase(java.util.Locale.ROOT) + "_"
                + Integer.toHexString(h));
    }

    /**
     * Stable {@code powerKey} segment used in every modifier ID. Folds the power's
     * own id into the key so two different powers granting the same
     * (attribute, operation, amount) produce distinct modifier IDs and stack.
     * {@code null} (no dispatch context) collapses to {@code "anon"}.
     */
    static String powerKeyFor(Identifier powerId) {
        return powerId == null
            ? "anon"
            : (powerId.getNamespace() + "_" + powerId.getPath()).replace('/', '_').replace(':', '_');
    }
}
