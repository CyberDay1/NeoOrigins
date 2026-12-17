package com.cyberday1.neoorigins.smoke;

import com.cyberday1.neoorigins.api.NeoOriginsAPI;
import com.cyberday1.neoorigins.api.origin.SetOriginResult;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.event.PlayerLifecycleEvents;
import com.cyberday1.neoorigins.network.payload.SyncPlayerPowersPayload;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Dedicated-server workload. The fake players are never connected or added to the online list. */
final class GameplayBenchmark {
    private static final String MODE = System.getProperty("neoorigins.bench");
    private static final boolean ORIGINS = Boolean.getBoolean("neoorigins.bench.origin");
    private static final Path ROOT = Path.of(System.getProperty("neoorigins.bench.root"));
    private static final int SAMPLES = Integer.getInteger("neoorigins.bench.samples", 200);
    private static final int WARMUP = 40;
    private static final boolean LONG_LIFECYCLE = Boolean.getBoolean("neoorigins.bench.longLifecycle");
    private static final int[] SIZES = {100, 1000, 5000};
    private static final ResourceLocation OWNER = ResourceLocation.parse("api_smoke:benchmark");
    private static final ResourceLocation LAYER = ResourceLocation.parse("neoorigins:origin");
    private static final ResourceLocation HUMAN = ResourceLocation.parse("neoorigins:human");

    private record Load(int players, int powers) {}
    private static final List<Load> LOADS = List.of(new Load(0, 0), new Load(1, 8), new Load(10, 8),
        new Load(25, 8), new Load(50, 8), new Load(50, 1), new Load(50, 32));

    private final com.sun.management.ThreadMXBean threads =
        (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private final List<ServerPlayer> players = new ArrayList<>();
    private final List<Map<String, Object>> reloads = new ArrayList<>();
    private final List<Map<String, Object>> ticks = new ArrayList<>();
    private final Map<String, List<Long>> lifecycle = new LinkedHashMap<>();
    private final Map<String, List<Long>> lifecycleBytes = new LinkedHashMap<>();
    private MinecraftServer server;
    private int checks, actions, phase, tick;
    private boolean measuring;
    private long start, allocated, cpu, tickStart;
    private int checksBefore, actionsBefore;

    void register() {
        NeoOriginsAPI.registerEntityCondition(ResourceLocation.parse("api_smoke:gate"), Codec.INT.fieldOf("min").codec(),
            (player, min) -> { checks++; return player.fallDistance >= min; });
        NeoOriginsAPI.registerEntityAction(ResourceLocation.parse("api_smoke:score"), Codec.INT.fieldOf("amount").codec(),
            (player, amount) -> actions += amount);
        NeoForge.EVENT_BUS.addListener(this::started);
        NeoForge.EVENT_BUS.addListener(this::pre);
        NeoForge.EVENT_BUS.addListener(this::post);
    }

    private void started(ServerStartedEvent event) {
        server = event.getServer();
        try {
            var expected = Path.of(System.getProperty("neoorigins.bench.classes"));
            // 1.21.1 exposes a virtual union filesystem. Check the loaded resource, not its URL.
            String resource = PlayerLifecycleEvents.class.getName().replace('.', '/') + ".class";
            try (var in = PlayerLifecycleEvents.class.getResourceAsStream("/" + resource)) {
                require(in != null && Arrays.equals(in.readAllBytes(), Files.readAllBytes(expected.resolve(resource))),
                    "wrong runtime classes, expected " + expected);
            }
            if (Boolean.getBoolean("neoorigins.issueChecks")) {
                // A synchronously loaded chunk may still lack a queryable entity section.
                server.overworld().setChunkForced(0, 0, true);
                waitingForChecks = true;
                return;
            }
            require(SAMPLES >= 20 && SAMPLES <= 10000, "benchTicks must be 20..10000");
            require(threads.isThreadAllocatedMemorySupported() && threads.isCurrentThreadCpuTimeSupported(),
                "JDK must support allocation and CPU counters");
            threads.setThreadAllocatedMemoryEnabled(true);
            threads.setThreadCpuTimeEnabled(true);
            Path packs = Path.of(System.getProperty("neoorigins.bench.world"), "datapacks");
            Files.createDirectories(packs);
            for (int size : SIZES) writePack(packs.resolve("bench" + size + ".zip"), size);
            server.getPackRepository().reload();
            reload(0, 0);
        } catch (Throwable e) { fail(e); }
    }

    // All shapes are understood by 2.2.48. New-only parser cases belong in the compatibility suite.
    private static void writePack(Path file, int size) throws IOException {
        String action = "{\"type\":\"api_smoke:score\",\"amount\":1}";
        for (int i = 0; i < 5; i++) {
            action = """
                {"type":"apoli:if_else","condition":{"type":"origins:and","conditions":[
                  {"type":"api_smoke:gate","min":0},{"type":"origins:constant","value":true}]},
                 "if_action":%s,"else_action":{"type":"api_smoke:score","amount":10000}}
                """.formatted(action);
        }
        String landing = "{\"type\":\"apugli:action_on_land\",\"entity_action\":" + action + "}";
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            zip.putNextEntry(new ZipEntry("pack.mcmeta"));
            Files.copy(ROOT.resolve("src/main/resources/pack.mcmeta"), zip);
            if (ORIGINS) {
                for (int count : new int[]{1, 8, 32}) {
                    var ids = new StringJoiner(",");
                    for (int n = 0; n < count; n++) ids.add("\"" + power(n) + "\"");
                    zip.putNextEntry(new ZipEntry("data/bench/origins/origins/set" + count + ".json"));
                    String origin = """
                        {"name":"Benchmark","description":"Landing powers","icon":"minecraft:apple",
                         "impact":"none","powers":[%s]}
                        """.formatted(ids);
                    zip.write(origin.getBytes(StandardCharsets.UTF_8));
                }
            }
            for (int i = 0; i < size; i++) {
                zip.putNextEntry(new ZipEntry("data/bench/powers/p" + i + ".json"));
                String json = i < 32 ? landing : """
                    {"type":"%s:resource","min":0,"max":100,"start_value":4}
                    """.formatted(i % 2 == 0 ? "origins" : "apoli");
                zip.write(json.getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    // JVM-wide deltas include other reload listeners and background work. Sample outside
    // the wall timer so reading the MXBeans and the explicit post-reload GC are excluded.
    private final com.sun.management.OperatingSystemMXBean os =
        (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private final List<java.lang.management.GarbageCollectorMXBean> collectors =
        ManagementFactory.getGarbageCollectorMXBeans();

    private long collectionMillis() {
        long total = 0;
        for (var collector : collectors) {
            long ms = collector.getCollectionTime();
            if (ms < 0) return -1;
            total += ms;
        }
        return total;
    }

    private static long delta(long before, long after) {
        return before < 0 || after < before ? -1 : after - before;
    }

    private void reload(int index, int repetition) {
        boolean afterLarge = index == SIZES.length;
        int size = afterLarge ? SIZES[0] : SIZES[index];
        var packs = new ArrayList<>(server.getPackRepository().getSelectedIds());
        packs.removeIf(p -> p.startsWith("file/bench"));
        packs.add("file/bench" + size + ".zip");
        long gc = collectionMillis();
        long processCpu = os.getProcessCpuTime();
        long totalBytes = threads.getTotalThreadAllocatedBytes();
        long serverCpu = threads.getCurrentThreadCpuTime();
        long begin = System.nanoTime();
        server.reloadResources(packs).whenCompleteAsync((unused, error) -> {
            try {
                long elapsed = System.nanoTime() - begin;
                long serverCpuNs = delta(serverCpu, threads.getCurrentThreadCpuTime());
                long allocatedBytes = delta(totalBytes, threads.getTotalThreadAllocatedBytes());
                long processCpuNs = delta(processCpu, os.getProcessCpuTime());
                long gcMs = delta(gc, collectionMillis());
                if (error != null) throw new IllegalStateException("reload failed", error);
                var powers = PowerDataManager.INSTANCE.getAllPowers();
                long loaded = powers.keySet().stream().filter(k -> k.getNamespace().equals("bench")).count();
                require(loaded == size, "expected " + size + " benchmark powers, loaded " + loaded);
                for (int i = 0; i < size; i++) require(powers.containsKey(power(i)), "missing power " + i);
                // GC and validation are outside the reload timer. Heap is a trend, not a leak detector.
                System.gc();
                reloads.add(Map.of("files", size, "iteration", repetition, "afterLarge", afterLarge, "ns", elapsed,
                    "serverCpuNs", serverCpuNs, "processCpuNs", processCpuNs,
                    "allocatedBytes", allocatedBytes, "gcMs", gcMs,
                    "heapBytes", ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed()));
                if (repetition < 3) reload(index, repetition + 1);
                else if (index + 1 < SIZES.length || (!afterLarge && Boolean.getBoolean("neoorigins.bench.repeatSmall"))) {
                    reload(index + 1, 0);
                }
                else beginGameplay();
            } catch (Throwable e) { fail(e); }
        }, server);
    }

    private static ResourceLocation power(int i) { return ResourceLocation.parse("bench:p" + i); }

    private void beginGameplay() {
        for (int i = 0; i < 50; i++) {
            players.add(FakePlayerFactory.get(server.overworld(), new GameProfile(new UUID(301, i + 1), "Bench" + i)));
        }
        ServerPlayer p = players.getFirst();
        // Exercise new and old lifecycle paths with a non-trivial parent/child grant.
        var managed = ResourceLocation.parse("api_smoke:managed");
        float health = p.getMaxHealth();
        int warmups = LONG_LIFECYCLE ? 2000 : 10;
        int samples = LONG_LIFECYCLE ? 1000 : 50;
        for (int i = -warmups; i < samples; i++) {
            timed("grant", i, () -> NeoOriginsAPI.grantPower(p, managed, OWNER));
            require(p.getMaxHealth() == health + 6, "managed child not granted");
            timed("revoke", i, () -> NeoOriginsAPI.revokePower(p, managed, OWNER));
            require(p.getMaxHealth() == health, "managed child not revoked");
            timed("selectOrigin", i, () -> require(NeoOriginsAPI.setOrigin(p, LAYER, HUMAN) == SetOriginResult.SUCCESS,
                "origin selection failed"));
            timed("respawnHook", i, () -> PlayerLifecycleEvents.onPlayerRespawn(new PlayerEvent.PlayerRespawnEvent(p, false)));
            require(NeoOriginsAPI.getOrigin(p, LAYER).orElseThrow().equals(HUMAN), "respawn lost origin");
            timed("clearOrigin", i, () -> require(NeoOriginsAPI.clearOrigin(p, LAYER), "origin clear failed"));
        }
        nextLoad();
    }

    private void timed(String operation, int iteration, Runnable body) {
        long beforeBytes = bytes();
        long t = System.nanoTime();
        body.run();
        long ns = System.nanoTime() - t;
        long used = bytes() - beforeBytes;
        if (iteration >= 0) {
            lifecycle.computeIfAbsent(operation, k -> new ArrayList<>()).add(ns);
            lifecycleBytes.computeIfAbsent(operation, k -> new ArrayList<>()).add(used);
        }
    }

    private void nextLoad() {
        if (phase == LOADS.size()) { finish(); return; }
        var load = LOADS.get(phase);
        Load previous = phase == 0 ? new Load(0, 0) : LOADS.get(phase - 1);
        for (int i = 0; i < load.players; i++) {
            var p = players.get(i);
            int had = i < previous.players ? previous.powers : 0;
            if (ORIGINS) {
                if (had != load.powers) {
                    var origin = ResourceLocation.parse("bench:set" + load.powers);
                    require(NeoOriginsAPI.setOrigin(p, LAYER, origin) == SetOriginResult.SUCCESS,
                        "could not select " + origin);
                }
            } else {
                for (int n = had; n < load.powers; n++) NeoOriginsAPI.grantPower(p, power(n), OWNER);
                for (int n = load.powers; n < had; n++) NeoOriginsAPI.revokePower(p, power(n), OWNER);
            }
            var ids = ActiveOriginService.activePowerIds(p);
            require(ids.size() == load.powers, "wrong active power count " + ids.size());
            for (int n = 0; n < load.powers; n++) require(ids.contains(power(n)), "wrong power roster");
        }
        tick = -WARMUP;
        measuring = true;
        System.out.println("[Gameplay] " + load);
    }

    private long bytes() { return threads.getThreadAllocatedBytes(Thread.currentThread().threadId()); }

    private void pre(ServerTickEvent.Pre event) {
        if (!measuring) return;
        try {
            tickStart = System.nanoTime();
            var load = LOADS.get(phase);
            checksBefore = checks;
            actionsBefore = actions;
            allocated = bytes();
            cpu = threads.getCurrentThreadCpuTime();
            start = System.nanoTime();
            for (int i = 0; i < load.players; i++) {
                var p = players.get(i);
                p.tickCount++;
                // Prime airborne state first, then stagger one landing per ten ticks per player.
                p.setOnGround(tick != -WARMUP && Math.floorMod(tick - i, 10) == 0);
                PlayerLifecycleEvents.onPlayerTick(new PlayerTickEvent.Pre(p));
                PlayerLifecycleEvents.onPlayerTickPost(new PlayerTickEvent.Post(p));
            }
            long elapsed = System.nanoTime() - start;
            long cpuNs = threads.getCurrentThreadCpuTime() - cpu;
            long bytesUsed = bytes() - allocated;
            int landings = tick == -WARMUP ? 0 : (load.players + 9 - Math.floorMod(tick, 10)) / 10;
            int count = landings * load.powers;
            require(actions - actionsBefore == count && checks - checksBefore == 5 * count,
                "legacy dispatch mismatch: expected " + count + " actions, got " + (actions - actionsBefore)
                    + " and " + (checks - checksBefore) + " checks");
            if (tick >= 0) {
                rows.add(new Sample(elapsed, cpuNs, bytesUsed, count, checks - checksBefore));
            }
        } catch (Throwable e) { fail(e); }
    }

    private record Sample(long hookNs, long cpuNs, long bytes, int actions, int conditions) {}
    private final List<Sample> rows = new ArrayList<>();
    private final List<Long> spans = new ArrayList<>();

    private boolean waitingForChecks;

    private void post(ServerTickEvent.Post event) {
        if (waitingForChecks) {
            try {
                if (!server.overworld().isPositionEntityTicking(new net.minecraft.core.BlockPos(2, 70, 2))) {
                    require(++tick < 200, "test chunk never became active");
                    return;
                }
                waitingForChecks = false;
                ReportChecks.run(server.overworld(), MODE.equals("baseline"));
                ApiSmokeMod.finish(server, null);
            } catch (Throwable e) {
                waitingForChecks = false;
                fail(e);
            }
            return;
        }
        if (!measuring || tickStart == 0) return;
        try {
            if (tick >= 0) spans.add(System.nanoTime() - tickStart);
            tickStart = 0;
            if (++tick < SAMPLES) return;
            measuring = false;
            var load = LOADS.get(phase);
            ticks.add(Map.of("players", load.players, "powers", load.powers, "samples", List.copyOf(rows),
                "preToPostNs", List.copyOf(spans), "payloadBytes", payloadSize(load)));
            rows.clear();
            spans.clear();
            phase++;
            nextLoad();
        } catch (Throwable e) { fail(e); }
    }

    // Model one tracking update with this power set. Fake players have no network transport.
    private int payloadSize(Load load) {
        if (load.players == 0) return 0;
        var powers = new HashMap<ResourceLocation, Boolean>();
        for (int i = 0; i < load.powers; i++) powers.put(power(i), true);
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncPlayerPowersPayload.STREAM_CODEC.encode(buf, new SyncPlayerPowersPayload(
                1, players.getFirst().getUUID(), ORIGINS ? Map.of(LAYER, ResourceLocation.parse("bench:set" + load.powers))
                    : Map.of(), powers, Set.of(), 0));
            return buf.readableBytes();
        } finally { buf.release(); }
    }

    private void finish() {
        try {
            var result = Map.of("mode", MODE, "ownership", ORIGINS ? "origin" : "grant", "baseline", System.getProperty("neoorigins.bench.baseline"),
                "java", System.getProperty("java.version"), "warmup", WARMUP, "ticks", ticks,
                "reloads", reloads, "lifecycle", lifecycle, "lifecycleBytes", lifecycleBytes,
                "longLifecycle", LONG_LIFECYCLE);
            var path = ROOT.resolve("build/gameplay/" + MODE + ".json");
            Files.createDirectories(path.getParent());
            Files.writeString(path, new GsonBuilder().create().toJson(result));
            ApiSmokeMod.finish(server, null);
        } catch (Throwable e) { fail(e); }
    }

    private void fail(Throwable e) {
        measuring = false;
        ApiSmokeMod.finish(server, e);
    }

    private static void require(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException(reason);
    }
}
