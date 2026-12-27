package com.cyberday1.neoorigins.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.cyberday1.neoorigins.rig.RealDatapack;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** An origin that takes no fall damage gains nothing from a tier that reduces it. */
class TierFallDamageTest {
    private static final Path DATA = RealDatapack.projectPath("src/main/resources/data/neoorigins/origins");

    private static JsonObject read(Path file) throws Exception {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    private static JsonObject power(String id) throws Exception {
        Path file = DATA.resolve("powers/" + id.substring(id.indexOf(':') + 1) + ".json");
        return Files.exists(file) ? read(file) : new JsonObject();
    }

    private static boolean is(JsonObject json, String field, String value) {
        return json.has(field) && json.get(field).isJsonPrimitive() && value.equalsIgnoreCase(json.get(field).getAsString());
    }

    @Test
    void noTierReducesFallDamageThatIsAlreadyPrevented() throws Exception {
        List<String> useless = new ArrayList<>();
        try (var files = Files.list(DATA.resolve("origins"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                var origin = read(file);
                if (!origin.has("tier_powers")) continue;
                boolean immune = false;
                for (var id : origin.getAsJsonArray("powers")) immune |= is(power(id.getAsString()), "action", "FALL_DAMAGE");
                if (!immune) continue;
                for (var tier : origin.getAsJsonArray("tier_powers")) {
                    for (var id : tier.getAsJsonObject().getAsJsonArray("add")) {
                        var power = power(id.getAsString());
                        if (is(power, "damage_type", "fall") || is(power, "action", "FALL_DAMAGE")) useless.add(id.getAsString());
                    }
                }
            }
        }
        assertEquals(List.of(), useless);
    }
}
