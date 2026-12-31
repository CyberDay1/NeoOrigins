package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.compat.condition.TargetConditionParser;
import com.cyberday1.neoorigins.config.GameplayConfig;
import com.cyberday1.neoorigins.service.MinionTracker;
import com.cyberday1.neoorigins.service.PetFixtures;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * area_of_effect's ignore_friendly_fire skips all five [friendly_fire] filters, never the caster.
 * Left out, a filter that passes only the caster's own pets skips them as well, and so does an action
 * that only heals.
 */
class AreaOfEffectFriendlyFireTest {

    private MockedStatic<GameplayConfig> config;
    private MockedStatic<MinionTracker> minions;
    private final UUID casterId = UUID.randomUUID();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void rig() {
        config = Mockito.mockStatic(GameplayConfig.class);
        config.when(GameplayConfig::ffProtectOwnedPets).thenReturn(true);
        config.when(GameplayConfig::ffProtectMinions).thenReturn(true);
        config.when(GameplayConfig::ffProtectAnimals).thenReturn(true);
        config.when(GameplayConfig::ffProtectVillagers).thenReturn(true);
        config.when(GameplayConfig::ffProtectIronGolems).thenReturn(true);
        minions = Mockito.mockStatic(MinionTracker.class);
    }

    @AfterEach
    void tearDown() {
        minions.close();
        config.close();
    }

    private ServerPlayer caster(LivingEntity... inRange) {
        ServerPlayer source = mock(ServerPlayer.class);
        ServerLevel level = mock(ServerLevel.class);
        when(source.level()).thenReturn(level);
        when(source.position()).thenReturn(Vec3.ZERO);
        when(source.getBoundingBox()).thenReturn(new AABB(-0.3, 0.0, -0.3, 0.3, 1.8, 0.3));
        when(source.getUUID()).thenReturn(casterId);
        when(level.getEntitiesOfClass(eq(LivingEntity.class), any(AABB.class))).thenReturn(List.of(inRange));
        return source;
    }

    private static <T extends Mob> T near(Class<T> type) {
        T mob = mock(type);
        when(mob.position()).thenReturn(new Vec3(2, 0, 0));
        return mob;
    }

    private List<Mob> protectedMobs() {
        Wolf pet = PetFixtures.wolf(casterId, true);
        Mob minion = near(net.minecraft.world.entity.monster.zombie.Zombie.class);
        minions.when(() -> MinionTracker.isTrackedMinionOf(minion, casterId)).thenReturn(true);
        return List.of(pet, minion, near(Cow.class), near(Villager.class), near(IronGolem.class));
    }

    private static EntityAction ignite(String extra) {
        return ActionParser.parse(JsonParser.parseString("""
            { "type": "neoorigins:area_of_effect", "radius": 8, "include_source": false%s,
              "entity_action": { "type": "neoorigins:set_on_fire", "ticks": 40 } }
            """.formatted(extra)).getAsJsonObject(), "test:aoe");
    }

    @Test
    void theGameplayFiltersSpareEveryCategoryByDefault() {
        var mobs = protectedMobs();
        ignite("").execute(caster(mobs.toArray(LivingEntity[]::new)));
        for (Mob mob : mobs) verify(mob, never()).setRemainingFireTicks(anyInt());
    }

    @Test
    void ignoreFriendlyFireHitsEveryCategory() {
        var mobs = protectedMobs();
        ignite(", \"ignore_friendly_fire\": true").execute(caster(mobs.toArray(LivingEntity[]::new)));
        for (Mob mob : mobs) verify(mob).setRemainingFireTicks(40);
    }

    /** protect_owned_pets used to check TamableAnimal only, so your horses took your AoE. */
    @Test
    void theOwnedPetsFilterSparesEveryPetTheCasterOwns() {
        config.when(GameplayConfig::ffProtectAnimals).thenReturn(false);
        config.when(GameplayConfig::ffProtectMinions).thenReturn(false);
        List<Mob> mine = List.of(PetFixtures.horse(casterId, true), PetFixtures.moddedPet(casterId),
            PetFixtures.tameMobPet(casterId), PetFixtures.wolf(casterId, true));
        List<Mob> notMine = List.of(PetFixtures.horse(UUID.randomUUID(), true), PetFixtures.horse(null, false),
            PetFixtures.wolf(casterId, false));
        var all = new java.util.ArrayList<LivingEntity>(mine);
        all.addAll(notMine);
        ignite("").execute(caster(all.toArray(LivingEntity[]::new)));
        for (Mob pet : mine) verify(pet, never()).setRemainingFireTicks(anyInt());
        for (Mob mob : notMine) verify(mob).setRemainingFireTicks(40);
    }

    @Test
    void ignoreFriendlyFireStillSparesTheCaster() {
        ServerPlayer source = caster();
        when(source.level().getEntitiesOfClass(eq(LivingEntity.class), any(AABB.class)))
            .thenReturn(List.<LivingEntity>of(source));
        ignite(", \"ignore_friendly_fire\": true").execute(source);
        verify(source, never()).setRemainingFireTicks(anyInt());
    }
    // ---- a filter that passes only the caster's pets ----

    private static EntityAction parse(String json) {
        return ActionParser.parse(JsonParser.parseString(json).getAsJsonObject(), "test:aoe");
    }

    /** Apoli bientity set_on_fire over the caster's horse and wolf, beside mobs that are not theirs. */
    private void apoliIgnite(String condition, String extra, List<Mob> mine, List<Mob> others) {
        var all = new java.util.ArrayList<LivingEntity>(mine);
        all.addAll(others);
        parse("""
            { "type": "origins:area_of_effect", "radius": 8%s,
              "bientity_condition": %s,
              "bientity_action": { "type": "origins:target_action",
                "action": { "type": "origins:set_on_fire", "ticks": 40 } } }
            """.formatted(extra, condition)).execute(caster(all.toArray(LivingEntity[]::new)));
    }

    private List<Mob> myHorseAndWolf() {
        return List.of(PetFixtures.horse(casterId, true), PetFixtures.wolf(casterId, true));
    }

    private List<Mob> strangers() {
        return List.of(PetFixtures.horse(UUID.randomUUID(), true), PetFixtures.wolf(UUID.randomUUID(), true),
            near(Cow.class), near(Villager.class));
    }

    /** Every filter is on, protect_animals included, and the pack never writes ignore_friendly_fire. */
    @Test
    void anApoliOwnerActionReachesTheCastersOwnHorseAndWolf() {
        var mine = myHorseAndWolf();
        var others = strangers();
        apoliIgnite("{ \"type\": \"origins:owner\" }", "", mine, others);
        for (Mob pet : mine) verify(pet).setRemainingFireTicks(40);
        for (Mob mob : others) verify(mob, never()).setRemainingFireTicks(anyInt());
    }

    @Test
    void anAndWithOwnerInItReachesThemToo() {
        var mine = myHorseAndWolf();
        apoliIgnite("""
            { "type": "apoli:and", "conditions": [
              { "type": "origins:target_condition", "condition": { "type": "origins:living" } },
              { "type": "apoli:owner" } ] }""", "", mine, strangers());
        for (Mob pet : mine) verify(pet).setRemainingFireTicks(40);
    }

    @Test
    void anEntityConditionOwnerReachesThemToo() {
        var mine = myHorseAndWolf();
        var all = new java.util.ArrayList<LivingEntity>(mine);
        all.addAll(strangers());
        parse("""
            { "type": "neoorigins:area_of_effect", "radius": 8, "include_source": false,
              "entity_condition": { "type": "neoorigins:owner" },
              "entity_action": { "type": "neoorigins:set_on_fire", "ticks": 40 } }
            """).execute(caster(all.toArray(LivingEntity[]::new)));
        for (Mob pet : mine) verify(pet).setRemainingFireTicks(40);
    }

    /** An explicit false is the pack asking for the filters back. */
    @Test
    void anExplicitFalseKeepsTheFiltersOnForAnOwnerFilter() {
        var mine = myHorseAndWolf();
        apoliIgnite("{ \"type\": \"origins:owner\" }", ", \"ignore_friendly_fire\": false", mine, strangers());
        for (Mob pet : mine) verify(pet, never()).setRemainingFireTicks(anyInt());
    }

    /** not owner passes strangers' mobs; the filters still spare what they protect. */
    @Test
    void notOwnerStillSkipsOwnPetsAndKeepsTheFilters() {
        var mine = myHorseAndWolf();
        Mob strangersHorse = PetFixtures.horse(UUID.randomUUID(), true);
        Mob villager = near(Villager.class);
        apoliIgnite("{ \"type\": \"origins:not\", \"condition\": { \"type\": \"origins:owner\" } }",
            "", mine, List.of(strangersHorse, villager));
        for (Mob pet : mine) verify(pet, never()).setRemainingFireTicks(anyInt());
        verify(villager, never()).setRemainingFireTicks(anyInt());
        config.when(GameplayConfig::ffProtectAnimals).thenReturn(false);
        apoliIgnite("{ \"type\": \"origins:owner\", \"inverted\": true }", "", mine, List.of(strangersHorse));
        for (Mob pet : mine) verify(pet, never()).setRemainingFireTicks(anyInt());
        verify(strangersHorse).setRemainingFireTicks(40);
    }

    /** owner OR living passes your pets through owner, but passes mobs that are not yours as well. */
    @Test
    void anOrWithOwnerInItKeepsTheFilters() {
        config.when(GameplayConfig::ffProtectAnimals).thenReturn(false);
        var mine = myHorseAndWolf();
        Mob strangersHorse = PetFixtures.horse(UUID.randomUUID(), true);
        apoliIgnite("""
            { "type": "origins:or", "conditions": [
              { "type": "origins:owner" },
              { "type": "origins:target_condition", "condition": { "type": "origins:living" } } ] }""",
            "", mine, List.of(strangersHorse));
        for (Mob pet : mine) verify(pet, never()).setRemainingFireTicks(anyInt());
        verify(strangersHorse).setRemainingFireTicks(40);
    }

    private static boolean selectsPets(String json) {
        return TargetConditionParser.selectsOnlyActorsPets(JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void onlyFiltersThatPassNothingButPetsCount() {
        assertTrue(selectsPets("{\"type\":\"owner\"}"));
        assertTrue(selectsPets("{\"type\":\"apoli:owner\"}"));
        assertTrue(selectsPets("{\"type\":\"origins:target_condition\",\"condition\":{\"type\":\"origins:owner\"}}"));
        assertTrue(selectsPets("{\"type\":\"origins:and\",\"conditions\":[{\"type\":\"origins:and\","
            + "\"conditions\":[{\"type\":\"origins:owner\"}]},{\"type\":\"origins:can_see\"}]}"));
        assertFalse(selectsPets("{\"type\":\"origins:owner\",\"inverted\":true}"));
        assertFalse(selectsPets("{\"type\":\"origins:and\",\"inverted\":true,\"conditions\":[{\"type\":\"origins:owner\"}]}"));
        assertFalse(selectsPets("{\"type\":\"origins:and\",\"conditions\":[{\"type\":\"origins:owner\",\"inverted\":true}]}"));
        assertFalse(selectsPets("{\"type\":\"origins:and\"}"));
        assertFalse(selectsPets("{\"type\":\"origins:or\",\"conditions\":[{\"type\":\"origins:owner\"}]}"));
        assertFalse(selectsPets("{\"type\":\"origins:not\",\"condition\":{\"type\":\"origins:owner\"}}"));
        assertFalse(selectsPets("{\"type\":\"origins:can_see\"}"));
    }

    // ---- an action that only heals ----

    /** Deano's Rejuvenating Paralysis: and, then area_of_effect, then target_action, then the given action. */
    private static void deano(String extra, String action, ServerPlayer source) {
        parse("""
            { "type": "origins:and", "actions": [
              { "type": "origins:area_of_effect", "radius": 5%s,
                "bientity_action": { "type": "origins:target_action", "action": %s } } ] }
            """.formatted(extra, action)).execute(source);
    }

    private static final String HEAL = "{ \"type\": \"origins:heal\", \"amount\": 12 }";

    @Test
    void aPureHealReachesEveryProtectedMobButNotTheCaster() {
        var mobs = protectedMobs();
        ServerPlayer source = caster();
        var inRange = new java.util.ArrayList<LivingEntity>(mobs);
        inRange.add(source);
        when(source.level().getEntitiesOfClass(eq(LivingEntity.class), any(AABB.class))).thenReturn(inRange);
        deano("", HEAL, source);
        for (Mob mob : mobs) verify(mob).heal(12.0F);
        verify(source, never()).heal(anyFloat());
    }

    @Test
    void aHealWithAnythingElseOrAnExplicitFalseStaysFiltered() {
        var mobs = protectedMobs();
        var inRange = mobs.toArray(LivingEntity[]::new);
        deano(", \"ignore_friendly_fire\": false", HEAL, caster(inRange));
        deano("", "[" + HEAL + ", { \"type\": \"origins:damage\", \"amount\": 1 }]", caster(inRange));
        deano("", "{ \"type\": \"origins:damage\", \"amount\": 1 }", caster(inRange));
        for (Mob mob : mobs) {
            verify(mob, never()).heal(anyFloat());
            verify(mob, never()).hurtServer(any(), any(), anyFloat());
        }
    }

    private static boolean onlyHeals(String json, boolean bientity) {
        return ActionParser.onlyHeals(JsonParser.parseString(json), bientity);
    }

    @Test
    void onlyHealsOfAPositiveAmountCount() {
        assertTrue(onlyHeals("{\"type\":\"heal\"}", false), "the amount defaults to 1");
        assertTrue(onlyHeals("{\"type\":\"neoorigins:and\",\"actions\":[" + HEAL + ",[" + HEAL + "]]}", false));
        assertTrue(onlyHeals("[{\"type\":\"apoli:and\",\"actions\":[{\"type\":\"apace:target_action\",\"action\":["
            + HEAL + "]}]}]", true));

        assertFalse(onlyHeals("{\"type\":\"origins:heal\",\"amount\":0}", false));
        assertFalse(onlyHeals("{\"type\":\"origins:heal\",\"amount\":-4}", false));
        assertFalse(onlyHeals("{\"type\":\"origins:heal\",\"amount\":\"lots\"}", false));
        assertFalse(onlyHeals("[]", false));
        assertFalse(onlyHeals("{\"type\":\"origins:and\"}", false));
        for (String other : List.of("damage", "apply_effect", "execute_command", "made_up", "nothing", "chance")) {
            assertFalse(onlyHeals("[" + HEAL + ",{\"type\":\"origins:" + other + "\"}]", false), other);
        }
        assertFalse(onlyHeals(HEAL, true), "in the bientity form a bare heal is the caster's");
        assertFalse(onlyHeals("{\"type\":\"origins:actor_action\",\"action\":" + HEAL + "}", true));
    }
}
