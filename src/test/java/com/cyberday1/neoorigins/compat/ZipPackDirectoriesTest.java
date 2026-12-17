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
    void sparseFoldersKeepParentsNestedPathsAndOverlayPrefixes() throws IOException {
        var path = archive("data/old/tags/items/nested/one.json", "data/old/tags/mymod/custom/type.json",
            "data/old/origins/powers/nested/one.json", "extra/data/old/tags/item/modern.json",
            "data/other/tags/block/a.json", "data/old/tags_extra/block/a.json");
        try (var zip = new ZipFile(path.toFile())) {
            var base = ZipPackDirectories.Index.scan(zip, "");
            assertTrue(base.mayContain("old", "tags"));
            assertTrue(base.mayContain("old", "tags/items/nested"));
            assertTrue(base.mayContain("old", "tags/mymod/custom"));
            assertTrue(base.mayContain("old", "origins"));
            assertTrue(base.mayContain("old", "origins/powers/nested"));
            assertFalse(base.mayContain("old", "origins/origins"));
            assertFalse(base.mayContain("old", "tags/item"));
            assertFalse(base.mayContain("old", "tags/block"));
            assertTrue(base.mayContain("other", "tags/block"));
            var overlay = ZipPackDirectories.Index.scan(zip, "extra");
            assertTrue(overlay.mayContain("old", "tags/item"));
            assertFalse(overlay.mayContain("old", "tags/items"));
        }
    }

    @Test
    void missingModernTagFolderStillFindsLegacyTagsAndModernFilesWin() throws IOException {
        var path = archive("data/old/tags/items/nested/a.json", "data/old/tags/blocks/b.json",
            "data/old/tags/block/b.json", "data/old/powers/ability.json");
        assertEquals(Map.of("tags/item/nested/a.json", "data/old/tags/items/nested/a.json"),
            list(path, "tags/item/nested"));
        assertEquals(Map.of("tags/block/b.json", "data/old/tags/block/b.json"), list(path, "tags/block"));
        assertEquals(Map.of("powers/ability.json", "data/old/powers/ability.json"), list(path, "powers"));
        assertTrue(list(path, "tags/fluid").isEmpty());
    }

    @Test
    void modernWinsAndAReopenedArchiveSeesChanges() throws IOException {
        var path = archive("data/old/recipes/only.json", "data/old/recipes/overlap.json",
            "data/old/recipe/overlap.json");
        assertEquals(Map.of("recipe/only.json", "data/old/recipes/only.json",
            "recipe/overlap.json", "data/old/recipe/overlap.json"), list(path, "recipe"));
        assertEquals(Map.of("recipe/replaced.json", "data/old/recipes/replaced.json"),
            list(archive("data/old/recipes/replaced.json"), "recipe"));
    }

    private static Map<String, String> list(Path path, String directory) {
        var info = new PackLocationInfo("zip", Component.literal("zip"), PackSource.WORLD, Optional.empty());
        var results = new HashMap<String, String>();
        try (var pack = new LegacyFolderPackResources(new FilePackResources(info,
                new FilePackResources.SharedZipFileAccess(path.toFile()), ""))) {
            pack.getNamespaces(PackType.SERVER_DATA);
            pack.listResources(PackType.SERVER_DATA, "old", directory, (id, supplier) -> {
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
