package com.cyberday1.neoorigins.screen;

import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.client.theme.UITheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
/**
 * Compact origin list item for the left panel of OriginSelectionScreen.
 * Renders a 16×16 icon and the origin name only — detail is shown in the right panel.
 */
public class OriginButton extends Button {

    private final Origin origin;
    private final int artHeight;
    private boolean selected;
    private String claimedBy;

    public OriginButton(int x, int y, int width, int height, Origin origin, OnPress onPress) {
        this(x, y, width, height, height, origin, onPress);
    }

    // Transparent parchment margins can overlap, but adjacent hit boxes must not.
    OriginButton(int x, int y, int width, int height, int artHeight, Origin origin, OnPress onPress) {
        super(x, y, width, height, origin.name(), onPress, DEFAULT_NARRATION);
        this.artHeight = artHeight;
        this.origin = origin;
    }

    public Origin getOrigin()                    { return origin; }
    public boolean isSelected()                  { return selected; }
    public void setSelected(boolean selected)    { this.selected = selected; }

    /** Marks the origin as held by {@code owner} (null = free): muted name and a tooltip. */
    public void setClaimedBy(String owner) {
        this.claimedBy = owner;
        setTooltip(claimTooltip(owner));
    }

    /** "Claimed by X", or null for a free origin. */
    public static Tooltip claimTooltip(String owner) {
        return owner == null ? null
            : Tooltip.create(Component.translatable("gui.neoorigins.picker.claimed_by", owner));
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor g) {
        int mouseX = g.mouseX(), mouseY = g.mouseY(); float partialTick = g.partialTicks();
        UITheme theme = UITheme.current();

        // Parchment scroll skin: rolled (closed) when resting, unrolled (open)
        // when selected or hovered, with a warm glow on hover. Replaces the old
        // flat fill + outline.
        boolean active = isSelected() || isHovered();
        ScrollButtonRenderer.draw(g, getX(), getY() - (artHeight - getHeight()) / 2, getWidth(), artHeight,
            active, isHovered(), 1.0f, true);

        // 16×16 icon
        renderIcon(g, origin.icon(), getX() + 3, getY() + (getHeight() - 16) / 2);

        // Name — themed font, theme text colors.
        int nameColor = claimedBy != null ? theme.mutedColor()
            : isSelected() ? theme.nameColor() : theme.descriptionColor();
        Minecraft mc = Minecraft.getInstance();
        Identifier fid = theme.font();
        Component label = fid != null
            ? origin.name().copy().withStyle(s -> s.withFont(new net.minecraft.network.chat.FontDescription.Resource(fid)))
            : origin.name();
        // Inner parchment text area: clear of the 16×16 icon (x+3..x+19) on the
        // left and the right rolled end-cap on the right.
        int textLeft  = getX() + 22;
        int textRight = getX() + getWidth() - 8;
        int avail     = Math.max(1, textRight - textLeft);
        int textW     = mc.font.width(label);
        if (textW <= avail) {
            // Fits: centre across the full button, but never under the icon.
            int textX = Math.max(textLeft, getX() + (getWidth() - textW) / 2);
            int textY = getY() + (getHeight() - 8) / 2;
            g.text(mc.font, label, textX, textY, nameColor, false);
        } else {
            // Two-word / long datapack names (e.g. "Fire Wizard") would run off
            // the scroll — scale the label down to fit the inner area instead.
            float scale = (float) avail / textW;
            int textY = Math.round(getY() + (getHeight() - 8 * scale) / 2f);
            g.pose().pushMatrix();
            g.pose().translate((float) textLeft, (float) textY);
            g.pose().scale(scale, scale);
            g.text(mc.font, label, 0, 0, nameColor, false);
            g.pose().popMatrix();
        }
    }

    /**
     * Renders a 16×16 origin icon. If the stack is non-empty it is rendered
     * directly (preserving data components like custom model data); otherwise
     * falls back to blitting the texture at assets/&lt;ns&gt;/textures/item/&lt;path&gt;.png.
     *
     * <p>Public because three call sites draw the same icon: this button, the
     * shared {@code screen.detail.OriginDetailPanel} (another package), and
     * {@link OriginCardButton}, which doubles it through the matrix stack.
     */
    public static void renderIcon(GuiGraphicsExtractor g, ItemStack icon, int x, int y) {
        if (!icon.isEmpty()) {
            g.item(icon, x, y);
            return;
        }
        Identifier iconId = BuiltInRegistries.ITEM.getKey(icon.getItem());
        Identifier texture = Identifier.fromNamespaceAndPath(
            iconId.getNamespace(), "textures/item/" + iconId.getPath() + ".png");
        g.blit(net.minecraft.client.gui.GuiPipeline.TEXTURED, texture, x, y, 0.0f, 0.0f, 16, 16, 16, 16);
    }
}
