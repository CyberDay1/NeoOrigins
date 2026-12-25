package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonParser;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MovingConditionTest {
    @Test
    void walkingResetsIdleEvenWhenTheServerOnlyAppliesGravity() {
        var player = PlayerLifecycle.realPlayer();
        var moving = ConditionParser.parse(JsonParser.parseString("""
            {"type":"origins:moving"}
            """).getAsJsonObject(), "test:afk");
        player.setDeltaMovement(new Vec3(0, -0.0784, 0));
        assertFalse(moving.test(player));
        player.setKnownMovement(new Vec3(0, 0, 0.22));
        assertTrue(moving.test(player));
        player.setKnownMovement(new Vec3(0, -0.1, 0));
        assertFalse(moving.test(player));
        player.setDeltaMovement(new Vec3(-0.2, 0.1, 0));
        assertTrue(moving.test(player));
    }
}
