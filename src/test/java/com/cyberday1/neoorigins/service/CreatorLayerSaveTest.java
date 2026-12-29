package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.screen.creator.model.OriginDraft;
import com.google.gson.JsonParser;
import com.cyberday1.neoorigins.screen.mobcreator.model.MobOriginDraft;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CreatorLayerSaveTest {
    @Test
    void saveExtendsOnlyTheRequestedLayerAndNeverOverwritesItsDefinition(@TempDir Path pack) throws Exception {
        var draft = new OriginDraft();
        draft.name = "Cobbler";
        draft.description = "Makes shoes";
        draft.idPath = "cobbler";
        for (String id : List.of("example:profession", "other:profession", "neoorigins:origin",
                "neoorigins:class", "example:class", "example:jobs/secondary")) {
            draft.layerId = ResourceLocation.parse(id);
            var base = pack.resolve("data").resolve(draft.layerId.getNamespace()).resolve("origins");
            var original = base.resolve("origin_layers").resolve(draft.layerId.getPath() + ".json");
            Files.createDirectories(original.getParent());
            Files.writeString(original, "{\"name\":\"Keep\",\"standalone\":true}");
            for (int i = 0; i < 2; i++) {
                var result = CustomPackWriter.write(pack, draft);
                assertTrue(result.ok(), result.error());
            }
            assertEquals("{\"name\":\"Keep\",\"standalone\":true}", Files.readString(original));
            var addition = base.resolve("layer_additions").resolve(draft.layerId.getPath() + ".json");
            var obj = JsonParser.parseString(Files.readString(addition)).getAsJsonObject();
            assertEquals(1, obj.size());
            assertEquals(1, obj.getAsJsonArray("origins").size());
            assertEquals(draft.originId().toString(), obj.getAsJsonArray("origins").get(0).getAsString());
        }
        assertFalse(com.cyberday1.neoorigins.util.CreatorIds.isSafeNamespace(".."));
        draft.layerId = ResourceLocation.tryParse("..:class"); // newer versions already reject this
        assertFalse(CustomPackWriter.write(pack, draft).ok());
        assertFalse(Files.exists(pack.resolve("data/neoorigins_custom/origins/origin_layers/profession.json")));
    }

    private static OriginDraft.PowerDraft power(String path, String body) {
        var result = new OriginDraft.PowerDraft(ResourceLocation.parse("neoorigins_custom:" + path),
            "neoorigins:persistent_effect");
        result.rawJson = body;
        return result;
    }

    @Test
    void resendingFreshPlayerAndMobDraftsKeepsIndependentBodiesAndStableReferences(@TempDir Path pack)
            throws Exception {
        var root = pack.resolve("data/neoorigins_custom/origins");
        for (int i = 0; i < 3; i++) {
            var player = new OriginDraft();
            player.idPath = "foo";
            player.name = "Foo";
            player.powers.add(power("foo_speed", "{\"effect\":\"minecraft:speed\"}"));
            assertTrue(CustomPackWriter.write(pack, player).ok());
            var mob = new MobOriginDraft();
            mob.idPath = "foo";
            mob.targetEntityType = "minecraft:zombie";
            mob.powers.add(power("foo_speed", "{\"effect\":\"minecraft:slowness\",\"duration\":" + (i + 1) + "}"));
            mob.powers.add(power("foo_speed_2", "{\"resource\":\"neoorigins_custom:foo_speed\"}"));
            assertTrue(CustomPackWriter.write(pack, mob).ok());
            var body = JsonParser.parseString(Files.readString(root.resolve("mob_origins/foo.json"))).getAsJsonObject();
            assertEquals("neoorigins_custom:foo_speed_3", body.getAsJsonArray("powers").get(0).getAsString());
            assertEquals("neoorigins_custom:foo_speed_2", body.getAsJsonArray("powers").get(1).getAsString());
            var ref = JsonParser.parseString(Files.readString(root.resolve("powers/foo_speed_2.json"))).getAsJsonObject();
            assertEquals("neoorigins_custom:foo_speed_3", ref.get("resource").getAsString());
            var resolved = JsonParser.parseString(Files.readString(root.resolve("powers/foo_speed_3.json"))).getAsJsonObject();
            assertEquals(i + 1, resolved.get("duration").getAsInt());
            assertTrue(Files.readString(root.resolve("powers/foo_speed.json")).contains("minecraft:speed"));
            try (var files = Files.list(root.resolve("powers"))) {
                assertEquals(3, files.count());
            }
        }
    }

    @Test
    void playerAndMobPreviewsUseTheSavedBodiesIncludingTierOnlyFiles(@TempDir Path pack) throws Exception {
        var player = new OriginDraft();
        player.idPath = "abyssal";
        player.name = "Abyssal";
        player.powers.add(power("abyssal_base", "{\"effect\":\"minecraft:speed\"}"));
        player.tierPowers.add(power("abyssal_evolved_hp", "{\"effect\":\"minecraft:health_boost\"}"));
        player.extras = JsonParser.parseString("""
            {"tier_powers":[{"tier":1,"add":["neoorigins_custom:abyssal_evolved_hp"]}]}""").getAsJsonObject();
        var preview = CreatorPreview.files(player);
        assertTrue(preview.stream().anyMatch(f -> f.path().endsWith("/abyssal_evolved_hp.json")));
        assertTrue(CustomPackWriter.write(pack, player).ok());
        assertWritten(pack, preview, 4);
        var mob = new MobOriginDraft();
        mob.idPath = "fox";
        mob.targetEntityType = "minecraft:fox";
        mob.powers.add(power("fox_speed", "{\"effect\":\"minecraft:speed\"}"));
        preview = CreatorPreview.files(mob);
        assertTrue(CustomPackWriter.write(pack, mob).ok());
        assertWritten(pack, preview, 2);
    }

    private static void assertWritten(Path pack, List<CreatorPreview.File> preview, int count) throws Exception {
        assertEquals(count, preview.size());
        for (var file : preview) {
            assertFalse(file.body().has("id"), file.path());
            assertEquals(JsonParser.parseString(Files.readString(pack.resolve(file.path()))), file.body(), file.path());
        }
    }
}
