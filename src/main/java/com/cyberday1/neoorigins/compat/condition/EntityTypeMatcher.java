package com.cyberday1.neoorigins.compat.condition;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

import java.util.List;
import java.util.Map;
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
        if (raw.startsWith("#")) return tag(Identifier.parse(raw.substring(1)));
        Identifier expected = Identifier.parse(raw);
        return type -> expected.equals(BuiltInRegistries.ENTITY_TYPE.getKey(type));
    }

    /**
     * Entity-type tags 26.4 removed, as the tags that now hold the same entities.
     * {@code freeze_immune_entity_types} became {@code immune_to_freezing}, and
     * {@code ignores_poison_and_regen} was split into {@code immune_to_poison} and
     * {@code immune_to_regeneration}: an entity matches the old name when it is in
     * every listed tag, which in vanilla 26.4 is exactly {@code #undead}, the old
     * tag's content. The new freezing tag is vanilla's own choice and also lists
     * every undead mob.
     */
    private static final Map<Identifier, List<Identifier>> LEGACY_TAGS = Map.of(
        Identifier.withDefaultNamespace("freeze_immune_entity_types"),
        List.of(Identifier.withDefaultNamespace("immune_to_freezing")),
        Identifier.withDefaultNamespace("ignores_poison_and_regen"),
        List.of(Identifier.withDefaultNamespace("immune_to_poison"),
                Identifier.withDefaultNamespace("immune_to_regeneration")));

    /** Membership in the entity-type tag {@code id}, through {@link #LEGACY_TAGS}. */
    public static Predicate<EntityType<?>> tag(Identifier id) {
        List<Identifier> current = LEGACY_TAGS.get(id);
        if (current == null) return member(TagKey.create(Registries.ENTITY_TYPE, id));
        Predicate<EntityType<?>> all = type -> true;
        for (Identifier tagId : current) all = all.and(member(TagKey.create(Registries.ENTITY_TYPE, tagId)));
        return all;
    }

    private static Predicate<EntityType<?>> member(TagKey<EntityType<?>> tag) {
        return type -> type.getTags().anyMatch(tk -> tk.equals(tag));
    }
}
