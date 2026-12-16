package com.cyberday1.neoorigins.data;

import com.cyberday1.neoorigins.NeoOrigins;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.Reader;
import java.util.HashMap;
import java.util.Map;

/** Both reload listeners need independent JSON trees because each mutates its input. */
public enum PowerFileReader {
    NATIVE, COMPAT;

    private static final FileToIdConverter CURRENT = FileToIdConverter.json("origins/powers");
    private static final FileToIdConverter LEGACY = FileToIdConverter.json("powers");

    public Map<ResourceLocation, JsonElement> read(ResourceManager resources) {
        Map<ResourceLocation, JsonElement> powers = new HashMap<>();
        scan(resources, CURRENT, powers);
        scan(resources, LEGACY, powers);
        return powers;
    }

    private void scan(ResourceManager resources, FileToIdConverter files, Map<ResourceLocation, JsonElement> powers) {
        for (var entry : files.listMatchingResources(resources).entrySet()) {
            var file = entry.getKey();
            var id = files.fileToId(file);
            // The long path wins for an identical id. Route B has always skipped
            // the mod's own namespace under the short path only.
            if (powers.containsKey(id)) continue;
            if (this == COMPAT && files == LEGACY && NeoOrigins.MOD_ID.equals(id.getNamespace())) continue;
            try (Reader reader = entry.getValue().openAsReader()) {
                powers.put(id, JsonParser.parseReader(reader));
            } catch (Exception e) {
                if (this == COMPAT) NeoOrigins.LOGGER.error("[CompatB] Error reading {}", file, e);
                else NeoOrigins.LOGGER.error("Error reading power file {}", file, e);
            }
        }
    }
}
