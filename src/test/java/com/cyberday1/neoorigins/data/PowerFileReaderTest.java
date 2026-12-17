package com.cyberday1.neoorigins.data;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PowerFileReaderTest {
    @Test
    void bothListenersPreferTheLongPathAndKeepIndependentLegacyBodies() {
        ResourceManager resources = mock(ResourceManager.class);
        var current = file("neoorigins:nothing");
        var legacy = file("apugli:action_on_jump");
        when(resources.listResources(eq("origins/powers"), any())).thenReturn(Map.of(
            ResourceLocation.parse("old:origins/powers/conflict.json"), current,
            ResourceLocation.parse("neoorigins:origins/powers/own.json"), current));
        when(resources.listResources(eq("powers"), any())).thenReturn(Map.of(
            ResourceLocation.parse("old:powers/conflict.json"), legacy,
            ResourceLocation.parse("old:powers/nested/leap.json"), legacy,
            ResourceLocation.parse("neoorigins:powers/short.json"), legacy));

        var nativeRead = PowerFileReader.NATIVE.read(resources);
        var compatRead = PowerFileReader.COMPAT.read(resources);
        var leap = ResourceLocation.parse("old:nested/leap");
        for (var result : java.util.List.of(nativeRead, compatRead)) {
            assertEquals("neoorigins:nothing", result.get(ResourceLocation.parse("old:conflict"))
                .getAsJsonObject().get("type").getAsString());
            assertTrue(result.containsKey(ResourceLocation.parse("neoorigins:own")));
            assertEquals("apugli:action_on_jump", result.get(leap).getAsJsonObject().get("type").getAsString());
        }
        assertNotSame(nativeRead.get(leap), compatRead.get(leap));
        assertTrue(nativeRead.containsKey(ResourceLocation.parse("neoorigins:short")));
        assertFalse(compatRead.containsKey(ResourceLocation.parse("neoorigins:short")));
    }

    @Test
    void overlappingListenersReadOnceAndGetIndependentTrees() throws Exception {
        for (PowerFileReader first : PowerFileReader.values()) {
            var second = first == PowerFileReader.NATIVE ? PowerFileReader.COMPAT : PowerFileReader.NATIVE;
            var started = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var resources = mock(ResourceManager.class);
            var path = ResourceLocation.parse("pack:powers/legacy.json");
            var id = ResourceLocation.parse("pack:legacy");
            var opens = new AtomicInteger();
            var body = new AtomicReference<>("""
                {"type":"apugli:multiple","nested":{"type":"apoli:resource","values":[1]}}
                """);
            var resource = new Resource(mock(PackResources.class), () -> {
                opens.incrementAndGet();
                started.countDown();
                awaitRelease(release);
                return new ByteArrayInputStream(body.get().getBytes(StandardCharsets.UTF_8));
            });
            when(resources.listResources(eq("powers"), any())).thenReturn(Map.of(path, resource));

            try (var pool = Executors.newSingleThreadExecutor()) {
                var worker = pool.submit(() -> first.read(resources));
                try {
                    assertTrue(started.await(10, TimeUnit.SECONDS));
                    var peer = second.prepare(resources);
                    assertFalse(peer.result().isDone());
                    release.countDown();
                    var left = worker.get(10, TimeUnit.SECONDS).get(id).getAsJsonObject();
                    var right = peer.result().get(10, TimeUnit.SECONDS).powers.get(id).getAsJsonObject();
                    assertEquals(1, opens.get());
                    left.getAsJsonObject("nested").getAsJsonArray("values").add(2);
                    assertEquals(1, right.getAsJsonObject("nested").getAsJsonArray("values").size());
                    right.addProperty("type", "origins:multiple");
                    assertEquals("apugli:multiple", left.get("type").getAsString());
                } finally {
                    release.countDown();
                }
            }

            body.set("{\"type\":\"origins:resource\"}");
            var edited = second.read(resources).get(id).getAsJsonObject();
            assertEquals("origins:resource", edited.get("type").getAsString());
            assertEquals(2, opens.get());
        }
    }

    @Test
    void bothWorkersReadDifferentLongFilesOnceBeforeShortPathFallback() throws Exception {
        var resources = mock(ResourceManager.class);
        var first = ResourceLocation.parse("pack:origins/powers/a.json");
        var second = ResourceLocation.parse("pack:origins/powers/b.json");
        var started = new CountDownLatch(2);
        var opens = new AtomicInteger();
        var provider = mock(PackResources.class);
        var resource = new Resource(provider, () -> {
            opens.incrementAndGet();
            started.countDown();
            awaitRelease(started);
            return new ByteArrayInputStream("{\"type\":\"apoli:resource\"}".getBytes(StandardCharsets.UTF_8));
        });
        var duplicate = new Resource(provider, () -> { throw new AssertionError("short duplicate opened"); });
        when(resources.listResources(eq("origins/powers"), any())).thenReturn(Map.of(first, resource, second, resource));
        when(resources.listResources(eq("powers"), any())).thenReturn(Map.of(
            ResourceLocation.parse("pack:powers/b.json"), duplicate,
            ResourceLocation.parse("neoorigins:powers/own.json"), file("neoorigins:nothing")));

        try (var pool = Executors.newFixedThreadPool(2)) {
            var nativeRead = pool.submit(() -> PowerFileReader.NATIVE.read(resources));
            var compatRead = pool.submit(() -> PowerFileReader.COMPAT.read(resources));
            var left = nativeRead.get(15, TimeUnit.SECONDS);
            var right = compatRead.get(15, TimeUnit.SECONDS);
            assertEquals(2, opens.get());
            for (var id : java.util.List.of(ResourceLocation.parse("pack:a"), ResourceLocation.parse("pack:b"))) {
                assertEquals("apoli:resource", right.get(id).getAsJsonObject().get("type").getAsString());
                assertNotSame(left.get(id), right.get(id));
            }
            assertEquals(3, left.size());
            assertEquals(2, right.size());
        }
    }

    @Test
    void failedScanReleasesItsPeerAndDoesNotPoisonRetry() throws Exception {
        var resources = mock(ResourceManager.class);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(resources.listResources(eq("origins/powers"), any())).thenAnswer(call -> {
            started.countDown();
            awaitRelease(release);
            throw new IllegalStateException("broken pack");
        }).thenReturn(Map.of(ResourceLocation.parse("pack:origins/powers/restored.json"), file("origins:resource")));
        try (var pool = Executors.newSingleThreadExecutor()) {
            var worker = pool.submit(() -> PowerFileReader.COMPAT.read(resources));
            try {
                assertTrue(started.await(10, TimeUnit.SECONDS));
                var peer = PowerFileReader.NATIVE.prepare(resources);
                release.countDown();
                var ownerError = assertThrows(ExecutionException.class, () -> worker.get(10, TimeUnit.SECONDS));
                var peerError = assertThrows(ExecutionException.class, () -> peer.result().get(10, TimeUnit.SECONDS));
                assertSame(ownerError.getCause(), peerError.getCause());
            } finally {
                release.countDown();
            }
        }
        assertTrue(PowerFileReader.NATIVE.read(resources).containsKey(ResourceLocation.parse("pack:restored")));
    }

    @Test
    void invalidLongPathStillFallsBackToReadableShortPath() {
        var resources = mock(ResourceManager.class);
        var invalid = new Resource(mock(PackResources.class), () -> new ByteArrayInputStream(new byte[]{'{'}));
        when(resources.listResources(eq("origins/powers"), any())).thenReturn(Map.of(
            ResourceLocation.parse("pack:origins/powers/duplicate.json"), invalid));
        when(resources.listResources(eq("powers"), any())).thenReturn(Map.of(
            ResourceLocation.parse("pack:powers/duplicate.json"), file("apoli:resource")));
        for (var reader : PowerFileReader.values()) {
            assertEquals("apoli:resource", reader.read(resources).get(ResourceLocation.parse("pack:duplicate"))
                .getAsJsonObject().get("type").getAsString());
        }
    }

    @Test
    void longUtf8FilesAndCustomReaderOverridesKeepTheirContents() {
        var resources = mock(ResourceManager.class);
        // Split a multi-byte codepoint across the small-file boundary.
        String prefix = "{\"name\":\"";
        String name = "x".repeat(8191 - prefix.length()) + "€雪";
        var longFile = new Resource(mock(PackResources.class), () -> new ByteArrayInputStream(
            (prefix + name + "\"}").getBytes(StandardCharsets.UTF_8)));
        var custom = new Resource(mock(PackResources.class), () -> {
            throw new AssertionError("custom reader bypassed");
        }) {
            @Override public java.io.BufferedReader openAsReader() {
                return new java.io.BufferedReader(new java.io.StringReader("{\"type\":\"addon:custom\"}"));
            }
        };
        when(resources.listResources(eq("powers"), any())).thenReturn(Map.of(
            ResourceLocation.parse("pack:powers/long.json"), longFile,
            ResourceLocation.parse("pack:powers/custom.json"), custom));
        var result = PowerFileReader.NATIVE.read(resources);
        assertEquals(name, result.get(ResourceLocation.parse("pack:long")).getAsJsonObject().get("name").getAsString());
        assertEquals("addon:custom", result.get(ResourceLocation.parse("pack:custom")).getAsJsonObject().get("type").getAsString());
    }

    private static void awaitRelease(CountDownLatch release) {
        try {
            assertTrue(release.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    @Test
    void onlyThePublishedClassesExCounterIsRepairedAndValidOverridesWin() {
        String broken = """
            {
              "type": "neoorigins:variable",
              "start": 0,
              "min": 0,
              "max": 1000
              "hidden": true
            }""";
        var file = ResourceLocation.parse("origins_classes_ex:origins/powers/kill_count_two.json");
        var id = ResourceLocation.parse("origins_classes_ex:kill_count_two");
        for (var reader : PowerFileReader.values()) {
            var resources = mock(ResourceManager.class);
            when(resources.listResources(eq("origins/powers"), any())).thenReturn(Map.of(
                file, raw(broken.replace("\n", "\r\n")),
                ResourceLocation.parse("other:origins/powers/kill_count_two.json"), raw(broken)));
            var powers = reader.read(resources);
            assertEquals(1, powers.size());
            assertEquals(com.google.gson.JsonParser.parseString(broken.replace("1000", "1000,")), powers.get(id));

            when(resources.listResources(eq("origins/powers"), any())).thenReturn(Map.of(
                file, raw(broken.replace("1000", "2000"))));
            assertFalse(reader.read(resources).containsKey(id));
            when(resources.listResources(eq("origins/powers"), any())).thenReturn(Map.of(
                file, raw(" ".repeat(512) + broken.replace("1000", "2000,"))));
            assertEquals(2000, reader.read(resources).get(id).getAsJsonObject().get("max").getAsInt());
        }
    }

    private static Resource raw(String text) {
        return new Resource(mock(PackResources.class), () ->
            new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static Resource file(String type) {
        byte[] json = ("{\"type\":\"" + type + "\"}").getBytes(StandardCharsets.UTF_8);
        return new Resource(mock(PackResources.class), () -> new ByteArrayInputStream(json));
    }

    @Test
    void singularPowersOnlyFillGapsAndNeverStealNestedOrigins() {
        ResourceManager resources = mock(ResourceManager.class);
        when(resources.listResources(eq("powers"), any())).thenReturn(Map.of(
            ResourceLocation.parse("pack:powers/a.json"), file("origins:resource")));
        when(resources.listResources(eq("origins/power"), any())).thenReturn(Map.of(
            ResourceLocation.parse("pack:origins/power/a.json"), file("other:loser"),
            ResourceLocation.parse("pack:origins/power/b.json"), file("apoli:active_self"),
            ResourceLocation.parse("pack:origins/power/nested.json"), new Resource(mock(PackResources.class),
                () -> new ByteArrayInputStream("{\"powers\":[]}".getBytes(StandardCharsets.UTF_8)))));
        for (var reader : PowerFileReader.values()) {
            var result = reader.read(resources);
            assertEquals(2, result.size());
            assertEquals("origins:resource", result.get(ResourceLocation.parse("pack:a")).getAsJsonObject().get("type").getAsString());
            assertTrue(result.containsKey(ResourceLocation.parse("pack:b")));
        }
    }

    @Test
    void legacyPowerAndResourceReferencesUseThePackNamespaceInBothReaders() {
        ResourceManager resources = mock(ResourceManager.class);
        String power = """
            {"type":"apoli:multiple","trigger":{"type":"origins:active_self","entity_action":{
              "type":"origins:and","actions":[
                {"type":"origins:revoke_power","power":"*:optional/sit"},
                {"type":"apoli:change_resource","resource":"*:fox/timer"},
                {"type":"origins:trigger_cooldown","power":"*:*_timer"},
                {"type":"origins:execute_command","command":"say *:fox/timer"},
                {"type":"addon:custom","power":"*:literal"},
                {"type":"origins:grant_power","power":"other:explicit"}]}},
              "bonus":{"type":"origins:modifier","modifier":{"operation":"addition","resource":"*:bonus"}}}
            """;
        var file = new Resource(mock(PackResources.class),
            () -> new ByteArrayInputStream(power.getBytes(StandardCharsets.UTF_8)));
        when(resources.listResources(eq("powers"), any())).thenReturn(Map.of(ResourceLocation.parse("pack:powers/fox.json"), file));
        for (var reader : PowerFileReader.values()) {
            var root = reader.read(resources).get(ResourceLocation.parse("pack:fox")).getAsJsonObject();
            var actions = root.getAsJsonObject("trigger").getAsJsonObject("entity_action").getAsJsonArray("actions");
            assertEquals("pack:optional/sit", actions.get(0).getAsJsonObject().get("power").getAsString());
            assertEquals("pack:fox/timer", actions.get(1).getAsJsonObject().get("resource").getAsString());
            assertEquals("*:*_timer", actions.get(2).getAsJsonObject().get("power").getAsString());
            assertEquals("say *:fox/timer", actions.get(3).getAsJsonObject().get("command").getAsString());
            assertEquals("*:literal", actions.get(4).getAsJsonObject().get("power").getAsString());
            assertEquals("other:explicit", actions.get(5).getAsJsonObject().get("power").getAsString());
            assertEquals("pack:bonus", root.getAsJsonObject("bonus").getAsJsonObject("modifier").get("resource").getAsString());
        }
    }
}
