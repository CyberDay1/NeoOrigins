package com.cyberday1.neoorigins.event;

import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DeathProtection;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingUseTotemEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A cancelled totem must not save the player, whichever hand holds it. 26.x vanilla
 * returns {@code protection != null} from {@code checkTotemDeathProtection}, which
 * stays set when the off-hand totem's event is cancelled, so die() was skipped and
 * the player sat at 0 HP with no death event.
 */
class CancelledTotemDeathTest {

    static volatile UUID cancelFor;
    static final Object LISTENER = new Object() {
        @net.neoforged.bus.api.SubscribeEvent
        public void onTotem(LivingUseTotemEvent event) {
            if (event.getEntity().getUUID().equals(cancelFor)) event.setCanceled(true);
        }
    };

    @BeforeAll
    static void register() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // 26.x binds item components at datapack reload, which the harness never runs.
        // No death effects: applying them needs a connected player.
        Items.TOTEM_OF_UNDYING.builtInRegistryHolder().bindComponents(DataComponentMap.builder()
            .set(DataComponents.DEATH_PROTECTION, new DeathProtection(List.of())).build());
        NeoForge.EVENT_BUS.register(LISTENER);
    }

    @AfterEach
    void cleanup() {
        cancelFor = null;
    }

    static boolean protect(ServerPlayer sp) throws Exception {
        Method m = LivingEntity.class.getDeclaredMethod("checkTotemDeathProtection", DamageSource.class);
        m.setAccessible(true);
        return (boolean) m.invoke(sp, Mockito.mock(DamageSource.class));
    }

    static ServerPlayer dyingWith(InteractionHand hand) {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        sp.setItemInHand(hand, new ItemStack(Items.TOTEM_OF_UNDYING));
        sp.setHealth(0.0f);
        return sp;
    }

    @Test
    void cancelledOffHandTotemDoesNotSave() throws Exception {
        ServerPlayer sp = dyingWith(InteractionHand.OFF_HAND);
        cancelFor = sp.getUUID();
        assertFalse(protect(sp));
        assertEquals(1, sp.getOffhandItem().getCount());
    }

    @Test
    void cancelledMainHandTotemDoesNotSave() throws Exception {
        ServerPlayer sp = dyingWith(InteractionHand.MAIN_HAND);
        cancelFor = sp.getUUID();
        assertFalse(protect(sp));
        assertEquals(1, sp.getMainHandItem().getCount());
    }

    @Test
    void uncancelledTotemStillSaves() throws Exception {
        ServerPlayer sp = dyingWith(InteractionHand.OFF_HAND);
        assertTrue(protect(sp));
        assertTrue(sp.getOffhandItem().isEmpty());
        assertEquals(1.0f, sp.getHealth());
    }
}
