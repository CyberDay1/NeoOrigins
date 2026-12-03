package com.cyberday1.neoorigins.screen.creator;

import com.cyberday1.neoorigins.screen.creator.model.OriginDraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The real creator screen, without a window: each picker opened from its button
 * closes on Escape and leaves the creator open; Escape with nothing open closes it.
 */
class OriginCreatorEscapeTest {

    private static final int ESCAPE = InputConstants.KEY_ESCAPE;

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Minecraft previous;

    /** Screen's constructor reads Minecraft.getInstance().font; stand one in. */
    static void installMinecraft() {
        try {
            Field instance = Minecraft.class.getDeclaredField("instance");
            instance.setAccessible(true);
            if (previous == null) previous = (Minecraft) instance.get(null);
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
    }

    private static final KeyEvent PRESS = new KeyEvent(InputConstants.KEY_RETURN, 0, 0);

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

        boolean escape() { return keyPressed(new KeyEvent(ESCAPE, 0, 0)); }

        Button button(Predicate<Button> match, String what) {
            return children().stream()
                .filter(c -> c instanceof Button b && match.test(b)).map(c -> (Button) c)
                .findFirst().orElseThrow(() -> new AssertionError("no button: " + what));
        }

        Button labelled(String startsWith) {
            return button(b -> b.getMessage().getString().startsWith(startsWith), startsWith);
        }

        void tab(String key) {
            button(b -> b.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals(key), key)
                .onPress(PRESS);
        }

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
}
