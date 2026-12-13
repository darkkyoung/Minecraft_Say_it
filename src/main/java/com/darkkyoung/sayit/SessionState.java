package com.darkkyoung.sayit;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

record SessionState(String state) implements CustomPacketPayload {
    static final Type<SessionState> TYPE=new Type<>(Identifier.fromNamespaceAndPath("sayit","session"));
    static final StreamCodec<RegistryFriendlyByteBuf,SessionState> CODEC=
        StreamCodec.ofMember((r,b)->b.writeUtf(r.state,64), b->new SessionState(b.readUtf(64)));
    @Override public Type<SessionState> type(){return TYPE;}
}
