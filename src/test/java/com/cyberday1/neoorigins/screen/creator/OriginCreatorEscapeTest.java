package com.cyberday1.neoorigins.screen.creator;

import com.cyberday1.neoorigins.client.ClientCreatorState;
import com.cyberday1.neoorigins.screen.creator.model.OriginDraft;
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
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The real creator screen, without a window: each picker opened from its button
 * closes on Escape and leaves the creator open; Escape with nothing open closes it.
 * New asks before it drops unsaved work, and the kept draft follows it.
 */
class OriginCreatorEscapeTest {

    private static final int ESCAPE = InputConstants.KEY_ESCAPE;
    private static final String NEW = "gui.neoorigins.creator.new";
    private static final String DISCARD = "gui.neoorigins.creator.new.confirm";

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

    private static final KeyEvent PRESS = new KeyEvent(InputConstants.KEY_RETURN, 0, 0, false);

    static OriginDraft withMinecraft(OriginDraft d) {
        installMinecraft();
        return d;
    }

    private static final class Screen extends OriginCreatorScreen {
        int closes;

        Screen(OriginDraft draft) {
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

        void resizePanel() {
            height -= 30;
            repositionElements();
        }

        boolean escape() { return keyPressed(new KeyEvent(ESCAPE, 0, 0, false)); }

        Button button(Predicate<Button> match, String what) {
            return children().stream()
                .filter(c -> c instanceof Button b && match.test(b)).map(c -> (Button) c)
                .findFirst().orElseThrow(() -> new AssertionError("no button: " + what));
        }

        Button labelled(String startsWith) {
            return button(b -> b.getMessage().getString().startsWith(startsWith), startsWith);
        }

        Button keyed(String key) {
            return button(b -> b.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals(key), key);
        }

        boolean hasKey(String key) {
            return children().stream().anyMatch(c -> c instanceof Button b
                && b.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals(key));
        }

        void tab(String key) { keyed(key).onPress(PRESS); }

        boolean has(String startsWith) {
            return children().stream().anyMatch(c -> c instanceof Button b
                && b.getMessage().getString().startsWith(startsWith));
        }
    }

    /** A font that measures nothing and trims nothing. */
    static Font textFont() {
        return Mockito.mock(Font.class, inv -> inv.getMethod().getReturnType() == String.class
            ? inv.getArgument(0) : Mockito.RETURNS_DEFAULTS.answer(inv));
    }

    /** Opens a picker with {@code open}, then checks Escape backs out of it alone. */
    private static void escapeClosesOnlyThePicker(Screen s, Runnable open) {
        open.run();
        assertTrue(s.has("Cancel"), "the picker opened");
        assertTrue(s.escape());
        assertFalse(s.has("Cancel"), "the picker closed");
        assertEquals(0, s.closes, "the creator stayed open");
    }

    private static OriginDraft draftWithPowers() {
        OriginDraft d = new OriginDraft();
        OriginDraft.PowerDraft attr = new OriginDraft.PowerDraft(null, "neoorigins:attribute_modifier");
        attr.rawJson = "{\"attribute\":\"minecraft:armor\",\"amount\":2}";
        d.powers.add(attr);
        OriginDraft.PowerDraft invis = new OriginDraft.PowerDraft(null, "neoorigins:persistent_effect");
        invis.rawJson = "{\"effect\":\"minecraft:invisibility\",\"amplifier\":0}";
        d.powers.add(invis);
        return d;
    }

    @Test
    void escapeWithNothingOpenClosesTheCreator() {
        Screen s = new Screen(new OriginDraft());
        assertTrue(s.escape());
        assertEquals(1, s.closes);
    }

    @Test
    void templatePicker() {
        Screen s = new Screen(new OriginDraft());
        escapeClosesOnlyThePicker(s, () -> s.labelled("Load template").onPress(PRESS));
    }

    @Test
    void identityIconPicker() {
        Screen s = new Screen(new OriginDraft());
        escapeClosesOnlyThePicker(s, () -> s.labelled("pick").onPress(PRESS));
    }

    @Test
    void powersTabPickers() {
        OriginDraft d = draftWithPowers();
        Screen s = new Screen(d);
        s.tab("gui.neoorigins.creator.tab.powers");

        escapeClosesOnlyThePicker(s, () -> s.labelled("+ add").onPress(PRESS));
        escapeClosesOnlyThePicker(s, () -> s.labelled("import").onPress(PRESS));
        escapeClosesOnlyThePicker(s, () -> s.labelled("Type: ").onPress(PRESS));
        // the reporter's case: the attribute field's picker, then back to the power
        escapeClosesOnlyThePicker(s, () -> {
            s.labelled("pick").onPress(PRESS);
            assertTrue(s.has("minecraft:armor"), "the attribute list is showing");
        });

        assertEquals(2, d.powers.size(), "no power lost or added");
        assertTrue(d.powers.get(0).rawJson.contains("minecraft:armor"), d.powers.get(0).rawJson);
        assertTrue(s.escape());
        assertEquals(1, s.closes, "with nothing open, Escape closes the creator");
    }

    @Test
    void appearanceBrowsePicker() {
        Screen s = new Screen(draftWithPowers());
        s.tab("gui.neoorigins.creator.tab.appearance");
        while (!s.has("Browse effect")) s.labelled("◀").onPress(PRESS);
        escapeClosesOnlyThePicker(s, () -> s.labelled("Browse effect").onPress(PRESS));
    }

    @Test
    void aPickerOverAPickerClosesOneLayerPerPress() {
        Screen s = new Screen(draftWithPowers());
        s.tab("gui.neoorigins.creator.tab.powers");
        s.labelled("pick").onPress(PRESS);           // tab-level picker
        s.labelled("Load template").onPress(PRESS);  // the header button stays reachable

        assertTrue(s.escape());
        assertTrue(s.has("Cancel"), "the tab's picker is still up");
        assertTrue(s.escape());
        assertFalse(s.has("Cancel"));
        assertEquals(0, s.closes);
    }
    /** A kept draft with unsaved work, open on the Powers tab with a picker up. */
    private static Screen withUnsavedWork() {
        OriginDraft d = ClientCreatorState.originDraft().open();
        d.name = "Half-made";
        d.powers.addAll(draftWithPowers().powers);
        Screen s = new Screen(d);
        s.tab("gui.neoorigins.creator.tab.powers");
        s.labelled("+ add").onPress(PRESS);
        assertTrue(s.has("Cancel"), "a picker is open");
        return s;
    }

    @Test
    void templateReplacementNeedsConfirmationAndResetsTheEntireDraft() {
        com.cyberday1.neoorigins.client.ClientTemplateCache.setFromJson("""
            {"items":[{"originId":"example:owl","layerId":"neoorigins:origin","displayName":"Owl",
                       "icon":"minecraft:feather","originBody":"{}"}]}""");
        try {
            Screen s = withUnsavedWork();
            var old = s.draft();
            old.order = 91;
            old.powers.get(0).rawJson = "{unfinished";
            old.tierPowers.add(new OriginDraft.PowerDraft(null, "neoorigins:flight"));
            Runnable select = () -> {
                s.labelled("Load template").onPress(PRESS);
                s.labelled("Owl").onPress(PRESS);
                assertTrue(s.hasKey(DISCARD));
            };
            select.run();
            s.keyed("gui.cancel").onPress(PRESS);
            assertSame(old, s.draft());
            assertEquals("{unfinished", old.powers.get(0).rawJson);
            select.run();
            assertTrue(s.escape());
            assertSame(old, s.draft());
            assertEquals(1, old.tierPowers.size());
            assertEquals(91, old.order);
            select.run();
            s.keyed(DISCARD).onPress(PRESS);
            var next = s.draft();
            assertNotSame(old, next);
            assertSame(next, ClientCreatorState.originDraft().open());
            assertEquals("owl", next.idPath);
            assertEquals(0, next.order);
            assertTrue(next.powers.isEmpty() && next.tierPowers.isEmpty());
            assertTrue(s.has("pick") && !s.has("+ add"));
        } finally {
            com.cyberday1.neoorigins.client.ClientTemplateCache.clear();
        }
    }

    @Test
    void newAsksThenStartsAFreshKeptDraft() {
        Screen s = withUnsavedWork();
        OriginDraft old = s.draft();

        s.keyed(NEW).onPress(PRESS);
        assertTrue(s.hasKey(DISCARD), "New asks first");
        assertSame(old, s.draft(), "nothing dropped before the answer");

        s.keyed(DISCARD).onPress(PRESS);
        OriginDraft now = s.draft();
        assertNotSame(old, now);
        assertEquals("", now.name);
        assertTrue(now.powers.isEmpty());
        assertTrue(s.has("pick") && !s.has("+ add"), "back on the Identity tab");
        assertSame(now, ClientCreatorState.originDraft().open(), "the kept draft is the fresh one");
        assertTrue(s.escape());
        assertEquals(1, s.closes, "no picker or question left open");
        s.tab("gui.neoorigins.creator.tab.powers");
        assertFalse(s.has("Cancel"), "nor one left open on the Powers tab");
    }

    @Test
    void reopeningAfterNewShowsTheFreshDraft() {
        Screen s = withUnsavedWork();
        s.keyed(NEW).onPress(PRESS);
        s.keyed(DISCARD).onPress(PRESS);

        OriginDraft reopened = ClientCreatorState.originDraft().open();
        assertSame(s.draft(), reopened);
        assertEquals("", new Screen(reopened).draft().name);
        assertTrue(reopened.powers.isEmpty(), "the replaced draft is not restored");
    }

    @Test
    void cancelKeepsTheDraft() {
        Screen s = withUnsavedWork();
        OriginDraft old = s.draft();
        s.keyed(NEW).onPress(PRESS);
        s.keyed("gui.cancel").onPress(PRESS);

        assertFalse(s.hasKey(DISCARD));
        assertSame(old, s.draft());
        assertEquals("Half-made", old.name);
        assertEquals(2, old.powers.size());
        assertSame(old, ClientCreatorState.originDraft().open());
        assertEquals(0, s.closes);
    }

    @Test
    void escapeKeepsTheDraft() {
        Screen s = withUnsavedWork();
        OriginDraft old = s.draft();
        s.keyed(NEW).onPress(PRESS);

        assertTrue(s.escape());
        assertFalse(s.hasKey(DISCARD), "Escape answered the question");
        assertEquals(0, s.closes, "and left the creator open");
        assertSame(old, s.draft());
        assertEquals(2, old.powers.size());
        assertSame(old, ClientCreatorState.originDraft().open());
    }

    @Test
    void newSkipsTheQuestionWhenNothingWouldBeLost() {
        OriginDraft d = ClientCreatorState.originDraft().open();
        Screen s = new Screen(d);
        for (String t : new String[] {"identity", "powers", "appearance"}) { // JSON needs a client
            s.tab("gui.neoorigins.creator.tab." + t);
        }
        s.keyed(NEW).onPress(PRESS);
        assertFalse(s.hasKey(DISCARD), "an untouched draft needs no question");

        s.tab("gui.neoorigins.creator.tab.powers"); // off Identity, so its fields don't push over the edit
        s.draft().name = "Done";
        ClientCreatorState.submit(ClientCreatorState.originDraft(), s.draft(), () -> {});
        ClientCreatorState.setResult(true, "Saved");
        s.keyed(NEW).onPress(PRESS);
        assertFalse(s.hasKey(DISCARD), "a saved, unchanged draft needs no question");
        assertEquals("", s.draft().name);
        assertSame(s.draft(), ClientCreatorState.originDraft().open());
    }

    @Test
    void canScrollToAnEffectInsideAnOversizedCondition() {
        OriginDraft d = new OriginDraft();
        OriginDraft.PowerDraft power = new OriginDraft.PowerDraft(null, "neoorigins:active_dash");
        power.rawJson = """
            {"power":1.8,"power_condition":{"type":"neoorigins:and","conditions":[
              {"type":"neoorigins:has_effect","effect":"minecraft:speed"},
              {"type":"neoorigins:fall_flying"}]},"addon_data":{"flag":false,"value":0}}
            """;
        d.powers.add(power);
        Screen s = new Screen(d);
        for (int i = 0; i < 3; i++) s.resizePanel();
        s.tab("gui.neoorigins.creator.tab.powers");
        EditBox effect = s.field("minecraft:speed");
        assertFalse(effect.active);
        for (int step = 0; step < 40 && !effect.active; step++) {
            s.mouseScrolled(320, 235, 0, -1);
        }
        assertTrue(effect.active);
        assertTrue(effect.getY() + effect.getHeight() <= s.height - 48);
        s.mouseScrolled(320, 235, 0, 100);
        assertFalse(effect.active);
    }

    @Test
    void resizePreservesPendingTextAndInvalidPowerJson() {
        OriginDraft d = new OriginDraft();
        d.name = "Old name";
        OriginDraft.PowerDraft power = new OriginDraft.PowerDraft(null, "neoorigins:active_dash");
        power.rawJson = "{";
        d.powers.add(power);
        Screen s = new Screen(d);
        s.field("Old name").setValue("New name");
        s.resizePanel();
        assertEquals("New name", d.name);
        assertEquals("New name", s.field("New name").getValue());

        s.tab("gui.neoorigins.creator.tab.powers");
        s.field("{").setValue("{\"unfinished\":");
        s.resizePanel();
        assertEquals("{\"unfinished\":", power.rawJson);
        assertEquals(power.rawJson, s.field(power.rawJson).getValue());
    }
}
