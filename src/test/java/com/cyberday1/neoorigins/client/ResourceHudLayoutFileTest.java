package com.cyberday1.neoorigins.client;

import com.cyberday1.neoorigins.client.ResourceHudPositions.Layout;
import com.cyberday1.neoorigins.client.ResourceHudPositions.Pos;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code hud.json} format, read and written without touching the file: bar
 * sizes from the HUD editor and the origin editor survive a save and load
 * beside the positions and split flag, a bar back at 100% leaves no entry, and
 * older files still load.
 */
class ResourceHudLayoutFileTest {

    @Test
    void linksRoundTripWithoutChangingOlderLayouts() {
        var legacy = ResourceHudPositions.decode(JsonParser.parseString("""
            {"base":{"xPct":0.25,"yPct":0.5}}
            """));
        assertFalse(ResourceHudPositions.encode(legacy).has("bar_stacks"));
        var layout = ResourceHudPositions.decode(JsonParser.parseString("""
            {"positions":{"base":{"xPct":0.25,"yPct":0.5}},
             "bar_stacks":[["base","middle","top"],["x","x"],null,["middle","other"],
                           ["bad",5],["x","y"],["neoorigins:cooldown_cluster","invalid"]]}
            """));
        var back = roundTrip(layout);
        assertEquals(legacy.positions(), back.positions());
        assertEquals(List.of(List.of("base", "middle", "top"), List.of("x", "y")), back.links().stacks());
        back.links().link("middle", "y");
        assertEquals(List.of("base", "middle", "top", "x", "y"), back.links().members("x"));
        back.links().unlink("middle");
        assertEquals(List.of("base", "top", "x", "y"), back.links().members("top"));
        assertTrue(back.links().members("middle").isEmpty());
    }

    private static Layout roundTrip(Layout layout) {
        return ResourceHudPositions.decode(JsonParser.parseString(ResourceHudPositions.encode(layout).toString()));
    }

    @Test
    void positionsSplitAndBarSizesSurviveASaveAndLoad() {
        Map<String, Pos> positions = new HashMap<>();
        positions.put("neoorigins:air_mage_mana", new Pos(0.1f, 0.8f));
        positions.put("neoorigins:cooldown_cluster", new Pos(0.5f, 0.9f, 1.25f, true));
        Map<String, Float> scales = new HashMap<>();
        scales.put("neoorigins:air_mage_mana", 0.75f);
        scales.put("neoorigins:rage", 1.37f);

        Layout back = roundTrip(new Layout(true, positions, scales));

        assertTrue(back.splitCooldown());
        assertEquals(positions, back.positions());
        assertEquals(scales, back.barScales());
    }

    @Test
    void aBarBackAtNormalSizeLeavesNoEntry() {
        Map<String, Float> scales = new HashMap<>();
        ResourceHudPositions.putBarScale(scales, "neoorigins:air_mage_mana", 2.0f);
        assertEquals(Map.of("neoorigins:air_mage_mana", 2.0f), scales);
        ResourceHudPositions.putBarScale(scales, "neoorigins:air_mage_mana", 1.0f);
        assertEquals(Map.of(), scales);

        JsonObject written = ResourceHudPositions.encode(new Layout(false, new HashMap<>(), scales));
        assertFalse(written.has("bar_scales"), written.toString());
    }

    @Test
    void aSizeIsClampedWhenSetAndReadsAsNormalWhenStoredOutOfRange() {
        Map<String, Float> scales = new HashMap<>();
        ResourceHudPositions.putBarScale(scales, "a", 5.0f);
        ResourceHudPositions.putBarScale(scales, "b", 0.1f);
        assertEquals(Map.of("a", 2.0f, "b", 0.5f), scales);

        Layout read = ResourceHudPositions.decode(JsonParser.parseString(
            "{\"positions\": {}, \"bar_scales\": {\"big\": 3.0, \"tiny\": 0.1, \"ok\": 1.25}}"));
        assertEquals(1.0f, ResourceHudPositions.barScale(read.barScales(), "big"));
        assertEquals(1.0f, ResourceHudPositions.barScale(read.barScales(), "tiny"));
        assertEquals(1.25f, ResourceHudPositions.barScale(read.barScales(), "ok"));
        assertEquals(1.0f, ResourceHudPositions.barScale(read.barScales(), "unset"));
    }

    /** v1 was a bare id to {xPct, yPct} map, before split mode and bar sizes. */
    @Test
    void aLegacyFileLoadsWithNoSizes() {
        Layout read = ResourceHudPositions.decode(JsonParser.parseString(
            "{\"neoorigins:air_mage_mana\": {\"xPct\": 0.25, \"yPct\": 0.75}}"));
        assertFalse(read.splitCooldown());
        assertEquals(0.25f, read.positions().get("neoorigins:air_mage_mana").xPct());
        assertEquals(1.0f, read.positions().get("neoorigins:air_mage_mana").effScale());
        assertEquals(Map.of(), read.barScales());
    }

    @Test
    void aFileWithNoBarSizesLoadsWithNone() {
        Layout read = ResourceHudPositions.decode(JsonParser.parseString(
            "{\"split_cooldown\": true, \"positions\": {}}"));
        assertTrue(read.splitCooldown());
        assertEquals(Map.of(), read.barScales());
    }

    @Test
    void perBarNameAndCountTogglesSurviveASaveAndLoad() {
        Map<String, Boolean> labels = new HashMap<>(Map.of("neoorigins:stamina", true, "neoorigins:dash_cd", false));
        Map<String, Boolean> values = new HashMap<>(Map.of("neoorigins:dash_cd", false));

        JsonObject written = ResourceHudPositions.encode(
            new Layout(false, new HashMap<>(), new HashMap<>(), labels, values));
        assertEquals(JsonParser.parseString("{\"neoorigins:stamina\": true, \"neoorigins:dash_cd\": false}"),
            written.get("bar_labels"));
        assertEquals(JsonParser.parseString("{\"neoorigins:dash_cd\": false}"), written.get("bar_values"));

        Layout back = roundTrip(new Layout(false, new HashMap<>(), new HashMap<>(), labels, values));
        assertEquals(labels, back.barLabels());
        assertEquals(values, back.barValues());
    }

    @Test
    void noTogglesLeaveNoKeys() {
        JsonObject written = ResourceHudPositions.encode(new Layout(false, new HashMap<>(), new HashMap<>()));
        assertFalse(written.has("bar_labels"), written.toString());
        assertFalse(written.has("bar_values"), written.toString());

        Map<String, Boolean> labels = new HashMap<>();
        ResourceHudPositions.putFlag(labels, "a", false);
        ResourceHudPositions.putFlag(labels, "a", null);
        assertEquals(Map.of(), labels, "clearing a toggle drops its entry");
    }

    @Test
    void aFileFromBeforeTheTogglesLoadsWithNone() {
        Layout read = ResourceHudPositions.decode(JsonParser.parseString(
            "{\"split_cooldown\": false, \"positions\": {}, \"bar_scales\": {\"a\": 1.5}}"));
        assertEquals(Map.of(), read.barLabels());
        assertEquals(Map.of(), read.barValues());
        assertEquals(Map.of("a", 1.5f), read.barScales());

        Layout legacy = ResourceHudPositions.decode(JsonParser.parseString("{\"a\": {\"xPct\": 0.25, \"yPct\": 0.75}}"));
        assertEquals(Map.of(), legacy.barLabels());
        assertEquals(Map.of(), legacy.barValues());
    }

    /** Like a size, a toggle is not a saved spot: the bar keeps following the stack. */
    @Test
    void aToggleAloneDoesNotPinABar() {
        Layout read = ResourceHudPositions.decode(JsonParser.parseString(
            "{\"positions\": {}, \"bar_labels\": {\"a\": false}, \"bar_values\": {\"a\": true}}"));
        assertEquals(Map.of(), read.positions());
        assertEquals(Map.of("a", false), read.barLabels());
        assertEquals(Map.of("a", true), read.barValues());
    }

    @Test
    void somethingOtherThanAnObjectIsIgnored() {
        assertNull(ResourceHudPositions.decode(JsonParser.parseString("[]")));
    }

    @Test
    void customGapsFollowTheBaseAndOnlyValidOverridesAreSaved() {
        var layout = ResourceHudPositions.decode(JsonParser.parseString("""
            {"positions":{}, "bar_stacks":[["base","low","top"],["x","y"],["a","b"],["c","d"]],
             "bar_stack_gaps":{"base":0,"top":24,"x":2.5,"a":"8","c":33,"gone":3}}
            """));
        var links = roundTrip(layout).links();
        assertEquals(Map.of("base", 0), links.gaps());
        links.setGap("low", 3);
        links.unlink("base");
        assertEquals(Map.of("low", 3), links.gaps());
        links.link("x", "low");
        assertTrue(links.gaps().isEmpty(), "the lower stack keeps its automatic spacing");
        links.setGap("top", 11);
        links.link("base", "x");
        assertEquals(Map.of("base", 11), links.gaps());
        links.setGap("top", ResourceBarLinks.AUTO);
        assertTrue(links.gaps().isEmpty());
        layout.links().setGap("base", ResourceBarLinks.AUTO);
        assertFalse(ResourceHudPositions.encode(layout).has("bar_stack_gaps"));
        links.setGap("a", 2);
        links.unlink("b");
        assertEquals(ResourceBarLinks.AUTO, links.gap("a"));
    }
}
