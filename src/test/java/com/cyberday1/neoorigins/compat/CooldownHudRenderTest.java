package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * #161: a cooldown power's hud_render reads label and color. neoorigins:cooldown
 * draws the native bar unless a sprite field is set; origins:/apace: keep the
 * Apoli sprite bar once hud_render is present.
 */
class CooldownHudRenderTest {

    private static final String KEY = "testpack:t_vampire_notice_cooldown";

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        LegacyPowerTypeAliases.bootstrap();
    }

    @AfterEach
    void tearDown() {
        CompatAttachments.clearResourceMeta();
        CompatAttachments.clearCooldownDurations();
    }

    /** Through the loader's own pre-pass (salvage), then the Route B handler. */
    private static CompatAttachments.ResourceMeta load(String body) {
        JsonObject json = JsonParser.parseString(body).getAsJsonObject();
        OriginsFormatDetector.canonicalizePowerType(json);
        String type = OriginsFormatDetector.salvageLegacyPowerSpelling(json);
        assertNotNull(OriginsCompatPowerLoader.compileForTest(ResourceLocation.parse(KEY), type, json));
        return CompatAttachments.getResourceMeta(KEY);
    }

    @Test
    void theReportersPowerGetsItsLabelColourAndANativeBar() {
        var meta = load("""
            {"type": "neoorigins:cooldown", "cooldown": 100,
             "hud_render": {"label": "Noticed Cooldown", "color": "#0000FF"}}""");
        assertEquals("Noticed Cooldown", meta.label());
        assertEquals(0xFF0000FF, meta.color());
        assertEquals(-1, meta.barIndex(), "neoorigins:cooldown draws the native bar");
        assertEquals(-1, meta.iconIndex());
    }

    @Test
    void aSpriteFieldOptsNeoOriginsCooldownIntoTheSpriteBar() {
        var meta = load("""
            {"type": "neoorigins:cooldown", "cooldown": 100, "hud_render": {"bar_index": 3}}""");
        assertEquals(3, meta.barIndex());
        assertEquals(0, meta.iconIndex());
    }

    @Test
    void apoliSpellingsKeepTheSpriteDefault() {
        for (String type : new String[] {"origins:cooldown", "apoli:cooldown", "apace:cooldown"}) {
            var meta = load("{\"type\": \"" + type + "\", \"cooldown\": 100, \"hud_render\": {}}");
            assertEquals(0, meta.barIndex(), type);
            assertEquals(0, meta.iconIndex(), type);
            tearDown();
        }
    }

    @Test
    void noLabelFallsBackToTheFileName() {
        var meta = load("{\"type\": \"origins:cooldown\", \"cooldown\": 100}");
        assertEquals("T Vampire Notice Cooldown", meta.label());
        assertEquals(-1, meta.barIndex(), "no hud_render keeps the native bar, as before");
    }
}
