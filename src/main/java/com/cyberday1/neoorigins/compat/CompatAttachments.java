package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.network.payload.SyncResourcePayload;
import com.cyberday1.neoorigins.network.payload.SyncResourcePreviewsPayload;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.HashMap;
import java.util.Map;

/**
 * Per-player state attachments for Route B powers:
 *   ResourceState — integer resource bar values keyed by power ID string
 *   ToggleState   — boolean toggle states keyed by power ID string
 */
public class CompatAttachments {

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENT_TYPES =
        DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, NeoOrigins.MOD_ID);

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<ResourceState>> RESOURCE_STATE =
        ATTACHMENT_TYPES.register("resource_state", () ->
            AttachmentType.builder(ResourceState::new)
                .serialize(new IAttachmentSerializer<>() {
                    @Override
                    public ResourceState read(IAttachmentHolder holder, ValueInput input) {
                        return input.read("rs", ResourceState.CODEC).orElseGet(ResourceState::new);
                    }
                    @Override
                    public boolean write(ResourceState attachment, ValueOutput output) {
                        output.store("rs", ResourceState.CODEC, attachment);
                        return true;
                    }
                })
                .copyOnDeath()
                .build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<ToggleState>> TOGGLE_STATE =
        ATTACHMENT_TYPES.register("toggle_state", () ->
            AttachmentType.builder(ToggleState::new)
                .serialize(new IAttachmentSerializer<>() {
                    @Override
                    public ToggleState read(IAttachmentHolder holder, ValueInput input) {
                        return input.read("ts", ToggleState.CODEC).orElseGet(ToggleState::new);
                    }
                    @Override
                    public boolean write(ToggleState attachment, ValueOutput output) {
                        output.store("ts", ToggleState.CODEC, attachment);
                        return true;
                    }
                })
                .copyOnDeath()
                .build());

    public static void register(IEventBus modEventBus) {
        ATTACHMENT_TYPES.register(modEventBus);
    }

    public static AttachmentType<ResourceState> resourceState() { return RESOURCE_STATE.get(); }
    public static AttachmentType<ToggleState>   toggleState()   { return TOGGLE_STATE.get(); }

    // ---- ResourceState ----

    public static class ResourceState {
        private final Map<String, Integer> values = new HashMap<>();

        // Runtime-only HUD history. A replacement player must receive a first
        // update even when the stored resource or cooldown did not change.
        private final Map<String, Integer> lastBarValues = new HashMap<>();
        private final Map<String, Boolean> lastVisibility = new HashMap<>();

        boolean barValueChanged(String key, int value) {
            Integer previous = lastBarValues.put(key, value);
            return previous == null || previous != value;
        }

        boolean barVisibilityChanged(String key, boolean visible) {
            Boolean previous = lastVisibility.put(key, visible);
            return previous == null || previous != visible;
        }

        public static final Codec<ResourceState> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.unboundedMap(Codec.STRING, Codec.INT)
                .optionalFieldOf("values", Map.of())
                .forGetter(s -> Map.copyOf(s.values))
        ).apply(inst, map -> {
            ResourceState state = new ResourceState();
            state.values.putAll(map);
            return state;
        }));

        public int get(String key, int defaultValue) { return values.getOrDefault(resolveLegacySyntheticId(key), defaultValue); }
        public boolean has(String key)               { return values.containsKey(resolveLegacySyntheticId(key)); }
        public void set(String key, int value)       { values.put(resolveLegacySyntheticId(key), value); dirty = true; }
        public void remove(String key) {
            values.remove(resolveLegacySyntheticId(key));
            lastBarValues.remove(key);
            lastVisibility.remove(key);
            dirty = true;
        }

        public void clampedAdd(String key, int delta, int min, int max) {
            String k = resolveLegacySyntheticId(key);
            int cur = values.getOrDefault(k, 0);
            values.put(k, Math.max(min, Math.min(max, cur + delta)));
            dirty = true;
        }

        /** Dirty flag — set when any value changes. Cleared by sync logic. */
        private boolean dirty;
        public boolean isDirty() { return dirty; }
        public void clearDirty() { dirty = false; }

        public Map<String, Integer> getAll() { return Map.copyOf(values); }

        /**
         * Moves values saved under a pre-2.2.8 slash id onto the current id. A world from
         * before 2.2.8 kept the old key, and the next login seeded the new one beside it,
         * so the player saw the bar twice. When both exist the current key wins: it is the
         * one every action has used since. True when anything moved.
         */
        public boolean migrateLegacyKeys() {
            boolean moved = false;
            for (String key : new java.util.ArrayList<>(values.keySet())) {
                String current = resolveLegacySyntheticId(key);
                if (current.equals(key)) continue;
                Integer value = values.remove(key);
                values.putIfAbsent(current, value);
                moved = true;
            }
            if (moved) dirty = true;
            return moved;
        }

        // ---- Wildcard support ----
        // Apoli-derivative packs (Origins++, Medieval Origins Revival, etc.)
        // commonly write resource selectors with `*` segments — for example
        // `*:*_flight_resource` to mean "any flight-resource bar in any
        // namespace". Without wildcard support these never match anything,
        // which silently breaks gameplay (Pixie's flight resource bar,
        // Soul Seer's antivore, the Origins++ teleport ray).

        /** True if the selector contains a `*` glob segment. */
        public static boolean isWildcard(String selector) {
            return selector != null && selector.indexOf('*') >= 0;
        }

        /**
         * Returns all stored keys that glob-match the selector. `*` matches
         * any run of characters (including the empty run). Used for reads
         * and bulk writes against wildcard selectors.
         *
         * <p>Two-pass match: first the strict glob, then a second pass that
         * normalises path separators (`/` → `_`) on each key before testing
         * the same pattern. The second pass exists because Apoli-derivative
         * packs commonly author selectors like `*:*_flight_resource` that
         * expect to match a power's flat name (e.g. `flight_resource`),
         * but our synthetic-ID format from {@code origins:multiple}
         * expansion uses `/` as the segment separator
         * ({@code pixie/flight/flight_resource}). Without the normalisation
         * the pattern silently never matches and wildcard writes are no-ops.
         */
        public java.util.List<String> matchingKeys(String selector) {
            if (!isWildcard(selector)) {
                String k = resolveLegacySyntheticId(selector);
                return values.containsKey(k) ? java.util.List.of(k) : java.util.List.of();
            }
            java.util.regex.Pattern p = globToPattern(selector);
            java.util.List<String> out = new java.util.ArrayList<>();
            for (String k : values.keySet()) {
                if (p.matcher(k).matches() || p.matcher(k.replace('/', '_')).matches()) {
                    out.add(k);
                }
            }
            return out;
        }

        /** First matching value, or the default if no key matches. */
        public int getAny(String selector, int defaultValue) {
            if (!isWildcard(selector)) return get(selector, defaultValue);
            java.util.regex.Pattern p = globToPattern(selector);
            for (var entry : values.entrySet()) {
                String k = entry.getKey();
                if (p.matcher(k).matches() || p.matcher(k.replace('/', '_')).matches()) {
                    return entry.getValue();
                }
            }
            return defaultValue;
        }

        /** Apply a delta to every key matching the selector. No-op if none match. */
        public void clampedAddAll(String selector, int delta, int min, int max) {
            for (String k : matchingKeys(selector)) {
                clampedAdd(k, delta, min, max);
            }
        }

        /** Set every matching key to the same value. */
        public void setAll(String selector, int value) {
            for (String k : matchingKeys(selector)) set(k, value);
        }

        // Compiled patterns are cached to avoid recompiling the regex on
        // every condition test / action dispatch. Selectors are pack-defined
        // and low-cardinality (typically <50 unique strings), so the cache
        // stays small. Concurrent because resource-state reads can fire from
        // multiple ticks scheduled in parallel; ConcurrentHashMap is fine
        // for this read-mostly workload.
        private static final java.util.concurrent.ConcurrentHashMap<String, java.util.regex.Pattern> GLOB_PATTERN_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

        private static java.util.regex.Pattern globToPattern(String glob) {
            return GLOB_PATTERN_CACHE.computeIfAbsent(glob, g -> {
                StringBuilder sb = new StringBuilder("^");
                for (int i = 0; i < g.length(); i++) {
                    char c = g.charAt(i);
                    if (c == '*')      sb.append(".*");
                    else if ("\\.[]{}()+-?^$|".indexOf(c) >= 0) sb.append('\\').append(c);
                    else               sb.append(c);
                }
                sb.append('$');
                return java.util.regex.Pattern.compile(sb.toString());
            });
        }
    }

    /**
     * Per-resource display metadata registered at parse time.
     *
     * <p>{@code barIndex}/{@code iconIndex} mirror Apoli's {@code hud_render}
     * sprite indices into {@code neoorigins:textures/gui/resource_bar.png}; a
     * value of {@code -1} means "unset" (the HUD then draws a {@code color}-tinted
     * fill inside the bar frame instead of an Apoli sprite row).
     *
     * <p>{@code inverted} draws the fill as {@code 1 - fraction} (Apoli
     * {@code hud_render.inverted}); visibility still reads the real value.
     */
    public record ResourceMeta(int min, int max, String label, int color, boolean hidden,
                               int barIndex, int iconIndex, String spriteLocation,
                               String animated, int tint, int tintEnd, boolean alwaysShow,
                               boolean dynamic, int textColor, boolean textOutline,
                               int cooldownReady, boolean inverted) {
        /** The HUD's label/readout colour when hud_render.text_color is not set. */
        public static final int DEFAULT_TEXT_COLOR = 0xFFCCCCCC;

        /** A fill drawn as the value reads, not inverted. */
        public ResourceMeta(int min, int max, String label, int color, boolean hidden,
                            int barIndex, int iconIndex, String spriteLocation,
                            String animated, int tint, int tintEnd, boolean alwaysShow,
                            boolean dynamic, int textColor, boolean textOutline, int cooldownReady) {
            this(min, max, label, color, hidden, barIndex, iconIndex, spriteLocation,
                animated, tint, tintEnd, alwaysShow, dynamic, textColor, textOutline, cooldownReady, false);
        }

        /**
         * A resource bar ({@code cooldownReady} 0, see
         * {@link com.cyberday1.neoorigins.client.ResourceBarVisibility#NOT_COOLDOWN}).
         */
        public ResourceMeta(int min, int max, String label, int color, boolean hidden,
                            int barIndex, int iconIndex, String spriteLocation,
                            String animated, int tint, int tintEnd, boolean alwaysShow,
                            boolean dynamic, int textColor, boolean textOutline) {
            this(min, max, label, color, hidden, barIndex, iconIndex, spriteLocation,
                animated, tint, tintEnd, alwaysShow, dynamic, textColor, textOutline, 0);
        }

        /** Default text styling: the stock grey, no outline. */
        public ResourceMeta(int min, int max, String label, int color, boolean hidden,
                            int barIndex, int iconIndex, String spriteLocation,
                            String animated, int tint, int tintEnd, boolean alwaysShow,
                            boolean dynamic) {
            this(min, max, label, color, hidden, barIndex, iconIndex, spriteLocation,
                animated, tint, tintEnd, alwaysShow, dynamic, DEFAULT_TEXT_COLOR, false);
        }
        /** Convenience constructor — visible, no Apoli sprite indices. */
        public ResourceMeta(int min, int max, String label, int color) {
            this(min, max, label, color, false, -1, -1, null, "", 0, 0, false, false);
        }
        /** Convenience constructor — explicit visibility, no Apoli sprite indices. */
        public ResourceMeta(int min, int max, String label, int color, boolean hidden) {
            this(min, max, label, color, hidden, -1, -1, null, "", 0, 0, false, false);
        }
        /** Convenience constructor — explicit visibility + animated FX preset (native bar). */
        public ResourceMeta(int min, int max, String label, int color, boolean hidden,
                            String animated, int tint) {
            this(min, max, label, color, hidden, -1, -1, null, animated, tint, 0, false, false);
        }
        /** Convenience constructor — native bar with explicit always-render opt-in. */
        public ResourceMeta(int min, int max, String label, int color, boolean hidden,
                            String animated, int tint, boolean alwaysShow) {
            this(min, max, label, color, hidden, -1, -1, null, animated, tint, 0, alwaysShow, false);
        }
        /** Convenience constructor — native bar with always-render + dynamic flag (cooldown/timer bars). */
        public ResourceMeta(int min, int max, String label, int color, boolean hidden,
                            String animated, int tint, int tintEnd, boolean alwaysShow, boolean dynamic) {
            this(min, max, label, color, hidden, -1, -1, null, animated, tint, tintEnd, alwaysShow, dynamic);
        }
        /** Convenience constructor — native bar with a gradient end for the static fill. */
        public ResourceMeta(int min, int max, String label, int color, boolean hidden,
                            String animated, int tint, int tintEnd, boolean alwaysShow) {
            this(min, max, label, color, hidden, -1, -1, null, animated, tint, tintEnd, alwaysShow, false);
        }
        /** Convenience constructor — Apoli sprite indices against the default sheet. */
        public ResourceMeta(int min, int max, String label, int color, boolean hidden,
                            int barIndex, int iconIndex) {
            this(min, max, label, color, hidden, barIndex, iconIndex, null, "", 0, 0, false, false);
        }
        /** Convenience constructor — Apoli sprite indices against a pack-declared sheet. */
        public ResourceMeta(int min, int max, String label, int color, boolean hidden,
                            int barIndex, int iconIndex, String spriteLocation) {
            this(min, max, label, color, hidden, barIndex, iconIndex, spriteLocation, "", 0, 0, false, false);
        }
    }

    private static final Map<String, ResourceMeta> RESOURCE_META = new java.util.concurrent.ConcurrentHashMap<>();

    public static void registerResourceMeta(String key, ResourceMeta meta) { RESOURCE_META.put(key, meta); }
    public static void unregisterResourceMeta(String key) { RESOURCE_META.remove(key); }
    // Reads resolve legacy slash-form synthetic ids (see LEGACY_SYNTHETIC_IDS below):
    // meta is registered under the power's canonical underscore id, but datapack
    // references (change_resource bounds lookup, resource-command clamps) may still
    // carry the pre-2.2.8 "parent/subkey" form. Without resolution the lookup
    // returns null and change_resource writes unbounded — a [0,1] counter climbs
    // past max and any `resource ==` gate goes permanently false.
    public static ResourceMeta getResourceMeta(String key) { return RESOURCE_META.get(resolveLegacySyntheticId(key)); }
    public static Map<String, ResourceMeta> allResourceMeta() { return Map.copyOf(RESOURCE_META); }
    public static void clearResourceMeta() { RESOURCE_META.clear(); RESOURCE_RENDER_CONDITIONS.clear(); RESOURCE_BACKING.clear(); }

    // ---- External resource backing (neoorigins:resource `backing` field) ----
    // A native resource power may declare `"backing": "<id>"` (e.g. irons_spellbooks:mana),
    // which makes its value AUTHORITATIVE against another mod's pool rather than
    // the internal ResourceState attachment. Registered here (keyed by the
    // power's canonical resource id) at grant/login so EVERY read/write path —
    // getValue, deduct, the `resource` condition, change_resource/set_resource,
    // and the HUD sync — can branch uniformly without threading the power Config
    // through the action/condition parsers. Backings are registered in
    // ResourceBackingRouter; an unregistered id is recorded but treated as
    // unbacked (internal ResourceState).
    public static final String BACKING_IRONS_MANA = "irons_spellbooks:mana";
    private static final Map<String, String> RESOURCE_BACKING = new java.util.concurrent.ConcurrentHashMap<>();

    public static void registerResourceBacking(String key, String backing) {
        if (backing != null && !backing.isBlank()) RESOURCE_BACKING.put(key, backing);
        else RESOURCE_BACKING.remove(key);
    }
    public static void unregisterResourceBacking(String key) { RESOURCE_BACKING.remove(key); }
    /** The backing id for a resource key, or null when the resource is internally stored.
     *  Resolves legacy slash-form synthetic ids, same rationale as getResourceMeta. */
    public static String resourceBacking(String key) { return RESOURCE_BACKING.get(resolveLegacySyntheticId(key)); }

    /**
     * True when this player holds the power behind a resource key. The backing
     * registry is keyed by id and shared by every player, so it cannot answer this.
     */
    public static boolean holdsResourcePower(net.minecraft.server.level.ServerPlayer player, String key) {
        String id = resolveLegacySyntheticId(key);
        for (var holder : com.cyberday1.neoorigins.service.ActiveOriginService.allPowers(player)) {
            if (holder.id().toString().equals(id)) return true;
        }
        return false;
    }

    // ---- Cooldown power durations (origins:cooldown Route B) ----
    // An Apoli cooldown power is a countdown resource: 0 == ready, >0 == ticks
    // remaining. trigger_cooldown arms it by setting the registered duration;
    // the power's onTick decrements it. Registered at power-load time (keyed by
    // the power's canonical id) so trigger_cooldown — whose `power` field may be
    // a wildcard glob or a legacy slash id — can resolve "is this a cooldown
    // power, and how long does it run" without re-parsing JSON.
    private static final Map<String, Integer> COOLDOWN_DURATIONS = new java.util.concurrent.ConcurrentHashMap<>();

    public static void registerCooldownDuration(String key, int ticks) { COOLDOWN_DURATIONS.put(key, ticks); }
    public static void unregisterCooldownDuration(String key) { COOLDOWN_DURATIONS.remove(key); }
    public static void clearCooldownDurations() { COOLDOWN_DURATIONS.clear(); }
    /** Registered duration in ticks, or null when the key is not a cooldown power.
     *  Reads resolve legacy slash-form synthetic ids, same rationale as getResourceMeta. */
    public static Integer cooldownDuration(String key) { return COOLDOWN_DURATIONS.get(resolveLegacySyntheticId(key)); }

    // ---- Legacy synthetic sub-power id aliases (backward compat) ----
    // Pre-2.2.8, origins:multiple expansion joined a sub-power's synthetic id
    // with a slash ("parent/subkey"). 2.2.8 (commit 4e8f4ea4) switched the join
    // to an underscore ("parent_subkey") to match the Apoli convention. Datapacks
    // authored against the old scheme reference their bars / toggles by the slash
    // id, which no longer resolves to the registered underscore id — so resource
    // bars and active_ability toggles inside an origins:multiple silently stopped
    // working after the update. This map records legacy -> canonical for every
    // synthetic sub-power at expansion time (the one place the slash form is
    // unambiguously reconstructable) so those references keep resolving. Populated
    // by OriginsCompatPowerLoader.expandMultiple, cleared at the start of each reload.
    private static final Map<String, String> LEGACY_SYNTHETIC_IDS = new java.util.concurrent.ConcurrentHashMap<>();
    public static void registerLegacySyntheticId(String legacy, String canonical) {
        if (legacy != null && canonical != null && !legacy.equals(canonical)) {
            LEGACY_SYNTHETIC_IDS.put(legacy, canonical);
        }
    }
    public static void clearLegacySyntheticIds() { LEGACY_SYNTHETIC_IDS.clear(); }
    /**
     * Map a legacy slash-form synthetic sub-power id to its canonical underscore id.
     * Returns the input unchanged when it is not a known legacy id, so genuine
     * resource keys that happen to contain a '/' (e.g. "ns:folder/power") are never
     * rewritten — only ids actually emitted by pre-2.2.8 multiple-expansion are.
     */
    public static String resolveLegacySyntheticId(String key) {
        if (key == null) return null;
        String canonical = LEGACY_SYNTHETIC_IDS.get(key);
        return canonical != null ? canonical : key;
    }

    // ---- Variable declarations (neoorigins:variable) ----
    // A variable is an always-hidden counter that shares the ResourceState
    // keyspace (keyed by its own power id). Declarations are registered at
    // power-load time so a read resolves the declared start/bounds regardless
    // of where the variable sits in an origin's power list. start doubles as
    // the read fallback for a declared-but-not-yet-seeded key.
    public record VariableDecl(int start, int min, int max) {}

    private static final Map<String, VariableDecl> VARIABLE_DECLS = new java.util.concurrent.ConcurrentHashMap<>();

    public static void registerVariable(String key, VariableDecl decl) { VARIABLE_DECLS.put(key, decl); }
    public static void unregisterVariable(String key) { VARIABLE_DECLS.remove(key); }
    // Reads resolve legacy slash-form synthetic ids, same rationale as getResourceMeta.
    public static VariableDecl getVariable(String key) { return VARIABLE_DECLS.get(resolveLegacySyntheticId(key)); }
    public static boolean isDeclaredVariable(String key) { return VARIABLE_DECLS.containsKey(resolveLegacySyntheticId(key)); }
    public static Map<String, VariableDecl> allVariables() { return Map.copyOf(VARIABLE_DECLS); }
    public static void clearVariables() { VARIABLE_DECLS.clear(); }

    /** Declared start value for a variable key, or 0 when the key isn't a declared variable. */
    public static int variableStart(String key) {
        VariableDecl d = getVariable(key);
        return d != null ? d.start() : 0;
    }

    // ---- Apoli hud_render.condition: a bar renders only while its condition holds ----
    // Evaluated server-side; a bar whose condition currently fails is excluded from
    // both syncs (so it never reaches the client). The defining power's onTick drives
    // a full re-sync on condition edges so the bar appears/disappears live.
    private static final Map<String, com.cyberday1.neoorigins.compat.condition.EntityCondition> RESOURCE_RENDER_CONDITIONS =
        new java.util.concurrent.ConcurrentHashMap<>();
    public static void registerResourceRenderCondition(String key, com.cyberday1.neoorigins.compat.condition.EntityCondition cond) { RESOURCE_RENDER_CONDITIONS.put(key, cond); }
    public static void unregisterResourceRenderCondition(String key) { RESOURCE_RENDER_CONDITIONS.remove(key); }
    public static com.cyberday1.neoorigins.compat.condition.EntityCondition getResourceRenderCondition(String key) { return RESOURCE_RENDER_CONDITIONS.get(key); }

    // ---- ToggleState ----

    public static class ToggleState {
        private final Map<String, Boolean> states = new HashMap<>();

        public static final Codec<ToggleState> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.unboundedMap(Codec.STRING, Codec.BOOL)
                .optionalFieldOf("states", Map.of())
                .forGetter(s -> Map.copyOf(s.states))
        ).apply(inst, map -> {
            ToggleState state = new ToggleState();
            // Older raw actions could save an unresolved sibling selector as a second switch.
            // It is not a power id. Never copy its value over the player's real toggle.
            map.forEach((key, value) -> {
                if (!key.startsWith("*:*_")) state.states.put(key, value);
            });
            return state;
        }));

        public boolean isActive(String key, boolean defaultValue) {
            return states.getOrDefault(key, defaultValue);
        }

        public boolean toggle(String key, boolean defaultValue) {
            boolean next = !states.getOrDefault(key, defaultValue);
            states.put(key, next);
            return next;
        }

        public void set(String key, boolean value) { states.put(key, value); }

        /** Returns an unmodifiable view of the toggle states map for iteration (e.g. wildcard matching). */
        public java.util.Map<String, Boolean> getStates() { return java.util.Collections.unmodifiableMap(states); }
    }

    /**
     * True when {@code powerId} has a visible HUD bar of its own, registered
     * under its id (an active power's hud_render cooldown bar). The ability
     * cluster then sends no cooldown for it, so the player sees one bar.
     */
    public static boolean drawsOwnCooldownBar(net.minecraft.server.level.ServerPlayer player, String powerId) {
        if (com.cyberday1.neoorigins.config.ContentTogglesConfig.isResourceBarsDisabled()) return false;
        ResourceMeta meta = getResourceMeta(powerId);
        if (meta == null || meta.hidden()) return false;
        var rcond = getResourceRenderCondition(powerId);
        return rcond == null || rcond.test(player);
    }

    /**
     * Build and send a {@link com.cyberday1.neoorigins.network.payload.SyncResourcePayload}
     * containing all active resources for this player.
     */
    public static void syncResourcesToClient(net.minecraft.server.level.ServerPlayer player) {
        // Only collect previews for clients that negotiated the optional channel.
        // In particular, old clients must never see placeholders as live bars.
        var previews = !RESOURCE_RENDER_CONDITIONS.isEmpty() && player.connection != null
            && !(player instanceof net.neoforged.neoforge.common.util.FakePlayer)
            && player.connection.hasChannel(SyncResourcePreviewsPayload.TYPE)
            ? new HashMap<String, SyncResourcePayload.Entry>() : null;
        var live = new SyncResourcePayload(fullSyncEntries(player, previews));
        if (previews == null || previews.isEmpty()) {
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, live);
        } else {
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, live,
                new SyncResourcePreviewsPayload(new SyncResourcePayload(previews)));
        }
    }

    /**
     * True when {@code key} belongs to a power in {@code held}: the power's own id, or a
     * child embedded in it (a parent grants its children itself, so they are not listed).
     */
    static boolean ownsResourceKey(java.util.Set<String> held, String key) {
        if (held.contains(key)) return true;
        int split = key.indexOf(com.cyberday1.neoorigins.data.EmbeddedPowerLoading.SEGMENT);
        return split > 0 && held.contains(key.substring(0, split));
    }

    /** Every power id the player holds, ignoring dimension restrictions. */
    private static java.util.Set<String> heldPowerKeys(net.minecraft.server.level.ServerPlayer player) {
        var held = new java.util.HashSet<String>();
        for (var id : com.cyberday1.neoorigins.service.ActiveOriginService.activePowerIds(player)) held.add(id.toString());
        return held;
    }

    /**
     * Login cleanup of stored bar values: a pre-2.2.8 slash key moves onto its current key,
     * and a bar value whose power the player no longer holds is dropped. Values with no bar
     * (variables, a power whose pack is not loaded) are kept, and so is everything while one
     * of the player's origins fails to resolve, since its powers would look unowned.
     */
    public static void dropStaleResources(net.minecraft.server.level.ServerPlayer player) {
        var state = player.getData(resourceState());
        state.migrateLegacyKeys();
        var origins = player.getData(com.cyberday1.neoorigins.attachment.OriginAttachments.originData()).getOrigins();
        if (origins.isEmpty()) return;
        for (var originId : origins.values()) {
            if (com.cyberday1.neoorigins.data.OriginDataManager.INSTANCE.getOrigin(originId) == null) return;
        }
        var held = heldPowerKeys(player);
        for (String key : state.getAll().keySet()) {
            if (getResourceMeta(key) != null && !ownsResourceKey(held, key)) state.remove(key);
        }
    }

    /**
     * The bars a full sync sends this player: only for powers they hold. A stored value
     * outlives its power (an origin changed in an older version, or a pre-2.2.8 slash key
     * beside its current one) and would otherwise draw as a second or ghost bar.
     */
    public static Map<String, SyncResourcePayload.Entry> fullSyncEntries(
            net.minecraft.server.level.ServerPlayer player) {
        return fullSyncEntries(player, null);
    }

    // Build both views in one pass. Render conditions can be stateful, so
    // never re-evaluate one to find out why a bar was absent from the HUD.
    static Map<String, SyncResourcePayload.Entry> fullSyncEntries(
            net.minecraft.server.level.ServerPlayer player, Map<String, SyncResourcePayload.Entry> previews) {
        var state = player.getData(resourceState());
        var entries = new HashMap<String, SyncResourcePayload.Entry>();
        var held = heldPowerKeys(player);
        for (var e : state.getAll().entrySet()) {
            if (!resolveLegacySyntheticId(e.getKey()).equals(e.getKey())) continue;
            if (!ownsResourceKey(held, e.getKey())) continue;
            ResourceMeta meta = getResourceMeta(e.getKey());
            if (meta == null || meta.hidden()) continue;
            if (!showBar(player, e.getKey(), meta, previews)) continue;
            entries.put(e.getKey(), barEntry(meta, e.getValue(), meta.min(), meta.max()));
        }
        // Externally-backed bars (e.g. irons_spellbooks:mana) have no entry in
        // the ResourceState store — their value lives in the backing pool. Emit
        // them separately, reading the live value through the router.
        for (var be : RESOURCE_BACKING.entrySet()) {
            String key = be.getKey();
            // An old internal value can coexist with a new external backing.
            if (entries.containsKey(key) || (previews != null && previews.containsKey(key))
                    || !holdsResourcePower(player, key)) continue;
            ResourceMeta meta = getResourceMeta(key);
            if (meta == null || meta.hidden()) continue;
            if (!showBar(player, key, meta, previews)) continue;
            int val = ResourceBackingRouter.read(player, key, meta.min());
            // A backed bar auto-scales: 0..(the backing's live max). The router
            // falls back to the author max when the backing is unusable or reports
            // no max, so the denominator is always sane.
            int min = ResourceBackingRouter.isBacked(key) ? 0 : meta.min();
            int max = ResourceBackingRouter.maxValue(player, key, meta.max());
            entries.put(key, barEntry(meta, val, min, max));
        }
        return entries;
    }

    private static boolean showBar(net.minecraft.server.level.ServerPlayer player, String key,
                                   ResourceMeta meta, Map<String, SyncResourcePayload.Entry> previews) {
        var condition = getResourceRenderCondition(key);
        if (condition == null || condition.test(player)) return true;
        if (previews != null) {
            // Show a sample fill only. Do not expose the hidden value or query
            // an external pool just to position its bar.
            int sample = (int) (((long) meta.min() + meta.max()) / 2);
            previews.put(key, barEntry(meta, sample, meta.min(), meta.max()));
        }
        return false;
    }

    private static SyncResourcePayload.Entry barEntry(ResourceMeta meta, int value, int min, int max) {
        return new SyncResourcePayload.Entry(value, min, max, meta.label(), meta.color(),
            meta.barIndex(), meta.iconIndex(), meta.spriteLocation() == null ? "" : meta.spriteLocation(),
            meta.animated() == null ? "" : meta.animated(), meta.tint(), meta.tintEnd(), meta.alwaysShow(),
            meta.dynamic(), meta.textColor(), meta.textOutline(), meta.cooldownReady(), meta.inverted());
    }

    /**
     * Build and send a value-only {@link com.cyberday1.neoorigins.network.payload.SyncResourceValuesPayload}
     * for this player. Used on the high-frequency paths (10-tick dirty sync,
     * change/set actions and commands) where only values change — the client
     * already holds the display metadata from a prior full
     * {@link #syncResourcesToClient(net.minecraft.server.level.ServerPlayer)}.
     * Entry creation/removal must still go through the full sync.
     */
    public static void syncResourceValuesToClient(net.minecraft.server.level.ServerPlayer player) {
        var state = player.getData(resourceState());
        var values = new HashMap<String, Integer>();
        // Dynamic-max overrides — populated ONLY for externally-backed bars whose
        // max comes from the backing (e.g. irons_spellbooks:mana). Left empty otherwise so
        // internally-stored bars keep their last full-sync max and the payload wire
        // shape is unchanged for them.
        var maxes = new HashMap<String, Integer>();
        for (var e : state.getAll().entrySet()) {
            ResourceMeta meta = getResourceMeta(e.getKey());
            if (meta == null || meta.hidden()) continue;
            var rcond = getResourceRenderCondition(e.getKey());
            if (rcond != null && !rcond.test(player)) continue;
            values.put(e.getKey(), e.getValue());
        }
        // Externally-backed bars: read the live pool value (see syncResourcesToClient).
        for (var be : RESOURCE_BACKING.entrySet()) {
            String key = be.getKey();
            if (values.containsKey(key) || !holdsResourcePower(player, key)) continue;
            ResourceMeta meta = getResourceMeta(key);
            if (meta == null || meta.hidden()) continue;
            var rcond = getResourceRenderCondition(key);
            if (rcond != null && !rcond.test(player)) continue;
            values.put(key, ResourceBackingRouter.read(player, key, meta.min()));
            // Carry the LIVE max so the HUD re-scales when the backing's max moves
            // (gear/level/effects) between full syncs.
            if (ResourceBackingRouter.isBacked(key)) {
                maxes.put(key, ResourceBackingRouter.maxValue(player, key, meta.max()));
            }
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
            new com.cyberday1.neoorigins.network.payload.SyncResourceValuesPayload(values, maxes));
    }
}
