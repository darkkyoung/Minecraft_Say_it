package com.darkkyoung.sayit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SessionTest {
 @Test void lifecycle(){
   var s=new Session();assertFalse(s.running());assertFalse(s.confirm());assertFalse(s.change("64"));
   s.stage=Session.Stage.SETUP;assertTrue(s.change("64"));assertTrue(s.change("hold"));assertTrue(s.change("drops-on"));
   assertTrue(s.confirm());assertFalse(s.change("16"));
   for(int i=0;i<59;i++)assertFalse(s.tick());
   assertTrue(s.tick());assertTrue(s.running());assertEquals(64,s.size);assertTrue(s.hold);assertTrue(s.drops);
   var other=new Session();assertFalse(other.running());assertEquals(48,other.size);assertFalse(other.protect);
   s.reset();assertFalse(s.running());
 }
 @Test void sizes(){
   for(int size:new int[]{16,32,48,64})
     assertEquals(size*size*384,Cube.split(-17,80,-9,-64,319,size).stream().mapToInt(Cube.Part::volume).sum());
 }
}
