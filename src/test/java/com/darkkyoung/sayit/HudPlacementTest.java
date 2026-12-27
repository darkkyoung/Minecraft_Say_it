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
    @Test void previousLayoutKeepsItsAnchorAndCanBeEdited(){
        var options=new HudOptions();
        options.placement[2]=new HudPlacement(0.6,0.4,1,true);options.legacy[2]=true;
        var old=options.placement[2].box(800,500,170,13);
        var visible=options.box(2,800,500,68,12);
        assertEquals(old.x(),visible.x(),1);assertEquals(old.y(),visible.y(),1);
        options.setPlacement(2,options.placement[2].at(100,100,800,500,68,12));
        assertFalse(options.legacy[2]);
        for(int i=HudOptions.MIC;i<HudOptions.TARGETS;i++){
            options.setPlacement(i,new HudPlacement(0.4,0.5,1.1,true));
            assertEquals(1.1,options.placement[i].scale());
        }
    }
    @Test void actualScaleMayExceedViewportAndRemainsMovable(){
        var p=new HudPlacement(0,0,50,true);
        var box=p.box(800,500,100,12);
        assertEquals(50f,box.scale());
        assertEquals(5000,box.width());
        assertEquals(200,p.at(200,100,800,500,100,12).box(800,500,100,12).x(),1);
        assertEquals(HudPlacement.MIN_SCALE,new HudPlacement(0,0,.1,true).scale());
        assertTrue(new HudPlacement(0,0,Double.MAX_VALUE,true).box(800,500,100,12).right()>0);
        var options=new HudOptions();options.setColor(0,10);
        assertEquals(0xff000000,options.foreground(0,0xffffffff));
        options.setColor(0,99);assertEquals(0xffffffff,options.foreground(0,0xffffffff));
    }
    @Test void dragSnapsNearEdgesAndCenter(){
        var p=new HudPlacement(0,0,1,true);
        var b=p.snappedAt(9,9,800,500,170,13).box(800,500,170,13);
        assertEquals(HudPlacement.EDGE,b.x());assertEquals(HudPlacement.EDGE,b.y());
    }
}
