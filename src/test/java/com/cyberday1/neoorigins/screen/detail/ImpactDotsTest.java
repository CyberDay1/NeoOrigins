package com.cyberday1.neoorigins.screen.detail;

import com.cyberday1.neoorigins.api.origin.Impact;
import com.cyberday1.neoorigins.client.NeoOriginsClientConfig;
import com.cyberday1.neoorigins.client.theme.UITheme;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;

/** #168: the row has one dot per impact level, so High fills all of it. */
class ImpactDotsTest {

    private boolean loadedClient;

    @BeforeEach
    void config() {
        loadedClient = InMemoryConfig.loadIfAbsent(NeoOriginsClientConfig.SPEC);
    }

    @AfterEach
    void tearDown() {
        if (loadedClient) InMemoryConfig.unload(NeoOriginsClientConfig.SPEC);
    }

    private static void assertDots(Impact impact, int filled, int empty) {
        GuiGraphicsExtractor g = Mockito.mock(GuiGraphicsExtractor.class);
        int width = OriginDetailPanel.drawImpactDots(g, 100, 10, impact);
        UITheme theme = UITheme.current();
        Mockito.verify(g, Mockito.times(filled)).fill(anyInt(), anyInt(), anyInt(), anyInt(), eq(theme.accentColor()));
        Mockito.verify(g, Mockito.times(empty)).fill(anyInt(), anyInt(), anyInt(), anyInt(), eq(theme.borderColor()));
        assertEquals(21, width);
    }

    @Test
    void highFillsEveryDot() {
        assertDots(Impact.NONE, 0, 3);
        assertDots(Impact.LOW, 1, 2);
        assertDots(Impact.HIGH, 3, 0);
    }
}
