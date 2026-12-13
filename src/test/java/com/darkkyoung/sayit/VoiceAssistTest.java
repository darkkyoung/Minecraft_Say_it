package com.darkkyoung.sayit;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VoiceAssistTest {
    static byte[] frame(boolean voiced) {
        var f=new byte[1280];
        if(voiced) for(int i=1;i<f.length;i+=2) f[i]=0x10;
        return f;
    }

    static void feed(ShortSpeechAudio audio,byte[] frame,int count) {
        for(int i=0;i<count;i++) audio.accept(frame,frame.length);
    }

    @Test void retainsAPaddedShortClipAfterLongIdleWithoutWaitingForMoreSamples() {
        var audio=new ShortSpeechAudio();
        feed(audio,frame(false),120);
        feed(audio,frame(true),6);
        feed(audio,frame(false),13);
        float[] samples=audio.clip();
        assertNotNull(samples);
        assertEquals(7680,samples.length); // 120 ms + 240 ms voice + 120 ms
        assertEquals(0f,samples[0]);
        assertEquals(0.125f,samples[1920]);
        assertEquals(0f,samples[samples.length-1]);
        audio.reset();
        assertNull(audio.clip());
    }

    @Test void ignoresSilenceClicksAndNormalLengthSpeech() {
        var audio=new ShortSpeechAudio();
        feed(audio,frame(false),50);
        assertNull(audio.clip());
        audio.accept(frame(true),320);
        feed(audio,frame(false),25);
        assertNull(audio.clip());
        audio.reset();
        feed(audio,frame(true),17);
        assertNull(audio.clip());
    }

    @Test void rejectsOnlyShortClipIfItHasAlreadyFallenOutOfRing() {
        var audio=new ShortSpeechAudio();
        feed(audio,frame(true),4);
        feed(audio,frame(false),64);
        assertNull(audio.clip());
    }

    @Test void onlyIsolatedDirtAliasAndSpeechEventsQualify() {
        assertEquals("흙",SenseVoiceAssist.speechText("흙","speech"));
        assertEquals("",SenseVoiceAssist.speechText("흙",""));
        assertEquals("흑",SenseVoiceAssist.speechText(" 흑 ","<|Speech|>"));
        assertEquals("",SenseVoiceAssist.speechText("흙","<|BGM|>"));
        for(String word:Arrays.asList(null,"흑요석","흙길","흑 블록","흠","흔","흥","훅","철","돌"," "))
            assertEquals("",SenseVoiceAssist.speechText(word,"speech"),word);
    }
}
