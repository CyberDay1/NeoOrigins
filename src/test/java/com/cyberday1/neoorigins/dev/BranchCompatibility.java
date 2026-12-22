package com.cyberday1.neoorigins.dev;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.TreeSet;

/** A single-lane build checks the same contract used to compare all five reports. */
record BranchCompatibility(String lane, Map<String, Map<String, String>> sections) {
    static final List<String> LANES = List.of("1.21.1", "26.1", "26.2", "26.3", "26.4");
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    BranchCompatibility {
        if (!LANES.contains(lane)) throw new IllegalArgumentException("Unknown Minecraft lane " + lane);
    }

    BranchCompatibility(String lane) {
        this(lane, new TreeMap<>());
    }

    String mapping() {
        return lane.equals("1.21.1") ? lane : "26";
    }

    boolean scripting() {
        return lane.equals("1.21.1") || lane.equals("26.1");
    }

    String eventFamily() {
        return "entity-events." + (lane.equals("26.4") ? "26.3" : lane);
    }

    Map<String, String> section(String name) {
        return sections.computeIfAbsent(name, ignored -> new TreeMap<>());
    }

    void put(String group, String key, String value) {
        if (section(group).putIfAbsent(key, value) != null) {
            throw new IllegalArgumentException(lane + " duplicate " + group + " entry " + key);
        }
    }

    // One digest per section keeps the shared contract small. Only the human-readable
    // reports are used for differences. A missing, extra or empty section also changes it.
    Map<String, String> fingerprints() {
        var hashes = new TreeMap<String, String>();
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            sections.forEach((name, entries) -> {
                String data = JSON.toJson(new TreeMap<>(entries));
                hashes.put(name, HexFormat.of().formatHex(sha.digest(data.getBytes(StandardCharsets.UTF_8))));
            });
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
        return hashes;
    }

    private boolean belongs(String group) {
        if (group.startsWith("released.")) return group.equals("released." + mapping());
        if (group.startsWith("network.")) return group.equals("network." + mapping());
        if (group.startsWith("entity-events.")) return group.equals(eventFamily());
        if (group.equals("kubejs")) return scripting();
        return true;
    }

    List<String> verify(Properties contract) {
        var errors = new ArrayList<String>();
        var found = fingerprints();
        var expected = new TreeSet<>(contract.stringPropertyNames());
        expected.removeIf(name -> !belongs(name));
        for (String name : expected) {
            if (!contract.getProperty(name).equals(found.get(name))) {
                errors.add(lane + " changed or missing " + name + " (actual " + found.get(name) + ")");
            }
        }
        for (String name : found.keySet()) {
            if (!expected.contains(name)) errors.add(lane + " unexpected section " + name);
        }
        return errors;
    }

    static List<String> compare(List<BranchCompatibility> reports) {
        var errors = new ArrayList<String>();
        var reference = new TreeMap<String, BranchCompatibility>();
        for (var candidate : reports) {
            candidate.sections.forEach((group, entries) -> {
                var first = reference.putIfAbsent(group, candidate);
                if (first == null) return;
                var base = first.sections.get(group);
                var keys = new TreeSet<>(base.keySet());
                keys.addAll(entries.keySet());
                for (String key : keys) {
                    if (java.util.Objects.equals(base.get(key), entries.get(key))) continue;
                    String change = !entries.containsKey(key) ? "missing" : !base.containsKey(key) ? "added" : "changed";
                    errors.add(candidate.lane + " vs " + first.lane + " " + group + " " + change + " " + key);
                }
            });
        }
        return errors;
    }

    static BranchCompatibility read(Path folder, String lane) throws IOException {
        Path path = folder.resolve(lane + ".json");
        if (!Files.isRegularFile(path)) throw new IOException("Missing " + lane + " report at " + path);
        var report = JSON.fromJson(Files.readString(path), BranchCompatibility.class);
        if (report == null || !lane.equals(report.lane) || report.sections == null || report.sections.isEmpty()) {
            throw new IllegalArgumentException("Invalid or mislabeled " + lane + " report at " + path);
        }
        return report;
    }

    static String laneFor(String version) {
        if (version.startsWith("26.1.")) return "26.1";
        if (version.equals("26.4.1")) return "26.4";
        return version;
    }

    public static void main(String[] args) throws IOException {
        Path folder = Path.of(args[1]);
        var reports = new ArrayList<BranchCompatibility>();
        if (args[0].equals("compare")) {
            for (String version : LANES) reports.add(read(folder, version));
        } else {
            String version = args[3];
            String lane = laneFor(version);
            var report = CompatibilitySnapshot.collect(lane, Path.of(args[4]), Path.of(args[5]),
                Path.of(args[6]), Path.of(args[7]));
            Files.createDirectories(folder);
            Path output = folder.resolve(lane + ".json");
            Files.writeString(output, JSON.toJson(report) + "\n");
            System.out.println("[compatibility] " + output);
            if (args[0].equals("report")) {
                report.fingerprints().forEach((key, hash) -> System.out.println(key + "=" + hash));
                return;
            }
            reports.add(report);
        }
        var contract = new Properties();
        try (var reader = Files.newBufferedReader(Path.of(args[2]))) {
            contract.load(reader);
        }
        var errors = compare(reports);
        if (reports.size() == LANES.size()) {
            for (String group : contract.stringPropertyNames()) {
                if (reports.stream().noneMatch(r -> r.belongs(group))) errors.add("Unused contract key " + group);
            }
        }
        for (var report : reports) errors.addAll(report.verify(contract));
        if (!errors.isEmpty()) {
            throw new IllegalStateException("Compatibility drift detected. See " + folder + "\n"
                + String.join("\n", errors.stream().limit(30).toList()));
        }
        System.out.println("[compatibility] verified " + reports.stream().map(BranchCompatibility::lane).toList());
    }
}
