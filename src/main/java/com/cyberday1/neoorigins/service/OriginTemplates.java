package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.api.origin.ConditionedOrigin;
import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.api.origin.OriginLayer;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.screen.creator.model.OriginTemplate;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Server-side snapshot of every currently-loaded origin in a shape the in-game
 * creator can hand to {@link OriginTemplateLoader} to fill a draft. Powers the
 * "Load template" picker in {@code OriginCreatorScreen}.
 *
 * <p>Each entry pairs the raw origin JSON (post-translation, as the data
 * manager parsed it) with the raw bodies of every power it references — so
 * cloning a template into a draft is byte-identical to what the source pack
 * shipped, not a re-serialized round-trip.
 *
 * <p>Origins whose power bodies aren't on disk (Route-B compat injections,
 * registry-synced powers without source JSON) are still listed but with a
 * stub {@code {}} body so the user sees them in the picker and can hand-edit
 * if they really want to template a synthetic power. Build-time decision: a
 * "complete only" filter would silently hide most Origins-mod compat origins
 * from the picker and confuse authors who can see them in-world.
 */
public final class OriginTemplates {

    private static final Gson GSON = new Gson();

    private OriginTemplates() {}

    /** Build a template list from the currently-loaded data managers.
     *  Sorted by origin id for deterministic picker order. */
    public static List<OriginTemplate> collect() {
        Map<ResourceLocation, Origin> origins = OriginDataManager.INSTANCE.getOrigins();
        if (origins.isEmpty()) return List.of();

        Map<ResourceLocation, ResourceLocation> originToLayer = buildOriginLayerIndex();
        List<OriginTemplate> out = new ArrayList<>(origins.size());

        for (Origin origin : origins.values()) {
            ResourceLocation originId = origin.id();
            JsonObject body = OriginDataManager.INSTANCE.getRawOriginJson(originId);
            if (body == null) continue; // client-synced origin without source JSON

            ResourceLocation layerId = originToLayer.getOrDefault(originId,
                ResourceLocation.fromNamespaceAndPath("neoorigins", "origin"));

            LinkedHashMap<ResourceLocation, String> powerBodies = new LinkedHashMap<>();
            for (ResourceLocation powerId : origin.powers()) {
                JsonObject powerBody = PowerDataManager.INSTANCE.getRawPowerJson(powerId);
                powerBodies.put(powerId, powerBody != null ? GSON.toJson(powerBody) : "{}");
            }

            LinkedHashMap<ResourceLocation, String> tierBodies = new LinkedHashMap<>();
            for (ResourceLocation powerId : tierPowerIds(body)) {
                if (powerBodies.containsKey(powerId)) continue;
                JsonObject powerBody = PowerDataManager.INSTANCE.getRawPowerJson(powerId);
                if (powerBody != null) tierBodies.put(powerId, GSON.toJson(powerBody));
            }

            ResourceLocation icon = origin.icon().isEmpty()
                ? ResourceLocation.withDefaultNamespace("player_head")
                : BuiltInRegistries.ITEM.getKey(origin.icon().getItem());

            out.add(new OriginTemplate(
                originId, layerId,
                origin.name().getString(),
                icon != null ? icon : ResourceLocation.withDefaultNamespace("player_head"),
                origin.impact() != null ? origin.impact().ordinal() : 0,
                GSON.toJson(body),
                powerBodies, tierBodies));
        }

        out.sort((a, b) -> a.originId().toString().compareTo(b.originId().toString()));
        return out;
    }

    /** Every power id a {@code tier_powers} entry adds, in order. */
    static List<ResourceLocation> tierPowerIds(JsonObject originBody) {
        List<ResourceLocation> out = new ArrayList<>();
        if (!originBody.has("tier_powers") || !originBody.get("tier_powers").isJsonArray()) return out;
        for (var tier : originBody.getAsJsonArray("tier_powers")) {
            if (!tier.isJsonObject() || !tier.getAsJsonObject().has("add")
                    || !tier.getAsJsonObject().get("add").isJsonArray()) continue;
            for (var id : tier.getAsJsonObject().getAsJsonArray("add")) {
                ResourceLocation rl = id.isJsonPrimitive() ? ResourceLocation.tryParse(id.getAsString()) : null;
                if (rl != null && !out.contains(rl)) out.add(rl);
            }
        }
        return out;
    }

    private static Map<ResourceLocation, ResourceLocation> buildOriginLayerIndex() {
        Map<ResourceLocation, ResourceLocation> index = new java.util.HashMap<>();
        for (OriginLayer layer : LayerDataManager.INSTANCE.getSortedLayers()) {
            for (ConditionedOrigin co : layer.origins()) {
                // First layer wins — picker only uses this for the
                // Origins-vs-Classes split, and an origin appearing in
                // multiple layers is already a pack-author edge case.
                index.putIfAbsent(co.origin(), layer.id());
            }
        }
        return index;
    }

    /** Serialize a template list to a single JSON string for transport. */
    public static String toJson(List<OriginTemplate> templates) {
        return GSON.toJson(templateBundle(templates));
    }

    /** Sent in order, after the permission check and before the screen opens. */
    public static List<String> creatorPages(boolean includeTemplates) {
        var pages = new CatalogPages();
        var included = new java.util.HashSet<ResourceLocation>();
        if (includeTemplates) {
            for (var template : collect()) {
                JsonObject entry = templateJson(template);
                if (!pages.reserve(entry, 1)) continue;
                pages.items.add(entry);
                included.addAll(template.powers().keySet());
                included.addAll(template.tierPowers().keySet());
            }
        }
        for (var id : PowerDataManager.INSTANCE.getAllPowers().keySet()) {
            if (included.contains(id)) continue;
            var body = PowerDataManager.INSTANCE.getRawPowerJson(id);
            // Resource ids are ASCII. Reserve both quotes, the colon and a comma.
            if (body != null && pages.reserve(body, id.toString().length() + 4)) {
                pages.imports.add(id.toString(), body);
            }
        }
        pages.flush(); // Even an empty catalog must clear the previous session.
        return pages.result;
    }

    /** Keep every packet below 1 MiB including the envelope and UTF length prefix. */
    private static final class CatalogPages {
        private static final int BUDGET = 1024 * 1024 - 1024;
        private final List<String> result = new ArrayList<>();
        private JsonArray items = new JsonArray();
        private JsonObject imports = new JsonObject();
        private int remaining = BUDGET;

        boolean reserve(JsonObject entry, int overhead) {
            int bytes = GSON.toJson(entry).getBytes(StandardCharsets.UTF_8).length + overhead;
            if (bytes > BUDGET) {
                com.cyberday1.neoorigins.NeoOrigins.LOGGER.warn(
                    "Skipping an oversized creator entry ({} bytes)", bytes);
                return false;
            }
            if (bytes > remaining) flush();
            remaining -= bytes;
            return true;
        }

        void flush() {
            JsonObject page = new JsonObject();
            page.add("items", items);
            page.add("imports", imports);
            if (!result.isEmpty()) page.addProperty("append", true);
            result.add(GSON.toJson(page));
            items = new JsonArray();
            imports = new JsonObject();
            remaining = BUDGET;
        }
    }

    private static JsonObject templateBundle(List<OriginTemplate> templates) {
        JsonArray arr = new JsonArray();
        for (OriginTemplate t : templates) {
            arr.add(templateJson(t));
        }
        JsonObject root = new JsonObject();
        root.add("items", arr);
        return root;
    }

    private static JsonObject templateJson(OriginTemplate t) {
        JsonObject o = new JsonObject();
        o.addProperty("originId", t.originId().toString());
        o.addProperty("layerId", t.layerId().toString());
        o.addProperty("displayName", t.displayName());
        o.addProperty("icon", t.icon().toString());
        o.addProperty("impact", t.impact());
        o.addProperty("originBody", t.originBody());
        o.add("powers", bodies(t.powers()));
        o.add("tierPowers", bodies(t.tierPowers()));
        return o;
    }

    private static JsonArray bodies(Map<ResourceLocation, String> map) {
        JsonArray arr = new JsonArray();
        for (var e : map.entrySet()) {
            JsonObject p = new JsonObject();
            p.addProperty("id", e.getKey().toString());
            p.addProperty("body", e.getValue());
            arr.add(p);
        }
        return arr;
    }

    private static LinkedHashMap<ResourceLocation, String> bodies(JsonObject o, String key) {
        LinkedHashMap<ResourceLocation, String> out = new LinkedHashMap<>();
        if (o.has(key) && o.get(key).isJsonArray()) {
            for (var pe : o.getAsJsonArray(key)) {
                JsonObject p = pe.getAsJsonObject();
                out.put(ResourceLocation.parse(p.get("id").getAsString()), p.get("body").getAsString());
            }
        }
        return out;
    }

    /** Inverse of {@link #toJson}. Malformed entries are dropped silently —
     *  the picker still works with whatever survives. */
    public static List<OriginTemplate> fromJson(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return fromBundle(JsonParser.parseString(json).getAsJsonObject());
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /** Decode a page already parsed by the client catalog. */
    public static List<OriginTemplate> fromBundle(JsonObject root) {
        try {
            if (!root.has("items") || !root.get("items").isJsonArray()) return List.of();
            List<OriginTemplate> out = new ArrayList<>();
            for (var el : root.getAsJsonArray("items")) {
                if (!el.isJsonObject()) continue;
                JsonObject o = el.getAsJsonObject();
                try {
                    ResourceLocation originId = ResourceLocation.parse(o.get("originId").getAsString());
                    ResourceLocation layerId = ResourceLocation.parse(o.get("layerId").getAsString());
                    String displayName = o.has("displayName") ? o.get("displayName").getAsString() : originId.getPath();
                    ResourceLocation icon = ResourceLocation.parse(o.get("icon").getAsString());
                    int impact = o.has("impact") ? o.get("impact").getAsInt() : 0;
                    String originBody = o.get("originBody").getAsString();
                    out.add(new OriginTemplate(originId, layerId, displayName, icon,
                        impact, originBody, bodies(o, "powers"), bodies(o, "tierPowers")));
                } catch (RuntimeException ignored) { /* drop one bad entry */ }
            }
            return out;
        } catch (RuntimeException e) {
            return List.of();
        }
    }
}
