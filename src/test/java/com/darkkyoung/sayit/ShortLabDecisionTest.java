package com.darkkyoung.sayit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShortLabDecisionTest {
    @Test void acceptsOnlyExactSingleTargetAtDiagnosticThreshold(){
        assertTrue(ShortLabDecision.read("{\"text\":\"물\",\"result\":[{\"word\":\"물\",\"conf\":0.93}]}").accepted());
        assertFalse(ShortLabDecision.read("{\"text\":\"물\",\"result\":[{\"word\":\"물\",\"conf\":0.79}]}").accepted());
        assertFalse(ShortLabDecision.read("{\"text\":\"문\",\"result\":[{\"word\":\"물\",\"conf\":0.99}]}").accepted());
        assertFalse(ShortLabDecision.read("{\"text\":\"분\",\"result\":[{\"word\":\"분\",\"conf\":0.99}]}").accepted());
        assertFalse(ShortLabDecision.read("{\"text\":\"물 문\",\"result\":[{\"word\":\"물\",\"conf\":0.99},{\"word\":\"문\",\"conf\":0.99}]}").accepted());
        assertFalse(ShortLabDecision.read("{}").accepted());
        var dirt=ShortLabDecision.read("{\"text\":\"흑\",\"result\":[{\"word\":\"흑\",\"conf\":0.91}]}");
        assertTrue(dirt.accepted());assertEquals("흙",dirt.word());
    }
}
