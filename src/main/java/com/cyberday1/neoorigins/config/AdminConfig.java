package com.cyberday1.neoorigins.config;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Admin / permissions config (COMMON, {@code config/neoorigins/admin.toml}).
 *
 * <p>Server-operator policy knobs: the command-power blacklist, command
 * access ({@code public_origin_get}), per-power dimension restrictions,
 * unique-origin layers, build protection for block-changing powers, the
 * global taming/scare entity blacklist, compat
 * origin filtering and debug flags. COMMON loads early enough to be readable
 * during the boot-time datapack reload; it is not synced to clients.
 *
 * <p>Part of the 2.2.2 config split — see {@link GameplayConfig},
 * {@link PowerOverridesConfig} and {@link ContentTogglesConfig}.
 */
public final class AdminConfig {

    private AdminConfig() {}

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    // ── Debug flags ─────────────────────────────────────────────────────
    // Kept top-level (no section) so values migrate 1:1 from the legacy
    // neoorigins-common.toml, where they were also top-level.

    public static final ModConfigSpec.BooleanValue DEBUG_POWER_LOADING =
        BUILDER
            .comment("Log per-namespace power counts after each data reload.",
                     "Useful for addon and datapack authors debugging load issues.")
            .define("debug_power_loading", false);

    public static final ModConfigSpec.BooleanValue DEBUG_COMPAT_ACTIONS =
        BUILDER
            .comment("Send in-game chat feedback when a compat power action resolves to no-op (unsupported action type).",
                     "Useful for pack authors debugging why their imported powers aren't working.")
            .define("debug_compat_actions", false);

    /** Convenience accessor for hot-path checks. */
    public static boolean isDebugCompatActions() { return DEBUG_COMPAT_ACTIONS.get(); }

    public static final ModConfigSpec.BooleanValue DEBUG_HUD =
        BUILDER
            .comment("Diagnostic logging for the ability HUD cluster and flight-ability",
                     "syncing: logs hover-state changes on the cooldown cluster (client)",
                     "and every server-side grant/clear/accept of flight abilities.",
                     "One line per state change, not per tick. Leave off in normal play.")
            .define("debug_hud", false);

    /**
     * True when {@code debug_hud} diagnostics are on. Safe to call before the
     * config file loads (returns false instead of throwing).
     */
    public static boolean isDebugHud() {
        try {
            return DEBUG_HUD.get();
        } catch (IllegalStateException e) {
            return false;
        }
    }

    // ── Dimension Power Restrictions ────────────────────────────────────
    // Per-power dimension deny lists. Powers listed here are suppressed
    // when the player is in the specified dimension(s).
    //
    // Format: "power_id = dimension1, dimension2, ..."
    // Example: "neoorigins:flight = minecraft:the_nether, minecraft:the_end"

    public static final ModConfigSpec.ConfigValue<List<? extends String>> DIMENSION_RESTRICTIONS =
        BUILDER
            .comment(
                "Per-power dimension restrictions.",
                "Powers listed here will be disabled when the player is in the specified dimension(s).",
                "Format: \"<power_id> = <dimension1>, <dimension2>, ...\"",
                "Example: \"neoorigins:elytrian_flight = minecraft:the_nether, minecraft:the_end\"")
            .push("dimension_restrictions")
            .defineListAllowEmpty("rules", List.of(), AdminConfig::validateRestrictionRule);

    static { BUILDER.pop(); }

    // ── Unique Origins ──────────────────────────────────────────────────
    // Make origins server-unique within specific layers: once a player claims
    // an origin in a listed layer, no other player may pick that same origin
    // there. Per-layer — only the layer IDs listed below are affected.

    public static final ModConfigSpec.ConfigValue<List<? extends String>> UNIQUE_ORIGIN_LAYERS =
        BUILDER
            .comment(
                "Layers in which each origin can be claimed by only one player on the server.",
                "List the layer IDs that should enforce uniqueness; layers not listed are unaffected.",
                "Once a player picks an origin in a listed layer, no one else can pick that same",
                "origin there. Changing or clearing the selection releases the old claim.",
                "Creative operators can inspect claimed entries. The picker and automatic",
                "assignment respect ownership. Use /neoorigins set to transfer a claim.",
                "Format: list of layer IDs. Example: [\"neoorigins:origin\"]")
            .defineListAllowEmpty("unique_origin_layers", List.of(), o -> o instanceof String);

    // Existing 26.x packs can opt individual callbacks back into the old timing.
    private static final ModConfigSpec.ConfigValue<List<? extends String>> CHOSEN_ON_GRANT;
    static {
        BUILDER.push("compat_callbacks");
        CHOSEN_ON_GRANT = BUILDER
            .comment("Legacy action_on_callback power IDs that run entity_action_chosen on grant and login",
                     "instead of origin selection. Leave empty for normal selection timing.")
            .defineListAllowEmpty("chosen_on_grant", List.of(), o -> o instanceof String);
        BUILDER.pop();
    }

    public static boolean chosenOnGrant(String powerId) {
        try {
            return CHOSEN_ON_GRANT.get().contains(powerId);
        } catch (IllegalStateException unloaded) {
            return false;
        }
    }

    // ── Compat Origin Filtering ─────────────────────────────────────────
    public static final ModConfigSpec.DoubleValue COMPAT_MIN_POWER_RATIO;

    static {
        BUILDER.comment(
            "Compat origin filtering.",
            "Origins from addon mods are hidden if fewer than this fraction of their",
            "powers loaded successfully. Set to 0.0 to show all origins regardless.",
            "Default 0.5 = origins with <50% of powers working are hidden."
        ).push("compat_filtering");

        COMPAT_MIN_POWER_RATIO = BUILDER
            .comment("Minimum ratio of loaded powers (0.0-1.0) for an addon origin to appear.")
            .defineInRange("min_power_ratio", 0.5, 0.0, 1.0);

        BUILDER.pop();
    }

    // ── Commands ────────────────────────────────────────────────────────
    public static final ModConfigSpec.BooleanValue PUBLIC_ORIGIN_GET;

    static {
        BUILDER.comment(
            "Command access tuning."
        ).push("commands");

        PUBLIC_ORIGIN_GET = BUILDER
            .comment("Allow non-OP players to run /neoorigins get <player> to look up",
                     "another player's origin. Operators (permission level 2) can always",
                     "run it regardless of this setting. Set to false to make origins",
                     "visible only to staff.")
            .define("public_origin_get", true);

        BUILDER.pop();
    }

    /** True if any player (not just OPs) may run {@code /neoorigins get <player>}. */
    public static boolean isPublicOriginGetAllowed() {
        return PUBLIC_ORIGIN_GET.get();
    }

    /** True if origins in {@code layerId} are server-unique (one player per origin). */
    public static boolean isUniqueLayer(ResourceLocation layerId) {
        if (layerId == null) return false;
        List<? extends String> list = UNIQUE_ORIGIN_LAYERS.get();
        return !list.isEmpty() && list.contains(layerId.toString());
    }

    // ── Command-power blacklist ─────────────────────────────────────────
    // Datapack powers can run arbitrary server commands (the `command`/
    // `execute_command` actions, the raycast command_along_ray/command_at_hit
    // extensions, and the `command` condition). Without a guard, a pack could
    // ship `/op @s` and silently escalate any player to operator. This list
    // names command roots that are refused at execution time regardless of the
    // power's permission level. Matching is case-insensitive on the effective
    // command root, and `execute ... run <cmd>` is unwrapped so a blacklisted
    // command can't be smuggled behind an execute chain.

    public static final ModConfigSpec.ConfigValue<List<? extends String>> COMMAND_POWER_BLACKLIST;

    static {
        BUILDER.comment(
            "Commands that NeoOrigins powers are NEVER allowed to run.",
            "Applies to the command/execute_command actions, the raycast",
            "command_along_ray and command_at_hit extensions, and the command",
            "condition. A blocked command is refused and logged instead of run.",
            "Match is case-insensitive on the command root; `execute ... run X`",
            "is unwrapped so X is what gets checked. List the root only (no slash)."
        ).push("command_powers");

        COMMAND_POWER_BLACKLIST = BUILDER
            .comment("Command roots forbidden from power execution.")
            .defineList("command_power_blacklist",
                List.of("op", "deop", "ban", "ban-ip", "pardon", "pardon-ip",
                        "kick", "whitelist", "stop", "save-all", "save-off",
                        "save-on", "setidletimeout", "debug", "perf", "datapack",
                        "reload"),
                obj -> obj instanceof String);

        BUILDER.pop();
    }

    /**
     * True if the given command root is blacklisted from power execution.
     * {@code root} should already be the unwrapped, slash-stripped first token
     * (see {@code CommandPowerGuard.extractRoot}); matching is case-insensitive.
     */
    public static boolean isCommandPowerBlocked(String root) {
        if (root == null || root.isEmpty()) return false;
        for (String blocked : COMMAND_POWER_BLACKLIST.get()) {
            if (blocked.equalsIgnoreCase(root)) return true;
        }
        return false;
    }

    // ── World protection ────────────────────────────────────────────────
    public static final ModConfigSpec.BooleanValue RESPECT_BUILD_PROTECTION;

    static {
        BUILDER.comment(
            "Build protection for powers that place, change or break blocks."
        ).push("world_protection");

        RESPECT_BUILD_PROTECTION = BUILDER
            .comment("When true, the block changes this covers (see ADMIN_CONFIG.md) happen",
                     "only where the power's holder could build by hand: not inside spawn",
                     "protection, outside the world border or in adventure or spectator mode,",
                     "and not where a claim mod (FTB Chunks and similar) cancels the block",
                     "place or break event. Set to false to let powers ignore all of these.")
            .define("respect_build_protection", true);

        BUILDER.pop();
    }

    /** True when block-changing powers honour build rights and claims. True if the config is not loaded yet. */
    public static boolean respectBuildProtection() {
        try {
            return RESPECT_BUILD_PROTECTION.get();
        } catch (IllegalStateException e) {
            return true;
        }
    }

    // ── Taming / scare entity exclusions ────────────────────────────────
    // Global blacklist for the mob-control power family: tame_mob,
    // scare_entities and mobs_ignore_player. Entities listed here can never
    // be tamed, scared or made to ignore a player by ANY power, on top of
    // the boss-tier exclusion (Warden, Ender Dragon, Wither; only
    // mobs_ignore_player's include_boss_tier lifts it) and any per-power
    // entity_blacklist. Shared matching lives in
    // EntityExclusions.

    public static final ModConfigSpec.ConfigValue<List<? extends String>> TAME_SCARE_ENTITY_BLACKLIST;

    static {
        BUILDER.comment(
            "Global entity exclusions for taming and scare powers (tame_mob,",
            "scare_entities, mobs_ignore_player). Listed entities can never be",
            "tamed, scared, or made to ignore a player by any power. The Warden,",
            "Ender Dragon and Wither are excluded without being listed; only a",
            "mobs_ignore_player power with include_boss_tier can opt them back in.",
            "Format: entity ids (e.g. \"minecraft:elder_guardian\") or entity-type",
            "tags (e.g. \"#mymod:untameable\")."
        ).push("entity_exclusions");

        TAME_SCARE_ENTITY_BLACKLIST = BUILDER
            .comment("Entity ids / #tags excluded from all taming and scare powers.")
            .defineList("tame_scare_entity_blacklist",
                List.of(),
                obj -> obj instanceof String);

        BUILDER.pop();
    }

    /**
     * Raw global taming/scare blacklist entries (entity ids and {@code #tags}).
     * Matching is done by {@code EntityExclusions.isConfigBlacklisted}.
     */
    public static List<? extends String> tameScareEntityBlacklist() {
        return TAME_SCARE_ENTITY_BLACKLIST.get();
    }

    public static final ModConfigSpec SPEC = BUILDER.build();

    // ── Parsed dimension restriction cache ──────────────────────────────
    // Rebuilt on each access from the TOML list to keep in sync with config reloads.

    private static volatile Map<String, Set<ResourceKey<Level>>> parsedRestrictions;
    private static volatile List<? extends String> lastRules;
    private static volatile int restrictionsVersionCounter;

    public static boolean isPowerRestrictedInDimension(ResourceLocation powerId, ResourceKey<Level> dimension) {
        Map<String, Set<ResourceKey<Level>>> map = getParsedRestrictions();
        Set<ResourceKey<Level>> denied = map.get(powerId.toString());
        return denied != null && denied.contains(dimension);
    }

    /**
     * Version counter for the dimension-restrictions config. Bumps whenever the rules list
     * content changes. Used by ActiveOriginService's per-player power cache for invalidation.
     */
    public static int restrictionsVersion() {
        // Use the monotonic counter bumped on each config reload rather than
        // hashCode() which has collision risk across different rule sets.
        getParsedRestrictions(); // ensure counter is up to date
        return restrictionsVersionCounter;
    }

    private static Map<String, Set<ResourceKey<Level>>> getParsedRestrictions() {
        List<? extends String> rules = DIMENSION_RESTRICTIONS.get();
        if (parsedRestrictions == null || !rules.equals(lastRules)) {
            Map<String, Set<ResourceKey<Level>>> map = new HashMap<>();
            for (Object raw : rules) {
                Restriction rule = parseRestriction(raw);
                if (rule == null) {
                    com.cyberday1.neoorigins.NeoOrigins.LOGGER.warn("Ignoring invalid dimension restriction: {}", raw);
                    continue;
                }
                map.computeIfAbsent(rule.power(), k -> new HashSet<>()).addAll(rule.dimensions());
            }
            parsedRestrictions = map;
            lastRules = new java.util.ArrayList<>(rules);
            restrictionsVersionCounter++;
        }
        return parsedRestrictions;
    }

    private record Restriction(String power, Set<ResourceKey<Level>> dimensions) {}

    private static boolean validateRestrictionRule(Object obj) {
        return parseRestriction(obj) != null;
    }

    // The config validator and the refresh path must accept exactly the same syntax.
    private static Restriction parseRestriction(Object obj) {
        if (!(obj instanceof String rule)) return null;
        int eq = rule.indexOf('=');
        if (eq < 1) return null;
        String power = rule.substring(0, eq).trim();
        if (power.indexOf(':') < 1 || power.endsWith(":") || ResourceLocation.tryParse(power) == null) return null;
        Set<ResourceKey<Level>> dimensions = new HashSet<>();
        for (String part : rule.substring(eq + 1).split(",", -1)) {
            String name = part.trim();
            if (name.isEmpty() || name.startsWith(":") || name.endsWith(":")) return null;
            var id = ResourceLocation.tryParse(name);
            if (id == null) return null;
            dimensions.add(ResourceKey.create(Registries.DIMENSION, id));
        }
        return new Restriction(power, dimensions);
    }
}
