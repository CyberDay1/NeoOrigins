package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.api.power.PowerConfiguration;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.api.power.PowerType;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.compat.CompatAttachments;
import com.cyberday1.neoorigins.compat.ResourceBackingRouter;
import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.compat.action.EntityAction;
import com.cyberday1.neoorigins.compat.condition.ConditionParser;
import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.cyberday1.neoorigins.util.HexColor;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * A named, persistent, HUD-visible resource bar.
 *
 * <p>JSON shape:
 * <pre>{@code
 * {
 *   "type": "neoorigins:resource",
 *   "min": 0,
 *   "max": 100,
 *   "start_value": 100,
 *   "regen_rate": 1,
 *   "regen_interval": 20,
 *   "regen_condition": { ... optional EntityCondition ... },
 *   "min_action": { ... optional EntityAction ... },
 *   "max_action": { ... optional EntityAction ... },
 *   "hud_render": {
 *     "label": "Mana",
 *     "color": "#55AAFF"
 *   }
 * }
 * }</pre>
 *
 * <p>Values are stored in {@link CompatAttachments.ResourceState} as integers
 * keyed by the power's ResourceLocation (same storage as compat-layer resources,
 * so {@code change_resource} and {@code resource} conditions work uniformly).
 */
public class ResourcePower extends PowerType<ResourcePower.Config> {

    /** Tracks previous resource values for edge-triggered min/max actions. */
    private static final java.util.Map<String, Integer> PREV_VALUES = new java.util.concurrent.ConcurrentHashMap<>();

    public record Config(
        String powerId,
        int min,
        int max,
        int startValue,
        int regenRate,
        int regenInterval,
        EntityCondition regenCondition,
        EntityAction minAction,
        EntityAction maxAction,
        String label,
        int color,
        boolean hidden,
        String animated,
        int tint,
        int tintEnd,
        boolean alwaysShow,
        boolean dynamic,
        String type,
        String backing,
        int textColor,
        boolean textOutline,
        boolean inverted
    ) implements PowerConfiguration {

        /** A fill drawn as the value reads, not inverted. */
        public Config(String powerId, int min, int max, int startValue, int regenRate, int regenInterval,
                      EntityCondition regenCondition, EntityAction minAction, EntityAction maxAction,
                      String label, int color, boolean hidden, String animated, int tint, int tintEnd,
                      boolean alwaysShow, boolean dynamic, String type, String backing,
                      int textColor, boolean textOutline) {
            this(powerId, min, max, startValue, regenRate, regenInterval, regenCondition, minAction, maxAction,
                label, color, hidden, animated, tint, tintEnd, alwaysShow, dynamic, type, backing,
                textColor, textOutline, false);
        }

        /** Default text styling: the stock grey label and readout, no outline. */
        public Config(String powerId, int min, int max, int startValue, int regenRate, int regenInterval,
                      EntityCondition regenCondition, EntityAction minAction, EntityAction maxAction,
                      String label, int color, boolean hidden, String animated, int tint, int tintEnd,
                      boolean alwaysShow, boolean dynamic, String type, String backing) {
            this(powerId, min, max, startValue, regenRate, regenInterval, regenCondition, minAction, maxAction,
                label, color, hidden, animated, tint, tintEnd, alwaysShow, dynamic, type, backing,
                CompatAttachments.ResourceMeta.DEFAULT_TEXT_COLOR, false);
        }

        /** This config stored under {@code id}, for a power registered in code. */
        public Config withPowerId(String id) {
            return new Config(id, min, max, startValue, regenRate, regenInterval, regenCondition, minAction, maxAction,
                label, color, hidden, animated, tint, tintEnd, alwaysShow, dynamic, type, backing, textColor, textOutline, inverted);
        }

        public static final Codec<Config> CODEC = new Codec<>() {
            @Override
            public <T> DataResult<Pair<Config, T>> decode(DynamicOps<T> ops, T input) {
                JsonElement json;
                try {
                    json = ops.convertTo(JsonOps.INSTANCE, input);
                } catch (Exception e) {
                    return DataResult.error(() -> "resource: could not convert to JSON: " + e.getMessage());
                }
                if (!json.isJsonObject()) {
                    return DataResult.error(() -> "resource: expected JSON object");
                }
                JsonObject obj = json.getAsJsonObject();
                String powerId = obj.has("_power_id") ? obj.get("_power_id").getAsString() : "neoorigins:resource";
                int min = obj.has("min") ? obj.get("min").getAsInt() : 0;
                int max = obj.has("max") ? obj.get("max").getAsInt() : 100;
                int startValue = obj.has("start_value") ? obj.get("start_value").getAsInt() : max;
                int regenRate = obj.has("regen_rate") ? obj.get("regen_rate").getAsInt() : 0;
                int regenInterval = Math.max(1, obj.has("regen_interval") ? obj.get("regen_interval").getAsInt() : 20);
                String t = obj.has("type") ? obj.get("type").getAsString() : "neoorigins:resource";
                // Optional external backing: a registered backing id (e.g.
                // "irons_spellbooks:mana") whose pool the bar reads and writes instead
                // of the internal ResourceState store. Empty/absent = internally stored.
                String backing = obj.has("backing") ? obj.get("backing").getAsString() : "";

                EntityCondition regenCond = ConditionParser.parseField(obj, "regen_condition", t);
                EntityAction minAction = ActionParser.parseField(obj, "min_action", t);
                EntityAction maxAction = ActionParser.parseField(obj, "max_action", t);

                // HUD render
                String label = "Resource";
                int color = 0xFF55AAFF;
                String animated = "";
                int tint = 0;
                int tintEnd = 0;
                boolean hidden = obj.has("hidden") && obj.get("hidden").getAsBoolean();
                boolean alwaysShow = false;
                boolean dynamic = false;
                int textColor = CompatAttachments.ResourceMeta.DEFAULT_TEXT_COLOR;
                boolean textOutline = false;
                boolean inverted = false;
                if (obj.has("hud_render") && obj.get("hud_render").isJsonObject()) {
                    JsonObject hud = obj.getAsJsonObject("hud_render");
                    if (hud.has("label")) label = hud.get("label").getAsString();
                    if (hud.has("color")) {
                        String cs = hud.get("color").getAsString();
                        color = parseColor(powerId, "color", cs);
                    }
                    // Animated FX preset id (client resolves it against bar_fx/ presets);
                    // optional tint multiplies the preset art so one strip can be recoloured.
                    if (hud.has("animated")) animated = hud.get("animated").getAsString();
                    if (hud.has("tint")) tint = parseOptionalColor(powerId, "tint", hud.get("tint").getAsString());
                    // Optional gradient end: the static fill runs from tint at the left edge
                    // of the track to tint_end at the right.
                    if (hud.has("tint_end")) tintEnd = parseOptionalColor(powerId, "tint_end", hud.get("tint_end").getAsString());
                    // should_render decides the bar when it is set: false hides it
                    // (Origins compat), and an explicit true shows it even on a
                    // power whose top-level hidden keeps it out of the origin menu.
                    if (hud.has("should_render")) {
                        hidden = !hud.get("should_render").getAsBoolean();
                    }
                    if (hud.has("text_color")) {
                        textColor = parseTextColor(powerId, hud.get("text_color").getAsString());
                    }
                    if (hud.has("text_outline")) textOutline = hud.get("text_outline").getAsBoolean();
                    // Opt-in: keep the bar on-screen even at full value. By default the
                    // HUD hides a full native bar once spent; a regenerating meter that
                    // sits at max is then invisible, so authors can force it visible.
                    if (hud.has("always_render")) alwaysShow = hud.get("always_render").getAsBoolean();
                    if (hud.has("dynamic")) dynamic = hud.get("dynamic").getAsBoolean();
                    // Apoli semantics: the drawn fill is 1 - fill; the value and visibility are unchanged.
                    if (hud.has("inverted")) inverted = hud.get("inverted").getAsBoolean();
                }

                return DataResult.success(Pair.of(new Config(
                    powerId, min, max, startValue, regenRate, regenInterval,
                    regenCond, minAction, maxAction, label, color, hidden, animated, tint, tintEnd, alwaysShow, dynamic, t, backing,
                    textColor, textOutline, inverted
                ), ops.empty()));
            }

            @Override
            public <T> DataResult<T> encode(Config input, DynamicOps<T> ops, T prefix) {
                return DataResult.success(prefix);
            }
        };

        /** As {@link #parseColor}, but a blank value means "not set" (0), as the schema documents. */
        private static int parseOptionalColor(String powerId, String field, String s) {
            return s.isBlank() ? 0 : parseColor(powerId, field, s);
        }

        /** As {@link #parseColor}, but falls back to the stock text grey (#CCCCCC). */
        private static int parseTextColor(String powerId, String s) {
            Integer c = HexColor.parse(s);
            if (c != null) return c;
            NeoOrigins.LOGGER.warn("[resource] {}: hud_render.text_color \"{}\" is not a 6- or 8-digit hex colour, using #CCCCCC",
                powerId, s);
            return CompatAttachments.ResourceMeta.DEFAULT_TEXT_COLOR;
        }

        /** RRGGBB or AARRGGBB; anything else logs a warning and falls back to #55AAFF. */
        public static int parseColor(String powerId, String field, String s) {
            Integer c = HexColor.parse(s);
            if (c != null) return c;
            NeoOrigins.LOGGER.warn("[resource] {}: hud_render.{} \"{}\" is not a 6- or 8-digit hex colour, using #55AAFF",
                powerId, field, s);
            return 0xFF55AAFF;
        }
    }

    @Override
    public Codec<Config> codec() { return Config.CODEC; }

    private static String storageKey(ServerPlayer player, Config config) {
        return config.powerId();
    }

    @Override
    public void onGranted(ServerPlayer player, Config config) {
        if (ContentTogglesConfig.isResourceBarsDisabled()) return;
        String key = storageKey(player, config);
        registerShared(key, config);
        // A backed bar has no internal store to seed: its value lives in the
        // backing's pool, which is authoritative. Only seed start_value for
        // internally-stored resources.
        if (!ResourceBackingRouter.isBacked(key)) {
            player.getData(CompatAttachments.resourceState()).set(key, config.startValue());
        } else {
            ResourceBackingRouter.onGranted(player, key);
        }
        CompatAttachments.syncResourcesToClient(player);
    }

    @Override
    public void onRevoked(ServerPlayer player, Config config) {
        String key = storageKey(player, config);
        // Meta and backing are keyed by id and shared by every holder; a reload clears them.
        player.getData(CompatAttachments.resourceState()).remove(key);
        CompatAttachments.syncResourcesToClient(player);
        PREV_VALUES.remove(player.getUUID() + ":" + key);
    }

    @Override
    public void onRespawn(ServerPlayer player, Config config) {
        // The attachment was copied from the previous player, including any death action.
        onLogin(player, config);
    }

    @Override
    public void onLogin(ServerPlayer player, Config config) {
        if (ContentTogglesConfig.isResourceBarsDisabled()) return;
        String key = storageKey(player, config);
        registerShared(key, config);
        // Restore resource meta on relog WITHOUT touching a stored value.
        // The base PowerType.onLogin default delegates to onGranted, but
        // onGranted resets the stored resource to config.startValue() — so a
        // returning player's energy/stamina was being wiped back to start on
        // every relog. This override re-registers the meta and re-syncs the
        // client (so the bar renders) while leaving the persisted value in
        // the attachment untouched. GitHub #90.
        // Seed the state attachment if it has no entry for this key. Hits two
        // cases: (a) players granted this power before resource_state shipped,
        // who never had their state seeded by onGranted; (b) a state map that
        // failed to round-trip a particular key. Without a state entry,
        // syncResourcesToClient iterates state.getAll() and skips the bar
        // entirely — symptom is "energy bar disappeared, abilities won't fire
        // because cur=0". GitHub #90 follow-up to f1c492fe.
        // A backed bar has no internal store: skip seeding entirely; its value
        // is read live from the backing's pool by the sync/read paths.
        if (!ResourceBackingRouter.isBacked(key)) {
            var state = player.getData(CompatAttachments.resourceState());
            if (!state.has(key)) {
                state.set(key, config.startValue());
            }
        }
        CompatAttachments.syncResourcesToClient(player);
    }

    /** Meta and backing are keyed by id and shared by every holder; a reload clears them. */
    private static void registerShared(String key, Config config) {
        ResourceBackingRouter.setupBar(key, config.backing(), config.min(), config.max(), config.startValue());
        CompatAttachments.registerResourceMeta(key,
            new CompatAttachments.ResourceMeta(config.min(), config.max(), config.label(), config.color(),
                config.hidden(), -1, -1, null, config.animated(), config.tint(), config.tintEnd(),
                config.alwaysShow(), config.dynamic(), config.textColor(), config.textOutline(),
                com.cyberday1.neoorigins.client.ResourceBarVisibility.NOT_COOLDOWN, config.inverted()));
    }

    /**
     * Re-registers what a reload cleared for every resource this player holds and
     * re-sends the bars. Stored values are left alone.
     */
    public static void restoreAfterReload(ServerPlayer player) {
        if (ContentTogglesConfig.isResourceBarsDisabled()) return;
        for (var holder : ActiveOriginService.allPowers(player)) {
            if (holder.type() instanceof ResourcePower && holder.config() instanceof Config config) {
                registerShared(storageKey(player, config), config);
            }
        }
        CompatAttachments.syncResourcesToClient(player);
    }

    @Override
    public void onTick(ServerPlayer player, Config config) {
        if (ContentTogglesConfig.isResourceBarsDisabled()) return;
        String key = storageKey(player, config);
        boolean backed = ResourceBackingRouter.isBacked(key);
        var state = player.getData(CompatAttachments.resourceState());

        // Regen
        if (config.regenRate() != 0 && player.tickCount % config.regenInterval() == 0) {
            if (config.regenCondition().test(player)) {
                if (backed) {
                    // Additive grant into the backing's pool (the pool clamps the top).
                    ResourceBackingRouter.add(player, key, config.regenRate());
                } else {
                    state.clampedAdd(key, config.regenRate(), config.min(), config.max());
                }
            }
        }

        // Threshold actions — edge-triggered: only fire when the value
        // transitions TO the boundary, not every tick while sitting on it. For a
        // backed bar the current value is the live pool reading.
        int cur = backed
            ? ResourceBackingRouter.read(player, key, config.min())
            : state.get(key, config.startValue());
        // A backed bar's top is the backing's live max, not the declared one.
        int max = backed ? ResourceBackingRouter.maxValue(player, key, config.max()) : config.max();
        String edgeKey = player.getUUID() + ":" + key;
        Integer prev = PREV_VALUES.put(edgeKey, cur);
        if (prev != null) {
            if (cur <= config.min() && prev > config.min()) config.minAction().execute(player);
            if (cur >= max && prev < max) config.maxAction().execute(player);
        }

        if (backed) {
            // A backing's pool changes out from under us (regen, spellcasting), so
            // the internal dirty flag never trips. Push the value on the same
            // 10-tick cadence so the bar tracks the live pool.
            if (player.tickCount % 10 == 0) {
                CompatAttachments.syncResourceValuesToClient(player);
            }
        } else if (state.isDirty() && player.tickCount % 10 == 0) {
            // Sync to client every 10 ticks when dirty — value-only payload; the
            // static display metadata was already pushed by the full sync at
            // grant/login/origin change.
            state.clearDirty();
            CompatAttachments.syncResourceValuesToClient(player);
        }
    }

    // --- Public API for resource_cost deduction ---

    /** Get the current value of a resource by power ID. */
    public static int getValue(ServerPlayer player, String key) {
        // Backed resources read live from their pool (authoritative); fall back
        // to the bar's min (or 0 when unknown) when the backing is unusable.
        if (ResourceBackingRouter.isBacked(key)) {
            var meta = CompatAttachments.getResourceMeta(key);
            return ResourceBackingRouter.read(player, key, meta != null ? meta.min() : 0);
        }
        return player.getData(CompatAttachments.resourceState()).get(key, 0);
    }

    /**
     * True if the player has this resource: a {@code neoorigins:resource} bar, a variable or an
     * Apoli resource. A backed bar keeps no stored value, so it counts when the player holds the
     * power with that id.
     */
    public static boolean has(ServerPlayer player, String key) {
        if (player.getData(CompatAttachments.resourceState()).has(key)) return true;
        return ResourceBackingRouter.isBacked(key) && CompatAttachments.holdsResourcePower(player, key);
    }

    /**
     * Adds {@code delta} (negative to spend) within the bar's min and max, or a variable's declared
     * bounds, as {@code change_resource} does. A backed resource takes the delta through its pool.
     */
    public static void change(ServerPlayer player, String key, int delta) {
        if (!ResourceBackingRouter.add(player, key, delta)) {
            clampedAdd(player.getData(CompatAttachments.resourceState()), key, delta);
        }
        CompatAttachments.syncResourceValuesToClient(player);
    }

    /**
     * Sets the value without clamping, as {@code set_resource} does. A backed resource takes it
     * through its pool, or ignores it with one warning when the pool only takes additive changes.
     */
    public static void set(ServerPlayer player, String key, int value) {
        if (!ResourceBackingRouter.handleAbsoluteSet(player, key, value)) {
            player.getData(CompatAttachments.resourceState()).set(key, value);
        }
        CompatAttachments.syncResourceValuesToClient(player);
    }

    /** Adds {@code delta} to a stored key within its bar's bounds, or its variable's declared bounds and start. */
    public static void clampedAdd(CompatAttachments.ResourceState state, String key, int delta) {
        var meta = CompatAttachments.getResourceMeta(key);
        int lo, hi;
        if (meta != null) {
            lo = meta.min();
            hi = meta.max();
        } else {
            var vd = CompatAttachments.getVariable(key);
            lo = vd != null ? vd.min() : Integer.MIN_VALUE;
            hi = vd != null ? vd.max() : Integer.MAX_VALUE;
            if (vd != null && !state.has(key) && vd.start() != 0) {
                state.set(key, vd.start());
            }
        }
        state.clampedAdd(key, delta, lo, hi);
    }

    public static void clearPlayer(java.util.UUID uuid) {
        String prefix = uuid.toString() + ":";
        PREV_VALUES.keySet().removeIf(k -> k.startsWith(prefix));
    }

    private static int spendingFloor(String key) {
        var meta = CompatAttachments.getResourceMeta(key);
        if (meta != null) return Math.max(0, meta.min());
        var variable = CompatAttachments.getVariable(key);
        return variable == null ? 0 : Math.max(0, variable.min());
    }

    /** Costs use the available balance above the floor, never a clamped partial payment. */
    public static boolean canAfford(ServerPlayer player, String key, int amount) {
        return amount == 0 || (amount > 0 && (long) getValue(player, key) - amount >= spendingFloor(key));
    }

    /** Return an activation reservation without clamping a previously overfilled bar. */
    public static void refund(ServerPlayer player, String key, int amount) {
        if (amount <= 0 || ResourceBackingRouter.add(player, key, amount)) return;
        var state = player.getData(CompatAttachments.resourceState());
        if (state.has(key)) {
            state.set(key, (int) Math.min(Integer.MAX_VALUE, (long) state.get(key, 0) + amount));
        }
    }

    public static boolean deduct(ServerPlayer player, String key, int amount) {
        if (amount <= 0) return amount == 0;
        int floor = spendingFloor(key);
        if (ResourceBackingRouter.isBacked(key)) {
            return ResourceBackingRouter.spend(player, key, amount, floor);
        }
        var state = player.getData(CompatAttachments.resourceState());
        int current = state.get(key, 0);
        if ((long) current - amount < floor) return false;
        state.set(key, current - amount);
        return true;
    }
}
