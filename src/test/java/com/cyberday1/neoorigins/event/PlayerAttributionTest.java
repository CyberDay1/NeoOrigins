package com.cyberday1.neoorigins.event;

import com.cyberday1.neoorigins.attachment.EntityAttachments;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.enchanting.EnchantmentLevelSetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.Mockito.*;

class PlayerAttributionTest {
    @BeforeAll static void load() {
        RealDatapack.load();
        Items.BOOK.builtInRegistryHolder().bindComponents(net.minecraft.core.component.DataComponentMap.EMPTY);
    }

    @Test
    void summonedShootersSpareTheirOwnerOnly() {
        var player = PlayerLifecycle.realPlayer();
        player.getData(OriginAttachments.originData()).setHadAllOrigins(true);
        var arrow = mock(Arrow.class);
        var shooter = mock(LivingEntity.class);
        var key = EntityAttachments.minionOwner();
        when(shooter.getMainHandItem()).thenReturn(ItemStack.EMPTY);
        when(arrow.getData(key)).thenReturn(EntityAttachments.MinionOwner.empty());
        when(arrow.getOwner()).thenReturn(shooter);
        var owner = EntityAttachments.MinionOwner.of(player.getUUID(), "minecraft:skeleton", 300, 0.0f);
        var other = EntityAttachments.MinionOwner.of(java.util.UUID.randomUUID(), "minecraft:skeleton", 300, 0.0f);
        for (var tracked : List.of(owner, other, EntityAttachments.MinionOwner.empty())) {
            when(shooter.getData(key)).thenReturn(tracked);
            for (boolean projectile : new boolean[] {true, false}) {
                var hit = mock(LivingIncomingDamageEvent.class);
                var source = mock(DamageSource.class);
                when(hit.getEntity()).thenReturn(player);
                when(hit.getSource()).thenReturn(source);
                when(hit.getAmount()).thenReturn(4.0f);
                when(source.getEntity()).thenReturn(shooter);
                when(source.getDirectEntity()).thenReturn(projectile ? arrow : shooter);
                when(source.is(net.minecraft.tags.DamageTypeTags.IS_PROJECTILE)).thenReturn(projectile);
                CombatPowerEvents.onLivingDamage(hit);
                verify(hit, times(tracked == owner ? 1 : 0)).setCanceled(true);
            }
        }
    }

    private static ItemStack openTable(ServerPlayer player) {
        var input = new ItemStack(Items.BOOK);
        var menu = mock(EnchantmentMenu.class);
        var slot = mock(Slot.class);
        when(slot.getItem()).thenReturn(input);
        when(menu.getSlot(0)).thenReturn(slot);
        player.containerMenu = menu;
        return input;
    }

    @Test
    void enchantingUsesOnlyTheMenuOwnerAndNeverEnablesDisabledRows() {
        var first = PlayerLifecycle.realPlayer();
        var second = PlayerLifecycle.realPlayer();
        var one = openTable(first);
        var two = openTable(second);
        var level = (ServerLevel) first.level();
        var type = EventPowerIndex.Event.MOD_ENCHANT_LEVEL;
        var a = EventPowerIndex.registerModifier(first, type, (p, context, base) -> base + 2);
        var b = EventPowerIndex.registerModifier(second, type, (p, context, base) -> base + 5);
        try {
            for (var order : List.of(List.of(first, second), List.of(second, first))) {
                when(level.players()).thenReturn(order);
                checkLevel(level, one, 0, 0);
                checkLevel(level, one, 7, 9);
                checkLevel(level, two, 7, 12);
                checkLevel(level, one.copy(), 7, 7);
            }
        } finally {
            EventPowerIndex.unregister(a);
            EventPowerIndex.unregister(b);
        }
        checkLevel(level, one, 7, 7);
    }

    private static void checkLevel(ServerLevel level, ItemStack input, int before, int after) {
        var event = mock(EnchantmentLevelSetEvent.class);
        when(event.getLevel()).thenReturn(level);
        when(event.getEnchantLevel()).thenReturn(before);
        when(event.getItem()).thenReturn(input);
        CraftingPowerEvents.onEnchantmentLevelSet(event);
        if (before == after) verify(event, never()).setEnchantLevel(anyInt());
        else verify(event).setEnchantLevel(after);
    }
}
