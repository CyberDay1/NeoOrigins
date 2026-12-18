package com.cyberday1.neoorigins.network.payload;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Optional companion to a full bar sync. Only the HUD editor consumes these
 * placeholders. Reuse the normal bar codec without changing its wire format.
 */
public record SyncResourcePreviewsPayload(SyncResourcePayload bars) implements CustomPacketPayload {
    public static final Type<SyncResourcePreviewsPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("neoorigins", "sync_resource_previews"));

    public static final StreamCodec<FriendlyByteBuf, SyncResourcePreviewsPayload> STREAM_CODEC =
        SyncResourcePayload.STREAM_CODEC.map(SyncResourcePreviewsPayload::new, SyncResourcePreviewsPayload::bars);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
