package com.cyberday1.neoorigins.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Drag-and-drop editor for the NeoOrigins HUD: resource bars plus the
 * ability cluster. Click and drag to move; positions persist on close.
 * Clicking also selects an element, and the +/- buttons, or the scroll wheel
 * over an element, resize it between 50% and 200% in 25% steps. A bar's size
 * is the one the origin editor's slider sets; on ability elements the icon,
 * sweep, countdown and labels scale together.
 *
 * <p>The ability cluster additionally supports:
 * <ul>
 *   <li><b>Rotate</b> — flips the cluster between horizontal and vertical
 *       (merged mode only; a single split slot has no orientation);</li>
 *   <li><b>Split / Merge</b> — split turns every slot into its own
 *       independently draggable element (keyed by power id); slots you never
 *       move keep their cluster-layout spot, and Merge returns to the single
 *       cluster without forgetting the per-slot positions.</li>
 * </ul>
 * All geometry comes from {@link CooldownClusterLayout}, the same math the
 * HUD overlay renders and hit-tests with, so what you place here is exactly
 * what you get in-world.
 *
 * <p>Resource bars are drawn by the HUD's own {@link ResourceHudOverlay#drawBar}
 * with linked previews in saved order. Unlinked hidden bars are parked
 * above the automatic stack. Only a dragged bar is pinned on close and
 * the rest keep following the default stack. Link selects a second bar
 * to place above the selected bar. Dragging either moves their shared base.
 *
 * <p>With a bar selected, <b>Name</b> and <b>Count</b> show or hide that bar's
 * name and value/max readout, over the client-wide switches; flipping one back
 * to what the switch says drops the bar's own setting. The stack, the editor's
 * hit boxes and the HUD all read the same per-bar setting through
 * {@link ResourceHudOverlay#stackBar}.
 */
public class ResourceHudEditorScreen extends Screen {

    private static final int GRAB_PAD = 6;       // extra grab area around bar
    private static final int LABEL_HEIGHT = 9;

    private static final int BG_COLOR = 0xAA000000;
    private static final int BACKDROP = 0xCC060610;
    /** Laid over a bar the HUD hides right now. */
    private static final int HIDDEN_DIM = 0xA0060610;
    private static final int BORDER_COLOR = 0xFF333333;
    private static final int BORDER_DRAG = 0xFF55FF55;
    private static final int BORDER_SELECTED = 0xFFFFD75A;
    private static final int LABEL_COLOR = 0xFFCCCCCC;
    private static final int CD_BAR_FILL = 0xFF4A90D9;

    private static final float SCALE_STEP = HudScaleStep.STEP;

    /**
     * One draggable element. {@code data != null} → resource bar.
     * {@code slot != null} → one split ability slot. Both null → the merged
     * ability cluster ({@code vertical} only meaningful there and on split
     * slots; a resource bar's {@code scale} is its bar scale, the value the
     * origin editor's slider also sets).
     */
    private record Widget(String id, ClientResourceState.ResourceEntry data,
                          CooldownHudOverlay.RenderSlot slot,
                          float xPct, float yPct, float scale, boolean vertical) {
        boolean isCluster() { return data == null && slot == null; }
        boolean isAbility() { return data == null; }
        Widget at(float x, float y)      { return new Widget(id, data, slot, x, y, scale, vertical); }
        Widget scaled(float s)           { return new Widget(id, data, slot, xPct, yPct, s, vertical); }
        Widget rotated()                 { return new Widget(id, data, slot, xPct, yPct, scale, !vertical); }
    }

    private final List<Widget> widgets = new ArrayList<>();
    /**
     * Widgets the user placed this session: ability widgets moved or scaled,
     * resource bars dragged. A bar only resized keeps following the stack.
     */
    private final Set<String> touched = new HashSet<>();
    private boolean split;
    private int dragging = -1;
    private int selected = -1;           // widget targeted by +/- and scroll scale
    private double dragOffX, dragOffY;
    private Button rotateBtn, splitBtn, nameBtn, countBtn, linkBtn, unlinkBtn;
    private Button gapLess, gapReset, gapMore;
    private static final int SNAP_DISTANCE = 5;
    private boolean linking;

    public ResourceHudEditorScreen() {
        super(Component.translatable("screen.neoorigins.hud_editor"));
    }

    /** Without a running client: 26.x's Screen takes its font at construction. */
    ResourceHudEditorScreen(Minecraft minecraft, Font font) {
        super(minecraft, font, Component.translatable("screen.neoorigins.hud_editor"));
    }

    @Override
    protected void init() {
        split = ResourceHudPositions.isSplitCooldown();
        rebuildWidgets(false);

        int cx = width / 2;
        rotateBtn = addRenderableWidget(Button.builder(
            Component.translatable("screen.neoorigins.hud_editor.rotate"), b -> {
                for (int i = 0; i < widgets.size(); i++) {
                    if (widgets.get(i).isCluster()) {
                        widgets.set(i, widgets.get(i).rotated());
                        touched.add(widgets.get(i).id());
                    }
                }
            }).bounds(cx - 155, 6, 70, 20).build());
        splitBtn = addRenderableWidget(Button.builder(splitLabel(), b -> {
            persistAbilityWidgets();           // keep current drag state across the rebuild
            split = !split;
            ResourceHudPositions.setSplitCooldown(split);
            rebuildWidgets(true);
            splitBtn.setMessage(splitLabel());
            rotateBtn.active = !split;
        }).bounds(cx - 80, 6, 70, 20).build());
        rotateBtn.active = !split;

        addRenderableWidget(Button.builder(Component.translatable("screen.neoorigins.hud_editor.reset"), b -> {
            ResourceHudPositions.resetLinks();
            for (var w : widgets) {
                ResourceHudPositions.remove(w.id());
                if (w.data() != null) {
                    ResourceHudPositions.setBarScale(w.id(), 1.0f);
                    ResourceHudPositions.setBarLabel(w.id(), null);
                    ResourceHudPositions.setBarValue(w.id(), null);
                }
            }
            ResourceHudPositions.remove(CooldownHudOverlay.POSITION_KEY);
            ResourceHudPositions.removeByPrefix(CooldownClusterLayout.SLOT_KEY_PREFIX);
            ResourceHudPositions.setSplitCooldown(false);
            ResourceHudPositions.save();
            split = false;
            touched.clear();
            rebuildWidgets(false);
            splitBtn.setMessage(splitLabel());
            rotateBtn.active = true;
        }).bounds(cx - 5, 6, 70, 20).build());

        addRenderableWidget(Button.builder(Component.literal("-"),
            b -> nudgeScale(-SCALE_STEP)).bounds(cx + 70, 6, 20, 20).build());
        addRenderableWidget(Button.builder(Component.literal("+"),
            b -> nudgeScale(SCALE_STEP)).bounds(cx + 95, 6, 20, 20).build());

        // A second row, so the first still fits the narrowest GUI scale.
        nameBtn = addRenderableWidget(Button.builder(textLabel(true, false), b -> toggleText(true))
            .bounds(cx - 155, 30, 80, 20).build());
        countBtn = addRenderableWidget(Button.builder(textLabel(false, false), b -> toggleText(false))
            .bounds(cx - 72, 30, 80, 20).build());
        linkBtn = addRenderableWidget(Button.builder(Component.translatable("screen.neoorigins.hud_editor.link"), b -> {
            linking = !linking;
            updateTextButtons();
        }).bounds(cx + 11, 30, 68, 20).build());
        unlinkBtn = addRenderableWidget(Button.builder(Component.translatable("screen.neoorigins.hud_editor.unlink"), b -> {
            Widget bar = selectedBar();
            if (bar != null) ResourceHudPositions.unlink(bar.id());
            linking = false;
            relayoutBars();
            updateTextButtons();
        }).bounds(cx + 82, 30, 73, 20).build());
        gapLess = addRenderableWidget(Button.builder(Component.literal("-"), b -> adjustGap(-1))
            .bounds(cx - 155, 54, 20, 20).build());
        gapReset = addRenderableWidget(Button.builder(Component.translatable("screen.neoorigins.hud_editor.gap_auto"),
            b -> adjustGap(0)).bounds(cx - 132, 54, 102, 20).build());
        gapReset.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
            Component.translatable("screen.neoorigins.hud_editor.gap_hint")));
        gapMore = addRenderableWidget(Button.builder(Component.literal("+"), b -> adjustGap(1))
            .bounds(cx - 27, 54, 20, 20).build());
        updateTextButtons();
    }

    /** The selected widget when it is a resource bar, else null. */
    private Widget selectedBar() {
        if (selected < 0 || selected >= widgets.size()) return null;
        Widget w = widgets.get(selected);
        return w.data() != null ? w : null;
    }

    private static boolean hasLabel(Widget w) {
        return w.data().label() != null && !w.data().label().isEmpty();
    }

    /** Whether the bar draws its name ({@code name}) or its count, as the HUD resolves it. */
    private static boolean textShown(Widget w, boolean name) {
        return name
            ? hasLabel(w) && ResourceHudPositions.textShown(ResourceHudPositions.getBarLabel(w.id()),
                NeoOriginsClientConfig.isShowResourceLabels())
            : ResourceHudPositions.textShown(ResourceHudPositions.getBarValue(w.id()),
                NeoOriginsClientConfig.isShowResourceValues());
    }

    /** Flips the selected bar's name or count; saved with the rest of the layout on close. */
    private void toggleText(boolean name) {
        Widget w = selectedBar();
        if (w == null) return;
        if (name) {
            ResourceHudPositions.setBarLabel(w.id(), ResourceHudPositions.flipped(
                ResourceHudPositions.getBarLabel(w.id()), NeoOriginsClientConfig.isShowResourceLabels()));
        } else {
            ResourceHudPositions.setBarValue(w.id(), ResourceHudPositions.flipped(
                ResourceHudPositions.getBarValue(w.id()), NeoOriginsClientConfig.isShowResourceValues()));
        }
        // A text line adds rows above or below, so keep a placed bar on screen.
        widgets.set(selected, clampToScreen(w));
        fitPinnedStack();
        updateTextButtons();
    }

    /**
     * Name and Count hide for icon-only indicators, the ability cluster and
     * individual ability slots. Name is greyed out
     * on a bar whose pack gave it an empty label: there is no name to show.
     */
    private void updateTextButtons() {
        if (nameBtn == null) return;      // a rebuild during init, before the buttons
        Widget w = selectedBar();
        boolean hasText = w != null && !ResourceHudOverlay.isFoxIndicator(w.id());
        nameBtn.setVisible(hasText);
        countBtn.setVisible(hasText);
        linkBtn.setVisible(w != null);
        unlinkBtn.setVisible(w != null);
        var links = ResourceHudPositions.links();
        boolean showGap = w != null && !linking && !links.members(w.id()).isEmpty();
        gapLess.setVisible(showGap);
        gapReset.setVisible(showGap);
        gapMore.setVisible(showGap);
        if (w == null) return;
        if (showGap) {
            int gap = links.gap(w.id());
            gapLess.active = gap != 0;
            gapMore.active = gap != ResourceBarLinks.MAX_GAP;
            gapReset.setMessage(gap == ResourceBarLinks.AUTO
                ? Component.translatable("screen.neoorigins.hud_editor.gap_auto")
                : Component.translatable("screen.neoorigins.hud_editor.gap", gap));
        }
        linkBtn.setMessage(Component.translatable(linking ? "gui.cancel" : "screen.neoorigins.hud_editor.link"));
        linkBtn.active = linking || widgets.stream().anyMatch(other -> other.data() != null
            && !links.base(other.id()).equals(links.base(w.id())));
        unlinkBtn.active = !linking && !links.members(w.id()).isEmpty();
        nameBtn.active = hasLabel(w);
        nameBtn.setMessage(textLabel(true, textShown(w, true)));
        countBtn.setMessage(textLabel(false, textShown(w, false)));
    }

    /** "Name: ON" or "Count: OFF", in the vanilla ON / OFF words. */
    private static Component textLabel(boolean name, boolean on) {
        return Component.translatable(name ? "screen.neoorigins.hud_editor.name" : "screen.neoorigins.hud_editor.count",
            Component.translatable(on ? "options.on" : "options.off"));
    }

    private Component splitLabel() {
        return Component.translatable(split
            ? "screen.neoorigins.hud_editor.merge"
            : "screen.neoorigins.hud_editor.split");
    }

    /** The first click starts from the actual space between two preview bars. */
    private int automaticGap(List<String> stack) {
        ResourceBarStacking.Bar lower = null;
        for (String id : stack) {
            for (Widget w : widgets) {
                if (w.data() == null || !w.id().equals(id)) continue;
                var bar = barOf(w);
                if (lower != null) {
                    return ResourceBarStacking.stride(lower, bar) - lower.scaledTop() - bar.scaledBottom();
                }
                lower = bar;
                break;
            }
        }
        return ResourceBarStacking.GAP;
    }

    /** Zero restores automatic spacing. This changes no saved position unless a stack hits an edge. */
    void adjustGap(int step) {
        Widget bar = selectedBar();
        if (bar == null || linking) return;
        var links = ResourceHudPositions.links();
        var stack = links.members(bar.id());
        if (stack.isEmpty()) return;
        int gap = links.gap(bar.id());
        if (gap == ResourceBarLinks.AUTO) gap = automaticGap(stack);
        links.setGap(bar.id(), step == 0 ? ResourceBarLinks.AUTO
            : Math.max(0, Math.min(ResourceBarLinks.MAX_GAP, gap + step)));
        relayoutBars();
        fitPinnedStack();
        updateTextButtons();
    }

    private void nudgeScale(float delta) {
        if (selected < 0 || selected >= widgets.size()) return;
        Widget w = widgets.get(selected);
        float s = HudScaleStep.step(w.scale(), delta);
        if (s != w.scale()) {
            // Growth is anchored top-left, so pull it back if it now crosses an edge.
            widgets.set(selected, clampToScreen(w.scaled(s)));
            if (w.isAbility()) touched.add(w.id());
            else fitPinnedStack();
        }
    }

    /**
     * Rebuilds the widget list from live resource state + saved (or, with
     * {@code fromCurrent}, just-persisted) layout. Resource bars use their
     * saved spot, else the stacked default above the hotbar; ability widgets
     * come from the shared cluster layout.
     */
    private void rebuildWidgets(boolean fromCurrent) {
        linking = false;
        dragging = -1;
        // A rebuild from current state (Split / Merge) keeps bars as they are on
        // screen, since a bar's drag or resize is only written on close.
        java.util.Map<String, Widget> current = new java.util.HashMap<>();
        if (fromCurrent) {
            for (Widget w : widgets) if (w.data() != null) current.put(w.id(), w);
        }
        widgets.clear();
        // Bars with no saved spot get theirs from relayoutBars, as the HUD stacks them.
        for (var entry : ClientResourceState.editorResources().entrySet()) {
            Widget prev = current.get(entry.getKey());
            ResourceHudPositions.Pos saved = ResourceHudPositions.get(entry.getKey());
            if (prev != null) {
                widgets.add(new Widget(entry.getKey(), entry.getValue(), null,
                    prev.xPct(), prev.yPct(), prev.scale(), false));
            } else {
                widgets.add(new Widget(entry.getKey(), entry.getValue(), null,
                    saved != null ? saved.xPct() : 0.0f, saved != null ? saved.yPct() : 0.0f,
                    ResourceHudPositions.getBarScale(entry.getKey()), false));
            }
        }
        relayoutBars();

        var slots = editorSlotsOrMock();
        ResourceHudPositions.Pos cluster = ResourceHudPositions.get(CooldownHudOverlay.POSITION_KEY);
        float cScale = cluster != null ? cluster.effScale() : 1.0f;
        boolean cVert = cluster != null && cluster.vertical();
        int[] origin = CooldownClusterLayout.clusterOrigin(width, height, slots.size(), cluster, cScale);

        selected = -1;
        if (!split) {
            widgets.add(new Widget(CooldownHudOverlay.POSITION_KEY, null, null,
                origin[0] / (float) width, origin[1] / (float) height, cScale, cVert));
            selected = widgets.size() - 1;
        } else {
            var cells = CooldownClusterLayout.clusterCells(origin[0], origin[1], cVert, cScale, slots);
            for (var c : cells) {
                String key = CooldownClusterLayout.slotKey(c.slot());
                ResourceHudPositions.Pos saved = ResourceHudPositions.get(key);
                widgets.add(saved != null
                    ? new Widget(key, null, c.slot(), saved.xPct(), saved.yPct(), saved.effScale(), false)
                    : new Widget(key, null, c.slot(),
                        c.x() / (float) width, c.y() / (float) height, c.scale(), false));
                if (selected < 0) selected = widgets.size() - 1;
            }
        }
        updateTextButtons();
    }

    /** True when a bar keeps its own spot: saved in hud.json, or dragged this session. */
    private boolean pinned(Widget w) {
        return touched.contains(w.id()) || ResourceHudPositions.get(w.id()) != null;
    }

    private static boolean drawnInGame(Widget w) {
        return !ClientResourceState.isEditorPreview(w.id()) && ResourceHudOverlay.drawnInGame(w.id(), w.data());
    }

    /** The stacking entry for a bar widget, at its current size and placement. */
    private ResourceBarStacking.Bar barOf(Widget w) {
        return ResourceHudOverlay.stackBar(w.id(), w.data(), drawnInGame(w),
            pinned(w), w.scale());
    }

    /**
     * Show every linked member in place. Only unlinked hidden bars use
     * the spare slots above the automatic stack. Run before each
     * frame and hit test, so dragging or resizing one bar re-flows the rest.
     */
    void relayoutBars() {
        List<Integer> idx = new ArrayList<>();
        List<ResourceBarStacking.Bar> bars = new ArrayList<>();
        for (int i = 0; i < widgets.size(); i++) {
            if (widgets.get(i).data() == null) continue;
            idx.add(i);
            bars.add(barOf(widgets.get(i)));
        }
        var links = ResourceHudPositions.links();
        int[] offsets = links.offsets(bars, true, height);
        int baseX = ResourceHudOverlay.defaultBaseX(width);
        int baseY = ResourceHudOverlay.defaultBaseY(minecraft, height);
        for (int j = 0; j < idx.size(); j++) {
            int i = idx.get(j);
            Widget bar = widgets.get(i);
            boolean linked = !links.members(bar.id()).isEmpty();
            if (!linked && offsets[j] == ResourceBarStacking.NO_SLOT) continue;
            var pin = linked ? ResourceHudPositions.get(links.base(bar.id())) : null;
            int x = pin == null ? baseX : Math.round(pin.xPct() * width);
            int y = pin == null ? baseY : Math.round(pin.yPct() * height);
            widgets.set(i, bar.at((float) x / width, (float) (y - offsets[j]) / height));
        }
    }

    /** Anchor {x, y} of a resource bar's widget, or null when there is none. */
    int[] barAnchor(String id) {
        for (Widget w : widgets) {
            if (w.data() != null && w.id().equals(id)) {
                return new int[]{Math.round(w.xPct() * width), Math.round(w.yPct() * height)};
            }
        }
        return null;
    }

    /** Writes the ability widgets' current state into {@link ResourceHudPositions} (no disk save). */
    private void persistAbilityWidgets() {
        for (Widget w : widgets) {
            if (w.data() != null) continue;
            if (w.isCluster()) {
                ResourceHudPositions.set(w.id(),
                    new ResourceHudPositions.Pos(w.xPct(), w.yPct(), w.scale(), w.vertical()));
            } else if (touched.contains(w.id()) || ResourceHudPositions.get(w.id()) != null) {
                // Only slots the user actually placed get their own entry —
                // untouched slots keep following the cluster layout.
                ResourceHudPositions.set(w.id(),
                    new ResourceHudPositions.Pos(w.xPct(), w.yPct(), w.scale(), false));
            }
        }
    }

    /**
     * Live-preview cells for the ability cluster: every synced roster slot,
     * shown regardless of the {@code hud_ability_display} mode so the whole
     * cluster can be placed and inspected here. Falls back to two mock cells
     * when nothing is synced yet (no origin / fresh login).
     */
    private static List<CooldownHudOverlay.RenderSlot> editorSlotsOrMock() {
        var cooldowns = ClientCooldownState.getCooldowns();
        List<CooldownHudOverlay.RenderSlot> out = new ArrayList<>();
        for (var e : ClientAbilitySlots.get()) {
            ClientCooldownState.CooldownEntry cd = cooldowns.get(e.slot());
            Object icon = e.icon().isEmpty() ? null : CooldownHudOverlay.resolveIcon(e.icon());
            // Same cooldown-payload icon fallback as the HUD overlay, so the
            // preview shows (and hit-tests) the exact cells the HUD draws.
            if (icon == null && cd != null && !cd.icon().isEmpty()) {
                icon = CooldownHudOverlay.resolveIcon(cd.icon());
            }
            boolean toggledOn = !e.toggleable() || ClientActivePowers.isActive(e.powerId());
            out.add(new CooldownHudOverlay.RenderSlot(e.slot(), e.powerId(), icon, cd,
                e.toggleable(), toggledOn, e.countdown() || (cd != null && cd.countdown())));
        }
        if (out.isEmpty()) {
            out.add(new CooldownHudOverlay.RenderSlot(0, null, null, null, false, true, false));
            out.add(new CooldownHudOverlay.RenderSlot(1, null, null, null, false, true, false));
        }
        return out;
    }

    /** Cells an ability widget currently occupies, in screen coordinates. */
    private List<CooldownClusterLayout.Cell> widgetCells(Widget w, List<CooldownHudOverlay.RenderSlot> slots) {
        int bx = Math.round(w.xPct() * width);
        int by = Math.round(w.yPct() * height);
        if (w.isCluster()) {
            return CooldownClusterLayout.clusterCells(bx, by, w.vertical(), w.scale(), slots);
        }
        return List.of(new CooldownClusterLayout.Cell(w.slot(), bx, by, w.scale()));
    }

    /** Screen-space bounding box {x0, y0, x1, y1} of a widget (borders excluded). */
    private int[] widgetBounds(Widget w, List<CooldownHudOverlay.RenderSlot> slots) {
        int bx = Math.round(w.xPct() * width);
        int by = Math.round(w.yPct() * height);
        if (w.data() != null) {
            return ResourceHudOverlay.barBounds(font, w.data(), barOf(w), bx, by);
        }
        int count = w.isCluster() ? slots.size() : 1;
        int ext = Math.round(CooldownClusterLayout.clusterExtent(count) * w.scale());
        int cellW = Math.round(CooldownHudOverlay.BAR_W * w.scale());
        int cellH = Math.round(CooldownHudOverlay.BAR_H * w.scale());
        // Icon cells rise above the bar row; the label strip on bar cells
        // occupies a similar band, so always reserve the taller of the two.
        int topExt = Math.round(
            Math.max(CooldownHudOverlay.ICON_SIZE - CooldownHudOverlay.BAR_H, LABEL_HEIGHT) * w.scale());
        int wpx = w.isCluster() && w.vertical() ? cellW : (w.isCluster() ? ext : cellW);
        int hpx = w.isCluster() && w.vertical() ? ext : cellH;
        return new int[]{bx, by - topExt, bx + wpx, by + hpx};
    }

    @Override
    protected void extractBlurredBackground(GuiGraphicsExtractor g) {
        // No-op: suppress vanilla blur; we draw our own backdrop.
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        int mouseX = g.mouseX(), mouseY = g.mouseY(); float partial = g.partialTicks();
        g.fill(0, 0, width, height, BACKDROP);

        Minecraft mc = Minecraft.getInstance();
        var slots = editorSlotsOrMock();
        CooldownHudOverlay.RenderSlot hoveredSlot = null;

        renderBars(g, partial);
        for (int i = 0; i < widgets.size(); i++) {
            Widget w = widgets.get(i);
            if (!w.isAbility()) continue;
            int bx = Math.round(w.xPct() * width);
            int[] b = widgetBounds(w, slots);
            g.fill(b[0] - 1, b[1] - 1, b[2] + 1, b[3] + 1, borderOf(i));
            g.fill(b[0], b[1], b[2], b[3], 0x40000000);
            for (var cell : widgetCells(w, slots)) {
                if (renderEditorCell(g, mc, cell, mouseX, mouseY)) {
                    hoveredSlot = cell.slot();
                }
            }
            String tag = w.isCluster() ? "CD" : CooldownHudOverlay.legacyLabel(w.slot().slot());
            int tagW = mc.font.width(tag);
            g.text(mc.font, tag, bx + (b[2] - b[0] - tagW) / 2, b[3] + 2, LABEL_COLOR, false);
        }

        // Scale readout for the selected element, under the buttons.
        updateTextButtons();
        if (selected >= 0 && selected < widgets.size()) {
            boolean withGap = gapReset.isVisible();
            int scaleCenter = width / 2 + (withGap ? 74 : 0);
            int pct = Math.round(widgets.get(selected).scale() * 100);
            Component scaleText = linking ? Component.translatable("screen.neoorigins.hud_editor.link_hint")
                : Component.translatable("screen.neoorigins.hud_editor.scale", pct);
            g.text(mc.font, scaleText, scaleCenter - mc.font.width(scaleText) / 2, nameBtn.isVisible() ? (withGap ? 60 : 54) : 30,
                0xFFFFFFFF, false);
        }

        // Show the alignment shortcut without changing the accessible screen title.
        Component hint = Component.translatable("screen.neoorigins.hud_editor.move_hint");
        g.text(mc.font, hint, width / 2 - mc.font.width(hint) / 2, height - 16, 0xFFFFFFFF, false);

        super.extractRenderState(g);

        // Power name + description tooltip over a hovered cluster icon
        // (drawn last so it sits above everything, including buttons).
        if (hoveredSlot != null && dragging < 0) {
            var tooltip = CooldownHudOverlay.tooltipFor(hoveredSlot.powerId());
            if (tooltip != null) {
                CooldownHudOverlay.drawTooltip(g, mc, tooltip, mouseX, mouseY, width, height);
            }
        }
    }

    private int borderOf(int i) {
        if (i == dragging) return BORDER_DRAG;
        if (i == selected) return BORDER_SELECTED;
        Widget bar = selectedBar();
        if (bar != null && ResourceHudPositions.links().members(bar.id()).contains(widgets.get(i).id())) {
            return 0xFF65D9FF;
        }
        return BORDER_COLOR;
    }

    /**
     * Draws every resource bar with the HUD's own per-bar code, at its laid-out
     * spot, with the label and value lines the client switches and the bar's own
     * Name / Count toggles allow. A bar the
     * HUD hides right now is dimmed. Each gets an outline on its real bounds.
     */
    void renderBars(GuiGraphicsExtractor g, float partial) {
        relayoutBars();
        Minecraft mc = minecraft;
        double fxTicks = mc != null && mc.level != null ? mc.level.getGameTime() + partial : 0.0;
        double guiScale = mc != null ? mc.getWindow().getGuiScale() : 1.0;
        for (int i = 0; i < widgets.size(); i++) {
            Widget w = widgets.get(i);
            if (w.data() == null) continue;
            int bx = Math.round(w.xPct() * width);
            int by = Math.round(w.yPct() * height);
            var bar = barOf(w);
            ResourceHudOverlay.drawBar(g, font, w.data(), bar, bx, by, fxTicks, guiScale);
            int[] b = ResourceHudOverlay.barBounds(font, w.data(), bar, bx, by);
            if (!bar.drawn()) g.fill(b[0], b[1], b[2], b[3], HIDDEN_DIM);
            g.outline(b[0] - 1, b[1] - 1, b[2] - b[0] + 2, b[3] - b[1] + 2, borderOf(i));
        }
    }

    /**
     * Draws one cluster/slot cell at its layout position: icon cells reuse the
     * overlay's {@link CooldownHudOverlay#renderIconSlot}; icon-less cells get
     * a half-filled mock bar + slot label. Returns true when the mouse is over
     * the cell's icon (tooltip target).
     */
    private static boolean renderEditorCell(GuiGraphicsExtractor g, Minecraft mc,
                                            CooldownClusterLayout.Cell cell,
                                            int mouseX, int mouseY) {
        var rs = cell.slot();
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(cell.x(), cell.y());
        pose.scale(cell.scale(), cell.scale());
        if (rs.icon() == null) {
            String cl = CooldownHudOverlay.legacyLabel(rs.slot());
            int clw = mc.font.width(cl);
            g.text(mc.font, cl, (CooldownHudOverlay.BAR_W - clw) / 2, -LABEL_HEIGHT, LABEL_COLOR, false);
            g.fill(0, 0, CooldownHudOverlay.BAR_W, CooldownHudOverlay.BAR_H, BG_COLOR);
            g.fill(0, 0, CooldownHudOverlay.BAR_W / 2, CooldownHudOverlay.BAR_H, CD_BAR_FILL);
        } else {
            CooldownHudOverlay.renderIconSlot(g, mc, rs,
                (CooldownHudOverlay.BAR_W - CooldownHudOverlay.ICON_SIZE) / 2,
                CooldownHudOverlay.BAR_H - CooldownHudOverlay.ICON_SIZE);
        }
        pose.popMatrix();
        return cell.iconHit(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean fromWidget) {
        if (super.mouseClicked(event, fromWidget)) return true;
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        double mx = event.x();
        double my = event.y();
        relayoutBars();
        int i = widgetAt(mx, my);
        if (linking) {
            linking = false;
            if (i >= 0 && widgets.get(i).data() != null) linkAbove(widgets.get(i));
            updateTextButtons();
            return true;
        }
        if (i < 0) return false;
        Widget w = widgets.get(i);
        dragging = i;
        selected = i;
        updateTextButtons();
        dragOffX = mx - Math.round(w.xPct() * width);
        dragOffY = my - Math.round(w.yPct() * height);
        return true;
    }

    /** Join the picked bar (or its entire stack) above the selected base. */
    private void linkAbove(Widget other) {
        Widget lower = selectedBar();
        if (lower == null) return;
        var links = ResourceHudPositions.links();
        if (links.base(lower.id()).equals(links.base(other.id()))) return;
        if (touched.remove(lower.id())) ResourceHudPositions.set(lower.id(), lower.xPct(), lower.yPct());
        touched.remove(other.id());
        ResourceHudPositions.remove(links.base(other.id()));
        links.link(lower.id(), other.id());
        relayoutBars();
        fitPinnedStack();
    }

    /** A wider label, a resize or a newly linked member can cross a screen edge. */
    private void fitPinnedStack() {
        Widget bar = selectedBar();
        if (bar == null) return;
        var stack = ResourceHudPositions.links().members(bar.id());
        if (stack.isEmpty() || ResourceHudPositions.get(stack.getFirst()) == null) return;
        relayoutBars();
        bar = selectedBar();
        dragStack(bar, stack, bar.xPct(), bar.yPct());
    }

    private record StackBounds(int left, int top, int right, int bottom, int baseY) {}

    private StackBounds stackBounds(List<String> stack) {
        int left = width, top = height, right = 0, bottom = 0;
        int baseY = Integer.MIN_VALUE;
        for (Widget member : widgets) {
            if (member.data() == null || !stack.contains(member.id())) continue;
            int[] box = widgetBounds(member, List.of());
            left = Math.min(left, box[0]);
            top = Math.min(top, box[1]);
            right = Math.max(right, box[2]);
            bottom = Math.max(bottom, box[3]);
            int y = Math.round(member.yPct() * height);
            baseY = Math.max(baseY, y);
        }
        return new StackBounds(left, top, right, bottom, baseY);
    }

    /** Move one shared bottom anchor, even when dragging a hidden or upper member. */
    private void dragStack(Widget grabbed, List<String> stack, float newX, float newY) {
        int dx = Math.round(newX * width) - Math.round(grabbed.xPct() * width);
        int dy = Math.round(newY * height) - Math.round(grabbed.yPct() * height);
        StackBounds bounds = stackBounds(stack);
        dx = Math.max(-bounds.left(), Math.min(width - bounds.right(), dx));
        dy = Math.min(height - bounds.bottom(), Math.max(-bounds.top(), dy));
        int x = Math.round(grabbed.xPct() * width) + dx;
        ResourceHudPositions.set(stack.getFirst(), (float) x / width, (float) (bounds.baseY() + dy) / height);
        relayoutBars();
    }

    /** Topmost widget under the cursor, grab padding included, or -1. */
    private int widgetAt(double mx, double my) {
        var slots = editorSlotsOrMock();
        int padded = -1;
        for (int i = widgets.size() - 1; i >= 0; i--) {
            int[] b = widgetBounds(widgets.get(i), slots);
            // At tight spacing a neighbour's grab padding may cover the actual bar.
            if (mx >= b[0] && mx < b[2] && my >= b[1] && my < b[3]) return i;
            if (padded < 0 && mx >= b[0] - GRAB_PAD && mx <= b[2] + GRAB_PAD
                && my >= b[1] - GRAB_PAD && my <= b[3] + GRAB_PAD) padded = i;
        }
        return padded;
    }

    /** The wheel over an element selects and resizes it; elsewhere it does nothing here. */
    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        relayoutBars();
        int i = widgetAt(mx, my);
        if (i < 0 || scrollY == 0) return super.mouseScrolled(mx, my, scrollX, scrollY);
        linking = false;
        selected = i;
        updateTextButtons();
        nudgeScale(scrollY > 0 ? SCALE_STEP : -SCALE_STEP);
        return true;
    }

    /** {@code w}, moved back inside the screen where its box would cross an edge. */
    private Widget clampToScreen(Widget w) {
        int[] b = widgetBounds(w, editorSlotsOrMock());
        int anchorY = Math.round(w.yPct() * height);
        int wpx = b[2] - b[0];                       // box size
        int topPad = anchorY - b[1];                 // anchor offset inside the box
        int botPad = b[3] - anchorY;
        float x = Math.max(0, Math.min(w.xPct(), 1.0f - (float) wpx / width));
        float y = Math.max((float) topPad / height, Math.min(w.yPct(), 1.0f - (float) botPad / height));
        return w.at(x, y);
    }

    // Poll the current key so pressing or releasing Shift during a drag works.
    boolean aligning() {
        return minecraft != null && minecraft.hasShiftDown();
    }

    /** Align the grabbed bar to a nearby column or row without creating any links. */
    private Widget snap(Widget moving, List<String> stack) {
        int x = Math.round(moving.xPct() * width), y = Math.round(moving.yPct() * height);
        int bestX = x, bestY = y, dx = SNAP_DISTANCE + 1, dy = SNAP_DISTANCE + 1;
        int[] box;
        if (stack.isEmpty()) {
            box = widgetBounds(moving, List.of());
        } else {
            // Align the whole stack's outside edge even when grabbed by an inner bar.
            var bounds = stackBounds(stack);
            Widget grabbed = widgets.get(dragging);
            int moveX = x - Math.round(grabbed.xPct() * width);
            int moveY = y - Math.round(grabbed.yPct() * height);
            box = new int[]{bounds.left() + moveX, bounds.top() + moveY,
                            bounds.right() + moveX, bounds.bottom() + moveY};
        }
        for (Widget other : widgets) {
            if (other.isAbility() || moving.id().equals(other.id()) || stack.contains(other.id())) continue;
            int ox = Math.round(other.xPct() * width), oy = Math.round(other.yPct() * height);
            if (Math.abs(ox - x) < dx) {
                bestX = ox;
                dx = Math.abs(ox - x);
            }
            int[] target = widgetBounds(other, List.of());
            // Side by side, match rows. In the same column, meet the closest
            // edge with one clear row between the actual scaled bounds.
            if (box[0] < target[2] && box[2] > target[0]) {
                oy = y < oy ? y + target[1] - box[3] - ResourceBarStacking.GAP
                            : y + target[3] - box[1] + ResourceBarStacking.GAP;
            }
            if (Math.abs(oy - y) < dy) {
                bestY = oy;
                dy = Math.abs(oy - y);
            }
        }
        return moving.at((float) bestX / width, (float) bestY / height);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragging >= 0 && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            double mx = event.x();
            double my = event.y();
            Widget w = widgets.get(dragging);
            float newX = (float) (mx - dragOffX) / width;
            float newY = (float) (my - dragOffY) / height;
            var stack = ResourceHudPositions.links().members(w.id());
            Widget target = w.at(newX, newY);
            if (!w.isAbility() && aligning()) {
                // Let automatic neighbours settle before choosing their coordinates.
                if (stack.isEmpty() && touched.add(w.id())) relayoutBars();
                target = snap(target, stack);
            }
            if (!w.isAbility() && !stack.isEmpty()) {
                dragStack(w, stack, target.xPct(), target.yPct());
                return true;
            }
            Widget moved = clampToScreen(target);
            widgets.set(dragging, moved);
            // A bar counts as placed once it actually moves: the stack then flows round it.
            if (w.isAbility() || moved.xPct() != w.xPct() || moved.yPct() != w.yPct()) touched.add(w.id());
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging >= 0 && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragging = -1;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public void onClose() {
        commitLayout();
        ResourceHudPositions.save();
        super.onClose();
    }

    /**
     * Writes this session's layout into {@link ResourceHudPositions} (no disk
     * save). A bar gets a saved spot only if it was dragged this session; an
     * untouched or only resized bar stays unpinned and keeps following the
     * default stack (armor shift, gap closing). Every bar's size is kept.
     */
    void commitLayout() {
        for (Widget w : widgets) {
            if (w.data() == null) continue;
            if (touched.contains(w.id())) ResourceHudPositions.set(w.id(), w.xPct(), w.yPct());
            ResourceHudPositions.setBarScale(w.id(), w.scale());
        }
        persistAbilityWidgets();
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
