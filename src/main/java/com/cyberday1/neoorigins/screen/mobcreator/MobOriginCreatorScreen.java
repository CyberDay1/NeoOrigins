package com.cyberday1.neoorigins.screen.mobcreator;

import com.cyberday1.neoorigins.screen.creator.CreatorHost;
import com.cyberday1.neoorigins.screen.creator.CreatorStyle;
import com.cyberday1.neoorigins.screen.mobcreator.model.MobOriginDraft;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Mob Origin Creator — the tabbed shell, mirroring {@code OriginCreatorScreen}.
 * Implements {@link CreatorHost} so the shared picker/form widgets work
 * verbatim. Save/Apply result feedback reuses {@code ClientCreatorState}
 * (the {@code CreatorResultPayload} channel is shared).
 */
public class MobOriginCreatorScreen extends Screen implements CreatorHost {

    private static final int TITLE_Y = 12, TAB_STRIP_Y = 28, TAB_H = 18;
    private static final int CONTENT_TOP_GAP = 8, HELP_H = 14, BOTTOM_BAR = 48;

    private final Screen parent;
    private MobOriginDraft draft;
    private List<MobCreatorTab> tabs = newTabs();
    private int activeTab = 0;
    private final com.cyberday1.neoorigins.screen.creator.OverlayEscape escape =
        new com.cyberday1.neoorigins.screen.creator.OverlayEscape();
    private final com.cyberday1.neoorigins.screen.creator.widget.ConfirmOverlay confirm =
        new com.cyberday1.neoorigins.screen.creator.widget.ConfirmOverlay();
    private int panelX, panelW, contentX, contentY, contentW, contentH;

    public MobOriginCreatorScreen(Screen parent, MobOriginDraft draft) {
        super(Component.translatable("screen.neoorigins.mob_creator"));
        this.parent = parent;
        this.draft = draft;
        com.cyberday1.neoorigins.client.ClientCreatorState.clear();
    }

    private static List<MobCreatorTab> newTabs() {
        return List.of(new MobIdentityTab(), new MobPowersTab(), new MobSpawnRulesTab(),
            new MobDropsTab(), new MobJsonPreviewTab());
    }

    public MobOriginDraft draft() { return draft; }
    @Override public Font font() { return font; }

    @Override
    public <T extends GuiEventListener & Renderable & NarratableEntry> T register(T widget) {
        return addRenderableWidget(widget);
    }

    /** Input-only registration (no auto-render) — see {@link CreatorHost}. */
    @Override
    public <T extends GuiEventListener & Renderable & NarratableEntry> T registerInputOnly(T widget) {
        return addWidget(widget);
    }

    @Override public void requestRebuild() { rebuild(); }
    @Override public int hostWidth()  { return width; }
    @Override public int hostHeight() { return height; }
    @Override
    public void trackOverlay(com.cyberday1.neoorigins.screen.creator.OverlayEscape.Overlay overlay) {
        escape.track(overlay);
    }

    private void pushActiveTab() {
        if (!confirm.isOpen()) tabs.get(activeTab).pushToDraft();
    }

    @Override
    protected void repositionElements() {
        // A resize rebuilds the widgets from the draft, including unfinished JSON.
        pushActiveTab();
        super.repositionElements();
    }

    @Override
    protected void init() {
        panelW = Math.min(width - 40, 480);
        panelX = (width - panelW) / 2;
        int stripBottom = TAB_STRIP_Y + TAB_H;
        contentX = panelX;
        contentY = stripBottom + CONTENT_TOP_GAP;
        contentW = panelW;
        contentH = (height - BOTTOM_BAR) - contentY;
        rebuild();
    }

    private void rebuild() {
        clearWidgets();
        escape.reset();
        if (confirm.isOpen()) {
            confirm.build(this);
            return;
        }
        int n = tabs.size();
        int tabW = panelW / n;
        for (int i = 0; i < n; i++) {
            final int idx = i;
            int tx = panelX + i * tabW;
            int tw = (i == n - 1) ? panelW - i * tabW : tabW;
            addRenderableWidget(Button.builder(tabs.get(i).title(), b -> switchTo(idx))
                .bounds(tx, TAB_STRIP_Y, tw - 2, TAB_H).build());
        }
        MobCreatorTab tab = tabs.get(activeTab);
        tab.init(this, contentX, contentY + HELP_H, contentW, contentH - HELP_H);
        tab.pullFromDraft();

        int by = height - 26, gap = 4, bw = Math.min(78, (width - 16 - gap * 3) / 4);
        int total = bw * 4 + gap * 3;
        int bx = (width - total) / 2;
        addRenderableWidget(Button.builder(
                Component.translatable("gui.neoorigins.mob_creator.new"), b -> askNew())
            .bounds(bx, by, bw, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.neoorigins.mob_creator.save"), b -> sendSave())
            .bounds(bx + bw + gap, by, bw, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.neoorigins.mob_creator.apply"), b -> sendApply())
            .bounds(bx + (bw + gap) * 2, by, bw, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.neoorigins.info.close"), b -> onClose())
            .bounds(bx + (bw + gap) * 3, by, bw, 20).build());
    }

    /** Save-block reason shown above the button bar; "" when save is allowed. */
    private String blockMsg = "";

    private void sendSave() {
        tabs.get(activeTab).pushToDraft();
        // Inline save gate: run the SAME validator the server gate runs (it is
        // environment-neutral — codec + serializer only), so a draft the server
        // would reject is stopped here with the reason visible at the buttons.
        var result = com.cyberday1.neoorigins.service.MobCreatorValidator.validate(draft);
        if (!result.ok()) {
            java.util.List<String> errs = result.errors();
            blockMsg = "✕ Can't save — " + errs.size() + " problem"
                + (errs.size() == 1 ? "" : "s") + ": " + trim(errs.get(0));
            return;
        }
        blockMsg = "";
        com.cyberday1.neoorigins.client.ClientCreatorState.mobDraft().saveSent(draft);
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
            new com.cyberday1.neoorigins.network.payload.SaveMobOriginPayload(
                com.cyberday1.neoorigins.service.MobOriginDraftJson.toJson(draft)));
    }

    /** Keep the save-block line to one readable row. */
    private static String trim(String s) {
        return s.length() > 70 ? s.substring(0, 67) + "…" : s;
    }

    private void sendApply() {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
            new com.cyberday1.neoorigins.network.payload.ApplyMobPackPayload());
    }

    /** New: asks first unless the draft would lose nothing. */
    private void askNew() {
        tabs.get(activeTab).pushToDraft();
        if (com.cyberday1.neoorigins.client.ClientCreatorState.mobDraft().discardable(draft)) {
            startNew();
            return;
        }
        confirm.open(Component.translatable("gui.neoorigins.creator.new.title"),
            Component.translatable("gui.neoorigins.creator.new.body"),
            Component.translatable("gui.neoorigins.creator.new.confirm"),
            this::startNew, this::rebuild);
        rebuild();
    }

    private void startNew() {
        draft = com.cyberday1.neoorigins.client.ClientCreatorState.mobDraft().renew(draft);
        tabs = newTabs(); // drops tab state and any picker open in a tab
        activeTab = 0;
        blockMsg = "";
        com.cyberday1.neoorigins.client.ClientCreatorState.clear();
        rebuild();
    }

    private void switchTo(int idx) {
        if (idx == activeTab) return;
        tabs.get(activeTab).pushToDraft();
        activeTab = idx;
        rebuild();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, CreatorStyle.SCRIM);
        g.drawCenteredString(font, getTitle(), width / 2, TITLE_Y, CreatorStyle.TEXT);
        if (confirm.isOpen()) {
            confirm.renderBackdrop(g);
            super.render(g, mouseX, mouseY, partial);
            return;
        }
        CreatorStyle.panel(g, contentX - 1, contentY - CONTENT_TOP_GAP / 2 - 1,
            contentW + 2, contentH + CONTENT_TOP_GAP / 2 + 2);
        tabs.get(activeTab).renderBackdrop(g);
        super.render(g, mouseX, mouseY, partial);

        int n = tabs.size();
        int tabW = panelW / n;
        int hx = panelX + activeTab * tabW;
        int hw = (activeTab == n - 1) ? panelW - activeTab * tabW : tabW;
        g.fill(hx, TAB_STRIP_Y + TAB_H - 1, hx + hw - 2, TAB_STRIP_Y + TAB_H + 1,
            CreatorStyle.ACCENT);

        MobCreatorTab active = tabs.get(activeTab);
        g.drawString(font, active.help(), contentX + CreatorStyle.PAD, contentY + 2,
            CreatorStyle.TEXT_DIM, false);
        CreatorStyle.divider(g, contentX + 4, contentY + HELP_H - 3, contentW - 8);
        pendingTip = null;
        active.render(g, mouseX, mouseY, partial,
            contentX, contentY + HELP_H, contentW, contentH - HELP_H);

        // Save-block reason (client gate) takes precedence over the latest
        // server Save/Apply result.
        if (!blockMsg.isEmpty()) {
            g.drawCenteredString(font, Component.literal(blockMsg),
                width / 2, height - 42, CreatorStyle.ERR);
        } else {
            String msg = com.cyberday1.neoorigins.client.ClientCreatorState.lastMessage();
            if (!msg.isEmpty()) {
                int color = com.cyberday1.neoorigins.client.ClientCreatorState.lastOk()
                    ? CreatorStyle.OK : CreatorStyle.ERR;
                g.drawCenteredString(font, Component.literal(msg), width / 2, height - 42, color);
            }
        }
        if (pendingTip != null && !pendingTip.isEmpty()) {
            g.flush();
            CreatorStyle.tooltip(g, font, pendingTip, tipX, tipY, width, height);
        }
    }

    private java.util.List<String> pendingTip;
    private int tipX, tipY;

    @Override
    public void queueTooltip(java.util.List<String> lines, int mx, int my) {
        this.pendingTip = lines; this.tipX = mx; this.tipY = my;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (confirm.isOpen()) return super.mouseScrolled(mx, my, sx, sy);
        if (tabs.get(activeTab).mouseScrolled(mx, my, sx, sy)) return true;
        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) { }

    @Override
    protected void renderBlurredBackground(float partialTick) { }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        // Escape backs out of the open picker first; vanilla's Escape closes the screen.
        if (key == 256 /* GLFW_KEY_ESCAPE */ && escape.closeTop()) return true;
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void onClose() {
        pushActiveTab();
        Minecraft.getInstance().setScreen(parent);
    }
}
