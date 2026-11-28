package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.api.NeoOriginsAPI;
import com.cyberday1.neoorigins.api.power.PowerDisplay;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.power.builtin.WallClimbingPower;
import com.cyberday1.neoorigins.rig.HeadlessWorld;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.util.WallGrip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.cyberday1.neoorigins.network.ActivePowerSyncCapture.join;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The wall-climb sneak-hold on a joined player with a granted wall_climbing power,
 * flush against a stone wall with no collision flag set. A hold is asserted through
 * the real {@code onClimbable} mixin. A refusal is asserted on {@link WallGrip#holds},
 * because a declined mixin falls through to NeoForge's ladder lookup, which needs
 * a server config the rig does not load. Lives here for the joined-player rig.
 */
// hub: neoorigins/wall-climb-grip.md
class WallClimbSneakHoldTest {

    private static final ResourceLocation CLIMB = ResourceLocation.fromNamespaceAndPath("testmod", "hold_climb");
    private static final ResourceLocation CLIMB_NO_HOLD = ResourceLocation.fromNamespaceAndPath("testmod", "no_hold_climb");
    private static final ResourceLocation SOURCE = ResourceLocation.fromNamespaceAndPath("testmod", "test");

    /** The wall's west face, at x = 1.0. */
    private static final double WALL_X = 1.0;
    private static final double HALF_WIDTH = 0.3;

    private static boolean loadedAdmin;
    private static boolean loadedToggles;

    @BeforeAll
    static void register() {
        RealDatapack.load();
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        loadedToggles = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
        NeoOriginsAPI.registerPower(CLIMB, new WallClimbingPower(), new WallClimbingPower.Config(true, ""),
            PowerDisplay.of(Component.literal("Climb"), Component.literal("test")));
        NeoOriginsAPI.registerPower(CLIMB_NO_HOLD, new WallClimbingPower(), new WallClimbingPower.Config(false, ""),
            PowerDisplay.of(Component.literal("Climb, no hold"), Component.literal("test")));
    }

    @AfterAll
    static void unregister() {
        PowerDataManager.INSTANCE.unregisterCodePower(CLIMB);
        PowerDataManager.INSTANCE.unregisterCodePower(CLIMB_NO_HOLD);
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
        if (loadedToggles) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
    }

    /** A climber in mid-air beside a stone wall, {@code gap} short of its face, with no collision this tick. */
    private static ServerPlayer climberBesideWall(ResourceLocation power, double gap) {
        ServerPlayer sp = join();
        new HeadlessWorld().fill(1, 60, -3, 1, 70, 3).answerBlocksFor(sp.level());
        NeoOriginsAPI.grantPower(sp, power, SOURCE);
        sp.setPos(WALL_X - HALF_WIDTH - gap, 64.0, 0.5);
        sp.setOnGround(false);
        sp.horizontalCollision = false;
        return sp;
    }

    @Test
    void sneakingFlushToAWallHoldsWithoutACollision() {
        ServerPlayer sp = climberBesideWall(CLIMB, 1.0E-7);
        sp.setShiftKeyDown(true);
        assertTrue(WallGrip.holds(sp));
        assertTrue(sp.onClimbable(), "a sneaking climber touching a wall must count as climbing, so vanilla holds them");
    }

    @Test
    void notSneakingDoesNotHold() {
        ServerPlayer sp = climberBesideWall(CLIMB, 1.0E-7);
        sp.setShiftKeyDown(false);
        assertFalse(WallGrip.holds(sp), "letting go of sneak drops the climber");
    }

    @Test
    void aGapPastTheReachDoesNotHold() {
        ServerPlayer sp = climberBesideWall(CLIMB, WallGrip.REACH + 0.005);
        sp.setShiftKeyDown(true);
        assertFalse(WallGrip.holds(sp), "a wall out of reach must not hold the climber in the air");
    }

    @Test
    void allowHoldingFalseDoesNotHold() {
        ServerPlayer sp = climberBesideWall(CLIMB_NO_HOLD, 1.0E-7);
        sp.setShiftKeyDown(true);
        assertFalse(WallGrip.holds(sp), "allow_holding:false climbs but never holds");
    }

    @Test
    void flyingDoesNotHold() {
        ServerPlayer sp = climberBesideWall(CLIMB, 1.0E-7);
        sp.setShiftKeyDown(true);
        sp.getAbilities().flying = true;
        assertFalse(WallGrip.holds(sp), "a flying player sneaking down a wall must not be grabbed by it");
    }

    @Test
    void pushingIntoAWallStillClimbsWithoutSneaking() {
        ServerPlayer sp = climberBesideWall(CLIMB_NO_HOLD, 1.0E-7);
        sp.setShiftKeyDown(false);
        sp.horizontalCollision = true;
        assertTrue(sp.onClimbable(), "the collision climb is unchanged");
    }
}
