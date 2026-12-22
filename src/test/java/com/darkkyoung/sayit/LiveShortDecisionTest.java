package com.darkkyoung.sayit;

import java.util.List;
import org.junit.jupiter.api.Test;
import static com.darkkyoung.sayit.LiveShortDecision.Action.*;
import static org.junit.jupiter.api.Assertions.*;

class LiveShortDecisionTest {
    private static ShortLabDecision.Reading heard(String word,double confidence) {
        return new ShortLabDecision.Reading(word,confidence,confidence>=.80);
    }

    @Test void liveRecoveryRequiresPrimarySupportAndFinalNarrowWord() {
        for(String target:ShortLabDecision.TARGETS) {
            assertTrue(LiveShortDecision.needsSecond("",target,List.of()));
            assertEquals(RECOVER,LiveShortDecision.decide("",target,false,heard(target,.95)));
            assertEquals(KEEP,LiveShortDecision.decide("",target,false,heard(target,.949)));
            assertEquals(KEEP,LiveShortDecision.decide("","",false,heard(target,1)));
        }
        assertEquals(KEEP,LiveShortDecision.decide("","물",false,heard("문",1)));
        assertEquals(RECOVER,LiveShortDecision.decide("돈","",false,heard("돌",.98)));
        assertEquals(KEEP,LiveShortDecision.decide("돈","",false,heard("돌",.979)));
        assertEquals(RECOVER,LiveShortDecision.decide("울","",false,heard("물",.99)));
        assertEquals(KEEP,LiveShortDecision.decide("돈","문",false,heard("돌",1)));
        assertEquals(KEEP,LiveShortDecision.decide("물","",false,new ShortLabDecision.Reading("물",1,false)));
    }

    @Test void preserveOrdinaryWordsAndNeverRedirectAnAcceptedTarget() {
        var n=new Names();
        n.add("minecraft:water","물"); n.add("minecraft:oak_door","참나무 문");
        n.add("minecraft:stone","돌"); n.add("minecraft:iron_ore","철 광석");
        var water=VoiceLabDecision.match(n,"물");
        assertFalse(water.isEmpty());
        assertEquals(KEEP,LiveShortDecision.decide("물","물",true,heard("물",.99)));
        assertEquals(REJECT,LiveShortDecision.decide("물","물",true,heard("문",.99)));
        assertEquals(KEEP,LiveShortDecision.decide("물","물",true,heard("문",.94)));
        assertEquals(KEEP,LiveShortDecision.decide("물","물",true,heard("불",.99)));
        var compound=VoiceLabDecision.match(n,"철 광석");
        assertFalse(compound.isEmpty());
        assertFalse(LiveShortDecision.needsSecond("철 광석","철",compound));
        assertEquals(KEEP,LiveShortDecision.decide("철 광석","철",true,heard("철",1)));
        assertFalse(LiveShortDecision.needsSecond("돌아가자","돌",List.of()));
        assertEquals(KEEP,LiveShortDecision.decide("돌아가자","돌",false,heard("돌",1)));
        assertFalse(LiveShortDecision.needsSecond("","",List.of()));
        assertEquals(KEEP,LiveShortDecision.decide("돈","",true,heard("돌",1)));
        assertTrue(VoiceLabDecision.match(n,"돌").stream().anyMatch(m->m.ids().contains("minecraft:stone")));
    }

    @Test void fasterEndpointOnlyForShortKnownPartial() {
        var endpoint=new SpeechEndpoint();
        for(int i=0;i<10;i++)endpoint.update(.25f,10);
        for(int i=0;i<20;i++)endpoint.update(0,10);
        assertFalse(endpoint.ready(true,false));
        assertTrue(endpoint.ready(true,true));
        endpoint.reset();
        for(int i=0;i<50;i++)endpoint.update(.25f,10);
        for(int i=0;i<20;i++)endpoint.update(0,10);
        assertFalse(endpoint.ready(true,true));
        for(int i=0;i<16;i++)endpoint.update(0,10);
        assertTrue(endpoint.ready(true,true));
    }
}
