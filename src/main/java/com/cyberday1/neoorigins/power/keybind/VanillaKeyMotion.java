package com.cyberday1.neoorigins.power.keybind;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.compat.action.EntityAction;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * Native vanilla keys fire in PlayerTickEvent.Pre. Travel would apply drag and
 * gravity to their impulses before the first motion packet, unlike a skill slot.
 * Keep activation in Pre and run just its add_velocity actions after travel.
 * This state belongs to the player's attachment and never enters the save.
 */
public final class VanillaKeyMotion {
    private boolean activating;
    private List<EntityAction> pending;

    void activate(ServerPlayer player, PowerHolder<?> holder, boolean continuous) {
        boolean previous = activating;
        activating = true;
        try {
            if (continuous) holder.onActivated(player);
            else holder.onActivatedByKeypress(player);
        } finally {
            activating = previous;
        }
    }

    /** Keep set, push and velocity-relative transformations in their authored order. */
    public static EntityAction afterTravelIfPolled(EntityAction velocity) {
        return player -> {
            VanillaKeyMotion motion = existing(player);
            if (motion == null || !motion.activating) {
                velocity.execute(player);
                return;
            }
            if (motion.pending == null) motion.pending = new ArrayList<>(1);
            motion.pending.add(velocity);
        };
    }

    private static VanillaKeyMotion existing(ServerPlayer player) {
        if (!PowerKeybindRegistry.hasVanillaNative()) return null;
        PlayerOriginData data = player.getExistingDataOrNull(OriginAttachments.originData());
        return data == null ? null : data.vanillaKeyMotion();
    }

    public static void afterTravel(ServerPlayer player) {
        VanillaKeyMotion motion = existing(player);
        if (motion == null || motion.pending == null || motion.pending.isEmpty()) return;
        try {
            for (EntityAction action : motion.pending) action.execute(player);
        } finally {
            motion.pending.clear();
        }
    }
}
