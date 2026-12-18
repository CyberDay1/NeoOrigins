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
    static final int AUTO = -1;
    static final int MAX_GAP = 32;
    private final Map<String, List<String>> byBar = new LinkedHashMap<>();
    private final Map<String, Integer> gaps = new LinkedHashMap<>();

    /** GUI pixels between the scaled box/text bounds. Absent means the original automatic stride. */
    int gap(String id) {
        return gaps.getOrDefault(base(id), AUTO);
    }

    void setGap(String id, int pixels) {
        if (!byBar.containsKey(id)) return;
        if (pixels == AUTO) gaps.remove(base(id));
        else if (pixels >= 0 && pixels <= MAX_GAP) gaps.put(base(id), pixels);
    }

    Map<String, Integer> gaps() {
        return Map.copyOf(gaps);
    }

    private int stride(Bar lower, Bar upper) {
        var stack = byBar.get(lower.key());
        if (stack != null && stack == byBar.get(upper.key())) {
            int gap = gaps.getOrDefault(stack.getFirst(), AUTO);
            if (gap != AUTO) return lower.scaledTop() + upper.scaledBottom() + gap;
        }
        return ResourceBarStacking.stride(lower, upper);
    }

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
        // Keep the lower stack's spacing. A single new base inherits the existing stack's.
        int gap = byBar.containsKey(lower) ? gap(lower) : gap(upper);
        gaps.remove(base(upper));
        add(joined);
        setGap(lower, gap);
    }

    void unlink(String id) {
        List<String> remaining = new ArrayList<>(members(id));
        if (remaining.isEmpty()) return;
        int gap = gap(id);
        gaps.remove(base(id));
        remaining.forEach(byBar::remove);
        remaining.remove(id);
        add(remaining);
        if (remaining.size() >= 2) setGap(remaining.getFirst(), gap);
    }

    /** Ignore a malformed or overlapping group without dropping other layout settings. */
    static ResourceBarLinks decode(JsonElement json) {
        return decode(json, null);
    }

    static ResourceBarLinks decode(JsonElement json, JsonElement savedGaps) {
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
        if (savedGaps != null && savedGaps.isJsonObject()) {
            for (var entry : savedGaps.getAsJsonObject().entrySet()) {
                String id = entry.getKey();
                var value = entry.getValue();
                if (!id.equals(links.base(id)) || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) continue;
                double gap = value.getAsDouble();
                if (gap == (int) gap) links.setGap(id, (int) gap);
            }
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
                // Reserve the saved slot of a dim member only while editing. The
                // widget keeps its real draw flag for dimming and hit testing.
                run.add(member.hasSavedPosition() || (editor && !member.drawn())
                    ? new Bar(id, editor || member.drawn(), false, member.box(), member.label(), member.readout(), member.scale())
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

    /** Clamp the whole run together so a dim preview never swaps ends at a screen edge. */
    private int[] pinnedOffsets(List<Bar> run, boolean editor, int y, int height) {
        int[] offsets = measure(run, editor);
        int top = 0, bottom = 0;
        for (int i = 0; i < run.size(); i++) {
            Bar bar = run.get(i);
            if (!bar.drawn()) continue;
            top = Math.max(top, offsets[i] + bar.scaledTop());
            bottom = Math.max(bottom, bar.scaledBottom() - offsets[i]);
        }
        int anchor = Math.min(height - bottom, Math.max(top, y));
        for (int i = 0; i < run.size(); i++) offsets[i] += y - anchor;
        return offsets;
    }

    private int[] measure(List<Bar> bars, boolean editor) {
        if (gaps.isEmpty()) return editor ? ResourceBarStacking.editorOffsets(bars) : ResourceBarStacking.stackOffsets(bars);
        return editor ? ResourceBarStacking.editorOffsets(bars, this::stride) : ResourceBarStacking.stackOffsets(bars, this::stride);
    }
}
