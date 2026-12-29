package com.cyberday1.neoorigins.data;

import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.event.OriginsLoadedEvent;
import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.compat.CompatTranslationLog;
import com.cyberday1.neoorigins.compat.OriginsFormatDetector;
import com.cyberday1.neoorigins.compat.OriginsOriginTranslator;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class OriginDataManager extends SimplePreparableReloadListener<Map<Identifier, JsonElement>> {

    public static final OriginDataManager INSTANCE = new OriginDataManager();
    // NeoOrigins format: data/<ns>/origins/origins/<name>.json
    private static final FileToIdConverter FILE_CONVERTER = FileToIdConverter.json("origins/origins");
    // Origins mod format: data/<ns>/origins/<name>.json
    private static final FileToIdConverter COMPAT_CONVERTER = FileToIdConverter.json("origins");
    /** Prefix that keeps classic variant files apart from the main origin map until apply(). */
    public static final String CLASSIC_KEY_PREFIX = "classic_origins/";

    /** The effective registry: {@link #baseOrigins} with the classic variants applied when classic mode is on. */
    private Map<Identifier, Origin> origins = new HashMap<>();
    /** Origins as loaded, before classic mode. Server-side only; a remote client never fills it. */
    private Map<Identifier, Origin> baseOrigins = Map.of();
    /** Classic-mode replacements, keyed by the origin id they replace. */
    private Map<Identifier, Origin> classicVariants = Map.of();
    /** True once apply() has run in this JVM, so {@link #rebuildEffective} has a base to work from. */
    private boolean hasServerData = false;
    private boolean classicApplied = false;
    /** Raw post-normalize JSON for each loaded origin id, kept so the in-game
     *  creator's "Load template" path can clone an existing origin's body
     *  verbatim (display fields, impact, order, power list) without having to
     *  re-serialize a parsed {@link Origin} through {@link Origin#CODEC}.
     *  Headless tests don't populate this; templates simply find nothing. */
    private Map<Identifier, JsonObject> rawOriginJson = new HashMap<>();
    /** Bumped on every datapack reload so per-player power caches can invalidate. */
    private int version = 0;
    public int version() { return version; }

    @Override
    protected Map<Identifier, JsonElement> prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
        // The recursive listing includes native, flat and classic definitions. Filter before
        // Minecraft builds Resource objects for unrelated entries such as origins/powers.
        var files = resourceManager.listResources("origins", OriginDataManager::isOriginFile);
        var json = new DatapackJsonReader();
        Map<Identifier, JsonElement> result = new HashMap<>();
        Map<Identifier, JsonElement> singular = new HashMap<>();
        Map<Identifier, JsonElement> nested = new HashMap<>();
        for (var entry : files.entrySet()) {
            var file = entry.getKey();
            if (!file.getPath().startsWith("origins/origins/")) continue;
            var body = readOrigin(json, file, entry.getValue());
            if (body == null) continue;
            result.put(FILE_CONVERTER.fileToId(file), body);
            // Old packs can also reference the same file as <ns>:origins/<name>.
            if (!NeoOrigins.MOD_ID.equals(file.getNamespace())) nested.put(file, body);
        }

        for (var entry : files.entrySet()) {
            var file = entry.getKey();
            var id = COMPAT_CONVERTER.fileToId(file);
            boolean classic = id.getPath().startsWith(CLASSIC_KEY_PREFIX);
            // Classic definitions override the reserved key. Ordinary flat definitions
            // only fill missing IDs, including the fallback for an invalid native file.
            if (!classic && (NeoOrigins.MOD_ID.equals(id.getNamespace()) || result.containsKey(id))) continue;
            JsonElement body;
            if (file.getPath().startsWith("origins/origins/")) {
                var nativeBody = nested.get(file);
                if (nativeBody == null) continue;
                body = nativeBody.deepCopy();
            } else {
                body = readOrigin(json, file, entry.getValue());
            }
            if (body == null) continue;
            // Keep old flat aliases (including origin/foo). Only promote an origin
            // after both preferred folders have had the opportunity to define foo.
            if (id.getPath().startsWith("power/") && PowerFileReader.isSingularPower(body)) continue;
            if (body.isJsonObject()) {
                JsonObject object = body.getAsJsonObject();
                if (id.getPath().startsWith("layer/") && object.has("origins") && !object.has("powers")) continue;
                if (id.getPath().startsWith("origin/") && object.has("powers")) {
                    String name = id.getPath().substring("origin/".length());
                    if (!name.isEmpty()) singular.put(Identifier.fromNamespaceAndPath(id.getNamespace(), name), body);
                }
            }
            result.put(id, body);
        }
        singular.forEach((id, body) -> result.computeIfAbsent(id, key -> body.deepCopy()));
        return result;
    }

    static boolean isOriginFile(Identifier file) {
        String path = file.getPath();
        if (!path.endsWith(".json")) return false;
        if (path.startsWith("origins/origins/") || path.startsWith("origins/classic_origins/")) return true;
        return !NeoOrigins.MOD_ID.equals(file.getNamespace())
            && !path.startsWith("origins/powers/")
            && !path.startsWith("origins/origin_layers/")
            && !path.startsWith("origins/layer_additions/")
            && !path.startsWith("origins/mob_origins/");
    }

    private static JsonElement readOrigin(DatapackJsonReader json, Identifier file, Resource resource) {
        try {
            return json.parse(resource);
        } catch (Exception e) {
            NeoOrigins.LOGGER.error("Error reading origin file {}", file, e);
            return null;
        }
    }

    /**
     * Drops {@code null} entries from an origin's power-id lists, returning how
     * many were removed.
     *
     * <p>A single null in {@code powers} fails the whole {@link Origin} codec, so
     * the origin does not load at all: it is absent from the picker, and the only
     * trace is {@code "Not a string: null"} repeated once per null with no key
     * name and no id. A live server ran an origin with five null power entries and
     * lost the entire origin to it.
     *
     * <p>Dropping them instead keeps every power the author actually named, which
     * matches how the rest of the compat layer treats a bad leaf — one unreadable
     * entry should cost that entry, not the whole file. The caller warns with the
     * origin id so the author can still find and fix it.
     */
    static int stripNullPowerEntries(JsonObject json) {
        int removed = stripNulls(json, "powers");
        removed += stripNulls(json, "upgrades");
        if (json.has("tier_powers") && json.get("tier_powers").isJsonArray()) {
            for (JsonElement overlay : json.getAsJsonArray("tier_powers")) {
                if (!overlay.isJsonObject()) continue;
                removed += stripNulls(overlay.getAsJsonObject(), "add");
                removed += stripNulls(overlay.getAsJsonObject(), "remove");
            }
        }
        return removed;
    }

    /** Rewrites {@code owner[field]} without its null entries; returns the count dropped. */
    private static int stripNulls(JsonObject owner, String field) {
        if (!owner.has(field) || !owner.get(field).isJsonArray()) return 0;
        com.google.gson.JsonArray original = owner.getAsJsonArray(field);
        com.google.gson.JsonArray kept = new com.google.gson.JsonArray();
        int removed = 0;
        for (JsonElement el : original) {
            if (el == null || el.isJsonNull()) removed++;
            else kept.add(el);
        }
        if (removed > 0) owner.add(field, kept);
        return removed;
    }

    @Override
    protected void apply(Map<Identifier, JsonElement> pObject, ResourceManager pResourceManager, ProfilerFiller pProfiler) {
        // Whichever reload listener runs first must capture both sides before either changes.
        com.cyberday1.neoorigins.service.PowerReloadReconciler.captureBeforeReload();
        Map<Identifier, Origin> loaded = new HashMap<>();
        Map<Identifier, Origin> classic = new HashMap<>();
        Map<Identifier, JsonObject> rawSnapshot = new HashMap<>();
        for (Map.Entry<Identifier, JsonElement> entry : pObject.entrySet()) {
            Identifier fileKey = entry.getKey();
            // A classic variant parses under the id it replaces and lands in its own map.
            boolean isClassic = fileKey.getPath().startsWith(CLASSIC_KEY_PREFIX);
            Identifier id = isClassic
                ? Identifier.fromNamespaceAndPath(fileKey.getNamespace(),
                    fileKey.getPath().substring(CLASSIC_KEY_PREFIX.length()))
                : fileKey;
            try {
                if (!entry.getValue().isJsonObject()) continue;
                JsonObject json = entry.getValue().getAsJsonObject();

                // Top-level required_mods gate — skip origins whose target mod(s)
                // are absent so they never load or appear in the picker (see ModGate).
                if (!ModGate.satisfied(json.get("required_mods"))) {
                    CompatTranslationLog.note("[ORIGIN REQUIRES MODS] " + id + " " + json.get("required_mods"));
                    continue;
                }

                // Normalize Origins-format origin fields to NeoOrigins format
                if (OriginsFormatDetector.isOriginsOriginFormat(json)) {
                    json = OriginsOriginTranslator.normalize(id, json);
                } else {
                    OriginsOriginTranslator.addMissingNativeLabels(id, json);
                }

                // Rewrite multiple-power references for EVERY origin, native or
                // foreign. Native-format origins skip normalize() above, so without
                // this their power list would keep referencing the parent multiple
                // ID that PowerDataManager already removed — leaving the multiple's
                // sub-powers registered but referenced by nobody. Idempotent after
                // normalize (synthetic IDs are not expansion-map keys).
                OriginsOriginTranslator.rewriteMultiplePowerRefs(json);

                // Drop null power ids before parsing — a single null fails the
                // whole codec and costs the entire origin (see stripNullPowerEntries).
                int droppedNulls = stripNullPowerEntries(json);
                if (droppedNulls > 0) {
                    NeoOrigins.LOGGER.warn("Origin {} lists {} null power entr{} — dropping them and loading the rest. "
                        + "Check the file for a trailing comma or an empty slot in \"powers\"/\"upgrades\"/\"tier_powers\".",
                        id, droppedNulls, droppedNulls == 1 ? "y" : "ies");
                }

                // Always add the id field after normalization
                json.addProperty("id", id.toString());

                final JsonObject finalJson = json;
                Origin.CODEC.parse(JsonOps.INSTANCE, json)
                    .resultOrPartial(err -> {
                        CompatTranslationLog.note("[ORIGIN CONFIG] " + id + " " + err);
                        NeoOrigins.LOGGER.error("Failed to parse origin {}: {}", id, err);
                    })
                    .ifPresent(origin -> {
                        if (isClassic) {
                            classic.put(id, origin);
                            return;
                        }
                        loaded.put(id, origin);
                        // Stash a deep copy so the template path can hand back
                        // the exact body that was just successfully parsed,
                        // unaffected by any later mutation of `finalJson`.
                        rawSnapshot.put(id, finalJson.deepCopy());
                    });
            } catch (Exception e) {
                CompatTranslationLog.note("[ORIGIN ERROR] " + id + " " + e);
                NeoOrigins.LOGGER.error("Error loading origin {}", id, e);
            }
        }
        // NOTE: Config-disabled origins are NOT removed here — they remain registered
        // so that /neoorigins set and other commands can still reference them.
        // The selection screen filters them out via ContentTogglesConfig.isOriginDisabled().

        // Filter out addon origins with too many broken powers
        double minRatio = AdminConfig.COMPAT_MIN_POWER_RATIO.get();
        if (minRatio > 0.0) {
            int compatFiltered = 0;
            var it = loaded.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                // Skip neoorigins namespace — our own origins are always shown
                if (NeoOrigins.MOD_ID.equals(entry.getKey().getNamespace())) continue;
                Origin origin = entry.getValue();
                if (origin.powers().isEmpty()) continue;
                long loadedPowers = origin.powers().stream()
                    .filter(PowerDataManager.INSTANCE::hasPower)
                    .count();
                double ratio = (double) loadedPowers / origin.powers().size();
                if (ratio < minRatio) {
                    NeoOrigins.LOGGER.info("[Compat] Hiding origin {} — only {}/{} powers loaded ({} < {})",
                        entry.getKey(), loadedPowers, origin.powers().size(),
                        String.format("%.0f%%", ratio * 100), String.format("%.0f%%", minRatio * 100));
                    CompatTranslationLog.hidden(entry.getKey());
                    it.remove();
                    compatFiltered++;
                }
            }
            if (compatFiltered > 0) {
                NeoOrigins.LOGGER.info("[Compat] Hidden {} addon origin(s) with insufficient power support", compatFiltered);
            }
        }

        this.baseOrigins = Collections.unmodifiableMap(loaded);
        this.classicVariants = Collections.unmodifiableMap(classic);
        this.hasServerData = true;
        boolean classicMode = com.cyberday1.neoorigins.config.ContentTogglesConfig.isClassicMode();
        this.origins = applyClassicVariants(baseOrigins, classicVariants, classicMode);
        this.classicApplied = classicMode;
        // Prune rawSnapshot to only the ids that survived the compat-filter loop
        // above so template lookups don't expose origins that were intentionally
        // hidden from players.
        rawSnapshot.keySet().retainAll(loaded.keySet());
        this.rawOriginJson = Collections.unmodifiableMap(rawSnapshot);
        this.version++;
        NeoOrigins.LOGGER.info("Loaded {} origins ({} classic variants{})", loaded.size(), classic.size(),
            classicMode ? ", classic mode on" : "");

        if (AdminConfig.DEBUG_POWER_LOADING.get()) {
            Map<String, List<String>> byNamespace = new HashMap<>();
            for (var entry : loaded.entrySet()) {
                byNamespace.computeIfAbsent(entry.getKey().getNamespace(), k -> new java.util.ArrayList<>())
                    .add(entry.getKey().getPath());
            }
            byNamespace.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> NeoOrigins.LOGGER.info("  [DIAG] origins namespace '{}': {}", e.getKey(), e.getValue()));
        }
        NeoForge.EVENT_BUS.post(new OriginsLoadedEvent());
        var registered = PowerDataManager.INSTANCE.getAllPowers().keySet();
        this.origins.forEach((originId, origin) -> {
            for (var power : origin.powers()) {
                if (!registered.contains(power)) CompatTranslationLog.missing(originId, power);
            }
        });
        CompatTranslationLog.finish(registered);
    }

    /**
     * The effective registry for a classic-mode setting: {@code base} with each
     * variant swapped in for the origin it replaces. A variant whose base origin
     * is absent is ignored, so a classic file can never add an origin the
     * datapacks removed. Returns {@code base} itself when nothing changes.
     */
    static Map<Identifier, Origin> applyClassicVariants(Map<Identifier, Origin> base,
                                                               Map<Identifier, Origin> variants,
                                                               boolean classicMode) {
        if (!classicMode || variants.isEmpty()) return base;
        Map<Identifier, Origin> out = new HashMap<>(base);
        variants.forEach((id, variant) -> {
            if (out.containsKey(id)) out.put(id, variant);
        });
        return Collections.unmodifiableMap(out);
    }

    /**
     * Re-derives the effective registry from the loaded data for the current
     * {@code classic_mode} value. Returns true when the registry changed, in
     * which case online players' powers must be reconciled by the caller. A no-op
     * on a remote client, which has no loaded data, only the server's synced copy.
     */
    public boolean rebuildEffective() {
        if (!hasServerData) return false;
        boolean classicMode = com.cyberday1.neoorigins.config.ContentTogglesConfig.isClassicMode();
        if (classicMode == classicApplied) return false;
        this.origins = applyClassicVariants(baseOrigins, classicVariants, classicMode);
        this.classicApplied = classicMode;
        this.version++;
        NeoOrigins.LOGGER.info("Classic mode {}: {} classic origin definitions {}", classicMode ? "on" : "off",
            classicVariants.size(), classicMode ? "applied" : "reverted");
        return true;
    }

    /** True when the effective registry currently carries the classic variants. */
    public boolean isClassicApplied() { return classicApplied; }

    /** Classic variants loaded from data, keyed by the origin id each replaces. */
    public Map<Identifier, Origin> getClassicVariants() { return classicVariants; }

    /** Replace the origin registry with data received from the server (client-side only). */
    public void setClientData(Map<Identifier, Origin> clientOrigins) {
        this.origins = Collections.unmodifiableMap(new HashMap<>(clientOrigins));
        this.version++;
    }

    public Map<Identifier, Origin> getOrigins() { return origins; }
    public Origin getOrigin(Identifier id) { return origins.get(LegacyOriginIds.remap(id)); }
    public boolean hasOrigin(Identifier id) { return origins.containsKey(LegacyOriginIds.remap(id)); }

    /** Raw post-normalize origin JSON for the creator's template loader.
     *  Returns null when the id was loaded from a non-resource path
     *  (client sync, headless test). */
    public JsonObject getRawOriginJson(Identifier id) {
        return rawOriginJson.get(id);
    }

    /** Public re-prepare+re-apply hook so {@code NeoOrigins.onServerStarting}
     *  can refresh after the 26.1 item-component bind (initial reload happens
     *  before components are bound; icons fall back to EMPTY until this runs). */
    public void reloadFromResources(ResourceManager rm, ProfilerFiller profiler) {
        apply(prepare(rm, profiler), rm, profiler);
    }
}
