package com.darkkyoung.sayit;

import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Only bounded keyword labels and registry IDs cross the connection, never spoken phrases or audio. */
record VoiceRequest(List<Names.Match> matches) implements CustomPacketPayload {
    VoiceRequest { matches=List.copyOf(matches); }
    static final Type<VoiceRequest> TYPE=new Type<>(Identifier.fromNamespaceAndPath("sayit","voice_erase"));
    static final StreamCodec<RegistryFriendlyByteBuf,VoiceRequest> CODEC=
        StreamCodec.ofMember(VoiceRequest::write,VoiceRequest::read);

    private void write(RegistryFriendlyByteBuf b) {
        b.writeVarInt(matches.size());
        for (var match:matches) {
            b.writeUtf(match.label(),Names.MAX_LABEL);
            b.writeVarInt(match.ids().size());
            for (String id:match.ids()) b.writeUtf(id,128);
        }
    }
    private static VoiceRequest read(RegistryFriendlyByteBuf b) {
        if (b.readableBytes()>Names.MAX_PAYLOAD_BYTES) throw new DecoderException("Oversized Say It! request");
        int groups=b.readVarInt(), remaining=Names.MAX_IDS;
        if (groups<1 || groups>Names.MAX_GROUPS) throw new DecoderException("Invalid Say It! group count");
        var matches=new ArrayList<Names.Match>(groups);
        for (int i=0;i<groups;i++) {
            String label=b.readUtf(Names.MAX_LABEL);
            int count=b.readVarInt();
            if (count<1 || count>remaining || !Names.validLabel(label)) throw new DecoderException("Invalid Say It! group");
            remaining-=count;
            var ids=new ArrayList<String>(count);
            for (int j=0;j<count;j++) ids.add(b.readUtf(128));
            matches.add(new Names.Match(label,ids));
        }
        return new VoiceRequest(matches);
    }
    @Override public Type<VoiceRequest> type() { return TYPE; }
}
