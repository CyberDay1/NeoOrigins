package com.cyberday1.neoorigins.client.theme;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.InactiveProfiler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.Optional;

import com.cyberday1.neoorigins.client.NeoOriginsClientConfig;
import com.cyberday1.neoorigins.data.ActiveThemeManager;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.RealDatapack;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A theme naming a panel PNG that no pack ships must draw parchment's panel, not the checkerboard. */
class ThemePanelFallbackTest {

    private static final ResourceLocation ID = ResourceLocation.parse("mypack:my_theme");
    private static final ResourceLocation PANEL = ResourceLocation.parse("mypack:textures/gui/themes/my_theme/panel.png");
    private static final String JSON = "{\"panel_background\": \"" + PANEL + "\", \"name_color\": \"0xFF112233\","
        + " \"texture_width\": 128, \"texture_height\": 64, \"inset_left\": 4}";

    @AfterEach
    void reset() {
        UIThemeManager.INSTANCE.apply(Map.of(), Mockito.mock(ResourceManager.class), InactiveProfiler.INSTANCE);
    }

    @Test
    void renamingTheExampleSelectsItsPanelWithDefaultClientSettings() throws Exception {
        var template = RealDatapack.projectPath("docs/theme-template");
        var descriptor = template.resolve("data/_replace_/neoorigins/active_theme.json");
        var file = template.resolve("assets/_replace_/ui_themes/my_theme.json");
        var id = ResourceLocation.parse("examplepack:dark_woods");
        var panel = ResourceLocation.parse("examplepack:textures/gui/themes/dark_woods/panel.png");
        assertTrue(Files.exists(template.resolve("assets/_replace_/textures/gui/themes/my_theme/PANEL_PNG_GOES_HERE.txt")));
        var selection = JsonParser.parseString(rename(Files.readString(descriptor)));
        var theme = JsonParser.parseString(rename(Files.readString(file)));
        var resources = Mockito.mock(ResourceManager.class);
        var png = new Resource(Mockito.mock(PackResources.class), () -> new ByteArrayInputStream(new byte[0]));
        Mockito.when(resources.getResource(panel)).thenReturn(Optional.of(png));

        class ServerThemes extends ActiveThemeManager {
            void loadSelection() {
                apply(Map.of(ResourceLocation.parse("examplepack:active_theme"), selection),
                    resources, InactiveProfiler.INSTANCE);
            }
        }
        var server = new ServerThemes();
        server.loadSelection();
        assertEquals(id, server.getSelected());
        boolean loaded = InMemoryConfig.loadIfAbsent(NeoOriginsClientConfig.SPEC);
        try {
            assertEquals("", NeoOriginsClientConfig.UI_THEME_OVERRIDE.get());
            assertEquals(false, NeoOriginsClientConfig.isClassicPickerStyle());
            ActiveThemeRegistry.setClientOverride("");
            ActiveThemeRegistry.setServerDeclared(server.getSelected());
            UIThemeManager.INSTANCE.apply(Map.of(id, theme), resources, InactiveProfiler.INSTANCE);
            assertEquals(id, ActiveThemeRegistry.resolve());
            assertEquals(panel, UITheme.current().panelBackground());
        } finally {
            ActiveThemeRegistry.clearServerDeclared();
            if (loaded) InMemoryConfig.unload(NeoOriginsClientConfig.SPEC);
        }
    }

    private static String rename(String text) {
        return text.replace("_replace_", "examplepack").replace("my_theme", "dark_woods");
    }

    @Test
    void missingPanelFallsBackToParchmentPanelAndGeometry() {
        UITheme theme = load(false);
        UITheme parchment = UITheme.PARCHMENT;
        assertEquals(parchment.panelBackground(), theme.panelBackground());
        assertEquals(parchment.textureWidth(), theme.textureWidth());
        assertEquals(parchment.textureHeight(), theme.textureHeight());
        assertEquals(parchment.insetLeft(), theme.insetLeft());
        assertEquals(0xFF112233, theme.nameColor(), "the author's colours must survive the fallback");
    }

    @Test
    void presentPanelIsKept() {
        UITheme theme = load(true);
        assertEquals(PANEL, theme.panelBackground());
        assertEquals(128, theme.textureWidth());
        assertEquals(4, theme.insetLeft());
    }

    @Test
    void flatThemeIsLeftAlone() {
        UITheme flat = new UITheme(PANEL, 0, 0, 0, 0, 0, 0, 0, 0, 0, null, 1, 1, 1, 1, 8, 8, true, 0);
        assertEquals(PANEL, UIThemeManager.withResolvablePanel(ID, flat, p -> false).panelBackground());
    }

    private static UITheme load(boolean panelExists) {
        ResourceManager rm = Mockito.mock(ResourceManager.class);
        Mockito.when(rm.getResource(Mockito.any())).thenReturn(Optional.empty());
        if (panelExists) {
            Resource png = new Resource(Mockito.mock(PackResources.class), () -> new ByteArrayInputStream(new byte[0]));
            Mockito.when(rm.getResource(PANEL)).thenReturn(Optional.of(png));
        }
        Map<ResourceLocation, JsonElement> map = Map.of(ID, JsonParser.parseString(JSON));
        UIThemeManager.INSTANCE.apply(map, rm, InactiveProfiler.INSTANCE);
        return UIThemeManager.get(ID);
    }
}
