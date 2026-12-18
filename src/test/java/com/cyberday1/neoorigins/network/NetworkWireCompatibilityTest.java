package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.network.payload.SyncActivePowersPayload;
import com.cyberday1.neoorigins.network.payload.SyncOriginsPayload;
import com.cyberday1.neoorigins.network.payload.SyncPlayerPowersPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Small protocol 1 fixtures. The expected bytes are independent of the map helpers. */
class NetworkWireCompatibilityTest {
    private static final Identifier LAYER = Identifier.parse("a:l");
    private static final Identifier ORIGIN = Identifier.parse("a:o");
    private static final Identifier POWER = Identifier.parse("a:p");
    private static final Identifier SECOND = Identifier.parse("a:q");

    private static <T> void verify(StreamCodec<FriendlyByteBuf, T> codec, T payload, String hex) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            codec.encode(buf, payload);
            byte[] bytes = new byte[buf.readableBytes()];
            buf.getBytes(buf.readerIndex(), bytes);
            assertArrayEquals(HexFormat.of().parseHex(hex), bytes);
            assertEquals(payload, codec.decode(buf));
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }

    @Test
    void originsKeepTheCompletionFlagAfterTheMap() {
        verify(SyncOriginsPayload.STREAM_CODEC, new SyncOriginsPayload(Map.of(), false), "0000");
        verify(SyncOriginsPayload.STREAM_CODEC, new SyncOriginsPayload(Map.of(LAYER, ORIGIN), true),
            "01" + "03613a6c03613a6f" + "01");
    }

    @Test
    void ownerGetsBothKindsOfGrantLayerAndDisabledPowers() {
        var grants = new LinkedHashMap<Identifier, Optional<Identifier>>();
        grants.put(POWER, Optional.of(LAYER));
        grants.put(SECOND, Optional.empty());
        verify(SyncActivePowersPayload.STREAM_CODEC,
            new SyncActivePowersPayload(Map.of(POWER, false), Set.of("tag"), grants),
            "0103613a7000" + "0103746167" + "0203613a700103613a6c03613a7100");
    }

    @Test
    void observerKeepsEntityUuidOriginsPowersTagsAndTierInOrder() {
        UUID id = UUID.fromString("00112233-4455-6677-8899-aabbccddeeff");
        verify(SyncPlayerPowersPayload.STREAM_CODEC,
            new SyncPlayerPowersPayload(300, id, Map.of(LAYER, ORIGIN), Map.of(POWER, true), Set.of(), 2),
            "ac02" + "00112233445566778899aabbccddeeff" + "0103613a6c03613a6f" + "0103613a7001" + "00" + "02");
    }

    @Test
    void largerRostersKeepTheVarIntCountAndEveryEntry() {
        var layers = new LinkedHashMap<Identifier, Identifier>();
        for (int i = 0; i < 130; i++) layers.put(Identifier.parse("a:layer_" + i), ORIGIN);
        var payload = new SyncOriginsPayload(layers, true);
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncOriginsPayload.STREAM_CODEC.encode(buf, payload);
            assertEquals(0x82, buf.getUnsignedByte(0));
            assertEquals(0x01, buf.getUnsignedByte(1));
            assertEquals(payload, SyncOriginsPayload.STREAM_CODEC.decode(buf));
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }
}
