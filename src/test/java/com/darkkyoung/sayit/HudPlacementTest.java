package com.darkkyoung.sayit;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HudPlacementTest {
    @Test void fullScreenPlacementCanReachBottomAndSurvivesResize(){
        var p=new HudPlacement(0,0,1,true).at(100,600,800,500,170,13);
        var b=p.box(800,500,170,13);
        assertTrue(b.bottom()>=499-1);
        var resized=p.resized(1.4,800,500,170,13).box(800,500,170,13);
        assertTrue(resized.x()>=0 && resized.right()<=800);
        assertTrue(resized.y()>=0 && resized.bottom()<=500);
    }
    @Test void dragSnapsNearEdgesAndCenter(){
        var p=new HudPlacement(0,0,1,true);
        var b=p.snappedAt(9,9,800,500,170,13).box(800,500,170,13);
        assertEquals(HudPlacement.EDGE,b.x());assertEquals(HudPlacement.EDGE,b.y());
    }
}
