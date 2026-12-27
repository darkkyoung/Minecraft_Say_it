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
   var other=new Session();assertFalse(other.running());assertEquals(16,other.size);assertFalse(other.protect);
   s.reset();assertFalse(s.running());
 }
 @Test void restartRetainsSettings(){
   var s=new Session();s.stage=Session.Stage.SETUP;
   assertTrue(s.change("clear-off"));assertTrue(s.change("time-off"));assertTrue(s.change("hold"));assertTrue(s.change("32"));
   assertTrue(s.confirm());for(int i=0;i<60;i++)s.tick();
   assertTrue(s.beginRestart());assertFalse(s.running());assertFalse(s.beginRestart());assertEquals(60,s.remaining);
   assertFalse(s.change("items"));s.resume();assertTrue(s.running());assertEquals(0,s.remaining);
   // A successful move has a different result than cancellation or failure.
   assertTrue(s.beginRestart());s.finishRestart();
   assertEquals(Session.Stage.WELCOME,s.stage);assertFalse(s.running());assertEquals(0,s.remaining);
   assertFalse(s.confirm());assertFalse(s.tick());assertFalse(s.change("items"));
   assertFalse(s.clearInventory);assertFalse(s.resetTime);assertTrue(s.hold);assertEquals(32,s.size);
   s.stage=Session.Stage.SETUP;assertTrue(s.confirm());for(int i=0;i<59;i++)assertFalse(s.tick());
   assertTrue(s.tick());assertTrue(s.running());
 }
 @Test void modes(){
   var s=new Session();
   assertEquals(Session.Target.BOTH,s.target);
   assertFalse(s.change("both"));
   s.stage=Session.Stage.SETUP;
   assertTrue(s.change("items")); assertFalse(s.target.blocks()); assertTrue(s.target.items());
   assertTrue(s.change("both")); assertTrue(s.target.blocks()); assertTrue(s.target.items());
   assertTrue(s.confirm()); assertFalse(s.change("blocks"));
 }
 @Test void separateRegistries(){
   var n=new Names();
   n.add("minecraft:iron_block","철 블록");
   n.add("item/minecraft:iron_block","철 블록");
   n.add("item/minecraft:iron_sword","철 검");
   assertEquals("minecraft:iron_block",n.text("철 블록"));
   assertEquals(3,n.voice("{\"text\":\"철이 있네\"}").getFirst().ids().size());
   assertEquals(java.util.List.of("item/minecraft:iron_sword"),n.voice("{\"text\":\"철 검\"}").getFirst().ids());
 }
 @Test void optionalInventory(){
   var s=new Session(); assertTrue(s.clearInventory); assertFalse(s.change("clear-off"));
   s.stage=Session.Stage.SETUP;
   assertTrue(s.change("clear-off")); assertFalse(s.clearInventory);
   assertTrue(s.change("clear-on")); assertTrue(s.clearInventory);
   assertTrue(s.change("clear-off")); assertTrue(s.confirm());
   assertFalse(s.change("clear-on")); assertFalse(s.clearInventory);
 }
 @Test void timeReset(){
   var s=new Session(); assertTrue(s.resetTime); assertFalse(s.change("time-off"));
   s.stage=Session.Stage.SETUP; assertTrue(s.change("time-off")); assertFalse(s.resetTime);
   assertTrue(s.change("time-on")); assertTrue(s.resetTime);
 }
 @Test void sizes(){
   for(int size:new int[]{16,32,48,64})
     assertEquals(size*size*size,Cube.split(-17,80,-9,-64,319,size).stream().mapToInt(Cube.Part::volume).sum());
 }
}
