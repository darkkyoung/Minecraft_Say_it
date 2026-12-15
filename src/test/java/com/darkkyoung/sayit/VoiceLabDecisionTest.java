package com.darkkyoung.sayit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
class VoiceLabDecisionTest {
    @Test void confirmsOrRecoversButNeverRedirectsADisputedValidWord() {
        var n=new Names();
        n.add("minecraft:stone","돌");n.add("minecraft:water","물");n.add("minecraft:oak_door","참나무 문");
        n.add("minecraft:dirt","흙");n.add("minecraft:oak_leaves","참나무 잎");
        var water=VoiceLabDecision.match(n,"물");
        assertEquals(water,VoiceLabDecision.decide(n,"물",water,"물"));
        assertTrue(VoiceLabDecision.decide(n,"물",water,"문").isEmpty());
        assertEquals(VoiceLabDecision.match(n,"돌"),VoiceLabDecision.decide(n,"",List.of(),"돌"));
        assertEquals(VoiceLabDecision.match(n,"흙"),VoiceLabDecision.decide(n,"",List.of(),"흑"));
        assertTrue(VoiceLabDecision.decide(n,"",List.of(),"돌아가자").isEmpty());
    }
    @Test void shortExperimentalEndpointFiresSoonerButRejectsClicks() {
        var e=new SpeechEndpoint(true);
        e.update(0.5f,40);e.update(0.5f,40);
        for(int i=0;i<5;i++)e.update(0,40);
        assertFalse(e.ready(false));
        e.update(0,40);assertTrue(e.ready(false));
        e.reset();e.update(0.6f,10);
        for(int i=0;i<60;i++)e.update(0,10);
        assertFalse(e.ready(false));
    }
}
