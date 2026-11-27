package com.cyberday1.neoorigins.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.cyberday1.neoorigins.NeoOrigins;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Client-side persistent storage for HUD layout: resource bar / ability
 * cluster positions plus the cluster's orientation, scale and split mode.
 * Positions are stored as screen-percentage (0.0–1.0) so they survive
 * resolution changes. Saved to {@code config/neoorigins/hud.json}.
 *
 * <p>File format (v2):
 * <pre>{@code
 * {
 *   "split_cooldown": false,
 *   "positions": {
 *     "<id>": { "xPct": 0.5, "yPct": 0.9, "scale": 1.0, "vertical": false }
 *   },
 *   "bar_scales": { "<resource id>": 1.5 }
 * }
 * }</pre>
 * {@code scale} (0.5–2.0, default 1.0) and {@code vertical} (cluster
 * orientation, default false = horizontal) only carry meaning on the ability
 * cluster / split ability slots; resource bars ignore them. A bar's size lives in
 * {@code bar_scales} instead, which leaves out bars at 1.0 and is omitted when
 * empty. The legacy v1 format (a bare {@code id → {xPct,yPct}} map) is still
 * read transparently.
 */
public final class ResourceHudPositions {

    /** Lower/upper bounds for bar / cluster scale. */
    public static final float MIN_SCALE = HudScaleStep.MIN;
    public static final float MAX_SCALE = HudScaleStep.MAX;

    public record Pos(float xPct, float yPct, float scale, boolean vertical) {

        /** Back-compat ctor for plain position-only callers (scale 1, horizontal). */
        public Pos(float xPct, float yPct) {
            this(xPct, yPct, 1.0f, false);
        }

        /**
         * Effective scale: Gson leaves {@code scale} at 0 when the field is
         * missing (legacy files), so anything out of range collapses to 1.
         */
        public float effScale() {
            return (scale >= MIN_SCALE && scale <= MAX_SCALE) ? scale : 1.0f;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FMLPaths.CONFIGDIR.get().resolve("neoorigins").resolve("hud.json");
    private static final Type MAP_TYPE = new TypeToken<Map<String, Pos>>() {}.getType();

    private static final Type SCALE_MAP_TYPE = new TypeToken<Map<String, Float>>() {}.getType();

    private static Map<String, Pos> positions = new HashMap<>();
    private static Map<String, Float> barScales = new HashMap<>();
    private static boolean splitCooldown = false;
    private static boolean loaded = false;

    public static Pos get(String resourceId) {
        ensureLoaded();
        return positions.get(resourceId);
    }

    public static void set(String resourceId, float xPct, float yPct) {
        ensureLoaded();
        Pos prev = positions.get(resourceId);
        positions.put(resourceId, new Pos(xPct, yPct,
            prev != null ? prev.scale() : 1.0f,
            prev != null && prev.vertical()));
    }

    /** Full-field setter used by the HUD editor (position + scale + orientation). */
    public static void set(String resourceId, Pos pos) {
        ensureLoaded();
        positions.put(resourceId, pos);
    }

    /** Stored scale for a resource bar id, 1.0 when unset or out of range. */
    public static float getBarScale(String resourceId) {
        ensureLoaded();
        return barScale(barScales, resourceId);
    }

    /**
     * Sets a resource bar's scale. Kept apart from {@link #positions}: an entry
     * there means "saved position", so a scale alone must not pin the bar.
     */
    public static void setBarScale(String resourceId, float scale) {
        ensureLoaded();
        putBarScale(barScales, resourceId, scale);
    }

    static float barScale(Map<String, Float> scales, String resourceId) {
        Float s = scales.get(resourceId);
        return s != null && s >= MIN_SCALE && s <= MAX_SCALE ? s : 1.0f;
    }

    static void putBarScale(Map<String, Float> scales, String resourceId, float scale) {
        float clamped = Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale));
        if (clamped == 1.0f) scales.remove(resourceId);
        else scales.put(resourceId, clamped);
    }

    public static void remove(String resourceId) {
        ensureLoaded();
        positions.remove(resourceId);
    }

    /** Drops every stored entry whose id starts with {@code prefix} (split-slot reset). */
    public static void removeByPrefix(String prefix) {
        ensureLoaded();
        positions.keySet().removeIf(k -> k.startsWith(prefix));
    }

    /** True when each ability slot is its own independently placed HUD element. */
    public static boolean isSplitCooldown() {
        ensureLoaded();
        return splitCooldown;
    }

    public static void setSplitCooldown(boolean split) {
        ensureLoaded();
        splitCooldown = split;
    }

    public static void save() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (Writer w = Files.newBufferedWriter(CONFIG_PATH)) {
                GSON.toJson(encode(new Layout(splitCooldown, positions, barScales)), w);
            }
        } catch (IOException e) {
            NeoOrigins.LOGGER.warn("Failed to save HUD positions: {}", e.getMessage());
        }
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(CONFIG_PATH)) return;
        try (Reader r = Files.newBufferedReader(CONFIG_PATH)) {
            Layout layout = decode(JsonParser.parseReader(r));
            if (layout == null) return;
            splitCooldown = layout.splitCooldown();
            positions = layout.positions();
            barScales = layout.barScales();
        } catch (Exception e) {
            NeoOrigins.LOGGER.warn("Failed to load HUD positions: {}", e.getMessage());
        }
    }

    /** Everything {@code hud.json} holds. */
    record Layout(boolean splitCooldown, Map<String, Pos> positions, Map<String, Float> barScales) {}

    static JsonObject encode(Layout layout) {
        JsonObject root = new JsonObject();
        root.addProperty("split_cooldown", layout.splitCooldown());
        root.add("positions", GSON.toJsonTree(layout.positions(), MAP_TYPE));
        if (!layout.barScales().isEmpty()) root.add("bar_scales", GSON.toJsonTree(layout.barScales(), SCALE_MAP_TYPE));
        return root;
    }

    /** The layout in {@code root}, or null if it is not a JSON object. */
    static Layout decode(JsonElement root) {
        if (root == null || !root.isJsonObject()) return null;
        JsonObject obj = root.getAsJsonObject();
        boolean split = false;
        Map<String, Pos> read;
        Map<String, Float> scales = null;
        if (obj.has("positions")) {
            // v2 — wrapper object with layout flags.
            split = obj.has("split_cooldown") && obj.get("split_cooldown").getAsBoolean();
            read = GSON.fromJson(obj.get("positions"), MAP_TYPE);
            if (obj.has("bar_scales")) scales = GSON.fromJson(obj.get("bar_scales"), SCALE_MAP_TYPE);
        } else {
            // legacy v1 — the whole file is the position map.
            read = GSON.fromJson(obj, MAP_TYPE);
        }
        return new Layout(split,
            read != null ? new HashMap<>(read) : new HashMap<>(),
            scales != null ? new HashMap<>(scales) : new HashMap<>());
    }

    private ResourceHudPositions() {}
}
