package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.event.CombatPowerEvents;
import com.cyberday1.neoorigins.event.DamageCooldownGate;
import com.cyberday1.neoorigins.power.builtin.InvulnerabilityPower;
import com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacyDamageConditionTest {
    private static final Identifier ID = Identifier.parse("test:fox");

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (var item : java.util.List.of(net.minecraft.world.item.Items.NETHERITE_SWORD, net.minecraft.world.item.Items.IRON_SWORD)) {
            if (!item.builtInRegistryHolder().areComponentsBound()) {
                item.builtInRegistryHolder().bindComponents(net.minecraft.core.component.DataComponentMap.builder()
                    .set(net.minecraft.core.component.DataComponents.MAX_STACK_SIZE, 64).build());
            }
        }
        LegacyPowerTypeAliases.bootstrap();
    }

    private static JsonObject json(String s) { return JsonParser.parseString(s).getAsJsonObject(); }

    private static CompatPower.Config compiled(String body) {
        var power = json(body);
        var type = OriginsFormatDetector.normalizePowerType(power);
        assertTrue(OriginsPowerTranslator.translate(ID, power).isEmpty());
        assertTrue(OriginsCompatPowerLoader.isConditionedRouteBType(type, power));
        return OriginsCompatPowerLoader.compileForTest(ID, type, power);
    }

    private static LivingIncomingDamageEvent hit(ServerPlayer player, DamageSource source) {
        var event = mock(LivingIncomingDamageEvent.class);
        when(event.getEntity()).thenReturn(player);
        when(event.getSource()).thenReturn(source);
        when(event.getAmount()).thenReturn(10F);
        return event;
    }

    @Test void nativeImmunityKeepsBothNamesAndExcludesUnrelatedDamage() {
        for (String[] names : new String[][]{{"lightningBolt", "thorigins:foxie_zap"}, {"cactus", "freeze"}}) {
            var power = json("""
                {"type":"origins:invulnerability", "damage_condition":{"type":"origins:or","conditions":[
                  {"type":"origins:name","name":"%s"},{"type":"origins:name","name":"%s"}]}}
                """.formatted(names[0], names[1]));
            var out = OriginsPowerTranslator.translate(ID, power).orElseThrow();
            var cfg = InvulnerabilityPower.Config.CODEC.parse(JsonOps.INSTANCE, out).getOrThrow();
            assertFalse(cfg.matchesAll());
            var source = mock(DamageSource.class);
            when(source.getMsgId()).thenReturn(names[0], names[1], "player");
            assertTrue(cfg.matches(source));
            assertTrue(cfg.matches(source));
            assertFalse(cfg.matches(source));
        }
    }

    @Test void unknownAndEmptyPredicatesNeverGrantImmunity() {
        for (String condition : new String[]{"{}", "null", "{\"type\":\"origins:or\",\"conditions\":[]}",
                "{\"type\":\"origins:unimplemented\",\"inverted\":true}"}) {
            assertThrows(IllegalArgumentException.class,
                () -> compiled("{\"type\":\"origins:invulnerability\",\"damage_condition\":" + condition + "}"));
        }
    }

    @Test void invertedImmunitySkipsItsException() {
        var cfg = compiled("""
            {"type":"origins:invulnerability","damage_condition":
              {"type":"origins:name","name":"hurt_by_water","inverted":true}}
            """);
        var source = mock(DamageSource.class);
        var player = mock(ServerPlayer.class);
        var event = hit(player, source);
        when(source.getMsgId()).thenReturn("hurt_by_water", "player");
        cfg.onIncomingDamage().accept(event);
        verify(event, never()).setCanceled(true);
        cfg.onIncomingDamage().accept(event);
        verify(event).setCanceled(true);
    }

    @Test void invertedShieldFiltersAndActionsOnlyRunOnMatchingHits() {
        var cfg = compiled("""
            {"type":"origins:modify_damage_taken","damage_condition":
              {"type":"origins:or","inverted":true,"conditions":[{"type":"origins:projectile"},
               {"type":"origins:fire"},{"type":"origins:in_tag","tag":"minecraft:bypasses_shield"}]},
             "modifier":{"amount":-0.2,"operation":"multiply_base_additive"},
             "bientity_action":{"type":"origins:target_action","action":{"type":"origins:add_xp","levels":1}}}
            """);
        var player = mock(ServerPlayer.class);
        var source = mock(DamageSource.class);
        var event = hit(player, source);
        for (var tag : java.util.List.of(DamageTypeTags.IS_PROJECTILE, DamageTypeTags.IS_FIRE, DamageTypeTags.BYPASSES_SHIELD)) {
            when(source.is(tag)).thenReturn(true);
            cfg.onIncomingDamage().accept(event);
            when(source.is(tag)).thenReturn(false);
        }
        verify(event, never()).setAmount(anyFloat());
        verify(player, never()).giveExperienceLevels(anyInt());
        cfg.onIncomingDamage().accept(event);
        verify(event).setAmount(8F);
        verify(player).giveExperienceLevels(1);
    }

    @Test void swordWeaknessTestsTheAttackersHandAndExcludesProjectiles() {
        var cfg = compiled("""
            {"type":"origins:modify_damage_taken","damage_condition":{"type":"origins:projectile","inverted":true},
             "bientity_condition":{"type":"origins:actor_condition","condition":{"type":"origins:equipped_item",
               "equipment_slot":"mainhand","item_condition":{"type":"origins:ingredient",
                 "ingredient":{"item":"minecraft:netherite_sword"}}}},
             "modifier":{"amount":0.25,"operation":"multiply_total_multiplicative"}}
            """);
        var actor = mock(LivingEntity.class);
        var source = mock(DamageSource.class);
        when(source.getEntity()).thenReturn(actor);
        var event = hit(mock(ServerPlayer.class), source);
        when(actor.getItemBySlot(EquipmentSlot.MAINHAND)).thenReturn(ItemStack.EMPTY);
        cfg.onIncomingDamage().accept(event);
        when(actor.getItemBySlot(EquipmentSlot.MAINHAND)).thenReturn(new ItemStack(Items.NETHERITE_SWORD));
        when(source.is(DamageTypeTags.IS_PROJECTILE)).thenReturn(true, false);
        cfg.onIncomingDamage().accept(event);
        verify(event, never()).setAmount(anyFloat());
        cfg.onIncomingDamage().accept(event);
        verify(event).setAmount(12.5F);
    }

    @Test void bareAttackerConditionOnlyAsksForAnAttacker() {
        var cfg = compiled("""
            {"type":"origins:modify_damage_taken","damage_condition":{"type":"origins:attacker"},
             "modifier":{"operation":"multiply_base","value":0.5}}
            """);
        var source = mock(DamageSource.class);
        var event = hit(mock(ServerPlayer.class), source);
        cfg.onIncomingDamage().accept(event);
        verify(event, never()).setAmount(anyFloat());
        when(source.getEntity()).thenReturn(mock(LivingEntity.class));
        cfg.onIncomingDamage().accept(event);
        verify(event).setAmount(15F);
    }

    @Test void freezeScalesSpeedAndOutgoingDamageWithTheHoldersTimer() {
        var speed = OriginsPowerTranslator.translate(ID, json("""
            {"type":"origins:modify_attribute","attribute":"minecraft:generic.movement_speed",
             "modifier":{"operation":"multiply_total_additive","resource":"test:timer","amount":0,
                         "modifier":{"operation":"multiply_base_additive","amount":-1.0075}}}
            """)).orElseThrow();
        var config = com.cyberday1.neoorigins.power.builtin.AttributeModifierPower.Config.CODEC
            .parse(JsonOps.INSTANCE, speed).getOrThrow();
        assertEquals("test:timer", config.resource().orElseThrow());
        assertEquals(-0.75, config.resourceScale() * 100, 1e-6);

        var cfg = compiled("""
            {"type":"origins:modify_damage_dealt",
             "modifier":{"operation":"multiply_total_additive","resource":"test:timer","amount":0,
                         "modifier":{"operation":"multiply_base_additive","amount":-1.005}}}
            """);
        assertNull(cfg.onIncomingDamage());
        var player = PlayerLifecycle.realPlayer();
        var event = hit(mock(ServerPlayer.class), mock(DamageSource.class));
        var state = player.getData(CompatAttachments.resourceState());
        state.set("test:timer", 100);
        cfg.onOutgoingDamage().accept(player, event);
        verify(event).setAmount(5F);
        state.set("test:timer", 0);
        cfg.onOutgoingDamage().accept(player, event);
        verify(event).setAmount(10F);
    }

    @Test void rejectedDamageTargetDoesNotGetTheHalfDamagePenalty() {
        var cfg = compiled("""
            {"type":"origins:modify_damage_dealt",
             "modifier":{"operation":"multiply_total_multiplicative","amount":-0.5},
             "bientity_condition":{"type":"origins:target_condition","inverted":true,
                "condition":{"type":"origins:entity_type","entity_type":"minecraft:zombie"}}}
            """);
        var victim = mock(LivingEntity.class);
        doReturn(net.minecraft.world.entity.EntityTypes.ZOMBIE, net.minecraft.world.entity.EntityTypes.COW)
            .when(victim).getType();
        var event = hit(mock(ServerPlayer.class), mock(DamageSource.class));
        when(event.getEntity()).thenReturn(victim);
        var actor = mock(ServerPlayer.class);
        cfg.onOutgoingDamage().accept(actor, event);
        verify(event, never()).setAmount(anyFloat());
        cfg.onOutgoingDamage().accept(actor, event);
        verify(event).setAmount(5F);
    }

    @Test void shieldReadsCurrentResourceAndNestedAmountOnEachHit() {
        var cfg = compiled("""
            {"type":"origins:modify_damage_taken",
             "modifier":{"operation":"multiply_total_additive","resource":"test:shield","amount":0,
                         "modifier":{"operation":"multiply_total_additive","amount":-1.2}}}
            """);
        var player = PlayerLifecycle.realPlayer();
        var event = hit(player, mock(DamageSource.class));
        var state = player.getData(CompatAttachments.resourceState());
        state.set("test:shield", 1);
        cfg.onIncomingDamage().accept(event);
        verify(event).setAmount(8F);
        state.set("test:shield", 2);
        cfg.onIncomingDamage().accept(event);
        verify(event).setAmount(6F);
    }

    @Test void outgoingHitDispatchChecksDamageAndBothEntitiesThenRestoresContext() {
        for (String conjunction : new String[]{"and", "all_of"}) {
            var cfg = CompatCooldownBarTest.compile(ID.toString(), """
                {"type":"origins:action_on_hit",
                 "damage_condition":{"type":"origins:%s","conditions":[
                   {"type":"origins:projectile","inverted":true},{"type":"origins:amount","comparison":">","compare_to":1}]},
                 "bientity_condition":{"type":"origins:%s","conditions":[
                   {"type":"origins:target_condition","condition":{"type":"origins:living"}},
                   {"type":"origins:actor_condition","condition":{"type":"origins:equipped_item",
                     "equipment_slot":"mainhand","item_condition":{"type":"origins:empty"}}}]},
                 "entity_action":{"type":"origins:add_xp","levels":1}}
                """.formatted(conjunction, conjunction));
            var actor = mock(ServerPlayer.class);
            var target = mock(LivingEntity.class);
            var source = mock(DamageSource.class);
            when(source.getEntity()).thenReturn(actor);
            var event = hit(actor, source);
            when(event.getEntity()).thenReturn(target);
            Object outer = new Object();
            Object previous = ActionContextHolder.set(outer);
            try (var cooldown = mockStatic(DamageCooldownGate.class);
                 var powers = mockStatic(ActiveOriginService.class)) {
                powers.when(() -> ActiveOriginService.forEachOfType(eq(actor), eq(CompatPower.class), any()))
                    .thenAnswer(call -> {
                        java.util.function.Consumer<CompatPower.Config> apply = call.getArgument(2);
                        apply.accept(cfg);
                        return null;
                    });
                cfg.onDealDamage().accept(actor, target); // no hit context
                when(target.isAlive()).thenReturn(true);
                when(actor.getItemBySlot(EquipmentSlot.MAINHAND)).thenReturn(ItemStack.EMPTY);
                when(source.is(DamageTypeTags.IS_PROJECTILE)).thenReturn(true, false);
                CombatPowerEvents.onLivingDamage(event);
                when(event.getAmount()).thenReturn(1F);
                CombatPowerEvents.onLivingDamage(event);
                when(event.getAmount()).thenReturn(2F);
                when(target.isAlive()).thenReturn(false);
                CombatPowerEvents.onLivingDamage(event);
                when(target.isAlive()).thenReturn(true);
                when(actor.getItemBySlot(EquipmentSlot.MAINHAND)).thenReturn(new ItemStack(Items.IRON_SWORD));
                CombatPowerEvents.onLivingDamage(event);
                verify(actor, never()).giveExperienceLevels(anyInt());
                when(actor.getItemBySlot(EquipmentSlot.MAINHAND)).thenReturn(ItemStack.EMPTY);
                CombatPowerEvents.onLivingDamage(event);
                verify(actor).giveExperienceLevels(1);
                assertSame(outer, ActionContextHolder.get());
            } finally {
                ActionContextHolder.restore(previous);
            }
        }
    }

    @Test void lightningUnlockDoesNotTriggerOnOtherDamage() {
        var cfg = CompatCooldownBarTest.compile(ID.toString(), """
            {"type":"origins:action_when_damage_taken","damage_condition":{"type":"origins:name","name":"lightningBolt"},
             "entity_action":{"type":"origins:add_xp","levels":1}}
            """);
        var player = mock(ServerPlayer.class);
        var source = mock(DamageSource.class);
        when(source.getMsgId()).thenReturn("fall", "lightningBolt");
        Object previous = ActionContextHolder.set(new EventPowerIndex.HitTakenContext(5F, source));
        try {
            cfg.onHit().accept(player);
            verify(player, never()).giveExperienceLevels(anyInt());
            cfg.onHit().accept(player);
            verify(player).giveExperienceLevels(1);
        } finally {
            ActionContextHolder.restore(previous);
        }
    }

    private static final String[] NATIVE = {"neoorigins:action_when_hit", "neoorigins:modify_damage_taken"};
    private static final String[] IMPORTED = {"origins:action_when_hit", "origins:modify_damage_taken",
        "apoli:action_when_hit", "apoli:modify_damage_taken"};
    private static final String XP = "{\"type\":\"origins:add_xp\",\"levels\":1}";

    private static String side(String role, String action) {
        return "{\"type\":\"origins:" + role + "\",\"action\":" + action + "}";
    }

    /** Run a hit-taken power with this pair action: +1 xp level marks a player, 1 heal marks a mob. */
    private static void takeHit(String type, String action, ServerPlayer holder, LivingEntity attacker) {
        var power = json("{\"type\":\"" + type + "\",\"modifier\":{\"operation\":\"addition\",\"value\":0},"
            + "\"bientity_action\":" + action + "}");
        var cfg = OriginsCompatPowerLoader.compileForTest(ID, OriginsFormatDetector.normalizePowerType(power), power);
        var source = mock(DamageSource.class);
        when(source.getEntity()).thenReturn(attacker);
        Object previous = ActionContextHolder.set(new EventPowerIndex.HitTakenContext(5F, source));
        try {
            if (cfg.onHit() != null) cfg.onHit().accept(holder);
            else cfg.onIncomingDamage().accept(hit(holder, source));
        } finally {
            ActionContextHolder.restore(previous);
        }
    }

    @Test void nativeTargetActionRunsOnWhoeverHitTheHolder() {
        String xp = "{\"type\":\"origins:target_action\",\"action\":{\"type\":\"origins:add_xp\",\"levels\":1}}";
        for (String type : NATIVE) for (String action : new String[]{xp, "[" + xp + "]",
                "{\"type\":\"origins:and\",\"actions\":[" + xp + "]}",
                "{\"type\":\"origins:chance\",\"chance\":2,\"action\":" + xp + "}"}) {
            var holder = mock(ServerPlayer.class);
            var attacker = mock(ServerPlayer.class);
            when(holder.getRandom()).thenReturn(net.minecraft.util.RandomSource.create(0));
            takeHit(type, action, holder, attacker);
            verify(attacker).giveExperienceLevels(1);
            verify(holder, never()).giveExperienceLevels(anyInt());

            var mob = mock(LivingEntity.class);
            when(mob.isAlive()).thenReturn(true);
            takeHit(type, action.replace("\"origins:add_xp\",\"levels\"", "\"origins:heal\",\"amount\""), holder, mob);
            verify(mob).heal(1F);
            verify(holder, never()).heal(anyFloat());
        }
    }

    @Test void nativeActorActionRunsOnTheHolder() {
        for (String type : NATIVE) {
            var holder = mock(ServerPlayer.class);
            var attacker = mock(ServerPlayer.class);
            takeHit(type, "{\"type\":\"origins:actor_action\",\"action\":{\"type\":\"origins:add_xp\",\"levels\":1}}", holder, attacker);
            verify(holder).giveExperienceLevels(1);
            verify(attacker, never()).giveExperienceLevels(anyInt());
        }
    }

    @Test void nativeHitsWithoutAnotherAttackerRunNoPairAction() {
        for (String type : NATIVE) for (boolean self : new boolean[]{false, true}) {
            var holder = mock(ServerPlayer.class);
            takeHit(type, "{\"type\":\"origins:target_action\",\"action\":{\"type\":\"origins:add_xp\",\"levels\":1}}",
                holder, self ? holder : null);
            verify(holder, never()).giveExperienceLevels(anyInt());
        }
    }

    @Test void importedTargetActionRunsOnTheHolder() {
        String xp = side("target_action", XP);
        for (String type : IMPORTED) for (String action : new String[]{xp, "[" + xp + "]",
                "{\"type\":\"origins:and\",\"actions\":[" + xp + "]}",
                "{\"type\":\"apoli:chance\",\"chance\":2,\"action\":" + xp + "}",
                "{\"type\":\"apace:chance\",\"chance\":0,\"fail_action\":" + xp + "}"}) {
            for (var attacker : new LivingEntity[]{mock(LivingEntity.class), mock(ServerPlayer.class)}) {
                var holder = mock(ServerPlayer.class);
                when(holder.getRandom()).thenReturn(net.minecraft.util.RandomSource.create(0));
                takeHit(type, action, holder, attacker);
                verify(holder).giveExperienceLevels(1);
                if (attacker instanceof ServerPlayer player) verify(player, never()).giveExperienceLevels(anyInt());
            }
        }
    }

    @Test void importedActorActionRunsOnTheAttacker() {
        for (String type : IMPORTED) {
            var holder = mock(ServerPlayer.class);
            var attacker = mock(ServerPlayer.class);
            takeHit(type, side("actor_action", XP), holder, attacker);
            verify(attacker).giveExperienceLevels(1);
            verify(holder, never()).giveExperienceLevels(anyInt());

            var mob = mock(LivingEntity.class);
            when(mob.isAlive()).thenReturn(true);
            takeHit(type, side("actor_action", "{\"type\":\"origins:heal\",\"amount\":1}"), holder, mob);
            verify(mob).heal(1F);
            verify(holder, never()).heal(anyFloat());
        }
    }

    @Test void importedInvertSwapsTheSidesBack() {
        for (String type : IMPORTED) {
            var holder = mock(ServerPlayer.class);
            var attacker = mock(ServerPlayer.class);
            takeHit(type, side("invert", side("actor_action", XP)), holder, attacker);
            verify(holder).giveExperienceLevels(1);
            takeHit(type, side("invert", side("target_action", XP)), holder, attacker);
            verify(attacker).giveExperienceLevels(1);
            verify(holder).giveExperienceLevels(1);
        }
    }

    @Test void importedBranchesReadTheAttackerAsActor() {
        String sprinting = "{\"type\":\"origins:sprinting\"}";
        String actor = "{\"type\":\"origins:actor_condition\",\"condition\":" + sprinting + "}";
        String target = "{\"type\":\"origins:target_condition\",\"condition\":" + sprinting + "}";
        for (String type : IMPORTED) for (boolean attackerSprints : new boolean[]{false, true}) {
            for (String condition : new String[]{actor, target}) {
                String[] branches = {
                    "{\"type\":\"origins:if_else\",\"condition\":" + condition + ",\"if_action\":" + side("target_action", XP)
                        + ",\"else_action\":" + side("actor_action", XP) + "}",
                    "{\"type\":\"origins:if_else_list\",\"actions\":[{\"condition\":" + condition + ",\"action\":"
                        + side("target_action", XP) + "},{\"condition\":{\"type\":\"origins:constant\",\"value\":true},\"action\":"
                        + side("actor_action", XP) + "}]}"};
                for (String branch : branches) {
                    var holder = mock(ServerPlayer.class);
                    var attacker = mock(ServerPlayer.class);
                    for (var player : new ServerPlayer[]{holder, attacker}) {
                        boolean sprints = (player == attacker) == attackerSprints;
                        when(player.isSprinting()).thenReturn(sprints);
                    }
                    takeHit(type, branch, holder, attacker);
                    boolean matched = (condition == actor) == attackerSprints;
                    verify(matched ? holder : attacker).giveExperienceLevels(1);
                    verify(matched ? attacker : holder, never()).giveExperienceLevels(anyInt());
                }
            }
        }
    }

    @Test void importedPairDamageComesFromTheAttacker() {
        for (String type : IMPORTED) for (var attacker : new LivingEntity[]{mock(LivingEntity.class), mock(ServerPlayer.class)}) {
            var holder = mock(ServerPlayer.class);
            var level = mock(net.minecraft.server.level.ServerLevel.class);
            var sources = mock(net.minecraft.world.damagesource.DamageSources.class);
            var fromMob = mock(DamageSource.class);
            var fromPlayer = mock(DamageSource.class);
            when(attacker.level()).thenReturn(level);
            when(level.damageSources()).thenReturn(sources);
            when(sources.mobAttack(attacker)).thenReturn(fromMob);
            if (attacker instanceof ServerPlayer player) when(sources.playerAttack(player)).thenReturn(fromPlayer);
            takeHit(type, "{\"type\":\"origins:damage\",\"amount\":3,\"damage_type\":\"not a type\"}", holder, attacker);
            verify(holder).hurt(attacker instanceof ServerPlayer ? fromPlayer : fromMob, 3F);
            verify(attacker, never()).hurt(any(), anyFloat());
        }
    }

    @Test void importedDamageWithoutAnAttackerFollowsApoli() {
        for (String type : IMPORTED) {
            var holder = mock(ServerPlayer.class);
            takeHit(type, "[" + side("target_action", XP) + "," + side("actor_action", XP) + "]", holder, null);
            // Apoli's action_when_hit needs an attacker; modify_damage_taken runs its pair without one.
            verify(holder, times(type.endsWith("action_when_hit") ? 0 : 1)).giveExperienceLevels(1);
        }
    }

    @Test void importedHitActionDoesNotTriggerItselfThroughTheAttacker() {
        for (String type : IMPORTED) {
            var holder = mock(ServerPlayer.class);
            var attacker = mock(LivingEntity.class);
            var power = json("{\"type\":\"" + type + "\",\"modifier\":{\"operation\":\"addition\",\"value\":0},\"bientity_action\":"
                + side("target_action", XP) + "}");
            var cfg = OriginsCompatPowerLoader.compileForTest(ID, OriginsFormatDetector.normalizePowerType(power), power);
            var source = mock(DamageSource.class);
            when(source.getEntity()).thenReturn(attacker);
            Runnable hit = () -> {
                Object previous = ActionContextHolder.set(new EventPowerIndex.HitTakenContext(5F, source));
                try {
                    if (cfg.onHit() != null) cfg.onHit().accept(holder);
                    else cfg.onIncomingDamage().accept(hit(holder, source));
                } finally { ActionContextHolder.restore(previous); }
            };
            doAnswer(call -> { hit.run(); return null; }).when(holder).giveExperienceLevels(1);
            hit.run();
            verify(holder).giveExperienceLevels(1);
        }
    }

    @Test void importedChoiceAndDelayKeepTheImportedRoles() {
        String both = "{\"type\":\"origins:and\",\"actions\":[" + side("target_action", XP) + ","
            + side("actor_action", "{\"type\":\"origins:heal\",\"amount\":1}") + "]}";
        for (String type : IMPORTED) for (boolean attackerGone : new boolean[]{false, true}) {
            var holder = mock(ServerPlayer.class);
            var attacker = mock(LivingEntity.class);
            when(attacker.isAlive()).thenReturn(true);
            when(holder.getRandom()).thenReturn(net.minecraft.util.RandomSource.create(0));
            takeHit(type, "{\"type\":\"origins:choice\",\"actions\":[{\"element\":" + both + ",\"weight\":5},"
                + "{\"element\":{\"type\":\"origins:nothing\"},\"weight\":0}]}", holder, attacker);
            verify(holder).giveExperienceLevels(1);
            verify(attacker).heal(1F);

            var level = mock(net.minecraft.server.level.ServerLevel.class);
            var server = mock(net.minecraft.server.MinecraftServer.class);
            when(holder.getUUID()).thenReturn(java.util.UUID.randomUUID());
            when(holder.level()).thenReturn(level);
            when(level.getServer()).thenReturn(server);
            when(server.getTickCount()).thenReturn(100);
            takeHit(type, "{\"type\":\"origins:delay\",\"ticks\":4,\"action\":" + both + "}", holder, attacker);
            when(server.getTickCount()).thenReturn(103);
            CompatTickScheduler.tick(holder);
            verify(holder).giveExperienceLevels(1);
            when(server.getTickCount()).thenReturn(104);
            when(attacker.isRemoved()).thenReturn(attackerGone);
            CompatTickScheduler.tick(holder);
            verify(holder, times(2)).giveExperienceLevels(1);
            verify(attacker, times(attackerGone ? 1 : 2)).heal(1F);
        }
    }

    @Test void damageFromAPowersOwnActionDoesNotTriggerItAgain() {
        // Vanilla starts the hit cooldown after this event, so only the power itself can stop the loop.
        var dealt = compiled("""
            {"type":"origins:modify_damage_dealt","modifier":{"operation":"multiply_total_multiplicative","amount":1},
             "self_action":{"type":"origins:add_xp","levels":1}}
            """);
        var attacker = mock(ServerPlayer.class);
        var event = hit(mock(ServerPlayer.class), mock(DamageSource.class));
        doAnswer(call -> { dealt.onOutgoingDamage().accept(attacker, event); return null; })
            .when(attacker).giveExperienceLevels(1);
        dealt.onOutgoingDamage().accept(attacker, event);
        verify(attacker).giveExperienceLevels(1);
        verify(event, times(2)).setAmount(20F); // the nested hit is still modified
        dealt.onOutgoingDamage().accept(attacker, event);
        verify(attacker, times(2)).giveExperienceLevels(1); // and the next real hit runs actions again

        var taken = compiled("""
            {"type":"origins:modify_damage_taken","modifier":{"operation":"multiply_total_multiplicative","amount":1},
             "self_action":{"type":"origins:add_xp","levels":1}}
            """);
        var holder = mock(ServerPlayer.class);
        var incoming = hit(holder, mock(DamageSource.class));
        doAnswer(call -> { taken.onIncomingDamage().accept(incoming); return null; })
            .when(holder).giveExperienceLevels(1);
        taken.onIncomingDamage().accept(incoming);
        verify(holder).giveExperienceLevels(1);
    }

    @Test void attackerActionsRunOnTheAttackerInEitherSpelling() {
        for (String ns : new String[] {"origins", "neoorigins"}) {
            var fields = java.util.Map.of("attacker_action_when_hit", "entity_action", "modify_damage_taken", "attacker_action");
            for (var entry : fields.entrySet()) {
                var holder = mock(ServerPlayer.class);
                var attacker = mock(LivingEntity.class);
                takePower(ns + ":" + entry.getKey(), entry.getValue(), "{\"type\":\"origins:heal\",\"amount\":3}", holder, attacker);
                verify(attacker).heal(3F);
                verify(holder, never()).heal(anyFloat());

                var otherPlayer = mock(ServerPlayer.class);
                takePower(ns + ":" + entry.getKey(), entry.getValue(), XP, holder, otherPlayer);
                verify(otherPlayer).giveExperienceLevels(1);
                verify(holder, never()).giveExperienceLevels(anyInt());
                takePower(ns + ":" + entry.getKey(), entry.getValue(), XP, holder, null);
                verify(holder, never()).giveExperienceLevels(anyInt());
            }
        }
    }

    private static void takePower(String type, String field, String action, ServerPlayer holder, LivingEntity attacker) {
        var power = json("{\"type\":\"" + type + "\",\"modifier\":{\"operation\":\"addition\",\"value\":0},\"" + field + "\":" + action + "}");
        var cfg = OriginsCompatPowerLoader.compileForTest(ID, OriginsFormatDetector.normalizePowerType(power), power);
        var source = mock(DamageSource.class);
        when(source.getEntity()).thenReturn(attacker);
        Object previous = ActionContextHolder.set(new EventPowerIndex.HitTakenContext(5F, source));
        try {
            if (cfg.onHit() != null) cfg.onHit().accept(holder);
            else cfg.onIncomingDamage().accept(hit(holder, source));
        } finally { ActionContextHolder.restore(previous); }
    }

    @Test void importedPairPushesFollowTheLineBetweenThePair() {
        var holder = mock(ServerPlayer.class);
        var attacker = mock(LivingEntity.class);
        when(holder.position()).thenReturn(new Vec3(0, 64, 0));
        when(attacker.position()).thenReturn(new Vec3(4, 64, 0));
        String push = "{\"type\":\"origins:add_velocity\",\"y\":0.5,\"z\":2}";

        // Apoli's pair is attacker then holder, so a plain push throws the holder and invert the attacker.
        takePower("origins:action_when_hit", "bientity_action", push, holder, attacker);
        verify(holder).push(-2, 0.5, 0);
        verify(attacker, never()).push(anyDouble(), anyDouble(), anyDouble());
        takePower("origins:action_when_hit", "bientity_action", "{\"type\":\"origins:invert\",\"action\":" + push + "}", holder, attacker);
        verify(attacker).push(2, 0.5, 0);

        var pair = com.cyberday1.neoorigins.compat.action.BiEntityActionParser.parse(json(push), "test");
        pair.execute(holder, attacker);
        verify(attacker, times(2)).push(2, 0.5, 0);
        com.cyberday1.neoorigins.compat.action.BiEntityActionParser.parse(
            json("{\"type\":\"origins:invert\",\"action\":" + push + "}"), "test").execute(holder, attacker);
        verify(holder, times(2)).push(-2, 0.5, 0);

        when(holder.getLookAngle()).thenReturn(new Vec3(0, 0, 1));
        com.cyberday1.neoorigins.compat.action.BiEntityActionParser.parse(
            json("{\"type\":\"origins:add_velocity\",\"z\":2,\"reference\":\"rotation\",\"set\":true}"), "test").execute(holder, attacker);
        verify(attacker).setDeltaMovement(new Vec3(0, 0, 2));
    }
}
