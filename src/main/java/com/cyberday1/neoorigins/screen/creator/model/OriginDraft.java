package com.cyberday1.neoorigins.screen.creator.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * The single mutable source of truth the in-game origin/class creator edits.
 *
 * <p>Deliberately Minecraft-light (ids + strings + a power list) so it can be
 * serialized to the on-disk datapack (Phase 2) and validated (Phase 4) without
 * dragging in {@code Screen} state. Every creator tab reads from and writes
 * back to one of these instances; the JSON-preview tab and the datapack writer
 * both consume it.
 *
 * <p>Phase 1 scope: the model exists and holds identity/layer/power fields;
 * the tabs that populate it and the serializer that drains it land in later
 * phases.
 */
public final class OriginDraft {

    /** A single power entry; {@code rawJson} is the escape-hatch representation
     *  the JSON tab edits and the Phase 2 writer emits verbatim. */
    public static final class PowerDraft {
        public ResourceLocation powerId;
        public String typeId = "";
        /** Raw power JSON body (without the synthetic {@code id}); "" until edited. */
        public String rawJson = "{}";

        /** Blank configs mean {}. Unfinished input must stay editable and must never become {}. */
        public JsonObject bodyOrNull() {
            if (rawJson == null || rawJson.isBlank()) return new JsonObject();
            try {
                JsonElement parsed = JsonParser.parseString(rawJson);
                return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
            } catch (RuntimeException malformed) {
                return null;
            }
        }

        public PowerDraft(ResourceLocation powerId, String typeId) {
            this.powerId = powerId;
            this.typeId = typeId;
        }
    }

    // ── Identity ────────────────────────────────────────────────────────────
    /** Target namespace for the written origin file. Defaults to
     *  {@link #CUSTOM_NAMESPACE} so brand-new drafts stay in their own pack;
     *  templates of vanilla origins set this back to {@code "neoorigins"} so
     *  the resulting datapack overrides the shipped origin in place. The
     *  Identity tab surfaces it as part of the id field (namespace:idPath). */
    public String namespace = CUSTOM_NAMESPACE;
    /** Datapack path segment, e.g. {@code "my_origin"} → origins/origins/my_origin.json. */
    public String idPath = "my_origin";
    public String name = "";
    public String description = "";
    /** Icon item id, e.g. {@code minecraft:feather}. */
    public ResourceLocation icon = ResourceLocation.withDefaultNamespace("player_head");
    /** Origins impact dots (0–3). */
    public int impact = 0;
    public int order = 0;

    // ── Layer ───────────────────────────────────────────────────────────────
    /** Target layer; a class = an origin in the {@code neoorigins:class} layer. */
    public ResourceLocation layerId = ResourceLocation.fromNamespaceAndPath("neoorigins", "origin");

    // ── Powers ──────────────────────────────────────────────────────────────
    public final List<PowerDraft> powers = new ArrayList<>();

    // ── Carried from a loaded origin, written back as they were ─────────────
    /** The name/description JSON a template was loaded from and the text it showed.
     *  While the text is unedited the source is written back, keeping translation keys. */
    public JsonElement nameSource, descriptionSource;
    public String nameShown, descriptionShown;
    /** Origin keys the creator has no field for: tier_powers, upgrades, spawn_location, … */
    public JsonObject extras = new JsonObject();
    /** Powers granted only through tier_powers. Cloned with a template; not in {@code powers}. */
    public final List<PowerDraft> tierPowers = new ArrayList<>();

    public OriginDraft() {}

    /** Namespace custom content lands in, kept distinct so it never shadows
     *  shipped origins (decision deferred to its phase; default stated here). */
    public static final String CUSTOM_NAMESPACE = "neoorigins_custom";

    public ResourceLocation originId() {
        String ns = (namespace == null || namespace.isBlank()) ? CUSTOM_NAMESPACE : namespace;
        return ResourceLocation.fromNamespaceAndPath(ns, idPath);
    }

    /**
     * Mint a unique power id under {@link #CUSTOM_NAMESPACE} as
     * {@code <idPath>_<typeShortName>}, suffixing {@code _2}, {@code _3}, … when
     * the same type repeats. Shared by the Powers and Appearance tabs so every
     * power in the draft keeps a stable, collision-free id.
     */
    public ResourceLocation mintPowerId(PowerDraft self, String typeId) {
        // Keep an id once given: other powers may reference it by that id.
        if (self.powerId != null && CUSTOM_NAMESPACE.equals(self.powerId.getNamespace())
                && !idTaken(self, self.powerId.getPath())) {
            return self.powerId;
        }
        String typeShort;
        try { typeShort = ResourceLocation.parse(typeId).getPath(); }
        catch (RuntimeException e) { typeShort = "power"; }
        String base = sanitize(idPath) + "_" + typeShort;
        String candidate = base;
        int n = 1;
        while (idTaken(self, candidate)) candidate = base + "_" + (++n);
        return ResourceLocation.fromNamespaceAndPath(CUSTOM_NAMESPACE, candidate);
    }

    /** True when a power other than {@code self}, base or tier, already uses {@code path}. */
    public boolean idTaken(PowerDraft self, String path) {
        for (List<PowerDraft> list : List.of(powers, tierPowers)) {
            for (PowerDraft o : list) {
                if (o != self && o.powerId != null && o.powerId.getPath().equals(path)) return true;
            }
        }
        return false;
    }

    private static String sanitize(String s) {
        String v = s == null ? "" : s.toLowerCase(java.util.Locale.ROOT)
            .replaceAll("[^a-z0-9_]+", "_").replaceAll("_+", "_");
        return v.isEmpty() ? "origin" : v;
    }
}
