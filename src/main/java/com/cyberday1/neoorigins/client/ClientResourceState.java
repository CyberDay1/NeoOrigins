package com.cyberday1.neoorigins.client;

import com.cyberday1.neoorigins.network.payload.SyncResourcePayload;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Client-side state for all active resource bars.
 * Updated by {@link SyncResourcePayload} from the server.
 * Read by {@link ResourceHudOverlay} each frame.
 */
public class ClientResourceState {

    public record ResourceEntry(int value, int min, int max, String label, int color,
                                int barIndex, int iconIndex, String spriteLocation,
                                String animated, int tint, int tintEnd, boolean alwaysShow,
                                boolean dynamic, int textColor, boolean textOutline,
                                int cooldownReady, boolean inverted) {
        /** A fill drawn as the value reads, not inverted. */
        public ResourceEntry(int value, int min, int max, String label, int color,
                             int barIndex, int iconIndex, String spriteLocation,
                             String animated, int tint, int tintEnd, boolean alwaysShow,
                             boolean dynamic, int textColor, boolean textOutline, int cooldownReady) {
            this(value, min, max, label, color, barIndex, iconIndex, spriteLocation,
                animated, tint, tintEnd, alwaysShow, dynamic, textColor, textOutline, cooldownReady, false);
        }

        /** A resource bar, not a cooldown bar. */
        public ResourceEntry(int value, int min, int max, String label, int color,
                             int barIndex, int iconIndex, String spriteLocation,
                             String animated, int tint, int tintEnd, boolean alwaysShow,
                             boolean dynamic, int textColor, boolean textOutline) {
            this(value, min, max, label, color, barIndex, iconIndex, spriteLocation,
                animated, tint, tintEnd, alwaysShow, dynamic, textColor, textOutline,
                ResourceBarVisibility.NOT_COOLDOWN);
        }

        public float fraction() {
            int range = max - min;
            if (range <= 0) return 1.0f;
            return Math.max(0, Math.min(1, (float)(value - min) / range));
        }

        /** The fill drawn: {@link #fraction()}, flipped for hud_render.inverted (Apoli). */
        public float drawnFraction() {
            return inverted ? 1.0f - fraction() : fraction();
        }
    }

    // Iteration order is the stacking order; value-only updates keep each key's place.
    private static final Map<String, ResourceEntry> resources = new LinkedHashMap<>();

    /**
     * The stacking order: static bars, then {@code dynamic} ones on top, each
     * group by ascending key (the power id); slot 0, nearest the hotbar, is the
     * lowest static id. Flags come from the payload, not the cleared store.
     */
    // hub: neoorigins/resource-bar-first-spend.md
    static List<String> stackingOrder(Map<String, SyncResourcePayload.Entry> incoming) {
        List<String> ordered = new ArrayList<>(incoming.keySet());
        ordered.sort((a, b) -> {
            boolean da = incoming.get(a).dynamic();
            boolean db = incoming.get(b).dynamic();
            if (da != db) return da ? 1 : -1;
            return a.compareTo(b);
        });
        return ordered;
    }

    private static final Map<String, ResourceEntry> editorPreviews = new LinkedHashMap<>();

    public static void apply(Map<String, SyncResourcePayload.Entry> incoming) {
        // A new full sync replaces the whole roster, even when the server
        // sends no optional previews (all visible, revoked, or older server).
        editorPreviews.clear();
        resources.clear();
        // A full sync may bring new sprite_locations (or follow a resource-pack
        // reload) — re-check texture presence next render.
        ResourceHudOverlay.clearSheetCache();
        for (String key : stackingOrder(incoming)) {
            ResourceEntry entry = fromSync(incoming.get(key));
            resources.put(key, entry);
            ResourceBarVisibility.observe(key, entry.fraction());
        }
    }

    /**
     * Apply a value-only update onto existing entries. Metadata is kept from
     * the last full sync. Unknown keys are ignored — entry creation always
     * arrives via a full {@link #apply(Map)} (login/grant/origin-change/reload),
     * so an unknown key here is just a packet-ordering edge.
     */
    public static void applyValues(Map<String, Integer> incoming) {
        applyValues(incoming, java.util.Map.of());
    }

    /**
     * Apply a value-only update, with optional per-key dynamic {@code max}
     * overrides. For an externally-backed bar (e.g. {@code irons_spellbooks:mana})
     * the max is Iron's live max-mana attribute and can change between full syncs,
     * so the periodic value sync carries it here and we re-scale the entry against
     * it live. A key absent from {@code maxes} keeps its last-known max (the normal
     * case for internally-stored bars).
     */
    public static void applyValues(Map<String, Integer> incoming, Map<String, Integer> maxes) {
        for (var e : incoming.entrySet()) {
            ResourceEntry old = resources.get(e.getKey());
            if (old == null) continue;
            Integer dynMax = maxes.get(e.getKey());
            int max = dynMax != null ? dynMax : old.max();
            ResourceEntry entry = new ResourceEntry(e.getValue(), old.min(), max, old.label(),
                old.color(), old.barIndex(), old.iconIndex(), old.spriteLocation(), old.animated(), old.tint(), old.tintEnd(), old.alwaysShow(), old.dynamic(),
                old.textColor(), old.textOutline(), old.cooldownReady(), old.inverted());
            resources.put(e.getKey(), entry);
            ResourceBarVisibility.observe(e.getKey(), entry.fraction());
        }
    }

    public static Map<String, ResourceEntry> getResources() {
        return Collections.unmodifiableMap(resources);
    }

    private static ResourceEntry fromSync(SyncResourcePayload.Entry v) {
        return new ResourceEntry(v.value(), v.min(), v.max(), v.label(), v.color(),
            v.barIndex(), v.iconIndex(), v.spriteLocation(), v.animated(), v.tint(), v.tintEnd(), v.alwaysShow(), v.dynamic(),
            v.textColor(), v.textOutline(), v.cooldownReady(), v.inverted());
    }

    public static void applyEditorPreviews(Map<String, SyncResourcePayload.Entry> incoming) {
        editorPreviews.clear();
        for (String key : stackingOrder(incoming)) {
            // A sample is never a spend, nor can it override a live entry.
            if (!resources.containsKey(key)) editorPreviews.put(key, fromSync(incoming.get(key)));
        }
    }

    static boolean hasEditorResources() {
        return !resources.isEmpty() || !editorPreviews.isEmpty();
    }

    static Map<String, ResourceEntry> editorResources() {
        if (editorPreviews.isEmpty()) return getResources();
        var bars = new LinkedHashMap<>(resources);
        bars.putAll(editorPreviews);
        return bars;
    }

    static boolean isEditorPreview(String key) {
        return editorPreviews.containsKey(key);
    }

    public static void clear() {
        editorPreviews.clear();
        resources.clear();
        // Session boundary (handleSyncOrigins runs this on each join), so an
        // unspent bar is advertised again rather than staying hidden forever.
        ResourceBarVisibility.reset();
    }
}
