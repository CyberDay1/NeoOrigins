package com.cyberday1.neoorigins.network.payload;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** All nearby entities that cannot push the receiving player, replaced whole whenever it changes. */
public record SyncUnpushableEntitiesPayload(List<Integer> entityIds) implements CustomPacketPayload {
    public static final Type<SyncUnpushableEntitiesPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("neoorigins", "sync_unpushable_entities"));

    public static final StreamCodec<FriendlyByteBuf, SyncUnpushableEntitiesPayload> STREAM_CODEC =
        ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()).<FriendlyByteBuf>cast()
            .map(SyncUnpushableEntitiesPayload::new, SyncUnpushableEntitiesPayload::entityIds);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
