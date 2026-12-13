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
    /** Split wide selections rather than dropping an entire recognized keyword. */
    static List<VoiceRequest> batches(List<Names.Match> matches) {
        var result=new ArrayList<VoiceRequest>();
        var groups=new ArrayList<Names.Match>();
        int used=1, count=0;
        for(var match:matches) {
            var ids=new ArrayList<String>();
            int overhead=7+3*match.label().length(), bytes=overhead;
            for(String id:match.ids()){
                int cost=2+id.length();
                if(!ids.isEmpty() && (used+bytes+cost>Names.MAX_PAYLOAD_BYTES || count+ids.size()+1>Names.MAX_IDS)){
                    groups.add(new Names.Match(match.label(),ids));
                    result.add(new VoiceRequest(groups));
                    groups=new ArrayList<>(); ids=new ArrayList<>(); used=1; count=0; bytes=overhead;
                }
                if(ids.isEmpty() && !groups.isEmpty() && (groups.size()>=Names.MAX_GROUPS || used+bytes+cost>Names.MAX_PAYLOAD_BYTES || count+1>Names.MAX_IDS)){
                    result.add(new VoiceRequest(groups));
                    groups=new ArrayList<>(); used=1; count=0;
                }
                ids.add(id); bytes+=cost;
            }
            if(!ids.isEmpty()){
                groups.add(new Names.Match(match.label(),ids)); used+=bytes; count+=ids.size();
            }
        }
        if(!groups.isEmpty()) result.add(new VoiceRequest(groups));
        return List.copyOf(result);
    }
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
