package com.cyberday1.neoorigins.compat;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;

import java.util.Set;

/** Small, immutable style transported by the existing self and observer capability snapshots. */
public record MermodTailStyle(ResourceLocation texture, int model, int tailColor,
        boolean hasBra, int braColor, boolean hasGradient, int gradientColor, boolean hasGlint, boolean permanent) {
    public static final String PREFIX = "mermod_tail:";

    static MermodTailStyle parse(JsonObject body) {
        var texture = ResourceLocation.parse(body.has("texture")
            ? body.get("texture").getAsString() : "mermod:textures/tail/tail.png");
        int model = body.has("model") ? body.get("model").getAsInt() : 0;
        if (model < 0 || texture.toString().length() > 512) throw new IllegalArgumentException("Invalid tail style");
        return new MermodTailStyle(texture, model, color(body, "tailColor"), flag(body, "hasBra"),
            color(body, "braColor"), flag(body, "hasGradient"), color(body, "gradientColor"),
            flag(body, "hasGlint"), flag(body, "permanent"));
    }

    private static int color(JsonObject json, String field) {
        return json.has(field) ? json.get(field).getAsInt() & 0xffffff : 0xffffff;
    }

    private static boolean flag(JsonObject json, String field) {
        return json.has(field) && json.get(field).getAsBoolean();
    }

    // The capability carries legacy RGB. Mermod renders ARGB, where zero alpha hides the model.
    public int tailArgb() { return 0xff000000 | tailColor; }
    public int braArgb() { return 0xff000000 | braColor; }
    public int gradientArgb() { return 0xff000000 | gradientColor; }

    String tag() {
        int flags = (hasBra ? 1 : 0) | (hasGradient ? 2 : 0) | (hasGlint ? 4 : 0) | (permanent ? 8 : 0);
        return PREFIX + texture + "|" + model + "|" + tailColor + "|" + braColor + "|" + gradientColor + "|" + flags;
    }

    public static String select(Set<String> capabilities) {
        String chosen = null;
        for (String key : capabilities) {
            if (key.startsWith(PREFIX) && (chosen == null || key.compareTo(chosen) < 0)) chosen = key;
        }
        return chosen;
    }

    public static MermodTailStyle decode(String key) {
        if (!key.startsWith(PREFIX) || key.length() > 640) throw new IllegalArgumentException("Invalid tail tag");
        String[] parts = key.substring(PREFIX.length()).split("\\|", -1);
        if (parts.length != 6) throw new IllegalArgumentException("Invalid tail tag");
        int flags = Integer.parseInt(parts[5]);
        return new MermodTailStyle(ResourceLocation.parse(parts[0]), Integer.parseInt(parts[1]),
            Integer.parseInt(parts[2]), (flags & 1) != 0, Integer.parseInt(parts[3]), (flags & 2) != 0,
            Integer.parseInt(parts[4]), (flags & 4) != 0, (flags & 8) != 0);
    }
}
