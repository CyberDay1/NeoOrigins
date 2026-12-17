package com.cyberday1.neoorigins.compat;

import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One apply cycle. Translation attempts are provisional until both power loaders finish. */
final class CompatReport {
    private final Set<ResourceLocation> translated = new HashSet<>();
    private final Map<ResourceLocation, String> declined = new HashMap<>();
    private final Map<ResourceLocation, String> failed = new HashMap<>();
    private final Map<ResourceLocation, String> gated = new HashMap<>();
    private final Set<ResourceLocation> missing = new HashSet<>();
    private final List<String> notes = new ArrayList<>();
    private int hidden;

    void pass(ResourceLocation id) { translated.add(id); }
    void skip(ResourceLocation id, String why) { declined.put(id, why); }
    void fail(ResourceLocation id, String why) { failed.put(id, why); }
    void gated(ResourceLocation id, String mods) { gated.put(id, mods); }
    void note(String text) { notes.add(text); }
    void hidden(ResourceLocation origin) {
        hidden++;
        note("[HIDDEN] " + origin + " below the configured minimum power ratio");
    }

    void reference(ResourceLocation origin, ResourceLocation id) {
        if (gated.containsKey(id)) return;
        missing.add(id);
        note("[MISSING] " + origin + " -> " + id);
    }

    record Snapshot(String summary, List<String> lines, Map<ResourceLocation, String> outcomes) {}

    Snapshot finish(Set<ResourceLocation> loaded,
                    Map<ResourceLocation, List<ResourceLocation>> expansions) {
        int success = 0, recovered = 0, broken = 0, optional = 0;
        Map<ResourceLocation, String> outcomes = new HashMap<>();
        Set<ResourceLocation> attempted = new HashSet<>(translated);
        attempted.addAll(declined.keySet());
        attempted.addAll(failed.keySet());
        attempted.addAll(gated.keySet());
        for (ResourceLocation id : attempted) {
            var children = expansions.get(id);
            if (loaded.contains(id) || (children != null && !children.isEmpty() && loaded.containsAll(children))) {
                if (translated.contains(id)) {
                    success++;
                    outcomes.put(id, "translated and registered");
                }
                if (declined.containsKey(id) || failed.containsKey(id)) {
                    recovered++;
                    outcomes.put(id, "registered after fallback");
                    note("[LOADED AFTER FALLBACK] " + id);
                }
            } else if (gated.containsKey(id)) {
                optional++;
                outcomes.put(id, "skipped, requires " + gated.get(id));
                note("[REQUIRED MODS ABSENT] " + id + " requires " + gated.get(id));
            } else {
                broken++;
                String reason = failed.getOrDefault(id, declined.getOrDefault(id, "translated but never registered"));
                outcomes.put(id, "unloaded, " + reason);
                note("[UNLOADED] " + id + " " + reason);
            }
        }
        notes.sort(String::compareTo);
        String summary = loaded.size() + " powers loaded, " + success + " translated, " + recovered
            + " loaded after fallback, " + broken + " unloaded, " + optional + " gated by mods, "
            + missing.size() + " distinct missing references, " + hidden + " hidden origins";
        return new Snapshot(summary, List.copyOf(notes), Map.copyOf(outcomes));
    }
}
