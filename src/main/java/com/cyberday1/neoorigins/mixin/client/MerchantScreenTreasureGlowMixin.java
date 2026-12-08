package com.cyberday1.neoorigins.mixin.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Renders a pulsing golden glow behind wandering-trader treasure trade
 * slots injected by the Merchant class's Charisma power.
 *
 * <p>Treasure offers are identified by the {@code NeoOriginsTreasure}
 * boolean in the result item's {@code minecraft:custom_data} component.
 *
 * <p>26.4 rebuilt the trade list as a {@code ScrollableLayout} of one
 * {@code MerchantScreen.TradeOfferButton} per offer, so the glow now draws from
 * the button itself: at the head of its {@code extractContents}, before the
 * button sprite and the item icons go on top, at the button's own position.
 * The layout handles scrolling and clipping, so the 26.3 copy of the screen's
 * button layout and scroll offset is gone.
 */
@Mixin(targets = "net.minecraft.client.gui.screens.inventory.MerchantScreen$TradeOfferButton")
public abstract class MerchantScreenTreasureGlowMixin {

    @Shadow @Final private MerchantOffer offer;

    @Unique private static final int GOLD_BASE = 0xFFD700;

    @Inject(method = "extractContents", at = @At("HEAD"))
    private void neoorigins$renderTreasureGlow(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (!neoorigins$isTreasure(this.offer)) return;
        AbstractWidget self = (AbstractWidget) (Object) this;
        int bx = self.getX();
        int by = self.getY();
        int w = self.getWidth();
        int h = self.getHeight();

        // Pulsing alpha: oscillates between ~0.25 and ~0.65
        float pulse = (float) (0.45 + 0.2 * Math.sin(System.currentTimeMillis() / 400.0));
        int innerAlpha = (int) (pulse * 255) << 24;
        int outerAlpha = (int) (pulse * 128) << 24;

        // Outer glow — 1px border, softer
        graphics.fill(bx - 1, by - 1, bx + w + 1, by + h + 1, outerAlpha | GOLD_BASE);
        // Inner glow — fills the button area
        graphics.fill(bx, by, bx + w, by + h, innerAlpha | GOLD_BASE);
    }

    @Unique
    private static boolean neoorigins$isTreasure(MerchantOffer offer) {
        ItemStack result = offer.getResult();
        CustomData customData = result.get(DataComponents.CUSTOM_DATA);
        if (customData == null) return false;
        return customData.copyTag().getBooleanOr("NeoOriginsTreasure", false);
    }
}
