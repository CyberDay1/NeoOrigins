package com.cyberday1.neoorigins.compat.condition;

import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UsingItemConditionTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static EntityCondition parse(String filter) {
        return ConditionParser.parse(JsonParser.parseString(
            "{\"type\":\"origins:using_item\"" + filter + "}").getAsJsonObject(), "test:afk");
    }

    @Test
    void theItemInUseHasToMatch() {
        var player = mock(ServerPlayer.class);
        var any = parse("");
        var food = parse(",\"item_condition\":{\"type\":\"origins:food\"}");
        var notFood = parse(",\"item_condition\":{\"type\":\"origins:food\",\"inverted\":true}");
        var stack = mock(ItemStack.class);
        when(player.getUseItem()).thenReturn(stack);
        assertFalse(any.test(player) || food.test(player) || notFood.test(player));

        when(player.isUsingItem()).thenReturn(true);
        when(stack.has(DataComponents.FOOD)).thenReturn(true);
        assertTrue(any.test(player) && food.test(player));
        assertFalse(notFood.test(player), "eating must not count as using something other than food");

        when(stack.has(DataComponents.FOOD)).thenReturn(false);
        assertTrue(any.test(player) && notFood.test(player));
        assertFalse(food.test(player));
    }
}
