package com.cyberday1.neoorigins.dev;

import com.cyberday1.neoorigins.compat.CompatEventAliases;
import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Collect from the same compiled classes and temporary generator outputs that check verifies. */
final class CompatibilitySnapshot {
    private static final List<String> SCHEMAS = List.of(
        "action", "condition", "block_condition", "item_action", "item_condition", "power");
    private static final Set<String> SCRIPT_IDS = Set.of(
        "neoorigins:kubejs_callback", "neoorigins:js_active", "neoorigins:js_custom");

    private CompatibilitySnapshot() {}

    static BranchCompatibility collect(String lane, Path classes, Path baseline, Path verbs, Path schemas)
            throws IOException {
        var report = new BranchCompatibility(lane);
        var released = new TreeSet<>(Files.readAllLines(baseline));
        var actual = AddonApiCompatibilityTest.symbols(classes);
        api(report, released, actual);

        for (String symbol : AddonApiCompatibilityTest.symbols(classes, "com/cyberday1/neoorigins/network/")) {
            network(report, symbol);
        }
        for (String alias : CompatEventAliases.names()) {
            report.put("event-aliases", alias, CompatEventAliases.resolve(alias).name());
        }
        LegacyPowerTypeAliases.bootstrap();
        for (var id : LegacyPowerTypeAliases.aliasedTypeIds()) {
            report.put("aliases", id.toString(), LegacyPowerTypeAliases.aliasTarget(id).toString());
        }
        verbs(report, Files.readAllLines(verbs));
        for (String kind : SCHEMAS) {
            Path file = schemas.resolve(kind + ".schema.json");
            schema(report, kind, JsonParser.parseString(Files.readString(file)).getAsJsonObject());
        }
        return report;
    }

    static void api(BranchCompatibility report, Set<String> released, Set<String> actual) {
        if (released.isEmpty()) throw new IllegalArgumentException("Empty 2.2.48 API reference");
        // Compare raw JVM descriptors first. A renamed Minecraft class can still break an
        // existing binary on its own lane even if the normalized comparison would match.
        var missing = new TreeSet<>(released);
        missing.removeAll(actual);
        if (!missing.isEmpty()) throw new IllegalStateException("Missing 2.2.48 API symbols: " + missing);
        for (String symbol : released) report.put("released." + report.mapping(), symbol, "");
        report.section("api.additions");
        for (String symbol : actual) {
            if (!released.contains(symbol)) {
                report.put("api.additions", sharedSymbol(report, symbol), "");
            }
        }
    }

    private static String sharedSymbol(BranchCompatibility report, String symbol) {
        return report.lane().equals("1.21.1")
            ? symbol.replace("Lnet/minecraft/resources/ResourceLocation;", "Lnet/minecraft/resources/Identifier;")
            : symbol;
    }

    static void network(BranchCompatibility report, String symbol) {
        // 1.21.1 passes the power type ID explicitly. The two claim helpers first became
        // public on 26.x. Keep those original descriptors under separate fingerprints.
        String method = "NeoOriginsNetwork public static method ";
        if (symbol.startsWith(method + "clientPowerEntry(") || symbol.startsWith(method + "ownerName(")
                || symbol.startsWith(method + "bypassesUniqueLock(")) {
            report.put("network." + report.mapping(), symbol, "");
        } else {
            report.put("network", sharedSymbol(report, symbol), "");
        }
    }

    static void verbs(BranchCompatibility report, List<String> rows) {
        String group = null;
        for (String raw : rows) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("==")) {
                group = switch (line) {
                    case "== RECOGNIZED VERBS ==" -> null;
                    case "== CORPUS COVERAGE ==" -> "corpus";
                    case "== POWER COVERAGE ==" -> "powers";
                    default -> throw new IllegalArgumentException("Unknown golden section " + line);
                };
            } else if (line.startsWith("[")) {
                group = "verbs." + line.substring(1, line.indexOf(']'));
            } else {
                if (group == null) throw new IllegalArgumentException("Unscoped golden row " + line);
                String[] row = line.split("\t", 2);
                String value = row.length == 1 ? "" : row[1];
                // Reusing a power in a second sample does not change the accepted fields.
                if (group.equals("corpus")) value = value.replaceFirst("^x[0-9]+\\t", "");
                add(report, group, row[0], value);
            }
        }
    }

    private static void add(BranchCompatibility report, String group, String id, String value) {
        if (SCRIPT_IDS.contains(id)) {
            if (!report.scripting()) throw new IllegalArgumentException("Unexpected KubeJS entry " + id);
            report.put("kubejs", group + "/" + id, value);
        } else {
            report.put(group, id, value);
        }
    }

    static void schema(BranchCompatibility report, String kind, JsonObject schema) {
        String group = "schema." + kind;
        var branches = schema.remove("oneOf").getAsJsonArray();
        typeList(report, group, "root", schema);
        for (var entry : branches) {
            var branch = entry.getAsJsonObject();
            var props = branch.getAsJsonObject("properties");
            // Item conditions also accept a bare id, item or tag with no type selector.
            if (!props.has("type")) {
                report.put(group, "<typeless>", canonical(branch).toString());
                continue;
            }
            if (props.getAsJsonObject("type").has("not")) {
                typeList(report, group, "fallback", branch);
                continue;
            }
            String id = branch.get("$comment").getAsString();
            if (kind.equals("action") && id.equals("neoorigins:morph_entity_event")) {
                var events = props.getAsJsonObject("event").remove("enum").getAsJsonArray();
                for (var event : events) report.put(report.eventFamily(), event.getAsString(), "");
            }
            add(report, group, id, canonical(branch).toString());
        }
    }

    // Split out the optional IDs only. Compare every other entry in the type selectors,
    // including the legacy spellings excluded from the permissive fallback.
    private static void typeList(BranchCompatibility report, String group, String part, JsonObject node) {
        var type = node.getAsJsonObject("properties").getAsJsonObject("type");
        if (type.has("not")) type = type.getAsJsonObject("not");
        if (report.scripting() && type.has("enum")) {
            var items = type.getAsJsonArray("enum").iterator();
            while (items.hasNext()) {
                String id = items.next().getAsString();
                if (SCRIPT_IDS.contains(id) || id.matches("(apace|apoli|apugli|origins):kubejs_callback")) {
                    report.put("kubejs", group + "/" + part + "/" + id, "");
                    items.remove();
                }
            }
        }
        if (report.scripting() && group.equals("schema.action") && type.has("pattern")) {
            String pattern = type.get("pattern").getAsString();
            if (pattern.contains("|kubejs_callback|")) {
                report.put("kubejs", "schema.action/pattern", "kubejs_callback");
                type.addProperty("pattern", pattern.replace("|kubejs_callback|", "|"));
            }
        }
        report.put(group, "<" + part + ">", canonical(node).toString());
    }

    // Ignore prose, object insertion order and branch order. Retain validation rules,
    // defaults, legacy namespace spellings, and fields actually named "description".
    private static JsonElement canonical(JsonElement value) {
        if (value.isJsonObject()) {
            var members = new TreeMap<String, JsonElement>();
            value.getAsJsonObject().entrySet().forEach(e -> {
                String key = e.getKey();
                if (e.getValue().isJsonPrimitive() && (key.equals("description") || key.equals("$comment"))) return;
                members.put(key, canonical(e.getValue()));
            });
            var fields = new JsonObject();
            members.forEach(fields::add);
            return fields;
        }
        if (value.isJsonArray()) {
            var items = new JsonArray();
            for (var item : value.getAsJsonArray()) items.add(canonical(item));
            return items;
        }
        return value;
    }
}
