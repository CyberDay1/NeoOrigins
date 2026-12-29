package com.cyberday1.neoorigins.screen;

import com.cyberday1.neoorigins.api.origin.Impact;
import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.api.origin.OriginLayer;
import com.cyberday1.neoorigins.client.ClientOriginClaims;
import com.cyberday1.neoorigins.client.ClientOriginState;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.network.payload.ChooseOriginPayload;
import com.cyberday1.neoorigins.screen.model.OriginListEntry;
import com.cyberday1.neoorigins.service.RandomOriginPool;
import com.cyberday1.neoorigins.service.OriginLayerChoices;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/**
 * Stateful selection logic for the origin selection screen.
 * No Minecraft rendering imports — pure data logic.
 */
public class OriginSelectionPresenter {

    /**
     * Sort modes for the origin list. The default {@link #MANUAL} honours the
     * author-set {@code order} field on each origin (ascending), so packs get
     * the exact ordering they declared at create time; ties fall back to
     * alphabetical for a stable result. {@link #CLASS} preserves the older
     * namespace-grouped layout (origins from the same mod / pack stay together,
     * alphabetical within each group).
     */
    public enum SortMode {
        MANUAL,      // author-set `order` field ascending, alpha tie-break, no headers
        NAME_ASC,    // flat alphabetical, no headers
        NAME_DESC,   // flat reverse-alphabetical, no headers
        CLASS,       // grouped by namespace ("class" / mod), alpha within
        IMPACT_ASC   // ascending by impact (none → low → medium → high), no headers
    }

    private List<OriginLayer> pendingLayers  = List.of();
    private int currentLayerIndex            = 0;
    private boolean confirmedFinalChoice;
    private ResourceLocation selectedOriginId      = null;
    private int listScrollOffset             = 0;
    private String searchText                = "";
    private boolean forceReselect            = false;
    private List<ResourceLocation> scopedLayerIds = java.util.List.of();
    private SortMode sortMode                = SortMode.MANUAL;

    private final OriginListSections sections = new OriginListSections();
    private final List<OriginListEntry> allRows      = new ArrayList<>();
    private final List<OriginListEntry> filteredRows = new ArrayList<>();
    private final List<ResourceLocation>      allOriginIds = new ArrayList<>();

    /** Set the forceReselect flag before calling init(). */
    public void setForceReselect(boolean forceReselect) {
        this.forceReselect = forceReselect;
    }

    /**
     * Restrict the picker to an author-specified allowlist of layer ids before
     * calling init(). When non-empty the walk shows exactly these
     * layers regardless of whether they're already filled — a scoped picker can
     * re-show a filled layer. Empty (the default) = unscoped.
     */
    public void setScopedLayers(List<ResourceLocation> ids) {
        this.scopedLayerIds = ids == null ? java.util.List.of() : List.copyOf(ids);
    }

    /**
     * Query pending layers. Call on every screen init (e.g. after resize).
     * Does NOT reset currentLayerIndex so mid-selection state survives resize.
     * Returns false if there are no pending layers (screen should close).
     * When forceReselect is true, includes all layers (not just unfilled ones).
     */
    public boolean init() {
        if (!scopedLayerIds.isEmpty()) {
            // An explicit /gui may target a normally hidden layer.
            // Imported /origin gui commands can still name the old layer.
            Set<ResourceLocation> allow = new HashSet<>();
            for (var id : scopedLayerIds) allow.add(LayerDataManager.canonicalLayerId(id));
            pendingLayers = LayerDataManager.INSTANCE.getSortedLayers().stream()
                .filter(l -> forceReselect || !l.hidden())
                .filter(l -> allow.contains(l.id()))
                .toList();
        } else if (forceReselect) {
            pendingLayers = LayerDataManager.INSTANCE.getSortedLayers().stream()
                .filter(l -> !l.hidden())
                .toList();
        } else {
            pendingLayers = LayerDataManager.INSTANCE.getSortedLayers().stream()
                .filter(l -> !l.hidden())
                .filter(l -> !ClientOriginState.getOrigins().containsKey(l.id()))
                .toList();
        }
        skipEmptyLayers();
        return !pendingLayers.isEmpty() && currentLayerIndex < pendingLayers.size();
    }

    /** Rebuild the current layer, keeping a valid selection in view. */
    public void buildRows() {
        allRows.clear();
        allOriginIds.clear();
        listScrollOffset = 0;
        searchText       = "";

        OriginLayer layer = currentLayer();

        var choices = ClientOriginState.getOrigins();
        var rawIds = OriginLayerChoices.offered(layer, choices, ClientOriginState::isUnlocked);

        switch (sortMode) {
            case MANUAL     -> buildRowsFlatByManualOrder(rawIds);
            case CLASS      -> buildRowsGroupedByNamespace(rawIds);
            case NAME_ASC   -> buildRowsFlatByName(rawIds, false);
            case NAME_DESC  -> buildRowsFlatByName(rawIds, true);
            case IMPACT_ASC -> buildRowsFlatByImpact(rawIds);
        }

        applySearch();

        // The orb and /gui re-open filled layers. Start on the player's own
        // choice, but never re-insert a removed, disabled or unavailable origin.
        // On sort or resize, the player's in-progress selection takes precedence.
        if (selectedOriginId == null || !allOriginIds.contains(selectedOriginId)) {
            ResourceLocation held = choices.get(layer.id());
            selectedOriginId = allOriginIds.contains(held) ? held : null;
        }
        if (selectedOriginId != null) {
            // The list includes pack headings. Grid and carousel use only cards.
            for (int i = 0; i < filteredRows.size(); i++) {
                if (selectedOriginId.equals(filteredRows.get(i).id())) {
                    listScrollOffset = i;
                    break;
                }
            }
        }
    }

    private void buildRowsGroupedByNamespace(List<ResourceLocation> rawIds) {
        Map<String, List<ResourceLocation>> byNamespace = new LinkedHashMap<>();
        for (ResourceLocation id : rawIds)
            byNamespace.computeIfAbsent(id.getNamespace(), k -> new ArrayList<>()).add(id);

        List<String> namespaces = new ArrayList<>(byNamespace.keySet());
        namespaces.sort((a, b) -> {
            if ("neoorigins".equals(a)) return -1;
            if ("neoorigins".equals(b)) return 1;
            return getModName(a).compareToIgnoreCase(getModName(b));
        });

        for (String ns : namespaces) {
            allRows.add(OriginListEntry.header(ns, getModName(ns)));
            List<ResourceLocation> nsIds = byNamespace.get(ns);
            // Pin neutral defaults (Human for primary layer, Nitwit for class) to
            // the top of their namespace so new players see the "no extra power"
            // option first — otherwise alphabetical ordering buries it.
            nsIds.sort((a, b) -> {
                int pa = defaultPinRank(a);
                int pb = defaultPinRank(b);
                if (pa != pb) return Integer.compare(pa, pb);
                return getOriginDisplayName(a).compareToIgnoreCase(getOriginDisplayName(b));
            });
            for (ResourceLocation id : nsIds) {
                allRows.add(OriginListEntry.origin(id, getOriginDisplayName(id), ns));
                allOriginIds.add(id);
            }
        }
    }

    private void buildRowsFlatByName(List<ResourceLocation> rawIds, boolean reverse) {
        List<ResourceLocation> sorted = new ArrayList<>(rawIds);
        Comparator<ResourceLocation> byName =
            (a, b) -> getOriginDisplayName(a).compareToIgnoreCase(getOriginDisplayName(b));
        sorted.sort(reverse ? byName.reversed() : byName);
        for (ResourceLocation id : sorted) {
            allRows.add(OriginListEntry.origin(id, getOriginDisplayName(id), id.getNamespace()));
            allOriginIds.add(id);
        }
    }

    private void buildRowsFlatByManualOrder(List<ResourceLocation> rawIds) {
        List<ResourceLocation> sorted = new ArrayList<>(rawIds);
        // Author-declared `order` field, ascending. This is the create-time
        // ordering a pack sets on each origin (default 0). Equal orders — the
        // common case for packs that never bothered setting it — fall back to
        // alphabetical so the result is stable and predictable rather than
        // dependent on datapack scan order.
        sorted.sort((a, b) -> {
            int oa = orderRank(a);
            int ob = orderRank(b);
            if (oa != ob) return Integer.compare(oa, ob);
            return getOriginDisplayName(a).compareToIgnoreCase(getOriginDisplayName(b));
        });
        for (ResourceLocation id : sorted) {
            allRows.add(OriginListEntry.origin(id, getOriginDisplayName(id), id.getNamespace()));
            allOriginIds.add(id);
        }
    }

    private static int orderRank(ResourceLocation id) {
        Origin o = OriginDataManager.INSTANCE.getOrigin(id);
        // Missing origins sort to the end (consistent with impactRank) so a
        // corrupt entry never leads the list.
        return o == null ? Integer.MAX_VALUE : o.order();
    }

    private void buildRowsFlatByImpact(List<ResourceLocation> rawIds) {
        List<ResourceLocation> sorted = new ArrayList<>(rawIds);
        // Ascending: NONE (0) → LOW (1) → MEDIUM (2) → HIGH (3). Missing /
        // unresolvable origins sort to the end so corrupt entries don't lead
        // the list. Tie-break alphabetically for a stable, predictable order.
        sorted.sort((a, b) -> {
            int ia = impactRank(a);
            int ib = impactRank(b);
            if (ia != ib) return Integer.compare(ia, ib);
            return getOriginDisplayName(a).compareToIgnoreCase(getOriginDisplayName(b));
        });
        for (ResourceLocation id : sorted) {
            allRows.add(OriginListEntry.origin(id, getOriginDisplayName(id), id.getNamespace()));
            allOriginIds.add(id);
        }
    }

    private static int impactRank(ResourceLocation id) {
        Origin o = OriginDataManager.INSTANCE.getOrigin(id);
        if (o == null) return Integer.MAX_VALUE;
        Impact imp = o.impact();
        return imp == null ? Integer.MAX_VALUE : imp.ordinal();
    }

    public void applySearch() {
        sections.filter(allRows, searchText, filteredRows);
    }

    boolean sectionCollapsed(String namespace) {
        return sections.collapsed(namespace);
    }

    void toggleSection(String namespace) {
        sections.toggle(namespace);
        applySearch();
    }

    /** Update search text and rebuild filtered list. Returns true if the filter changed. */
    public boolean setSearch(String text) {
        if (text.equals(searchText)) return false;
        searchText       = text;
        listScrollOffset = 0;
        applySearch();
        return true;
    }

    public void select(ResourceLocation id) {
        selectedOriginId = id;
    }

    /**
     * Confirm current selection, send the network packet, and advance to the next layer.
     * Skips layers that have no available origins (e.g., all classes disabled).
     * Returns true if more layers remain, false if all layers are filled.
     */
    public boolean confirm() {
        if (!canConfirm()) return !isDone();
        OriginLayer layer = currentLayer();
        PacketDistributor.sendToServer(new ChooseOriginPayload(layer.id(), selectedOriginId));
        var updated = new HashMap<>(ClientOriginState.getOrigins());
        updated.put(layer.id(), selectedOriginId);
        ClientOriginState.setOrigins(updated, false);
        sections.reset();
        currentLayerIndex++;
        selectedOriginId = null;
        skipEmptyLayers();
        confirmedFinalChoice = isDone();
        return !isDone();
    }

    /** A completed walk may still be waiting for the server to validate the final choice. */
    boolean confirmedFinalChoice() { return confirmedFinalChoice; }

    /** Go back one layer. Returns true if successful. */
    public boolean back() {
        int previous = currentLayerIndex - 1;
        while (previous >= 0 && !needsChoice(pendingLayers.get(previous))) previous--;
        if (previous < 0) return false;
        sections.reset();
        confirmedFinalChoice = false;
        currentLayerIndex = previous;
        selectedOriginId = null;
        return true;
    }

    /** A random origin from the current layer, or null if none can be rolled. */
    public ResourceLocation randomId() {
        return randomIdAmong(allOriginIds);
    }

    /** A random origin from {@code shown}, skipping {@code exclude_random} and claimed origins. */
    public ResourceLocation randomIdAmong(Collection<ResourceLocation> shown) {
        if (pendingLayers.isEmpty() || isDone()) return null;
        var pool = RandomOriginPool.of(currentLayer(), shown, id -> claimedBy(id) != null);
        return RandomOriginPool.pick(pool, n -> (int) (Math.random() * n));
    }

    /** Who holds {@code id} in the current layer, or null when it is free to pick. */
    public String claimedBy(ResourceLocation id) {
        if (id == null || pendingLayers.isEmpty() || isDone()) return null;
        return ClientOriginClaims.owner(currentLayer().id(), id);
    }

    /** A selection the server would accept: set, and not claimed by someone else. */
    public boolean canConfirm() {
        return selectedOriginId != null && claimedBy(selectedOriginId) == null;
    }

    /**
     * Skip layers where all origins have been disabled/removed.
     * Advances currentLayerIndex past any empty layers.
     */
    private void skipEmptyLayers() {
        while (!isDone() && !needsChoice(currentLayer())) currentLayerIndex++;
    }

    private boolean needsChoice(OriginLayer layer) {
        var offered = OriginLayerChoices.offered(layer, ClientOriginState.getOrigins(), ClientOriginState::isUnlocked);
        return !offered.isEmpty() && (forceReselect || !scopedLayerIds.isEmpty()
            || !OriginLayerChoices.automatic(layer, offered));
    }

    /**
     * Some packs switch to an unchoosable parent before opening the form picker.
     * Confirming even the current form runs the callback that finishes that switch.
     * Never lock the screen if every form has been claimed by another player.
     */
    boolean requiresFormConfirmation() {
        if (!forceReselect || scopedLayerIds.size() != 1 || isDone() || !currentLayer().autoChoose()) return false;
        return OriginLayerChoices.requiresParent(currentLayer(), id -> {
            var parent = ClientOriginState.getOrigin(id);
            var origin = parent == null ? null : OriginDataManager.INSTANCE.getOrigin(parent);
            return origin != null && origin.unchoosable();
        }) && allOriginIds.stream().anyMatch(id -> claimedBy(id) == null);
    }

    public boolean isDone()                    { return currentLayerIndex >= pendingLayers.size(); }
    boolean isScoped()                         { return !scopedLayerIds.isEmpty(); }
    boolean cancelledReselection()             { return forceReselect && !confirmedFinalChoice; }
    public OriginLayer currentLayer()          { return pendingLayers.get(currentLayerIndex); }
    public int currentLayerIndex()             { return currentLayerIndex; }
    public int totalLayers()                   { return pendingLayers.size(); }
    public ResourceLocation selectedOriginId()       { return selectedOriginId; }
    public int listScrollOffset()              { return listScrollOffset; }
    public void setListScrollOffset(int v)     { listScrollOffset = v; }
    public List<OriginListEntry> filteredRows(){ return filteredRows; }
    public List<ResourceLocation> allOriginIds()     { return allOriginIds; }
    public String searchText()                 { return searchText; }
    public SortMode sortMode()                 { return sortMode; }
    /** Set the active sort mode. Caller is responsible for invoking {@link #buildRows()} afterwards. */
    public void setSortMode(SortMode mode)     { if (mode != null) sortMode = mode; }

    private static String getModName(String namespace) {
        return ModList.get()
            .getModContainerById(namespace)
            .map(c -> c.getModInfo().getDisplayName())
            .orElseGet(() -> formatNamespace(namespace));
    }

    private static String formatNamespace(String namespace) {
        if (namespace.isEmpty()) return namespace;
        StringBuilder sb = new StringBuilder();
        for (String word : namespace.split("[-_]")) {
            if (word.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(word.charAt(0)));
            if (word.length() > 1) sb.append(word.substring(1));
        }
        return sb.toString();
    }

    private static String getOriginDisplayName(ResourceLocation id) {
        var o = OriginDataManager.INSTANCE.getOrigin(id);
        return o != null ? o.name().getString() : id.getPath();
    }

    /** 0 = pinned to top (Human / Nitwit), 1 = normal alphabetical. */
    private static int defaultPinRank(ResourceLocation id) {
        if (!"neoorigins".equals(id.getNamespace())) return 1;
        String path = id.getPath();
        return ("human".equals(path) || "class_nitwit".equals(path)) ? 0 : 1;
    }
}
