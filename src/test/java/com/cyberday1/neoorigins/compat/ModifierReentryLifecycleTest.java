package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.power.builtin.ModifyLavaSpeedPower;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerXpEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.function.ToDoubleFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * B1: {@code onLogin} and {@code onRespawn} both re-run {@code onGranted}, so a grant
 * that appends without first removing its own entry applies the modifier once more
 * per death and per relog. Each case asserts the value the consumer produces, not
 * the registry's size, across grant, respawn and relog.
 */
// hub: neoorigins/lifecycle-rig.md
class ModifierReentryLifecycleTest {

    /** 26.x binds item default components on datapack reload; the food stack sets its own. */
    @BeforeAll
    static void bindBread() {
        if (!Items.BREAD.builtInRegistryHolder().areComponentsBound()) {
            Items.BREAD.builtInRegistryHolder().bindComponents(DataComponentMap.EMPTY);
        }
    }

    @AfterEach
    void clearRegistries() {
        NumericModifierRegistry.clearAll();
        ModifyFoodRegistry.clearAll();
        ModifyCraftingRegistry.clearAll();
    }

    @Test
    void nativeLavaSpeedHoldsAcrossRespawnAndRelog() {
        var holder = new PowerHolder<>(id("native_lava"), new ModifyLavaSpeedPower(),
            new ModifyLavaSpeedPower.Config("multiply_base", 0.5, ""), Component.empty(), Component.empty());
        assertStable("neoorigins:modify_lava_speed", holder, PlayerLifecycle.player(),
            sp -> NumericModifierRegistry.applyByUuid(sp.getUUID(), NumericModifierRegistry.Kind.LAVA_SPEED, 1.0));
    }

    @Test
    void compatLavaSpeedHoldsAcrossRespawnAndRelog() {
        var holder = compat("compat_lava", "origins:modify_lava_speed",
            "{\"modifier\":{\"operation\":\"multiply_base\",\"value\":0.5}}");
        assertStable("apoli:modify_lava_speed", holder, PlayerLifecycle.player(),
            sp -> NumericModifierRegistry.applyByUuid(sp.getUUID(), NumericModifierRegistry.Kind.LAVA_SPEED, 1.0));
    }

    @Test
    void compatXpGainHoldsAcrossRespawnAndRelog() {
        var holder = compat("compat_xp", "origins:modify_xp_gain",
            "{\"modifier\":{\"operation\":\"multiply_base\",\"value\":0.5}}");
        assertStable("apoli:modify_xp_gain", holder, PlayerLifecycle.player(),
            sp -> NumericModifierRegistry.apply(sp, NumericModifierRegistry.Kind.XP_GAIN, 10.0));
    }

    /** The registry alone proves nothing: XP gain is applied only by the XpChange handler. */
    @Test
    void compatXpGainReachesTheXpEvent() {
        var holder = compat("compat_xp_event", "origins:modify_xp_gain",
            "{\"modifier\":{\"operation\":\"multiply_base\",\"value\":0.5}}");
        ServerPlayer sp = PlayerLifecycle.player();
        PlayerLifecycle.grant(holder, sp);
        var event = new PlayerXpEvent.XpChange(sp, 10);
        CompatEventPowers.onXpChange(event);
        assertEquals(15, event.getAmount(), "modify_xp_gain did not reach the XP a player gains");
    }

    /** Runs the real {@code onFoodEaten} consumer, which chains entries, so duplicates compound. */
    @Test
    void compatModifyFoodHoldsAcrossRespawnAndRelog() {
        var holder = compat("compat_food", "origins:modify_food",
            "{\"food_modifier\":{\"operation\":\"multiply_base\",\"value\":0.5}}");
        assertStable("apoli:modify_food", holder, PlayerLifecycle.realPlayer(),
            ModifierReentryLifecycleTest::nutritionFromFourPointFood);
    }

    /** The consumer stops at the first match, so this pins the entry count: the fix is consistency. */
    @Test
    void compatModifyCraftingHoldsOneEntry() {
        var holder = compat("compat_craft", "origins:modify_crafting",
            "{\"recipe\":\"minecraft:bread\",\"result\":{\"item\":\"minecraft:cake\"}}");
        assertStable("apoli:modify_crafting", holder, PlayerLifecycle.player(),
            sp -> ModifyCraftingRegistry.getEntries(sp).size());
    }

    @Test
    void logoutDropsOnlyTheDepartingPlayersModifiersAndTokens() throws Exception {
        var holders = java.util.List.of(
            compat("xp", "origins:modify_xp_gain", "{\"modifier\":{\"operation\":\"multiply_base\",\"value\":0.5}}"),
            compat("food", "origins:modify_food", "{\"food_modifier\":{\"operation\":\"multiply_base\",\"value\":0.5}}"),
            compat("craft", "origins:modify_crafting", "{\"recipe\":\"minecraft:bread\",\"result\":{\"item\":\"minecraft:cake\"}}"),
            compat("fall", "origins:modify_fall_damage", "{\"modifier\":{\"operation\":\"multiply_base_additive\",\"value\":-0.5}}"),
            compat("death", "origins:action_on_death", "{\"entity_action\":{\"type\":\"neoorigins:heal\",\"amount\":1}}"),
            compat("regen", "origins:modify_healing", "{\"modifier\":{\"operation\":\"multiply_base\",\"value\":0.5}}"),
            compat("use", "origins:action_on_being_used", "{\"bientity_action\":{\"type\":\"origins:target_action\",\"action\":{\"type\":\"neoorigins:heal\"}}}"));
        ServerPlayer departing = PlayerLifecycle.player();
        ServerPlayer other = PlayerLifecycle.player();
        ServerPlayer replacement = PlayerLifecycle.player();
        var uuid = departing.getUUID();
        org.mockito.Mockito.when(replacement.getUUID()).thenReturn(uuid);
        try {
            for (var holder : holders) {
                PlayerLifecycle.grant(holder, departing);
                PlayerLifecycle.grant(holder, other);
            }
            assertSession(departing, true);
            PlayerLifecycle.logout(departing);
            PlayerLifecycle.logout(departing);
            assertSession(replacement, false);
            assertSession(other, true);
            for (var holder : holders) PlayerLifecycle.login(holder, replacement);
            assertSession(replacement, true);
        } finally {
            PlayerLifecycle.logout(replacement);
            PlayerLifecycle.logout(other);
        }
    }

    private static void assertSession(ServerPlayer player, boolean active) throws ReflectiveOperationException {
        int count = active ? 1 : 0;
        assertEquals(active ? 15.0 : 10.0, NumericModifierRegistry.apply(player, NumericModifierRegistry.Kind.XP_GAIN, 10));
        assertEquals(count, ModifyFoodRegistry.getEntries(player).size());
        assertEquals(count, ModifyCraftingRegistry.getEntries(player).size());
        assertEquals(count, OriginsCompatPowerLoader.getBeingUsedEntries(player.getUUID()).size());
        // EventPowerIndex has its own cleanup. Its emptiness alone cannot reveal
        // a stale reverse lookup held by the loader.
        for (String name : java.util.List.of("FALL_DAMAGE_TOKENS", "LEGACY_MODIFIER_TOKENS", "DEATH_ACTION_TOKENS")) {
            var field = OriginsCompatPowerLoader.class.getDeclaredField(name);
            field.setAccessible(true);
            assertEquals(active, ((java.util.Map<?, ?>) field.get(null)).containsKey(player.getUUID()), name);
        }
    }

    @Test
    void reconnectPreservesCooldownButStartsWithFreshHudHistory() {
        var old = new CompatAttachments.ResourceState();
        String power = "test:cooldown";
        old.set(power, 17);
        assertTrue(old.barValueChanged(power, 17));
        assertFalse(old.barValueChanged(power, 17));
        assertTrue(old.barVisibilityChanged(power, true));
        assertFalse(old.barVisibilityChanged(power, true));

        var codec = CompatAttachments.ResourceState.CODEC;
        var ops = com.mojang.serialization.JsonOps.INSTANCE;
        var restored = codec.parse(ops, codec.encodeStart(ops, old).getOrThrow()).getOrThrow();
        assertEquals(17, restored.get(power, 0));
        assertTrue(restored.barValueChanged(power, 17));
        assertTrue(restored.barVisibilityChanged(power, true));
        restored.remove(power);
        assertTrue(restored.barValueChanged(power, 17));
        assertTrue(restored.barVisibilityChanged(power, true));
    }

    @Test
    void armorRestrictionIsRegisteredOnceAgainAfterLogout() {
        var armor = compat("armor", "origins:conditioned_restrict_armor", "{}");
        var sp = PlayerLifecycle.player();
        var type = CompatPlayerState.EventType.RESTRICT_ARMOR;
        try {
            PlayerLifecycle.grant(armor, sp);
            armor.onTick(sp);
            armor.onTick(sp);
            assertEquals(1, CompatPlayerState.getPowers(sp, type).size());
            PlayerLifecycle.logout(sp);
            assertEquals(0, CompatPlayerState.getPowers(sp, type).size());
            PlayerLifecycle.login(armor, sp);
            armor.onTick(sp);
            assertEquals(1, CompatPlayerState.getPowers(sp, type).size());
            PlayerLifecycle.revoke(armor, sp);
            assertEquals(0, CompatPlayerState.getPowers(sp, type).size());
        } finally {
            PlayerLifecycle.logout(sp);
        }
    }

    private static void assertStable(String route, PowerHolder<?> holder, ServerPlayer sp,
                                     ToDoubleFunction<ServerPlayer> observe) {
        PlayerLifecycle.grant(holder, sp);
        double granted = observe.applyAsDouble(sp);
        PlayerLifecycle.respawn(holder, sp);
        double afterRespawn = observe.applyAsDouble(sp);
        PlayerLifecycle.relog(holder, sp);
        double afterRelog = observe.applyAsDouble(sp);
        assertEquals(granted, afterRespawn, 1e-9, route + " drifted on respawn");
        assertEquals(granted, afterRelog, 1e-9, route + " drifted on relog");

        PlayerLifecycle.revoke(holder, sp);
        PlayerLifecycle.grant(holder, sp);
        assertEquals(granted, observe.applyAsDouble(sp), 1e-9, route + " drifted on revoke + re-grant");
    }

    private static double nutritionFromFourPointFood(ServerPlayer sp) {
        ItemStack stack = new ItemStack(Items.BREAD);
        stack.set(DataComponents.FOOD, new FoodProperties.Builder().nutrition(4).saturationModifier(0f).build());
        sp.getFoodData().setFoodLevel(0);
        sp.getFoodData().setSaturation(0f);
        CompatEventPowers.onFoodEaten(new LivingEntityUseItemEvent.Finish(sp, stack, 0, ItemStack.EMPTY));
        // Vanilla's own +4 never ran, so the food level is exactly the modifier's delta.
        return sp.getFoodData().getFoodLevel();
    }

    private static PowerHolder<CompatPower.Config> compat(String path, String type, String body) {
        Identifier id = id(path);
        JsonObject json = JsonParser.parseString(body).getAsJsonObject();
        json.addProperty("type", type);
        CompatPower.Config cfg = OriginsCompatPowerLoader.compileForTest(id, type, json);
        assertNotNull(cfg, type + " did not compile");
        return new PowerHolder<>(id, CompatPower.INSTANCE, cfg, Component.empty(), Component.empty());
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("neoorigins_test", path);
    }
}
