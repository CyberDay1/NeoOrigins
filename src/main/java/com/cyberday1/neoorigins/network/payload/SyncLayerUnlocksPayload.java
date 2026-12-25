package com.cyberday1.neoorigins.network.payload;

import com.cyberday1.neoorigins.api.origin.OriginCondition;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashSet;
import java.util.Set;

/** Per-player results, separate from the layer definitions shared by an integrated server. */
public record SyncLayerUnlocksPayload(Set<String> passed) implements CustomPacketPayload {
    public static final Type<SyncLayerUnlocksPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("neoorigins", "sync_layer_unlocks"));

    public static final StreamCodec<FriendlyByteBuf, SyncLayerUnlocksPayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> NetworkCodecs.writeStringSet(buf, payload.passed),
        buf -> new SyncLayerUnlocksPayload(NetworkCodecs.readStringSet(buf)));

    public static SyncLayerUnlocksPayload capture(ServerPlayer player, Set<OriginCondition.PlayerCheck> checks) {
        Set<String> passed = new HashSet<>();
        for (var check : checks) {
            if (check.matches(player)) passed.add(check.toJson().toString());
        }
        return new SyncLayerUnlocksPayload(passed);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
