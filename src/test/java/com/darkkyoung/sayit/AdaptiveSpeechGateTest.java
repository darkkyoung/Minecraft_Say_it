package com.darkkyoung.sayit;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AdaptiveSpeechGateTest {
    private static byte[] pcm(int amplitude){
        byte[] frame=new byte[320]; // 10ms, same PCM format as the capture worker
        for(int i=0;i<frame.length;i+=2){frame[i]=(byte)amplitude;frame[i+1]=(byte)(amplitude>>8);}
        return frame;
    }
    private static void feed(AdaptiveSpeechGate gate,int amplitude,int windows){
        byte[] frame=pcm(amplitude);
        for(int i=0;i<windows;i++)gate.update(frame,frame.length);
    }
    @Test void steadyNoiseDoesNotArmAndShortVoiceEndsWithin220ms(){
        var gate=new AdaptiveSpeechGate();
        // ~-47dBFS: enough for the old fixed threshold to classify as voice.
        feed(gate,147,120);
        assertFalse(gate.active());
        feed(gate,1600,20);
        assertTrue(gate.valid());assertTrue(gate.shortClip());
        feed(gate,147,21);
        assertFalse(gate.ready(true));
        feed(gate,147,1);
        assertTrue(gate.ready(true));assertFalse(gate.ready(false));
        assertEquals(220,gate.quietMs());
        gate.resetUtterance();feed(gate,147,100);assertFalse(gate.active());
    }
    @Test void silenceClicksLongSpeechAndInputReset(){
        var gate=new AdaptiveSpeechGate();
        feed(gate,0,40);assertFalse(gate.active());
        feed(gate,8000,1);feed(gate,0,30);assertFalse(gate.active());
        feed(gate,8000,3);feed(gate,0,12);assertTrue(gate.ready(true));assertFalse(gate.valid());
        gate.resetUtterance();
        feed(gate,1600,90);assertTrue(gate.valid());assertFalse(gate.shortClip());
        feed(gate,0,31);assertFalse(gate.ready(true));
        feed(gate,0,1);assertTrue(gate.ready(true));
        gate.resetInput();assertFalse(gate.active());assertFalse(gate.valid());assertEquals(0,gate.quietMs());
    }
    @Test void startWithVoiceWithoutWaitingForCalibration(){
        var gate=new AdaptiveSpeechGate();
        feed(gate,5000,10);
        assertTrue(gate.valid());
        feed(gate,0,22);assertTrue(gate.ready(true));
    }
}
