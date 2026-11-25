package com.cyberday1.neoorigins.network;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The per-tick resync only fires when this signature moves, so every synced tag the
 * client reads has to move it.
 */
class PhaseGateSignatureTest {

    /**
     * One of each tag the client reads from its synced set, spelled as the client
     * code reads it; prefixed tags carry a sample payload.
     */
    private static final List<String> CLIENT_READ = List.of(
        // Client-predicted movement, resynced unthrottled.
        "wall_phase", "no_physics", "wall_climb", "forced_swimming", "cobweb_selection_passthrough",
        "forced_pose_swimming", "forced_pose_crouching", "forced_pose_standing",
        "ignore_fluid", "ignore_fluid_physics", "prevent_swim",
        "breath_in_fluid:water", "breath_in_fluid:lava", "ignore_water", "breath_out_of_fluid_drain",
        "ignore_fluid:minecraft:water", "ignore_fluid_physics:#c:milk",
        // Everything else the client reads, resynced throttled.
        "natural_glide", "flight", "render_elytra", "render_elytra_always",
        "elytra_texture:minecraft:textures/entity/elytra.png",
        "walk_on_water", "walk_on_lava", "no_slowdown", "cobweb_affinity", "web_climb", "like_air",
        "underwater_mining_speed", "enhanced_vision", "lava_vision", "lava_vision:3.0:NaN:NaN",
        "hide_hunger_bar", "hide_air_bar", "dries_out_of_water",
        "phase_blocked:minecraft:bedrock", "phase_obscured_vision:2.0",
        "overlay:minecraft:textures/misc/pumpkinblur.png:0.5",
        "shader:minecraft:shaders/post/creeper.json", "model_color:1.0:0.5:0.5:1.0",
        "bare_hand_tool:minecraft:iron_pickaxe", "break_speed_modifier|2.0|");

    @Test
    void everyTagTheClientReadsMovesTheSignature() {
        var none = NeoOriginsNetwork.phaseGateSignature(Set.of());
        for (String tag : CLIENT_READ) {
            assertNotEquals(none, NeoOriginsNetwork.phaseGateSignature(Set.of(tag)), tag);
        }
        // A payload change moves it too, e.g. a gated tint swapping for another.
        assertNotEquals(NeoOriginsNetwork.phaseGateSignature(Set.of("model_color:1.0:0.0:0.0:1.0")),
            NeoOriginsNetwork.phaseGateSignature(Set.of("model_color:0.0:0.0:1.0:1.0")));
        // Server-only tags are left out, so their gates flip without a resync.
        for (String tag : List.of("ender_gaze", "xeno_passive", "conduit_power_on_land",
                "invisibility_hide_armor", "entity_model:minecraft:wolf")) {
            assertEquals(none, NeoOriginsNetwork.phaseGateSignature(Set.of(tag)), tag);
        }
    }

    @Test
    void aGatedIgnoreFluidFlipResyncsWhileAnotherPowerKeepsTheMarker() {
        // Unconditioned water plus night-gated lava: the lava gate shutting leaves
        // the marker set, so only the per-fluid tag shows the change.
        var both = NeoOriginsNetwork.phaseGateSignature(Set.of(
            "ignore_fluid", "ignore_fluid:minecraft:water", "ignore_fluid:minecraft:lava"));
        var waterOnly = NeoOriginsNetwork.phaseGateSignature(Set.of(
            "ignore_fluid", "ignore_fluid:minecraft:water"));
        assertNotEquals(both, waterOnly);
    }

    @Test
    void physicsModeTagsCountToo() {
        var both = NeoOriginsNetwork.phaseGateSignature(Set.of(
            "ignore_fluid_physics", "ignore_fluid_physics:minecraft:water", "ignore_fluid_physics:#c:milk"));
        var waterOnly = NeoOriginsNetwork.phaseGateSignature(Set.of(
            "ignore_fluid_physics", "ignore_fluid_physics:minecraft:water"));
        assertNotEquals(both, waterOnly);
    }

    @Test
    void onlyMovementTagsSkipTheThrottle() {
        assertTrue(NeoOriginsNetwork.movementTagMoved(Set.of(), Set.of("wall_phase")));
        assertTrue(NeoOriginsNetwork.movementTagMoved(Set.of("wall_climb"), Set.of()));
        assertTrue(NeoOriginsNetwork.movementTagMoved(
            Set.of("ignore_fluid", "ignore_fluid:minecraft:lava"), Set.of("ignore_fluid")));
        assertFalse(NeoOriginsNetwork.movementTagMoved(Set.of(), Set.of("walk_on_water")));
        assertFalse(NeoOriginsNetwork.movementTagMoved(
            Set.of("wall_phase", "natural_glide"), Set.of("wall_phase")));
    }
}
