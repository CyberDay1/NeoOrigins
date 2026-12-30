package com.cyberday1.neoorigins.power.keybind;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A named key reaches {@link PowerKeybindRegistry#dispatch} once per tick while a continuous binding is held. */
class HeldKeyCooldownTest {
    private static final String KEY = "test.key.held";
    private static final ResourceLocation POWER = ResourceLocation.parse("test:held_key");

    private final ServerPlayer player = PlayerLifecycle.realPlayer();
    private final List<Integer> fired = new ArrayList<>();
    private final List<Integer> failed = new ArrayList<>();
    private boolean allowed = true;

    @BeforeEach
    void grant() {
        // dispatch only asks whether the player holds the id, so any registered power will do.
        PowerDataManager.INSTANCE.registerCodePower(new PowerHolder<>(POWER, new ExtraInventoryPower(),
            new ExtraInventoryPower.Config(9, false, "", ""), Component.empty(), Component.empty()));
        player.getData(OriginAttachments.originData()).addDynamicGrant(POWER);
    }

    @AfterEach
    void cleanUp() {
        PowerKeybindRegistry.clear();
        PowerDataManager.INSTANCE.unregisterCodePower(POWER);
        ActiveOriginService.invalidate(player.getUUID());
    }

    private void bind(int cooldown, boolean continuous) {
        EntityCondition gate = p -> allowed;
        PowerKeybindRegistry.register(KEY, new PowerKeybindRegistry.Binding(POWER,
            p -> fired.add(p.tickCount), gate, cooldown, continuous, p -> failed.add(p.tickCount)));
    }

    private void sendEveryTick(int from, int to) {
        for (int tick = from; tick < to; tick++) {
            player.tickCount = tick;
            PowerKeybindRegistry.dispatch(player, KEY, true);
        }
    }

    @Test
    void aHeldKeyFiresOncePerCooldown() {
        bind(8, true);
        sendEveryTick(100, 125);
        assertEquals(List.of(100, 108, 116, 124), fired);
    }

    @Test
    void aHeldKeyWithoutACooldownFiresEveryTick() {
        bind(0, true);
        sendEveryTick(100, 120);
        assertEquals(IntStream.range(100, 120).boxed().toList(), fired);
    }

    @Test
    void aBlockedHoldDoesNotSpendTheCooldown() {
        bind(8, true);
        allowed = false;
        sendEveryTick(100, 105);
        assertEquals(List.of(), fired);
        assertEquals(List.of(100), failed, "one fail_action per press");
        allowed = true;
        sendEveryTick(105, 114);
        assertEquals(List.of(105, 113), fired);
    }

    @Test
    void separatePressesStillObeyTheCooldown() {
        bind(8, false);
        for (int tick : new int[] {100, 104, 108, 130}) sendEveryTick(tick, tick + 1);
        assertEquals(List.of(100, 108, 130), fired);
    }
}
