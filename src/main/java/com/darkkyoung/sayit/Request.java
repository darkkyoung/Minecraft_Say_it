package com.darkkyoung.sayit;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Only a registry key crosses the network. No transcript, coordinates or audio. */
record Request(String id) implements CustomPacketPayload {
    static final Type<Request> TYPE = new Type<>(Identifier.fromNamespaceAndPath("sayit","erase"));
    static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC =
        StreamCodec.ofMember((r,b)->b.writeUtf(r.id,128), b->new Request(b.readUtf(128)));
    @Override public Type<Request> type() { return TYPE; }
}
