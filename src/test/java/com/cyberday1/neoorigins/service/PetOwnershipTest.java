package com.cyberday1.neoorigins.service;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import static com.cyberday1.neoorigins.service.PetFixtures.cow;
import static com.cyberday1.neoorigins.service.PetFixtures.horse;
import static com.cyberday1.neoorigins.service.PetFixtures.minion;
import static com.cyberday1.neoorigins.service.PetFixtures.moddedPet;
import static com.cyberday1.neoorigins.service.PetFixtures.tameMobPet;
import static com.cyberday1.neoorigins.service.PetFixtures.wolf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** PetOwnership: which entities count as a player's pet, compared by owner UUID. */
class PetOwnershipTest {

    private final UUID me = UUID.randomUUID();
    private final UUID someoneElse = UUID.randomUUID();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void aTamedWolfIsOwnedOnlyByItsOwner() {
        var wolf = wolf(me, true);
        assertTrue(PetOwnership.isOwnedBy(wolf, me));
        assertFalse(PetOwnership.isOwnedBy(wolf, someoneElse));
        assertTrue(PetOwnership.isTamed(wolf));
    }

    @Test
    void anOwnerUuidOnAnUntamedWolfIsNotAPet() {
        var wolf = wolf(me, false);
        assertFalse(PetOwnership.isOwnedBy(wolf, me));
        assertFalse(PetOwnership.isTamed(wolf));
    }

    @Test
    void aHorseTamedByThePlayerIsTheirs() {
        var horse = horse(me, true);
        assertTrue(PetOwnership.isOwnedBy(horse, me));
        assertTrue(PetOwnership.isTamed(horse));
    }

    @Test
    void anUntamedHorseIsNobodysPet() {
        var horse = horse(null, false);
        assertNull(PetOwnership.ownerUuid(horse));
        assertFalse(PetOwnership.isTamed(horse));
    }

    @Test
    void aSkeletonTrapHorseIsTamedButUnowned() {
        var horse = horse(null, true);
        assertTrue(PetOwnership.isTamed(horse));
        assertFalse(PetOwnership.isOwnedBy(horse, me));
    }

    @Test
    void aModdedOwnableThatIsNotAnAnimalCounts() {
        var pet = moddedPet(me);
        assertTrue(PetOwnership.isOwnedBy(pet, me));
        assertTrue(PetOwnership.isTamed(pet));
        assertFalse(PetOwnership.isTamed(moddedPet(null)));
    }

    @Test
    void aNeoOriginsTameMobPetCountsButASummonDoesNot() {
        var pet = tameMobPet(me);
        assertTrue(PetOwnership.isOwnedBy(pet, me));
        assertFalse(PetOwnership.isOwnedBy(pet, someoneElse));
        assertTrue(PetOwnership.isTamed(pet));

        var summon = minion(me, "necromancer:zombie");
        assertFalse(PetOwnership.isOwnedBy(summon, me));
        assertFalse(PetOwnership.isTamed(summon));
    }

    @Test
    void aWildMobIsNobodysPet() {
        var cow = cow();
        assertFalse(PetOwnership.isOwnedBy(cow, me));
        assertFalse(PetOwnership.isTamed(cow));
    }

    @Test
    void nullsAreNeverOwned() {
        assertFalse(PetOwnership.isOwnedBy(wolf(me, true), (UUID) null));
        assertFalse(PetOwnership.isOwnedBy(wolf(me, true), (ServerPlayer) null));
        assertFalse(PetOwnership.isOwnedBy(null, me));
        assertFalse(PetOwnership.isTamed(null));
    }

    @Test
    void ownerEntityComparesByUuid() {
        ServerPlayer player = mock(ServerPlayer.class);
        when(player.getUUID()).thenReturn(me);
        assertTrue(PetOwnership.isOwnedBy(wolf(me, true), player));
        assertFalse(PetOwnership.isOwnedBy(player, player));
    }

    @Test
    @SuppressWarnings("unchecked")
    void petsNearKeepsOnlyTheOwnersPets() {
        ServerPlayer player = mock(ServerPlayer.class);
        ServerLevel level = mock(ServerLevel.class);
        when(player.getUUID()).thenReturn(me);
        when(player.level()).thenReturn(level);
        when(player.getBoundingBox()).thenReturn(new AABB(-0.3, 0, -0.3, 0.3, 1.8, 0.3));
        var mine = List.<LivingEntity>of(wolf(me, true), horse(me, true), moddedPet(me), tameMobPet(me));
        var notMine = List.<LivingEntity>of(wolf(someoneElse, true), wolf(me, false), horse(null, false),
            minion(me, "necromancer:zombie"), cow(), player);
        var all = new java.util.ArrayList<LivingEntity>(mine);
        all.addAll(notMine);
        when(level.getEntitiesOfClass(eq(LivingEntity.class), any(AABB.class), any(Predicate.class)))
            .thenAnswer(inv -> {
                Predicate<LivingEntity> filter = inv.getArgument(2);
                return all.stream().filter(filter).toList();
            });
        assertEquals(mine, PetOwnership.petsNear(player, 16));
    }
}
