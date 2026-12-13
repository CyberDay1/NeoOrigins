package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.attachment.EntityAttachments;
import com.cyberday1.neoorigins.attachment.EntityAttachments.MinionOwner;
import com.cyberday1.neoorigins.power.builtin.TameMobPower;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Mocked pets for the ownership tests. The one place the owner API differs per
 * branch (getOwnerReference here, getOwnerUUID on 1.21.1), so the tests port as-is.
 * Every mob stands 2 blocks from the origin.
 */
public final class PetFixtures {

    private PetFixtures() {}

    private static EntityReference<LivingEntity> ref(UUID owner) {
        return owner == null ? null : EntityReference.of(owner);
    }

    public static <T extends Mob> T near(Class<T> type) {
        T mob = mock(type);
        when(mob.position()).thenReturn(new Vec3(2, 0, 0));
        when(mob.isAlive()).thenReturn(true);
        return mob;
    }

    public static Wolf wolf(UUID owner, boolean tame) {
        Wolf wolf = near(Wolf.class);
        when(wolf.getOwnerReference()).thenReturn(ref(owner));
        when(wolf.isTame()).thenReturn(tame);
        return wolf;
    }

    public static Horse horse(UUID owner, boolean tamed) {
        Horse horse = near(Horse.class);
        when(horse.getOwnerReference()).thenReturn(ref(owner));
        when(horse.isTamed()).thenReturn(tamed);
        return horse;
    }

    /** A modded pet: an OwnableEntity that is not an Animal (spell_engine/Cataclysm summon shape). */
    public static Zombie moddedPet(UUID owner) {
        Zombie mob = mock(Zombie.class, withSettings().extraInterfaces(OwnableEntity.class));
        when(mob.position()).thenReturn(new Vec3(2, 0, 0));
        when(mob.isAlive()).thenReturn(true);
        when(((OwnableEntity) mob).getOwnerReference()).thenReturn(ref(owner));
        return mob;
    }

    /** A NeoOrigins tame_mob pet, or a summon when {@code mobType} is another tracker key. */
    public static Zombie minion(UUID owner, String mobType) {
        Zombie mob = near(Zombie.class);
        when(mob.hasData(EntityAttachments.minionOwner())).thenReturn(true);
        when(mob.getData(EntityAttachments.minionOwner())).thenReturn(MinionOwner.of(owner, mobType, 0, 0f));
        return mob;
    }

    public static Zombie tameMobPet(UUID owner) {
        return minion(owner, TameMobPower.tamedMobKey());
    }

    public static Cow cow() {
        return near(Cow.class);
    }
}
