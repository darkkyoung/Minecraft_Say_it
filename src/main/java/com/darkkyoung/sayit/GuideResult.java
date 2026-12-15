package com.darkkyoung.sayit;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Result of an actual erase; carries recognized keyword labels, never raw speech. */
record GuideResult(String words, String blocks, String items) implements CustomPacketPayload {
    static final Type<GuideResult> TYPE = new Type<>(Identifier.fromNamespaceAndPath("sayit", "guide_result"));
    static final StreamCodec<RegistryFriendlyByteBuf, GuideResult> CODEC = StreamCodec.ofMember(
            (r,b) -> { b.writeUtf(r.words, 1024); b.writeUtf(r.blocks, 4096); b.writeUtf(r.items, 4096); },
            b -> new GuideResult(b.readUtf(1024), b.readUtf(4096), b.readUtf(4096)));
    @Override public Type<GuideResult> type() { return TYPE; }
}
