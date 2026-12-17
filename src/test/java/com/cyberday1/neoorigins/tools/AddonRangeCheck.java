package com.cyberday1.neoorigins.tools;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.InvalidVersionSpecificationException;
import org.apache.maven.artifact.versioning.VersionRange;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

/** Read top-level NeoForge dependency declarations without loading addon classes. */
public final class AddonRangeCheck {
    private AddonRangeCheck() {}

    private static final Set<String> CORE = Set.of("minecraft", "neoforge", "neoorigins");

    record Result(String owner, String side, String type, String range, String status, String minecraft) {}

    record Scan(Path file, List<Result> ranges, Set<String> owners, AddonPlacement placement, AddonContent content) {}

    static List<Result> inspect(Path file, String target) throws IOException, InvalidVersionSpecificationException {
        return scan(file, target, new LinkedHashMap<>()).ranges();
    }

    static Scan scan(Path file, String target, Map<String, String> requiredBy)
            throws IOException, InvalidVersionSpecificationException {
        try (var jar = new ZipFile(file.toFile())) {
            var entry = jar.getEntry("META-INF/neoforge.mods.toml");
            UnmodifiableConfig config = null;
            if (entry != null) {
                if (entry.getSize() > 1024 * 1024) throw new IOException("Oversized mod metadata");
                try (var reader = new InputStreamReader(jar.getInputStream(entry), StandardCharsets.UTF_8)) {
                    config = new TomlParser().parse(reader);
                }
            }
            List<UnmodifiableConfig> mods = config == null ? List.of() : config.getOrElse("mods", List.of());
            List<Result> results = new ArrayList<>();
            Set<String> owners = new LinkedHashSet<>();
            String otherDependency = null;
            var version = new DefaultArtifactVersion(target);
            for (var mod : mods) {
                String owner = mod.get("modId");
                owners.add(owner);
                List<UnmodifiableConfig> deps = config.getOrElse(List.of("dependencies", owner), List.of());
                String minecraft = deps.stream().filter(d -> "minecraft".equals(d.get("modId")))
                    .map(d -> d.getOrElse("versionRange", "*")).findFirst().orElse("unspecified");
                for (var dep : deps) {
                    String id = dep.get("modId");
                    String type = dep.getOrElse("type", "required");
                    if ("required".equalsIgnoreCase(type)) {
                        requiredBy.putIfAbsent(id, owner);
                        if (!CORE.contains(id)) otherDependency = id;
                    }
                    if (!"neoorigins".equals(id)) continue;
                    String range = dep.getOrElse("versionRange", "*");
                    String side = dep.getOrElse("side", "BOTH");
                    String status = status(type, range, version);
                    results.add(new Result(owner, side, type, range, status, minecraft));
                }
            }
            var placement = AddonPlacement.inspect(jar, config, results, owners, otherDependency);
            var content = placement == null || owners.contains("neoorigins")
                ? AddonContent.EMPTY : AddonContent.read(jar);
            if (placement != null && placement.label().equals(AddonPlacement.MOVE)
                    && (!content.warnings().isEmpty() || !content.providers().isEmpty())) {
                placement = new AddonPlacement(AddonPlacement.REVIEW, "check pack data and external power providers");
            }
            return new Scan(file, results, owners, placement, content);
        }
    }

    private static String status(String type, String range, DefaultArtifactVersion version)
            throws InvalidVersionSpecificationException {
        // NeoOrigins is present in the proposed instance, so optional dependencies
        // also need a matching version. Incompatibilities invert the test.
        boolean matches = VersionRange.createFromVersionSpec(range).containsVersion(version);
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "required", "optional" -> matches ? "ALLOWS" : "BLOCKS";
            case "incompatible" -> matches ? "BLOCKS" : "ALLOWS";
            case "discouraged" -> matches ? "WARNS" : "ALLOWS";
            default -> "REVIEW";
        };
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2 || args[0].isBlank() || args[1].isBlank()) {
            throw new IllegalArgumentException("Supply -PaddonPath=<mods directory or jar> and -PaddonTarget=<version>");
        }
        if (!run(args[0], args[1])) throw new IllegalStateException("Check the dependency report above.");
    }

    static boolean run(String path, String target) throws IOException {
        if (target.isBlank()) throw new IllegalArgumentException("a target version is required");
        Path source = Path.of(path).toAbsolutePath().normalize();
        List<Path> files;
        if (Files.isDirectory(source)) {
            try (var stream = Files.list(source)) {
                files = stream.filter(Files::isRegularFile)
                    .filter(f -> {
                        String name = f.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".jar") || name.endsWith(".zip");
                    })
                    .sorted().toList();
            }
        } else {
            files = List.of(source);
        }
        if (files.isEmpty()) throw new IOException("No jars or zips in " + source);
        int declarations = 0, blocks = 0, review = 0;
        System.out.println("NeoOrigins " + target + " | Ranges apply in mods/. Placement is advisory. No files are moved.");
        System.out.println("Check the Minecraft version, side and dependencies outside this scan. Test one copy at a time.");
        Map<String, String> requiredBy = new LinkedHashMap<>();
        List<Scan> addons = new ArrayList<>();
        for (Path file : files) {
            try {
                var scan = scan(file, target, requiredBy);
                if (scan.placement() != null) addons.add(scan);
            } catch (IOException | InvalidVersionSpecificationException | RuntimeException ex) {
                review++;
                System.err.println("REVIEW " + file.getFileName() + " " + ex.getMessage());
            }
        }
        // Check dependencies after reading every descriptor so filename order cannot affect advice.
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, Path> sources = new LinkedHashMap<>();
        for (Scan addon : addons) {
            String name = addon.file().getFileName().toString();
            addon.content().print(name);
            for (String id : addon.content().ids()) {
                Path previous = sources.putIfAbsent(id, addon.file());
                if (previous != null) System.out.printf("OVERLAP %s | %s and %s | check pack order%n",
                    id, previous.getFileName(), name);
            }
            for (var row : addon.ranges()) {
                declarations++;
                if (row.status().equals("BLOCKS")) blocks++;
                if (row.status().equals("REVIEW")) review++;
                System.out.printf("%s %s %s %s %s %s (Minecraft %s)%n", row.status(),
                    addon.file().getFileName(), row.owner(), row.side(), row.type(), row.range(), row.minecraft());
            }
            var advice = addon.placement().withDependents(addon.owners(), requiredBy);
            Path parent = addon.file().getParent();
            if (parent != null && parent.endsWith("mods") && parent.getParent() != null
                    && Files.isRegularFile(parent.getParent().resolve("config/originpacks").resolve(name))) {
                System.out.println("DUPLICATE " + name + " | same filename in mods/ and config/originpacks/");
                if (advice.label().equals(AddonPlacement.MOVE)) {
                    advice = new AddonPlacement(AddonPlacement.REVIEW, "check both copies before moving");
                }
            }
            counts.merge(advice.label(), 1, Integer::sum);
            System.out.printf("%s | %s | %s%n", advice.label(), addon.file().getFileName(), advice.reason());
        }
        if (addons.isEmpty()) System.out.println("No recognized Origins addons. Leave unclassified jars in place.");
        else System.out.printf("Placement | %d can move | %d keep in mods/ | %d review before moving%n",
            counts.getOrDefault(AddonPlacement.MOVE, 0), counts.getOrDefault(AddonPlacement.KEEP, 0),
            counts.getOrDefault(AddonPlacement.REVIEW, 0));
        System.out.printf("Ranges | %d archives, %d NeoOrigins declarations, %d blockers, %d to review%n",
            files.size(), declarations, blocks, review);
        return blocks == 0 && review == 0;
    }
}
