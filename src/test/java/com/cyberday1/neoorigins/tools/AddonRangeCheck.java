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
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipFile;

/** Read top-level NeoForge dependency declarations without loading addon classes. */
public final class AddonRangeCheck {
    private AddonRangeCheck() {}

    record Result(String owner, String side, String type, String range, String status, String minecraft) {}

    static List<Result> inspect(Path file, String target) throws IOException, InvalidVersionSpecificationException {
        try (var jar = new ZipFile(file.toFile())) {
            var entry = jar.getEntry("META-INF/neoforge.mods.toml");
            if (entry == null) return List.of();
            if (entry.getSize() > 1024 * 1024) throw new IOException("Oversized mod metadata");
            try (var reader = new InputStreamReader(jar.getInputStream(entry), StandardCharsets.UTF_8)) {
                return declarations(new TomlParser().parse(reader), target);
            }
        }
    }

    private static List<Result> declarations(UnmodifiableConfig config, String target)
            throws InvalidVersionSpecificationException {
        List<Result> results = new ArrayList<>();
        var version = new DefaultArtifactVersion(target);
        List<UnmodifiableConfig> mods = config.getOrElse("mods", List.of());
        for (var mod : mods) {
            String owner = mod.get("modId");
            List<UnmodifiableConfig> deps = config.getOrElse(List.of("dependencies", owner), List.of());
            String minecraft = deps.stream().filter(d -> "minecraft".equals(d.get("modId")))
                .map(d -> d.getOrElse("versionRange", "*")).findFirst().orElse("unspecified");
            for (var dep : deps) {
                if (!"neoorigins".equals(dep.get("modId"))) continue;
                String range = dep.getOrElse("versionRange", "*");
                String type = dep.getOrElse("type", "required");
                String side = dep.getOrElse("side", "BOTH");
                // NeoOrigins is present in the proposed instance, so optional dependencies
                // also need a matching version. Incompatibilities invert the test.
                boolean matches = VersionRange.createFromVersionSpec(range).containsVersion(version);
                String status = switch (type.toLowerCase(Locale.ROOT)) {
                    case "required", "optional" -> matches ? "ALLOWS" : "BLOCKS";
                    case "incompatible" -> matches ? "BLOCKS" : "ALLOWS";
                    case "discouraged" -> matches ? "WARNS" : "ALLOWS";
                    default -> "REVIEW";
                };
                results.add(new Result(owner, side, type, range, status, minecraft));
            }
        }
        return results;
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2 || args[0].isBlank() || args[1].isBlank()) {
            throw new IllegalArgumentException("Supply -PaddonPath=<mods directory or jar> and -PaddonTarget=<version>");
        }
        Path source = Path.of(args[0]);
        List<Path> files;
        if (Files.isDirectory(source)) {
            try (var stream = Files.list(source)) {
                files = stream.filter(Files::isRegularFile)
                    .filter(f -> f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .sorted().toList();
            }
        } else {
            files = List.of(source);
        }
        if (files.isEmpty()) throw new IOException("No jars in " + source);
        int declarations = 0, blocks = 0, review = 0;
        System.out.println("NeoOrigins " + args[1] + " dependency ranges only. Verify the Minecraft line and side separately.");
        for (Path file : files) {
            try {
                for (var row : inspect(file, args[1])) {
                    declarations++;
                    if (row.status().equals("BLOCKS")) blocks++;
                    if (row.status().equals("REVIEW")) review++;
                    System.out.printf("%s %s %s %s %s %s (Minecraft %s)%n", row.status(),
                        file.getFileName(), row.owner(), row.side(), row.type(), row.range(), row.minecraft());
                }
            } catch (IOException | InvalidVersionSpecificationException | RuntimeException ex) {
                review++;
                System.err.println("REVIEW " + file.getFileName() + " " + ex.getMessage());
            }
        }
        System.out.printf("%d jars, %d NeoOrigins declarations, %d blockers, %d to review%n",
            files.size(), declarations, blocks, review);
        if (blocks > 0 || review > 0) throw new IllegalStateException("Check the dependency report above.");
    }
}
