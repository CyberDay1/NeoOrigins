package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.api.NeoOriginsAPI;
import com.cyberday1.neoorigins.api.event.PowerGrantedEvent;
import com.cyberday1.neoorigins.api.event.PowerRevokedEvent;
import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.api.origin.OriginLayer;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.config.GameplayConfig;
import com.cyberday1.neoorigins.event.CombatPowerEvents;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.OriginClaimsData;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.event.PlayerLifecycleEvents;
import com.cyberday1.neoorigins.evolution.EssenceEvolutionManager;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.google.gson.JsonParser;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementRequirements;
import net.minecraft.advancements.AdvancementRewards;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.storage.SavedDataStorage;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A player past evolution tier 0 who changes origin must lose the old origin's
 * powers at that tier and gain the new origin's at the tier they keep. The swap
 * used the base lists, so old tier powers stayed on and new ones waited for a
 * respawn or relog.
 */
class OriginChangeTierPowersTest {

    private static final Identifier ORIGIN = id("origin");
    private static final Identifier CLASS = id("class");
    private static final Identifier AVIAN = id("avian");
    private static final Identifier ARACHNID = id("arachnid");
    private static final Identifier WARRIOR = id("class_warrior");
    /** Avian base power that its tier-1 overlay keeps. */
    private static final Identifier AVIAN_NO_FALL = id("avian_no_fall_damage");
    /** The larva's tier-1 overlay power: an infinite slow falling effect. */
    private static final Identifier AVIAN_EVOLVED_SLOW_FALL = id("avian_evolved_slow_fall");
    private static final Identifier AVIAN_EVOLVED_HP = id("avian_evolved_hp");
    private static final Identifier ARACHNID_EVOLVED_HP = id("arachnid_evolved_hp");
    private static final Identifier LARVA = Identifier.fromNamespaceAndPath("tiertest", "larva");
    private static final Identifier METAMORPHOSIS = Identifier.fromNamespaceAndPath("tiertest", "metamorphosis");

    private static Path pack;
    private static Map<Identifier, OriginLayer> priorLayers;
    private static List<OriginLayer> priorSorted;
    private static boolean loadedAdmin;
    private static boolean loadedToggles;

    private MinecraftServer server;
    private int nextId;
    private final List<Identifier> granted = new ArrayList<>();
    private final List<Identifier> revoked = new ArrayList<>();
    private final Consumer<PowerGrantedEvent> onGrant = e -> granted.add(e.getPowerId());
    private final Consumer<PowerRevokedEvent> onRevoke = e -> revoked.add(e.getPowerId());

    @BeforeAll
    static void loadWorld() throws IOException {
        // An origin that upgrades to Arachnid on an advancement, with its own tier overlay.
        pack = Files.createTempDirectory("tiertest");
        Path origins = Files.createDirectories(pack.resolve("data/tiertest/origins/origins"));
        Files.writeString(origins.resolve("larva.json"), """
            {"name": "Larva", "description": "Larva",
             "powers": ["neoorigins:avian_no_fall_damage"],
             "tier_powers": [{"tier": 1, "add": ["neoorigins:avian_evolved_slow_fall", "neoorigins:avian_evolved_hp"]}],
             "upgrades": [{"advancement": "tiertest:metamorphosis", "origin": "neoorigins:arachnid"}]}
            """);
        RealDatapack.loadWith(pack);
        loadedAdmin = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        loadedToggles = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
        priorLayers = LayerDataManager.INSTANCE.getLayers();
        priorSorted = LayerDataManager.INSTANCE.getSortedLayers();
        var shipped = RealDatapack.layers();
        LayerDataManager.INSTANCE.setClientData(shipped.getLayers(), shipped.getSortedLayers());
    }

    @AfterAll
    static void restoreWorld() {
        RealDatapack.restoreShipped();
        LayerDataManager.INSTANCE.setClientData(priorLayers, priorSorted);
        if (loadedAdmin) InMemoryConfig.unload(AdminConfig.SPEC);
        if (loadedToggles) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
    }

    @BeforeEach
    void freshServer() {
        server = Mockito.mock(MinecraftServer.class, Mockito.withSettings().defaultAnswer(OriginChangeTierPowersTest::deepUnlessEntityArg));
        var playerList = Mockito.mock(net.minecraft.server.players.PlayerList.class,
            Mockito.withSettings().defaultAnswer(OriginChangeTierPowersTest::deepUnlessEntityArg));
        Mockito.when(server.getPlayerList()).thenReturn(playerList);
        ServerLevel overworld = Mockito.mock(ServerLevel.class);
        SavedDataStorage storage = Mockito.mock(SavedDataStorage.class);
        Mockito.when(server.overworld()).thenReturn(overworld);
        Mockito.when(overworld.getDataStorage()).thenReturn(storage);
        Mockito.doReturn(new OriginClaimsData()).when(storage).computeIfAbsent(Mockito.any());
        Mockito.when(server.getPlayerList().getPlayers()).thenReturn(List.of());
        NeoForge.EVENT_BUS.addListener(PowerGrantedEvent.class, onGrant);
        NeoForge.EVENT_BUS.addListener(PowerRevokedEvent.class, onRevoke);
    }

    @AfterEach
    void unhook() {
        NeoForge.EVENT_BUS.unregister(onGrant);
        NeoForge.EVENT_BUS.unregister(onRevoke);
    }

    @Test
    void classicModePausesAnAddonOriginsKillsAndPendingChoiceWithoutLosingProgress() {
        boolean loadedGameplay = InMemoryConfig.loadIfAbsent(GameplayConfig.SPEC);
        boolean original = ContentTogglesConfig.CLASSIC_MODE.get();
        try {
            ContentTogglesConfig.CLASSIC_MODE.set(false);
            var player = evolved(LARVA);
            var state = data(player);
            int required = GameplayConfig.killsForTier(2);
            state.setEssenceKills(required - 1);
            var event = Mockito.mock(net.neoforged.neoforge.event.entity.living.LivingDeathEvent.class,
                Mockito.RETURNS_DEEP_STUBS);
            Mockito.when(event.getSource().getEntity()).thenReturn(player);
            CombatPowerEvents.onConfirmedDeath(event);
            assertEquals(required, state.getEssenceKills());

            ContentTogglesConfig.CLASSIC_MODE.set(true);
            CombatPowerEvents.onConfirmedDeath(event);
            EssenceEvolutionManager.acceptEvolution(player);
            EssenceEvolutionManager.declineEvolution(player);
            assertEquals(LARVA, state.getOrigin(ORIGIN));
            assertEquals(required, state.getEssenceKills());
            assertEquals(1, state.getEvolutionTier());
            assertEquals(0, state.getDeclinedEvolutionTier());

            ContentTogglesConfig.CLASSIC_MODE.set(false);
            EssenceEvolutionManager.acceptEvolution(player);
            assertEquals(2, state.getEvolutionTier());
            CombatPowerEvents.onConfirmedDeath(event);
            assertEquals(required + 1, state.getEssenceKills());
        } finally {
            ContentTogglesConfig.CLASSIC_MODE.set(original);
            if (loadedGameplay) InMemoryConfig.unload(GameplayConfig.SPEC);
        }
    }

    @Test
    void aChangeAtTierOneSwapsTheTierPowers() {
        ServerPlayer sp = evolved(LARVA);
        tick(sp, AVIAN_EVOLVED_SLOW_FALL);
        assertNotNull(sp.getEffect(MobEffects.SLOW_FALLING), "precondition: the evolved slow fall is on");
        clearEvents();

        OriginChangeService.change(sp, ORIGIN, ARACHNID, OriginChangeService.Mode.NORMAL, true);

        assertSwapped(sp, LARVA, ARACHNID);
        assertNull(sp.getEffect(MobEffects.SLOW_FALLING), "the larva's evolved slow fall outlived the change");
    }

    @Test
    void anAdvancementUpgradeAtTierOneSwapsTheTierPowers() {
        ServerPlayer sp = evolved(LARVA);
        tick(sp, AVIAN_EVOLVED_SLOW_FALL);
        clearEvents();

        earn(sp, METAMORPHOSIS);

        assertEquals(Optional.of(ARACHNID), NeoOriginsAPI.getOrigin(sp, ORIGIN), "the upgrade did not run");
        assertSwapped(sp, LARVA, ARACHNID);
        assertNull(sp.getEffect(MobEffects.SLOW_FALLING), "the larva's evolved slow fall outlived the upgrade");
    }

    @Test
    void aChangeKeepsWhatAnotherSourceHoldsAndGrantsNothingTwice() {
        ServerPlayer sp = evolved(AVIAN);
        NeoOriginsAPI.setOrigin(sp, CLASS, WARRIOR);
        clearEvents();
        // grant_power on a power the origin already gives, at any tier, only records the grant.
        grantPower(sp, AVIAN_NO_FALL);
        grantPower(sp, AVIAN_EVOLVED_HP);
        grantPower(sp, ARACHNID_EVOLVED_HP);
        assertEquals(List.of(ARACHNID_EVOLVED_HP), granted, "grant_power gave a held power a second onGranted");
        clearEvents();

        OriginChangeService.change(sp, ORIGIN, ARACHNID, OriginChangeService.Mode.NORMAL, true);

        assertFalse(revoked.contains(AVIAN_NO_FALL), "a power a grant_power still holds was revoked");
        assertFalse(revoked.contains(AVIAN_EVOLVED_HP), "a tier power a grant_power still holds was revoked");
        assertFalse(granted.contains(ARACHNID_EVOLVED_HP), "a power a grant_power already holds was granted again");
        for (Identifier id : origin(WARRIOR).powers()) {
            assertFalse(revoked.contains(id) || granted.contains(id), "the class layer was touched: " + id);
        }
        assertEquals(relogged(sp).getMaxHealth(), sp.getMaxHealth(), 1e-4f);
    }

    @Test
    void anAddonGrantSurvivesDuplicateLegacyActionsAndTheirRevocation() {
        ServerPlayer sp = join();
        float base = sp.getMaxHealth();
        var source = id("test_addon");
        NeoOriginsAPI.grantPower(sp, AVIAN_EVOLVED_HP, source);
        grantPower(sp, AVIAN_EVOLVED_HP);
        grantPower(sp, AVIAN_EVOLVED_HP);
        assertEquals(List.of(AVIAN_EVOLVED_HP), granted);

        revokeByAlias(sp, AVIAN_EVOLVED_HP);
        revokeByAlias(sp, AVIAN_EVOLVED_HP);
        assertFalse(data(sp).hasDynamicGrant(AVIAN_EVOLVED_HP));
        assertEquals(List.of(), revoked);
        assertEquals(base + 2f, sp.getMaxHealth(), 1e-4f);

        NeoOriginsAPI.revokePower(sp, AVIAN_EVOLVED_HP, source);
        assertEquals(List.of(AVIAN_EVOLVED_HP), revoked);
        assertEquals(base, sp.getMaxHealth(), 1e-4f);
    }

    @Test
    void aDatapackGrantSurvivesAnAddonRevokeUntilTheActionReleasesIt() {
        ServerPlayer sp = join();
        float base = sp.getMaxHealth();
        var source = id("test_addon");
        grantPower(sp, AVIAN_EVOLVED_HP);
        NeoOriginsAPI.grantPower(sp, AVIAN_EVOLVED_HP, source);
        NeoOriginsAPI.revokePower(sp, AVIAN_EVOLVED_HP, source);
        assertEquals(List.of(AVIAN_EVOLVED_HP), granted);
        assertEquals(List.of(), revoked);
        assertEquals(base + 2f, sp.getMaxHealth(), 1e-4f);

        revokeByAlias(sp, AVIAN_EVOLVED_HP);
        assertEquals(List.of(AVIAN_EVOLVED_HP), revoked);
        assertEquals(base, sp.getMaxHealth(), 1e-4f);
    }

    @Test
    void removingAGlobalSetReleasesItsFlagButKeepsAnAddonGrant() {
        ServerPlayer sp = join();
        float base = sp.getMaxHealth();
        NeoOriginsAPI.grantPower(sp, AVIAN_EVOLVED_HP, id("test_addon"));
        data(sp).addGlobalGrant(AVIAN_EVOLVED_HP);
        data(sp).addDynamicGrant(AVIAN_EVOLVED_HP);
        GlobalPowerService.reconcilePlayer(sp);
        GlobalPowerService.reconcilePlayer(sp);
        assertFalse(data(sp).hasGlobalGrant(AVIAN_EVOLVED_HP));
        assertFalse(data(sp).hasDynamicGrant(AVIAN_EVOLVED_HP));
        assertEquals(List.of(), revoked);
        assertEquals(base + 2f, sp.getMaxHealth(), 1e-4f);
    }

    private static void revokeByAlias(ServerPlayer sp, Identifier power) {
        NeoOriginsAPI.parseAction(JsonParser.parseString("""
            {"type":"origins:revoke_power","power_id":"%s","source":"test:legacy"}
            """.formatted(power)).getAsJsonObject(), "test").accept(sp);
    }

    @Test
    void aTierChangeKeepsAPowerAGrantPowerHolds() {
        ServerPlayer sp = join();
        NeoOriginsAPI.setOrigin(sp, ORIGIN, AVIAN);
        float base = sp.getMaxHealth();
        grantPower(sp, AVIAN_EVOLVED_HP);
        assertEquals(base + 2f, sp.getMaxHealth(), 1e-4f, "precondition: the grant adds its hearts");

        setTier(sp, 1);
        assertEquals(base + 2f, sp.getMaxHealth(), 1e-4f, "the tier-up stacked a second copy");
        setTier(sp, 0);
        assertEquals(base + 2f, sp.getMaxHealth(), 1e-4f, "the tier-down took a power grant_power still holds");
    }

    @Test
    void aDefinitionChangeGrantsNothingAGrantPowerAlreadyHolds() {
        ServerPlayer sp = evolved(ARACHNID);
        Origin now = OriginDataManager.INSTANCE.getOrigin(ARACHNID);
        // As if the definition gained its tier overlay in a classic-mode swap.
        Origin before = new Origin(now.id(), now.powers(), now.icon(), now.impact(), now.order(),
            now.unchoosable(), now.special(), now.name(), now.description(), now.upgrades(),
            now.spawnLocation(), List.of(), now.figuraModel(), now.figuraModels());
        PlayerOriginData data = sp.getData(OriginAttachments.originData());
        data.addDynamicGrant(ARACHNID_EVOLVED_HP);
        clearEvents();

        ActiveOriginService.reconcileDefinitionChange(sp, Map.of(ORIGIN, before));

        assertFalse(granted.contains(ARACHNID_EVOLVED_HP), "a power a grant_power already holds was granted again");
    }

    /** Revokes exactly what the player held, grants exactly what they now hold, each once. */
    private void assertSwapped(ServerPlayer sp, Identifier from, Identifier to) {
        assertEquals(1, data(sp).getEvolutionTier());
        assertEquals(loaded(origin(from).powersForTier(1)), new HashSet<>(revoked), "revoked set");
        assertEquals(loaded(origin(to).powersForTier(1)), new HashSet<>(granted), "granted set");
        assertEquals(new HashSet<>(granted).size(), granted.size(), "a power was granted twice: " + granted);
        assertEquals(loaded(List.copyOf(ActiveOriginService.activePowerIds(sp))), new HashSet<>(granted), "held set");
        assertEquals(relogged(sp).getMaxHealth(), sp.getMaxHealth(), 1e-4f,
            "max health differs from what a relog gives");
    }

    /** The ids with a loaded power; an optional-compat power with no holder fires no event. */
    private static Set<Identifier> loaded(List<Identifier> ids) {
        Set<Identifier> out = new HashSet<>();
        for (Identifier id : ids) if (PowerDataManager.INSTANCE.getPower(id) != null) out.add(id);
        return out;
    }

    /** A player on {@code origin} who has evolved to tier 1. */
    private ServerPlayer evolved(Identifier origin) {
        ServerPlayer sp = join();
        OriginChangeService.change(sp, ORIGIN, origin, OriginChangeService.Mode.ADMIN, true);
        setTier(sp, 1);
        return sp;
    }

    private static void setTier(ServerPlayer sp, int tier) {
        int old = data(sp).getEvolutionTier();
        data(sp).setEvolutionTier(tier);
        EssenceEvolutionManager.applyTierPowerChange(sp, old, tier);
    }

    /** A fresh player with the same persisted origins and tier, after the login re-grant. */
    private ServerPlayer relogged(ServerPlayer sp) {
        ServerPlayer fresh = join();
        PlayerOriginData copy = data(fresh);
        data(sp).getOrigins().forEach(copy::setOrigin);
        copy.setEvolutionTier(data(sp).getEvolutionTier());
        data(sp).getDynamicGrantedPowers().forEach(copy::addDynamicGrant);
        ActiveOriginService.forEach(fresh, holder -> holder.onLogin(fresh));
        return fresh;
    }

    private static void grantPower(ServerPlayer sp, Identifier power) {
        NeoOriginsAPI.parseAction(JsonParser.parseString(
            "{\"type\":\"origins:grant_power\",\"power\":\"" + power + "\"}").getAsJsonObject(), "test").accept(sp);
    }

    private static void tick(ServerPlayer sp, Identifier power) {
        PowerDataManager.INSTANCE.getPower(power).onTick(sp);
    }

    /** The real advancement handler, for a one-criterion advancement completing. */
    private static void earn(ServerPlayer sp, Identifier advancement) {
        AdvancementRequirements requirements = new AdvancementRequirements(List.of(List.of("done")));
        Advancement adv = new Advancement(Optional.empty(), Optional.empty(), AdvancementRewards.EMPTY,
            Map.of(), requirements, false);
        AdvancementProgress progress = new AdvancementProgress();
        progress.update(requirements);
        progress.grantProgress("done");
        PlayerLifecycleEvents.onAdvancementProgress(new AdvancementEvent.AdvancementProgressEvent(
            sp, new AdvancementHolder(advancement, adv), progress, "done",
            AdvancementEvent.AdvancementProgressEvent.ProgressType.GRANT));
    }

    private void clearEvents() {
        granted.clear();
        revoked.clear();
    }

    /**
     * Deep stubs, except for a call that takes an entity: a recorded deep stub makes Mockito
     * compare the next player against the last with equals(), which throws on 26.2+ before the
     * level has assigned an ID. Those calls get a fresh, unrecorded deep mock (as OriginChangeServiceTest).
     */
    private static Object deepUnlessEntityArg(org.mockito.invocation.InvocationOnMock inv) throws Throwable {
        for (Object arg : inv.getArguments()) {
            if (arg instanceof net.minecraft.world.entity.Entity) {
                Class<?> type = inv.getMethod().getReturnType();
                if (type.isPrimitive() || type == String.class) return Mockito.RETURNS_DEFAULTS.answer(inv);
                return Mockito.mock(type, Mockito.RETURNS_DEEP_STUBS);
            }
        }
        return Mockito.RETURNS_DEEP_STUBS.answer(inv);
    }

    private ServerPlayer join() {
        ServerPlayer sp = PlayerLifecycle.realPlayer(server);
        sp.connection = Mockito.mock(ServerGamePacketListenerImpl.class);
        // 26.2+ throws on getId() before the level assigns one; the morph sync reads it.
        sp.setId(++nextId);
        return sp;
    }

    private static PlayerOriginData data(ServerPlayer sp) {
        return sp.getData(OriginAttachments.originData());
    }

    private static Origin origin(Identifier id) {
        return OriginDataManager.INSTANCE.getOrigin(id);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("neoorigins", path);
    }
}
