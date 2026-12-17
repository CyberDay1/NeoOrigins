package com.cyberday1.neoorigins.client;

import com.google.gson.JsonElement;
import com.cyberday1.neoorigins.client.ResourceBarStacking.Bar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bottom-to-top stacks. Only the first ID owns a position, even while absent or hidden. */
final class ResourceBarLinks {
    private final Map<String, List<String>> byBar = new LinkedHashMap<>();

    List<String> members(String id) {
        return byBar.getOrDefault(id, List.of());
    }

    String base(String id) {
        List<String> stack = byBar.get(id);
        return stack == null ? id : stack.getFirst();
    }

    List<List<String>> stacks() {
        return byBar.entrySet().stream().filter(e -> e.getKey().equals(e.getValue().getFirst()))
            .map(Map.Entry::getValue).toList();
    }

    private void add(List<String> ids) {
        if (ids.size() < 2) return;
        var stack = List.copyOf(ids);
        for (String id : stack) byBar.put(id, stack);
    }

    void link(String lower, String upper) {
        if (base(lower).equals(base(upper))) return;
        List<String> joined = new ArrayList<>(byBar.getOrDefault(lower, List.of(lower)));
        joined.addAll(byBar.getOrDefault(upper, List.of(upper)));
        add(joined);
    }

    void unlink(String id) {
        List<String> remaining = new ArrayList<>(members(id));
        remaining.forEach(byBar::remove);
        remaining.remove(id);
        add(remaining);
    }

    /** Ignore a malformed or overlapping group without dropping other layout settings. */
    static ResourceBarLinks decode(JsonElement json) {
        ResourceBarLinks links = new ResourceBarLinks();
        if (json == null || !json.isJsonArray()) return links;
        for (var row : json.getAsJsonArray()) {
            if (!row.isJsonArray()) continue;
            List<String> ids = new ArrayList<>();
            var seen = new HashSet<String>();
            for (var item : row.getAsJsonArray()) {
                if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) break;
                String id = item.getAsString();
                if (id.isBlank() || id.equals(CooldownHudOverlay.POSITION_KEY)
                    || id.startsWith(CooldownClusterLayout.SLOT_KEY_PREFIX)
                    || links.byBar.containsKey(id) || !seen.add(id)) break;
                ids.add(id);
            }
            if (ids.size() == row.getAsJsonArray().size()) links.add(ids);
        }
        return links;
    }

    /**
     * An unpinned group moves with the default stack as a contiguous run. Pinned
     * groups use the same spacing and visibility rules around their own anchors.
     * A synced subset never changes the saved order or drops absent members.
     */
    int[] offsets(List<Bar> bars, boolean editor, int height) {
        if (byBar.isEmpty()) return measure(bars, editor);
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < bars.size(); i++) index.put(bars.get(i).key(), i);
        int[] out = new int[bars.size()];
        Arrays.fill(out, ResourceBarStacking.NO_SLOT);
        List<Bar> automatic = new ArrayList<>();
        var visited = new HashSet<String>();
        for (Bar bar : bars) {
            List<String> stack = byBar.get(bar.key());
            if (stack == null) {
                automatic.add(bar);
                continue;
            }
            String base = stack.getFirst();
            if (!visited.add(base)) continue;
            var pin = ResourceHudPositions.get(base);
            List<Bar> run = pin == null ? automatic : new ArrayList<>();
            for (String id : stack) {
                Integer i = index.get(id);
                if (i == null) continue;
                Bar member = bars.get(i);
                run.add(member.hasSavedPosition()
                    ? new Bar(id, member.drawn(), false, member.box(), member.label(), member.readout(), member.scale())
                    : member);
            }
            if (pin != null) {
                int[] offsets = pinnedOffsets(run, editor, Math.round(pin.yPct() * height), height);
                for (int i = 0; i < run.size(); i++) {
                    if (run.get(i).drawn() || editor) out[index.get(run.get(i).key())] = offsets[i];
                }
            }
        }
        int[] defaults = measure(automatic, editor);
        for (int i = 0; i < automatic.size(); i++) out[index.get(automatic.get(i).key())] = defaults[i];
        return out;
    }

    /** Keep the visible stack on screen without letting the editor's hidden previews move it. */
    private static int[] pinnedOffsets(List<Bar> run, boolean editor, int y, int height) {
        int[] offsets = measure(run, editor);
        int top = 0, bottom = 0;
        Bar lowest = null;
        for (int i = 0; i < run.size(); i++) {
            Bar bar = run.get(i);
            if (!bar.drawn()) continue;
            if (lowest == null) lowest = bar;
            top = Math.max(top, offsets[i] + bar.scaledTop());
            bottom = Math.max(bottom, bar.scaledBottom() - offsets[i]);
        }
        if (editor && lowest == null) {
            // No visible anchor. Keep the entire preview in order, even at an edge.
            top = offsets[run.size() - 1] + run.getLast().scaledTop();
            bottom = run.getFirst().scaledBottom();
        }
        int anchor = Math.min(height - bottom, Math.max(top, y));
        int below = 0;
        for (int i = 0; i < run.size(); i++) {
            Bar bar = run.get(i);
            // Near the top edge, park dim bars below the visible ones instead.
            if (editor && !bar.drawn() && anchor - offsets[i] < bar.scaledTop()) {
                below += lowest == null ? bar.scaledTop() : ResourceBarStacking.stride(bar, lowest);
                offsets[i] = -below;
                lowest = bar;
            }
            offsets[i] += y - anchor;
        }
        return offsets;
    }

    private static int[] measure(List<Bar> bars, boolean editor) {
        return editor ? ResourceBarStacking.editorOffsets(bars) : ResourceBarStacking.stackOffsets(bars);
    }
}
