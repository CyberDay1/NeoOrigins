package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonParser;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

class ClimbingConditionTest {
    @Test
    void powderSnowRequiresWalkableSnowAtTheFeet() {
        var climbing = ConditionParser.parse(JsonParser.parseString("""
            {"type":"origins:climbing"}
            """).getAsJsonObject(), "test:climbing");
        var player = spy(PlayerLifecycle.realPlayer());
        doReturn(false).when(player).onClimbable();
        doReturn(Blocks.POWDER_SNOW.defaultBlockState()).when(player).getInBlockState();
        assertFalse(climbing.test(player));
        // In the headless harness the item components have not been loaded from data.
        var boots = Items.LEATHER_BOOTS.builtInRegistryHolder();
        if (!boots.areComponentsBound()) boots.bindComponents(DataComponentMap.EMPTY);
        player.setItemSlot(EquipmentSlot.FEET, Items.LEATHER_BOOTS.getDefaultInstance());
        assertTrue(climbing.test(player));
        doReturn(true).when(player).isSpectator();
        assertFalse(climbing.test(player));

        doReturn(false).when(player).isSpectator();
        player.isInPowderSnow = true;
        player.wasInPowderSnow = true;
        doReturn(Blocks.AIR.defaultBlockState()).when(player).getInBlockState();
        assertFalse(climbing.test(player), "body contact alone is insufficient");
        doReturn(true).when(player).onClimbable();
        assertTrue(climbing.test(player), "ordinary climbing still counts");
    }
}
