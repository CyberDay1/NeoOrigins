package com.cyberday1.neoorigins.compat.action;

import com.cyberday1.neoorigins.config.GameplayConfig;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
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

import static com.cyberday1.neoorigins.service.PetFixtures.cow;
import static com.cyberday1.neoorigins.service.PetFixtures.horse;
import static com.cyberday1.neoorigins.service.PetFixtures.moddedPet;
import static com.cyberday1.neoorigins.service.PetFixtures.tameMobPet;
import static com.cyberday1.neoorigins.service.PetFixtures.wolf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * area_of_effect filtered by Apoli's bientity owner. An unknown bientity verb
 * skips the whole fan-out, so before owner existed these hit nothing at all.
 */
class AreaOfEffectOwnerTest {

    private MockedStatic<GameplayConfig> config;
    private final UUID me = UUID.randomUUID();
    private final UUID stranger = UUID.randomUUID();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void rig() {
        // Every [friendly_fire] filter reads false, so the bientity filter alone decides.
        config = Mockito.mockStatic(GameplayConfig.class);
    }

    @AfterEach
    void tearDown() {
        config.close();
    }

    private ServerPlayer caster(List<? extends LivingEntity> inRange) {
        ServerPlayer source = mock(ServerPlayer.class);
        ServerLevel level = mock(ServerLevel.class);
        when(source.level()).thenReturn(level);
        when(source.position()).thenReturn(Vec3.ZERO);
        when(source.getBoundingBox()).thenReturn(new AABB(-0.3, 0.0, -0.3, 0.3, 1.8, 0.3));
        when(source.getUUID()).thenReturn(me);
        when(level.getEntitiesOfClass(eq(LivingEntity.class), any(AABB.class)))
            .thenReturn(List.copyOf(inRange));
        return source;
    }

    private List<Mob> myPets() {
        return List.of(wolf(me, true), horse(me, true), moddedPet(me), tameMobPet(me));
    }

    private List<Mob> notMine() {
        return List.of(wolf(stranger, true), horse(stranger, true), horse(null, false), cow());
    }

    private static EntityAction parse(String json) {
        return ActionParser.parse(JsonParser.parseString(json).getAsJsonObject(), "test:aoe");
    }

    @Test
    void apoliShapedOwnerAuraHealsOnlyOwnPets() {
        var mine = myPets();
        var others = notMine();
        var all = new java.util.ArrayList<Mob>(mine);
        all.addAll(others);
        parse("""
            { "type": "origins:area_of_effect", "radius": 8, "ignore_friendly_fire": true,
              "bientity_condition": { "type": "origins:owner" },
              "bientity_action": { "type": "origins:target_action",
                "action": { "type": "origins:heal", "amount": 2 } } }
            """).execute(caster(all));
        for (Mob pet : mine) verify(pet).heal(2.0F);
        for (Mob mob : others) verify(mob, never()).heal(anyFloat());
    }

    /** Medieval Origins Revival's divine_smite filter: everything except your own pets. */
    @Test
    void medievalOriginsInvertedOwnerSparesOwnPets() {
        var mine = myPets();
        var others = notMine();
        var all = new java.util.ArrayList<Mob>(mine);
        all.addAll(others);
        parse("""
            { "type": "origins:area_of_effect", "radius": 3, "shape": "sphere",
              "bientity_condition": { "type": "origins:and", "conditions": [
                { "type": "origins:target_condition", "condition": { "type": "origins:living" } },
                { "type": "origins:owner", "inverted": true } ] },
              "bientity_action": { "type": "origins:target_action",
                "action": { "type": "origins:heal", "amount": 2 } } }
            """).execute(caster(all));
        for (Mob pet : mine) verify(pet, never()).heal(anyFloat());
        for (Mob mob : others) verify(mob).heal(2.0F);
    }

    @Test
    void nativeEntityActionFormTakesTheOwnerFilterToo() {
        var mine = myPets();
        var others = notMine();
        var all = new java.util.ArrayList<Mob>(mine);
        all.addAll(others);
        parse("""
            { "type": "neoorigins:area_of_effect", "radius": 8, "include_source": false,
              "ignore_friendly_fire": true,
              "bientity_condition": { "type": "neoorigins:owner" },
              "entity_action": { "type": "neoorigins:heal", "amount": 2 } }
            """).execute(caster(all));
        for (Mob pet : mine) verify(pet).heal(2.0F);
        for (Mob mob : others) verify(mob, never()).heal(anyFloat());
    }
}
