package com.cyberday1.neoorigins.compat.condition;

import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.service.ActionContextHolder;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An {@code or} drops invalid branches; nothing may negate the result. */
class ConditionGroupValidityTest {

    private static final String YES = "{\"type\":\"neoorigins:constant\",\"value\":true}";
    private static final String NO = "{\"type\":\"neoorigins:constant\",\"value\":false}";
    /** Invalid in both the player and the target parser. */
    private static final String BAD = "{\"type\":\"neoorigins:has_effect\"}";

    private static ServerPlayer player;

    @BeforeAll
    static void load() {
        RealDatapack.load();
        player = PlayerLifecycle.realPlayer();
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static String group(String type, String... children) {
        return "{\"type\":\"neoorigins:" + type + "\",\"conditions\":[" + String.join(",", children) + "]}";
    }

    private static String not(String child) {
        return "{\"type\":\"neoorigins:not\",\"condition\":" + child + "}";
    }

    private static String inverted(String condition) {
        return condition.substring(0, condition.length() - 1) + ",\"inverted\":true}";
    }

    /** Checks the player parser, the mob target parser and a mob read through target_condition. */
    private static void check(boolean expected, String condition) {
        var mob = Mockito.mock(LivingEntity.class);
        assertEquals(expected, ConditionParser.parse(json(condition), "test").test(player), condition);
        assertEquals(expected, TargetConditionParser.parse(json(condition), "test").test(mob, player),
            "target: " + condition);
        var wrapped = ConditionParser.parse(
            json("{\"type\":\"neoorigins:target_condition\",\"condition\":" + condition + "}"), "test");
        Object previous = ActionContextHolder.set(new EventPowerIndex.EntityInteractContext(mob));
        try {
            assertEquals(expected, wrapped.test(player), "target_condition: " + condition);
        } finally {
            ActionContextHolder.restore(previous);
        }
    }

    @Test
    void anOrUsesItsValidBranches() {
        for (String bad : List.of(BAD, "{\"type\":null}", "null", "5", not(BAD), inverted(BAD), group("and", YES, BAD))) {
            check(true, group("or", bad, YES));
            check(true, group("any_of", YES, bad));
            check(false, group("or", bad, NO));
            check(true, group("and", YES, group("or", bad, YES)));
            check(true, group("or", NO, group("or", bad, YES)));
        }
    }

    @Test
    void anOrWithADroppedBranchCannotBeNegated() {
        String partial = group("or", BAD, NO);
        check(false, not(partial));
        check(false, inverted(partial));
        check(false, not(group("and", YES, partial)));
        check(false, inverted(group("and", YES, partial)));
        check(false, not(not(group("or", BAD, YES))));
        // The negated branch is invalid, so the outer or drops it in turn.
        check(true, group("or", not(partial), YES));
        check(false, group("or", not(partial), NO));
    }

    @Test
    void groupsWithNothingValidStayClosed() {
        check(false, group("or", BAD, BAD));
        check(false, not(group("or", BAD)));
        check(false, inverted(group("or", BAD, "null")));
        check(false, group("and", YES, BAD));
        check(false, not(group("and", NO, BAD)));
        check(false, "{\"type\":\"neoorigins:or\",\"conditions\":\"bad\",\"inverted\":true}");
    }

    @Test
    void anEmptyOrIsValidAndFalse() {
        check(false, group("or"));
        check(true, not(group("or")));
        check(true, inverted(group("or")));
    }

    @Test
    void anUnknownTypeIsDroppedToo() {
        String unknown = "{\"type\":\"testmod:nope\"}";
        assertTrue(ConditionParser.parse(json(group("or", unknown, YES)), "test").test(player));
        assertFalse(ConditionParser.parse(json(not(group("or", unknown, NO))), "test").test(player));
    }

    @Test
    void aFoodFromAMissingModNeverMatchesButStaysValid() {
        String cod = "{\"type\":\"neoorigins:food_item_id\",\"id\":\"minecraft:cod\"}";
        for (String missing : List.of(
                "{\"type\":\"neoorigins:food_item_id\",\"id\":\"missingmod:fish\"}",
                "{\"type\":\"neoorigins:food_item_in_tag\",\"tag\":\"missingmod:fish\"}")) {
            assertFalse(eating(missing));
            assertTrue(eating(not(missing)));
            assertTrue(eating(inverted(missing)));
            assertTrue(eating(group("or", missing, cod)));
            assertTrue(eating(not(group("or", missing, NO))), "a missing item is not an invalid branch");
            assertTrue(eating(group("and", not(missing), cod)));
        }
        for (String malformed : List.of(
                "{\"type\":\"neoorigins:food_item_id\"}",
                "{\"type\":\"neoorigins:food_item_id\",\"id\":\"Not An Id\"}",
                "{\"type\":\"neoorigins:food_item_in_tag\",\"tag\":\"Not An Id\"}")) {
            assertFalse(eating(not(malformed)), malformed);
        }
    }

    private static boolean eating(String condition) {
        Object previous = ActionContextHolder.set(new EventPowerIndex.FoodContext(new ItemStack(Items.COD)));
        try {
            return ConditionParser.parse(json(condition), "test").test(player);
        } finally {
            ActionContextHolder.restore(previous);
        }
    }
}
