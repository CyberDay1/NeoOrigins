package com.cyberday1.neoorigins.power.builtin;

import com.cyberday1.neoorigins.util.WallGrip;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** wall_climbing's allow_holding: read from JSON, default on, and decides the hold tag. */
class WallClimbingHoldConfigTest {

    private static WallClimbingPower.Config parse(String json) {
        return WallClimbingPower.Config.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json))
            .getOrThrow();
    }

    @Test
    void allowHoldingDefaultsOn() {
        assertTrue(parse("{}").allowHolding());
        assertTrue(new WallClimbingPower.Config("").allowHolding());
    }

    @Test
    void allowHoldingFalseIsRead() {
        assertFalse(parse("{\"allow_holding\": false}").allowHolding());
    }

    @Test
    void theHoldTagFollowsAllowHolding() {
        WallClimbingPower power = new WallClimbingPower();
        assertEquals(Set.of("wall_climb", WallGrip.HOLD), power.capabilities(parse("{}")));
        assertEquals(Set.of("wall_climb"), power.capabilities(parse("{\"allow_holding\": false}")));
    }
}
