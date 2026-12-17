package com.cyberday1.neoorigins.tools;

import org.apache.maven.artifact.versioning.InvalidVersionSpecificationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class AddonRangeCheckTest {
    @TempDir Path dir;

    private Path jar(String entry, String text) throws IOException {
        Path file = Files.createTempFile(dir, "addon", ".jar");
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            zip.putNextEntry(new ZipEntry(entry));
            zip.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }

    private Path addon(String declarations) throws IOException {
        return jar("META-INF/neoforge.mods.toml", """
            [[mods]]
            modId="example"
            [[dependencies.example]]
            modId="minecraft"
            versionRange="[1.21.1]"
            [[dependencies.example]]
            modId="neoorigins"
            """ + declarations);
    }

    @Test
    void exclusiveUpperBoundBlocksUpgradeWithoutTouchingTheJar() throws Exception {
        Path file = addon("versionRange='[2.0.0,3.0.0)'");
        byte[] before = Files.readAllBytes(file);
        assertEquals("ALLOWS", AddonRangeCheck.inspect(file, "2.2.48").getFirst().status());
        var row = AddonRangeCheck.inspect(file, "3.0.1").getFirst();
        assertEquals("BLOCKS", row.status());
        assertEquals("required", row.type());
        assertEquals("BOTH", row.side());
        assertEquals("[1.21.1]", row.minecraft());
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test
    void evaluatesAllOwnersAndPreservesSides() throws Exception {
        var file = addon("""
            type="optional"
            side="CLIENT"
            versionRange="[2.0.0,3.0.0)"
            [[mods]]
            modId="second"
            [[dependencies.second]]
            modId="neoorigins"
            versionRange="[2.2.48,3.1.0)"
            """);
        var rows = AddonRangeCheck.inspect(file, "3.0.1");
        assertEquals(2, rows.size());
        assertEquals("CLIENT", rows.getFirst().side());
        assertEquals("BLOCKS", rows.getFirst().status());
        assertEquals("second", rows.getLast().owner());
        assertEquals("ALLOWS", rows.getLast().status());
    }

    @Test
    void distinguishesConflictsWarningsAndUnrestrictedVersions() throws Exception {
        assertEquals("BLOCKS", AddonRangeCheck.inspect(addon("type='incompatible'\nversionRange='[3.0.1]'"), "3.0.1").getFirst().status());
        assertEquals("WARNS", AddonRangeCheck.inspect(addon("type='discouraged'\nversionRange='[3,)'"), "3.0.1").getFirst().status());
        assertEquals("ALLOWS", AddonRangeCheck.inspect(addon(""), "3.0.1").getFirst().status());
        assertEquals("ALLOWS", AddonRangeCheck.inspect(addon("versionRange='[2.2,)'"), "3.0.1").getFirst().status());
    }

    @Test
    void ignoresPlainPacksAndReportsBrokenMetadata() throws Exception {
        assertTrue(AddonRangeCheck.inspect(jar("pack.mcmeta", "{}"), "3.0.1").isEmpty());
        var bad = addon("versionRange='[3.0.0,'");
        assertThrows(InvalidVersionSpecificationException.class, () -> AddonRangeCheck.inspect(bad, "3.0.1"));
    }
}
