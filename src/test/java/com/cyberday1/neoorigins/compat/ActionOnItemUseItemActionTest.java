package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.compat.action.ActionParser;
import com.cyberday1.neoorigins.compat.action.ItemAction;
import com.cyberday1.neoorigins.compat.action.ItemActionParser;
import com.cyberday1.neoorigins.compat.condition.ItemConditionParser;
import com.cyberday1.neoorigins.power.builtin.ActionOnEventPower;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

/**
 * An Origins {@code action_on_item_use} that branches per item in its
 * {@code item_action} ({@code if_else_list} of {@code holder_action}s) did
 * nothing: the translator dropped {@code item_action}, action_on_event had no
 * such field, the item parser knew neither verb, and an item action had no
 * holder to run an entity action on. Pack report 12-10 (light warrior).
 */
class ActionOnItemUseItemActionTest {

    private static final String KEY = "deanos_origins:origins/light_warrior/brilliance_main";

    // The reported power, second branch swapped to minecraft:bread.
    private static final String POWER = """
        { "type": "origins:action_on_item_use",
          "item_action": {
            "type": "origins:if_else_list",
            "actions": [
              { "condition": { "type": "origins:ingredient", "ingredient": { "item": "minecraft:glow_berries" } },
                "action": { "type": "origins:holder_action", "action": { "type": "origins:change_resource", "resource": "%1$s", "change": 5, "operation": "add" } } },
              { "condition": { "type": "origins:ingredient", "ingredient": { "item": "minecraft:bread" } },
                "action": { "type": "origins:holder_action", "action": { "type": "origins:change_resource", "resource": "%1$s", "change": 30, "operation": "add" } } }
            ]
          },
          "trigger": "finish",
          "priority": 0 }
        """.formatted(KEY);

    private MockedStatic<PacketDistributor> packets;
    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;
    private org.apache.logging.log4j.core.Logger logger;
    private Level previousLevel;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // 26.x binds item default components on datapack reload, so after a
        // bare Bootstrap `new ItemStack(...)` throws "Components not bound
        // yet". These tests read only the item and count, so EMPTY is enough.
        for (Item item : new Item[] { Items.GLOW_BERRIES, Items.BREAD, Items.APPLE, Items.STICK }) {
            item.builtInRegistryHolder().bindComponents(DataComponentMap.EMPTY);
        }
    }

    @BeforeEach
    void rig() {
        packets = mockStatic(PacketDistributor.class);
        packets.when(() -> PacketDistributor.sendToPlayer(any(ServerPlayer.class), any(CustomPacketPayload.class), any(CustomPacketPayload[].class)))
            .thenAnswer(inv -> null);
        CompatAttachments.registerResourceMeta(KEY, new CompatAttachments.ResourceMeta(0, 100, "Brilliance", 0xFFFFFF00));

        logger = (org.apache.logging.log4j.core.Logger) LogManager.getLogger(NeoOrigins.class);
        previousLevel = logger.getLevel();
        logger.setLevel(Level.ALL);
        appender = new AbstractAppender("item-use-warnings", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel() == Level.WARN) warnings.add(event.getMessage().getFormattedMessage());
            }
        };
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.removeAppender(appender);
        appender.stop();
        logger.setLevel(previousLevel);
        CompatAttachments.clearResourceMeta();
        packets.close();
    }

    private static JsonObject json(String s) { return JsonParser.parseString(s).getAsJsonObject(); }

    private static ServerPlayer seededPlayer() {
        ServerPlayer sp = PlayerLifecycle.realPlayer();
        sp.getData(CompatAttachments.resourceState()).set(KEY, 0);
        return sp;
    }

    private static int stored(ServerPlayer sp) {
        return sp.getData(CompatAttachments.resourceState()).get(KEY, -1);
    }

    @Test
    void translatorKeepsItemAction() {
        JsonObject src = json(POWER);
        JsonObject out = OriginsPowerTranslator.translate(Identifier.parse("deano:consume"), src).orElseThrow();
        assertEquals("neoorigins:action_on_event", out.get("type").getAsString());
        assertEquals("item_use_finish", out.get("event").getAsString());
        assertEquals(src.get("item_action"), out.get("item_action"), "item_action was not carried over");
    }

    @Test
    void ifElseListRunsOnlyTheFirstPassingEntry() {
        ItemAction a = ItemActionParser.parse(json("""
            { "type": "origins:if_else_list", "actions": [
              { "condition": { "type": "origins:ingredient", "ingredient": { "item": "minecraft:glow_berries" } },
                "action": { "type": "origins:consume", "amount": 1 } },
              { "condition": { "type": "origins:ingredient", "ingredient": { "item": "minecraft:glow_berries" } },
                "action": { "type": "origins:consume", "amount": 2 } },
              { "condition": { "type": "origins:ingredient", "ingredient": { "item": "minecraft:bread" } },
                "action": { "type": "origins:set_count", "count": 10 } } ] }"""));

        ItemStack berries = new ItemStack(Items.GLOW_BERRIES, 4);
        a.execute(berries);
        assertEquals(3, berries.getCount(), "only the first matching entry may run");

        ItemStack bread = new ItemStack(Items.BREAD, 2);
        a.execute(bread);
        assertEquals(10, bread.getCount(), "the bread entry did not run");

        ItemStack apple = new ItemStack(Items.APPLE, 5);
        a.execute(apple);
        assertEquals(5, apple.getCount(), "no entry matches an apple");
    }

    @Test
    void holderActionRunsTheEntityActionOnTheHolder() {
        ItemAction a = ItemActionParser.parse(json("""
            { "type": "origins:holder_action",
              "action": { "type": "origins:change_resource", "resource": "%s", "change": 7 } }""".formatted(KEY)));
        ServerPlayer sp = seededPlayer();

        a.execute(new ItemStack(Items.BREAD), sp);
        assertEquals(7, stored(sp));

        // No holder: nothing to run on, and nothing throws.
        a.execute(new ItemStack(Items.BREAD));
        assertEquals(7, stored(sp));
    }

    @Test
    void equippedItemActionPassesThePlayerAsHolder() {
        var action = ActionParser.parse(json("""
            { "type": "origins:equipped_item_action", "equipment_slot": "mainhand",
              "item_action": { "type": "origins:holder_action",
                "action": { "type": "origins:change_resource", "resource": "%s", "change": 3 } } }""".formatted(KEY)),
            "test");
        ServerPlayer sp = seededPlayer();
        sp.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STICK));

        action.execute(sp);
        assertEquals(3, stored(sp));
    }

    @Test
    void reportedPowerChangesTheResourcePerItem() {
        JsonObject translated = OriginsPowerTranslator.translate(Identifier.parse("deano:consume"), json(POWER)).orElseThrow();
        translated.addProperty("_power_id", "deano:consume");
        var type = new ActionOnEventPower();
        var config = type.codec().parse(JsonOps.INSTANCE, translated).getOrThrow();
        var holder = new PowerHolder<>(Identifier.parse("deano:consume"), type, config,
            Component.empty(), Component.empty());
        ServerPlayer sp = seededPlayer();
        holder.onGranted(sp);
        try {
            EventPowerIndex.dispatch(sp, EventPowerIndex.Event.ITEM_USE_FINISH,
                new EventPowerIndex.FoodContext(new ItemStack(Items.GLOW_BERRIES)));
            assertEquals(5, stored(sp), "glow berries should add 5");

            EventPowerIndex.dispatch(sp, EventPowerIndex.Event.ITEM_USE_FINISH,
                new EventPowerIndex.FoodContext(new ItemStack(Items.BREAD)));
            assertEquals(35, stored(sp), "bread should add 30");

            EventPowerIndex.dispatch(sp, EventPowerIndex.Event.ITEM_USE_FINISH,
                new EventPowerIndex.FoodContext(new ItemStack(Items.APPLE)));
            assertEquals(35, stored(sp), "an apple matches neither entry");
        } finally {
            holder.onRevoked(sp);
        }
    }

    @Test
    void unsupportedItemActionWarnsOncePerType() {
        CompatWarningCollector.beginSession();
        try {
            ItemActionParser.parse(json("{ \"type\": \"origins:no_such_item_action_a\" }"));
            ItemActionParser.parse(json("{ \"type\": \"origins:no_such_item_action_a\" }"));
            ItemActionParser.parse(json("{ \"type\": \"origins:no_such_item_action_b\" }"));
            assertEquals(1, notSupported("neoorigins:no_such_item_action_a"), "warnings: " + warnings);
            assertEquals(1, notSupported("neoorigins:no_such_item_action_b"), "warnings: " + warnings);
        } finally {
            CompatWarningCollector.emitSummaryAndEndSession();
        }
    }

    @Test
    void unsupportedItemConditionWarnsOncePerType() {
        CompatWarningCollector.beginSession();
        try {
            ItemConditionParser.parse(json("{ \"type\": \"origins:no_such_item_condition\" }"));
            ItemConditionParser.parse(json("{ \"type\": \"origins:no_such_item_condition\" }"));
            assertEquals(1, notSupported("neoorigins:no_such_item_condition"), "warnings: " + warnings);
        } finally {
            CompatWarningCollector.emitSummaryAndEndSession();
        }
    }

    @Test
    void newVerbsAreKnownItemActions() {
        assertTrue(ItemActionParser.KNOWN_TYPES.contains("neoorigins:if_else_list"));
        assertTrue(ItemActionParser.KNOWN_TYPES.contains("neoorigins:holder_action"));
    }

    private long notSupported(String type) {
        return warnings.stream().filter(w -> w.contains("'" + type + "' is not supported")).count();
    }
}
