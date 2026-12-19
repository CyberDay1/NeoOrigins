package com.cyberday1.neoorigins.screen;

import com.cyberday1.neoorigins.client.theme.UITheme;
import com.cyberday1.neoorigins.client.theme.UIThemeUtils;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/** A keyboard-focusable pack heading with its full name and action in the tooltip. */
final class OriginSectionButton extends Button {
    private final Font font;
    private final Component label;
    private final boolean collapsed;

    OriginSectionButton(Font font, int x, int y, int width, int height,
                        String name, boolean collapsed, OnPress toggle) {
        super(x, y, width, height, Component.translatable(collapsed
            ? "gui.neoorigins.picker.expand_pack" : "gui.neoorigins.picker.collapse_pack", name),
            toggle, DEFAULT_NARRATION);
        this.font = font;
        this.collapsed = collapsed;
        this.label = fit(font, name.toUpperCase(Locale.ROOT), width - 12);
        setTooltip(Tooltip.create(getMessage()));
    }

    private static Component fit(Font font, String text, int width) {
        Component full = UIThemeUtils.themed(Component.literal(text));
        if (font.width(full) <= width) return full;
        int start = 0, end = text.codePointCount(0, text.length());
        while (start < end) {
            int mid = (start + end + 1) / 2;
            String shortened = text.substring(0, text.offsetByCodePoints(0, mid)) + "...";
            if (font.width(UIThemeUtils.themed(Component.literal(shortened))) <= width) start = mid;
            else end = mid - 1;
        }
        return UIThemeUtils.themed(Component.literal(text.substring(0, text.offsetByCodePoints(0, start)) + "..."));
    }

    @Override
    public void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        UITheme theme = UITheme.current();
        int x = getX(), cy = getY() + getHeight() / 2;
        boolean hot = isHovered() || isFocused();
        int ink = hot ? theme.headerColor() : theme.accentColor();
        g.fill(x, cy - 1, x + 7, cy + 1, ink);
        if (collapsed) g.fill(x + 3, cy - 4, x + 4, cy + 4, ink);
        g.text(font, label, x + 10, cy - 4, theme.headerColor(), false);
        if (hot) g.fill(x + 10, cy + 6, x + 10 + font.width(label), cy + 7, ink);
    }
}
