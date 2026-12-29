package com.cyberday1.neoorigins.screen;

import com.cyberday1.neoorigins.api.origin.ConditionedOrigin;
import com.cyberday1.neoorigins.api.origin.Impact;
import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.api.origin.OriginCondition;
import com.cyberday1.neoorigins.api.origin.OriginLayer;
import com.cyberday1.neoorigins.client.ClientOriginClaims;
import com.cyberday1.neoorigins.client.ClientOriginState;
import com.cyberday1.neoorigins.client.NeoOriginsClientConfig;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class OriginRepickTest {
    private static final Identifier LAYER = Identifier.parse("neoorigins:origin");
    private static final Identifier FOX = Identifier.parse("thorigins:fox");
    private static final Identifier HIDDEN = Identifier.parse("test:hidden");
    private final Map<Identifier, Origin> oldOrigins = OriginDataManager.INSTANCE.getOrigins();
    private final Map<Identifier, OriginLayer> oldLayers = LayerDataManager.INSTANCE.getLayers();
    private final List<OriginLayer> oldOrder = LayerDataManager.INSTANCE.getSortedLayers();
    private final Map<Identifier, Identifier> oldChoices = ClientOriginState.getOrigins();
    private final boolean completed = ClientOriginState.isHadAllOrigins();
    private boolean clientConfig;

    @BeforeEach
    void loadLayer() {
        clientConfig = InMemoryConfig.loadIfAbsent(NeoOriginsClientConfig.SPEC);
        // Fox sorts past the first visible page of a small window.
        Map<Identifier, Origin> origins = new LinkedHashMap<>();
        for (int i = 0; i < 20; i++) {
            var id = Identifier.parse("test:choice_" + i);
            origins.put(id, origin(id, i));
        }
        origins.put(FOX, origin(FOX, 50));
        origins.put(HIDDEN, origin(HIDDEN, 51));
        var entries = origins.keySet().stream().map(id -> new ConditionedOrigin(id, Optional.empty())).toList();
        var layer = new OriginLayer(LAYER, 0, entries, true, Component.literal("Origin"),
            true, Optional.empty(), false, false, List.of());
        OriginDataManager.INSTANCE.setClientData(origins);
        LayerDataManager.INSTANCE.setClientData(Map.of(LAYER, layer), List.of(layer));
        ClientOriginState.setOrigins(Map.of(LAYER, FOX), true);
    }

    private static Origin origin(Identifier id, int order) {
        return new Origin(id, List.of(), ItemStack.EMPTY, Impact.NONE, order, id.equals(HIDDEN), false,
            Component.literal(id.getPath()), Component.empty(), List.of(), Optional.empty(),
            List.of(), Optional.empty(), Optional.empty());
    }

    @AfterEach
    void restore() {
        ClientOriginState.setLayerUnlocks(Set.of());
        ClientOriginClaims.clear();
        ClientOriginState.setOrigins(oldChoices, completed);
        LayerDataManager.INSTANCE.setClientData(oldLayers, oldOrder);
        OriginDataManager.INSTANCE.setClientData(oldOrigins);
        if (clientConfig) InMemoryConfig.unload(NeoOriginsClientConfig.SPEC);
    }

    @Test
    void anOrbCloseCancelsOnlyWhenNoFinalChoiceWasSent() {
        for (boolean force : List.of(false, true)) {
            var picker = new OriginSelectionPresenter();
            picker.setForceReselect(force);
            picker.setScopedLayers(List.of(LAYER));
            assertTrue(picker.init());
            picker.buildRows();
            assertTrue(PickerCloseBehaviour.shouldCloseOnEsc(true, picker));
            assertFalse(picker.confirmedFinalChoice(), "Escape must still cancel a pending payment");
            try (var network = Mockito.mockStatic(ClientPacketDistributor.class)) {
                picker.select(FOX);
                assertFalse(picker.confirm());
                assertTrue(picker.confirmedFinalChoice(), "do not cancel a retry after the final choice");
            }
        }
    }

    @Test
    void hiddenBodySizeNeedsAnExplicitScopeAndEscapeReleasesTheGrant() {
        var id = Identifier.parse("thorigins:foxsize");
        var option = Identifier.parse("test:choice_0");
        var size = new OriginLayer(id, 2, List.of(new ConditionedOrigin(option, Optional.empty())),
            true, Component.literal("Size"), false, Optional.empty(), true, true, List.of());
        LayerDataManager.INSTANCE.setClientData(Map.of(id, size), List.of(size));
        var ordinary = new OriginSelectionPresenter();
        ordinary.setForceReselect(true);
        assertFalse(ordinary.init());
        var picker = new OriginSelectionPresenter();
        picker.setForceReselect(true);
        picker.setScopedLayers(List.of(id));
        assertTrue(picker.init());
        picker.buildRows();
        assertEquals(List.of(option), picker.allOriginIds());
        assertTrue(picker.cancelledReselection());
        assertTrue(PickerCloseBehaviour.shouldCloseOnEsc(false, picker));
        try (var network = Mockito.mockStatic(ClientPacketDistributor.class)) {
            picker.select(option);
            assertFalse(picker.confirm());
            assertFalse(picker.cancelledReselection());
        }
    }

    @Test
    void switchingToAnUnchoosableParentRequiresConfirmingAFormEvenIfUnchanged() {
        var forms = Identifier.parse("thorigins:origin");
        var base = Identifier.parse("test:choice_0");
        var parent = new OriginCondition.Or(List.of(new OriginCondition.OriginCheck(LAYER, FOX, false),
            new OriginCondition.OriginCheck(LAYER, HIDDEN, false)));
        var child = new OriginLayer(forms, 2, List.of(new ConditionedOrigin(base, Optional.of(parent))),
            true, Component.literal("Form"), false, Optional.empty(), true, false, List.of());
        LayerDataManager.INSTANCE.setClientData(Map.of(forms, child), List.of(child));
        ClientOriginState.setOrigins(Map.of(LAYER, FOX, forms, base), true);
        var picker = new OriginSelectionPresenter();
        picker.setScopedLayers(List.of(forms));
        picker.setForceReselect(true);
        assertTrue(picker.init());
        picker.buildRows();
        assertTrue(PickerCloseBehaviour.shouldCloseOnEsc(false, picker));
        ClientOriginState.setOrigins(Map.of(LAYER, HIDDEN, forms, base), true);
        assertFalse(PickerCloseBehaviour.shouldCloseOnEsc(false, picker));
        assertTrue(PickerCloseBehaviour.shouldCloseOnEsc(true, picker));
        ClientOriginClaims.set(Map.of(forms, Map.of(base, "Rival")));
        assertTrue(PickerCloseBehaviour.shouldCloseOnEsc(false, picker), "cannot require a claimed choice");
        ClientOriginClaims.clear();
        try (var network = Mockito.mockStatic(ClientPacketDistributor.class)) {
            assertFalse(picker.confirm());
            network.verify(() -> ClientPacketDistributor.sendToServer(
                new com.cyberday1.neoorigins.network.payload.ChooseOriginPayload(forms, base)));
            assertTrue(PickerCloseBehaviour.shouldCloseOnEsc(false, picker));
        }
    }

    @Test
    void automaticDefaultSkipsTheInitialWalkButCanAlwaysBePickedInAScopedGui() {
        var id = Identifier.parse("thorigins:origin");
        var base = Identifier.parse("test:choice_0");
        var fire = Identifier.parse("test:choice_1");
        var parent = new OriginCondition.OriginCheck(LAYER, FOX, false);
        var unlock = new OriginCondition.Advancement(Identifier.parse("test:unlock"), false);
        var layer = new OriginLayer(id, 2, List.of(
            new ConditionedOrigin(base, Optional.of(parent)),
            new ConditionedOrigin(fire, Optional.of(new OriginCondition.And(List.of(parent, unlock))))),
            true, Component.literal("Form"), false, Optional.empty(), true, false, List.of());
        var main = LayerDataManager.INSTANCE.getLayer(LAYER);
        LayerDataManager.INSTANCE.setClientData(Map.of(LAYER, main, id, layer), List.of(main, layer));
        ClientOriginState.setOrigins(Map.of(LAYER, FOX), false);
        assertFalse(new OriginSelectionPresenter().init(), "the server assigns the sole default on the first walk");
        ClientOriginState.setOrigins(Map.of(LAYER, FOX, id, base), true);
        var picker = new OriginSelectionPresenter();
        picker.setScopedLayers(List.of(id));
        picker.setForceReselect(true);
        assertTrue(picker.init());
        picker.buildRows();
        assertEquals(List.of(base), picker.allOriginIds());
        assertEquals(base, picker.selectedOriginId());
        assertTrue(picker.canConfirm());

        ClientOriginState.setLayerUnlocks(Set.of(unlock.toJson().toString()));
        picker.buildRows();
        assertEquals(List.of(base, fire), picker.allOriginIds());
        ClientOriginState.setOrigins(Map.of(LAYER, Identifier.parse("test:choice_2")), true);
        picker.buildRows();
        assertEquals(List.of(), picker.allOriginIds(), "unlock does not bypass a change of parent");
        assertFalse(picker.canConfirm());
    }

    @Test
    void orbReopensWithTheCurrentRowVisibleAndSelected() throws Exception {
        // Screen takes its final font from the running client.
        var client = Mockito.mock(Minecraft.class);
        var font = Minecraft.class.getDeclaredField("font");
        font.setAccessible(true);
        font.set(client, Mockito.mock(Font.class, inv -> inv.getMethod().getReturnType() == String.class
            ? inv.getArgument(0) : Mockito.RETURNS_DEFAULTS.answer(inv)));
        OriginSelectionScreen screen;
        try (var running = Mockito.mockStatic(Minecraft.class)) {
            running.when(Minecraft::getInstance).thenReturn(client);
            screen = new OriginSelectionScreen(true, true, List.of(LAYER)) {
                {
                    width = 360;
                    height = 240;
                    init();
                }
            };
        }
        var buttons = screen.children().stream().filter(OriginButton.class::isInstance)
            .map(OriginButton.class::cast).toList();
        assertTrue(buttons.size() < 20);
        assertEquals(List.of(FOX), buttons.stream().filter(OriginButton::isSelected)
            .map(b -> b.getOrigin().id()).toList());
    }

    @Test
    void guiRestoresTheCurrentPickAndRespectsSearchAndSubsequentChoices() {
        for (var scope : List.of(List.<Identifier>of(), List.of(Identifier.parse("origins:origin")))) {
            var picker = new OriginSelectionPresenter();
            picker.setScopedLayers(scope);
            picker.setForceReselect(true);
            assertTrue(picker.init());
            picker.buildRows();
            assertEquals(FOX, picker.selectedOriginId());
            assertEquals(FOX, picker.filteredRows().get(picker.listScrollOffset()).id());
            assertTrue(picker.canConfirm());
            picker.setSearch("fox");
            assertEquals(1, picker.filteredRows().size());
            assertEquals(FOX, picker.filteredRows().getFirst().id());
            var next = picker.allOriginIds().getFirst();
            picker.select(next);
            picker.setSortMode(OriginSelectionPresenter.SortMode.NAME_DESC);
            picker.buildRows();
            assertEquals(next, picker.selectedOriginId());
            assertEquals(FOX, ClientOriginState.getOrigin(LAYER));
        }
    }

    @Test
    void repickingCannotRestoreMissingOrUnchoosableOriginsOrBypassClaims() {
        for (var id : List.of(HIDDEN, Identifier.parse("test:removed"))) {
            ClientOriginState.setOrigins(Map.of(LAYER, id), true);
            var picker = new OriginSelectionPresenter();
            picker.setForceReselect(true);
            assertTrue(picker.init());
            picker.buildRows();
            assertFalse(picker.allOriginIds().contains(id));
            assertNull(picker.selectedOriginId());
            assertFalse(picker.canConfirm());
        }

        ClientOriginState.setOrigins(Map.of(LAYER, FOX), true);
        ClientOriginClaims.set(Map.of(LAYER, Map.of(FOX, "Rival")));
        var picker = new OriginSelectionPresenter();
        picker.setForceReselect(true);
        assertTrue(picker.init());
        picker.buildRows();
        assertTrue(picker.allOriginIds().contains(FOX));
        assertFalse(picker.canConfirm());
    }
}
