package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.power.capability.PowerCapabilities;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/** Per-player tag additions. Never change the shared EntityType or its registry holder. */
public final class TypeTagPower {
    private static final Map<ResourceLocation, String> SERVER_KEYS = new ConcurrentHashMap<>();
    private static final ThreadLocal<Boolean> CHECKING = new ThreadLocal<>();

    private TypeTagPower() {}

    static void clear() {
        SERVER_KEYS.clear();
    }

    static CompatPower.Config compile(JsonObject json, Predicate<ServerPlayer> active) {
        if (!json.has("tag") || !json.get("tag").isJsonPrimitive() || !json.getAsJsonPrimitive("tag").isString()) {
            throw new IllegalArgumentException("Expected a string entity type tag");
        }
        String name = json.get("tag").getAsString();
        var id = ResourceLocation.parse(name.startsWith("#") ? name.substring(1) : name);
        if (id.getPath().isBlank()) throw new IllegalArgumentException("Missing entity type tag");
        String key = SERVER_KEYS.computeIfAbsent(id, TypeTagPower::capability);
        return CompatPower.Config.builder().capability(key, active).build();
    }

    private static String capability(ResourceLocation tag) {
        return "entity_type_tag:" + tag;
    }

    public static boolean adds(Player player, TagKey<?> tag) {
        // The dedicated client learns these keys through the existing active power sync.
        String key = player instanceof ServerPlayer ? SERVER_KEYS.get(tag.location()) : capability(tag.location());
        if (key == null || CHECKING.get() != null) return false;
        // Evaluating a capability condition can itself ask for an entity tag.
        CHECKING.set(true);
        try {
            return PowerCapabilities.hasActive(player, key);
        } finally {
            CHECKING.remove();
        }
    }
}
