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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/** Read the two power folders once when the native and compatibility listeners overlap. */
public enum PowerFileReader {
    NATIVE, COMPAT;

    private static final int PREFIX_BYTES = 8192;
    private static final FileToIdConverter CURRENT = FileToIdConverter.json("origins/powers");
    private static final FileToIdConverter LEGACY = FileToIdConverter.json("powers");

    // Only a running scan can be joined. No completed data survives for another reload,
    // even on a failed reload or when the same ResourceManager instance is reused.
    private static final Map<ResourceManager, Pending> RUNNING = new IdentityHashMap<>();
    private record Pending(PowerFileReader owner, Thread thread, Read peer) {}

    // Only the peer waits for a work offer. A null offer means the scan stays serial.
    record Read(CompletableFuture<Runnable> work, CompletableFuture<Batch> result) {
        Read() {
            this(new CompletableFuture<>(), new CompletableFuture<>());
        }

        Batch join() {
            Runnable task = work.join();
            if (task != null) task.run();
            return result.join();
        }

        static Read done(Batch files) {
            return new Read(CompletableFuture.completedFuture(null), CompletableFuture.completedFuture(files));
        }
    }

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
    Read prepare(ResourceManager resources) {
        Pending mine = new Pending(this, Thread.currentThread(), new Read());
        Pending first;
        synchronized (RUNNING) {
            first = RUNNING.putIfAbsent(resources, mine);
            if (first != null && first.owner != this && first.thread != mine.thread) {
                RUNNING.remove(resources);
                return first.peer;
            }
        }
        // Same listener or a reentrant resource provider: perform an independent read.
        if (first != null) return Read.done(scan(resources, null));

        try {
            Batch files = scan(resources, mine.peer);
            boolean joined;
            synchronized (RUNNING) {
                joined = !RUNNING.remove(resources, mine);
            }
            // Both listeners mutate nested objects. Finish the copy before either can start.
            if (joined) mine.peer.result.complete(files.copy());
            return Read.done(files);
        } catch (Throwable failure) {
            synchronized (RUNNING) {
                RUNNING.remove(resources, mine);
            }
            mine.peer.work.complete(null);
            mine.peer.result.completeExceptionally(failure);
            throw failure;
        }
    }

    static final class Batch {
        final Map<ResourceLocation, JsonElement> powers;
        final Map<ResourceLocation, Resource> nativeOnly = new HashMap<>();

        Batch() {
            this(new HashMap<>());
        }

        Batch(Map<ResourceLocation, JsonElement> powers) {
            this.powers = powers;
        }

        Batch copy() {
            Batch other = new Batch();
            powers.forEach((id, json) -> other.powers.put(id, json.deepCopy()));
            other.nativeOnly.putAll(nativeOnly);
            return other;
        }
    }

    private Batch scan(ResourceManager resources, Read peer) {
        Batch result = new Batch();
        var current = CURRENT.listMatchingResources(resources).entrySet();
        if (peer != null && current.size() > 1) {
            // Both listeners need the long path. FutureTask.run claims the tail only once,
            // so the owner can finish it inline if the other listener never starts.
            // Preserve encounter order when merging and resolve duplicates only afterwards.
            var entries = new ArrayList<>(current);
            int mid = entries.size() / 2;
            Batch tail = new Batch(new LinkedHashMap<>());
            var task = new FutureTask<Void>(() -> scan(entries.subList(mid, entries.size()), CURRENT, tail), null);
            peer.work.complete(task);
            try {
                scan(entries.subList(0, mid), CURRENT, result);
            } finally {
                finish(task);
            }
            result.powers.putAll(tail.powers);
        } else {
            if (peer != null) peer.work.complete(null);
            scan(current, CURRENT, result);
        }
        scan(LEGACY.listMatchingResources(resources).entrySet(), LEGACY, result);
        return result;
    }

    private static void finish(FutureTask<Void> task) {
        task.run();
        try {
            task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CompletionException(e);
        } catch (ExecutionException e) {
            throw new CompletionException(e.getCause());
        }
    }

    private void scan(Iterable<Map.Entry<ResourceLocation, Resource>> entries, FileToIdConverter files, Batch result) {
        byte[] buffer = new byte[PREFIX_BYTES];
        for (var entry : entries) {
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
