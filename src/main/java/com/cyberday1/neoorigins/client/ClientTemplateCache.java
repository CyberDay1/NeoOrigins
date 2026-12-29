package com.cyberday1.neoorigins.client;

import com.cyberday1.neoorigins.screen.creator.model.OriginTemplate;
import com.cyberday1.neoorigins.service.OriginTemplates;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Client-side cache of the template list the server pushes on creator open
 * (via {@code OriginTemplatesPayload}). Read by the "Load template" picker;
 * cleared when the player disconnects so the next session starts blank.
 *
 * <p>Templates are large but read-mostly, so we store them as an immutable
 * list and let the picker filter by layer at render time.
 */
public final class ClientTemplateCache {

    private static List<OriginTemplate> templates = List.of();
    private static final Map<ResourceLocation, JsonObject> IMPORTS = new LinkedHashMap<>();

    private ClientTemplateCache() {}

    /** Parse the server-sent JSON and replace the cache. Called on the client
     *  thread off {@code OriginTemplatesPayload}. */
    public static void setFromJson(String json) {
        try {
            var root = JsonParser.parseString(json).getAsJsonObject();
            boolean append = root.has("append") && root.get("append").getAsBoolean();
            if (!append) clear();
            var incoming = OriginTemplates.fromBundle(root);
            if (!incoming.isEmpty()) {
                var merged = new java.util.ArrayList<>(templates);
                merged.addAll(incoming);
                templates = List.copyOf(merged);
            }
            for (var template : incoming) {
                template.powers().forEach(ClientTemplateCache::putTemplatePower);
                template.tierPowers().forEach(ClientTemplateCache::putTemplatePower);
            }
            if (root.has("imports") && root.get("imports").isJsonObject()) {
                for (var entry : root.getAsJsonObject("imports").entrySet()) {
                    var id = ResourceLocation.tryParse(entry.getKey());
                    if (id != null && entry.getValue().isJsonObject()) {
                        add(id, entry.getValue().getAsJsonObject());
                    }
                }
            }
        } catch (RuntimeException malformed) {
            clear(); // Never offer stale bodies after an unreadable catalog.
        }
    }

    private static void putTemplatePower(ResourceLocation id, String body) {
        if (IMPORTS.containsKey(id)) return;
        try {
            add(id, JsonParser.parseString(body).getAsJsonObject());
        } catch (RuntimeException malformed) {
            // A template with no editable JSON body cannot supply a power import.
        }
    }

    private static void add(ResourceLocation id, JsonObject body) {
        var type = body.get("type");
        if (type != null && type.isJsonPrimitive() && type.getAsJsonPrimitive().isString()
                && !type.getAsString().isBlank()) IMPORTS.put(id, body);
    }

    public static boolean hasPowers() { return !IMPORTS.isEmpty(); }

    public static List<String> powerIds() {
        return IMPORTS.keySet().stream().map(Object::toString).sorted().toList();
    }

    /** Imports remove the type field from the draft body. Never mutate the shared snapshot. */
    public static JsonObject powerBody(ResourceLocation id) {
        var body = IMPORTS.get(id);
        return body == null ? null : body.deepCopy();
    }

    public static List<OriginTemplate> all() { return templates; }

    public static void clear() {
        templates = List.of();
        IMPORTS.clear();
    }
}
