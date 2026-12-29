package com.cyberday1.neoorigins.event;

import com.cyberday1.neoorigins.attachment.EntityAttachments;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageSources;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

class ThornsReflectionTest {
    @Test
    void reflectsAnOrdinaryHitOnceButNeverBouncesReflectedDamage() {
        RealDatapack.load();
        var player = PlayerLifecycle.realPlayerHolding("neoorigins:golden_bell_hard_qigong");
        player.getData(OriginAttachments.originData()).setHadAllOrigins(true);
        var source = mock(DamageSource.class);
        var reflected = mock(DamageSource.class);
        var sources = mock(DamageSources.class);
        when(player.level().damageSources()).thenReturn(sources);
        when(sources.thorns(player)).thenReturn(reflected);
        var attacker = mock(LivingEntity.class);
        when(attacker.getData(EntityAttachments.minionOwner())).thenReturn(EntityAttachments.MinionOwner.empty());
        when(attacker.getMainHandItem()).thenReturn(ItemStack.EMPTY);
        when(source.getEntity()).thenReturn(attacker);
        when(source.getDirectEntity()).thenReturn(attacker);
        var hit = mock(LivingIncomingDamageEvent.class);
        when(hit.getEntity()).thenReturn(player);
        when(hit.getSource()).thenReturn(source);
        when(hit.getAmount()).thenReturn(4.0f);

        when(source.is(DamageTypes.THORNS)).thenReturn(true);
        CombatPowerEvents.onLivingDamage(hit);
        verify(attacker, never()).hurt(any(DamageSource.class), anyFloat());

        when(source.is(DamageTypes.THORNS)).thenReturn(false);
        CombatPowerEvents.onLivingDamage(hit);
        verify(attacker).hurt(reflected, 4.0f);
    }
}
