package com.cyberday1.neoorigins.tools;

import com.cyberday1.neoorigins.compat.ClassesExCounter;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/** Static clues only. The active registry and pack priority are known to the server. */
record AddonContent(Set<String> ids, List<String> warnings, Set<String> integrations,
                    Set<String> providers, int shadows, int singular) {
    static final AddonContent EMPTY = new AddonContent(Set.of(), List.of(), Set.of(), Set.of(), 0, 0);
    private static final Pattern POWER = Pattern.compile(
        "data/([a-z0-9_.-]+)/(origins/powers|powers|origins/power)/([a-z0-9_./-]+)\\.json");
    private static final Set<String> CORE = Set.of("neoorigins", "origins", "apace", "apoli", "apugli");
    private static final int MAX_FILE = 1024 * 1024;
    private static final int MAX_TOTAL = 32 * MAX_FILE;

    static AddonContent read(ZipFile archive) throws IOException {
        Map<String, String> paths = new LinkedHashMap<>();
        Set<String> integrations = new TreeSet<>(), providers = new TreeSet<>();
        List<String> warnings = new ArrayList<>();
        int shadows = 0, singular = 0, remaining = MAX_TOTAL;
        var entries = archive.entries();
        while (entries.hasMoreElements()) {
            var entry = entries.nextElement();
            String path = entry.getName();
            if (entry.isDirectory() || !path.startsWith("data/") || !path.endsWith(".json")) continue;
            var power = POWER.matcher(path);
            boolean loot = path.contains("/loot_tables/") || path.contains("/loot_table/");
            if (!power.matches() && !loot) continue;
            if (remaining <= 0) {
                warnings.add("content scan reached 32 MiB, inspection incomplete");
                break;
            }
            int limit = Math.min(remaining, MAX_FILE);
            if (entry.getSize() > limit) {
                warnings.add(path + " exceeds the scan limit");
                continue;
            }
            String text;
            try (var stream = archive.getInputStream(entry)) {
                byte[] bytes = stream.readNBytes(limit + 1);
                remaining -= bytes.length;
                if (bytes.length > limit) {
                    warnings.add(path + " exceeds the scan limit");
                    continue;
                }
                text = new String(bytes, StandardCharsets.UTF_8);
            }
            if (loot) {
                if (text.contains("\"apoli:replaced_loot_table\"")) {
                    warnings.add(path + " uses the Apoli original table, check for a matching replace_loot_table power");
                }
                continue;
            }
            if (ClassesExCounter.ARCHIVE_PATH.equals(path)) {
                String corrected = ClassesExCounter.repair(text);
                if (corrected != null) {
                    warnings.add(path + " missing comma in Classes Ex 1.0.1. NeoOrigins 3.0.1 repairs it in memory."
                        + " Older releases need a corrected addon or higher-priority datapack.");
                    text = corrected;
                }
            }
            try {
                JsonElement parsed = JsonParser.parseString(text);
                if (!parsed.isJsonObject()) {
                    warnings.add(path + " expected a power object");
                    continue;
                }
                var body = parsed.getAsJsonObject();
                if (power.group(2).equals("origins/power")) {
                    if (body.has("powers")) continue;
                    singular++;
                }
                String id = power.group(1) + ":" + power.group(3);
                String previous = paths.putIfAbsent(id, power.group(2));
                if (previous != null) shadows++;
                var type = body.get("type");
                if (type == null || !type.isJsonPrimitive() || !type.getAsJsonPrimitive().isString()
                        || type.getAsString().isBlank()) {
                    warnings.add(path + " missing or invalid power type");
                    continue;
                }
                String key = type.getAsString();
                int colon = key.indexOf(':');
                if (colon > 0 && !CORE.contains(key.substring(0, colon))) providers.add(key);
                if (body.has("required_mods")) integrations.add(body.get("required_mods").toString());
            } catch (RuntimeException malformed) {
                warnings.add(path + " unreadable power JSON");
            }
        }
        return new AddonContent(paths.keySet(), warnings, integrations, providers, shadows, singular);
    }

    void print(String name) {
        if (singular > 0 || shadows > 0) System.out.printf(
            "PATHS %s | %d singular power files, %d overlapping IDs | origins/powers > powers > origins/power%n",
            name, singular, shadows);
        if (!integrations.isEmpty()) System.out.println("REQUIRED MODS " + name + " | " + integrations);
        if (!providers.isEmpty()) System.out.println("CHECK PROVIDERS " + name + " | " + providers);
        if (providers.contains("mermod:tail_style")) {
            System.out.println("TAIL STYLE " + name + " | keep compatible Mermod code in mods/ for rendering");
        }
        for (String warning : warnings) System.out.println("CHECK DATA " + name + " | " + warning);
    }
}
