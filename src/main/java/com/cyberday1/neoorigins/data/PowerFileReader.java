package com.cyberday1.neoorigins.data;

import com.cyberday1.neoorigins.NeoOrigins;
import com.cyberday1.neoorigins.compat.ClassesExCounter;
import com.cyberday1.neoorigins.compat.CompatTranslationLog;
import com.cyberday1.neoorigins.compat.OriginsMultipleExpander;
import com.google.gson.JsonParser;
import com.google.gson.JsonElement;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/** Read the power folders once when the native and compatibility listeners overlap. */
public enum PowerFileReader {
    NATIVE, COMPAT;

    private static final FileToIdConverter CURRENT = FileToIdConverter.json("origins/powers");
    private static final FileToIdConverter LEGACY = FileToIdConverter.json("powers");

    private static final FileToIdConverter SINGULAR = FileToIdConverter.json("origins/power");

    // Preparation runs in parallel before the apply-time log is open. Carry issues with
    // their own batch, including the shared reader's copy, and publish only from NATIVE.
    private static final class Definitions extends HashMap<ResourceLocation, JsonElement> {
        final Issues issues = new Issues();
    }

    private static final class Issues {
        final ArrayList<String> notes = new ArrayList<>();
        final Map<ResourceLocation, String> errors = new HashMap<>();
    }

    static void reportIssues(Map<ResourceLocation, JsonElement> files) {
        if (files instanceof Definitions defs) {
            defs.issues.notes.forEach(CompatTranslationLog::note);
            defs.issues.errors.forEach(CompatTranslationLog::fail);
        }
    }

    /** Query only the requested ID. Resource stacks are ordered low to high by Minecraft. */
    public static java.util.List<String> sources(ResourceManager resources, ResourceLocation id) {
        var lines = new ArrayList<String>();
        for (var converter : java.util.List.of(CURRENT, LEGACY, SINGULAR)) {
            if (converter == SINGULAR && NeoOrigins.MOD_ID.equals(id.getNamespace())) continue;
            var path = converter.idToFile(id);
            var stack = resources.getResourceStack(path);
            if (stack.isEmpty()) continue;
            var packs = stack.stream().map(Resource::sourcePackId).toList();
            lines.add(path + " (low to high) " + String.join(" -> ", packs));
        }
        return lines;
    }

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
            var json = new DatapackJsonReader();
            files.nativeOnly.forEach((file, resource) ->
                readFile(file, LEGACY.fileToId(file), resource, files, json));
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
        final Issues issues;
        final Map<ResourceLocation, Resource> nativeOnly = new HashMap<>();

        Batch() {
            this(new Definitions());
        }

        Batch(Map<ResourceLocation, JsonElement> powers) {
            this.powers = powers;
            this.issues = powers instanceof Definitions defs ? defs.issues : new Issues();
        }

        void copyIssues(Batch from) {
            issues.notes.addAll(from.issues.notes);
            issues.errors.putAll(from.issues.errors);
        }

        Batch copy() {
            Batch other = new Batch();
            powers.forEach((id, json) -> other.powers.put(id, json.deepCopy()));
            other.copyIssues(this);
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
            result.copyIssues(tail);
            result.powers.putAll(tail.powers);
        } else {
            if (peer != null) peer.work.complete(null);
            scan(current, CURRENT, result);
        }
        scan(LEGACY.listMatchingResources(resources).entrySet(), LEGACY, result);
        scan(SINGULAR.listMatchingResources(resources).entrySet(), SINGULAR, result);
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
        var json = new DatapackJsonReader();
        for (var entry : entries) {
            var file = entry.getKey();
            var id = files.fileToId(file);
            if (files == SINGULAR && NeoOrigins.MOD_ID.equals(id.getNamespace())) continue;
            if (result.powers.containsKey(id)) {
                result.issues.notes.add("[SHADOWED] " + id + " ignored " + file + " from "
                    + entry.getValue().sourcePackId() + " because a preferred path already supplied the ID");
                continue;
            }
            // Route B excludes only the mod's own short path. Keep a long-path definition
            // even when a short-path file exists, and allow fallback after a parse error.
            if (files == LEGACY && NeoOrigins.MOD_ID.equals(id.getNamespace())) {
                result.nativeOnly.put(file, entry.getValue());
            } else {
                readFile(file, id, entry.getValue(), result, json);
            }
        }
    }

    static boolean isSingularPower(JsonElement body) {
        return body.isJsonObject() && body.getAsJsonObject().has("type")
            && !body.getAsJsonObject().has("powers");
    }

    private static final ResourceLocation CLASSES_EX_COUNTER =
        ResourceLocation.fromNamespaceAndPath(ClassesExCounter.NAMESPACE, ClassesExCounter.PATH);

    private static JsonElement readCounter(Resource resource, Batch batch) throws IOException {
        // Peek at a bounded prefix of this one file. Preserve custom readers and pack priority.
        try (var reader = resource.openAsReader()) {
            reader.mark(ClassesExCounter.LIMIT + 1);
            var text = new StringBuilder();
            int c;
            while (text.length() < ClassesExCounter.LIMIT && (c = reader.read()) != -1) text.append((char) c);
            String corrected = ClassesExCounter.repair(text.toString());
            if (corrected != null) {
                batch.issues.notes.add("[REPAIRED] " + CLASSES_EX_COUNTER + " from " + resource.sourcePackId()
                    + " (Classes Ex 1.0.1 missing comma)");
                return JsonParser.parseString(corrected);
            }
            reader.reset();
            return JsonParser.parseReader(reader);
        }
    }

    private void readFile(ResourceLocation file, ResourceLocation id, Resource resource,
                          Batch batch, DatapackJsonReader json) {
        try {
            JsonElement body = CLASSES_EX_COUNTER.equals(file) ? readCounter(resource, batch) : json.parse(resource);
            if (file.getPath().startsWith("origins/power/")) {
                if (!isSingularPower(body)) return;
                batch.issues.notes.add("[LEGACY PATH] " + id + " from " + file);
            }
            if (!body.isJsonObject()) batch.issues.errors.put(id, file + " expected a power object");
            else OriginsMultipleExpander.resolveRelativePowerIds(body.getAsJsonObject(), id.getNamespace());
            batch.powers.put(id, body);
        } catch (Exception e) {
            batch.issues.errors.put(id, file + " from " + resource.sourcePackId() + " " + e);
            if (this == COMPAT) NeoOrigins.LOGGER.error("[CompatB] Error reading {}", file, e);
            else NeoOrigins.LOGGER.error("Error reading power file {}", file, e);
        }
    }
}
