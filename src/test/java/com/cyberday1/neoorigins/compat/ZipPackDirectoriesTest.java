package com.cyberday1.neoorigins.compat;

import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.PackSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ZipPackDirectoriesTest {
    @TempDir Path root;

    private Path archive(String... paths) throws IOException {
        Path file = root.resolve("pack.zip");
        try (var out = new ZipOutputStream(Files.newOutputStream(file))) {
            for (String path : paths) {
                out.putNextEntry(new ZipEntry(path));
                out.write(path.getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return file;
    }

    @Test
    void implicitFoldersAreSpecificToEachNamespaceAndPrefix() throws IOException {
        var path = archive("data/old/functions/nested/one.mcfunction", "data/other/function/new.mcfunction",
            "extra/data/old/tags/items/a.json", "assets/old/recipe/ignored.json", "data/old/powerset/other.json");
        try (var zip = new ZipFile(path.toFile())) {
            var base = ZipPackDirectories.Index.scan(zip, "");
            assertTrue(base.mayContain("old", "functions/nested"));
            assertFalse(base.mayContain("old", "function"));
            assertTrue(base.mayContain("other", "function"));
            assertFalse(base.mayContain("old", "recipe"));
            assertFalse(base.mayContain("old", "powers"));
            assertFalse(base.mayContain("old", "tags"));
            var overlay = ZipPackDirectories.Index.scan(zip, "extra");
            assertTrue(overlay.mayContain("old", "tags/items"));
            assertFalse(overlay.mayContain("old", "functions"));
        }
    }

    @Test
    void modernWinsAndAReopenedArchiveSeesChanges() throws IOException {
        var path = archive("data/old/recipes/only.json", "data/old/recipes/overlap.json",
            "data/old/recipe/overlap.json");
        assertEquals(Map.of("recipe/only.json", "data/old/recipes/only.json",
            "recipe/overlap.json", "data/old/recipe/overlap.json"), recipes(path));
        assertEquals(Map.of("recipe/replaced.json", "data/old/recipes/replaced.json"),
            recipes(archive("data/old/recipes/replaced.json")));
    }

    private static Map<String, String> recipes(Path path) {
        var info = new PackLocationInfo("zip", Component.literal("zip"), PackSource.WORLD, Optional.empty());
        var results = new HashMap<String, String>();
        try (var pack = new LegacyFolderPackResources(new FilePackResources(info,
                new FilePackResources.SharedZipFileAccess(path.toFile()), ""))) {
            pack.getNamespaces(PackType.SERVER_DATA);
            pack.listResources(PackType.SERVER_DATA, "old", "recipe", (id, supplier) -> {
                try (var stream = supplier.get()) {
                    assertNull(results.put(id.getPath(), new String(stream.readAllBytes(), StandardCharsets.UTF_8)));
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            });
        }
        return results;
    }
}
