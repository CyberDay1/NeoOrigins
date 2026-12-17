package com.cyberday1.neoorigins.client;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.MermodTailStyle;
import net.minecraft.resources.ResourceLocation;

import java.lang.reflect.Constructor;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Called only from Mermod's client renderer. No optional class appears in shared method signatures. */
public final class MermodTailBridge {
    private static final Map<String, Object> STYLES = new HashMap<>();
    private static Constructor<?> constructor;
    private static boolean unavailable;

    private MermodTailBridge() {}

    public static Object style(UUID player) {
        if (unavailable) return null;
        String tag = MermodTailStyle.select(ClientPlayerPowers.capabilities(player));
        if (tag == null) return null;
        Object current = STYLES.get(tag);
        if (current != null) return current;
        try {
            var style = MermodTailStyle.decode(tag);
            if (constructor == null) {
                constructor = Class.forName("io.github.thatpreston.mermod.client.render.TailStyle")
                    .getConstructor(ResourceLocation.class, int.class, int.class, boolean.class,
                        int.class, boolean.class, int.class, boolean.class, boolean.class);
            }
            Object result = constructor.newInstance(style.texture(), style.model(), style.tailColor(),
                style.hasBra(), style.braColor(), style.hasGradient(), style.gradientColor(),
                style.hasGlint(), style.permanent());
            if (STYLES.size() >= 128) STYLES.clear();
            STYLES.put(tag, result);
            return result;
        } catch (ReflectiveOperationException | LinkageError e) {
            unavailable = true;
            NeoOrigins.LOGGER.warn("Mermod's tail renderer has an incompatible style API", e);
        } catch (RuntimeException malformed) {
            // An unknown or malformed capability must never break rendering.
        }
        return null;
    }
}
