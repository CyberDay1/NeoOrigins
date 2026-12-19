package com.cyberday1.neoorigins.screen;

import com.cyberday1.neoorigins.client.NeoOriginsClientConfig;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.screen.model.OriginListEntry;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.Font;
import net.minecraft.resources.Identifier;
import net.neoforged.fml.ModList;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OriginListTest {
    private static OriginListEntry origin(String namespace, String name) {
        return OriginListEntry.origin(Identifier.fromNamespaceAndPath(namespace, name), name, namespace);
    }

    @Test
    void packNamesCanMatchWithoutSharingCollapsedStateOrAffectingFlatSorts() {
        var first = OriginListEntry.header("one", "Same name");
        var second = OriginListEntry.header("two", "Same name");
        var a = origin("one", "human");
        var b = origin("two", "mage");
        var rows = List.of(first, a, second, b);
        var groups = new OriginListSections();
        var shown = new ArrayList<OriginListEntry>();
        groups.filter(rows, "", shown);
        assertEquals(rows, shown);
        groups.toggle("one");
        groups.filter(rows, "", shown);
        assertEquals(List.of(first, second, b), shown);
        groups.filter(List.of(a, b), "", shown);
        assertEquals(List.of(a, b), shown);
        groups.toggle("two");
        groups.filter(rows, "", shown);
        assertEquals(List.of(first, second), shown);
        groups.reset();
        groups.filter(rows, "", shown);
        assertEquals(rows, shown);
    }

    @Test
    void searchingClosedPacksShowsMatchesAndRestoresBrowsingFolds() {
        var header = OriginListEntry.header("one", "One");
        var match = origin("one", "light_mage");
        var other = origin("two", "human");
        var rows = List.of(header, origin("one", "wolf"), match, OriginListEntry.header("two", "Two"), other);
        var groups = new OriginListSections();
        var shown = new ArrayList<OriginListEntry>();
        groups.toggle("one");
        groups.filter(rows, "MAGE", shown);
        assertEquals(List.of(header, match), shown);
        groups.toggle("one");
        groups.filter(rows, "MAGE", shown);
        assertEquals(List.of(header), shown);
        groups.filter(rows, "light", shown);
        assertEquals(List.of(header, match), shown);
        groups.filter(rows, "missing", shown);
        assertTrue(shown.isEmpty());
        groups.filter(rows, "", shown);
        assertEquals(List.of(header, rows.get(3), other), shown);
    }

    @Test
    void realPackHeadingKeepsSelectionAndTheRandomPoolWhenPressedTwice() {
        RealDatapack.load();
        var shipped = RealDatapack.layers();
        var manager = LayerDataManager.INSTANCE;
        var layers = manager.getLayers();
        var sorted = manager.getSortedLayers();
        boolean admin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        boolean toggles = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
        boolean client = InMemoryConfig.loadIfAbsent(NeoOriginsClientConfig.SPEC);
        try (var loader = Mockito.mockStatic(ModList.class)) {
            var mods = Mockito.mock(ModList.class);
            loader.when(ModList::get).thenReturn(mods);
            manager.setClientData(shipped.getLayers(), shipped.getSortedLayers());
            var picker = new OriginSelectionPresenter();
            picker.setForceReselect(true);
            picker.setScopedLayers(List.of(Identifier.fromNamespaceAndPath("neoorigins", "origin")));
            picker.setSortMode(OriginSelectionPresenter.SortMode.CLASS);
            assertTrue(picker.init());
            picker.buildRows();
            var original = List.copyOf(picker.filteredRows());
            var eligible = List.copyOf(picker.allOriginIds());
            var first = original.getFirst();
            assertTrue(first.isSectionHeader());
            var id = original.get(1).id();
            picker.select(id);
            var font = Mockito.mock(Font.class);
            for (boolean closed : new boolean[]{true, false}) {
                var heading = new OriginSectionButton(font, 10, 20, 90, 19, first.displayName(),
                    picker.sectionCollapsed(first.namespace()), b -> picker.toggleSection(first.namespace()));
                heading.onPress(new MouseButtonEvent(0, 0, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)));
                assertEquals(closed, picker.sectionCollapsed(first.namespace()));
                assertEquals(id, picker.selectedOriginId());
                assertEquals(eligible, picker.allOriginIds());
                assertEquals(first, picker.filteredRows().getFirst());
                assertEquals(!closed, picker.filteredRows().contains(original.get(1)));
            }
            assertEquals(original, picker.filteredRows());
        } finally {
            manager.setClientData(layers, sorted);
            if (client) InMemoryConfig.unload(NeoOriginsClientConfig.SPEC);
            if (toggles) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
            if (admin) InMemoryConfig.unload(AdminConfig.SPEC);
        }
    }

    @Test
    void scrollTrackIsOnlyActiveForOverflowAndClampsAfterCollapse() {
        for (int rows : new int[]{0, 3, 10}) {
            var bar = new OriginListScrollbar(40, 20, 150, 10, rows, 317);
            assertFalse(bar.shown());
            assertFalse(bar.contains(41, 60));
            assertEquals(0, bar.offset());
            assertEquals(0, bar.offsetAt(120, 0));
        }
        var bar = new OriginListScrollbar(40, 20, 150, 10, 13, 317);
        assertEquals(3, bar.offset());
        assertEquals(170, bar.thumbTop() + bar.thumbHeight());
        assertFalse(bar.contains(37, 26));
        assertTrue(bar.contains(41, 20));
        assertFalse(bar.contains(41, 170));
        assertFalse(bar.contains(46, 85));
    }

    @Test
    void thumbGrabAndTrackClicksReachBothEndsEvenWithThousandsOfOrigins() {
        var bar = new OriginListScrollbar(25, 100, 120, 10, 100, 0);
        assertEquals(12, bar.thumbHeight());
        assertEquals(45, bar.offsetAt(160, bar.grabOffset(160)));
        for (int offset : new int[]{0, 1, 123, 4096, 9989, 9990}) {
            var many = new OriginListScrollbar(25, 100, 120, 10, 10000, offset);
            assertEquals(10, many.thumbHeight());
            double mouse = many.thumbTop() + 7.5;
            double grab = many.grabOffset(mouse);
            assertEquals(offset, many.offsetAt(mouse, grab));
            assertEquals(0, many.offsetAt(-40, grab));
            assertEquals(9990, many.offsetAt(360, grab));
        }
    }
}
