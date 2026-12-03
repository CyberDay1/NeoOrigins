package com.cyberday1.neoorigins.screen.mobcreator;

import com.cyberday1.neoorigins.screen.creator.model.OriginDraft;
import com.cyberday1.neoorigins.screen.mobcreator.model.MobOriginDraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The mob creator backs out of its pickers on Escape the same way as the origin creator. */
class MobOriginCreatorEscapeTest {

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

    static Font textFont() {
        return Mockito.mock(Font.class, inv -> inv.getMethod().getReturnType() == String.class
            ? inv.getArgument(0) : Mockito.RETURNS_DEFAULTS.answer(inv));
    }

    private static final KeyEvent PRESS = new KeyEvent(InputConstants.KEY_RETURN, 0, 0);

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

        boolean escape() { return keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE, 0, 0)); }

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
}
