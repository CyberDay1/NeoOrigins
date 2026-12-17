package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.cyberday1.neoorigins.compat.condition.ItemCondition;
import com.cyberday1.neoorigins.compat.condition.ItemConditionParser;
import com.cyberday1.neoorigins.compat.condition.TargetConditionParser;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** One replacement per roll. The virtual entry replays the original raw table in the same context. */
public final class ApoliLoot {
    private ApoliLoot() {}

    static final ActiveCompatPowers<Power> ACTIVE = new ActiveCompatPowers<>();
    private static final ThreadLocal<Roll> CURRENT = new ThreadLocal<>();
    private record Roll(LootContext context, LootTable original) {}

    record Mapping(Pattern pattern, ResourceLocation replacement) {
        boolean matches(ResourceLocation id) {
            return pattern.matcher(id.toString()).matches() || pattern.matcher(id.getPath()).matches()
                || pattern.matcher(id.getNamespace()).matches();
        }
    }

    record Power(List<Mapping> mappings, int priority, EntityCondition holder,
                 BiPredicate<ServerPlayer, Entity> pair, BiPredicate<ServerPlayer, BlockPos> block,
                 ItemCondition tool) {
        ResourceLocation match(ResourceLocation source) {
            for (var mapping : mappings) if (mapping.matches(source)) return mapping.replacement;
            return null;
        }

        boolean allows(ServerPlayer actor, Entity target, LootContext context) {
            if (!holder.test(actor)) return false;
            if (pair != null && (target == null || !pair.test(actor, target))) return false;
            if (block != null) {
                var pos = context.getParamOrNull(LootContextParams.ORIGIN);
                if (pos == null || !block.test(actor, BlockPos.containing(pos))) return false;
            }
            if (tool != null) {
                Object stack = context.getParamOrNull(LootContextParams.TOOL);
                if (!(stack instanceof ItemStack item) || !tool.test(item)) return false;
            }
            return true;
        }
    }

    static List<Mapping> mappings(JsonObject json) {
        var replace = json.getAsJsonObject("replace");
        if (replace == null || replace.size() == 0) throw new IllegalArgumentException("Missing loot replacements");
        var result = new ArrayList<Mapping>();
        for (var entry : replace.entrySet()) {
            var value = entry.getValue();
            if (entry.getKey().isEmpty() || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException("Loot replacements require a pattern and table ID");
            }
            result.add(new Mapping(Pattern.compile(entry.getKey()), ResourceLocation.parse(value.getAsString())));
        }
        return List.copyOf(result);
    }

    static CompatPower.Config compile(String id, JsonObject json, EntityCondition holder) {
        int before = CompatWarningCollector.predicateWarnings();
        var pair = json.has("bientity_condition")
            ? TargetConditionParser.parseBiEntity(json.getAsJsonObject("bientity_condition"), id) : null;
        var block = json.has("block_condition")
            ? OriginsCompatPowerLoader.compileBlockPredicate(json.getAsJsonObject("block_condition"), id) : null;
        var item = json.has("item_condition") ? ItemConditionParser.parse(json.getAsJsonObject("item_condition")) : null;
        if (CompatPolicy.failClosedCount() > 0 || CompatWarningCollector.predicateWarnings() != before
                || (pair == null && json.has("bientity_condition"))
                || (block == null && json.has("block_condition")) || (item == null && json.has("item_condition"))) {
            throw new IllegalArgumentException("Unsupported loot condition, refusing unconditional replacement");
        }
        int priority = json.has("priority") ? json.get("priority").getAsInt() : 0;
        return ACTIVE.bind(id, new Power(mappings(json), priority, holder, pair, block, item));
    }

    private static ServerPlayer actor(LootContext context, Entity target) {
        if (context.getParamOrNull(LootContextParams.ATTACKING_ENTITY) instanceof ServerPlayer player) return player;
        if (context.getParamOrNull(LootContextParams.LAST_DAMAGE_PLAYER) instanceof ServerPlayer player) return player;
        if (target instanceof FishingHook hook && hook.getPlayerOwner() instanceof ServerPlayer player) return player;
        return target instanceof ServerPlayer player ? player : null;
    }

    public static boolean replace(LootTable source, LootContext context, Consumer<ItemStack> output) {
        if (ACTIVE.isEmpty() || !context.getLevel().getServer().isSameThread()) return false;
        Roll previous = CURRENT.get();
        if (previous != null && previous.context == context) return false;
        Entity target = context.getParamOrNull(LootContextParams.THIS_ENTITY);
        ServerPlayer player = actor(context, target);
        if (player == null) return false;
        var held = ACTIVE.held(player);
        if (held.isEmpty()) return false;
        ResourceLocation id = source.getLootTableId();
        if (id == null || id.equals(net.neoforged.neoforge.common.loot.LootTableIdCondition.UNKNOWN_LOOT_TABLE)) return false;
        Power best = null;
        ResourceLocation key = null;
        for (Power power : held) {
            if (best != null && power.priority <= best.priority) continue;
            ResourceLocation replacement = power.match(id);
            if (replacement == null || replacement.equals(id) || !power.allows(player, target, context)) continue;
            best = power;
            key = replacement;
        }
        if (key == null) return false;
        var tableKey = ResourceKey.create(Registries.LOOT_TABLE, key);
        var replacement = context.getResolver().lookup(Registries.LOOT_TABLE)
            .flatMap(tables -> tables.get(tableKey)).map(Holder::value).orElse(null);
        if (replacement == null || replacement == source || replacement == LootTable.EMPTY) {
            NeoOrigins.LOGGER.debug("Missing loot replacement {} for {}, keeping the original", key, id);
            return false;
        }
        CURRENT.set(new Roll(context, source));
        try {
            replacement.getRandomItemsRaw(context, output);
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
        return true;
    }

    public static boolean original(ResourceLocation name, LootContext context, Consumer<ItemStack> output) {
        if (!"neoorigins".equals(name.getNamespace()) || !"apoli_original".equals(name.getPath())) return false;
        Roll roll = CURRENT.get();
        if (roll == null || roll.context != context) return false;
        roll.original.getRandomItemsRaw(context, output);
        return true;
    }
}
