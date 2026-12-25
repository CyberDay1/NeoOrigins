package com.cyberday1.neoorigins.api.origin;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.PlainTextContents;

public final class ComponentCodecHelper {

    private static final Codec<Component> DECODER = Codec.withAlternative(
        Codec.STRING.xmap(Component::translatable, Component::getString),
        ComponentSerialization.CODEC
    );

    /**
     * Accepts either form, so both shipped origin JSONs and the 2.1 creator's
     * output round-trip: a raw string is treated as a translation key (built-in
     * origins ship {@code "origins.neoorigins.human.name"} and rely on the
     * Language lookup), and any vanilla component JSON object —
     * {@code {"text":"…"}}, {@code {"translate":"…"}}, etc. — decodes through
     * {@link ComponentSerialization#CODEC}. The Origin Creator emits
     * {@code {"text":"…"}} so author-entered names render literally, which used
     * to fail validation with "Not a string".
     *
     * <p>Encoding never resolves a translation: the server sends origins and layers
     * through this codec, and only the client knows which language to show (#189).
     */
    public static final Codec<Component> CODEC = new Codec<>() {
        @Override
        public <T> DataResult<Pair<Component, T>> decode(DynamicOps<T> ops, T input) {
            return DECODER.decode(ops, input);
        }

        @Override
        public <T> DataResult<T> encode(Component component, DynamicOps<T> ops, T prefix) {
            // Vanilla collapses plain text to a bare string, which would decode as a key here.
            if (component.getContents() instanceof PlainTextContents plain
                    && component.getSiblings().isEmpty() && component.getStyle().isEmpty()) {
                return ops.mergeToMap(prefix, ops.createString("text"), ops.createString(plain.text()));
            }
            return ComponentSerialization.CODEC.encode(component, ops, prefix);
        }
    };

    private ComponentCodecHelper() {}
}
