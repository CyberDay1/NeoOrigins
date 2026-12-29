package com.cyberday1.neoorigins;

import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.config.PowerOverridesConfig;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.GameplayConfig;
import com.cyberday1.neoorigins.content.ModItems;
import com.cyberday1.neoorigins.attachment.EntityAttachments;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.compat.CompatAttachments;
import com.cyberday1.neoorigins.compat.OriginsCompatPowerLoader;
import com.cyberday1.neoorigins.command.OriginCommand;
import com.cyberday1.neoorigins.compat.OriginsPackFinder;
import com.cyberday1.neoorigins.compat.PackItemAutoRegistrar;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.network.NeoOriginsNetwork;
import com.cyberday1.neoorigins.power.registry.PowerTypes;
import com.mojang.logging.LogUtils;
import net.minecraft.server.packs.PackType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import org.slf4j.Logger;

@Mod(NeoOrigins.MOD_ID)
public class NeoOrigins {

    public static final String MOD_ID = "neoorigins";
    public static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Canonical location for origin-packs as of NeoOrigins 2.0: {@code config/originpacks/}.
     * Legacy installs put the folder at {@code originpacks/} in the game root. The canonical
     * folder wins whenever it holds anything, but an empty one never beats a legacy folder
     * with packs still in it: 2.0 through 2.2.30 created {@code config/originpacks/} on every
     * launch, so an upgrading install has the new folder sitting empty beside its real one.
     */
    public static java.nio.file.Path resolveOriginpacksDir() {
        return chooseOriginpacksDir(
            FMLPaths.CONFIGDIR.get().resolve("originpacks"),
            FMLPaths.GAMEDIR.get().resolve("originpacks"));
    }

    /** The choice itself, split out from the FML paths so a test can drive every case. */
    static java.nio.file.Path chooseOriginpacksDir(java.nio.file.Path configDir, java.nio.file.Path legacy) {
        boolean legacyHasPacks = holdsEntries(legacy);

        if (holdsEntries(configDir)) {
            if (legacyHasPacks && LEGACY_IGNORED_WARNED.compareAndSet(false, true)) {
                LOGGER.warn("[originpacks] Both 'config/originpacks/' and the legacy game-root "
                    + "'originpacks/' hold packs: only 'config/originpacks/' is loaded. Move the "
                    + "rest across, as the game-root location is deprecated and will be removed "
                    + "in a future release.");
            }
            return configDir;
        }

        if (legacyHasPacks) {
            if (LEGACY_WARNED.compareAndSet(false, true)) {
                LOGGER.warn("[originpacks] Loading packs from the legacy 'originpacks/' folder at "
                    + "the game root. Please move it to 'config/originpacks/'. The game-root "
                    + "location is deprecated and will be removed in a future release.");
            }
            return legacy;
        }

        return configDir;
    }

    /** True when {@code dir} is a directory holding at least one entry that is not a dot-file. */
    private static boolean holdsEntries(java.nio.file.Path dir) {
        if (!java.nio.file.Files.isDirectory(dir)) return false;
        try (java.nio.file.DirectoryStream<java.nio.file.Path> entries =
                 java.nio.file.Files.newDirectoryStream(dir,
                     entry -> !entry.getFileName().toString().startsWith("."))) {
            return entries.iterator().hasNext();
        } catch (java.io.IOException e) {
            LOGGER.warn("[originpacks] Could not read {}: {}", dir, e.getMessage());
            return false;
        }
    }

    private static final java.util.concurrent.atomic.AtomicBoolean LEGACY_WARNED =
        new java.util.concurrent.atomic.AtomicBoolean(false);

    private static final java.util.concurrent.atomic.AtomicBoolean LEGACY_IGNORED_WARNED =
        new java.util.concurrent.atomic.AtomicBoolean(false);

    public NeoOrigins(IEventBus modEventBus, ModContainer modContainer) {
        LOGGER.info("NeoOrigins initializing...");

        // 2.2.2 config-folder split (config/neoorigins/):
        //  • COMMON gameplay.toml / admin.toml / power_overrides.toml —
        //    server-side tuning/debug values consumed during the boot-time
        //    datapack reload (power overrides, compat ratio, dimension
        //    restrictions, debug flags). COMMON loads early enough to be read
        //    at datapack load; it is not synced, which is fine because these
        //    are baked into the synced power/origin data, not read by the
        //    client directly.
        //  • SERVER neoorigins/content.toml — origin/class enable toggles and
        //    the resource-bar disable. NeoForge auto-syncs SERVER configs to
        //    connecting clients, so disabling an origin server-side correctly
        //    hides it on remote clients. These values are only read after a
        //    world is active, so the SERVER load-timing restriction (not
        //    loaded during boot-time datapack reload) is moot.
        // Legacy monolithic files are migrated BEFORE the specs register so
        // hand-tuned values (power overrides especially) carry over.
        com.cyberday1.neoorigins.config.ConfigMigrator.migrateBootTime();
        modContainer.registerConfig(ModConfig.Type.COMMON,
            com.cyberday1.neoorigins.config.GameplayConfig.SPEC, "neoorigins/gameplay.toml");
        modContainer.registerConfig(ModConfig.Type.COMMON,
            com.cyberday1.neoorigins.config.AdminConfig.SPEC, "neoorigins/admin.toml");
        modContainer.registerConfig(ModConfig.Type.COMMON,
            com.cyberday1.neoorigins.config.PowerOverridesConfig.SPEC, "neoorigins/power_overrides.toml");
        modContainer.registerConfig(ModConfig.Type.SERVER,
            com.cyberday1.neoorigins.config.ContentTogglesConfig.SPEC, "neoorigins/content.toml");
        // Per-world serverconfig override migration — must hook the config
        // Loading event because the world path isn't known at constructor time.
        modEventBus.addListener(com.cyberday1.neoorigins.config.ConfigMigrator::onModConfigLoading);
        // classic_mode swaps origin definitions once the content spec is readable.
        modEventBus.addListener(com.cyberday1.neoorigins.service.ClassicModeService::onConfigLoading);
        modEventBus.addListener(com.cyberday1.neoorigins.service.ClassicModeService::onConfigReloading);

        // Client TOML config (config/neoorigins/client.toml) — UI theme
        // override + HUD display options. Registered on physical-client side
        // only so the dedicated server doesn't manage a useless file.
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            modContainer.registerConfig(ModConfig.Type.CLIENT,
                com.cyberday1.neoorigins.client.NeoOriginsClientConfig.SPEC, "neoorigins/client.toml");
            modEventBus.addListener(
                com.cyberday1.neoorigins.client.NeoOriginsClientConfig::onConfigLoadOrReload);
        }

        // Wire the auto-generated NeoForge config screen into the mod menu's
        // "Config" button. ConfigurationScreen + IConfigScreenFactory are
        // client-only types — load through a client-package trampoline so the
        // dedicated server JVM never resolves them. (Same pattern as
        // feedback_new_clientclass_opcode.)
        if (net.neoforged.fml.loading.FMLEnvironment.getDist().isClient()) {
            com.cyberday1.neoorigins.client.NeoOriginsConfigScreen.register(modContainer);
        }

        // Create config/originpacks/ on first launch, but not while a legacy
        // game-root originpacks/ folder still holds the packs: an empty folder
        // sitting beside a full one only invites confusion about which is read.
        try {
            if (!holdsEntries(FMLPaths.GAMEDIR.get().resolve("originpacks"))) {
                java.nio.file.Files.createDirectories(FMLPaths.CONFIGDIR.get().resolve("originpacks"));
            }
        } catch (java.io.IOException e) {
            LOGGER.error("Failed to create config/originpacks/ folder", e);
        }

        // Register custom power type registry
        PowerTypes.register(modEventBus);

        // Register the compat-verb descriptor registries (action/condition/item).
        // Behavior-neutral foundation for the registry refactor — empty until the
        // parser switches are migrated verb-by-verb in a later step.
        com.cyberday1.neoorigins.compat.registry.CompatRegistries.register(modEventBus);

        // 2.0 — bootstrap legacy power-type aliases so old JSON still loads.
        com.cyberday1.neoorigins.power.registry.LegacyPowerTypeAliases.bootstrap();

        // Register mod items (Orb of Origin, etc.)
        ModItems.register(modEventBus);
        com.cyberday1.neoorigins.compat.OriginChoice.register(modEventBus);
        com.cyberday1.neoorigins.compat.LegacyStackPowers.register(modEventBus);

        // Register mod blocks (temporary cobweb, etc.)
        com.cyberday1.neoorigins.content.ModBlocks.register(modEventBus);

        // Register custom entities (cobweb projectile, etc.)
        com.cyberday1.neoorigins.content.ModEntities.register(modEventBus);

        // Register mod status effects (neoorigins:suppression). Once it is in the
        // registry, has_effect / status_effect and apply_effect reach it by id
        // with no further wiring.
        com.cyberday1.neoorigins.effect.ModEffects.register(modEventBus);

        // Register attachment types (origin data + Route B compat state + entity minion-owner)
        OriginAttachments.register(modEventBus);
        CompatAttachments.register(modEventBus);
        EntityAttachments.register(modEventBus);

        // Register the global-loot-modifier serializer for mob-origin drops.
        com.cyberday1.neoorigins.event.MobOriginLootModifiers.register(modEventBus);

        // Register the origin-gated crafting recipe serializer.
        com.cyberday1.neoorigins.recipe.OriginRecipeRegistry.register(modEventBus);

        // Register the chunk ticket the spawn_location preload takes out.
        // 26.1 keeps ticket types in a real registry, and BuiltInRegistries is
        // frozen by the time anything else in this mod runs, so it has to go
        // through the deferred path like the rest.
        com.cyberday1.neoorigins.service.SpawnChunkLoader.register(modEventBus);

        // Register network payloads
        modEventBus.addListener(NeoOriginsNetwork::register);

        // Register client-only keybindings and entity renderers
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            modEventBus.addListener(com.cyberday1.neoorigins.client.NeoOriginsKeybindings::onRegisterKeyMappings);
            modEventBus.addListener(com.cyberday1.neoorigins.client.NeoOriginsClientEvents::onRegisterRenderers);
            modEventBus.addListener(com.cyberday1.neoorigins.client.NeoOriginsClientEvents::onAddLayers);
            modEventBus.addListener(com.cyberday1.neoorigins.client.NeoOriginsClientEvents::onRegisterRenderStateModifiers);
            // UI theme + animated resource-bar FX reload listeners — client
            // resources only (NOT server-side). FX presets live in assets/
            // because the whole bar render is client-side; only the preset id
            // is synced from the server.
            modEventBus.addListener(
                (net.neoforged.neoforge.client.event.AddClientReloadListenersEvent ev) -> {
                    ev.addListener(
                        net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "ui_themes"),
                        com.cyberday1.neoorigins.client.theme.UIThemeManager.INSTANCE);
                    ev.addListener(
                        net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "bar_fx"),
                        com.cyberday1.neoorigins.client.BarFxManager.INSTANCE);
                });
        }

        // Auto-register items from originpacks/ before the registry freezes
        modEventBus.addListener(PackItemAutoRegistrar::onRegisterItems);

        // Register the originpacks/ folder as a datapack source (mod event bus)
        modEventBus.addListener(NeoOrigins::onAddPackFinders);

        // Register data reload listeners (on NeoForge event bus)
        NeoForge.EVENT_BUS.addListener(NeoOrigins::onAddReloadListeners);
        NeoForge.EVENT_BUS.addListener(NeoOrigins::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(NeoOrigins::onServerStarting);
        NeoForge.EVENT_BUS.addListener(NeoOrigins::onServerStopping);
        // Polls spawn_location destination chunks that are generating off the
        // server thread. Returns on one emptiness check every tick except the
        // handful that follow an origin pick.
        NeoForge.EVENT_BUS.addListener(NeoOrigins::onServerTickPost);

        // The One Probe soft-compat. TOP takes providers over IMC, and the send is
        // guarded by a ModList check with every TOP type confined to compat.top.
        modEventBus.addListener(NeoOrigins::onInterModEnqueue);
        modEventBus.addListener(NeoOrigins::onCommonSetup);

        // Optional mod compat — only loads if the target mod is present
        if (net.neoforged.fml.ModList.get().isLoaded("ars_nouveau")) {
            com.cyberday1.neoorigins.compat.ArsNouveauCompat.register();
        }
        // FTB Quests soft-compat (v2.1.6 backlog #3) — wires the
        // `neoorigins_loot_pool_grant:<table_id>` quest tag to the
        // loot_pool_grant power's grant pipeline. The neoorigins:loot_pool
        // reward type is registered later, from common setup.
        if (net.neoforged.fml.ModList.get().isLoaded("ftbquests")) {
            com.cyberday1.neoorigins.compat.FtbQuestsCompat.register();
        }
        // FTB Ultimine soft-compat — registers a RestrictionHandler so vein-mining
        // is gated to players with an active neoorigins:ultimine power. All
        // FTB-Ultimine-typed code lives in compat.ftbultimine and only classloads
        // behind this gate, so a pack without FTB Ultimine loads normally.
        if (net.neoforged.fml.ModList.get().isLoaded("ftbultimine")) {
            com.cyberday1.neoorigins.compat.ftbultimine.FtbUltimineCompat.register();
        }

        // AppleSkin soft-compat: answers AppleSkin's FoodValuesEvent so the food
        // tooltip and held-food HUD preview show what a modify_food_nutrition
        // origin will actually get, instead of the item's vanilla values. All
        // AppleSkin-typed code lives in compat.appleskin and only classloads
        // behind this gate, so the (majority) of users without AppleSkin never
        // hit a NoClassDefFoundError. Physical-client-only: AppleSkin posts the
        // event from its own client-side tooltip/HUD handlers, so a dedicated
        // server has nothing to listen for.
        if (FMLEnvironment.getDist() == Dist.CLIENT
                && net.neoforged.fml.ModList.get().isLoaded("appleskin")) {
            com.cyberday1.neoorigins.compat.appleskin.AppleSkinBridge.register();
        }
    }

    private static void onCommonSetup(net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event) {
        // FTB Quests reward type — registered after FTBQ has filled its
        // RewardTypes map. Gated so a pack without FTBQ loads normally; the
        // FTBQ-typed reward classes only classload inside registerRewardType().
        if (net.neoforged.fml.ModList.get().isLoaded("ftbquests")) {
            event.enqueueWork(com.cyberday1.neoorigins.compat.FtbQuestsCompat::registerRewardType);
        }
    }

    private static void onInterModEnqueue(net.neoforged.fml.event.lifecycle.InterModEnqueueEvent event) {
        if (net.neoforged.fml.ModList.get().isLoaded("theoneprobe")) {
            com.cyberday1.neoorigins.compat.top.TopIntegration.enqueueImc();
        }
    }

    private static void onAddPackFinders(AddPackFindersEvent event) {
        var folder = resolveOriginpacksDir();
        if (event.getPackType() == PackType.SERVER_DATA || event.getPackType() == PackType.CLIENT_RESOURCES) {
            event.addRepositorySource(new OriginsPackFinder(folder));
            LOGGER.info("Registered originpacks/ for {} at {}", event.getPackType(), folder);
        }
    }

    private static void onAddReloadListeners(net.neoforged.neoforge.event.AddServerReloadListenersEvent event) {
        // Load order matters:
        //   1. power_data         — native Route A powers + compat translation
        //   2. origins_compat_b   — Route B powers injected into PowerDataManager
        //   3. origin_data        — reads MULTIPLE_EXPANSION_MAP (now includes Route B IDs); closes log
        //   4. layer_data
        //   5. mob_origin_data   — NeoOrigins-native; only needs powers (above)
        event.addListener(net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "power_data"),       PowerDataManager.INSTANCE);
        event.addListener(net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "origins_compat_b"), OriginsCompatPowerLoader.INSTANCE);
        event.addListener(net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "origin_data"),      OriginDataManager.INSTANCE);
        event.addListener(net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "layer_data"),       LayerDataManager.INSTANCE);
        event.addListener(net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "mob_origin_data"),  com.cyberday1.neoorigins.data.MobOriginDataManager.INSTANCE);
        // global_powers — Apoli apoli:global port. Grants powers to players/mobs
        // without an origin. Registered AFTER mob_origin_data; only needs powers.
        event.addListener(net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "global_powers"),    com.cyberday1.neoorigins.data.GlobalPowerSetDataManager.INSTANCE);
        // entity_groups — data-driven pseudo entity-group defs behind the
        // entity_group power. Built-in defaults live in code; a datapack file of
        // the same id overrides. Independent of the power loaders (queried at
        // event time), so ordering relative to them is immaterial.
        event.addListener(net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "entity_groups"),    com.cyberday1.neoorigins.data.EntityGroupDataManager.INSTANCE);
        // morphs — named entity_model definitions (entity type + variant NBT +
        // scale) that a power can reference by id instead of repeating inline.
        // Same built-in/datapack-override shape as entity_groups, and likewise
        // resolved on demand, so its position here is immaterial.
        event.addListener(net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "morphs"),           com.cyberday1.neoorigins.data.MorphDataManager.INSTANCE);
        // UI theming — addon packs declare which theme to use via
        // data/<ns>/neoorigins/active_theme.json. Listener resolves the winner;
        // the result is broadcast to clients at login and on datapack sync.
        event.addListener(net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "active_theme"),     com.cyberday1.neoorigins.data.ActiveThemeManager.INSTANCE);
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        OriginCommand.register(event.getDispatcher());
    }

    /**
     * Cancels in-flight spawn_location biome searches and drops their worker
     * pool. Without this a singleplayer world reload would leave the previous
     * world's threads running, and a search could land a teleport aimed at a
     * level that no longer exists.
     */
    private static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        com.cyberday1.neoorigins.service.ProjectileActionRegistry.clear();
        com.cyberday1.neoorigins.service.AsyncSpawnLocator.shutdown();
    }

    /**
     * Advances any spawn_location destination-chunk waits. These exist because
     * turning a located spawn centre into a standable position needs the
     * destination chunks generated, and generating them on the server thread is
     * what produced the 20-30 s hang reported on a Tectonic + Terralith pack.
     */
    private static void onServerTickPost(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        com.cyberday1.neoorigins.service.ProjectileActionRegistry.tick(event.getServer().getTickCount());
        com.cyberday1.neoorigins.service.SpawnChunkLoader.tick(event.getServer());
        com.cyberday1.neoorigins.compat.LegacyMobPowers.tick(event.getServer());
    }

    private static void onServerStarting(ServerStartingEvent event) {
        com.cyberday1.neoorigins.service.AsyncSpawnLocator.serverStarting();
        // 26.1 quirk: the integrated client's initial ResourceManager reload
        // runs at game/world launch time, before item data components are
        // bound onto their Holder.References. Anything in our codecs that
        // builds an ItemStack hits "Components not bound yet"; IconCodec
        // catches it and substitutes ItemStack.EMPTY so origins still parse,
        // but every icon ends up empty until a subsequent reload.
        //
        // By the time this event fires, registry freeze + component bind are
        // done. Re-prepare+apply OriginDataManager and MobOriginDataManager
        // here so icons populate with their real items before any player
        // joins. No-op on dedicated servers (where the first reload already
        // sees bound items), but harmless — runs once per server start.
        var rm = event.getServer().getResourceManager();
        // 26.1: vanilla removed ProfilerFiller.NOP; use the InactiveProfiler
        // singleton instead (it implements ProfileCollector which extends
        // ProfilerFiller).
        var profiler = net.minecraft.util.profiling.InactiveProfiler.INSTANCE;
        try {
            OriginDataManager.INSTANCE.reloadFromResources(rm, profiler);
            com.cyberday1.neoorigins.data.MobOriginDataManager.INSTANCE
                .reloadFromResources(rm, profiler);
        } catch (RuntimeException e) {
            LOGGER.warn("NeoOrigins post-bind origin reload failed — icons may stay empty until /reload",
                e);
        }

        LOGGER.info("NeoOrigins server starting — origins: {}, layers: {}, powers: {}",
            OriginDataManager.INSTANCE.getOrigins().size(),
            LayerDataManager.INSTANCE.getLayers().size(),
            PowerDataManager.INSTANCE.getPowers().size());
        // Safety net: if any mob origin authored on disk has drops but the
        // carrier files are missing (e.g. hand-edited JSON), write them now so
        // the loot modifier activates on the next reload without requiring
        // another Save trip through the creator.
        if (com.cyberday1.neoorigins.service.MobLootModifierGenerator.anyMobOriginHasDrops()) {
            com.cyberday1.neoorigins.service.MobLootModifierGenerator.ensureCarriers(event.getServer());
        }
    }
}
