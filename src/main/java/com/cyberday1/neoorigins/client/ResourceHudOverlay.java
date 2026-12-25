package com.cyberday1.neoorigins.client;

import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.NeoOrigins;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.DeltaTracker;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;

/**
 * Renders resource bars on the HUD for origins that declare resources
 * (mana, stamina, rage, etc.). Each bar's position can be customised
 * via the in-game HUD editor (keybind: Edit HUD).
 *
 * <p>Native bars hide when full and reappear when the resource drops below
 * maximum, but not before the resource has been spent once, so a bar that
 * starts at max is still discoverable. Apoli-format resource bars normally
 * always draw and cooldown bars show while cooling. See {@link ResourceBarVisibility}.
 *
 * <p>Drawn as a GUI layer above every vanilla one, so the bars sit in front of
 * the hearts and armor icons rather than behind them (#166).
 */
public class ResourceHudOverlay {

    // ---- Apoli resource_bar.png sprite-sheet geometry (mirrors PowerHudRenderer) ----
    private static final ResourceLocation RESOURCE_BAR_TEX =
        ResourceLocation.fromNamespaceAndPath(NeoOrigins.MOD_ID, "textures/gui/resource_bar.png");
    private static final int TEX_SIZE = 256;
    private static final int BAR_WIDTH = 71;
    // Animated FX bars are narrower than native/Apoli bars (71). 60 is chosen so a
    // 0-100 resource's every-5 ticks land on exact 3px spacing (round(v*0.6)) — an
    // even ruler instead of the jagged 2/3px comb a non-dividing width produces.
    private static final int FX_BAR_WIDTH = 60;
    private static final int BAR_HEIGHT = 8;          // fill row height in the sheet
    private static final int FRAME_HEIGHT = 5;        // background frame height in the sheet
    private static final int FX_BAR_HEIGHT = 10;      // taller, self-contained box for animated FX bars
    private static final int ICON_SIZE = 8;
    private static final int BAR_INDEX_OFFSET = BAR_HEIGHT + 2;   // 10 — vertical stride between fill rows
    private static final int ICON_INDEX_OFFSET = ICON_SIZE + 1;   // 9  — horizontal stride between icons

    private static final int BG_COLOR = 0xAA000000;
    private static final int BORDER_COLOR = 0xFF333333;
    // Value scale ticks on animated bars: a major tick every 25 units, a minor every 5.
    private static final int TICK_MAJOR_STEP = ResourceBarTicks.MAJOR_STEP;
    private static final int TICK_MINOR_STEP = ResourceBarTicks.MINOR_STEP;
    private static final int TICK_MAJOR_COLOR = 0xE6FFFFFF;  // bright — clear quarter markers
    private static final int TICK_MINOR_COLOR = 0x4DFFFFFF;   // faint — subtle fifths, recedes

    private static final ResourceLocation LAYER_ID =
        ResourceLocation.fromNamespaceAndPath(NeoOrigins.MOD_ID, "resource_bars");

    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(LAYER_ID, ResourceHudOverlay::render);
    }

    /**
     * Where unplaced bars stack from: just above the vanilla left HUD stack
     * (hearts, then armor), so they move up when armor shows (#166).
     * {@code leftHeight} is 0 before the first HUD frame; 49 is the no-armor stack.
     */
    static int defaultBaseY(Minecraft mc, int screenH) {
        return defaultBaseY(mc != null ? mc.gui.leftHeight : 0, screenH);
    }

    static int defaultBaseY(int leftHeight, int screenH) {
        return screenH - (leftHeight > 0 ? leftHeight : 49);
    }

    /** X of every unplaced bar's anchor. */
    static int defaultBaseX(int screenW) {
        return screenW / 2 - 91;
    }

    /** ThDilos Fox uses two rows of resource_bar_points_01 as standalone icons. */
    static boolean isFoxIndicator(String key) {
        return "thorigins:fox/thhunt_hit_counter".equals(key) || "thorigins:fox/thdash_magnet_icons".equals(key);
    }

    private static int foxIconWidth(ClientResourceState.ResourceEntry res) {
        // Seven 10 px cells in the fill strip. Only the editor draws an empty row,
        // where one dimmed icon keeps the indicator selectable.
        return 10 * Math.clamp(res.value(), 1, 7);
    }

    /**
     * Whether the HUD draws this bar right now. Hide when full, unless the bar
     * opted into always_render or has not been spent since the last sync (#105);
     * a cooldown bar only while cooling down.
     */
    static boolean drawnInGame(String key, ClientResourceState.ResourceEntry res) {
        if (isFoxIndicator(key)) return res.value() > 0;
        return ResourceBarVisibility.shouldDraw(key, res.alwaysShow(), res.fraction(), res.cooldownReady());
    }

    /** One bar the HUD draws, at its anchor. */
    record Placed(String key, ClientResourceState.ResourceEntry res, ResourceBarStacking.Bar bar, int x, int y) {}

    /**
     * Where the HUD draws each bar it draws, in stacking order: a saved spot,
     * else its slot in the default stack. Hidden bars are left out and leave
     * no gap, and neither does a bar placed by a saved position.
     */
    static java.util.List<Placed> layout(java.util.List<java.util.Map.Entry<String, ClientResourceState.ResourceEntry>> entries,
                                         int screenW, int screenH, int baseY) {
        var bars = new java.util.ArrayList<ResourceBarStacking.Bar>(entries.size());
        for (var entry : entries) {
            bars.add(stackBar(entry.getKey(), entry.getValue(), drawnInGame(entry.getKey(), entry.getValue())));
        }
        var links = ResourceHudPositions.links();
        int[] offsets = links.offsets(bars, false, screenH);
        var out = new java.util.ArrayList<Placed>();
        for (int i = 0; i < entries.size(); i++) {
            if (!bars.get(i).drawn()) continue;
            String key = entries.get(i).getKey();
            ResourceHudPositions.Pos saved = ResourceHudPositions.get(links.base(key));
            int x = saved != null ? Math.round(saved.xPct() * screenW) : defaultBaseX(screenW);
            int y = saved != null ? Math.round(saved.yPct() * screenH) : baseY;
            if (saved == null || !links.members(key).isEmpty()) y -= offsets[i];
            out.add(new Placed(key, entries.get(i).getValue(), bars.get(i), x, y));
        }
        return out;
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        if (ContentTogglesConfig.isResourceBarsDisabled()) return;
        var resources = ClientResourceState.getResources();
        if (resources.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;
        // Don't render bars while the editor is open — the editor draws them itself
        if (mc.screen instanceof ResourceHudEditorScreen) return;

        int screenW = mc.getWindow().getGuiScaledWidth();
        int screenH = mc.getWindow().getGuiScaledHeight();

        // Scroll clock: game ticks plus the partial tick, so the strip moves smoothly
        // between ticks and stops while the game is paused.
        double fxTicks = mc.level.getGameTime()
            + delta.getGameTimeDeltaPartialTick(false);
        double guiScale = mc.getWindow().getGuiScale();

        for (Placed p : layout(java.util.List.copyOf(resources.entrySet()), screenW, screenH, defaultBaseY(mc, screenH))) {
            drawBar(g, mc.font, p.res(), p.bar(), p.x(), p.y(), fxTicks, guiScale);
        }
    }

    /** Box width of the bar itself: an Apoli sprite or native bar, an unframed FX bar, or its frame. */
    static int barWidth(ClientResourceState.ResourceEntry res) {
        BarFxManager.BarFx fx = BarFxManager.get(res.animated());
        if (fx != null && fx.frame() != null) return fx.frameW();
        return fx != null ? FX_BAR_WIDTH : BAR_WIDTH;
    }

    /**
     * Draws one bar with its anchor at {@code x, y}: box, fill, icon, label
     * above and value below, at the bar's scale about the anchor. The HUD and
     * the HUD editor both draw with this, so the editor shows the real bar.
     */
    public static void drawBar(GuiGraphics g, net.minecraft.client.gui.Font font,
                               ClientResourceState.ResourceEntry res, ResourceBarStacking.Bar bar,
                               int x, int y, double fxTicks, double guiScale) {
        // Per-bar scale set in the origin editor, anchored at the bar's
        // top-left corner so the label and readout scale with the bar.
        float scale = bar.scale();
        boolean scaled = scale != 1.0f;
        if (scaled) {
            g.pose().pushPose();
            g.pose().translate(x, y, 0.0f);
            g.pose().scale(scale, scale, 1.0f);
            g.pose().translate(-x, -y, 0.0f);
        }

        BarFxManager.BarFx fx = BarFxManager.get(res.animated());
        boolean framed = fx != null && fx.frame() != null;
        // Unframed animated bars use a slightly narrower box than native/Apoli
        // bars; framed ones take the width of their frame.
        int barW = barWidth(res);

        float frac = res.drawnFraction();
        int fillW = Math.round(barW * frac);

        if (framed) {
            renderFramedBar(g, fx, x, y, frac, res.tint(), res.tintEnd(), res.color(),
                res.min(), res.max(), fxTicks, guiScale);
        } else if (fx != null) {
            // Animated FX preset takes precedence over both the Apoli sprite
            // and the native color fill.
            renderAnimatedBar(g, fx, x, y, fillW, res.tint(), res.min(), res.max(), fxTicks);
        } else if (res.barIndex() >= 0) {
            // Faithful Apoli render. Honour a pack-declared sprite_location (community
            // sheets are restyled bars at the same coordinates); fall back to our
            // vendored default sheet when none is given or the id is malformed.
            ResourceLocation tex = resolveSheet(res.spriteLocation());
            int barV = BAR_HEIGHT + res.barIndex() * BAR_INDEX_OFFSET;          // fill row v
            if (isFoxIndicator(bar.key())) {
                fillW = foxIconWidth(res);
            } else {
                // Background frame and the separate icon to its left.
                g.blit(tex, x, y, BAR_WIDTH, FRAME_HEIGHT, 0.0f, 0.0f,
                    BAR_WIDTH, FRAME_HEIGHT, TEX_SIZE, TEX_SIZE);
                int iconU = (BAR_WIDTH + 2) + res.iconIndex() * ICON_INDEX_OFFSET;
                g.blit(tex, x - ICON_SIZE - 2, y - 2, ICON_SIZE, ICON_SIZE,
                    (float) iconU, (float) barV, ICON_SIZE, ICON_SIZE, TEX_SIZE, TEX_SIZE);
            }
            // Fill portion — overhangs the frame upward by 2px, exactly as Apoli draws it.
            if (fillW > 0) {
                g.blit(tex, x, y - 2, fillW, BAR_HEIGHT, 0.0f, (float) barV,
                    fillW, BAR_HEIGHT, TEX_SIZE, TEX_SIZE);
            }
        } else {
            // Native NeoOrigins resource (no Apoli sprite index): color-tinted fill in a plain frame.
            g.fill(x - 1, y - 1, x + BAR_WIDTH + 1, y + FRAME_HEIGHT + 1, BORDER_COLOR);
            g.fill(x, y, x + BAR_WIDTH, y + FRAME_HEIGHT, BG_COLOR);
            if (fillW > 0) {
                g.fill(x, y, x + fillW, y + FRAME_HEIGHT, res.color());
            }
        }

        // Label above bar, value readout below it. The stack measured both
        // lines at this scale (stackBar), so this is where its slot left room.
        if (bar.label()) {
            String label = displayLabel(res.label());
            int labelW = font.width(label);
            drawBarText(g, font, label, x + (barW - labelW) / 2, y - ResourceBarStacking.LINE,
                res.textColor(), res.textOutline());
        }
        if (bar.readout()) {
            String readout = readout(res);
            int readoutW = font.width(readout);
            drawBarText(g, font, readout, x + (barW - readoutW) / 2, y + bar.box().readoutY(),
                res.textColor(), res.textOutline());
        }

        if (scaled) {
            g.pose().popPose();
        }
    }

    private static String readout(ClientResourceState.ResourceEntry res) {
        return res.value() + "/" + res.max();
    }

    /**
     * Screen bounds {x0, y0, x1, y1} of everything {@link #drawBar} draws for
     * this bar at anchor {@code x, y}, scale included: the HUD editor's hit box.
     */
    public static int[] barBounds(net.minecraft.client.gui.Font font, ClientResourceState.ResourceEntry res,
                                  ResourceBarStacking.Bar bar, int x, int y) {
        BarFxManager.BarFx fx = BarFxManager.get(res.animated());
        int barW = barWidth(res);
        int x0, x1;
        if (isFoxIndicator(bar.key())) {
            x0 = x;
            x1 = x + foxIconWidth(res);
        } else if (fx != null && fx.frame() != null) {
            x0 = x;
            x1 = x + barW;
        } else if (fx == null && res.barIndex() >= 0) {
            x0 = x - ICON_SIZE - 2;          // the icon left of the sprite bar
            x1 = x + BAR_WIDTH;
        } else {
            x0 = x - 1;                      // a 1 px border round the box
            x1 = x + barW + 1;
        }
        if (bar.label()) {
            int w = font.width(displayLabel(res.label()));
            x0 = Math.min(x0, x + (barW - w) / 2);
            x1 = Math.max(x1, x + (barW - w) / 2 + w);
        }
        if (bar.readout()) {
            int w = font.width(readout(res));
            x0 = Math.min(x0, x + (barW - w) / 2);
            x1 = Math.max(x1, x + (barW - w) / 2 + w);
        }
        float s = bar.scale();
        return new int[]{
            x + (int) Math.floor((x0 - x) * s), y - bar.scaledTop(),
            x + (int) Math.ceil((x1 - x) * s - 1e-4), y + bar.scaledBottom()};
    }

    /** A bar label as shown: a translation key when the language has it, else the text itself. */
    static String displayLabel(String label) {
        return net.minecraft.locale.Language.getInstance().getOrDefault(label, label);
    }

    /**
     * {@code enableScissor} through the current pose: on 1.21.1 it takes raw
     * screen coordinates, so a bar drawn under a scale would clip unscaled.
     */
    private static void scissor(GuiGraphics g, int x0, int y0, int x1, int y1) {
        org.joml.Matrix4f m = g.pose().last().pose();
        org.joml.Vector3f a = m.transformPosition(x0, y0, 0.0f, new org.joml.Vector3f());
        org.joml.Vector3f b = m.transformPosition(x1, y1, 0.0f, new org.joml.Vector3f());
        g.enableScissor((int) Math.floor(Math.min(a.x, b.x)), (int) Math.floor(Math.min(a.y, b.y)),
            (int) Math.ceil(Math.max(a.x, b.x)), (int) Math.ceil(Math.max(a.y, b.y)));
    }

    /**
     * The stacking entry for one bar: what its box covers and which text lines
     * it draws. The HUD editor builds its stack from this too, so a bar it
     * shows at a default position is where the HUD will draw it.
     */
    public static ResourceBarStacking.Bar stackBar(String key, ClientResourceState.ResourceEntry res, boolean drawn) {
        return stackBar(key, res, drawn, ResourceHudPositions.get(key) != null, ResourceHudPositions.getBarScale(key));
    }

    /** {@link #stackBar(String, ClientResourceState.ResourceEntry, boolean)} with the placement and size given. */
    static ResourceBarStacking.Bar stackBar(String key, ClientResourceState.ResourceEntry res, boolean drawn,
                                            boolean placed, float scale) {
        if (isFoxIndicator(key)) {
            return new ResourceBarStacking.Bar(key, drawn, placed, ResourceBarStacking.Box.SPRITE, false, false, scale);
        }
        BarFxManager.BarFx fx = BarFxManager.get(res.animated());
        ResourceBarStacking.Box box;
        if (fx != null && fx.frame() != null) box = ResourceBarStacking.Box.framed(fx.frameH());
        else if (fx != null) box = ResourceBarStacking.Box.ANIMATED;
        else if (res.barIndex() >= 0) box = ResourceBarStacking.Box.SPRITE;
        else box = ResourceBarStacking.Box.PLAIN;
        // The client switches, or the bar's own Name / Count toggle from the HUD
        // editor, feed the stack too, so a bar drawn without its text lines gives
        // their room back instead of leaving gaps between bars.
        boolean label = ResourceHudPositions.textShown(ResourceHudPositions.getBarLabel(key),
                NeoOriginsClientConfig.isShowResourceLabels())
            && res.label() != null && !res.label().isEmpty();
        boolean readout = ResourceHudPositions.textShown(ResourceHudPositions.getBarValue(key),
            NeoOriginsClientConfig.isShowResourceValues());
        return new ResourceBarStacking.Bar(key, drawn, placed, box, label, readout, scale);
    }

    /**
     * Renders an animated FX-preset bar: a taller, self-contained box ({@link
     * #FX_BAR_HEIGHT}) with a dark element track across the full width, a brighter
     * {@code levelColor} backing under the filled portion, the preset's wisp strip
     * scrolling horizontally inside the filled portion (scissor-clipped to the box
     * and to {@code fillW}), and value scale ticks on top. An optional {@code tint}
     * (ARGB, 0 = none) multiplies the strip so one piece of art can be recoloured
     * per origin. {@code min}/{@code max} drive the tick spacing.
     */
    private static void renderAnimatedBar(GuiGraphics g, BarFxManager.BarFx fx,
                                          int x, int y, int fillW, int tint, int min, int max, double ticks) {
        int top = y;
        int h = FX_BAR_HEIGHT;

        // Border + empty track across the full width.
        g.fill(x - 1, top - 1, x + FX_BAR_WIDTH + 1, top + h + 1, BORDER_COLOR);
        g.fill(x, top, x + FX_BAR_WIDTH, top + h, fx.trackColor());

        if (fillW > 0) {
            // Brighter backing under the filled portion so the level reads clearly
            // even in the transparent gaps between wisps.
            g.fill(x, top, x + fillW, top + h, fx.levelColor());

            // Scroll the strip at the box height, preserving its aspect ratio.
            int drawW = Math.max(1, Math.round(fx.tileW() * (float) h / fx.tileH()));
            // Scroll offset advances with game time, wrapping every drawW px so the
            // (seamless) strip loops; independent of FPS.
            int off = fx.scrolls() ? (int) Math.floorMod(Math.round(ticks / 20.0 * fx.scrollSpeed()), (long) drawW) : 0;

            float tr = 1f, tg = 1f, tb = 1f;
            if (tint != 0) {
                tr = ((tint >> 16) & 0xFF) / 255f;
                tg = ((tint >> 8) & 0xFF) / 255f;
                tb = (tint & 0xFF) / 255f;
            }

            // Clip to the filled window AND the box so the wisps stay inside the edges.
            scissor(g, x, top, x + fillW, top + h);
            g.setColor(tr, tg, tb, 1f);
            // Tile copies across the filled window; start one tile left of the window
            // so the scroll never reveals a gap at the leading edge.
            for (int dx = -drawW; dx < fillW + drawW; dx += drawW) {
                g.blit(fx.texture(), x + dx - off, top, drawW, h,
                    0.0f, 0.0f, fx.tileW(), fx.tileH(), fx.tileW(), fx.tileH());
            }
            g.setColor(1f, 1f, 1f, 1f);
            g.disableScissor();
        }

        // Value scale ticks anchored to the TOP edge: minor every TICK_MINOR_STEP
        // units (very short notch), major every TICK_MAJOR_STEP units (a bit taller).
        drawTicks(g, x, top, FX_BAR_WIDTH, h, min, max);
    }

    /**
     * Renders a framed preset: the preset's frame texture at its own size, then the
     * fill inside it, inset one pixel on every side and cut off at the current level.
     * A {@code static} fill is drawn as it is; a {@code scroll} fill is the strip
     * looping every {@code loopW} texels, seen through the fill window. The fill is
     * multiplied by {@code tint}, or by the bar's {@code color} when the preset sets
     * {@code tint_from_color} and the power gives no tint. A static fill with a
     * {@code tintEnd} shades column by column from that colour to {@code tintEnd}
     * across the whole window. Value ticks go over the fill, inside the frame.
     */
    private static void renderFramedBar(GuiGraphics g, BarFxManager.BarFx fx, int x, int y,
                                        float frac, int tint, int tintEnd, int color,
                                        int min, int max, double ticks, double guiScale) {
        int fw = fx.frameW(), fh = fx.frameH();
        int winX = x + 1, winY = y + 1, winW = fw - 2, winH = fh - 2;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(fx.frame(), x, y, 0.0f, 0.0f, fw, fh, fw, fh);

        int fillW = Math.round(winW * frac);
        if (fillW > 0) {
            int mul = tint != 0 ? tint : (fx.tintFromColor() ? color : 0);
            if (mul != 0) {
                g.setColor(((mul >> 16) & 0xFF) / 255f, ((mul >> 8) & 0xFF) / 255f, (mul & 0xFF) / 255f, 1f);
            }
            if (!fx.scrolls() && tintEnd != 0) {
                int start = mul != 0 ? mul : 0xFFFFFF;
                for (int c = 0; c < fillW; c++) {
                    int rgb = ResourceBarGradient.at(start, tintEnd, c, winW);
                    g.setColor(((rgb >> 16) & 0xFF) / 255f, ((rgb >> 8) & 0xFF) / 255f, (rgb & 0xFF) / 255f, 1f);
                    g.blit(fx.texture(), winX + c, winY, 1, winH, (float) c, 0.0f,
                        1, fx.tileH(), fx.tileW(), fx.tileH());
                }
            } else if (!fx.scrolls()) {
                g.blit(fx.texture(), winX, winY, fillW, winH, 0.0f, 0.0f,
                    fillW, fx.tileH(), fx.tileW(), fx.tileH());
            } else {
                int loopW = fx.loopW();
                double off = ResourceBarScroll.offset(ticks, fx.scrollSpeed(), loopW, guiScale);
                int whole = (int) off;
                float part = (float) (off - whole);

                scissor(g, winX, winY, winX + fillW, winY + winH);
                g.pose().pushPose();
                g.pose().translate(-part, 0.0f, 0.0f);
                for (int dx = -whole; dx <= fillW; dx += loopW) {
                    g.blit(fx.texture(), winX + dx, winY, loopW, winH, 0.0f, 0.0f,
                        loopW, fx.tileH(), fx.tileW(), fx.tileH());
                }
                g.pose().popPose();
                g.disableScissor();
            }
            g.setColor(1f, 1f, 1f, 1f);
        }
        drawTicks(g, winX, winY, winW, winH, min, max);
        RenderSystem.disableBlend();
    }

    /**
     * Draws the value-scale ticks over a {@code width}x{@code barH} track, anchored to
     * its TOP: a faint short tick every {@link #TICK_MINOR_STEP} units and a bright,
     * taller one every {@link #TICK_MAJOR_STEP}. Positions come from
     * {@link ResourceBarTicks#positions}, which drops a series that would be too dense.
     */
    private static void drawTicks(GuiGraphics g, int x, int top, int width, int barH, int min, int max) {
        drawTickSeries(g, x, top, ResourceBarTicks.positions(min, max, TICK_MINOR_STEP, width),
            ResourceBarTicks.height(barH, false), TICK_MINOR_COLOR);
        drawTickSeries(g, x, top, ResourceBarTicks.positions(min, max, TICK_MAJOR_STEP, width),
            ResourceBarTicks.height(barH, true), TICK_MAJOR_COLOR);
    }

    private static void drawTickSeries(GuiGraphics g, int x, int top, int[] offsets, int tickH, int color) {
        for (int off : offsets) {
            g.fill(x + off, top, x + off + 1, top + tickH, color);
        }
    }

    // Memoised sprite-sheet resolutions (raw sprite_location string → sheet to use).
    // Cleared whenever a full resource sync re-applies (login / grant / reload), so
    // a texture that appears after a resource-pack reload is re-checked.
    private static final java.util.Map<String, ResourceLocation> SHEET_CACHE = new java.util.HashMap<>();

    /** Invalidates the resolved-sheet cache; called from {@link ClientResourceState#apply}. */
    public static void clearSheetCache() { SHEET_CACHE.clear(); }

    /**
     * Resolves the sprite sheet to render a bar against. An empty/blank id (native
     * resources, or Apoli resources with no {@code sprite_location}) uses the vendored
     * default sheet. A pack-declared id is used verbatim only when its texture is
     * actually present in a loaded resource pack — community sheets (e.g.
     * {@code origins:textures/gui/community/...}) are normally shipped by the source
     * mod, so an absent one would otherwise render as the missing-texture block.
     * A malformed or absent id falls back to our default sheet, so the bar still
     * renders (and animates) at the requested {@code bar_index}.
     */
    private static ResourceLocation resolveSheet(String spriteLocation) {
        if (spriteLocation == null || spriteLocation.isBlank()) return RESOURCE_BAR_TEX;
        ResourceLocation cached = SHEET_CACHE.get(spriteLocation);
        if (cached != null) return cached;
        ResourceLocation parsed = ResourceLocation.tryParse(spriteLocation);
        ResourceLocation resolved;
        if (parsed == null || Minecraft.getInstance().getResourceManager().getResource(parsed).isEmpty()) {
            resolved = RESOURCE_BAR_TEX;
        } else {
            resolved = parsed;
        }
        SHEET_CACHE.put(spriteLocation, resolved);
        return resolved;
    }

    /**
     * A bar's label or readout in its hud_render text colour. With text_outline
     * the string is first drawn in black at the eight 1px offsets around it, so
     * it reads on any background.
     */
    static void drawBarText(GuiGraphics g, net.minecraft.client.gui.Font font, String s,
                            int x, int y, int color, boolean outline) {
        if (outline) {
            int dark = color & 0xFF000000; // black, at the text's own alpha
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (dx != 0 || dy != 0) g.drawString(font, s, x + dx, y + dy, dark, false);
                }
            }
        }
        g.drawString(font, s, x, y, color, false);
    }
}
