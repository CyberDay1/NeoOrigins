package com.cyberday1.neoorigins.compat.jade;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.attachment.EntityAttachments;
import com.cyberday1.neoorigins.client.ClientMobOriginCache;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IEntityComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

/**
 * Jade tooltip integration — soft dependency, dormant if Jade is absent.
 *
 * <p>Shows the looked-at living entity's NeoOrigins mob origin in the Jade
 * tooltip overlay. Only classloaded when Jade is installed (Jade discovers it
 * via the {@link WailaPlugin} annotation).
 */
@WailaPlugin
public class NeoOriginsJadePlugin implements IWailaPlugin {

    private static final ResourceLocation UID =
        ResourceLocation.fromNamespaceAndPath(NeoOrigins.MOD_ID, "origin");

    @Override
    public void registerClient(IWailaClientRegistration reg) {
        reg.registerEntityComponent(OriginProvider.INSTANCE, LivingEntity.class);
    }

    private enum OriginProvider implements IEntityComponentProvider {
        INSTANCE;

        @Override
        public void appendTooltip(ITooltip tooltip, EntityAccessor accessor, IPluginConfig config) {
            Entity entity = accessor.getEntity();
            if (!(entity instanceof LivingEntity living) || living instanceof Player) return;
            var id = ClientMobOriginCache.get(living.getId());
            // Keep support for addons that populate the client attachment themselves.
            if (id == null && living.hasData(EntityAttachments.mobOriginData())) {
                id = living.getData(EntityAttachments.mobOriginData()).getOriginId().orElse(null);
            }
            if (id != null) tooltip.add(Component.translatable("tooltip.neoorigins.origin", id.toString()));
        }

        @Override
        public ResourceLocation getUid() {
            return UID;
        }
    }
}
