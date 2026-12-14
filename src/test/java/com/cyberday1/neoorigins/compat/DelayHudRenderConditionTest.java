package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.food.FoodProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Deano's {@code neoorigins:delay} inside {@code origins:and} under an
 * {@code origins:resource} hud_render.condition parses without failing closed,
 * so the bar keeps its condition instead of rendering unconditionally.
 */
class DelayHudRenderConditionTest {

    static final String ID = "deanos_origins:snack_bar";
    // Deano's JSON verbatim, wrapped in the resource that carries it.
    static final String DEANO = """
        {
          "type": "origins:resource", "min": 0, "max": 100, "start_value": 0,
          "hud_render": {
            "should_render": true,
            "condition": {
              "type": "origins:and",
              "conditions": [
                {
                  "type": "neoorigins:delay",
                  "condition": { "type": "origins:relative_health", "comparison": "<", "compare_to": 20 },
                  "delay_true_ticks": 0,
                  "delay_false_ticks": 20
                },
                { "type": "origins:equipped_item", "equipment_slot": "mainhand", "item_condition": { "type": "origins:food" } }
              ]
            }
          }
        }""";

    private final AtomicLong time = new AtomicLong(1000);
    private final AtomicReference<Float> health = new AtomicReference<>(20f);
    private final AtomicReference<ItemStack> held = new AtomicReference<>(ItemStack.EMPTY);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        LegacyPowerTypeAliases.bootstrap();
        if (!Items.BREAD.builtInRegistryHolder().areComponentsBound()) {
            Items.BREAD.builtInRegistryHolder().bindComponents(DataComponentMap.EMPTY);
        }
    }

    @AfterEach
    void tearDown() {
        CompatAttachments.clearResourceMeta();
    }

    private ServerPlayer player() {
        ServerPlayer p = mock(ServerPlayer.class);
        ServerLevel level = mock(ServerLevel.class);
        when(p.getUUID()).thenReturn(UUID.randomUUID());
        when(p.level()).thenReturn(level);
        when(level.getGameTime()).thenAnswer(i -> time.get());
        when(p.getHealth()).thenAnswer(i -> health.get());
        when(p.getMaxHealth()).thenReturn(20f);
        when(p.getItemBySlot(EquipmentSlot.MAINHAND)).thenAnswer(i -> held.get());
        when(p.getMainHandItem()).thenAnswer(i -> held.get());
        return p;
    }

    /** Bread with its food component set: 26.x test stacks carry no default components. */
    private static ItemStack bread() {
        ItemStack stack = new ItemStack(Items.BREAD);
        stack.set(DataComponents.FOOD, new FoodProperties.Builder().nutrition(5).build());
        return stack;
    }

    private EntityCondition compiledRenderCondition(String body) {
        CompatPolicy.resetFailClosedCount();
        CompatCooldownBarTest.compile(ID, body);
        assertEquals(0, CompatPolicy.failClosedCount(), "a nested condition failed closed");
        EntityCondition rc = CompatAttachments.getResourceRenderCondition(ID);
        assertNotNull(rc, "hud_render.condition was dropped: the bar would render unconditionally");
        return rc;
    }

    @Test
    void deanosExactJsonKeepsItsRenderCondition() {
        EntityCondition rc = compiledRenderCondition(DEANO);
        ServerPlayer p = player();
        time.incrementAndGet();
        assertFalse(rc.test(p), "no food in hand");
        held.set(bread());
        time.incrementAndGet();
        assertTrue(rc.test(p), "food in hand (relative_health < 20 always passes: it is a 0..1 ratio)");
    }

    @Test
    void theBarStaysUpTwentyTicksAfterHealthRecovers() {
        EntityCondition rc = compiledRenderCondition(DEANO.replace("\"compare_to\": 20", "\"compare_to\": 0.5"));
        ServerPlayer p = player();
        held.set(bread());
        time.incrementAndGet();
        assertFalse(rc.test(p), "full health: hidden");
        health.set(5f);
        time.incrementAndGet();
        assertTrue(rc.test(p), "low health: shown at once");
        health.set(20f);
        for (int t = 1; t <= 20; t++) {
            time.incrementAndGet();
            assertTrue(rc.test(p), "held, tick " + t);
        }
        time.incrementAndGet();
        assertFalse(rc.test(p), "hidden on tick 21");
    }
}
