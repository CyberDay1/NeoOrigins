package com.cyberday1.neoorigins.data;

import com.cyberday1.neoorigins.power.builtin.SizeScalingPower;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Load the actual files a new author copies from the guide. */
class GettingStartedPackTest {
    private static final Pattern FILE = Pattern.compile(
        "(?m)^\\*\\*`(data/mypack/origins/[a-z_]+/[a-z_]+\\.json)`\\*\\*\\n\\n```json\\n([\\s\\S]*?)^```$");

    @Test
    void stoneWalkerLoadsWithItsAdvertisedPower(@TempDir Path pack) throws IOException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var guide = Files.readString(RealDatapack.projectPath("docs/guides/getting-started.md")).replace("\r\n", "\n");
        var files = FILE.matcher(guide);
        while (files.find()) {
            Path file = pack.resolve(files.group(1));
            Files.createDirectories(file.getParent());
            Files.writeString(file, files.group(2));
        }

        var layer = ResourceLocation.parse("mypack:origin");
        var entry = ResourceLocation.parse("mypack:my_origin");
        var power = ResourceLocation.parse("mypack:my_origin_scale");
        var layers = new LayerDataManager();
        var json = Files.readString(pack.resolve("data/mypack/origins/origin_layers/origin.json"));
        layers.apply(Map.of(layer, JsonParser.parseString(json).getAsJsonObject()), null, null);
        assertEquals(List.of(entry), layers.getLayer(layer).getAvailableOriginIds());

        try {
            RealDatapack.loadWith(pack);
            var origin = OriginDataManager.INSTANCE.getOrigin(entry);
            assertNotNull(origin, "Tutorial origin was rejected or filtered");
            assertEquals(List.of(power), origin.powers());
            var holder = PowerDataManager.INSTANCE.getPower(power);
            assertNotNull(holder, "Guide references a missing power");
            var config = assertInstanceOf(SizeScalingPower.Config.class, holder.config());
            assertEquals(0.9f, config.scale());
            assertFalse(config.modifyReach());
        } finally {
            RealDatapack.restoreShipped();
        }
    }
}
