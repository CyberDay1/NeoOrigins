package com.cyberday1.neoorigins.screen;

import com.cyberday1.neoorigins.screen.model.OriginListEntry;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Display-only folds. Never change the eligible origins, selection or Random pool. */
final class OriginListSections {
    private final Set<String> collapsed = new HashSet<>();
    private final Set<String> collapsedMatches = new HashSet<>();
    private String query = "";

    private Set<String> active() {
        return query.isEmpty() ? collapsed : collapsedMatches;
    }

    boolean collapsed(String namespace) {
        return active().contains(namespace);
    }

    void toggle(String namespace) {
        var folds = active();
        if (!folds.add(namespace)) folds.remove(namespace);
    }

    void reset() {
        collapsed.clear();
        collapsedMatches.clear();
    }

    void filter(List<OriginListEntry> rows, String search, List<OriginListEntry> result) {
        String lower = search.toLowerCase(Locale.ROOT);
        // Reveal matches inside closed groups without changing the browsing layout.
        if (!query.equals(lower)) collapsedMatches.clear();
        query = lower;
        result.clear();
        if (query.isEmpty() && collapsed.isEmpty()) {
            result.addAll(rows);
            return;
        }

        OriginListEntry pending = null;
        boolean hidden = false;
        for (OriginListEntry row : rows) {
            if (row.isSectionHeader()) {
                pending = row;
                hidden = collapsed(row.namespace());
            } else if (query.isEmpty() || row.displayName().toLowerCase(Locale.ROOT).contains(query)) {
                // A group with no search matches has no header. Flat sorts have
                // no headers at all, so previous namespace folds never apply.
                if (pending != null) {
                    result.add(pending);
                    pending = null;
                }
                if (!hidden) result.add(row);
            }
        }
    }
}
