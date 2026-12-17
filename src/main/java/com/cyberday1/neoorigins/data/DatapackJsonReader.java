package com.cyberday1.neoorigins.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.server.packs.resources.Resource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;

/** One bounded UTF-8 buffer per scan worker. Never retain a resource between reloads. */
final class DatapackJsonReader {
    private final byte[] buffer = new byte[8192];

    JsonElement parse(Resource resource) throws IOException {
        // Preserve reader overrides supplied by mods. Vanilla wraps each tiny file in two
        // large buffers before Gson even sees it. Reuse a bounded prefix for the common case.
        if (resource.getClass() != Resource.class) {
            try (Reader reader = resource.openAsReader()) {
                return JsonParser.parseReader(reader);
            }
        }
        try (var stream = resource.open()) {
            int size = stream.readNBytes(buffer, 0, buffer.length);
            if (size < buffer.length) {
                return JsonParser.parseString(new String(buffer, 0, size, StandardCharsets.UTF_8));
            }
            // Decode the prefix and remainder together, even if a UTF-8 character spans them.
            var all = new SequenceInputStream(new ByteArrayInputStream(buffer), stream);
            return JsonParser.parseReader(new InputStreamReader(all, StandardCharsets.UTF_8));
        }
    }
}
