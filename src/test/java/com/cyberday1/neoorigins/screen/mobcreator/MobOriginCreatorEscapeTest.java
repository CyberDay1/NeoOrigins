package com.cyberday1.neoorigins.screen.mobcreator;

import com.cyberday1.neoorigins.client.ClientCreatorState;
import com.cyberday1.neoorigins.screen.creator.model.OriginDraft;
import com.cyberday1.neoorigins.screen.mobcreator.model.MobOriginDraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The mob creator handles Escape and New the same way as the origin creator. */
class MobOriginCreatorEscapeTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void freshSession() {
        ClientCreatorState.endSession();
    }

    private static Minecraft previous;
    private static boolean installed;

    /** Screen's constructor reads Minecraft.getInstance().font; stand one in. */
    static void installMinecraft() {
        try {
            Field instance = Minecraft.class.getDeclaredField("instance");
            instance.setAccessible(true);
            // Null is a legitimate previous instance in headless tests.
            if (!installed) previous = (Minecraft) instance.get(null);
            installed = true;
            Minecraft mc = Mockito.mock(Minecraft.class);
            Mockito.when(mc.getLastInputType()).thenReturn(net.minecraft.client.InputType.MOUSE);
            Field font = Minecraft.class.getDeclaredField("font");
            font.setAccessible(true);
            font.set(mc, textFont());
            instance.set(null, mc);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @AfterAll
    static void removeMinecraft() throws ReflectiveOperationException {
        Field instance = Minecraft.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, previous);
        installed = false;
    }

    static Font textFont() {
        return Mockito.mock(Font.class, inv -> inv.getMethod().getReturnType() == String.class
            ? inv.getArgument(0) : Mockito.RETURNS_DEFAULTS.answer(inv));
    }

    private static final KeyEvent PRESS = new KeyEvent(InputConstants.KEY_RETURN, 0, 0, false);

    static MobOriginDraft withMinecraft(MobOriginDraft d) {
        installMinecraft();
        return d;
    }

    private static final class Screen extends MobOriginCreatorScreen {
        int closes;

        Screen(MobOriginDraft draft) {
            super(null, withMinecraft(draft));
            this.width = 640;
            this.height = 400;
            init();
        }

        @Override public void onClose() { closes++; }

        EditBox field(String value) {
            return children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(box -> value.equals(box.getValue())).findFirst().orElseThrow();
        }

        // The headless screen has no last input device for vanilla focus selection.
        @Override protected void setInitialFocus() {}

        void setHeight(int logicalHeight) {
            height = logicalHeight;
            repositionElements();
        }

        void resizePanel() {
            height -= 30;
            repositionElements();
        }

        boolean escape() { return keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE, 0, 0, false)); }

        List<Button> buttons() {
            return children().stream().filter(c -> c instanceof Button).map(c -> (Button) c).toList();
        }

        Button labelled(String startsWith) {
            return buttons().stream().filter(b -> b.getMessage().getString().startsWith(startsWith))
                .findFirst().orElseThrow(() -> new AssertionError("no button: " + startsWith));
        }

        boolean has(String startsWith) {
            return buttons().stream().anyMatch(b -> b.getMessage().getString().startsWith(startsWith));
        }

        Button keyed(String key) {
            return buttons().stream()
                .filter(b -> b.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals(key))
                .findFirst().orElseThrow(() -> new AssertionError("no button: " + key));
        }

        boolean hasKey(String key) {
            return buttons().stream()
                .anyMatch(b -> b.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals(key));
        }

        /** Tab buttons are registered first, in tab order. */
        void tab(int i) { buttons().get(i).onPress(PRESS); }
    }

    private static void escapeClosesOnlyThePicker(Screen s, Runnable open) {
        open.run();
        assertTrue(s.has("Cancel"), "the picker opened");
        assertTrue(s.escape());
        assertFalse(s.has("Cancel"), "the picker closed");
        assertEquals(0, s.closes, "the creator stayed open");
    }

    @Test
    void invalidEggIdsAreBlockedAndTheButtonScrollsAboveTheFooter() {
        for (int height : new int[]{240, 288, 400}) {
            var draft = new MobOriginDraft();
            draft.idPath = "Bad Wolf";
            var screen = new Screen(draft);
            screen.setHeight(height);
            var id = screen.field("Bad Wolf");
            var egg = screen.labelled("Give Spawn Egg");
            assertFalse(egg.active);
            // Invoke the callback directly as well, bypassing vanilla's disabled-button check.
            egg.onPress(PRESS);
            assertEquals("Bad Wolf", draft.idPath);
            for (String path : new String[]{"", "../wolf", "a//b", "x".repeat(256)}) {
                id.setValue(path);
                assertFalse(egg.active);
            }
            id.setValue("mobs/wolf");
            for (int i = 0; i < 20; i++) screen.mouseScrolled(300, 120, 0, -1);
            assertTrue(egg.isVisible() && egg.active);
            assertTrue(egg.getY() >= 68 && egg.getY() + egg.getHeight() <= height - 48);
            for (int i = 0; i < 20; i++) screen.mouseScrolled(300, 120, 0, 1);
            assertTrue(id.isVisible());
            assertEquals("mobs/wolf", id.getValue());
        }
    }

    @Test
    void everyPickerBacksOutAndThenEscapeCloses() {
        MobOriginDraft d = new MobOriginDraft();
        OriginDraft.PowerDraft attr = new OriginDraft.PowerDraft(null, "neoorigins:attribute_modifier");
        attr.rawJson = "{\"attribute\":\"minecraft:armor\",\"amount\":2}";
        d.powers.add(attr);
        Screen s = new Screen(d);

        escapeClosesOnlyThePicker(s, () -> s.labelled("pick").onPress(PRESS));

        s.tab(1);
        escapeClosesOnlyThePicker(s, () -> s.labelled("+ add").onPress(PRESS));
        escapeClosesOnlyThePicker(s, () -> s.labelled("import").onPress(PRESS));
        escapeClosesOnlyThePicker(s, () -> s.labelled("pick").onPress(PRESS));

        s.tab(3);
        s.labelled("+ add drop").onPress(PRESS);
        escapeClosesOnlyThePicker(s, () -> s.labelled("pick").onPress(PRESS));

        assertTrue(s.escape());
        assertEquals(1, s.closes, "with nothing open, Escape closes the creator");
    }
    private static final String NEW = "gui.neoorigins.mob_creator.new";
    private static final String DISCARD = "gui.neoorigins.creator.new.confirm";

    /** A kept draft with unsaved work, open on the Powers tab with a picker up. */
    private static Screen withUnsavedWork() {
        MobOriginDraft d = ClientCreatorState.mobDraft().open();
        d.name = "Half-made";
        d.powers.add(new OriginDraft.PowerDraft(null, "neoorigins:attribute_modifier"));
        d.powers.get(0).rawJson = "{\"attribute\":\"minecraft:armor\",\"amount\":2}";
        Screen s = new Screen(d);
        s.tab(1);
        s.labelled("+ add").onPress(PRESS);
        assertTrue(s.has("Cancel"), "a picker is open");
        return s;
    }

    @Test
    void newAsksThenStartsAFreshKeptDraft() {
        Screen s = withUnsavedWork();
        MobOriginDraft old = s.draft();

        s.keyed(NEW).onPress(PRESS);
        assertTrue(s.hasKey(DISCARD), "New asks first");
        assertSame(old, s.draft());

        s.keyed(DISCARD).onPress(PRESS);
        MobOriginDraft now = s.draft();
        assertNotSame(old, now);
        assertEquals("", now.name);
        assertTrue(now.powers.isEmpty());
        assertTrue(s.has("Give Spawn Egg"), "back on the Identity tab");
        assertSame(now, ClientCreatorState.mobDraft().open(), "the kept draft is the fresh one");
        assertTrue(ClientCreatorState.mobDraft().open().powers.isEmpty(), "reopening shows the fresh draft");
        assertTrue(s.escape());
        assertEquals(1, s.closes, "no picker or question left open");
        s.tab(1);
        assertFalse(s.has("Cancel"), "nor one left open on the Powers tab");
    }

    @Test
    void cancelAndEscapeKeepTheDraft() {
        Screen s = withUnsavedWork();
        MobOriginDraft old = s.draft();

        s.keyed(NEW).onPress(PRESS);
        s.keyed("gui.cancel").onPress(PRESS);
        assertFalse(s.hasKey(DISCARD));

        s.keyed(NEW).onPress(PRESS);
        assertTrue(s.escape());
        assertFalse(s.hasKey(DISCARD), "Escape answered the question");

        assertEquals(0, s.closes);
        assertSame(old, s.draft());
        assertEquals("Half-made", old.name);
        assertEquals(1, old.powers.size());
        assertSame(old, ClientCreatorState.mobDraft().open());
    }

    @Test
    void newSkipsTheQuestionForAnUntouchedDraft() {
        Screen s = new Screen(ClientCreatorState.mobDraft().open());
        for (int t : new int[] {1, 2, 3, 0}) s.tab(t); // JSON needs a client
        s.keyed(NEW).onPress(PRESS);
        assertFalse(s.hasKey(DISCARD));
    }

    @Test
    void resizePreservesPendingTextAndInvalidPowerJson() {
        MobOriginDraft d = new MobOriginDraft();
        d.name = "Old name";
        OriginDraft.PowerDraft power = new OriginDraft.PowerDraft(null, "neoorigins:active_dash");
        power.rawJson = "{";
        d.powers.add(power);
        Screen s = new Screen(d);
        s.field("Old name").setValue("New name");
        s.resizePanel();
        assertEquals("New name", d.name);
        assertEquals("New name", s.field("New name").getValue());

        s.tab(1);
        s.field("{").setValue("{\"unfinished\":");
        s.resizePanel();
        assertEquals("{\"unfinished\":", power.rawJson);
        assertEquals(power.rawJson, s.field(power.rawJson).getValue());
    }
}
