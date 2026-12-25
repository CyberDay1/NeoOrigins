package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.api.origin.OriginCondition;
import com.cyberday1.neoorigins.api.origin.OriginLayer;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.data.OriginDataManager;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** The picker and server must agree on which layers require a decision. */
public final class OriginLayerChoices {
    private OriginLayerChoices() {}

    public static List<ResourceLocation> offered(OriginLayer layer, Map<ResourceLocation, ResourceLocation> choices,
                                                 Predicate<OriginCondition.PlayerCheck> unlocked) {
        return layer.origins().stream()
            .filter(entry -> entry.isAvailable(choices, unlocked))
            .map(entry -> entry.origin())
            .filter(id -> {
                var origin = OriginDataManager.INSTANCE.getOrigin(id);
                return origin != null && !origin.unchoosable() && !ContentTogglesConfig.isOriginDisabled(id);
            }).toList();
    }

    /** Only a conditioned child with a sole option can skip the initial walk. */
    public static boolean automatic(OriginLayer layer, List<ResourceLocation> offered) {
        return layer.autoChoose() && offered.size() == 1 && requiresParent(layer, id -> true);
    }

    public static boolean requiresParent(OriginLayer layer, Predicate<ResourceLocation> matches) {
        return layer.origins().stream().allMatch(entry -> entry.condition()
            .filter(c -> c.requiresParent(id -> !layer.id().equals(id) && matches.test(id))).isPresent());
    }
}
