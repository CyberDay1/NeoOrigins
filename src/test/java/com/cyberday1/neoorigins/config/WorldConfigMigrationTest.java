package com.cyberday1.neoorigins.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class WorldConfigMigrationTest {
    @TempDir Path world;
    private final ArrayList<CommentedConfig> loaded = new ArrayList<>();

    private Path from() { return world.resolve("serverconfig"); }
    private Path to() { return world.resolve("syncedconfig"); }
    private Path target() { return to().resolve("neoorigins/content.toml"); }

    private void start() {
        ConfigMigrator.migrateWorldOverride(from(), to(), loaded::add);
    }

    @Test
    void invalidFilesRemainRepairableAndOnlySuccessfulConversionRetiresTheSource() throws IOException {
        Path source = Files.createDirectories(from()).resolve("neoorigins-server.toml");
        for (String broken : new String[] {"[broken", "classic_mode = 3", "classes = true",
                "[classes]\nclass_farmer = 9", "classic_mod = true"}) {
            Files.writeString(source, broken);
            start();
            assertEquals(broken, Files.readString(source));
            assertFalse(Files.exists(target()));
            assertFalse(Files.exists(source.resolveSibling("neoorigins-server.toml.migrated")));
            assertTrue(loaded.isEmpty());
        }
        Files.writeString(source, "classic_mode = true\n[classes]\nclass_farmer = false");
        start();
        assertTrue(Files.exists(source.resolveSibling("neoorigins-server.toml.migrated")));
        assertFalse(Files.exists(source));
        assertEquals(1, loaded.size());
        assertEquals(Boolean.TRUE, loaded.getFirst().get("classic_mode"));
        assertEquals(Boolean.FALSE, loaded.getFirst().get("classes.class_farmer"));
        var disk = new TomlParser().parse(Files.readString(target()));
        assertEquals(Boolean.FALSE, disk.get("classes.class_farmer"));
        assertEquals(Boolean.TRUE, disk.get("classes.class_rancher"));
        start();
        assertEquals(1, loaded.size());
        Files.delete(target());
        start();
        assertFalse(Files.exists(target()));
    }

    @Test
    void anExistingOverrideWinsAndAnInvalidDestinationKeepsTheSource() throws IOException {
        Path source = Files.createDirectories(from()).resolve("neoorigins-server.toml");
        Files.writeString(source, "classic_mode = true");
        Files.createDirectories(target().getParent());
        Files.writeString(target(), "[broken");
        start();
        assertTrue(Files.exists(source));
        assertEquals("[broken", Files.readString(target()));
        Files.writeString(target(), "classic_mode = false");
        start();
        assertTrue(loaded.isEmpty());
        assertEquals("classic_mode = false", Files.readString(target()));
        assertFalse(Files.exists(source));
    }

    @Test
    void retainedPreviousOverrideNeverOverridesAnIntentionalRemoval() throws IOException {
        Path source = Files.createDirectories(from().resolve("neoorigins")).resolve("content.toml");
        Files.writeString(from().resolve("neoorigins-server.toml"), "classic_mode = false");
        Files.writeString(source, "[broken");
        start();
        assertFalse(Files.exists(target()));
        Files.writeString(source, "classic_mode = true");
        start();
        assertEquals(Boolean.TRUE, loaded.getFirst().get("classic_mode"));
        assertEquals("classic_mode = true", Files.readString(source));
        Files.delete(target());
        start();
        assertFalse(Files.exists(target()));
        assertEquals(1, loaded.size());
        assertEquals("classic_mode = true", Files.readString(source));
    }
}
