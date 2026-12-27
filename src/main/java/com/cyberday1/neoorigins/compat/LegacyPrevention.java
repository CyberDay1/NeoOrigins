package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.compat.condition.TargetConditionParser;
import com.cyberday1.neoorigins.network.payload.SyncUnpushableEntitiesPayload;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;

/** Apoli layer suppression and contact rules. Only feature flags travel to other viewers. */
public final class LegacyPrevention {
    private static final Map<ResourceLocation, BiPredicate<ServerPlayer, Entity>> PAIRS = new HashMap<>();
    /** How far around the player to look: far enough to know about an entity before it touches them. */
    private static final double CONTACT_MARGIN = 1.5;
    private static final Map<UUID, Set<Integer>> SENT = new HashMap<>();
    private static boolean anyCollision;

    private LegacyPrevention() {}

    static void clear() {
        PAIRS.clear();
        anyCollision = false;
    }

    static CompatPower.Config features(ResourceLocation id, JsonObject json) {
        var when = OriginsCompatPowerLoader.checkedCondition(json, id.toString());
        var flags = new HashSet<String>();
        if (json.has("feature")) flags.add(feature(json.get("feature").getAsString()));
        if (json.has("features")) {
            for (var element : json.getAsJsonArray("features")) flags.add(feature(element.getAsString()));
        }
        if (flags.isEmpty()) throw new IllegalArgumentException("Missing render feature");
        return CompatPower.Config.builder().capabilities(flags, when::test).build();
    }

    private static String feature(String name) {
        return "hide_feature_" + ResourceLocation.parse(name).getPath();
    }

    static CompatPower.Config collision(ResourceLocation id, JsonObject json) {
        var when = OriginsCompatPowerLoader.checkedCondition(json, id.toString());
        anyCollision = true;
        if (!json.has("bientity_condition")) {
            return CompatPower.Config.builder().capability("prevent_entity_collision", when::test).build();
        }
        var predicate = json.getAsJsonObject("bientity_condition");
        var pair = TargetConditionParser.parsePrevention(predicate, id.toString());
        if (pair == null) throw new IllegalArgumentException("Unsupported collision prevention condition");
        boolean filtered = filtersTarget(predicate);
        PAIRS.put(id, (actor, target) -> (filtered || !(target instanceof Projectile))
            && when.test(actor) && pair.test(actor, target));
        return CompatPower.Config.builder().build();
    }

    // A push suppression on the holder alone must not make all arrows pass through
    // them. Apply projectile contact filtering only to explicit target predicates.
    static boolean filtersTarget(JsonObject condition) {
        String type = com.cyberday1.neoorigins.compat.util.JsonHelpers.canonicalVerb(OriginsFormatDetector.getType(condition));
        if ("neoorigins:target_condition".equals(type)) return true;
        if (!(condition.get("conditions") instanceof JsonArray children) || children.isEmpty()) return false;
        return switch (type) {
            case "neoorigins:and", "neoorigins:all_of" ->
                children.asList().stream().anyMatch(child -> child instanceof JsonObject sub && filtersTarget(sub));
            case "neoorigins:or", "neoorigins:any_of" ->
                children.asList().stream().allMatch(child -> child instanceof JsonObject sub && filtersTarget(sub));
            default -> false;
        };
    }

    /** Each client moves its own player, so it has to know which nearby entities may not push them. */
    public static void syncContacts(ServerPlayer player) {
        var sent = SENT.getOrDefault(player.getUUID(), Set.of());
        if (!anyCollision && sent.isEmpty()) return;
        var now = new HashSet<Integer>();
        if (anyCollision) {
            for (var other : player.level().getEntities(player, player.getBoundingBox().inflate(CONTACT_MARGIN))) {
                if (prevents(player, other)) now.add(other.getId());
            }
        }
        if (now.equals(sent)) return;
        if (now.isEmpty()) SENT.remove(player.getUUID());
        else SENT.put(player.getUUID(), now);
        if (player.connection == null || player.connection.player instanceof net.neoforged.neoforge.common.util.FakePlayer
                || !player.connection.hasChannel(SyncUnpushableEntitiesPayload.TYPE)) return;
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
            new SyncUnpushableEntitiesPayload(List.copyOf(now)));
    }

    public static void clearPlayer(UUID player) {
        SENT.remove(player);
    }

    public static boolean prevents(Entity holder, Entity other) {
        if (holder.level().isClientSide()) {
            return holder instanceof Player self && self.isLocalPlayer()
                && com.cyberday1.neoorigins.client.ClientUnpushableEntities.contains(other.getId());
        }
        if (!(holder instanceof ServerPlayer player)) return false;
        if (!(other instanceof Projectile) && ActiveOriginService.hasCapability(player, "prevent_entity_collision")) return true;
        if (PAIRS.isEmpty()) return false;
        for (var power : ActiveOriginService.allPowers(player)) {
            var test = PAIRS.get(power.id());
            if (test != null && test.test(player, other)) return true;
        }
        return false;
    }
}
