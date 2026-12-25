package com.cyberday1.neoorigins.client;

import com.cyberday1.neoorigins.network.payload.SyncResourcePayload;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;

/**
 * The real HUD editor, without a window, against the HUD's own layout: bars
 * the HUD draws sit where the HUD draws them, a bar the HUD hides is shown
 * dimmed without moving the others, every bar is drawn by the overlay's own
 * per-bar code with the client's label and value switches, a click on any
 * drawn part of a bar grabs it, and closing pins only the bars dragged
 * (Deano 12-10).
 *
 * <p>26.x: Screen's constructor reads {@code Minecraft.getInstance().font}, so a
 * mock Minecraft (with a Gui whose Hud reports no left stack yet) stands in; the
 * GUI is a {@link GuiGraphicsExtractor}, blits take a render pipeline, text is
 * {@code text(...)}, and mouse handlers take {@link MouseButtonEvent}s.
 */
class ResourceHudEditorLayoutTest {

    static final int W = 640, H = 360;
    static final String LOW = "test:a_low", MID = "test:b_mid", TOP = "test:c_top";
    static final Identifier SHEET = Identifier.fromNamespaceAndPath("neoorigins", "textures/gui/resource_bar.png");

    private boolean loadedClient;

    private static Minecraft previous;
    private static boolean swapped;

    @BeforeAll
    static void boot() throws ReflectiveOperationException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Field instance = Minecraft.class.getDeclaredField("instance");
        instance.setAccessible(true);
        previous = (Minecraft) instance.get(null);
        Minecraft mc = Mockito.mock(Minecraft.class);
        setField(Minecraft.class, mc, "font", font());
        Gui gui = Mockito.mock(Gui.class);
        setField(Gui.class, gui, "hud", Mockito.mock(Hud.class));   // leftHeight 0: before the first HUD frame
        setField(Minecraft.class, mc, "gui", gui);
        Mockito.when(mc.getWindow()).thenReturn(Mockito.mock(Window.class));
        instance.set(null, mc);
        swapped = true;
    }

    @AfterAll
    static void restore() throws ReflectiveOperationException {
        if (!swapped) return;
        Field instance = Minecraft.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, previous);
    }

    private static void setField(Class<?> owner, Object target, String name, Object value)
            throws ReflectiveOperationException {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    static MouseButtonEvent left(double x, double y) {
        return new MouseButtonEvent(x, y, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
    }

    @BeforeEach
    void fresh() {
        loadedClient = InMemoryConfig.loadIfAbsent(NeoOriginsClientConfig.SPEC);
        ClientResourceState.clear();
    }

    @AfterEach
    void tearDown() {
        NeoOriginsClientConfig.SHOW_RESOURCE_LABELS.set(true);
        NeoOriginsClientConfig.SHOW_RESOURCE_VALUES.set(true);
        if (loadedClient) InMemoryConfig.unload(NeoOriginsClientConfig.SPEC);
        ResourceHudPositions.resetLinks();
        for (String k : List.of(LOW, MID, TOP)) {
            ResourceHudPositions.remove(k);
            ResourceHudPositions.setBarScale(k, 1.0f);
            ResourceHudPositions.setBarLabel(k, null);
            ResourceHudPositions.setBarValue(k, null);
        }
        ClientResourceState.clear();
    }

    /** A font 6 px per character, so text has a width. */
    static Font font() {
        return Mockito.mock(Font.class, inv -> inv.getMethod().getName().equals("width")
            && inv.getArguments().length == 1 && inv.getArgument(0) instanceof String str
            ? str.length() * 6 : Mockito.RETURNS_DEFAULTS.answer(inv));
    }

    static final class Editor extends ResourceHudEditorScreen {
        Editor() {
            this.width = W;
            this.height = H;
            init();
        }

        Font textFont() { return font; }

        void pressSplit() {
            button("screen.neoorigins.hud_editor.split").onPress(left(0, 0));
        }

        /** The button whose label is the translation {@code key}, with its arguments. */
        net.minecraft.client.gui.components.Button button(String key) {
            return children().stream()
                .filter(c -> c instanceof net.minecraft.client.gui.components.Button b
                    && b.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
                    && t.getKey().equals(key))
                .map(c -> (net.minecraft.client.gui.components.Button) c)
                .findFirst().orElseThrow();
        }

        /** Clicks a bar without moving it, which selects it. */
        boolean shift;
        @Override boolean aligning() { return shift; }

        void select(String id) {
            int[] a = barAnchor(id);
            mouseClicked(left(a[0] + 5, a[1]), false);
            mouseReleased(left(a[0] + 5, a[1]));
        }
    }

    static SyncResourcePayload.Entry sprite(int value, String label) {
        return new SyncResourcePayload.Entry(value, 0, 100, label, 0xFF55AAFF, 0, 0, "", "", 0, 0, false, false);
    }

    /** Three sprite bars; the middle one full after a spend, so the HUD hides it. */
    static void threeBarsMiddleHidden() {
        Map<String, SyncResourcePayload.Entry> in = new LinkedHashMap<>();
        in.put(LOW, sprite(50, "Low"));
        in.put(MID, sprite(40, "Mid"));
        in.put(TOP, sprite(30, "Top"));
        ClientResourceState.apply(in);
        ClientResourceState.applyValues(Map.of(MID, 100));   // spent, then refilled
    }

    static List<ResourceHudOverlay.Placed> hud() {
        return ResourceHudOverlay.layout(List.copyOf(ClientResourceState.getResources().entrySet()),
            W, H, ResourceHudOverlay.defaultBaseY(0, H));
    }

    static int[] at(ResourceHudOverlay.Placed p) { return new int[]{p.x(), p.y()}; }

    private static SyncResourcePayload.Entry points(int row) {
        return new SyncResourcePayload.Entry(0, 0, 7, "Points", 0xFF55AAFF, row, 0,
            "origins:textures/gui/community/spiderkolo/resource_bar_points_01.png", "", 0, 0, true, false);
    }

    @Test
    void onlyTheTwoFoxIndicatorsHideAtZeroAndShowWholeIconsWithoutText() {
        String hits = "thorigins:fox/thhunt_hit_counter", magnets = "thorigins:fox/thdash_magnet_icons";
        String other = "other:fox/thhunt_hit_counter";
        ClientResourceState.apply(Map.of(hits, points(10), magnets, points(15), other, points(10)));
        var empty = hud();
        assertEquals(List.of(other), empty.stream().map(ResourceHudOverlay.Placed::key).toList());
        assertTrue(empty.getFirst().bar().label());
        assertTrue(empty.getFirst().bar().readout());

        Editor editor = new Editor();
        editor.select(hits);
        assertTrue(editor.button("screen.neoorigins.hud_editor.link").visible, "empty preview is selectable");
        assertFalse(editor.button("screen.neoorigins.hud_editor.name").visible);
        assertFalse(editor.button("screen.neoorigins.hud_editor.count").visible);

        ClientResourceState.applyValues(Map.of(hits, 1, magnets, 7));
        var active = hud();
        assertEquals(3, active.size());
        for (var p : active) {
            if (p.key().equals(other)) continue;
            assertFalse(p.bar().label());
            assertFalse(p.bar().readout());
            int width = p.key().equals(hits) ? 10 : 70;
            assertArrayEquals(new int[]{0, -2, width, 6},
                ResourceHudOverlay.barBounds(editor.textFont(), p.res(), p.bar(), 0, 0));
        }
        ClientResourceState.applyValues(Map.of(hits, 0));
        assertEquals(List.of(other, magnets), hud().stream().map(ResourceHudOverlay.Placed::key).toList());
        ClientResourceState.applyValues(Map.of(magnets, 0));
        assertEquals(empty, hud());
    }

    @Test
    void visibleBarsSitWhereTheHudDrawsThemAndAHiddenOneMovesNothing() {
        threeBarsMiddleHidden();
        var hud = hud();
        assertEquals(List.of(LOW, TOP), hud.stream().map(ResourceHudOverlay.Placed::key).toList(), "the HUD hides MID");

        Editor e = new Editor();
        assertArrayEquals(at(hud.get(0)), e.barAnchor(LOW));
        assertArrayEquals(at(hud.get(1)), e.barAnchor(TOP), "the hidden bar holds no slot under TOP");

        int[] mid = e.barAnchor(MID);
        assertNotNull(mid, "a hidden bar is still in the editor, to be placed");
        var top = hud.get(1);
        int[] midBox = ResourceHudOverlay.barBounds(e.textFont(), ClientResourceState.getResources().get(MID),
            ResourceHudOverlay.stackBar(MID, ClientResourceState.getResources().get(MID), false), mid[0], mid[1]);
        int[] topBox = ResourceHudOverlay.barBounds(e.textFont(), top.res(), top.bar(), top.x(), top.y());
        assertTrue(midBox[3] < topBox[1], "parked above the drawn stack, clear of TOP: "
            + midBox[3] + " vs " + topBox[1]);
    }

    private static void link(Editor e, String lower, String upper) {
        e.select(lower);
        e.button("screen.neoorigins.hud_editor.link").onPress(left(0, 0));
        e.select(upper);
    }

    @Test
    void hiddenAndScaledMembersNearTheEdgeStayInOrderAndOnScreen() {
        threeBarsMiddleHidden();
        ResourceHudPositions.set(LOW, 0.2f, 0.01f);
        ResourceHudPositions.setBarScale(TOP, 2.0f);
        var links = ResourceHudPositions.links();
        links.link(LOW, MID);
        links.link(LOW, TOP);
        Editor e = new Editor();
        for (var p : hud()) assertTrue(p.y() >= p.bar().scaledTop());
        assertTrue(e.barAnchor(TOP)[1] < e.barAnchor(MID)[1]);
        assertTrue(e.barAnchor(MID)[1] < e.barAnchor(LOW)[1]);
        assertArrayEquals(at(hud().getLast()), e.barAnchor(TOP), "top edge clamps the whole preview");
    }

    @Test
    void cancellingLinkKeepsTheOriginalPositions() {
        threeBarsMiddleHidden();
        ResourceHudPositions.set(TOP, 0.1f, 0.5f);
        Editor e = new Editor();
        int[] anchor = e.barAnchor(TOP);
        e.select(TOP);
        e.button("screen.neoorigins.hud_editor.link").onPress(left(0, 0));
        e.button("gui.cancel").onPress(left(0, 0));
        e.select(LOW);
        assertTrue(ResourceHudPositions.links().stacks().isEmpty());
        assertArrayEquals(anchor, e.barAnchor(TOP));
    }

    @Test
    void linkAndDragByAnUpperBarThenDetachTheBase() {
        threeBarsMiddleHidden();
        Editor e = new Editor();
        link(e, LOW, MID);
        link(e, LOW, TOP);
        assertEquals(List.of(LOW, MID, TOP), ResourceHudPositions.links().members(MID));
        assertNull(ResourceHudPositions.get(LOW), "linking alone keeps an automatic base");
        int[] base = e.barAnchor(LOW);
        int[] a = e.barAnchor(TOP);
        assertTrue(e.mouseClicked(left(a[0] + 5, a[1]), false));
        assertTrue(e.mouseDragged(left(a[0] + 55, a[1] - 30), 50, -30));
        e.mouseReleased(left(a[0] + 55, a[1] - 30));
        e.commitLayout();
        assertArrayEquals(new int[]{base[0] + 50, base[1] - 30}, e.barAnchor(LOW));
        assertArrayEquals(new int[]{a[0] + 50, a[1] - 30}, e.barAnchor(TOP));
        assertNull(ResourceHudPositions.get(TOP), "one shared anchor");
        assertArrayEquals(at(hud().getFirst()), e.barAnchor(LOW));
        assertTrue(e.barAnchor(TOP)[1] < e.barAnchor(MID)[1]);
        assertTrue(e.barAnchor(MID)[1] < e.barAnchor(LOW)[1]);
        assertTrue(hud().getLast().y() > e.barAnchor(TOP)[1], "hidden middle collapses during play");
        Editor reopened = new Editor();
        reopened.pressSplit();
        for (String id : List.of(LOW, MID, TOP)) assertArrayEquals(e.barAnchor(id), reopened.barAnchor(id));
        reopened.select(LOW);
        reopened.button("screen.neoorigins.hud_editor.unlink").onPress(left(0, 0));
        assertNull(ResourceHudPositions.get(LOW));
        assertEquals(List.of(MID, TOP), ResourceHudPositions.links().members(TOP));
        assertArrayEquals(new int[]{base[0] + 50, base[1] - 30}, reopened.barAnchor(MID));
        assertArrayEquals(reopened.barAnchor(MID), at(hud().stream().filter(p -> p.key().equals(TOP)).findFirst().orElseThrow()),
            "a hidden new base cannot leave a gameplay gap");
        ResourceHudPositions.setSplitCooldown(false);
    }

    @Test
    void aPinnedStackClosesEitherGapAndPreservesOrderAcrossMissingResources() {
        threeBarsMiddleHidden();
        ResourceHudPositions.set(LOW, 0.25f, 0.5f);
        ResourceHudPositions.setBarScale(TOP, 1.5f);
        ResourceHudPositions.setBarLabel(MID, false);
        ResourceHudPositions.setBarValue(TOP, false);
        var links = ResourceHudPositions.links();
        links.link(LOW, TOP);
        links.link(TOP, MID);
        assertEquals(List.of(LOW, TOP, MID), links.members(MID));
        for (int mask = 0; mask < 8; mask++) {
            var order = List.of(LOW, TOP, MID);
            for (int i = 0; i < order.size(); i++) {
                ClientResourceState.applyValues(Map.of(order.get(i), (mask & (1 << i)) == 0 ? 100 : 30));
            }
            var shown = hud();
            assertEquals(Integer.bitCount(mask), shown.size());
            Editor e = new Editor();
            assertEquals(H / 2, e.barAnchor(LOW)[1]);
            assertTrue(e.barAnchor(LOW)[1] > e.barAnchor(TOP)[1]);
            assertTrue(e.barAnchor(TOP)[1] > e.barAnchor(MID)[1]);
            ResourceBarStacking.Bar previous = null;
            int y = H / 2;
            for (String id : order) {
                var row = shown.stream().filter(p -> p.key().equals(id)).findFirst();
                if (row.isEmpty()) continue;
                var bar = row.get().bar();
                if (previous != null) y -= ResourceBarStacking.stride(previous, bar);
                assertArrayEquals(new int[]{W / 4, y}, at(row.get()));
                if (mask == 7) assertArrayEquals(at(row.get()), e.barAnchor(id));
                previous = bar;
            }
        }
        ClientResourceState.clear();
        ClientResourceState.apply(Map.of(TOP, sprite(35, "Top")));
        assertArrayEquals(new int[]{W / 4, H / 2}, at(hud().getFirst()));
        assertEquals(List.of(LOW, TOP, MID), links.members(TOP));
    }

    @Test
    void whenNothingIsHiddenTheEditorStackIsTheHudStack() {
        Map<String, SyncResourcePayload.Entry> in = new LinkedHashMap<>();
        in.put(LOW, sprite(50, "Low"));
        in.put(MID, sprite(40, ""));
        in.put(TOP, sprite(30, "Top"));
        ClientResourceState.apply(in);
        Editor e = new Editor();
        for (var p : hud()) assertArrayEquals(at(p), e.barAnchor(p.key()), p.key());
    }

    @Test
    void barsAreDrawnByTheOverlaysCodeAndAHiddenOneIsDimmed() {
        threeBarsMiddleHidden();
        Editor e = new Editor();
        GuiGraphicsExtractor g = Mockito.mock(GuiGraphicsExtractor.class);
        e.renderBars(g, 0.0f);

        int[] low = e.barAnchor(LOW);
        // The Apoli sprite bar: the 71x5 frame strip at the anchor, the icon 10 px left of it.
        Mockito.verify(g).blit(RenderPipelines.GUI_TEXTURED, SHEET, low[0], low[1], 0.0f, 0.0f, 71, 5, 71, 5, 256, 256);
        Mockito.verify(g).blit(eq(RenderPipelines.GUI_TEXTURED), eq(SHEET), eq(low[0] - 10), eq(low[1] - 2),
            Mockito.anyFloat(), Mockito.anyFloat(), eq(8), eq(8), eq(8), eq(8), eq(256), eq(256));
        Mockito.verify(g, Mockito.never()).fill(low[0] - 1, low[1] - 1, low[0] + 82, low[1] + 6, 0xFF333333);
        // Only MID, which the HUD hides, is dimmed.
        Mockito.verify(g, Mockito.times(1)).fill(anyInt(), anyInt(), anyInt(), anyInt(), eq(0xA0060610));
    }

    @Test
    void theLabelAndValueSwitchesApplyInTheEditor() {
        threeBarsMiddleHidden();
        NeoOriginsClientConfig.SHOW_RESOURCE_LABELS.set(false);
        NeoOriginsClientConfig.SHOW_RESOURCE_VALUES.set(false);
        Editor e = new Editor();
        GuiGraphicsExtractor g = Mockito.mock(GuiGraphicsExtractor.class);
        e.renderBars(g, 0.0f);
        Mockito.verify(g, Mockito.never()).text(Mockito.any(Font.class), Mockito.anyString(),
            anyInt(), anyInt(), anyInt(), Mockito.anyBoolean());

        NeoOriginsClientConfig.SHOW_RESOURCE_LABELS.set(true);
        g = Mockito.mock(GuiGraphicsExtractor.class);
        e.renderBars(g, 0.0f);
        Mockito.verify(g).text(Mockito.any(Font.class), eq("Low"), anyInt(), anyInt(), anyInt(), eq(false));
        Mockito.verify(g, Mockito.never()).text(Mockito.any(Font.class), eq("50/100"),
            anyInt(), anyInt(), anyInt(), Mockito.anyBoolean());
    }

    /** The ON / OFF a Name or Count button shows, from its translation argument. */
    static String state(net.minecraft.client.gui.components.Button b) {
        var t = (net.minecraft.network.chat.contents.TranslatableContents) b.getMessage().getContents();
        var arg = (net.minecraft.network.chat.Component) t.getArgs()[0];
        return ((net.minecraft.network.chat.contents.TranslatableContents) arg.getContents()).getKey();
    }

    @Test
    void aBarsOwnNameAndCountWinOverTheSwitchesInTheEditorAndTheHud() {
        threeBarsMiddleHidden();
        NeoOriginsClientConfig.SHOW_RESOURCE_LABELS.set(false);
        ResourceHudPositions.setBarLabel(LOW, true);           // names off, but on for LOW
        ResourceHudPositions.setBarValue(TOP, false);          // counts on, but off for TOP
        Editor e = new Editor();
        GuiGraphicsExtractor g = Mockito.mock(GuiGraphicsExtractor.class);
        e.renderBars(g, 0.0f);
        Mockito.verify(g).text(Mockito.any(Font.class), eq("Low"), anyInt(), anyInt(), anyInt(), eq(false));
        Mockito.verify(g, Mockito.never()).text(Mockito.any(Font.class), eq("Top"),
            anyInt(), anyInt(), anyInt(), Mockito.anyBoolean());
        Mockito.verify(g).text(Mockito.any(Font.class), eq("50/100"), anyInt(), anyInt(), anyInt(), eq(false));
        Mockito.verify(g, Mockito.never()).text(Mockito.any(Font.class), eq("30/100"),
            anyInt(), anyInt(), anyInt(), Mockito.anyBoolean());

        // The HUD stacks the bars with the same text lines, and a toggle pins nothing.
        for (var p : hud()) assertArrayEquals(at(p), e.barAnchor(p.key()), p.key());
        var low = hud().get(0).bar();
        assertTrue(low.label() && low.readout());
        var top = hud().get(1).bar();
        assertTrue(!top.label() && !top.readout());
        assertNull(ResourceHudPositions.get(LOW));
        assertNull(ResourceHudPositions.get(TOP));
    }

    @Test
    void nameAndCountFlipTheSelectedBarAndHideForTheCluster() {
        threeBarsMiddleHidden();
        Editor e = new Editor();
        var name = e.button("screen.neoorigins.hud_editor.name");
        var count = e.button("screen.neoorigins.hud_editor.count");
        assertTrue(!name.visible && !count.visible, "the cluster is selected at first, and it has neither");

        e.select(TOP);
        assertTrue(name.visible && count.visible);
        assertEquals("options.on", state(name));
        int[] before = e.barAnchor(LOW);
        name.onPress(left(0, 0));
        assertEquals("options.off", state(name));
        assertEquals(Boolean.FALSE, ResourceHudPositions.getBarLabel(TOP));
        assertNull(ResourceHudPositions.getBarLabel(LOW), "only the selected bar");
        e.relayoutBars();
        assertArrayEquals(before, e.barAnchor(LOW));
        for (var p : hud()) assertArrayEquals(at(p), e.barAnchor(p.key()), p.key());

        name.onPress(left(0, 0));
        assertEquals("options.on", state(name));
        assertNull(ResourceHudPositions.getBarLabel(TOP), "back to what the switch says: follow it again");

        count.onPress(left(0, 0));
        assertEquals("options.off", state(count));
        assertEquals(Boolean.FALSE, ResourceHudPositions.getBarValue(TOP));
    }

    @Test
    void nameIsGreyedOutForABarWithNoLabel() {
        Map<String, SyncResourcePayload.Entry> in = new LinkedHashMap<>();
        in.put(LOW, sprite(50, ""));
        ClientResourceState.apply(in);
        Editor e = new Editor();
        e.select(LOW);
        var name = e.button("screen.neoorigins.hud_editor.name");
        assertTrue(name.visible && !name.active);
        assertEquals("options.off", state(name));
        assertTrue(e.button("screen.neoorigins.hud_editor.count").active);
    }

    @Test
    void resetClearsTheBarsToggles() throws java.io.IOException {
        // Reset saves hud.json; it goes in the test run's own config dir, and is removed if new.
        java.nio.file.Path file = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("neoorigins").resolve("hud.json");
        boolean existed = java.nio.file.Files.exists(file);
        try {
            threeBarsMiddleHidden();
            ResourceHudPositions.setBarLabel(LOW, false);
            ResourceHudPositions.setBarValue(MID, false);
            ResourceHudPositions.links().link(LOW, MID);
            Editor e = new Editor();
            e.button("screen.neoorigins.hud_editor.reset").onPress(left(0, 0));
            assertNull(ResourceHudPositions.getBarLabel(LOW));
            assertNull(ResourceHudPositions.getBarValue(MID));
            assertTrue(ResourceHudPositions.links().stacks().isEmpty());
        } finally {
            if (!existed) java.nio.file.Files.deleteIfExists(file);
        }
    }

    @Test
    void aClickOnTheIconGrabsTheBar() {
        threeBarsMiddleHidden();
        Editor e = new Editor();
        int[] low = e.barAnchor(LOW);
        // The icon spans x-10..x-2; the old 81 px box started at x, so x-9 was out of reach.
        assertTrue(e.mouseClicked(left(low[0] - 9, low[1]), false));
        assertTrue(e.mouseDragged(left(low[0] - 9, low[1] - 40), 0, -40));
        e.mouseReleased(left(low[0] - 9, low[1] - 40));
        assertEquals(low[1] - 40, e.barAnchor(LOW)[1], "LOW followed the drag");
        e.relayoutBars();
        assertEquals(ResourceHudOverlay.defaultBaseY(0, H), e.barAnchor(TOP)[1],
            "TOP drops into the slot LOW left, as the HUD will draw it");
    }

    // ---- closing pins only what was dragged ----

    @Test
    void closingWithoutMovingAnythingPinsNoBar() {
        threeBarsMiddleHidden();
        Editor e = new Editor();
        e.mouseClicked(left(e.barAnchor(TOP)[0] + 5, e.barAnchor(TOP)[1]), false);  // a click, no drag
        e.commitLayout();
        for (String k : List.of(LOW, MID, TOP)) assertNull(ResourceHudPositions.get(k), k + " keeps following the stack");
    }

    @Test
    void closingPinsOnlyTheBarThatWasDragged() {
        threeBarsMiddleHidden();
        Editor e = new Editor();
        int[] top = e.barAnchor(TOP);
        e.mouseClicked(left(top[0] + 5, top[1]), false);
        e.mouseDragged(left(top[0] + 25, top[1] - 30), 20, -30);
        e.mouseReleased(left(top[0] + 25, top[1] - 30));
        e.commitLayout();
        assertNotNull(ResourceHudPositions.get(TOP), "the dragged bar keeps its spot");
        assertNull(ResourceHudPositions.get(LOW));
        assertNull(ResourceHudPositions.get(MID));
    }

    @Test
    void aBarOnlyResizedKeepsItsSizeAndStaysInTheStack() {
        threeBarsMiddleHidden();
        Editor e = new Editor();
        int[] low = e.barAnchor(LOW);
        assertTrue(e.mouseScrolled(low[0] + 5, low[1], 0, 1));
        e.commitLayout();
        assertNull(ResourceHudPositions.get(LOW), "resizing alone does not pin");
        assertEquals(1.25f, ResourceHudPositions.getBarScale(LOW));
        assertArrayEquals(at(hud().get(0)), low, "and the HUD still stacks it at the base");
    }

    @Test
    void splittingTheClusterKeepsADraggedBarWhereItWasDropped() {
        threeBarsMiddleHidden();
        boolean wasSplit = ResourceHudPositions.isSplitCooldown();
        try {
            ResourceHudPositions.setSplitCooldown(false);
            Editor e = new Editor();
            int[] top = e.barAnchor(TOP);
            e.mouseClicked(left(top[0] + 5, top[1]), false);
            e.mouseDragged(left(top[0] + 25, top[1] - 30), 20, -30);
            e.mouseReleased(left(top[0] + 25, top[1] - 30));
            e.pressSplit();
            assertArrayEquals(new int[]{top[0] + 20, top[1] - 30}, e.barAnchor(TOP));
        } finally {
            ResourceHudPositions.setSplitCooldown(wasSplit);
            ResourceHudPositions.removeByPrefix(CooldownClusterLayout.SLOT_KEY_PREFIX);
            ResourceHudPositions.remove(CooldownHudOverlay.POSITION_KEY);
        }
    }

    @Test
    void editorOnlyBarCanOpenTheEditorAndDoesNotCountAsSpent() {
        ClientResourceState.apply(Map.of());
        ClientResourceState.applyEditorPreviews(Map.of(MID, sprite(50, "Focus")));
        assertTrue(ClientResourceState.hasEditorResources());
        assertTrue(ClientResourceState.getResources().isEmpty());
        assertFalse(ResourceBarVisibility.hasBeenSpent(MID));
        assertNotNull(new Editor().barAnchor(MID));
        ClientResourceState.applyValues(Map.of(MID, 92));
        assertEquals(50, ClientResourceState.editorResources().get(MID).value());
        ClientResourceState.apply(Map.of(MID, sprite(100, "Focus")));
        assertFalse(ClientResourceState.isEditorPreview(MID));
        assertFalse(ResourceBarVisibility.hasBeenSpent(MID));
        assertEquals(100, ClientResourceState.editorResources().get(MID).value());
        ClientResourceState.apply(Map.of());
        assertFalse(ClientResourceState.hasEditorResources());
        ClientResourceState.applyEditorPreviews(Map.of(MID, sprite(50, "Focus")));
        ClientResourceState.clear();
        assertFalse(ClientResourceState.hasEditorResources());
    }

    @Test
    void aConditionalPreviewCanBeLinkedWithoutMovingLiveBars() {
        ClientResourceState.apply(Map.of(LOW, sprite(20, "Low"), TOP, sprite(30, "Top")));
        ClientResourceState.applyEditorPreviews(Map.of(MID, sprite(50, "Focus")));
        var live = hud();
        Editor e = new Editor();
        assertArrayEquals(at(live.get(0)), e.barAnchor(LOW));
        assertArrayEquals(at(live.get(1)), e.barAnchor(TOP));
        assertTrue(e.barAnchor(MID)[1] < e.barAnchor(TOP)[1]);
        link(e, LOW, MID);
        link(e, LOW, TOP);
        assertEquals(List.of(LOW, MID, TOP), ResourceHudPositions.links().members(MID));
        assertEquals(List.of(LOW, TOP), hud().stream().map(ResourceHudOverlay.Placed::key).toList());
        assertTrue(e.barAnchor(LOW)[1] > e.barAnchor(MID)[1]);
        assertTrue(e.barAnchor(MID)[1] > e.barAnchor(TOP)[1]);
        ClientResourceState.apply(Map.of(LOW, sprite(20, "Low"), MID, sprite(73, "Focus"), TOP, sprite(30, "Top")));
        assertEquals(3, hud().size());
        assertEquals(73, ClientResourceState.getResources().get(MID).value());
        ClientResourceState.apply(Map.of(LOW, sprite(20, "Low"), TOP, sprite(30, "Top")));
        assertNull(new Editor().barAnchor(MID), "no stale preview after a full sync");
    }

    @Test
    void readyCooldownCanBeTheBottomOrTheTopAndStillCollapsesInPlay() {
        var ready = new SyncResourcePayload.Entry(0, 0, 100, "Cooldown", 0xFF55AAFF,
            0, 0, "", "", 0, 0, false, false, 0xFFFFFFFF, false, ResourceBarVisibility.READY_AT_MIN);
        ClientResourceState.apply(Map.of(LOW, sprite(40, "Focus"), MID, ready));
        var e = new Editor();
        link(e, MID, LOW);
        assertTrue(e.barAnchor(MID)[1] > e.barAnchor(LOW)[1], "first selected stays below");
        assertEquals(1, hud().size());
        assertArrayEquals(e.barAnchor(MID), at(hud().getFirst()));
        ClientResourceState.applyValues(Map.of(MID, 50));
        for (var p : hud()) assertArrayEquals(at(p), e.barAnchor(p.key()));
        ClientResourceState.applyValues(Map.of(MID, 0));
        ResourceHudPositions.resetLinks();
        e = new Editor();
        link(e, LOW, MID);
        assertTrue(e.barAnchor(MID)[1] < e.barAnchor(LOW)[1], "second selected stays above");
    }

    @Test
    void stackGapCanShrinkBelowLegacyStrideAndResetWithoutPinning() {
        ClientResourceState.apply(Map.of(LOW, sprite(40, "Low"), MID, sprite(60, "Mid")));
        for (String id : List.of(LOW, MID)) {
            ResourceHudPositions.setBarLabel(id, false);
            ResourceHudPositions.setBarValue(id, false);
        }
        var e = new Editor();
        link(e, LOW, MID);
        int auto = e.barAnchor(LOW)[1] - e.barAnchor(MID)[1];
        assertEquals(16, auto);
        e.adjustGap(-1);
        assertEquals(15, e.barAnchor(LOW)[1] - e.barAnchor(MID)[1]);
        for (int i = 0; i < 12; i++) e.adjustGap(-1);
        assertEquals(0, ResourceHudPositions.links().gap(MID));
        assertEquals(8, e.barAnchor(LOW)[1] - e.barAnchor(MID)[1]);
        e.select(LOW);
        e.adjustGap(1);
        assertEquals(9, e.barAnchor(LOW)[1] - e.barAnchor(MID)[1]);
        for (var p : hud()) assertArrayEquals(at(p), e.barAnchor(p.key()));
        e.button("screen.neoorigins.hud_editor.gap").onPress(left(0, 0));
        assertEquals(auto, e.barAnchor(LOW)[1] - e.barAnchor(MID)[1]);
        e.commitLayout();
        assertNull(ResourceHudPositions.get(LOW));
    }

    @Test
    void customGapsRespectScaledTextAndStopAtTheStackBoundary() {
        threeBarsMiddleHidden();
        ResourceHudPositions.setBarScale(LOW, 1.25f);
        ResourceHudPositions.setBarScale(TOP, 1.5f);
        var links = ResourceHudPositions.links();
        links.link(LOW, MID);
        links.link(MID, TOP);
        links.setGap(MID, 3);
        var live = hud();
        assertEquals(2, live.size());
        var lower = live.getFirst();
        var upper = live.getLast();
        assertEquals(3, lower.y() - lower.bar().scaledTop() - upper.y() - upper.bar().scaledBottom());
        ResourceHudPositions.unlink(TOP);
        ClientResourceState.applyValues(Map.of(MID, 50));
        live = hud();
        assertEquals(ResourceBarStacking.stride(live.get(1).bar(), live.getLast().bar()),
            live.get(1).y() - live.getLast().y());
    }

    @Test
    void shiftDragAlignsIndependentBarsWithoutLinkingOrChangingFreeDrag() {
        ClientResourceState.apply(Map.of(LOW, sprite(40, "Low"), TOP, sprite(25, "Top")));
        ResourceHudPositions.set(LOW, 0.25f, 0.50f);
        ResourceHudPositions.set(TOP, 0.65f, 0.30f);
        Editor e = new Editor();
        int[] top = e.barAnchor(TOP);
        int[] low = e.barAnchor(LOW);
        int mx = low[0] + 5 + 3, my = low[1] - 50;
        e.mouseClicked(left(top[0] + 5, top[1]), false);
        e.shift = true;
        e.mouseDragged(left(mx, my), 0, 0);
        assertArrayEquals(new int[]{low[0], my}, e.barAnchor(TOP));
        e.shift = false;
        e.mouseDragged(left(mx, my), 0, 0);
        assertArrayEquals(new int[]{low[0] + 3, my}, e.barAnchor(TOP));
        e.shift = true;
        mx = low[0] + 5 + 180;
        my = low[1] + 2;
        e.mouseDragged(left(mx, my), 0, 0);
        assertArrayEquals(new int[]{low[0] + 180, low[1]}, e.barAnchor(TOP));
        assertTrue(ResourceHudPositions.links().stacks().isEmpty());
    }

    @Test
    void shiftDraggingAnUpperMemberSnapsTheOutsideEdgeOfTheWholeStack() {
        ClientResourceState.apply(Map.of(LOW, sprite(45, "Low"), MID, sprite(30, "Mid"), TOP, sprite(40, "Top")));
        ResourceHudPositions.set(LOW, 0.25f, 0.70f);
        ResourceHudPositions.set(MID, 0.65f, 0.45f);
        var links = ResourceHudPositions.links();
        links.link(MID, TOP);
        links.setGap(MID, 2);
        Editor e = new Editor();
        int[] top = e.barAnchor(TOP);
        int[] low = e.barAnchor(LOW);
        var live = hud();
        int separation = e.barAnchor(MID)[1] - top[1];
        int edge = low[1] - live.get(0).bar().scaledTop() - live.get(1).bar().scaledBottom() - 1;
        int mx = low[0] + 5 - 2, my = edge - separation + 3;
        e.shift = true;
        e.mouseClicked(left(top[0] + 5, top[1]), false);
        e.mouseDragged(left(mx, my), 0, 0);
        assertArrayEquals(new int[]{low[0], edge}, e.barAnchor(MID));
        assertArrayEquals(new int[]{low[0], edge - separation}, e.barAnchor(TOP));
        assertTrue(links.members(LOW).isEmpty());
        assertEquals(List.of(MID, TOP), links.members(MID));
    }
}
