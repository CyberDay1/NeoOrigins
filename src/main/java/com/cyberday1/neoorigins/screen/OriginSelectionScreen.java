package com.cyberday1.neoorigins.screen;

import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.client.theme.PanelRenderer;
import com.cyberday1.neoorigins.client.theme.UITheme;
import com.cyberday1.neoorigins.client.theme.UIThemeUtils;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.screen.detail.OriginDetailPanel;
import com.cyberday1.neoorigins.screen.model.OriginDetailViewModel;
import com.cyberday1.neoorigins.screen.model.OriginListEntry;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import java.util.ArrayList;
import java.util.List;

public class OriginSelectionScreen extends Screen implements PickerScreen {

    // ── Layout constants ──────────────────────────────────────────────────────
    private static final int PANEL_TOP        = 44;
    private static final int PANEL_BTM_MARGIN = 32;
    private static final int SEARCH_H         = 16;
    private static final int SEARCH_GAP       = 3;
    private static final int LIST_BTN_H       = 28;
    /** Negative on purpose: the scroll texture's art occupies only the middle
     *  ~13 of its 25px, leaving transparent top/bottom margins that stretch to
     *  ~6–7px at this button height. Overlapping the rows by that much packs the
     *  *opaque* scrolls to a tight ~4px visual gap without ever overlapping the
     *  art itself (the overlap lands entirely in the transparent margins). */
    private static final int LIST_BTN_GAP     = -9;
    private static final int MIN_LEFT_W       = 120;
    private static final int MAX_LEFT_W       = 160;
    private static final int PANEL_GAP        = 8;
    /** Inset for widgets inside the parchment panel — must clear the
     *  9-slice burnt-edge band (12px corners in {@link UITheme#PARCHMENT})
     *  plus a few pixels of breathing room so the curl decoration stays
     *  uninterrupted. */
    private static final int PANEL_INSET      = 16;
    /** Vertical padding from parchment top to the search box — same 12-px
     *  burnt-edge clearance as {@link #PANEL_INSET}. */
    private static final int SEARCH_TOP_PAD   = 16;

    private final boolean isOrb;
    private final boolean forceReselect;
    private final java.util.List<net.minecraft.resources.Identifier> scopedLayers;
    private final OriginSelectionPresenter presenter = new OriginSelectionPresenter();

    /**
     * Sort choice survives screen close → reopen within the same session.
     * Starts null and is seeded from the {@code default_sort} client config on
     * first open (config isn't reliably loaded at class-init time); a cycled
     * choice then overrides it for the rest of the session.
     */
    private static OriginSelectionPresenter.SortMode lastSortMode = null;

    // Computed layout geometry
    private int panelX, panelBottom, leftW, rightX, rightW, listTop, listVisibleCount;

    /** Shared right-hand detail view. Built in init() — Screen.font is null
     *  until then. Static evolution path only; no live kill progress here. */
    private OriginDetailPanel detail;

    // Widgets
    private final List<Button> listButtons = new ArrayList<>();
    private OriginListScrollbar scrollbar;
    private double listGrab = Double.NaN;
    private Button confirmButton;

    public OriginSelectionScreen(boolean isOrb) {
        this(isOrb, false, java.util.List.of());
    }

    public OriginSelectionScreen(boolean isOrb, boolean forceReselect) {
        this(isOrb, forceReselect, java.util.List.of());
    }

    public OriginSelectionScreen(boolean isOrb, boolean forceReselect,
                                 java.util.List<net.minecraft.resources.Identifier> scopedLayers) {
        super(Component.translatable("screen.neoorigins.choose_origin"));
        this.isOrb = isOrb;
        this.forceReselect = forceReselect;
        this.scopedLayers = scopedLayers == null ? java.util.List.of() : java.util.List.copyOf(scopedLayers);
    }

    // ── Initialisation ────────────────────────────────────────────────────────

    @Override
    protected void init() {
        presenter.setScopedLayers(scopedLayers);
        presenter.setForceReselect(forceReselect);
        if (lastSortMode == null) {
            lastSortMode = com.cyberday1.neoorigins.client.NeoOriginsClientConfig.defaultSortMode();
        }
        presenter.setSortMode(lastSortMode);
        // Screen.font is only populated by the time init() runs, so the panel
        // cannot be a field initialiser.
        detail = new OriginDetailPanel(font);
        boolean hasPending = presenter.init();
        if (!hasPending) { onClose(); return; }
        int totalW       = Math.max(280, width - 40);
        leftW            = Mth.clamp((int)(totalW * 0.24f), MIN_LEFT_W, MAX_LEFT_W);
        panelX           = (width - totalW) / 2;
        panelBottom      = height - PANEL_BTM_MARGIN;
        rightX           = panelX + leftW + PANEL_GAP;
        rightW           = totalW - leftW - PANEL_GAP;
        detail.setBounds(rightX, PANEL_TOP, rightW, panelBottom - PANEL_TOP);
        listTop          = PANEL_TOP + SEARCH_TOP_PAD + SEARCH_H + SEARCH_GAP;
        // Clamp the visible row count to the parchment *interior* — clearing the
        // bottom burnt-edge curl AND reserving the last row's full height. Using
        // the raw panelBottom here let the bottom rows spill past the scroll onto
        // the curl at low GUI scale / high resolution.
        int listBottomLimit = panelBottom - PANEL_INSET;
        int listRowStep     = LIST_BTN_H + listRowGap();
        listVisibleCount = Math.max(1, (listBottomLimit - listTop - LIST_BTN_H) / listRowStep + 1);
        presenter.buildRows();
        refreshWidgets();
        updateDetail();
    }

    private void advanceLayer() {
        presenter.buildRows();
        refreshWidgets();
        updateDetail();
    }

    private void selectOrigin(Identifier id) {
        presenter.select(id);
        for (Button button : listButtons) {
            if (button instanceof OriginButton b) b.setSelected(b.getOrigin().id().equals(id));
        }
        updateConfirm();
        updateDetail();
    }

    /** Confirm is live only for a pick the server would take; a claimed one says so. */
    private void updateConfirm() {
        if (confirmButton == null) return;
        String owner = presenter.claimedBy(presenter.selectedOriginId());
        confirmButton.active = presenter.canConfirm();
        confirmButton.setMessage(Component.translatable(
            owner == null ? "gui.neoorigins.button.confirm" : "gui.neoorigins.picker.claimed"));
        confirmButton.setTooltip(OriginButton.claimTooltip(owner));
    }

    @Override
    public void onClaimsChanged() {
        if (!presenter.isDone()) refreshWidgets();
    }

    private void confirmSelection() {
        if (presenter.selectedOriginId() == null) return;
        boolean keepGoing = presenter.confirm();
        if (!keepGoing) { onClose(); return; }
        advanceLayer();
    }

    private void updateDetail() {
        detail.setOrigin(OriginDetailViewModel.compute(presenter.selectedOriginId(),
            CLASS_LAYER_ID.equals(presenter.currentLayer() != null ? presenter.currentLayer().id() : null)));
    }

    private void refreshWidgets() {
        clearWidgets();
        listButtons.clear();
        listGrab = Double.NaN;

        // Sort cycle — parchment-skinned. Displays the current sort label
        // and advances to the next mode on click. Width/position chosen so it
        // doesn't collide with the centred layer title or the right-aligned
        // "n / total" progress text.
        var modes = OriginSelectionPresenter.SortMode.values();
        var sortCycle = ParchmentButton.parchment(sortModeLabel(presenter.sortMode()), b -> {
            var current = presenter.sortMode();
            int next = (current.ordinal() + 1) % modes.length;
            var nextMode = modes[next];
            lastSortMode = nextMode;
            presenter.setSortMode(nextMode);
            presenter.buildRows();
            refreshWidgets();
        }).bounds(width - 10 - 110, 8, 110, 22).shortStyle(true).build();
        addRenderableWidget(sortCycle);

        var search = new ParchmentEditBox(font, panelX + PANEL_INSET, PANEL_TOP + SEARCH_TOP_PAD, leftW - 2 * PANEL_INSET, SEARCH_H,
            UIThemeUtils.themed(Component.translatable("gui.neoorigins.search.label")));
        search.setMaxLength(64);
        search.setHint(UIThemeUtils.themed(Component.translatable("gui.neoorigins.search.hint")));
        search.setTextColor(UITheme.current().descriptionColor());
        search.setValue(presenter.searchText());
        search.setResponder(text -> { if (presenter.setSearch(text)) refreshRows(); });
        addRenderableWidget(search);

        refreshRows();

        var layer = presenter.currentLayer();
        int cy = height - 32;
        int cx = width / 2;

        var randomBtn = ParchmentButton.parchment(Component.translatable("button.neoorigins.random"), b -> {
            Identifier id = presenter.randomId();
            if (id != null) selectOrigin(id);
        }).bounds(panelX, cy, 70, 28).build();
        randomBtn.visible = layer.allowRandom();
        addRenderableWidget(randomBtn);

        var backBtn = ParchmentButton.parchment(Component.translatable("gui.neoorigins.button.back"), b -> {
            if (presenter.back()) advanceLayer();
        }).bounds(cx - 92, cy, 80, 28).build();
        backBtn.active = presenter.currentLayerIndex() > 0;
        addRenderableWidget(backBtn);

        confirmButton = ParchmentButton.parchment(Component.translatable("gui.neoorigins.button.confirm"), b -> confirmSelection())
            .bounds(cx + 12, cy, 80, 28).build();
        updateConfirm();
        addRenderableWidget(confirmButton);
    }

    /** Keep the search box, cursor and other controls alive while the visible slice changes. */
    private void refreshRows() {
        for (Button button : listButtons) removeWidget(button);
        listButtons.clear();
        List<OriginListEntry> rows = presenter.filteredRows();
        int right = panelX + leftW - PANEL_INSET;
        scrollbar = new OriginListScrollbar(right - 1, listTop, panelBottom - PANEL_INSET - listTop,
            listVisibleCount, rows.size(), presenter.listScrollOffset());
        int offset = scrollbar.offset();
        presenter.setListScrollOffset(offset);
        if (!scrollbar.shown()) listGrab = Double.NaN;
        int rowX = panelX + PANEL_INSET;
        int rowW = right - rowX - (scrollbar.shown() ? 4 : 0);
        int step = LIST_BTN_H + listRowGap();
        int rowH = Math.min(LIST_BTN_H, step);
        int end    = Math.min(rows.size(), offset + listVisibleCount);
        int btnY   = listTop + (LIST_BTN_H - rowH) / 2;
        for (int i = offset; i < end; i++) {
            OriginListEntry row = rows.get(i);
            if (row.isSectionHeader()) {
                String namespace = row.namespace();
                var heading = new OriginSectionButton(font, rowX, btnY, rowW, rowH, row.displayName(),
                    presenter.sectionCollapsed(namespace), b -> {
                        presenter.toggleSection(namespace);
                        refreshRows();
                    });
                listButtons.add(addRenderableWidget(heading));
            } else {
                Origin origin = OriginDataManager.INSTANCE.getOrigin(row.id());
                if (origin != null) {
                    final Identifier rowId = row.id();
                    var btn = new OriginButton(rowX, btnY, rowW, rowH, LIST_BTN_H, origin,
                        b -> selectOrigin(rowId));
                    btn.setSelected(rowId.equals(presenter.selectedOriginId()));
                    btn.setClaimedBy(presenter.claimedBy(rowId));
                    listButtons.add(addRenderableWidget(btn));
                }
            }
            btnY += step;
        }
    }

    // ── Rendering ─────────────────────────────────────────────────────────────

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        // No-op: we draw our own background in render() to avoid the default
        // darkened overlay that would wash out our custom UI elements.
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        UITheme theme = UITheme.current();
        // Full-screen scrim — kept dark behind the parchment panels.
        g.fill(0, 0, width, height, theme.overlayColor());
        if (presenter.isDone()) return;

        // Title + progress sit on the dark scrim *outside* the parchment, so
        // use a cream parchment-tone (not the dark brown headerColor used on
        // the panels) to keep them readable.
        final int SCRIM_TEXT = 0xFFEBD9B0;
        var layerTitle = UIThemeUtils.themedBold(Component.translatable("screen.neoorigins.choose_prompt", presenter.currentLayer().name()));
        // drawCenteredString forces a drop shadow; use drawString to keep text clean.
        g.text(font, layerTitle, width / 2 - font.width(layerTitle) / 2, 14, SCRIM_TEXT, false);
        Component progComp = UIThemeUtils.themed(Component.literal((presenter.currentLayerIndex() + 1) + " / " + presenter.totalLayers()));
        g.text(font, progComp, width - 10 - font.width(progComp), 32, SCRIM_TEXT, false);

        // Left list panel — parchment 9-slice.
        PanelRenderer.drawPanel(g, theme, panelX - 1, PANEL_TOP - 1, leftW + 2, panelBottom - PANEL_TOP + 2);

        if (scrollbar.shown()) {
            int x = scrollbar.x(), y = scrollbar.thumbTop();
            int w = OriginListScrollbar.WIDTH;
            boolean hot = !Double.isNaN(listGrab) || scrollbar.contains(mouseX, mouseY);
            g.fill(x + 1, scrollbar.top(), x + w - 1, scrollbar.top() + scrollbar.height(), theme.mutedColor());
            g.fill(x, y, x + w, y + scrollbar.thumbHeight(), hot ? theme.headerColor() : theme.accentColor());

            var hint = UIThemeUtils.themed(Component.translatable("gui.neoorigins.hint.scroll"));
            int hintY = PANEL_TOP - 10;
            // Same cream parchment-tone as the title — readable on the scrim.
            g.text(font, hint, panelX, hintY, 0xFFEBD9B0, false);
        }

        super.extractRenderState(g, mouseX, mouseY, partial);
        detail.render(g);
    }

    /** Translation-key label for a sort mode, wrapped in the active theme font. */
    private Component sortModeLabel(OriginSelectionPresenter.SortMode mode) {
        String key = switch (mode) {
            case MANUAL     -> "gui.neoorigins.sort.manual";
            case NAME_ASC   -> "gui.neoorigins.sort.name_asc";
            case NAME_DESC  -> "gui.neoorigins.sort.name_desc";
            case CLASS      -> "gui.neoorigins.sort.class";
            case IMPACT_ASC -> "gui.neoorigins.sort.impact";
        };
        return UIThemeUtils.themed(Component.translatable(key));
    }

    // ── Scrolling ─────────────────────────────────────────────────────────────

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (sy != 0 && mx >= panelX && mx <= panelX + leftW && my >= listTop && my <= panelBottom) {
            scrollTo(presenter.listScrollOffset() + (sy > 0 ? -1 : 1));
            return true;
        }
        if (detail.mouseScrolled(mx, my, sy)) return true;
        return super.mouseScrolled(mx, my, sx, sy);
    }

    private void scrollTo(int row) {
        int max = Math.max(0, presenter.filteredRows().size() - listVisibleCount);
        int next = Math.max(0, Math.min(max, row));
        if (next == presenter.listScrollOffset()) return;
        presenter.setListScrollOffset(next);
        refreshRows();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean fromWidget) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && scrollbar != null && scrollbar.contains(event.x(), event.y())) {
            listGrab = scrollbar.grabOffset(event.y());
            scrollTo(scrollbar.offsetAt(event.y(), listGrab));
            return true;
        }
        if (detail.mouseClicked(event.x(), event.y(), event.button())) return true;
        return super.mouseClicked(event, fromWidget);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && !Double.isNaN(listGrab)) {
            scrollTo(scrollbar.offsetAt(event.y(), listGrab));
            return true;
        }
        if (detail.mouseDragged(event.x(), event.y(), event.button())) return true;
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && !Double.isNaN(listGrab)) {
            listGrab = Double.NaN;
            return true;
        }
        if (detail.mouseReleased(event.x(), event.y(), event.button())) return true;
        return super.mouseReleased(event);
    }

    /**
     * Vertical gap between consecutive list rows. The parchment scroll art has
     * transparent top/bottom margins, so rows are overlapped ({@link #LIST_BTN_GAP}
     * is negative) to pack the opaque scrolls to a tight ~4px visual gap. The flat
     * skin paints solid rectangles with no transparent margin, so a negative step
     * would make the rows literally overlap into one block — it needs a real
     * positive gap instead.
     */
    private static int listRowGap() {
        return UITheme.current().flat() ? 4 : LIST_BTN_GAP;
    }

    @Override public boolean isPauseScreen() { return false; }

    private static final Identifier CLASS_LAYER_ID = PickerCloseBehaviour.CLASS_LAYER_ID;

    @Override
    public boolean shouldCloseOnEsc() { return PickerCloseBehaviour.shouldCloseOnEsc(isOrb, presenter); }

    @Override
    public void onClose() { PickerCloseBehaviour.onPickerClosed(isOrb, presenter); }
}
