package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.api.PowerLayers;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.compat.action.EntityAction;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Legacy action_on_callback powers share the picker's deferred CHOSEN event. */
final class LegacyCallbackPower {
    private LegacyCallbackPower() {}

    static CompatPower.Config compile(ResourceLocation id, JsonObject json) {
        String key = id.toString();
        EntityAction gained = actions(json, key, "entity_action_gained", "entity_action_added", "added_action");
        EntityAction lost = actions(json, key, "entity_action_lost", "entity_action_removed", "removed_action");
        EntityAction respawn = actions(json, key, "respawn_entity_action", "respawn_action");
        EntityAction chosen = ActionParser.parseField(json, "entity_action_chosen", key);

        if (chosen == EntityAction.noop() || AdminConfig.chosenOnGrant(key)) {
            // Older 26.x builds ran chosen before gained on every grant, including login.
            return CompatPower.Config.builder()
                .onGranted(player -> {
                    chosen.execute(player);
                    gained.execute(player);
                })
                .onRevoked(lost::execute)
                .onRespawn(respawn::execute)
                .build();
        }

        // One compiled handler per power. Only the session's event index owns
        // registrations, so logout cannot leave a second token cache behind.
        EventPowerIndex.Handler handler = (player, context) -> {
            if (context instanceof ResourceLocation origin && !owns(player, origin, id)) return;
            chosen.execute(player);
        };
        return CompatPower.Config.builder()
            .onGranted(player -> {
                gained.execute(player);
                EventPowerIndex.setChoiceHandler(player, id, handler);
            })
            .onRevoked(player -> {
                EventPowerIndex.setChoiceHandler(player, id, null);
                lost.execute(player);
            })
            .onRespawn(respawn::execute)
            .build();
    }

    // The initial walkthrough dispatches once per selected layer. Resolve the
    // actual tier so an overlay that removes a power later cannot hide it now.
    private static boolean owns(ServerPlayer player, ResourceLocation originId, ResourceLocation powerId) {
        var origin = OriginDataManager.INSTANCE.getOrigin(originId);
        if (origin == null) return false;
        if (origin.tierPowers().isEmpty()) return origin.powers().contains(powerId);
        var data = player.getData(OriginAttachments.originData());
        int tier = originId.equals(data.getOrigin(PowerLayers.CLASS_LAYER)) ? 0 : data.getEvolutionTier();
        return origin.powersForTier(tier).contains(powerId);
    }

    /** Preserve the order of aliases and accept either an action or an array in each slot. */
    private static EntityAction actions(JsonObject json, String id, String... fields) {
        EntityAction result = EntityAction.noop();
        for (String field : fields) {
            EntityAction next = ActionParser.parseField(json, field, id);
            if (next == EntityAction.noop()) continue;
            if (result == EntityAction.noop()) {
                result = next;
            } else {
                EntityAction first = result;
                result = player -> {
                    first.execute(player);
                    next.execute(player);
                };
            }
        }
        return result;
    }
}
