package com.cyberday1.neoorigins.client;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A power's named hotkey gets a key tag on the origin screen. A numeric
 * {@code "key": N} is stored as {@code key.neoorigins.hotkey.N}, and pack keys
 * such as {@code key.neoorigins.skill_2} also start with {@code key.}; both
 * were looked up as vanilla input keys only, found nothing, and showed no key
 * at all, bound or not.
 *
 * <p>Mappings are stood in for by their names, so no client is needed.
 */
class HotkeyKeyLabelTest {

    private static final Map<String, String> VANILLA = Map.of("key.use", "keyUse", "key.jump", "keyJump");
    private static final Map<String, String> POOL = Map.of(
        "key.neoorigins.hotkey.2", "pool2",
        "key.neoorigins.skill_2", "pool3",
        "pack_dash", "pool4");
    private static final Map<String, String> EXTERNAL = Map.of("key.kubejs.blink", "external");

    private static HotkeyAssignments.KeyLabel<String> resolve(String key, Set<String> unbound) {
        return HotkeyAssignments.resolveKeyLabel(key, lookup(VANILLA), lookup(POOL), lookup(EXTERNAL), unbound::contains);
    }

    private static Function<String, String> lookup(Map<String, String> map) {
        return map::get;
    }

    @Test
    void aNumericHotkeyResolvesToItsPoolSlot() {
        assertEquals(new HotkeyAssignments.KeyLabel<>("pool2", false), resolve("key.neoorigins.hotkey.2", Set.of()));
    }

    @Test
    void aKeyPrefixedPackHotkeyResolvesToItsPoolSlot() {
        assertEquals(new HotkeyAssignments.KeyLabel<>("pool3", false), resolve("key.neoorigins.skill_2", Set.of()));
    }

    @Test
    void anUnboundPoolHotkeyIsLabelledByItsOwnName() {
        assertEquals(new HotkeyAssignments.KeyLabel<>("pool2", true),
            resolve("key.neoorigins.hotkey.2", Set.of("pool2")));
    }

    @Test
    void vanillaAndExternalKeysKeepTheirKeyLabel() {
        assertEquals(new HotkeyAssignments.KeyLabel<>("keyUse", false), resolve("key.use", Set.of("keyUse")));
        assertEquals(new HotkeyAssignments.KeyLabel<>("external", false), resolve("key.kubejs.blink", Set.of("external")));
        assertEquals(new HotkeyAssignments.KeyLabel<>("pool4", false), resolve("pack_dash", Set.of()));
    }

    @Test
    void anUnassignedKeyResolvesToNothing() {
        assertNull(resolve("key.neoorigins.hotkey.9", Set.of()));
    }
}
