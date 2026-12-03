package com.cyberday1.neoorigins.screen.creator;

import com.cyberday1.neoorigins.screen.creator.widget.ItemPickerOverlay;
import com.cyberday1.neoorigins.screen.creator.widget.SearchPickerOverlay;
import com.cyberday1.neoorigins.screen.creator.widget.TemplatePickerOverlay;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Escape cancels the newest open overlay, the way its Cancel button would. */
class OverlayEscapeTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** A host whose rebuild re-builds whatever is still open, like the creator screens. */
    private static final class Host implements CreatorHost {
        final OverlayEscape escape = new OverlayEscape();
        final List<Runnable> builders = new ArrayList<>();
        int rebuilds;

        void rebuild() {
            rebuilds++;
            escape.reset();
            for (Runnable b : builders) b.run();
        }

        @Override public <T extends GuiEventListener & Renderable & NarratableEntry> T register(T w) { return w; }
        @Override public <T extends GuiEventListener & Renderable & NarratableEntry> T registerInputOnly(T w) { return w; }
        @Override public Font font() { return null; }
        @Override public void requestRebuild() { rebuild(); }
        @Override public int hostWidth() { return 480; }
        @Override public int hostHeight() { return 320; }
        @Override public void queueTooltip(List<String> lines, int mx, int my) { }
        @Override public void trackOverlay(OverlayEscape.Overlay overlay) { escape.track(overlay); }
    }

    private static final class Fake implements OverlayEscape.Overlay {
        boolean open = true;
        int cancels;
        @Override public boolean isOpen() { return open; }
        @Override public void cancel() { open = false; cancels++; }
    }

    @Test
    void nothingTrackedLetsEscapeThrough() {
        assertFalse(new OverlayEscape().closeTop());
    }

    @Test
    void closesTheNewestOpenOverlayOneAtATime() {
        OverlayEscape e = new OverlayEscape();
        Fake first = new Fake(), second = new Fake();
        e.track(first);
        e.track(second);

        assertTrue(e.closeTop());
        assertFalse(second.open);
        assertTrue(first.open, "one press closes one overlay");

        assertTrue(e.closeTop());
        assertFalse(first.open);
        assertFalse(e.closeTop(), "all closed: Escape goes to the screen");
        assertEquals(1, first.cancels);
        assertEquals(1, second.cancels);
    }

    @Test
    void resetForgetsOverlaysFromTheLastBuild() {
        OverlayEscape e = new OverlayEscape();
        Fake stale = new Fake();
        e.track(stale);
        e.reset();
        assertFalse(e.closeTop());
        assertTrue(stale.open);
    }

    @Test
    void searchPickerClosesLikeCancelAndRunsItsOnClose() {
        Host host = new Host();
        SearchPickerOverlay picker = new SearchPickerOverlay();
        int[] closed = {0};
        host.builders.add(() -> { if (picker.isOpen()) picker.build(host, 0, 0, 300, 200); });
        picker.open("pick attribute", () -> List.of("minecraft:generic.armor"), v -> { },
            () -> { closed[0]++; host.requestRebuild(); });
        host.rebuild();

        assertTrue(host.escape.closeTop());

        assertFalse(picker.isOpen());
        assertEquals(1, closed[0], "the opener's onClose ran, as with Cancel");
        assertFalse(host.escape.closeTop(), "the rebuild left nothing open");
    }

    @Test
    void itemPickerIsCoveredThroughItsInnerSearchPicker() {
        Host host = new Host();
        ItemPickerOverlay picker = new ItemPickerOverlay();
        host.builders.add(() -> { if (picker.isOpen()) picker.build(host, 0, 0, 300, 200); });
        picker.open(true, (id, snbt) -> { }, host::requestRebuild);
        host.rebuild();

        assertTrue(host.escape.closeTop());
        assertFalse(picker.isOpen());
    }

    @Test
    void templatePickerIsCovered() {
        Host host = new Host();
        TemplatePickerOverlay picker = new TemplatePickerOverlay();
        host.builders.add(() -> { if (picker.isOpen()) picker.build(host, 0, 0, 300, 200); });
        picker.open(t -> { }, host::requestRebuild);
        host.rebuild();

        assertTrue(host.escape.closeTop());
        assertFalse(picker.isOpen());
    }

    @Test
    void aClosedPickerDoesNotRegister() {
        Host host = new Host();
        SearchPickerOverlay picker = new SearchPickerOverlay();
        picker.build(host, 0, 0, 300, 200);
        assertFalse(host.escape.closeTop());
    }
}
