package com.darkkyoung.sayit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AudioMeterTest {
 @Test void pcmAndPartial(){
   byte[] silence=new byte[1600], tone=new byte[1600], loud=new byte[1600];
   for(int i=0;i<1600;i+=2){tone[i]=0;tone[i+1]=4;loud[i]=0;loud[i+1]=(byte)128;}
   assertEquals(0f,AudioMeter.level(silence,silence.length));
   assertTrue(AudioMeter.level(tone,1600)>0);
   assertEquals(1f,AudioMeter.level(loud,1600));
   assertEquals(48,AudioMeter.bars(1,48));
   assertEquals(0,AudioMeter.bars(0,48));
   assertEquals("철 광",Microphone.readText("{\"partial\":\"철 광\"}","partial"));
   assertEquals("",Microphone.readText("{\"text\":\"돌\"}","partial"));
 }
}
