package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.attachment.EntityAttachments;
import com.cyberday1.neoorigins.power.builtin.TameMobPower;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * "Is this my pet?" for every power and condition that asks it: the
 * {@code owner}/{@code tamed} conditions, {@code tamed_animal_boost},
 * {@code tamed_potion_diffusal} and the {@code protect_owned_pets} filter.
 *
 * <p>A pet is any {@link OwnableEntity} with an owner (vanilla tamables, horses,
 * llamas, camels and every modded class that implements the interface, whatever
 * its base class), or a NeoOrigins {@code tame_mob} pet, read from its
 * {@code minion_owner} attachment. Owners are compared by UUID and never
 * resolved, so this works while the owner is offline. Summoned NeoOrigins
 * minions, fox trust lists and allays are not pets here.
 */
public final class PetOwnership {

    private PetOwnership() {}

    /** True when {@code target} is a pet whose owner is {@code owner}. */
    public static boolean isOwnedBy(@Nullable Entity target, @Nullable Entity owner) {
        return owner != null && isOwnedBy(target, owner.getUUID());
    }

    public static boolean isOwnedBy(@Nullable Entity target, @Nullable UUID owner) {
        if (owner == null) return false;
        return owner.equals(ownerUuid(target));
    }

    /**
     * Apoli's {@code tamed}, widened to every pet type this class knows: the tame
     * flag for tamables and horses (a skeleton-trap horse counts, owner or not),
     * an owner for other ownables, and any NeoOrigins tame_mob pet.
     */
    public static boolean isTamed(@Nullable Entity entity) {
        if ((entity instanceof TamableAnimal || entity instanceof AbstractHorse) && tameFlag(entity)) return true;
        return ownerUuid(entity) != null;
    }

    /** {@code owner}'s pets within {@code radius} of its bounding box. */
    public static List<LivingEntity> petsNear(Entity owner, double radius) {
        AABB area = owner.getBoundingBox().inflate(radius);
        return owner.level().getEntitiesOfClass(LivingEntity.class, area, e -> isOwnedBy(e, owner));
    }

    /** The pet's owner, or null when {@code entity} is not anyone's pet. */
    @Nullable
    public static UUID ownerUuid(@Nullable Entity entity) {
        if (entity == null) return null;
        // An owner UUID left on an untamed tamable or horse is not a pet.
        if (entity instanceof OwnableEntity ownable && tameFlag(entity)) {
            var ref = ownable.getOwnerReference();
            if (ref != null) return ref.getUUID();
        }
        return tameMobOwner(entity);
    }

    /** The vanilla tame flag where the class has one, else true. */
    private static boolean tameFlag(Entity entity) {
        if (entity instanceof TamableAnimal tame) return tame.isTame();
        if (entity instanceof AbstractHorse horse) return horse.isTamed();
        return true;
    }

    @Nullable
    private static UUID tameMobOwner(Entity entity) {
        // hasData first: getData would attach an empty record to every mob scanned.
        if (!entity.hasData(EntityAttachments.minionOwner())) return null;
        var data = entity.getData(EntityAttachments.minionOwner());
        if (data == null || data.ownerUuid().isEmpty()) return null;
        if (!TameMobPower.tamedMobKey().equals(data.mobType().orElse(null))) return null;
        return data.ownerUuid().get();
    }
}
