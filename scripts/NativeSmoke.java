package com.darkkyoung.sayit;
import java.nio.file.Path;
import java.util.Set;

/** Open the packaged decoder without an audio device. Silence must not emit an action. */
public final class NativeSmoke {
    public static void main(String[] args) throws Exception {
        var names=new Names();
        names.add("minecraft:dirt","흙");
        names.add("minecraft:coarse_dirt","거친 흙");
        names.add("minecraft:stone","돌");
        names.add("minecraft:iron_ore","철 광석");
        names.add("minecraft:cobblestone","조약돌");
        names.add("minecraft:grass_block","잔디 블록");
        if(!names.words().contains("흑") || names.voice("{\"text\":\"흑\"}").getFirst().ids().size()!=2)
            throw new AssertionError("Packaged pronunciation mapping missing");
        try (var speech=new KoreanSpeech(Path.of("voice"),names.words(),names.fragments())) {
            for(int i=0;i<50;i++) {
                String out=speech.accept(new byte[1600],1600);
                if(out!=null && !com.google.gson.JsonParser.parseString(out).getAsJsonObject()
                    .get("text").getAsString().isBlank()) throw new AssertionError("nonempty silence result");
            }
            if (!com.google.gson.JsonParser.parseString(speech.partial()).getAsJsonObject().has("partial"))
                throw new AssertionError("partial result JSON missing");
            if (!com.google.gson.JsonParser.parseString(speech.finish()).getAsJsonObject().get("text").getAsString().isBlank())
                throw new AssertionError("early endpoint turned silence into speech");
            if (speech.accept(new byte[1280],1280)!=null)
                throw new AssertionError("decoder did not resume after final result");
            speech.reset();
        }
        System.out.println("Packaged decoder and Korean model OK");
        if (SenseVoiceAssist.supported()) {
            try (var assist=SenseVoiceAssist.open(Path.of("voice"),()->true)) {
                if(!assist.transcribe(new float[8000]).isBlank())
                    throw new AssertionError("SenseVoice supplied a dirt command from silence");
            }
            System.out.println("Packaged SenseVoice runtime and verified local weights OK");
        }
    }
}
