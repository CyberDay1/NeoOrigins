package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LegacyToggleStateTest {
    private static final String SWITCH = "sample:fox/hunt_switch";

    private static PowerHolder<?> toggle(String fields) {
        var id = ResourceLocation.parse(SWITCH);
        var json = JsonParser.parseString("{\"type\":\"origins:toggle\"," + fields + "}").getAsJsonObject();
        var config = OriginsCompatPowerLoader.compileForTest(id, "origins:toggle", json);
        assertNotNull(config);
        return new PowerHolder<>(id, CompatPower.INSTANCE, config, Component.empty(), Component.empty());
    }

    @Test
    void oldSaveRestoresTheDeclaredDefaultAndReleasesHuntWhenSneakingEnds() {
        var player = PlayerLifecycle.realPlayer();
        var saved = JsonParser.parseString("""
            {"states":{"sample:fox/hunt_switch":true,"*:*_switch":true,"other:ability_switch":true}}
            """);
        var state = CompatAttachments.ToggleState.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        player.setData(CompatAttachments.toggleState(), state);
        assertFalse(state.getStates().containsKey("*:*_switch"));
        var power = toggle("""
            "active_by_default":false,"retain_state":false,"condition":{"type":"origins:sneaking"}
            """);
        power.onLogin(player);
        assertFalse(state.isActive(SWITCH, true));
        player.setShiftKeyDown(true);
        var action = OriginsMultipleExpander.resolveSelfReferences(JsonParser.parseString("""
            {"type":"origins:toggle","power":"*:*_switch"}
            """).getAsJsonObject(), ResourceLocation.parse("sample:fox/hunt"));
        ActionParser.parse(action, "sample:fox/hunt_tap").execute(player);
        power.onTick(player);
        assertTrue(state.isActive(SWITCH, false));
        player.setShiftKeyDown(false);
        power.onTick(player);
        assertFalse(state.isActive(SWITCH, true));
        assertTrue(state.isActive("other:ability_switch", false));
        assertEquals(2, state.getStates().size());
    }

    @Test
    void existingDefaultsAndExplicitActiveKeepTheirPrecedence() {
        var player = PlayerLifecycle.realPlayer();
        var state = player.getData(CompatAttachments.toggleState());
        var original = toggle("\"condition\":{\"type\":\"origins:sneaking\"}");
        original.onGranted(player);
        original.onTick(player);
        assertTrue(state.isActive(SWITCH, false));
        toggle("\"active\":false,\"active_by_default\":true").onGranted(player);
        assertFalse(state.isActive(SWITCH, true));
        toggle("\"active_by_default\":true").onGranted(player);
        assertTrue(state.isActive(SWITCH, false));
    }

    @Test
    void rawActionDoesNotCreateASelectorOrChooseBetweenUnrelatedSwitches() {
        var player = PlayerLifecycle.realPlayer();
        var state = player.getData(CompatAttachments.toggleState());
        var action = ActionParser.parse(JsonParser.parseString("""
            {"type":"origins:toggle","power":"*:*_switch"}
            """).getAsJsonObject(), "sample:action");
        action.execute(player);
        assertTrue(state.getStates().isEmpty());
        state.set(SWITCH, false);
        action.execute(player);
        assertTrue(state.isActive(SWITCH, false));
        action.execute(player);
        assertFalse(state.isActive(SWITCH, true));
        state.set("other:ability_switch", true);
        action.execute(player);
        assertFalse(state.isActive(SWITCH, true));
        assertTrue(state.isActive("other:ability_switch", false));
        assertEquals(2, state.getStates().size());
    }
}
