package com.cyberday1.neoorigins.client;

import com.cyberday1.neoorigins.network.payload.OpenOriginScreenPayload;
import com.cyberday1.neoorigins.compat.DragonSurvivalCompat;
import com.cyberday1.neoorigins.screen.OriginSelectionScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.cyberday1.neoorigins.client.JoinPicker.View.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

class JoinPickerTest {
    private static final OpenOriginScreenPayload JOIN = new OpenOriginScreenPayload(false, false, List.of());
    private final JoinPicker picker = new JoinPicker();

    private static final class DragonSpeciesScreen extends Screen {
        DragonSpeciesScreen() { super(Component.empty()); }
    }

    @Test
    void onlyTheDragonSpeciesPolicyCanTakePrecedenceOverAnotherScreen() {
        var species = mock(DragonSpeciesScreen.class);
        try (var dragon = mockStatic(DragonSurvivalCompat.class)) {
            assertEquals(BUSY, JoinPicker.classify(species));
            dragon.when(DragonSurvivalCompat::isLoaded).thenReturn(true);
            assertEquals(AVAILABLE, JoinPicker.classify(species));
            assertEquals(BUSY, JoinPicker.classify(mock(Screen.class)));
            assertEquals(PICKER, JoinPicker.classify(mock(OriginSelectionScreen.class)));
            assertEquals(AVAILABLE, JoinPicker.classify(null));
        }
    }

    @Test
    void setupFirstSurvivesRepeatedRequestsAndMultiplePages() {
        assertFalse(picker.request(JOIN, false, BUSY));
        for (int tick = 0; tick < 400; tick++) assertFalse(picker.tick(BUSY));
        assertFalse(picker.request(JOIN, false, BUSY));
        assertFalse(picker.tick(BUSY));
        assertTrue(picker.tick(AVAILABLE));
        assertFalse(picker.tick(PICKER));
        assertFalse(picker.tick(PICKER));
    }

    @Test
    void setupCanAlsoReplaceTheFirstPickerAndReturnToIt() {
        assertTrue(picker.request(JOIN, false, AVAILABLE));
        assertFalse(picker.tick(PICKER));
        assertFalse(picker.tick(BUSY));
        assertFalse(picker.tick(BUSY));
        assertTrue(picker.tick(AVAILABLE));
        assertFalse(picker.tick(PICKER));
    }

    @Test
    void setupRestoringItsParentDoesNotCreateASecondPicker() {
        assertTrue(picker.request(JOIN, false, AVAILABLE));
        assertFalse(picker.tick(BUSY));
        assertFalse(picker.tick(PICKER));
        assertFalse(picker.tick(AVAILABLE));
        assertFalse(picker.active());
    }

    @Test
    void aServerCorrectionCanRefreshAnExistingPickerAfterARefusedChoice() {
        assertTrue(picker.request(JOIN, false, PICKER));
        assertFalse(picker.tick(PICKER));
        assertTrue(picker.request(JOIN, false, PICKER));
    }

    @Test
    void cancelledOpenIsNotRetriedEveryTick() {
        assertTrue(picker.request(JOIN, false, AVAILABLE));
        assertFalse(picker.tick(AVAILABLE));
        assertFalse(picker.active());
        assertFalse(picker.tick(BUSY));
        assertFalse(picker.tick(AVAILABLE));
    }

    @Test
    void explicitRequestsKeepTheirTimingAndSupersedeAnOlderPrompt() {
        for (var request : List.of(
                new OpenOriginScreenPayload(true, false, List.of()),
                new OpenOriginScreenPayload(false, true, List.of()),
                new OpenOriginScreenPayload(false, false, List.of(ResourceLocation.parse("example:layer"))))) {
            assertFalse(picker.request(JOIN, false, BUSY));
            assertTrue(picker.request(request, false, BUSY));
            assertFalse(picker.tick(AVAILABLE));
        }
        assertTrue(picker.request(JOIN, true, BUSY));
        assertFalse(picker.active());
    }

    @Test
    void aPartialSyncKeepsThePromptButCompletionAndCloseCancelIt() {
        var live = ClientOriginState.JOIN_PICKER;
        try {
            assertFalse(live.request(JOIN, false, BUSY));
            ClientOriginState.setOrigins(Map.of(), false);
            assertTrue(live.active());
            ClientOriginState.setOrigins(Map.of(), true);
            assertFalse(live.tick(AVAILABLE));
            assertTrue(live.request(JOIN, false, AVAILABLE));
            ClientOriginState.onPickerClosed();
            assertFalse(live.tick(BUSY));
            assertFalse(live.tick(AVAILABLE));
        } finally {
            ClientOriginState.endSession();
        }
    }

    @Test
    void logoutDropsThePromptBeforeTheNextWorld() {
        var live = ClientOriginState.JOIN_PICKER;
        assertFalse(live.request(JOIN, false, BUSY));
        NeoOriginsClientEvents.onClientPlayerLoggingOut(null);
        assertFalse(live.tick(AVAILABLE));
    }

    @Test
    void aReturningPlayersChoicesCannotBypassSetupOnTheNextServer() {
        var id = ResourceLocation.parse("example:old");
        ClientOriginState.setOrigins(Map.of(id, id), true);
        ClientOriginState.endSession();
        assertFalse(ClientOriginState.isHadAllOrigins());
        assertTrue(ClientOriginState.getOrigins().isEmpty());
    }
}
