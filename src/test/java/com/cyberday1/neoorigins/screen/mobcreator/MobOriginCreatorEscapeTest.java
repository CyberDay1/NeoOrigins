package com.cyberday1.neoorigins.screen.mobcreator;

import com.cyberday1.neoorigins.screen.creator.model.OriginDraft;
import com.cyberday1.neoorigins.screen.mobcreator.model.MobOriginDraft;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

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

    private static final class Screen extends MobOriginCreatorScreen {
        int closes;

        Screen(MobOriginDraft draft) {
            super(null, draft);
            this.font = Mockito.mock(Font.class, inv -> inv.getMethod().getReturnType() == String.class
                ? inv.getArgument(0) : Mockito.RETURNS_DEFAULTS.answer(inv));
            this.width = 640;
            this.height = 400;
            init();
        }

        @Override public void onClose() { closes++; }

        boolean escape() { return keyPressed(256, 0, 0); }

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
        void tab(int i) { buttons().get(i).onPress(); }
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
        attr.rawJson = "{\"attribute\":\"minecraft:generic.armor\",\"amount\":2}";
        d.powers.add(attr);
        Screen s = new Screen(d);

        escapeClosesOnlyThePicker(s, () -> s.labelled("pick").onPress());

        s.tab(1);
        escapeClosesOnlyThePicker(s, () -> s.labelled("+ add").onPress());
        escapeClosesOnlyThePicker(s, () -> s.labelled("import").onPress());
        escapeClosesOnlyThePicker(s, () -> s.labelled("pick").onPress());

        s.tab(3);
        s.labelled("+ add drop").onPress();
        escapeClosesOnlyThePicker(s, () -> s.labelled("pick").onPress());

        assertTrue(s.escape());
        assertEquals(1, s.closes, "with nothing open, Escape closes the creator");
    }
}
