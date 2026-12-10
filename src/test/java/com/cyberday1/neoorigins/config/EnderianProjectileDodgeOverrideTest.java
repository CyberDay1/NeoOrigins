package com.cyberday1.neoorigins.config;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.event.CombatPowerEvents;
import com.cyberday1.neoorigins.power.builtin.ProjectileImmunityPower;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Enderian's Void Step ({@code enderian_projectile_dodge}) has a
 * {@code power_overrides.toml} table, so a server can lower, keep without the
 * teleport, or switch off the projectile dodge. The defaults match the JSON.
 */
class EnderianProjectileDodgeOverrideTest {

    private static final String POWER = "neoorigins:enderian_projectile_dodge";
    private static final Identifier ORIGIN_LAYER = Identifier.fromNamespaceAndPath("neoorigins", "origin");
    private static final Identifier ENDERIAN = Identifier.fromNamespaceAndPath("neoorigins", "enderian");

    private final Map<String, ModConfigSpec.ConfigValue<?>> swapped = new HashMap<>();

    @BeforeAll
    static void load() {
        RealDatapack.load();
    }

    @AfterEach
    void restore() {
        boolean changed = !swapped.isEmpty();
        swapped.forEach((field, cv) -> PowerOverridesConfig.POWER_OVERRIDES.get(POWER).put(field, cv));
        swapped.clear();
        if (changed) RealDatapack.restoreShipped();
    }

    @Test
    void defaultsMatchTheShippedPower() {
        Map<String, ModConfigSpec.ConfigValue<?>> fields = fields();
        assertEquals(0.5, ((Number) fields.get("chance").getDefault()).doubleValue(), 0);
        assertEquals(true, fields.get("teleport").getDefault());
        assertEquals(16, fields.get("teleport_range").getDefault());
        var cfg = loaded();
        assertEquals(0.5f, cfg.chance(), 0f);
        assertTrue(cfg.teleport());
        assertEquals(16, cfg.teleportRange());
    }

    @Test
    void chanceZeroNeverDodges() {
        override("chance", 0.0);
        assertEquals(0f, loaded().chance(), 0f);
        ServerPlayer sp = enderian();
        for (int i = 0; i < 64; i++) {
            assertFalse(hit(sp).isCanceled(), "a projectile was dodged at chance 0");
        }
    }

    @Test
    void teleportFalseDodgesWithoutMovingThePlayer() {
        override("chance", 1.0);
        override("teleport", false);
        assertFalse(loaded().teleport());
        ServerPlayer sp = enderian();
        assertTrue(hit(sp).isCanceled(), "the dodge should still cancel the hit");
        Mockito.verifyNoInteractions(sp.connection);
    }

    @Test
    void teleportTrueStillTeleportsOnADodge() {
        override("chance", 1.0);
        ServerPlayer sp = enderian();
        assertTrue(hit(sp).isCanceled());
        Mockito.verify(sp.connection, Mockito.atLeastOnce())
            .teleport(Mockito.any(), Mockito.<Set<Relative>>any());
    }

    @Test
    void teleportRangeReachesThePower() {
        override("teleport_range", 4);
        assertEquals(4, loaded().teleportRange());
    }

    private static Map<String, ModConfigSpec.ConfigValue<?>> fields() {
        Map<String, ModConfigSpec.ConfigValue<?>> fields = PowerOverridesConfig.POWER_OVERRIDES.get(POWER);
        assertNotNull(fields, POWER + " has no power_overrides table");
        return fields;
    }

    private void override(String field, Object value) {
        Map<String, ModConfigSpec.ConfigValue<?>> fields = fields();
        ModConfigSpec.ConfigValue<?> shipped = fields.get(field);
        assertNotNull(shipped, POWER + " has no override field " + field);
        swapped.putIfAbsent(field, shipped);
        @SuppressWarnings("unchecked")
        ModConfigSpec.ConfigValue<Object> cv = Mockito.mock(ModConfigSpec.ConfigValue.class);
        Object def = shipped.getDefault();
        Mockito.when(cv.get()).thenReturn(value);
        Mockito.when(cv.getDefault()).thenReturn(def);
        fields.put(field, cv);
        RealDatapack.restoreShipped();
    }

    private static ProjectileImmunityPower.Config loaded() {
        PowerHolder<?> holder = PowerDataManager.INSTANCE.getPower(Identifier.parse(POWER));
        assertNotNull(holder, POWER + " did not load");
        return (ProjectileImmunityPower.Config) holder.config();
    }

    /**
     * A real player holding the Enderian origin, with a mocked connection to record
     * teleports. randomTeleport only moves the player onto loaded ground in
     * {@code entities_can_teleport_to} with room to stand, so the level reports all three.
     */
    private static ServerPlayer enderian() {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        sp.connection = Mockito.mock(ServerGamePacketListenerImpl.class);
        var level = sp.level();
        Mockito.when(level.hasChunkAt(Mockito.any(BlockPos.class))).thenReturn(true);
        BlockState ground = Mockito.mock(BlockState.class);
        Mockito.when(ground.is(Mockito.<TagKey<Block>>any())).thenReturn(true);
        Mockito.when(level.getBlockState(Mockito.any(BlockPos.class))).thenReturn(ground);
        Mockito.when(level.noCollision(Mockito.anyDouble(), Mockito.anyDouble(), Mockito.any(AABB.class))).thenReturn(true);
        Mockito.when(level.getMinY()).thenReturn(-64);
        sp.getData(OriginAttachments.originData()).setOrigin(ORIGIN_LAYER, ENDERIAN);
        return sp;
    }

    /** Fires one arrow impact on {@code sp} through the real handler. */
    private static ProjectileImpactEvent hit(ServerPlayer sp) {
        Arrow arrow = Mockito.mock(Arrow.class);
        Mockito.doReturn(EntityTypes.ARROW).when(arrow).getType();
        var event = new ProjectileImpactEvent(arrow, new EntityHitResult(sp));
        CombatPowerEvents.onProjectileImpact(event);
        return event;
    }
}
