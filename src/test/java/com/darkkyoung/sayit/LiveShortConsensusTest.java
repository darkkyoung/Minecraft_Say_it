package com.darkkyoung.sayit;

import org.junit.jupiter.api.Test;
import static com.darkkyoung.sayit.LiveShortConsensus.Action.*;
import static org.junit.jupiter.api.Assertions.*;

class LiveShortConsensusTest {
    private static ShortLabDecision.Reading r(String word,double confidence){
        return new ShortLabDecision.Reading(word,confidence,ShortLabDecision.TARGETS.contains(word)&&confidence>=.80);
    }
    @Test void weakDestructiveGuessMustBeCorroboratedNeverRedirected(){
        assertEquals(HOLD,LiveShortConsensus.decide("금","금",true,.56,r("급",.74),"흙").action());
        assertEquals(HOLD,LiveShortConsensus.decide("돌","돌",true,.55,r("문",.95),"문").action());
        assertEquals(HOLD,LiveShortConsensus.decide("물","물",true,.90,r("문",.95),"").action());
        assertEquals(KEEP,LiveShortConsensus.decide("흑","흑",true,.46,r("흑",.71),"").action());
        assertEquals(KEEP,LiveShortConsensus.decide("흑","흑",true,.18,r("흑",.49),"흙").action());
        assertEquals(KEEP,LiveShortConsensus.decide("문","",true,.80,r("",0),"").action());
    }
    @Test void blankPrimaryRequiresBoundedRecoveryAndTwoAcousticModels(){
        assertEquals(RECOVER,LiveShortConsensus.decide("","",false,0,r("흑",.71),"흑").action());
        assertEquals("흙",LiveShortConsensus.decide("","",false,0,r("흑",.71),"흙").word());
        assertEquals(HOLD,LiveShortConsensus.decide("","돌",false,0,r("흑",.71),"흙").action());
        assertEquals(HOLD,LiveShortConsensus.decide("","",false,0,r("흙",.70),"").action());
        assertEquals(HOLD,LiveShortConsensus.decide("","",false,0,r("흙",.59),"흙").action());
        assertEquals(RECOVER,LiveShortConsensus.decide("돈","",false,.5,r("돌",.99),"").action());
    }
    @Test void ordinarySpeechDoesNotUseTheIsolatedWordPath(){
        assertFalse(LiveShortConsensus.shortHint("철 광석"));
        assertTrue(LiveShortConsensus.shortHint(""));
        assertTrue(LiveShortConsensus.shortHint("흑"));
        assertFalse(LiveShortConsensus.needsNarrow("철 광석",1));
        assertFalse(LiveShortConsensus.needsAssist("고사리",true,.5,r("",0)));
        assertEquals(KEEP,LiveShortConsensus.decide("철 광석","철",true,.4,r("문",1),"문").action());
    }
}
