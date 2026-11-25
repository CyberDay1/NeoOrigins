package com.cyberday1.neoorigins.client;

import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.compat.CompatPower;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.network.NeoOriginsNetwork;
import com.cyberday1.neoorigins.power.keybind.PowerKeybindRegistry;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The origin screen's "Skill N" labels count only the powers the server gives
 * a skill slot. An active power bound to a named hotkey, or one with
 * {@code "disable_hotkey": true}, is active but takes no slot; counting it
 * labelled two native {@code "key": 2} powers Skill 2 and Skill 3 and shifted
 * every real skill power after them.
 */
class AbilitySlotKeysSkillSlotTest {

    private static final Identifier ORIGIN_LAYER = Identifier.fromNamespaceAndPath("neoorigins", "origin");
    private static final Identifier ORIGIN = id("slot_test_origin");
    private static final Identifier TEMPLATE = Identifier.fromNamespaceAndPath("neoorigins", "wraith");

    private static final Identifier NAMED_A = id("named_hotkey_a");
    private static final Identifier PASSIVE = id("passive");
    private static final Identifier NAMED_B = id("named_hotkey_b");
    private static final Identifier HOTKEYLESS = id("hotkeyless");
    private static final Identifier FIRST = id("first_skill");
    private static final Identifier SECOND = id("second_skill");
    private static final List<Identifier> POWERS = List.of(NAMED_A, PASSIVE, NAMED_B, HOTKEYLESS, FIRST, SECOND);

    @BeforeAll
    static void load() {
        RealDatapack.load();
    }

    @AfterEach
    void cleanUp() {
        for (Identifier p : POWERS) PowerDataManager.INSTANCE.unregisterCodePower(p);
        ClientPowerCache.clear();
    }

    @Test
    void theHolderRuleSkipsNamedHotkeyAndHotkeylessPowers() {
        Map<Identifier, PowerHolder<?>> holders = holders();
        assertTrue(holders.get(NAMED_A).isActive(), "the named-hotkey power must be active, or this proves nothing");
        assertTrue(holders.get(HOTKEYLESS).isActive(), "the hotkeyless power must be active, or this proves nothing");

        assertFalse(PowerKeybindRegistry.takesSkillSlot(holders.get(NAMED_A)));
        assertFalse(PowerKeybindRegistry.takesSkillSlot(holders.get(HOTKEYLESS)));
        assertFalse(PowerKeybindRegistry.takesSkillSlot(holders.get(PASSIVE)));
        assertTrue(PowerKeybindRegistry.takesSkillSlot(holders.get(FIRST)));
    }

    /** Integrated server: the client reads the live holders. */
    @Test
    void realSkillPowersAreNumberedFromZeroPastTheOthers() {
        holders().values().forEach(PowerDataManager.INSTANCE::registerCodePower);

        assertEquals(expectedSlots(), AbilitySlotKeys.assignSlots(origin(), false));
    }

    /** Dedicated server: the client has only the synced cache, built the way the server builds it. */
    @Test
    void theSyncedCacheCarriesTheSameRule() {
        Map<Identifier, ClientPowerCache.Entry> entries = new HashMap<>();
        holders().forEach((id, h) -> entries.put(id, NeoOriginsNetwork.clientPowerEntry(h)));
        ClientPowerCache.set(entries);
        assertFalse(entries.keySet().stream().anyMatch(PowerDataManager.INSTANCE::hasPower),
            "the powers must be unknown locally, or the cache is never read");

        assertEquals(expectedSlots(), AbilitySlotKeys.assignSlots(origin(), false));
    }

    /** The screen labels and the server's slot roster must name the same powers in the same order. */
    @Test
    void theClientMirrorMatchesTheServerRoster() {
        holders().values().forEach(PowerDataManager.INSTANCE::registerCodePower);
        Map<Identifier, Origin> shipped = OriginDataManager.INSTANCE.getOrigins();
        Map<Identifier, Origin> withTest = new HashMap<>(shipped);
        withTest.put(ORIGIN, origin());
        OriginDataManager.INSTANCE.setClientData(withTest);
        try {
            ServerPlayer sp = PlayerLifecycle.realPlayer();
            sp.getData(OriginAttachments.originData()).setOrigin(ORIGIN_LAYER, ORIGIN);
            ActiveOriginService.applyOriginPowers(sp, ORIGIN_LAYER, null, ORIGIN);

            List<Identifier> roster = ActiveOriginService.activePowers(sp).stream().map(PowerHolder::id).toList();
            assertEquals(List.of(FIRST, SECOND), roster);
            assertEquals(roster, List.copyOf(AbilitySlotKeys.assignSlots(origin(), false).keySet()));
        } finally {
            OriginDataManager.INSTANCE.setClientData(shipped);
        }
    }

    private static Map<Identifier, Integer> expectedSlots() {
        Map<Identifier, Integer> out = new LinkedHashMap<>();
        out.put(FIRST, 0);
        out.put(SECOND, 1);
        return out;
    }

    /**
     * Two named-hotkey powers sharing one key, as reported, a passive, a
     * {@code disable_hotkey} power, then two real skill powers.
     */
    private static Map<Identifier, PowerHolder<?>> holders() {
        PowerKeybindRegistry.markNativeHotkeyPower(NAMED_A);
        PowerKeybindRegistry.markNativeHotkeyPower(NAMED_B);
        Map<Identifier, PowerHolder<?>> out = new LinkedHashMap<>();
        out.put(NAMED_A, holder(NAMED_A, CompatPower.Config.builder().onActivated(p -> {}).build()));
        out.put(PASSIVE, holder(PASSIVE, CompatPower.Config.builder().build()));
        out.put(NAMED_B, holder(NAMED_B, CompatPower.Config.builder().onActivated(p -> {}).build()));
        out.put(HOTKEYLESS, holder(HOTKEYLESS, CompatPower.Config.builder().onActivated(p -> {}).hotkeyless(true).build()));
        out.put(FIRST, holder(FIRST, CompatPower.Config.builder().onActivated(p -> {}).build()));
        out.put(SECOND, holder(SECOND, CompatPower.Config.builder().onActivated(p -> {}).build()));
        return out;
    }

    private static PowerHolder<CompatPower.Config> holder(Identifier id, CompatPower.Config config) {
        return new PowerHolder<>(id, CompatPower.INSTANCE, config, Component.literal(id.getPath()), Component.empty());
    }

    private static Origin origin() {
        Origin t = OriginDataManager.INSTANCE.getOrigin(TEMPLATE);
        return new Origin(ORIGIN, POWERS, t.icon(), t.impact(), t.order(), t.unchoosable(), t.special(),
            t.name(), t.description(), List.of(), t.spawnLocation(), List.of(), t.figuraModel(), t.figuraModels());
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("slottest", path);
    }
}
