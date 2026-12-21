package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.api.mob_origin.SpawnRules;
import com.cyberday1.neoorigins.screen.creator.model.OriginDraft;
import com.cyberday1.neoorigins.screen.mobcreator.model.MobOriginDraft;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntitySpawnReason;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CreatorExportTest {
    @BeforeAll
    static void setup() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void everySpawnReasonAndBothEggNamesSurviveTheCreatorAndCodec() {
        var draft = new MobOriginDraft();
        draft.targetEntityType = "minecraft:zombie";
        draft.spawnRulesEnabled = true;
        for (var reason : EntitySpawnReason.values()) {
            draft.spawnReasons.add(reason.name().toLowerCase(Locale.ROOT));
        }
        assertTrue(MobCreatorValidator.validate(draft).ok());
        var json = MobCustomPackSerializer.mobOriginJson(draft).get("spawn_rules");
        assertEquals(Set.of(EntitySpawnReason.values()), SpawnRules.CODEC.parse(JsonOps.INSTANCE, json)
            .getOrThrow().spawnReasons());
        for (String egg : Set.of("spawn_egg", "spawn_item_use")) {
            draft.spawnReasons.clear();
            draft.spawnReasons.add(egg);
            var rules = MobCustomPackSerializer.mobOriginJson(draft).get("spawn_rules");
            assertEquals(Set.of(EntitySpawnReason.SPAWN_ITEM_USE),
                SpawnRules.CODEC.parse(JsonOps.INSTANCE, rules).getOrThrow().spawnReasons());
        }
        draft.spawnReasons.add("unknown_reason");
        assertFalse(MobCreatorValidator.validate(draft).ok());
    }

    @Test
    void mobTargetIsUnambiguousAndAcceptsTheTagPickerPrefix() {
        var draft = new MobOriginDraft();
        assertFalse(MobCreatorValidator.validate(draft).ok());
        draft.targetEntityTag = "#minecraft:undead";
        assertTrue(MobCreatorValidator.validate(draft).ok());
        assertEquals("minecraft:undead", MobCustomPackSerializer.mobOriginJson(draft)
            .getAsJsonObject("target").get("entity_tag").getAsString());
        draft.targetEntityType = "minecraft:zombie";
        assertFalse(MobCreatorValidator.validate(draft).ok());
    }

    @Test
    void duplicatePowerFilesAreCaughtBeforeWritingIncludingTierOnlyDefinitions() {
        var power = new OriginDraft.PowerDraft(Identifier.parse("example:same"), "neoorigins:persistent_effect");
        var other = new OriginDraft.PowerDraft(Identifier.parse("different:same"), "neoorigins:mob_behavior");
        var player = new OriginDraft();
        player.idPath = "example";
        player.powers.add(power);
        player.tierPowers.add(other);
        assertTrue(CreatorValidator.validate(null, player).message().contains("same.json"));
        var mob = new MobOriginDraft();
        mob.targetEntityType = "minecraft:zombie";
        mob.powers.add(power);
        mob.powers.add(other);
        assertTrue(MobCreatorValidator.validate(mob).message().contains("same.json"));
    }
}
