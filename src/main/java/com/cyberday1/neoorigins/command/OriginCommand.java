package com.cyberday1.neoorigins.command;

import com.cyberday1.neoorigins.api.origin.SetOriginResult;
import com.cyberday1.neoorigins.compat.CompatTranslationLog;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.attachment.EntityAttachments;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.MobOriginDataManager;
import com.cyberday1.neoorigins.data.OriginClaimsData;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.data.PowerFileReader;
import com.cyberday1.neoorigins.evolution.EssenceEvolutionManager;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.cyberday1.neoorigins.service.MountConsentManager;
import com.cyberday1.neoorigins.network.NeoOriginsNetwork;
import com.cyberday1.neoorigins.service.MobOriginService;
import com.cyberday1.neoorigins.service.OriginChangeService;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;

import java.util.TreeMap;
import java.util.function.Predicate;

public class OriginCommand {

    private static final String[] TIER_NAMES = {"base", "evolved", "ascended", "apex"};

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_TIERS =
        SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggest(TIER_NAMES, builder));

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_LAYERS =
        SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggestResource(
            LayerDataManager.INSTANCE.getLayers().keySet(), builder));

    /** Suggests layer ids for the last token of a comma/space-separated list. */
    private static final SuggestionProvider<CommandSourceStack> SUGGEST_LAYERS_CSV =
        SuggestionProviders.serverOnly((server, ctx, builder) -> {
            String input = builder.getRemaining();
            int start = input.lastIndexOf(',') + 1;
            while (start < input.length() && input.charAt(start) == ' ') start++;
            var offset = builder.createOffset(builder.getStart() + start);
            return SuggestionContext.suggestResource(
                LayerDataManager.INSTANCE.getLayers().keySet(), offset);
        });

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_ORIGINS =
        SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggestResource(
            OriginDataManager.INSTANCE.getOrigins().keySet(), builder));

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_POWERS_OR_LAYERS =
        SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggestResource(
            java.util.stream.Stream.concat(PowerDataManager.INSTANCE.getAllPowers().keySet().stream(),
                LayerDataManager.INSTANCE.getLayers().keySet().stream()), builder));

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_MOB_ORIGINS =
        SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggestResource(
            MobOriginDataManager.INSTANCE.getMobOrigins().keySet(), builder));

    /** Admin gate (gamemaster / permission level 2 equivalent). */
    private static final Predicate<CommandSourceStack> REQUIRE_GM =
        Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER));

    /**
     * {@code /neoorigins get}: OPs always, other players only while
     * {@code public_origin_get} is on. 26.4 copies the command tree into parse and
     * suggestion trees that only accept a {@code PermissionProviderCheck}
     * requirement (anything else throws while the server builds its commands), so
     * the 26.3 {@code REQUIRE_GM.or(...)} lambda became this check. The config is
     * read on each test, as before.
     */
    private static final Predicate<CommandSourceStack> REQUIRE_GM_OR_PUBLIC_GET =
        Commands.hasPermission(PublicOriginGetCheck.INSTANCE);

    /**
     * Not registered as a permission check type: vanilla only serializes a check
     * for the data-generator command report, never at runtime, and registering
     * one would add an entry to a vanilla registry for no gain.
     */
    private static final class PublicOriginGetCheck implements PermissionCheck {
        static final PublicOriginGetCheck INSTANCE = new PublicOriginGetCheck();
        private static final com.mojang.serialization.MapCodec<PublicOriginGetCheck> CODEC =
            com.mojang.serialization.MapCodec.unit(INSTANCE);

        @Override
        public boolean check(net.minecraft.server.permissions.PermissionSet source) {
            return source.hasPermission(Permissions.COMMANDS_GAMEMASTER) || AdminConfig.isPublicOriginGetAllowed();
        }

        @Override
        public com.mojang.serialization.MapCodec<PublicOriginGetCheck> codec() {
            return CODEC;
        }
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        // Primary command tree.
        dispatcher.register(buildCommandTree("neoorigins"));
        // `/origin` alias — registered as a REAL command literal (identical tree),
        // not just rewritten on chat parse-fail by LegacyCommandRewriter. That
        // rewriter never fires during datapack-load function compilation, so an
        // `origin ...` line inside a vanilla .mcfunction (common in imported Fabric
        // Origins packs) would fail to compile and take the whole function down.
        // Registering the literal makes those functions compile. Safe on NeoForge:
        // the Fabric Origins mod (the original `/origin` owner) cannot coexist here,
        // and NeoOrigins IS the Origins implementation for this platform.
        dispatcher.register(buildCommandTree("origin"));
        OriginsCompatCommands.register(dispatcher);
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> buildCommandTree(String name) {
        // Permission model mirrors the 1.21.1 port: no root-level gate,
        // each admin subcommand gated individually, player-facing commands
        // (evolve accept/decline, bare gui, editor) open. `get` is gated by
        // REQUIRE_GM OR the public_origin_get config toggle.
        return Commands.literal(name)
                .then(Commands.literal("diagnose")
                    .requires(REQUIRE_GM)
                    .executes(ctx -> {
                        ctx.getSource().sendSuccess(() -> Component.literal(CompatTranslationLog.summary()
                            + ". See logs/neoorigins-compat.log for details."), false);
                        return 1;
                    })
                    .then(Commands.argument("power", IdentifierArgument.id())
                        .executes(ctx -> {
                            var source = ctx.getSource();
                            var id = IdentifierArgument.getId(ctx, "power");
                            String status = CompatTranslationLog.outcome(id, PowerDataManager.INSTANCE.hasPower(id));
                            source.sendSuccess(() -> Component.literal(id + " — " + status), false);
                            for (String line : PowerFileReader.sources(source.getServer().getResourceManager(), id)) {
                                source.sendSuccess(() -> Component.literal(line), false);
                            }
                            return 1;
                        })))
                .then(Commands.literal("evolve")
                    .then(Commands.literal("accept")
                        .executes(OriginCommand::executeEvolveAccept))
                    .then(Commands.literal("decline")
                        .executes(OriginCommand::executeEvolveDecline))
                    .then(Commands.argument("player", EntityArgument.player())
                        .requires(REQUIRE_GM)
                        .then(Commands.argument("tier", StringArgument.word())
                            .suggests(SUGGEST_TIERS)
                            .executes(OriginCommand::executeEvolveSet)))
                    .then(Commands.literal("query")
                        .requires(REQUIRE_GM)
                        .then(Commands.argument("player", EntityArgument.player())
                            .executes(OriginCommand::executeEvolveQuery))))
                // ── Mount consent commands (permission 0) ─────────────────
                .then(Commands.literal("mount")
                    // /neoorigins mount accept — accept a pending mount request
                    .then(Commands.literal("accept")
                        .executes(OriginCommand::executeMountAccept))
                    // /neoorigins mount decline — decline a pending mount request
                    .then(Commands.literal("decline")
                        .executes(OriginCommand::executeMountDecline)))
                .then(Commands.literal("get")
                    // OPs always; other players only when public_origin_get is on.
                    .requires(REQUIRE_GM_OR_PUBLIC_GET)
                    .then(Commands.argument("player", EntityArgument.player())
                        .executes(ctx -> executeGet(ctx, null))
                        .then(Commands.argument("layer", IdentifierArgument.id())
                            .suggests(SUGGEST_LAYERS)
                            .executes(ctx -> executeGet(ctx, layerArgument(ctx))))))
                .then(Commands.literal("set")
                    .requires(REQUIRE_GM)
                    .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("layer", IdentifierArgument.id())
                            .suggests(SUGGEST_LAYERS)
                            .then(Commands.argument("origin", IdentifierArgument.id())
                                .suggests(SUGGEST_ORIGINS)
                                .executes(ctx -> executeSet(ctx))))))
                .then(Commands.literal("reset")
                    .requires(REQUIRE_GM)
                    .then(Commands.argument("player", EntityArgument.player())
                        .executes(ctx -> executeReset(ctx, null))
                        .then(Commands.argument("layer", IdentifierArgument.id())
                            .suggests(SUGGEST_LAYERS)
                            .executes(ctx -> executeReset(ctx, layerArgument(ctx))))))
                .then(Commands.literal("list")
                    .requires(REQUIRE_GM)
                    .executes(ctx -> executeList(ctx, null))
                    .then(Commands.argument("layer", IdentifierArgument.id())
                        .suggests(SUGGEST_LAYERS)
                        .executes(ctx -> executeList(ctx, layerArgument(ctx)))))
                // ── Unique-origin claim management (permission 2) ──────────────
                .then(Commands.literal("claims")
                    .requires(REQUIRE_GM)
                    .executes(ctx -> executeClaims(ctx, null))
                    .then(Commands.argument("layer", IdentifierArgument.id())
                        .suggests(SUGGEST_LAYERS)
                        .executes(ctx -> executeClaims(ctx, layerArgument(ctx)))))
                .then(Commands.literal("unlock")
                    .requires(REQUIRE_GM)
                    .then(Commands.argument("layer", IdentifierArgument.id())
                        .suggests(SUGGEST_LAYERS)
                        .then(Commands.argument("origin", IdentifierArgument.id())
                            .suggests(SUGGEST_ORIGINS)
                            .executes(OriginCommand::executeUnlock))))
                .then(Commands.literal("has")
                    .requires(REQUIRE_GM)
                    .then(Commands.argument("player", EntityArgument.players())
                        .then(Commands.argument("power_or_layer", IdentifierArgument.id())
                            .suggests(SUGGEST_POWERS_OR_LAYERS)
                            .executes(ctx -> executeHas(ctx))
                            .then(Commands.argument("origin", IdentifierArgument.id())
                                .suggests(SUGGEST_ORIGINS)
                                .executes(OriginCommand::executeHasOrigin)))))
                .then(Commands.literal("gui")
                    .executes(ctx -> executeGui(ctx, null))
                    .then(Commands.argument("player", EntityArgument.player())
                        .requires(REQUIRE_GM)
                        .executes(ctx -> executeGui(ctx, EntityArgument.getPlayer(ctx, "player")))
                        .then(Commands.argument("layers", StringArgument.greedyString())
                            .suggests(SUGGEST_LAYERS_CSV)
                            .executes(ctx -> {
                                java.util.List<Identifier> scoped =
                                    parseLayers(StringArgument.getString(ctx, "layers"));
                                if (scoped.isEmpty()) {
                                    ctx.getSource().sendFailure(Component.literal("No valid layer ids given."));
                                    return 0;
                                }
                                return executeGui(ctx, EntityArgument.getPlayer(ctx, "player"), scoped);
                            }))))
                .then(Commands.literal("editor")
                    .requires(REQUIRE_GM)
                    .executes(ctx -> executeEditor(ctx)))
                // ── Mob-origin commands ───────────────────────────────────────
                .then(Commands.literal("mob")
                    .requires(REQUIRE_GM)
                    .then(Commands.literal("editor")
                        .requires(REQUIRE_GM)
                        .executes(ctx -> executeMobEditor(ctx)))
                    .then(Commands.literal("apply")
                        .then(Commands.argument("targets", EntityArgument.entities())
                            .then(Commands.argument("origin", IdentifierArgument.id())
                                .suggests(SUGGEST_MOB_ORIGINS)
                                .executes(OriginCommand::executeMobApply))))
                    .then(Commands.literal("clear")
                        .then(Commands.argument("targets", EntityArgument.entities())
                            .executes(OriginCommand::executeMobClear)))
                    .then(Commands.literal("get")
                        .then(Commands.argument("targets", EntityArgument.entities())
                            .executes(OriginCommand::executeMobGet)))
                    .then(Commands.literal("egg")
                        .then(Commands.argument("origin", IdentifierArgument.id())
                            .suggests(SUGGEST_MOB_ORIGINS)
                            .executes(ctx -> executeMobEgg(ctx, null, 1))
                            .then(Commands.argument("entity_type", IdentifierArgument.id())
                                .suggests(SuggestionProviders.serverOnly((s, c, b) -> SuggestionContext.suggestResource(
                                    net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.keySet(), b)))
                                .executes(ctx -> executeMobEgg(ctx,
                                    IdentifierArgument.getId(ctx, "entity_type"), 1))
                                .then(Commands.argument("count", IntegerArgument.integer(1, 64))
                                    .executes(ctx -> executeMobEgg(ctx,
                                        IdentifierArgument.getId(ctx, "entity_type"),
                                        IntegerArgument.getInteger(ctx, "count"))))))))
                .then(Commands.literal("reload")
                    .requires(REQUIRE_GM)
                    .executes(ctx -> executeReload(ctx)))
                // ── Developer harness (permission 2) ──────────────────────────
                .then(DebugCommand.build());
    }

    // ── Evolution commands ──────────────────────────────────────────────

    private static int executeEvolveAccept(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        EssenceEvolutionManager.acceptEvolution(player);
        return 1;
    }

    private static int executeEvolveDecline(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        EssenceEvolutionManager.declineEvolution(player);
        return 1;
    }

    // ── Mount consent commands ──────────────────────────────────────────

    private static int executeMountAccept(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MountConsentManager.acceptRequest(player);
        return 1;
    }

    private static int executeMountDecline(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MountConsentManager.declineRequest(player);
        return 1;
    }

    private static int executeEvolveSet(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        String tierArg = StringArgument.getString(ctx, "tier");

        int tier = parseTier(tierArg);
        if (tier < 0) {
            ctx.getSource().sendFailure(Component.literal(
                "Invalid tier: " + tierArg + ". Use base/evolved/ascended/apex or 0-3."));
            return 0;
        }

        PlayerOriginData data = player.getData(OriginAttachments.originData());
        int oldTier = data.getEvolutionTier();
        data.setEvolutionTier(tier);
        // An admin moving the tier in either direction invalidates any standing
        // decline: keeping it could mute the prompt for a tier the player never
        // turned down (set them down to base and their old decline of tier 2
        // would still be sitting there when they climb back).
        data.setDeclinedEvolutionTier(0);
        // Grant/revoke tier-overlay powers and reconcile health, same as the
        // accept-prompt path. Without this the force-set only changed the tier
        // field and the attribute modifiers (e.g. evolution HP) wouldn't apply
        // until a relog rebuilt the power cache (and a reset never revoked them).
        if (oldTier != tier) {
            EssenceEvolutionManager.applyTierPowerChange(player, oldTier, tier);
        }
        NeoOriginsNetwork.syncEvolutionToPlayer(player);
        NeoOriginsNetwork.syncToPlayer(player);

        String tierName = tier > 0 ? EssenceEvolutionManager.TIER_NAMES[tier] : "Base";
        ctx.getSource().sendSuccess(() -> Component.literal(
            "Set " + player.getName().getString() + "'s evolution tier to " + tierName + " (" + tier + ")"), true);

        if (tier > 0) {
            player.sendSystemMessage(Component.literal("You have been elevated to ")
                .append(Component.literal(tierName)
                    .withStyle(net.minecraft.ChatFormatting.GOLD, net.minecraft.ChatFormatting.BOLD))
                .append(Component.literal(" tier!")));
        } else {
            player.sendSystemMessage(Component.literal("Your evolution has been reset to base tier.")
                .withStyle(net.minecraft.ChatFormatting.YELLOW));
        }

        return 1;
    }

    private static int executeEvolveQuery(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        PlayerOriginData data = player.getData(OriginAttachments.originData());

        int kills = data.getEssenceKills();
        int tier = data.getEvolutionTier();
        String tierName = tier > 0 ? EssenceEvolutionManager.TIER_NAMES[tier] : "Base";

        ctx.getSource().sendSuccess(() -> Component.literal(
            player.getName().getString() + " - Tier: " + tierName + " (" + tier + "), Kills: " + kills), false);
        return 1;
    }

    private static int parseTier(String input) {
        return switch (input.toLowerCase()) {
            case "base", "0" -> 0;
            case "evolved", "1" -> 1;
            case "ascended", "2" -> 2;
            case "apex", "3" -> 3;
            default -> -1;
        };
    }

    // ── Origin management commands ──────────────────────────────────────

    private static Identifier layerArgument(CommandContext<CommandSourceStack> ctx) {
        return LayerDataManager.canonicalLayerId(IdentifierArgument.getId(ctx, "layer"));
    }

    private static int executeGet(CommandContext<CommandSourceStack> ctx, Identifier layerId) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        PlayerOriginData data = player.getData(OriginAttachments.originData());

        if (layerId != null) {
            Identifier originId = data.getOrigin(layerId);
            if (originId == null) {
                ctx.getSource().sendSuccess(() -> Component.literal(
                    player.getName().getString() + " has no origin in layer " + layerId), false);
            } else {
                var origin = OriginDataManager.INSTANCE.getOrigin(originId);
                String name = origin != null ? origin.name().getString() : originId.toString();
                ctx.getSource().sendSuccess(() -> Component.literal(
                    player.getName().getString() + "'s origin in " + layerId + ": " + name + " (" + originId + ")"), false);
            }
        } else {
            var origins = data.getOrigins();
            if (origins.isEmpty()) {
                ctx.getSource().sendSuccess(() -> Component.literal(
                    player.getName().getString() + " has no origins selected."), false);
            } else {
                StringBuilder sb = new StringBuilder(player.getName().getString() + "'s origins:\n");
                new TreeMap<>(origins).forEach((layer, origin) -> {
                    var originData = OriginDataManager.INSTANCE.getOrigin(origin);
                    String name = originData != null ? originData.name().getString() : origin.toString();
                    sb.append("  ").append(layer).append(": ").append(name).append("\n");
                });
                ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
            }
        }
        return 1;
    }

    private static int executeSet(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        Identifier layerId = layerArgument(ctx);
        Identifier originId = IdentifierArgument.getId(ctx, "origin");

        var layer = LayerDataManager.INSTANCE.getLayer(layerId);
        if (layer == null) {
            ctx.getSource().sendFailure(Component.literal("Unknown layer: " + layerId));
            return 0;
        }
        // Imported powers use the empty sentinel to drop a dependent layer on leaving
        // its parent. A reset would reopen the picker while the player is changing form.
        if (originId.getPath().equals("empty")
                && (originId.getNamespace().equals("origins") || originId.getNamespace().equals("apace"))) {
            OriginChangeService.clear(player, layerId);
            ctx.getSource().sendSuccess(() -> Component.literal(
                "Cleared " + player.getName().getString() + "'s origin in " + layerId), true);
            return 1;
        }
        var origin = OriginDataManager.INSTANCE.getOrigin(originId);
        if (origin == null) {
            ctx.getSource().sendFailure(Component.literal("Unknown origin: " + originId));
            return 0;
        }

        // Admin override: listeners can't cancel it, and in a unique layer it takes
        // over the claim from any prior holder.
        var result = OriginChangeService.set(player, layerId, originId, OriginChangeService.Mode.ADMIN);
        // The initial picker dispatches every layer once at completion. Later, a pack can
        // choose an automatic sub-layer from the parent's added callback. Reasserting the
        // same choice (including from its own callback) must never repeat the callback.
        var data = player.getData(OriginAttachments.originData());
        if (result == SetOriginResult.SUCCESS && layer.autoChoose() && !origin.unchoosable()
                && data.isHadAllOrigins() && originId.equals(data.getOrigin(layerId))) {
            EventPowerIndex.dispatch(player, EventPowerIndex.Event.CHOSEN, originId);
        }
        String name = origin.name().getString();
        ctx.getSource().sendSuccess(() -> Component.literal(
            "Set " + player.getName().getString() + "'s origin in " + layerId + " to " + name), true);
        return 1;
    }

    private static int executeReset(CommandContext<CommandSourceStack> ctx, Identifier layerId) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");

        // A single-layer reset touches only that layer's powers; a full reset revokes
        // everything, dynamic grants included. Both release the player's claims.
        if (layerId != null) {
            OriginChangeService.clear(player, layerId);
        } else {
            OriginChangeService.clearAll(player);
        }

        NeoOriginsNetwork.syncRegistryToPlayer(player);
        NeoOriginsNetwork.syncToPlayer(player);
        NeoOriginsNetwork.openSelectionScreen(player, false);

        String scope = layerId != null ? "layer " + layerId : "all layers";
        ctx.getSource().sendSuccess(() -> Component.literal(
            "Reset " + player.getName().getString() + "'s origin for " + scope), true);
        return 1;
    }

    // ── Unique-origin claim management ──────────────────────────────────────

    /** /neoorigins claims [layer] — list currently claimed origins and owners. */
    private static int executeClaims(CommandContext<CommandSourceStack> ctx, Identifier layerFilter) {
        net.minecraft.server.MinecraftServer server = ctx.getSource().getServer();
        var view = OriginClaimsData.get(server).view();

        if (layerFilter != null) {
            var m = view.get(layerFilter);
            if (m == null || m.isEmpty()) {
                ctx.getSource().sendSuccess(() -> Component.literal(
                    "No origin claims in layer " + layerFilter), false);
                return 0;
            }
            StringBuilder sb = new StringBuilder("Origin claims in layer " + layerFilter + ":\n");
            new TreeMap<>(m).forEach((origin, uuid) ->
                sb.append("  ").append(origin).append(" \u2192 ")
                    .append(NeoOriginsNetwork.ownerName(server, uuid)).append("\n"));
            ctx.getSource().sendSuccess(() -> Component.literal(sb.toString().stripTrailing()), false);
            return m.size();
        }

        if (view.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No origins are currently claimed."), false);
            return 0;
        }
        StringBuilder sb = new StringBuilder("Claimed origins:\n");
        int[] count = {0};
        new TreeMap<>(view).forEach((layer, m) -> {
            sb.append(layer).append(":\n");
            new TreeMap<>(m).forEach((origin, uuid) -> {
                sb.append("  ").append(origin).append(" \u2192 ")
                    .append(NeoOriginsNetwork.ownerName(server, uuid)).append("\n");
                count[0]++;
            });
        });
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString().stripTrailing()), false);
        return count[0];
    }

    /** /neoorigins unlock &lt;layer&gt; &lt;origin&gt; — release a claim so it can be picked again. */
    private static int executeUnlock(CommandContext<CommandSourceStack> ctx) {
        Identifier layerId = layerArgument(ctx);
        Identifier originId = IdentifierArgument.getId(ctx, "origin");
        boolean released = OriginClaimsData.get(ctx.getSource().getServer()).release(layerId, originId);
        if (released) {
            NeoOriginsNetwork.syncClaimsToAll(ctx.getSource().getServer());
            ctx.getSource().sendSuccess(() -> Component.literal(
                "Unlocked origin " + originId + " in layer " + layerId + " — it can be claimed again."), true);
            return 1;
        }
        ctx.getSource().sendFailure(Component.literal(
            "No active claim for origin " + originId + " in layer " + layerId + "."));
        return 0;
    }

    private static int executeList(CommandContext<CommandSourceStack> ctx, Identifier layerId) {
        if (layerId != null) {
            var layer = LayerDataManager.INSTANCE.getLayer(layerId);
            if (layer == null) {
                ctx.getSource().sendFailure(Component.literal("Unknown layer: " + layerId));
                return 0;
            }
            StringBuilder sb = new StringBuilder("Origins in layer " + layerId + listHeaderSuffix() + ":\n");
            for (var condOrigin : layer.origins()) {
                var origin = OriginDataManager.INSTANCE.getOrigin(condOrigin.origin());
                String name = origin != null ? origin.name().getString() : condOrigin.origin().toString();
                sb.append("  ").append(condOrigin.origin()).append(" - ").append(name);
                if (origin == null) sb.append(" [not loaded]");
                else if (ContentTogglesConfig.isOriginDisabled(condOrigin.origin())) sb.append(" [disabled]");
                sb.append("\n");
            }
            ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        } else {
            StringBuilder sb = new StringBuilder("All registered origins" + listHeaderSuffix() + ":\n");
            new TreeMap<>(OriginDataManager.INSTANCE.getOrigins()).forEach((id, origin) -> {
                sb.append("  ").append(id).append(" - ").append(origin.name().getString());
                if (ContentTogglesConfig.isOriginDisabled(id)) sb.append(" [disabled]");
                sb.append("\n");
            });
            ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        }
        return 1;
    }

    /** Marks list output taken in classic mode, so a pasted list says which content it shows. */
    private static String listHeaderSuffix() {
        return ContentTogglesConfig.isClassicMode() ? " (classic mode)" : "";
    }

    private static int executeHas(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        Identifier powerId = IdentifierArgument.getId(ctx, "power_or_layer");

        PlayerOriginData data = player.getData(OriginAttachments.originData());
        boolean hasPower = false;
        for (var entry : data.getOrigins().entrySet()) {
            var origin = OriginDataManager.INSTANCE.getOrigin(entry.getValue());
            if (origin != null && origin.powers().contains(powerId)) {
                hasPower = true;
                break;
            }
        }
        final boolean result = hasPower;
        ctx.getSource().sendSuccess(() -> Component.literal(
            player.getName().getString() + (result ? " has" : " does not have") + " power: " + powerId), false);
        return result ? 1 : 0;
    }

    /** Imported packs use the matched player count in command conditions. */
    private static int executeHasOrigin(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        var layer = LayerDataManager.canonicalLayerId(IdentifierArgument.getId(ctx, "power_or_layer"));
        var origin = IdentifierArgument.getId(ctx, "origin");
        int matches = 0;
        for (ServerPlayer player : EntityArgument.getPlayers(ctx, "player")) {
            if (origin.equals(player.getData(OriginAttachments.originData()).getOrigin(layer))) matches++;
        }
        return matches;
    }

    private static int executeGui(CommandContext<CommandSourceStack> ctx, ServerPlayer player) throws CommandSyntaxException {
        return executeGui(ctx, player, java.util.List.of());
    }

    /** Parse a comma/space-separated list of layer ids; blank or malformed tokens are skipped. */
    private static java.util.List<Identifier> parseLayers(String raw) {
        java.util.List<Identifier> out = new java.util.ArrayList<>();
        for (String tok : raw.split("[,\\s]+")) {
            if (tok.isBlank()) continue;
            Identifier id = Identifier.tryParse(tok.trim());
            if (id != null) out.add(LayerDataManager.canonicalLayerId(id));
        }
        return out;
    }

    private static int executeGui(CommandContext<CommandSourceStack> ctx, ServerPlayer player,
                                  java.util.List<Identifier> scopedLayers) throws CommandSyntaxException {
        ServerPlayer target = player != null ? player : ctx.getSource().getPlayerOrException();
        NeoOriginsNetwork.syncRegistryToPlayer(target);
        if (player != null) {
            // OP opened the picker for another player — authorize that
            // (non-OP) player to re-select for this picker session. The
            // self path (permission 0) intentionally gets no grant, so a
            // normal player cannot reset their own origin for free.
            target.getData(OriginAttachments.originData()).setPendingAdminReselect(scopedLayers);
        }
        NeoOriginsNetwork.openSelectionScreen(target, false, true, scopedLayers);
        if (player != null) {
            ctx.getSource().sendSuccess(() -> Component.literal(
                "Opened origin selection for " + target.getName().getString()), true);
        }
        return 1;
    }

    private static int executeEditor(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer target = ctx.getSource().getPlayerOrException();
        NeoOriginsNetwork.openCreatorFor(target);
        return 1;
    }

    private static int executeMobEditor(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer target = ctx.getSource().getPlayerOrException();
        NeoOriginsNetwork.openMobCreatorFor(target);
        return 1;
    }

    private static int executeReload(CommandContext<CommandSourceStack> ctx) {
        ctx.getSource().sendSuccess(() -> Component.literal(
            "Use /reload to reload datapacks (origins reload automatically)."), false);
        return 1;
    }

    // ── Mob-origin testing handlers ─────────────────────────────────────────
    // Players are skipped (they have their own origin system). Operates on
    // non-player LivingEntity targets only.

    private static int executeMobApply(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Identifier originId = IdentifierArgument.getId(ctx, "origin");
        if (!MobOriginDataManager.INSTANCE.hasMobOrigin(originId)) {
            ctx.getSource().sendFailure(Component.literal("Unknown mob origin: " + originId));
            return 0;
        }
        int count = 0;
        for (var entity : EntityArgument.getEntities(ctx, "targets")) {
            if (!(entity instanceof LivingEntity mob) || entity instanceof ServerPlayer) continue;
            var data = mob.getData(EntityAttachments.mobOriginData());
            Identifier old = data.getOriginId().orElse(null);
            data.setOriginId(originId);
            MobOriginService.applyMobOriginPowers(mob, old, originId);
            NeoOriginsNetwork.syncMobOriginToTrackers(mob, data.getOriginId());
            count++;
        }
        final int n = count;
        ctx.getSource().sendSuccess(() -> Component.literal(
            "Applied mob origin " + originId + " to " + n + " entit" + (n == 1 ? "y" : "ies")), true);
        return count;
    }

    private static int executeMobClear(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        int count = 0;
        for (var entity : EntityArgument.getEntities(ctx, "targets")) {
            if (!(entity instanceof LivingEntity mob) || entity instanceof ServerPlayer) continue;
            var data = mob.getData(EntityAttachments.mobOriginData());
            if (!data.hasOrigin()) continue;
            MobOriginService.applyMobOriginPowers(mob, data.getOriginId().orElse(null), null);
            data.clear();
            NeoOriginsNetwork.syncMobOriginToTrackers(mob, data.getOriginId());
            count++;
        }
        final int n = count;
        ctx.getSource().sendSuccess(() -> Component.literal(
            "Cleared mob origin from " + n + " entit" + (n == 1 ? "y" : "ies")), true);
        return count;
    }

    private static int executeMobEgg(CommandContext<CommandSourceStack> ctx,
                                     Identifier entityOverride, int count) throws CommandSyntaxException {
        ServerPlayer sp = ctx.getSource().getPlayerOrException();
        Identifier originId = IdentifierArgument.getId(ctx, "origin");
        var result = com.cyberday1.neoorigins.service.MobOriginSpawnEggService
            .buildEgg(originId, entityOverride, count);
        if (!result.ok()) {
            ctx.getSource().sendFailure(Component.literal(result.error()));
            return 0;
        }
        if (!sp.getInventory().add(result.stack())) {
            sp.drop(result.stack(), false, net.minecraft.util.Prediction.SERVER_ONLY);
        }
        ctx.getSource().sendSuccess(() -> Component.literal(
            "Gave " + count + " × " + originId + " spawn egg"), false);
        return 1;
    }

    private static int executeMobGet(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (var entity : EntityArgument.getEntities(ctx, "targets")) {
            if (!(entity instanceof LivingEntity mob) || entity instanceof ServerPlayer) continue;
            var data = mob.getData(EntityAttachments.mobOriginData());
            sb.append("\n  ")
              .append(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()))
              .append(" → ").append(data.getOriginId().map(Identifier::toString).orElse("(none)"));
            count++;
        }
        final String report = count == 0 ? "No non-player entities matched." : sb.toString();
        ctx.getSource().sendSuccess(() -> Component.literal(report), false);
        return count;
    }
}
