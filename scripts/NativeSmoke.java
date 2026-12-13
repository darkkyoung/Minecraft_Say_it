package com.darkkyoung.sayit;
import java.nio.file.Path;
import java.util.Set;

/** Open the packaged decoder without an audio device. Silence must not emit an action. */
public final class NativeSmoke {
    public static void main(String[] args) throws Exception {
        try (var speech=new KoreanSpeech(Path.of("voice"),Set.of("돌","철광석","조약돌","잔디블록"))) {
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
    }
}
