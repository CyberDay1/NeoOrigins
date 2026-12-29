package com.cyberday1.neoorigins.content;

import com.cyberday1.neoorigins.config.GameplayConfig;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.network.NeoOriginsNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Opens the class layer for a deferred replacement. The current class, powers,
 * XP and item stay intact until the server approves a choice.
 */
public class OrbOfClassItem extends Item {

    /** The single layer this orb resets. */
    public static final ResourceLocation CLASS_LAYER =
        ResourceLocation.fromNamespaceAndPath("neoorigins", "class");

    public OrbOfClassItem(Item.Properties properties) {
        super(properties);
    }

    /** Flat XP-level cost for a class-orb use, from config. */
    public static int computeCost() {
        return GameplayConfig.orbOfClassLevelsPerUse();
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        // Server-authoritative: client prediction can't see XP or origin data.
        if (level.isClientSide() || !(player instanceof ServerPlayer sp)) {
            return InteractionResultHolder.consume(stack);
        }

        PlayerOriginData data = sp.getData(OriginAttachments.originData());

        // Nothing to reset if the player has no class picked yet (e.g. still in
        // the initial walkthrough). Let the normal flow handle it.
        if (!data.hasOriginForLayer(CLASS_LAYER)) {
            return InteractionResultHolder.fail(stack);
        }

        int cost = computeCost();
        if (!sp.isCreative() && cost > 0 && sp.experienceLevel < cost) {
            sp.sendSystemMessage(Component.translatable("item.neoorigins.orb_of_class.not_enough_xp", cost)
                .withStyle(ChatFormatting.RED));
            return InteractionResultHolder.fail(stack);
        }

        // Keep the current class and its grants equipped until the server accepts a pick.
        // On success the scoped picker charges the cost and consumes the orb exactly once.
        NeoOriginsNetwork.beginLayerPicker(sp, java.util.List.of(CLASS_LAYER), true, cost, stack.getItem(), null);

        return InteractionResultHolder.consume(stack);
    }
}
