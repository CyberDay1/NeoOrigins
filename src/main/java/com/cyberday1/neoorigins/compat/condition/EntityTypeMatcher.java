package com.cyberday1.neoorigins.compat.condition;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

import java.util.function.Predicate;

/** The one entity_type matcher for both condition sides: an id (bare means minecraft:) or a #tag. */
public final class EntityTypeMatcher {

    private EntityTypeMatcher() {}

    /** Use this form when a specific entity is available, so temporary tags are visible. */
    static Predicate<Entity> forEntity(String raw) {
        var base = compile(raw);
        if (!raw.startsWith("#")) return entity -> base.test(entity.getType());
        var tag = TagKey.create(Registries.ENTITY_TYPE, Identifier.parse(raw.substring(1)));
        return entity -> base.test(entity.getType()) || added(entity, tag);
    }

    static boolean added(Entity entity, TagKey<EntityType<?>> tag) {
        return entity instanceof net.minecraft.world.entity.player.Player player
            && com.cyberday1.neoorigins.compat.TypeTagPower.adds(player, tag);
    }

    /** Parses once at load; a malformed id or tag throws here rather than on every test. */
    public static Predicate<EntityType<?>> compile(String raw) {
        if (raw.startsWith("#")) {
            TagKey<EntityType<?>> tag = TagKey.create(Registries.ENTITY_TYPE, Identifier.parse(raw.substring(1)));
            return type -> type.getTags().anyMatch(tk -> tk.equals(tag));
        }
        Identifier expected = Identifier.parse(raw);
        return type -> expected.equals(BuiltInRegistries.ENTITY_TYPE.getKey(type));
    }
}
