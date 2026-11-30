package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.rig.BlockEditLevel;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.service.BlockPlacementGuard;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Webbing ran its cobweb through target_action, so the guard checked the struck
 * player's build rights. The caster's rights count, on every retargeting path.
 */
// hub: neoorigins/block-placement-guard.md
class TargetActionBuildRightsTest {

    private static final BlockPos AT_TARGET = new BlockPos(5, 64, 5);
    /** Shipped Webbing's target_action with vanilla cobweb: unit tests register no mod blocks. */
    private static final String WEBBING = "{\"type\":\"neoorigins:target_action\",\"action\":{"
        + "\"type\":\"neoorigins:block_action_at\",\"block_action\":{"
        + "\"type\":\"neoorigins:set_block\",\"block\":\"minecraft:cobweb\",\"keep\":true}}}";

    private static boolean loadedAdmin;
    private static boolean priorRespect;

    private BlockEditLevel world;
    private final List<BlockEvent.EntityPlaceEvent> places = new ArrayList<>();
    /** Players a stand-in claim mod refuses. */
    private final Set<Entity> unclaimed = new HashSet<>();
    private final Consumer<BlockEvent.EntityPlaceEvent> claimMod = e -> {
        places.add(e);
        if (unclaimed.contains(e.getEntity())) e.setCanceled(true);
    };

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        priorRespect = AdminConfig.RESPECT_BUILD_PROTECTION.get();
        AdminConfig.RESPECT_BUILD_PROTECTION.set(true);
    }

    @AfterAll
    static void restore() {
        AdminConfig.RESPECT_BUILD_PROTECTION.set(priorRespect);
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
    }

    @BeforeEach
    void hook() {
        world = new BlockEditLevel();
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, BlockEvent.EntityPlaceEvent.class, claimMod);
    }

    @AfterEach
    void unhook() {
        NeoForge.EVENT_BUS.unregister(claimMod);
    }

    private ServerPlayer player(boolean mayBuild, BlockPos at) {
        ServerPlayer sp = world.player(mayBuild);
        Mockito.when(sp.blockPosition()).thenReturn(at);
        Mockito.when(sp.getUUID()).thenReturn(UUID.randomUUID());
        return sp;
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private void hit(String action, ServerPlayer caster, LivingEntity target) {
        BiEntityActionParser.parse(json(action), "test").execute(caster, target);
    }

    @Test
    void aCasterWithoutBuildRightsCannotWebATargetWhoHasThem() {
        hit(WEBBING, player(false, BlockPos.ZERO), player(true, AT_TARGET));
        assertEquals(0, world.writes);
        assertTrue(places.isEmpty());
    }

    @Test
    void aCasterWithBuildRightsWebsATargetWhoHasNone() {
        ServerPlayer caster = player(true, BlockPos.ZERO);
        hit(WEBBING, caster, player(false, AT_TARGET));
        assertSame(Blocks.COBWEB, world.at(AT_TARGET).getBlock());
        assertEquals(1, places.size());
        assertSame(caster, places.get(0).getEntity(), "the claim event must carry the caster");
    }

    @Test
    void aClaimThatRefusesTheCasterKeepsTheWebOut() {
        ServerPlayer caster = player(true, BlockPos.ZERO);
        ServerPlayer target = player(true, AT_TARGET);
        unclaimed.add(caster);
        hit(WEBBING, caster, target);
        assertTrue(world.at(AT_TARGET).isAir());

        unclaimed.clear();
        unclaimed.add(target);
        hit(WEBBING, caster, target);
        assertSame(Blocks.COBWEB, world.at(AT_TARGET).getBlock(), "only the caster's claim access counts");
    }

    @Test
    void theApoliTargetActionFormChecksTheCaster() {
        String apoli = WEBBING.replace("neoorigins:target_action", "origins:target_action");
        hit(apoli, player(false, BlockPos.ZERO), player(true, AT_TARGET));
        assertEquals(0, world.writes);
        hit(apoli, player(true, BlockPos.ZERO), player(false, AT_TARGET));
        assertSame(Blocks.COBWEB, world.at(AT_TARGET).getBlock());
    }

    @Test
    void anAreaOfEffectRunOnEachPlayerChecksTheCaster() {
        // A player-only verb in the entity fan-out runs as each player in range.
        EntityAction web = ActionParser.parse(json("{\"type\":\"neoorigins:area_of_effect\",\"radius\":4,"
            + "\"include_source\":false,\"entity_action\":{\"type\":\"neoorigins:block_action_at\","
            + "\"block_action\":{\"type\":\"neoorigins:set_block\",\"block\":\"minecraft:cobweb\"}}}"), "test");
        Vec3 centre = Vec3.atCenterOf(BlockPos.ZERO);
        for (boolean casterMayBuild : new boolean[] {false, true}) {
            ServerPlayer caster = player(casterMayBuild, BlockPos.ZERO);
            ServerPlayer target = player(!casterMayBuild, AT_TARGET);
            Mockito.when(caster.position()).thenReturn(centre);
            Mockito.when(target.position()).thenReturn(centre);
            Mockito.when(caster.getBoundingBox()).thenReturn(new AABB(BlockPos.ZERO));
            Mockito.when(world.level.getEntitiesOfClass(Mockito.eq(LivingEntity.class), Mockito.any(AABB.class)))
                .thenReturn(List.of(target));
            web.execute(caster);
            assertEquals(casterMayBuild, world.at(AT_TARGET).is(Blocks.COBWEB),
                casterMayBuild ? "a caster who may build was refused" : "the target's rights were used");
        }
    }

    @Test
    void aTargetedExplosionIsTheCastersButGoesOffAtTheTarget() {
        // Stand-in claim mod: on Detonate it empties the block list of a source it refuses.
        ServerPlayer caster = player(true, BlockPos.ZERO);
        ServerPlayer target = player(true, AT_TARGET);
        Vec3 at = Vec3.atCenterOf(AT_TARGET);
        Mockito.when(target.getX()).thenReturn(at.x);
        Mockito.when(target.getY()).thenReturn(at.y);
        Mockito.when(target.getZ()).thenReturn(at.z);
        List<Entity> sources = new ArrayList<>();
        List<Vec3> centres = new ArrayList<>();
        List<BlockPos> blast = new ArrayList<>();
        Mockito.doAnswer(inv -> {
            Entity source = inv.getArgument(0);
            sources.add(source);
            centres.add(new Vec3(inv.<Double>getArgument(1), inv.getArgument(2), inv.getArgument(3)));
            blast.clear();
            blast.add(AT_TARGET);
            if (unclaimed.contains(source)) blast.clear();
            return null;
        }).when(world.level).explode(Mockito.any(), Mockito.anyDouble(), Mockito.anyDouble(), Mockito.anyDouble(),
            Mockito.anyFloat(), Mockito.anyBoolean(), Mockito.any(Level.ExplosionInteraction.class));
        String boom = "{\"type\":\"neoorigins:target_action\",\"action\":{"
            + "\"type\":\"neoorigins:explode\",\"destruction_type\":\"break\"}}";

        unclaimed.add(caster);
        hit(boom, caster, target);
        assertTrue(blast.isEmpty(), "a claim that refuses the caster must block the blast");

        unclaimed.clear();
        unclaimed.add(target);
        hit(boom, caster, target);
        assertEquals(List.of(AT_TARGET), blast, "only the caster's claim access counts");

        assertEquals(List.of(caster, caster), sources);
        assertEquals(List.of(at, at), centres, "the blast goes off at the target");
    }

    @Test
    void passengerActionChecksTheHolder() {
        ServerPlayer passenger = player(true, AT_TARGET);
        ServerPlayer holder = player(false, BlockPos.ZERO);
        Mockito.when(holder.getPassengers()).thenReturn(com.google.common.collect.ImmutableList.of(passenger));
        ActionParser.parse(json("{\"type\":\"neoorigins:passenger_action\",\"action\":{"
            + "\"type\":\"neoorigins:block_action_at\",\"block_action\":{"
            + "\"type\":\"neoorigins:set_block\",\"block\":\"minecraft:cobweb\"}}}"), "test").execute(holder);
        assertEquals(0, world.writes);
    }

    @Test
    void ridingActionChecksTheHolder() {
        ServerPlayer vehicle = player(true, AT_TARGET);
        ServerPlayer holder = player(false, BlockPos.ZERO);
        Mockito.when(holder.getVehicle()).thenReturn(vehicle);
        ActionParser.parse(json("{\"type\":\"neoorigins:riding_action\",\"action\":{"
            + "\"type\":\"neoorigins:block_action_at\",\"block_action\":{"
            + "\"type\":\"neoorigins:set_block\",\"block\":\"minecraft:cobweb\"}}}"), "test").execute(holder);
        assertEquals(0, world.writes);
    }

    @Test
    void invertChecksTheCaster() {
        // invert swaps the pair, so its actor_action runs as the target.
        String inverted = "{\"type\":\"origins:invert\",\"action\":{\"type\":\"origins:actor_action\",\"action\":{"
            + "\"type\":\"neoorigins:block_action_at\",\"block_action\":{"
            + "\"type\":\"neoorigins:set_block\",\"block\":\"minecraft:cobweb\"}}}}";
        hit(inverted, player(false, BlockPos.ZERO), player(true, AT_TARGET));
        assertEquals(0, world.writes);
        hit(inverted, player(true, BlockPos.ZERO), player(false, AT_TARGET));
        assertSame(Blocks.COBWEB, world.at(AT_TARGET).getBlock());
    }

    /** #162: the mob form of block_action_at webs the mob, on the caster's build rights. */
    @Test
    void aMobTargetIsWebbedOnTheCastersRights() {
        LivingEntity mob = Mockito.mock(LivingEntity.class);
        Mockito.when(mob.blockPosition()).thenReturn(AT_TARGET);
        Mockito.when(mob.level()).thenReturn(world.level);
        hit(WEBBING, player(false, BlockPos.ZERO), mob);
        assertEquals(0, world.writes);

        ServerPlayer caster = player(true, BlockPos.ZERO);
        hit(WEBBING, caster, mob);
        assertSame(Blocks.COBWEB, world.at(AT_TARGET).getBlock());
        assertEquals(1, places.size());
        assertSame(caster, places.get(0).getEntity(), "the claim event must carry the caster");
    }

    @Test
    void anotherPlayersPowerFiredMidActionChecksItsOwnHolder() {
        ServerPlayer caster = player(false, BlockPos.ZERO);
        ServerPlayer struck = player(true, AT_TARGET);
        EntityAction set = ActionParser.parse(json(
            "{\"type\":\"neoorigins:set_block\",\"block\":\"minecraft:cobweb\"}"), "test");
        var token = EventPowerIndex.register(struck, EventPowerIndex.Event.HIT_TAKEN, (sp, ctx) -> set.execute(sp));
        try {
            BlockPlacementGuard.onBehalfOf(caster,
                () -> EventPowerIndex.dispatch(struck, EventPowerIndex.Event.HIT_TAKEN, null));
        } finally {
            EventPowerIndex.unregister(token);
        }
        assertSame(Blocks.COBWEB, world.at(AT_TARGET).getBlock(), "the struck player's own power used the caster's rights");
    }

    @Test
    void nestedRetargetsKeepTheOutermostHolder() {
        ServerPlayer a = player(true, BlockPos.ZERO);
        ServerPlayer b = player(true, AT_TARGET);
        ServerPlayer c = player(true, AT_TARGET.east());
        List<ServerPlayer> seen = new ArrayList<>();
        BlockPlacementGuard.onBehalfOf(a, () -> BlockPlacementGuard.onBehalfOf(b, () -> seen.add(BlockPlacementGuard.holderOf(c))));
        seen.add(BlockPlacementGuard.holderOf(c));
        assertEquals(List.of(a, c), seen);
    }
}
