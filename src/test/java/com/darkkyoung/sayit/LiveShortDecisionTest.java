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

    @Test void independentModelChecksEvenOverconfidentWrongTargets() {
        for(String word:List.of("돌","물","문","눈")) {
            String wrong=word.equals("문")?"물":"문";
            assertTrue(LiveShortDecision.verify(wrong,wrong,heard(word,.94),true,1.0));
            assertEquals(word,LiveShortDecision.select(wrong,wrong,true,1.0,heard(word,.94),word,true));
            // Two Vosk decoders share one acoustic model. Their agreement alone does
            // not overrule contradictory independent evidence.
            assertEquals("",LiveShortDecision.select(wrong,wrong,true,1.0,heard(wrong,.99),word,true));
            assertEquals(word,LiveShortDecision.select(word,wrong,true,.50,heard(wrong,.99),word,true));
            assertEquals("",LiveShortDecision.select(wrong,wrong,true,1.0,heard(word,.94),"",false));
            assertEquals(word,LiveShortDecision.select("",wrong,false,0,heard(word,.90),word,true));
        }
        assertEquals("",LiveShortDecision.select("돌","돌",true,1,heard("돌",1),"돈",true));
        assertEquals("",LiveShortDecision.select("문","문",true,1,heard("문",1),"몸",true));
        assertEquals("",LiveShortDecision.select("돈","",false,1,heard("돌",.90),"돈",true));
        assertEquals("",LiveShortDecision.select("","",false,0,heard("물",1),"",false));
        assertEquals("검",LiveShortDecision.select("검","검",true,.98,heard("검",.98),"",false));
        assertTrue(LiveShortDecision.weakRecoveryCandidate("의회",.23,heard("왜",.57),"물"));
        assertFalse(LiveShortDecision.weakRecoveryCandidate("문",1,heard("문",1),"물"));
        assertFalse(LiveShortDecision.weakRecoveryCandidate("의회",.23,heard("문",.88),"물"));
        assertFalse(LiveShortDecision.weakRecoveryCandidate("의회",.23,heard("왜",.57),"검"));
        assertTrue(LiveShortDecision.repeatedShortVeto("무검",heard("무 검",0),"몸"));
        assertFalse(LiveShortDecision.repeatedShortVeto("무검",heard("문",.9),"몸"));
        assertEquals("물",LiveShortDecision.selectBriefFragment("의회",true,heard("물",.9),"물",true));
        assertEquals("",LiveShortDecision.selectBriefFragment("마법",true,heard("몸",.9),"몸",true));
        assertEquals("",LiveShortDecision.selectBriefFragment("의회",true,heard("눈",.9),"물",true));
        assertEquals("마법",LiveShortDecision.selectBriefFragment("마법",true,heard("문",.9),"마법",true));
        assertEquals("흙",LiveShortDecision.select("흑","흑",true,.99,heard("흙",.99),"흙",true));
        assertEquals("흙",LiveShortDecision.select("흑","",true,.12,heard("국",.95),"",false));
    }

    @Test void isolatedSoilRecoveryRequiresSupportedPronunciation() {
        assertTrue(LiveShortDecision.soil("흑"));
        assertTrue(LiveShortDecision.sameShort("흑","흙"));
        assertFalse(LiveShortDecision.sameShort("흙","국"));
        assertFalse(LiveShortDecision.soil("흑요석"));
        assertEquals("흙",LiveShortDecision.select("흙","",true,.11,heard("국",.99),"",false));
        assertTrue(LiveShortDecision.weakRecoveryCandidate("",0,heard("",0),"흑"));
        assertFalse(LiveShortDecision.weakRecoveryCandidate("문",.99,heard("문",.99),"흙"));
        assertTrue(LiveShortDecision.quietSoil(30,20,90));
        assertFalse(LiveShortDecision.quietSoil(20,20,30));
        assertFalse(LiveShortDecision.quietSoil(40,20,651));
        assertEquals("흙",LiveShortDecision.selectQuietSoil("흑",heard("",0),"흙",true));
        assertEquals("흙",LiveShortDecision.selectQuietSoil("",heard("흙",.8),"흑",true));
        assertEquals("",LiveShortDecision.selectQuietSoil("흑",heard("흙",1),"",false));
        assertEquals("",LiveShortDecision.selectQuietSoil("흑",heard("흙",1),"돌",true));
        assertEquals("",LiveShortDecision.selectQuietSoil("",heard("돌",1),"흑",true));
        assertEquals("",LiveShortDecision.selectQuietSoil("재시작",heard("재시작",1),"재시작",true));
        assertEquals("",LiveShortDecision.selectQuietSoil("돌",heard("흙",1),"흑",true));
        assertTrue(LiveShortDecision.soilRecoveryCandidate("국",false,heard("국",1),"흙"));
        assertTrue(LiveShortDecision.soilRecoveryCandidate("",false,heard("후",1),"흑"));
        assertFalse(LiveShortDecision.soilRecoveryCandidate("국",true,heard("국",1),"흙"));
        assertFalse(LiveShortDecision.soilRecoveryCandidate("돌",false,heard("국",1),"흙"));
        assertFalse(LiveShortDecision.soilRecoveryCandidate("국",false,heard("돌",1),"흙"));
        assertFalse(LiveShortDecision.soilRecoveryCandidate("안녕하세요",false,heard("국",1),"흙"));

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
