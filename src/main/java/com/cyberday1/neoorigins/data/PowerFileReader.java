package com.cyberday1.neoorigins.data;

import com.cyberday1.neoorigins.NeoOrigins;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Read the two power folders once when the native and compatibility listeners overlap. */
public enum PowerFileReader {
    NATIVE, COMPAT;

    private static final int PREFIX_BYTES = 8192;
    private static final FileToIdConverter CURRENT = FileToIdConverter.json("origins/powers");
    private static final FileToIdConverter LEGACY = FileToIdConverter.json("powers");

    // Only a running scan can be joined. No completed data survives for another reload,
    // even on a failed reload or when the same ResourceManager instance is reused.
    private static final Map<ResourceManager, Pending> RUNNING = new IdentityHashMap<>();
    private record Pending(PowerFileReader owner, Thread thread, CompletableFuture<Batch> peer) {}

    public Map<ResourceLocation, JsonElement> read(ResourceManager resources) {
        Batch files = prepare(resources).join();
        if (this == NATIVE && !files.nativeOnly.isEmpty()) {
            byte[] buffer = new byte[PREFIX_BYTES];
            files.nativeOnly.forEach((file, resource) ->
                readFile(file, LEGACY.fileToId(file), resource, files.powers, buffer));
        }
        return files.powers;
    }

    // The first worker scans inline. A single-threaded executor never waits for unstarted work.
    CompletableFuture<Batch> prepare(ResourceManager resources) {
        Pending mine = new Pending(this, Thread.currentThread(), new CompletableFuture<>());
        Pending first;
        synchronized (RUNNING) {
            first = RUNNING.putIfAbsent(resources, mine);
            if (first != null && first.owner != this && first.thread != mine.thread) {
                RUNNING.remove(resources);
                return first.peer;
            }
        }
        // Same listener or a reentrant resource provider: perform an independent read.
        if (first != null) return CompletableFuture.completedFuture(scan(resources));

        try {
            Batch files = scan(resources);
            boolean joined;
            synchronized (RUNNING) {
                joined = !RUNNING.remove(resources, mine);
            }
            // Both listeners mutate nested objects. Finish the copy before either can start.
            if (joined) mine.peer.complete(files.copy());
            return CompletableFuture.completedFuture(files);
        } catch (Throwable failure) {
            synchronized (RUNNING) {
                RUNNING.remove(resources, mine);
            }
            mine.peer.completeExceptionally(failure);
            throw failure;
        }
    }

    static final class Batch {
        final Map<ResourceLocation, JsonElement> powers = new HashMap<>();
        final Map<ResourceLocation, Resource> nativeOnly = new HashMap<>();

        Batch copy() {
            Batch other = new Batch();
            powers.forEach((id, json) -> other.powers.put(id, json.deepCopy()));
            other.nativeOnly.putAll(nativeOnly);
            return other;
        }
    }

    private Batch scan(ResourceManager resources) {
        Batch result = new Batch();
        scan(resources, CURRENT, result);
        scan(resources, LEGACY, result);
        return result;
    }

    private void scan(ResourceManager resources, FileToIdConverter files, Batch result) {
        byte[] buffer = new byte[PREFIX_BYTES];
        for (var entry : files.listMatchingResources(resources).entrySet()) {
            var file = entry.getKey();
            var id = files.fileToId(file);
            if (result.powers.containsKey(id)) continue;
            // Route B excludes only the mod's own short path. Keep a long-path definition
            // even when a short-path file exists, and allow fallback after a parse error.
            if (files == LEGACY && NeoOrigins.MOD_ID.equals(id.getNamespace())) {
                result.nativeOnly.put(file, entry.getValue());
            } else {
                readFile(file, id, entry.getValue(), result.powers, buffer);
            }
        }
    }

    private void readFile(ResourceLocation file, ResourceLocation id, Resource resource,
                          Map<ResourceLocation, JsonElement> powers, byte[] buffer) {
        try {
            powers.put(id, parse(resource, buffer));
        } catch (Exception e) {
            if (this == COMPAT) NeoOrigins.LOGGER.error("[CompatB] Error reading {}", file, e);
            else NeoOrigins.LOGGER.error("Error reading power file {}", file, e);
        }
    }

    private static JsonElement parse(Resource resource, byte[] buffer) throws IOException {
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
