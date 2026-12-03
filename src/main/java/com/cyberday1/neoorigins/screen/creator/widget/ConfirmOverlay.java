package com.cyberday1.neoorigins.screen.creator.widget;

import com.cyberday1.neoorigins.screen.creator.CreatorHost;
import com.cyberday1.neoorigins.screen.creator.CreatorStyle;
import com.cyberday1.neoorigins.screen.creator.OverlayEscape;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * A yes/no question that takes over the creator while open, like the template
 * picker. Cancel and Escape back out without running the action.
 */
public final class ConfirmOverlay implements OverlayEscape.Overlay {

    private static final int W = 260, H = 74, HEADER_H = 18, BTN_W = 80;

    private boolean open;
    private Component title = Component.empty(), body = Component.empty(), yes = Component.empty();
    private Runnable onYes, onClose;
    private CreatorHost parent;
    private int x, y, w;

    @Override public boolean isOpen() { return open; }

    /** {@code onYes} runs on confirm, {@code onClose} on Cancel or Escape. */
    public void open(Component title, Component body, Component yes, Runnable onYes, Runnable onClose) {
        this.open = true;
        this.title = title;
        this.body = body;
        this.yes = yes;
        this.onYes = onYes;
        this.onClose = onClose;
    }

    public void build(CreatorHost parent) {
        this.parent = parent;
        w = Math.min(W, parent.hostWidth() - 20);
        x = (parent.hostWidth() - w) / 2;
        y = (parent.hostHeight() - H) / 2;
        if (open) parent.trackOverlay(this);
        int by = y + H - 26;
        parent.register(Button.builder(yes, b -> confirm())
            .bounds(x + w / 2 - BTN_W - 4, by, BTN_W, 20).build());
        parent.register(Button.builder(Component.translatable("gui.cancel"), b -> cancel())
            .bounds(x + w / 2 + 4, by, BTN_W, 20).build());
    }

    private void confirm() {
        Runnable r = onYes;
        open = false;
        if (r != null) r.run();
    }

    @Override
    public void cancel() {
        Runnable r = onClose;
        open = false;
        if (r != null) r.run();
    }

    public void renderBackdrop(GuiGraphicsExtractor g) {
        if (!open || parent == null) return;
        Font font = parent.font();
        g.fill(0, 0, parent.hostWidth(), parent.hostHeight(), CreatorStyle.SCRIM);
        CreatorStyle.panel(g, x, y, w, H);
        g.fill(x + 1, y + 1, x + w - 1, y + HEADER_H, CreatorStyle.PANEL_BG);
        g.centeredText(font, title, x + w / 2, y + 5, CreatorStyle.SECTION);
        CreatorStyle.divider(g, x + 1, y + HEADER_H, w - 2);
        g.centeredText(font, body, x + w / 2, y + HEADER_H + 9, CreatorStyle.TEXT);
    }
}
