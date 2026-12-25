package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.compat.condition.EntityCondition;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Modify the one rest-time sample used by phantom spawning. The saved stat stays untouched. */
public final class InsomniaModifiers {
    private InsomniaModifiers() {}

    record Power(EntityCondition condition, List<Modifier> modifiers) {}
    static final ActiveCompatPowers<Power> ACTIVE = new ActiveCompatPowers<>();

    // Declaration order is execution order. Additive multipliers share a phase base.
    enum Op {
        ADD_BASE_EARLY, MULTIPLY_BASE_ADDITIVE, MULTIPLY_BASE_MULTIPLICATIVE,
        ADD_BASE_LATE, MIN_BASE, MAX_BASE, SET_BASE,
        ADD_TOTAL_EARLY, MULTIPLY_TOTAL_ADDITIVE, MULTIPLY_TOTAL_MULTIPLICATIVE,
        ADD_TOTAL_LATE, MIN_TOTAL, MAX_TOTAL, SET_TOTAL;

        static Op read(String key) {
            return switch (key) {
                case "addition", "add_value", "add_base" -> ADD_BASE_EARLY;
                case "multiply_base", "add_multiplied_base" -> MULTIPLY_BASE_ADDITIVE;
                case "multiply_total", "add_multiplied_total" -> MULTIPLY_TOTAL_MULTIPLICATIVE;
                case "add_total" -> ADD_TOTAL_EARLY;
                default -> valueOf(key.toUpperCase(Locale.ROOT));
            };
        }
    }

    record Modifier(Op operation, double value, String resource, List<Modifier> nested) {
        double amount(ServerPlayer player) {
            double amount = value;
            if (resource != null) {
                int stored = player.getData(CompatAttachments.resourceState()).get(resource, 0);
                amount = ResourceBackingRouter.read(player, resource, stored);
            }
            return nested.isEmpty() ? amount : apply(nested, amount, player);
        }
    }

    static List<Modifier> parse(JsonObject json) {
        return parse(json, 0);
    }

    private static List<Modifier> parse(JsonObject json, int depth) {
        if (depth > 16) throw new IllegalArgumentException("Insomnia modifier nesting exceeds 16");
        List<Modifier> result = new ArrayList<>();
        for (String field : List.of("modifier", "modifiers")) {
            JsonElement entry = json.get(field);
            if (entry == null) continue;
            if (entry.isJsonArray()) {
                for (JsonElement item : entry.getAsJsonArray()) result.add(parseOne(item, depth));
            } else result.add(parseOne(entry, depth));
        }
        if (result.isEmpty()) throw new IllegalArgumentException("Missing insomnia modifier");
        result.sort(Comparator.comparing(Modifier::operation));
        return List.copyOf(result);
    }

    private static Modifier parseOne(JsonElement entry, int depth) {
        JsonObject mod = entry.getAsJsonObject();
        if (mod.has("condition") || !mod.has("operation")) {
            throw new IllegalArgumentException("Expected an operation and a power-level condition");
        }
        Op op = Op.read(mod.get("operation").getAsString());
        JsonElement ref = mod.get("resource");
        if (ref != null && (!ref.isJsonPrimitive() || !ref.getAsJsonPrimitive().isString() || ref.getAsString().isBlank())) {
            throw new IllegalArgumentException("Expected an insomnia resource ID");
        }
        String resource = ref == null ? null : ResourceLocation.parse(ref.getAsString()).toString();
        JsonElement raw = mod.has("value") ? mod.get("value") : mod.get("amount");
        if ((resource == null && raw == null) || raw != null && (!raw.isJsonPrimitive()
                || !raw.getAsJsonPrimitive().isNumber() || !Double.isFinite(raw.getAsDouble()))) {
            throw new IllegalArgumentException("Expected a finite insomnia value or resource");
        }
        var nested = mod.has("modifier") || mod.has("modifiers") ? parse(mod, depth + 1) : List.<Modifier>of();
        return new Modifier(op, raw == null ? 0 : raw.getAsDouble(), resource, nested);
    }

    static double apply(List<Modifier> modifiers, double value, ServerPlayer player) {
        double base = value;
        boolean total = false;
        for (Modifier mod : modifiers) {
            if (!total && mod.operation.compareTo(Op.ADD_TOTAL_EARLY) >= 0) {
                total = true;
                base = value;
            }
            double n = mod.amount(player);
            value = switch (mod.operation) {
                case ADD_BASE_EARLY, ADD_BASE_LATE, ADD_TOTAL_EARLY, ADD_TOTAL_LATE -> value + n;
                case MULTIPLY_BASE_ADDITIVE, MULTIPLY_TOTAL_ADDITIVE -> value + base * n;
                case MULTIPLY_BASE_MULTIPLICATIVE, MULTIPLY_TOTAL_MULTIPLICATIVE -> value * (1 + n);
                case MIN_BASE, MIN_TOTAL -> Math.max(value, n);
                case MAX_BASE, MAX_TOTAL -> Math.min(value, n);
                case SET_BASE, SET_TOTAL -> n;
            };
        }
        return value;
    }

    static boolean zeroOnly(List<Modifier> mods) {
        if (mods.size() != 1) return false;
        Modifier mod = mods.getFirst();
        return mod.operation == Op.MULTIPLY_BASE_ADDITIVE && mod.value == -1
            && mod.resource == null && mod.nested.isEmpty();
    }

    static boolean denySingleZero(ServerPlayer player) {
        var held = ACTIVE.held(player);
        if (held.size() != 1) return false;
        Power power = held.iterator().next();
        return zeroOnly(power.modifiers) && power.condition.test(player);
    }

    public static int ticks(ServerPlayer player, int original) {
        var held = ACTIVE.held(player);
        if (held.isEmpty()) return original;
        List<Modifier> modifiers = new ArrayList<>();
        for (Power power : held) {
            if (power.condition.test(player)) modifiers.addAll(power.modifiers);
        }
        if (modifiers.isEmpty()) return original;
        if (held.size() > 1) modifiers.sort(Comparator.comparing(Modifier::operation));
        double result = apply(modifiers, original, player);
        return Double.isNaN(result) ? original : Math.max(0, (int) result);
    }
}
