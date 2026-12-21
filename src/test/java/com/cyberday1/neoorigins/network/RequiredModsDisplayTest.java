package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.client.ClientPowerCache;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.network.payload.SyncOriginRegistryPayload;
import com.cyberday1.neoorigins.power.registry.PowerTypes;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealDatapack;
import com.cyberday1.neoorigins.screen.model.OriginDetailViewModel;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.neoforged.neoforge.network.PacketDistributor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RequiredModsDisplayTest {
    private static final ResourceLocation ORIGIN = ResourceLocation.parse("gate_test:sample");
    private static final ResourceLocation GATED = ResourceLocation.parse("gate_test:optional_power");
    private static final ResourceLocation MISSING = ResourceLocation.parse("gate_test:unknown_power");

    private boolean loadedConfig;

    @AfterEach
    void restore() {
        if (loadedConfig) InMemoryConfig.unload(ContentTogglesConfig.SPEC);
        ClientPowerCache.clear();
        RealDatapack.restoreShipped();
    }

    @Test
    void gatedPowersDisappearButUnknownIdsKeepTheirFallback(@TempDir Path pack) throws IOException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        loadedConfig = InMemoryConfig.loadIfAbsent(ContentTogglesConfig.SPEC);
        Path root = pack.resolve("data/gate_test/origins");
        Path optional = Files.createDirectories(root.resolve("powers")).resolve("optional_power.json");
        String definition = """
            {"type":"neoorigins:action_over_time","name":"Optional bonus","interval":40,
             "entity_action":{"type":"neoorigins:heal","amount":1},"required_mods":["absent_test_mod"]}
            """;
        Files.writeString(optional, definition);
        Files.writeString(Files.createDirectories(root.resolve("origins")).resolve("sample.json"), """
            {"name":"Sample","description":"Optional powers","icon":"minecraft:stone","impact":"low",
             "powers":["gate_test:optional_power","gate_test:unknown_power",
                       "neoorigins:wraith_phase","neoorigins:wraith_water_breathing"]}
            """);
        RealDatapack.loadWith(pack);
        assertFalse(PowerDataManager.INSTANCE.hasPower(GATED));
        assertTrue(OriginDataManager.INSTANCE.getOrigin(ORIGIN).powers().contains(GATED));
        ClientPowerCache.set(registry().powers());
        var info = OriginDetailViewModel.computeForPlayer(ORIGIN, false);
        assertTrue(info.powerNames().contains(OriginDetailViewModel.formatPowerId(MISSING)), info.powerNames().toString());
        assertFalse(info.powerNames().contains(OriginDetailViewModel.formatPowerId(GATED)), info.powerNames().toString());
        assertEquals(1, OriginDetailViewModel.resolveTierPowerDisplays(List.of(GATED, MISSING)).size());

        Files.writeString(optional, definition.replace("\"absent_test_mod\"", ""));
        RealDatapack.loadWith(pack);
        ClientPowerCache.set(registry().powers());
        assertTrue(OriginDetailViewModel.compute(ORIGIN, false).powerNames().contains("Optional bonus"));
    }

    private static SyncOriginRegistryPayload registry() {
        var player = PlayerLifecycle.realPlayer();
        when(player.server.registryAccess().registryOrThrow(PowerTypes.REGISTRY_KEY).getKey(any()))
            .thenAnswer(call -> PowerTypes.getId(call.getArgument(0)));
        var captured = ArgumentCaptor.forClass(SyncOriginRegistryPayload.class);
        try (var network = mockStatic(PacketDistributor.class)) {
            PlayerSync.syncRegistryToPlayer(player);
            network.verify(() -> PacketDistributor.sendToPlayer(eq(player), captured.capture()));
        }
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncOriginRegistryPayload.STREAM_CODEC.encode(buffer, captured.getValue());
            return SyncOriginRegistryPayload.STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
    }
}
