package com.cyberday1.neoorigins.tools;

import org.apache.maven.artifact.versioning.InvalidVersionSpecificationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class AddonRangeCheckTest {
    @TempDir Path dir;

    private Path jar(String entry, String text) throws IOException {
        return archive(Map.of(entry, text));
    }

    private Path archive(Map<String, String> files) throws IOException {
        Path file = Files.createTempFile(dir, "addon", ".jar");
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            for (var item : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(item.getKey()));
                zip.write(item.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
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

    private static final String META = "META-INF/neoforge.mods.toml";
    private static final String DATA = "{\"type\":\"origins:resource\"}";
    private static final String POWER = "data/example/origins/powers/flame.json";
    private static final String MOD = """
        modLoader = "lowcodefml"
        [[mods]]
        modId = "example"
        [[dependencies.example]]
        modId = "neoorigins"
        versionRange = "[2.0.0,3.0.0)"
        """;

    private AddonPlacement placement(Path file) throws Exception {
        return AddonRangeCheck.scan(file, "3.0.1", new HashMap<>()).placement();
    }

    @Test
    void blockedRangeAndMovableDataAreIndependent() throws Exception {
        Path pack = archive(Map.of(META, MOD, POWER, DATA, "assets/example/lang/en_us.json", "{}"));
        var before = Files.readAllBytes(pack);
        var scan = AddonRangeCheck.scan(pack, "3.0.1", new HashMap<>());
        assertEquals("BLOCKS", scan.ranges().getFirst().status());
        assertEquals(AddonPlacement.MOVE, scan.placement().label());
        assertThrows(IllegalStateException.class, () ->
            AddonRangeCheck.main(new String[]{pack.toString(), "3.0.1"}));
        assertArrayEquals(before, Files.readAllBytes(pack));
    }

    @Test
    void recognizesPackLayoutsWithoutDependencyMetadata() throws Exception {
        for (String path : new String[]{"origins/elf", "powers/nested/leap", "origin_layers/origin",
                "origins/origins/elf", "origins/origin_layers/class", "origins/mob_origins/fox",
                "global_powers/run", "neoorigins/morphs/fox", "neoorigins/entity_groups/pets"}) {
            assertEquals(AddonPlacement.MOVE, placement(jar("data/example/" + path + ".json", DATA)).label(), path);
        }
        assertNull(placement(jar("data/example/recipe/armor.json", "{}")));
    }

    @Test
    void codeAndLoaderHooksTakePriorityOverDataEvenForLowCodeMods() throws Exception {
        for (String path : new String[]{"example/Flight.class", "META-INF/versions/21/Widget.class",
                "META-INF/jarjar/embedded.jar", "META-INF/services/example.Api", "test.mixins.json",
                "META-INF/accesstransformer.cfg", "META-INF/coremods.json", "lib/native.dll"}) {
            var pack = archive(Map.of(META, MOD, POWER, DATA, path, ""));
            assertEquals(AddonPlacement.KEEP, placement(pack).label(), path);
        }
        var hooked = archive(Map.of(META, MOD + "[[mixins]]\nconfig='hooks.json'", POWER, DATA));
        assertEquals(AddonPlacement.KEEP, placement(hooked).label());
    }

    @Test
    void cannotRecommendMovingAnUnknownLayoutOrConflict() throws Exception {
        var noPower = archive(Map.of(META, MOD, "wrapper/" + POWER, DATA, "data/test/tags/item/fish.json", "{}"));
        assertEquals(AddonPlacement.REVIEW, placement(noPower).label());
        assertEquals(AddonPlacement.REVIEW, placement(jar("data/example/origins/power/old.json", "{}")).label());
        var conflict = archive(Map.of(META, MOD + "type='incompatible'", POWER, DATA));
        assertEquals(AddonPlacement.REVIEW, placement(conflict).label());
        var foreign = archive(Map.of("fabric.mod.json", "{}", POWER, DATA));
        assertEquals(AddonPlacement.REVIEW, placement(foreign).label());
        var dependent = archive(Map.of(META, MOD + "[[dependencies.example]]\nmodId='library'", POWER, DATA));
        assertEquals(AddonPlacement.REVIEW, placement(dependent).label());
    }

    @Test
    void requiredModIdOnASecondOwnerKeepsTheWholeJarInMods() throws Exception {
        var requiredBy = new HashMap<String, String>();
        var pack = archive(Map.of(META, MOD + "[[mods]]\nmodId='another'", POWER, DATA));
        var addon = AddonRangeCheck.scan(pack, "3.0.1", requiredBy);
        var dependency = "[[mods]]\nmodId='consumer'\n[[dependencies.consumer]]\nmodId='another'\n";
        AddonRangeCheck.scan(jar(META, dependency + "type='optional'"), "3.0.1", requiredBy);
        assertEquals(AddonPlacement.MOVE, addon.placement().withDependents(addon.owners(), requiredBy).label());
        AddonRangeCheck.scan(jar(META, dependency), "3.0.1", requiredBy);
        var advice = addon.placement().withDependents(addon.owners(), requiredBy);
        assertEquals(AddonPlacement.KEEP, advice.label());
        assertTrue(advice.reason().contains("consumer"));
        assertTrue(advice.reason().contains("another"));
    }

    @Test
    void reportsShadowedDefinitionsMalformedDataAndCustomProviders() throws Exception {
        var scan = AddonRangeCheck.scan(archive(Map.of(
            POWER, DATA,
            "data/example/origins/power/flame.json", DATA,
            "data/example/powers/gear.json", "{\"type\":\"other:gear\",\"required_mods\":[\"other\"]}",
            "data/example/powers/bad.json", "{",
            "data/example/loot_tables/fish.json", "{\"name\":\"apoli:replaced_loot_table\"}"
        )), "3.0.1", new HashMap<>());
        assertEquals(1, scan.content().shadows());
        assertEquals(1, scan.content().singular());
        assertTrue(scan.content().providers().contains("other:gear"));
        assertEquals(2, scan.content().warnings().size());
        assertEquals(AddonPlacement.REVIEW, scan.placement().label());
    }

    @Test
    void classesExAdviceIsSpecificAndLeavesTheJarAlone() throws Exception {
        String path = "data/origins_classes_ex/origins/powers/kill_count_two.json";
        String broken = """
            {
              "type": "neoorigins:variable",
              "start": 0,
              "min": 0,
              "max": 1000
              "hidden": true
            }""";
        var file = jar(path, broken);
        byte[] original = Files.readAllBytes(file);
        var content = AddonRangeCheck.scan(file, "3.0.1", new HashMap<>()).content();
        assertTrue(content.ids().contains("origins_classes_ex:kill_count_two"));
        assertTrue(content.warnings().getFirst().contains("3.0.1 repairs it in memory"));
        assertArrayEquals(original, Files.readAllBytes(file));
        var changed = AddonRangeCheck.scan(jar(path, broken.replace("1000", "42")), "3.0.1", new HashMap<>());
        assertTrue(changed.content().warnings().getFirst().contains("unreadable power JSON"));
        var fixed = AddonRangeCheck.scan(jar(path, broken.replace("1000", "42,")), "3.0.1", new HashMap<>());
        assertTrue(fixed.content().warnings().isEmpty());
    }

    @Test
    void malformedPowersAreReviewedAndCodeStillStaysInMods() throws Exception {
        assertEquals(AddonPlacement.REVIEW, placement(jar(POWER, "{")).label());
        assertEquals(AddonPlacement.REVIEW, placement(jar(POWER, "{}")).label());
        assertEquals(AddonPlacement.KEEP,
            placement(archive(Map.of(POWER, "{", META, MOD, "pkg/Widget.class", ""))).label());
    }
}
