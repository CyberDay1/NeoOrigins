package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.service.PetFixtures;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * tamed_animal_boost reaches every pet the player owns, not only Animal subclasses.
 * tamed_potion_diffusal picks its targets through the same PetOwnership.petsNear.
 */
class PetPowerTargetsTest {

    private final UUID me = UUID.randomUUID();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static <T extends Mob> T withAttributes(T mob) {
        var health = new AttributeInstance(Attributes.MAX_HEALTH, i -> {});
        var speed = new AttributeInstance(Attributes.MOVEMENT_SPEED, i -> {});
        when(mob.getAttribute(Attributes.MAX_HEALTH)).thenReturn(health);
        when(mob.getAttribute(Attributes.MOVEMENT_SPEED)).thenReturn(speed);
        return mob;
    }

    @SuppressWarnings("unchecked")
    private ServerPlayer owner(List<LivingEntity> inRange) {
        ServerPlayer player = mock(ServerPlayer.class);
        ServerLevel level = mock(ServerLevel.class);
        when(player.getUUID()).thenReturn(me);
        when(player.level()).thenReturn(level);
        when(player.getBoundingBox()).thenReturn(new AABB(-0.3, 0, -0.3, 0.3, 1.8, 0.3));
        when(level.getEntitiesOfClass(eq(LivingEntity.class), any(AABB.class), any(Predicate.class)))
            .thenAnswer(inv -> {
                Predicate<LivingEntity> filter = inv.getArgument(2);
                return inRange.stream().filter(filter).toList();
            });
        return player;
    }

    private static int boosts(Mob mob) {
        return mob.getAttribute(Attributes.MAX_HEALTH).getModifiers().size()
            + mob.getAttribute(Attributes.MOVEMENT_SPEED).getModifiers().size();
    }

    @Test
    void boostReachesHorsesModdedPetsAndTameMobPets() {
        List<Mob> mine = List.of(
            withAttributes(PetFixtures.wolf(me, true)),
            withAttributes(PetFixtures.horse(me, true)),
            withAttributes(PetFixtures.moddedPet(me)),
            withAttributes(PetFixtures.tameMobPet(me)));
        List<Mob> notMine = List.of(
            withAttributes(PetFixtures.wolf(UUID.randomUUID(), true)),
            withAttributes(PetFixtures.horse(null, false)),
            withAttributes(PetFixtures.minion(me, "necromancer:zombie")),
            withAttributes(PetFixtures.cow()));
        var all = new ArrayList<LivingEntity>(mine);
        all.addAll(notMine);
        ServerPlayer player = owner(all);

        var power = new TamedAnimalBoostPower();
        var config = new TamedAnimalBoostPower.Config(4f, 0.1f, 32, "");
        power.onTick(player, config);
        for (Mob pet : mine) assertEquals(2, boosts(pet), pet.getClass().getSimpleName());
        for (Mob mob : notMine) assertEquals(0, boosts(mob), mob.getClass().getSimpleName());

        power.onRevoked(player, config);
        for (Mob pet : mine) assertEquals(0, boosts(pet), "stripped on revoke");
    }
}
