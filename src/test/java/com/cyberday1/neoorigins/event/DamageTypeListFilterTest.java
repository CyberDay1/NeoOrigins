package com.cyberday1.neoorigins.event;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A damage_type filter may be a comma-separated list, matching if any entry does.
 * The shipped Elytrian Sky Piercer powers rely on it ({@code "spear,trident"}).
 *
 * <p>The source is a mock because damage types are a datapack registry with no
 * holders or tag bindings in a bare JUnit bootstrap. Its holder is a real stand-alone
 * reference, since 26.3 seals {@link Holder} against mocking.
 */
class DamageTypeListFilterTest {

    /** A source of type {@code namespace:path} with the given msgId. */
    private static DamageSource source(String namespace, String path, String msgId) {
        Holder<DamageType> holder = Holder.Reference.createStandAlone(new HolderOwner<DamageType>() {},
            ResourceKey.create(Registries.DAMAGE_TYPE, Identifier.fromNamespaceAndPath(namespace, path)));
        DamageSource source = mock(DamageSource.class);
        when(source.typeHolder()).thenReturn(holder);
        when(source.getMsgId()).thenReturn(msgId);
        return source;
    }

    @Test
    void listMatchesAnyEntry() {
        DamageSource trident = source("minecraft", "trident", "trident");
        assertTrue(CombatPowerEvents.matchesDamageType(trident, "spear,trident"));
        assertTrue(CombatPowerEvents.matchesDamageType(trident, "trident,spear"));
    }

    @Test
    void entriesAreTrimmed() {
        DamageSource onFire = source("minecraft", "on_fire", "onFire");
        assertTrue(CombatPowerEvents.matchesDamageType(onFire, "in_fire, on_fire"));
        assertTrue(CombatPowerEvents.matchesDamageType(onFire, "in_fire , onFire"));
    }

    @Test
    void listWithNoMatchingEntryFails() {
        DamageSource fall = source("minecraft", "fall", "fall");
        assertFalse(CombatPowerEvents.matchesDamageType(fall, "spear,trident"));
    }

    @Test
    void entriesMayMixTagsAndNamespacedIds() {
        DamageSource modded = source("irons_spellbooks", "fire_magic", "irons_spellbooks.fire_magic");
        assertTrue(CombatPowerEvents.matchesDamageType(modded, "#minecraft:is_fire,irons_spellbooks:fire_magic"));

        DamageSource campfire = source("minecraft", "campfire", "campfire");
        when(campfire.is(DamageTypeTags.IS_FIRE)).thenReturn(true);
        assertTrue(CombatPowerEvents.matchesDamageType(campfire, "drown,#minecraft:is_fire"));
    }

    /** Control: a single entry behaves as before. */
    @Test
    void singleEntryIsUnchanged() {
        DamageSource trident = source("minecraft", "trident", "trident");
        assertTrue(CombatPowerEvents.matchesDamageType(trident, "trident"));
        assertFalse(CombatPowerEvents.matchesDamageType(trident, "spear"));
        assertTrue(CombatPowerEvents.matchesDamageType(trident, ""));
    }
}
